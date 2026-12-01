package com.twintake.camera.gl

import android.graphics.SurfaceTexture
import android.opengl.GLES20
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import com.twintake.camera.domain.CropGeometry
import java.util.concurrent.CountDownLatch

/** Maps a camera frame timestamp to an encoder PTS; null drops the frame (timelapse). */
interface FrameClock {
    fun pts(sensorTimestampNs: Long): Long?
}

/**
 * The single GL thread. Owns the EGL context, the camera SurfaceTexture(s), and all output
 * window surfaces. Camera frames arrive via onFrameAvailable and are drawn to the portrait
 * encoder, the landscape encoder, and the preview — each with its own crop/warp. Encoder drain
 * happens on separate threads (record package); this thread only produces frames.
 */
class RenderThread {

    private lateinit var thread: HandlerThread
    private lateinit var handler: Handler
    private val ready = CountDownLatch(1)

    private var core: EglCore? = null
    private var program: FrameProgram? = null

    private var backTex = 0
    private var backSt: SurfaceTexture? = null
    private var backSurface: Surface? = null
    private val backMat = FloatArray(16)

    private var frontTex = 0
    private var frontSt: SurfaceTexture? = null
    private var frontSurface: Surface? = null
    private val frontMat = FloatArray(16)

    private var preview: WindowSurface? = null
    private var portrait: WindowSurface? = null
    private var landscape: WindowSurface? = null

    @Volatile var params: RenderParams = RenderParams()
    @Volatile var clock: FrameClock? = null
    @Volatile private var streamW = 1920
    @Volatile private var streamH = 1440
    @Volatile private var pendingPreview: Surface? = null

    var onError: ((String) -> Unit)? = null

    fun start() {
        thread = HandlerThread("TwinTake-GL").apply { start() }
        handler = Handler(thread.looper)
        handler.post {
            try {
                core = EglCore()
                program = FrameProgram().apply { init() }
                backTex = GlUtil.createOesTexture()
                backSt = SurfaceTexture(backTex).apply {
                    setDefaultBufferSize(streamW, streamH)
                    setOnFrameAvailableListener({ handler.post { drawFrame() } }, handler)
                }
                backSurface = Surface(backSt)
                pendingPreview?.let { preview = WindowSurface(core!!, it) }
            } catch (e: Exception) {
                onError?.invoke("GL init failed: ${e.message}")
            } finally {
                ready.countDown()
            }
        }
    }

    /** Blocks until the GL context + camera input surface exist. */
    fun awaitInputSurface(): Surface {
        ready.await()
        return backSurface ?: throw IllegalStateException("GL init failed")
    }

    fun setBufferSize(w: Int, h: Int) {
        streamW = w; streamH = h
        if (::handler.isInitialized) handler.post { backSt?.setDefaultBufferSize(w, h) }
    }

    fun frontInputSurface(): Surface? {
        if (!::handler.isInitialized) return null
        val latch = CountDownLatch(1)
        handler.post {
            try {
                if (frontSt == null) {
                    frontTex = GlUtil.createOesTexture()
                    frontSt = SurfaceTexture(frontTex).apply {
                        setDefaultBufferSize(1280, 720)
                        setOnFrameAvailableListener({ handler.post { drawFrame() } }, handler)
                    }
                    frontSurface = Surface(frontSt)
                }
            } catch (e: Exception) {
                onError?.invoke("Front GL init failed: ${e.message}")
            } finally { latch.countDown() }
        }
        latch.await()
        return frontSurface
    }

    fun releaseFront() {
        if (::handler.isInitialized) handler.post {
            frontSt?.setOnFrameAvailableListener(null)
            frontSt?.release()
            frontSurface?.release()
            frontSt = null; frontSurface = null
            if (frontTex != 0) GLES20.glDeleteTextures(1, intArrayOf(frontTex), 0)
            frontTex = 0
        }
    }

    fun setPreviewSurface(surface: Surface?) {
        if (!::handler.isInitialized) { pendingPreview = surface; return }
        handler.post {
            preview?.release(); preview = null
            if (surface != null) preview = WindowSurface(core!!, surface)
        }
    }

    fun setEncoderSurfaces(portraitSurface: Surface?, landscapeSurface: Surface?) {
        handler.post {
            portrait?.release(); portrait = null
            landscape?.release(); landscape = null
            if (portraitSurface != null) portrait = WindowSurface(core!!, portraitSurface)
            if (landscapeSurface != null) landscape = WindowSurface(core!!, landscapeSurface)
        }
    }

    private fun drawFrame() {
        val c = core ?: return
        val prog = program ?: return
        val st = backSt ?: return
        try {
            st.updateTexImage()
            st.getTransformMatrix(backMat)
            val ts = st.timestamp
            val p = params
            if (p.frontActive) {
                frontSt?.let { it.updateTexImage(); it.getTransformMatrix(frontMat) }
            }

            val pts = clock?.pts(ts)
            if (pts != null) {
                portrait?.let { drawTarget(it, prog, p.portraitCrop, p.rotationPortrait, p, pts) }
                if (p.landscapeEnabled) {
                    landscape?.let { drawTarget(it, prog, p.landscapeCrop, p.rotationLandscape, p, pts) }
                }
            }
            preview?.let { drawPreview(it, prog, p, ts) }
        } catch (e: Exception) {
            onError?.invoke("Render error: ${e.message}")
        }
    }

