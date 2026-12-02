package com.twintake.camera.gl

import android.graphics.SurfaceTexture
import android.opengl.GLES20
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import com.twintake.camera.domain.CropGeometry
import com.twintake.camera.domain.Orientation
import java.util.concurrent.CountDownLatch

/** Maps a camera frame timestamp to an encoder PTS; null drops the frame (timelapse). */
interface FrameClock {
    fun pts(sensorTimestampNs: Long): Long?
}

/**
 * The single GL thread. Owns the EGL context, the camera SurfaceTexture(s), and all output window
 * surfaces. Each camera frame is drawn to:
 *  - the portrait encoder + landscape encoder (gated by the recorder clock), and
 *  - two live previews: previewA = the 9:16 portrait/back crop, previewB = the 16:9 landscape crop
 *    (Single Lens) or the front camera (Front/Back).
 * The Compose layer decides the layout: PiP (A full-screen + B floating mini) or Split (A and B as
 * stacked / side-by-side panels). The GL always renders the exact output crop into each surface, so
 * what you see is what each file contains. Encoder drain happens on separate threads.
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
    // The Android Surface currently bound to each preview EGL window. Tracked so a layout toggle that
    // only RESIZES a surface (same Surface object) does not destroy/recreate it -> zero black frames.
    private var previewASurface: Surface? = null
    private var previewBSurface: Surface? = null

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
                pendingA?.let { previewA = safeWindow(it); previewASurface = it }
                pendingB?.let { previewB = safeWindow(it); previewBSurface = it }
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

    /**
     * Attach the two live preview surfaces (A = portrait/back, B = landscape/front). Idempotent per
     * slot: if the same Surface object is passed again (e.g. a SurfaceView resize on layout toggle),
     * the existing EGL window is kept — its size is re-queried each frame in makeCurrent — so the
     * camera/GL pipeline keeps running with no black frames. Only a genuinely new Surface recreates.
     */
    fun setPreviewSurfaces(a: Surface?, b: Surface?) {
        if (!::handler.isInitialized) { pendingA = a; pendingB = b; return }
        handler.post {
            if (a !== previewASurface) {
                previewA?.release(); previewA = null; previewASurface = a
                previewA = safeWindow(a)
            }
            if (b !== previewBSurface) {
                previewB?.release(); previewB = null; previewBSurface = b
                previewB = safeWindow(b)
            }
        }
    }

    fun setEncoderSurfaces(portraitSurface: Surface?, landscapeSurface: Surface?) {
        if (!::handler.isInitialized) return
        handler.post {
            portrait?.release(); portrait = null
            landscape?.release(); landscape = null
            portrait = safeWindow(portraitSurface)
            landscape = safeWindow(landscapeSurface)
        }
    }

    /** Create an EGL window only for a live Surface + context; never throws (returns null otherwise). */
    private fun safeWindow(surface: Surface?): WindowSurface? {
        val c = core ?: return null
        if (surface == null || !surface.isValid) return null
        return runCatching { WindowSurface(c, surface) }.getOrNull()
    }

    // Frame pacing: this runs on the GL thread, driven directly by SurfaceTexture.onFrameAvailable
    // (one draw per captured frame, no polling). Each output's eglPresentationTimeANDROID is set to
    // the frame timestamp — the sensor timestamp for previews, and the recorder-clock-mapped PTS for
    // encoders — so SurfaceFlinger / MediaCodec pace frames steadily with no stutter.
    private fun drawFrame() {
        val prog = program ?: return
        val st = backSt ?: return
        val c = core ?: return
        try {
            // Guarantee a valid current context for updateTexImage even if the previous frame's
            // preview window was destroyed by a Compose resize/toggle (else native crash on some HALs).
            c.makePbufferCurrent()
            if (runCatching { st.updateTexImage() }.isFailure) return
            st.getTransformMatrix(backMat)
            val ts = st.timestamp
            val p = params
            val frontReady = p.frontBackMode && frontSt != null
            if (frontReady) {
                frontSt?.let { runCatching { it.updateTexImage() }; it.getTransformMatrix(frontMat) }
            }

            val pts = clock?.pts(ts)
            if (pts != null) {
                portrait?.let { drawBack(it, prog, p.portraitCrop, p.rotationPortrait, p, pts, tracker = false) }
                if (frontReady) {
                    landscape?.let { drawFront(it, prog, p, pts) }
                } else if (p.landscapeEnabled) {
                    // 16:9 file = the FULL upright frame (same rotation as the proven-correct 9:16 main)
                    // center-cropped to 16:9 in screen space by drawBack's UV fit. This is bulletproof
                    // across HALs (no sensor-space crop/rotation ambiguity) and keeps the wide landscape
                    // FOV (full sensor height horizontally) with identical proportions to the portrait.
                    landscape?.let { drawBack(it, prog, TexTransform.FULL, p.rotationPortrait, p, pts, tracker = false) }
                }
            }
            // Live previews (always, independent of recording AND of whether the landscape FILE is
            // enabled — the PiP/Split mini always shows the 16:9 crop so the layout never goes blank).
            // The zoom tracker rides on the main portrait view (A); the 16:9 / front mini (B) never
            // carries it, so the two never collide.
            previewA?.let { drawBack(it, prog, p.portraitCrop, p.rotationPortrait, p, ts, tracker = p.trackerActive) }
            if (frontReady) {
                previewB?.let { drawFront(it, prog, p, ts) }
            } else {
                // Same bulletproof 16:9 path as the encoder: full upright frame -> screen-space center
                // crop to the viewport aspect. Never squashed, identical proportions to the 9:16 main.
                previewB?.let { drawBack(it, prog, TexTransform.FULL, p.rotationPortrait, p, ts, tracker = false) }
            }
        } catch (e: Exception) {
            onError?.invoke("Render error: ${e.message}")
        } finally {
            // Never leave a (possibly destroyed) preview window current between frames.
            runCatching { c.makePbufferCurrent() }
        }
    }

    /** Draw a back-camera crop filling the surface (the surface is shaped to the output aspect). */
    private fun drawBack(win: WindowSurface, prog: FrameProgram, crop: CropGeometry.Rect,
                         rotation: Int, p: RenderParams, pts: Long, tracker: Boolean) {
        if (!win.makeCurrent()) return   // surface destroyed/resized -> skip this frame, never crash
        GLES20.glViewport(0, 0, win.width, win.height)
        GLES20.glDisable(GLES20.GL_SCISSOR_TEST)
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        // Exact center-crop UV scaling: compute the crop's SCREEN-space aspect using the effective
        // on-screen rotation (shader + any ST-baked quarter-turn), then cover-fit it to the viewport so
        // the image is never stretched/squashed — circles stay round in both 9:16 and 16:9.
        val baked = Orientation.stHasBakedRotation(backMat)
        val aspectRot = Orientation.aspectRotation(rotation, baked, p.rotationOffset)
        val inputAspect = CropGeometry.screenAspect(crop, p.sensorW, p.sensorH, aspectRot)
        val (uvX, uvY) = CropGeometry.coverUvScale(inputAspect, win.width.toFloat() / win.height.toFloat())
        val tex = TexTransform.build(backMat, crop, rotation, p.glScale, p.eisDx, p.eisDy, p.rollDeg, p.mirror, p.eisInset, p.rotationOffset, uvX, uvY)
        prog.draw(backTex, tex, 1f / p.sensorW, 1f / p.sensorH, p.sharpen, p.blur, false, 0f)
        if (tracker) drawTracker(prog, win, p)
        win.swap(pts)
    }

    /** Draw the front camera filling the surface (Front/Back second file/preview). */
    private fun drawFront(win: WindowSurface, prog: FrameProgram, p: RenderParams, pts: Long) {
        if (!win.makeCurrent()) return
        GLES20.glViewport(0, 0, win.width, win.height)
        GLES20.glDisable(GLES20.GL_SCISSOR_TEST)
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        val baked = Orientation.stHasBakedRotation(frontMat)
        val aspectRot = Orientation.aspectRotation(p.frontRotation, baked, p.rotationOffset)
        val inputAspect = CropGeometry.screenAspect(TexTransform.FULL, 1280, 720, aspectRot)
        val (uvX, uvY) = CropGeometry.coverUvScale(inputAspect, win.width.toFloat() / win.height.toFloat())
        val tex = TexTransform.build(frontMat, TexTransform.FULL, p.frontRotation, 1f, 0f, 0f, 0f, p.frontMirror, 0f, p.rotationOffset, uvX, uvY)
        prog.draw(frontTex, tex, 1f / 1280f, 1f / 720f, 0f, 0f, false, 0f)
        win.swap(pts)
    }

    /**
     * Zoom mini viewfinder (preview only, never recorded): the 1x wide feed in a TOP-RIGHT inset with
     * a live tracking box marking the zoomed region. Appears at >=15x. Upper-right keeps it clear of
     * the 16:9 / front PiP mini, which sits middle-right above the zoom bar.
     */
    private fun drawTracker(prog: FrameProgram, win: WindowSurface, p: RenderParams) {
        val margin = (win.width * 0.04f).toInt().coerceAtLeast(8)
        val bw = (win.width * 0.30f).toInt()
        val bh = (bw * p.sensorW.toFloat() / p.sensorH.toFloat()).toInt()   // upright sensor aspect
        val x = win.width - bw - margin                                   // top-right in GL coords
        // Sit ~12% down from the surface top so the tracker clears the translucent top bar (the
        // full-screen main extends behind it) and stays well above the middle-right PiP mini.
        val topMargin = (win.height * 0.12f).toInt().coerceAtLeast(margin)
        val y = win.height - bh - topMargin
        GLES20.glEnable(GLES20.GL_SCISSOR_TEST)
        GLES20.glScissor(x, y, bw, bh)
        GLES20.glViewport(x, y, bw, bh)
        // Wide (1x) feed, cover-fit to the inset so it is never distorted.
        val baked = Orientation.stHasBakedRotation(backMat)
        val aspectRot = Orientation.aspectRotation(p.rotationPortrait, baked, p.rotationOffset)
        val inAspect = CropGeometry.screenAspect(TexTransform.FULL, p.sensorW, p.sensorH, aspectRot)
        val (uvX, uvY) = CropGeometry.coverUvScale(inAspect, bw.toFloat() / bh.toFloat())
        val tex = TexTransform.build(backMat, TexTransform.FULL, p.rotationPortrait, 1f, 0f, 0f, 0f, p.mirror, 0f, p.rotationOffset, uvX, uvY)
        prog.draw(backTex, tex, 1f / p.sensorW, 1f / p.sensorH, 0f, 0f, false, 0f)
        // Crisp yellow target rectangle marking the zoomed region. Its size scales INVERSELY with zoom
        // (frac = 1/zoom): a clearly smaller box at 100x than at 15x, so the user sees what they aim at.
        val frac = p.trackerZoomFraction.coerceIn(0.01f, 1f)
        val boxW = (bw * frac).toInt().coerceAtLeast(6)
        val boxH = (bh * frac).toInt().coerceAtLeast(6)
        val bx = x + (bw - boxW) / 2
        val by = y + (bh - boxH) / 2
        val t = (bw * 0.012f).toInt().coerceIn(2, 4)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        // Yellow frame (full alpha for a crisp edge).
        solidRect(prog, bx, by + boxH - t, boxW, t, 1f, 0.92f, 0.20f, 1f)   // top
        solidRect(prog, bx, by, boxW, t, 1f, 0.92f, 0.20f, 1f)               // bottom
        solidRect(prog, bx, by, t, boxH, 1f, 0.92f, 0.20f, 1f)               // left
        solidRect(prog, bx + boxW - t, by, t, boxH, 1f, 0.92f, 0.20f, 1f)    // right
        // Small center target dot.
        val dot = t.coerceAtLeast(2)
        solidRect(prog, x + (bw - dot) / 2, y + (bh - dot) / 2, dot, dot, 1f, 0.92f, 0.20f, 1f)
        GLES20.glDisable(GLES20.GL_BLEND)
        GLES20.glDisable(GLES20.GL_SCISSOR_TEST)
    }

    private fun solidRect(prog: FrameProgram, x: Int, y: Int, w: Int, h: Int, r: Float, g: Float, b: Float, a: Float) {
        GLES20.glViewport(x, y, w, h)
        prog.drawSolid(r, g, b, a)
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
