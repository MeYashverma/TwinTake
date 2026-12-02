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
 * window surfaces. Each camera frame is drawn to:
 *  - the portrait encoder + landscape encoder (gated by the recorder clock), and
 *  - two live previews (previewA = portrait/back, previewB = landscape/front) so the user sees
 *    exactly what each file will contain (ContentCam-style dual viewfinder).
 * In Front/Back mode the two encoders carry the back and front cameras as separate files.
 * Encoder drain happens on separate threads; this thread only produces frames.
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

    private var previewA: WindowSurface? = null
    private var previewB: WindowSurface? = null
    private var portrait: WindowSurface? = null
    private var landscape: WindowSurface? = null

    @Volatile var params: RenderParams = RenderParams()
    @Volatile var clock: FrameClock? = null
    @Volatile private var streamW = 1920
    @Volatile private var streamH = 1440
    @Volatile private var pendingA: Surface? = null
    @Volatile private var pendingB: Surface? = null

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
                pendingA?.let { previewA = WindowSurface(core!!, it) }
                pendingB?.let { previewB = WindowSurface(core!!, it) }
            } catch (e: Exception) {
                onError?.invoke("GL init failed: ${e.message}")
            } finally {
                ready.countDown()
            }
        }
    }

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
        if (::handler.isInitialized) handler.post { releaseFrontInternal() }
    }

    /** Attach the two live preview surfaces (A = portrait/back, B = landscape/front). */
    fun setPreviewSurfaces(a: Surface?, b: Surface?) {
        if (!::handler.isInitialized) { pendingA = a; pendingB = b; return }
        handler.post {
            previewA?.release(); previewA = null
            previewB?.release(); previewB = null
            if (a != null) previewA = WindowSurface(core!!, a)
            if (b != null) previewB = WindowSurface(core!!, b)
        }
    }

    fun setEncoderSurfaces(portraitSurface: Surface?, landscapeSurface: Surface?) {
        if (!::handler.isInitialized) return
        handler.post {
            portrait?.release(); portrait = null
            landscape?.release(); landscape = null
            if (portraitSurface != null) portrait = WindowSurface(core!!, portraitSurface)
            if (landscapeSurface != null) landscape = WindowSurface(core!!, landscapeSurface)
        }
    }

    private fun drawFrame() {
        val prog = program ?: return
        val st = backSt ?: return
        try {
            st.updateTexImage()
            st.getTransformMatrix(backMat)
            val ts = st.timestamp
            val p = params
            val frontReady = p.frontBackMode && frontSt != null
            if (frontReady) {
                frontSt?.let { it.updateTexImage(); it.getTransformMatrix(frontMat) }
            }

            val pts = clock?.pts(ts)
            if (pts != null) {
                portrait?.let { drawBack(it, prog, p.portraitCrop, p.rotationPortrait, p, pts) }
                if (frontReady) {
                    landscape?.let { drawFront(it, prog, p, pts) }
                } else if (p.landscapeEnabled) {
                    landscape?.let { drawBack(it, prog, p.landscapeCrop, p.rotationLandscape, p, pts) }
                }
            }
            // Live previews (always, independent of recording).
            if (p.previewFullScreen) {
                // Single Lens: one full-screen viewfinder of the whole sensor; the 9:16 / 16:9 crop
                // guides are drawn in Compose on top (never recorded).
                previewA?.let { drawFullScreen(it, prog, p, ts) }
            } else {
                // Front/Back: two upright panels side by side.
                previewA?.let { drawBack(it, prog, p.portraitCrop, p.rotationPortrait, p, ts) }
                if (frontReady) previewB?.let { drawFront(it, prog, p, ts) }
            }
        } catch (e: Exception) {
            onError?.invoke("Render error: ${e.message}")
        }
    }

    /** Draw a back-camera crop filling the surface (the surface is shaped to the output aspect). */
    private fun drawBack(win: WindowSurface, prog: FrameProgram, crop: CropGeometry.Rect,
                         rotation: Int, p: RenderParams, pts: Long) {
        win.makeCurrent()
        GLES20.glViewport(0, 0, win.width, win.height)
        GLES20.glDisable(GLES20.GL_SCISSOR_TEST)
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        val tex = TexTransform.build(backMat, crop, rotation, p.glScale, p.eisDx, p.eisDy, p.rollDeg, p.mirror, p.eisInset)
        prog.draw(backTex, tex, 1f / p.sensorW, 1f / p.sensorH, p.sharpen, p.blur, false, 0f)
        win.swap(pts)
    }

    /**
     * Single Lens full-screen viewfinder: the whole sensor, upright, scaled to fill the surface
     * width (letterboxed vertically like a native camera). Crop guides live in Compose on top.
     */
    private fun drawFullScreen(win: WindowSurface, prog: FrameProgram, p: RenderParams, ts: Long) {
        win.makeCurrent()
        GLES20.glViewport(0, 0, win.width, win.height)
        GLES20.glDisable(GLES20.GL_SCISSOR_TEST)
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        val vp = fitViewport(win.width, win.height, p.sensorH.toFloat() / p.sensorW.toFloat())
        GLES20.glViewport(vp[0], vp[1], vp[2], vp[3])
        // Raw full-sensor framing (no EIS warp/inset) so the Compose crop guides line up exactly.
        // Stabilization is applied to the recordings; digital zoom still shows here.
        val tex = TexTransform.build(backMat, TexTransform.FULL, p.rotationPortrait, p.glScale, 0f, 0f, 0f, p.mirror, 0f)
        prog.draw(backTex, tex, 1f / p.sensorW, 1f / p.sensorH, p.sharpen, p.blur, false, 0f)
        if (p.trackerActive) drawTracker(prog, win, vp, p)
        win.swap(ts)
    }

    /** Fit an upright sensor (aspect w/h) into a surface, letterboxing. Returns [x,y,w,h] in GL coords. */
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

    /** Draw the front camera filling the surface (Front/Back second file/preview). */
    private fun drawFront(win: WindowSurface, prog: FrameProgram, p: RenderParams, pts: Long) {
        win.makeCurrent()
        GLES20.glViewport(0, 0, win.width, win.height)
        GLES20.glDisable(GLES20.GL_SCISSOR_TEST)
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        val tex = TexTransform.build(frontMat, TexTransform.FULL, p.frontRotation, 1f, 0f, 0f, 0f, p.frontMirror)
        prog.draw(frontTex, tex, 1f / 1280f, 1f / 720f, 0f, 0f, false, 0f)
        win.swap(pts)
    }

    /**
     * Zoom mini viewfinder (preview only, never recorded): the 1x wide feed in a top-left inset of
     * the sensor viewport, with a live tracking box marking the zoomed region. Appears at >=15x.
     */
    private fun drawTracker(prog: FrameProgram, win: WindowSurface, vp: IntArray, p: RenderParams) {
        val margin = (vp[2] * 0.03f).toInt().coerceAtLeast(8)
        val bw = (vp[2] * 0.30f).toInt()
        val bh = (bw * p.sensorW.toFloat() / p.sensorH.toFloat()).toInt()   // upright sensor aspect
        val x = vp[0] + margin
        val y = vp[1] + vp[3] - bh - margin                              // top-left in GL coords
        // Wide (1x) feed, no digital zoom / EIS so it is a stable context view.
        GLES20.glEnable(GLES20.GL_SCISSOR_TEST)
        GLES20.glScissor(x, y, bw, bh)
        GLES20.glViewport(x, y, bw, bh)
        val tex = TexTransform.build(backMat, TexTransform.FULL, p.rotationPortrait, 1f, 0f, 0f, 0f, p.mirror)
        prog.draw(backTex, tex, 1f / p.sensorW, 1f / p.sensorH, 0f, 0f, false, 0f)
        // Tracking box: the zoomed region is a centered fraction (1/zoom) of the wide feed.
        val frac = p.trackerZoomFraction.coerceIn(0.02f, 1f)
        val boxW = (bw * frac).toInt().coerceAtLeast(4)
        val boxH = (bh * frac).toInt().coerceAtLeast(4)
        val bx = x + (bw - boxW) / 2
        val by = y + (bh - boxH) / 2
        val t = (bw * 0.012f).toInt().coerceAtLeast(2)                   // border thickness
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        // Amber border (4 edges), drawn as solid rects.
        solidRect(prog, bx, by + boxH - t, boxW, t)
        solidRect(prog, bx, by, boxW, t)
        solidRect(prog, bx, by, t, boxH)
        solidRect(prog, bx + boxW - t, by, t, boxH)
        GLES20.glDisable(GLES20.GL_BLEND)
        GLES20.glDisable(GLES20.GL_SCISSOR_TEST)
    }

    private fun solidRect(prog: FrameProgram, x: Int, y: Int, w: Int, h: Int) {
        GLES20.glViewport(x, y, w, h)
        prog.drawSolid(0.96f, 0.72f, 0.30f, 0.95f)
    }

    fun release() {
        if (!::handler.isInitialized) return
        val latch = CountDownLatch(1)
        handler.post {
            try {
                previewA?.release(); previewB?.release(); portrait?.release(); landscape?.release()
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