    private fun drawTarget(win: WindowSurface, prog: FrameProgram, crop: CropGeometry.Rect,
                           rotation: Int, p: RenderParams, pts: Long) {
        win.makeCurrent()
        GLES20.glViewport(0, 0, win.width, win.height)
        GLES20.glDisable(GLES20.GL_SCISSOR_TEST)
        val tex = TexTransform.build(backMat, crop, rotation, p.glScale, p.eisDx, p.eisDy, p.rollDeg, p.mirror)
        prog.draw(backTex, tex, 1f / p.sensorW, 1f / p.sensorH, p.sharpen, p.blur, false, 0f)
        if (p.frontActive && frontSt != null) drawFrontPip(prog, win.width, win.height, p)
        win.swap(pts)
    }

    private fun drawPreview(win: WindowSurface, prog: FrameProgram, p: RenderParams, ts: Long) {
        win.makeCurrent()
        GLES20.glViewport(0, 0, win.width, win.height)
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        // Fit the rotated sensor (aspect sensorH:sensorW when upright) into the surface.
        val vp = fitViewport(win.width, win.height, p.sensorH.toFloat() / p.sensorW.toFloat())
        GLES20.glViewport(vp[0], vp[1], vp[2], vp[3])
        val tex = TexTransform.build(backMat, TexTransform.FULL, p.rotationPreview, p.glScale, p.eisDx, p.eisDy, p.rollDeg, p.mirror)
        prog.draw(backTex, tex, 1f / p.sensorW, 1f / p.sensorH, p.sharpen, p.blur, false, 0f)
        if (p.trackerActive) drawTracker(prog, vp, p)
        if (p.frontActive && frontSt != null) drawFrontPip(prog, win.width, win.height, p)
        win.swap(ts)
    }

    private fun drawFrontPip(prog: FrameProgram, w: Int, h: Int, p: RenderParams) {
        val rect = pipRect(w, h, p.pipCorner, 0.28f)
        GLES20.glEnable(GLES20.GL_SCISSOR_TEST)
        GLES20.glScissor(rect[0], rect[1], rect[2], rect[3])
        GLES20.glViewport(rect[0], rect[1], rect[2], rect[3])
        val tex = TexTransform.build(frontMat, TexTransform.FULL, p.frontRotation, 1f, 0f, 0f, 0f, p.frontMirror)
        prog.draw(frontTex, tex, 1f / 1280f, 1f / 720f, 0f, 0f, true, 0.08f)
        GLES20.glDisable(GLES20.GL_SCISSOR_TEST)
    }

    private fun drawTracker(prog: FrameProgram, previewVp: IntArray, p: RenderParams) {
        // Wide-angle context box in the top-left of the preview viewport (preview only).
        val bw = (previewVp[2] * 0.30f).toInt()
        val bh = (bw * p.sensorH / p.sensorW)
        val x = previewVp[0] + 12
        val y = previewVp[1] + previewVp[3] - bh - 12
        GLES20.glEnable(GLES20.GL_SCISSOR_TEST)
        GLES20.glScissor(x, y, bw, bh)
        GLES20.glViewport(x, y, bw, bh)
        val tex = TexTransform.build(backMat, TexTransform.FULL, p.rotationPreview, 1f, 0f, 0f, 0f, p.mirror)
        prog.draw(backTex, tex, 1f / p.sensorW, 1f / p.sensorH, 0f, 0f, false, 0f)
        GLES20.glDisable(GLES20.GL_SCISSOR_TEST)
    }

    private fun fitViewport(w: Int, h: Int, aspect: Float): IntArray {
        val surfaceAspect = w.toFloat() / h
        return if (surfaceAspect > aspect) {
            val vw = (h * aspect).toInt()
            intArrayOf((w - vw) / 2, 0, vw, h)
        } else {
            val vh = (w / aspect).toInt()
            intArrayOf(0, (h - vh) / 2, w, vh)
        }
    }

    private fun pipRect(w: Int, h: Int, corner: Int, fraction: Float): IntArray {
        val pw = (w * fraction).toInt()
        val ph = (pw * 16 / 9)   // front PiP is vertical 9:16
        val m = (w * 0.03f).toInt()
        val x = if (corner == 0 || corner == 2) m else w - pw - m
        val y = if (corner == 0 || corner == 1) h - ph - m else m
        return intArrayOf(x, y, pw, ph)
    }

    fun release() {
        if (!::handler.isInitialized) return
        val latch = CountDownLatch(1)
        handler.post {
            try {
                preview?.release(); portrait?.release(); landscape?.release()
                backSt?.setOnFrameAvailableListener(null)
                backSt?.release(); backSurface?.release()
                releaseFrontInternal()
                program?.release()
                if (backTex != 0) GLES20.glDeleteTextures(1, intArrayOf(backTex), 0)
                core?.release()
            } finally { latch.countDown() }
        }
        latch.await()
        thread.quitSafely()
    }

    private fun releaseFrontInternal() {
        frontSt?.setOnFrameAvailableListener(null)
        frontSt?.release(); frontSurface?.release()
        frontSt = null; frontSurface = null
        if (frontTex != 0) GLES20.glDeleteTextures(1, intArrayOf(frontTex), 0)
        frontTex = 0
    }
}
