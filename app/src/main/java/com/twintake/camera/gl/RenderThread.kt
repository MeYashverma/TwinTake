package com.twintake.camera.gl

import android.graphics.SurfaceTexture
import android.opengl.GLES20
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import com.twintake.camera.domain.CropGeometry
import com.twintake.camera.domain.EisMath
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
    /** Whether the back SurfaceTexture transform bakes the sensor rotation (pre-rotating HAL). The
     *  ViewModel reads this so tap-to-focus uses the same effective rotation the shader applies. */
    @Volatile var backBakedRotation: Boolean = false
        private set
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

    /**
     * Atomically attach the encoder windows AND start the recorder clock in ONE GL-thread message, so
     * no drawFrame can advance the time origin between the two (the surfaces are valid before the clock
     * is visible). This anchors t0 to the first frame actually drawn to a valid encoder (P3).
     */
    fun beginRecording(frameClock: FrameClock, portraitSurface: Surface?, landscapeSurface: Surface?) {
        if (!::handler.isInitialized) { clock = frameClock; return }
        handler.post {
            portrait?.release(); portrait = null
            landscape?.release(); landscape = null
            portrait = safeWindow(portraitSurface)
            landscape = safeWindow(landscapeSurface)
            clock = frameClock
        }
    }

    /** Stop the clock and detach encoder windows in one message (clean teardown ordering). */
    fun endRecording() {
        if (!::handler.isInitialized) { clock = null; return }
        handler.post {
            clock = null
            portrait?.release(); portrait = null
            landscape?.release(); landscape = null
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
            backBakedRotation = Orientation.stHasBakedRotation(backMat)
            val ts = st.timestamp
            val p = params
            val frontReady = p.frontBackMode && frontSt != null
            if (frontReady) {
                frontSt?.let { runCatching { it.updateTexImage() }; it.getTransformMatrix(frontMat) }
            }

            // Only advance the recorder clock (which anchors the shared time origin) when an encoder
            // window is actually valid, so t0 = the first frame that can really be encoded — not a frame
            // consumed while the encoder surfaces were still attaching (P3 startup sync).
            val encReady = portrait?.isValid == true || landscape?.isValid == true
            val pts = if (encReady) clock?.pts(ts) else null
            if (pts != null) {
                // 9:16 file: full upright frame clipped left/right to 9:16 (true squares, tall framing).
                portrait?.let { drawCoverClip(it, prog, p, pts) }
                if (frontReady) {
                    landscape?.let { drawFront(it, prog, p, pts) }
                } else if (p.landscapeEnabled) {
                    // 16:9 file: full upright frame clipped top/bottom to 16:9 (wide framing, WYSIWYG).
                    landscape?.let { drawCoverClip(it, prog, p, pts) }
                }
            }
            // Live previews (always, independent of recording AND of whether the landscape FILE is
            // enabled — the PiP/Split mini always shows the 16:9 crop so the layout never goes blank).
            // The zoom tracker rides on the main portrait view (A); the 16:9 / front mini (B) never
            // carries it, so the two never collide.
            // 9:16 main: full upright frame clipped left/right (never squeezed sideways); tracker rides here.
            previewA?.let { drawCoverClip(it, prog, p, ts, tracker = p.trackerActive) }
            if (frontReady) {
                previewB?.let { drawFront(it, prog, p, ts) }
            } else {
                // 16:9 mini/Split: same guaranteed path, clipped top/bottom to the wide window.
                previewB?.let { drawCoverClip(it, prog, p, ts) }
            }
        } catch (e: Exception) {
            onError?.invoke("Render error: ${e.message}")
        } finally {
            // Never leave a (possibly destroyed) preview window current between frames.
            runCatching { c.makePbufferCurrent() }
        }
    }

    /**
     * Unified back-camera output for BOTH the 9:16 main/encoder and the 16:9 mini/Split/encoder —
     * GUARANTEED undistorted (squares stay true squares in both), ContentCam-style framing.
     *
     * Renders the FULL sensor frame upright into a VIRTUAL viewport whose aspect matches that upright
     * frame, then lets GL clip the overflow to the window. The window's own aspect decides the crop:
     *  - 9:16 window (narrower than the upright frame) -> crops LEFT/RIGHT, keeps the full tall vertical
     *    view (never squeezes the wide feed sideways).
     *  - 16:9 window (wider) -> crops TOP/BOTTOM, keeps the full wide horizontal view.
     * Because the virtual viewport aspect == the content's actual upright aspect, the image is never
     * stretched; the clip only removes the longer axis. The upright aspect comes from screenAspect with
     * the same rotation the proven 16:9 view uses. No UV scaling — viewport geometry + clipping. The
     * overflow also means EIS warp/roll edges fall outside the window, so no black corners leak in.
     */
    private fun drawCoverClip(win: WindowSurface, prog: FrameProgram, p: RenderParams, pts: Long, tracker: Boolean = false) {
        if (!win.makeCurrent()) return
        GLES20.glDisable(GLES20.GL_SCISSOR_TEST)
        GLES20.glViewport(0, 0, win.width, win.height)
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        // Upright full-frame aspect (w/h). Same rotation path as the proven 16:9 view.
        val baked = Orientation.stHasBakedRotation(backMat)
        val aspectRot = Orientation.aspectRotation(p.rotationPortrait, baked, p.rotationOffset)
        val fullAspect = CropGeometry.screenAspect(TexTransform.FULL, p.sensorW, p.sensorH, aspectRot)
        // "Cover" virtual viewport: match the content aspect and overflow the window on the longer axis,
        // centered, so GL clips a true center crop (left/right for 9:16, top/bottom for 16:9).
        val windowAspect = win.width.toFloat() / win.height.toFloat()
        var vw: Int
        var vh: Int
        if (fullAspect < windowAspect) { vw = win.width; vh = (vw / fullAspect).toInt().coerceAtLeast(win.height) }
        else { vh = win.height; vw = (vh * fullAspect).toInt().coerceAtLeast(win.width) }
        // Edge guard: the cover viewport overflows the window on ONE axis only, so EIS shift / horizon
        // roll (or the sensor's optical-black border columns, which the full-width 16:9 view samples)
        // could expose cleared black on the exact axis. Multiply BOTH axes by a uniform overscan sized
        // to the current warp+roll so the window always stays inside the live image — no black bars or
        // corners on any edge, while keeping true 1:1 proportions (uniform scale, aspect unchanged).
        val guardInset = maxOf(p.eisInset, EisMath.EDGE_GUARD_INSET)
        val overscan = EisMath.coverOverscan(p.eisDx, p.eisDy, p.rollDeg, fullAspect, guardInset)
        vw = (vw * overscan).toInt().coerceAtLeast(win.width)
        vh = (vh * overscan).toInt().coerceAtLeast(win.height)
        val vx = (win.width - vw) / 2
        val vy = (win.height - vh) / 2
        GLES20.glViewport(vx, vy, vw, vh)
        // Full frame, same rotation/zoom/EIS (uvScale defaults to 1): the virtual viewport already matches
        // the content aspect, so neither view can be stretched or squeezed. guardInset also hides the
        // sensor's border columns/rows so the 16:9 mini fills its rounded box edge-to-edge.
        val tex = TexTransform.build(backMat, TexTransform.FULL, p.rotationPortrait, p.glScale, p.eisDx, p.eisDy, p.rollDeg, p.mirror, guardInset, p.rotationOffset)
        prog.draw(backTex, tex, 1f / p.sensorW, 1f / p.sensorH, p.sharpen, p.blur, false, 0f)
        if (tracker) {
            val shaderRot = Orientation.appliedRotation(p.rotationPortrait, baked, p.rotationOffset)
            drawTracker(prog, win, p, fullAspect, overscan, guardInset, shaderRot, aspectRot)
        }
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
    private fun drawTracker(
        prog: FrameProgram, win: WindowSurface, p: RenderParams,
        fullAspect: Float, overscan: Float, guardInset: Float, shaderRot: Int, aspectRot: Int,
    ) {
        val margin = (win.width * 0.04f).toInt().coerceAtLeast(8)
        val bw = (win.width * 0.30f).toInt()
        val bh = (bw * p.sensorW.toFloat() / p.sensorH.toFloat()).toInt()   // fixed 3:4 inset (matches ZoomTrackerFrame)
        val x = win.width - bw - margin                                   // top-right in GL coords
        // Sit ~12% down from the surface top so the map clears the translucent top bar and stays well
        // above the middle-right PiP mini.
        val topMargin = (win.height * 0.12f).toInt().coerceAtLeast(margin)
        val y = win.height - bh - topMargin
        GLES20.glEnable(GLES20.GL_SCISSOR_TEST)
        GLES20.glScissor(x, y, bw, bh)
        GLES20.glViewport(x, y, bw, bh)
        // GENUINE wide (1x) feed: while the map is active the hardware zoom is pinned at min, so this
        // same texture is the widest live view. Cover-fit to the inset (never distorted).
        val overviewAspect = bw.toFloat() / bh.toFloat()
        val (uvX, uvY) = CropGeometry.coverUvScale(fullAspect, overviewAspect)
        val tex = TexTransform.build(backMat, TexTransform.FULL, p.rotationPortrait, 1f, 0f, 0f, 0f, p.mirror, 0f, p.rotationOffset, uvX, uvY)
        prog.draw(backTex, tex, 1f / p.sensorW, 1f / p.sensorH, 0f, 0f, false, 0f)
        // The yellow rectangle is the REAL effective primary crop, computed from the exact sampler
        // chain (guard inset, digital zoom, EIS warp, roll, cover clip, overview cover-fit). It shrinks
        // with zoom and MOVES with the actual framing shift — no centered 1/zoom box, no invented gyro
        // position. A tiny pixel floor keeps it legible at 100x; the crosshair marks the true center.
        val rect = com.twintake.camera.domain.GuideMap.effectiveCrop(
            p.sensorW, p.sensorH, shaderRot, aspectRot, p.glScale, guardInset,
            p.eisDx, p.eisDy, p.rollDeg, p.mirror,
            win.width.toFloat() / win.height.toFloat(), overscan, overviewAspect,
        )
        val boxW = (bw * rect.w).toInt().coerceAtLeast(4)
        val boxH = (bh * rect.h).toInt().coerceAtLeast(4)
        val cxp = x + (rect.cx * bw).toInt()
        val cyp = y + (rect.cy * bh).toInt()
        val bx = cxp - boxW / 2
        val by = cyp - boxH / 2
        val t = (bw * 0.018f).toInt().coerceIn(3, 5)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        // Dark halo just outside the yellow frame so the rectangle reads on BOTH bright and dark scenes.
        val o = t
        solidRect(prog, bx - o, by + boxH, boxW + 2 * o, o, 0f, 0f, 0f, 0.6f)
        solidRect(prog, bx - o, by - o, boxW + 2 * o, o, 0f, 0f, 0f, 0.6f)
        solidRect(prog, bx - o, by - o, o, boxH + 2 * o, 0f, 0f, 0f, 0.6f)
        solidRect(prog, bx + boxW, by - o, o, boxH + 2 * o, 0f, 0f, 0f, 0.6f)
        // Bright yellow frame (full alpha for a crisp, high-contrast edge).
        solidRect(prog, bx, by + boxH - t, boxW, t, 1f, 0.95f, 0.20f, 1f)   // top
        solidRect(prog, bx, by, boxW, t, 1f, 0.95f, 0.20f, 1f)               // bottom
        solidRect(prog, bx, by, t, boxH, 1f, 0.95f, 0.20f, 1f)               // left
        solidRect(prog, bx + boxW - t, by, t, boxH, 1f, 0.95f, 0.20f, 1f)    // right
        // Center crosshair at the rectangle's (dynamic) center so the aim point is unmistakable.
        val cx = cxp
        val cy = cyp
        val arm = (boxW * 0.30f).toInt().coerceAtLeast(6)
        solidRect(prog, cx - arm / 2, cy - t / 2, arm, t, 1f, 0.95f, 0.20f, 1f)   // horizontal
        solidRect(prog, cx - t / 2, cy - arm / 2, t, arm, 1f, 0.95f, 0.20f, 1f)   // vertical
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
