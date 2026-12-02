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
    // Iter18 4K optimization: render the graded/zoomed back crop once to an offscreen target, then
    // cheap-blit to both encoders. Falls back to direct draws if the FBO/blit is unavailable.
    private var backTarget: FrameTarget? = null
    private var blit: BlitProgram? = null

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
    // Dedicated zoom guide-map window (P2, Iter16): a separate floating TextureView so it is clipped
    // and positioned independently of the main preview and the 16:9 / front mini. Never recorded.
    private var previewC: WindowSurface? = null
    private var portrait: WindowSurface? = null
    private var landscape: WindowSurface? = null

    // Coalesce camera-frame bursts into a single GL draw so a slow (4K) encoder swap cannot queue many
    // redundant draws (P1). One pending draw at a time; it always consumes the LATEST camera frame.
    private val drawPending = java.util.concurrent.atomic.AtomicBoolean(false)
    // Frame-drop diagnostics (P1): estimate dropped camera frames from sensor-timestamp gaps.
    @Volatile private var lastFrameTs = 0L
    @Volatile private var glDroppedFrames = 0L
    @Volatile private var glConsumedFrames = 0L
    private var dropLogFrames = 0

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
    @Volatile private var pendingC: Surface? = null
    // The Android Surface currently bound to each preview EGL window. Tracked so a layout toggle that
    // only RESIZES a surface (same Surface object) does not destroy/recreate it -> zero black frames.
    private var previewASurface: Surface? = null
    private var previewBSurface: Surface? = null
    private var previewCSurface: Surface? = null
    /** Main preview window aspect (w/h), captured each frame so the guide-map rectangle uses the exact
     *  primary crop geometry. */
    @Volatile private var mainAspect = 9f / 16f
    // Corner radii (window pixels) for the rounded floating windows, set by the Compose layout so the
    // GL content rounding matches the Compose border stroke exactly (P3). 0 = square (no rounding).
    @Volatile private var miniRadiusPx = 0f
    @Volatile private var mapRadiusPx = 0f

    /** Set the rounded-corner radii (px) for the 16:9/front mini (B) and the zoom guide map (C). */
    fun setOverlayRadii(miniPx: Float, mapPx: Float) { miniRadiusPx = miniPx; mapRadiusPx = mapPx }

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
                    setOnFrameAvailableListener({ scheduleDraw() }, handler)
                }
                backSurface = Surface(backSt)
                pendingA?.let { previewA = safeWindow(it); previewASurface = it }
                pendingB?.let { previewB = safeWindow(it); previewBSurface = it }
                pendingC?.let { previewC = safeWindow(it); previewCSurface = it }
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
                        setOnFrameAvailableListener({ scheduleDraw() }, handler)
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

    /** Attach the dedicated zoom guide-map window (P2). Idempotent per Surface, like A/B. */
    fun setPreviewSurfaceC(surface: Surface?) {
        if (!::handler.isInitialized) { pendingC = surface; return }
        handler.post {
            if (surface !== previewCSurface) {
                previewC?.release(); previewC = null; previewCSurface = surface
                previewC = safeWindow(surface)
            }
        }
    }

    /**
     * Coalesce camera-frame bursts: only one draw is queued at a time. If the GL thread is busy (e.g.
     * blocked on a 4K encoder swap), extra onFrameAvailable callbacks do NOT pile up redundant draws;
     * the single pending draw consumes the latest frame when it runs. Reduces GL load + duplicate draws
     * that previously irregularized frame pacing (P1).
     */
    private fun scheduleDraw() {
        if (drawPending.compareAndSet(false, true)) {
            handler.post {
                drawPending.set(false)
                drawFrame()
            }
        }
    }

    /** Reset GL frame-drop diagnostics at record start so counts are per-take (P1). */
    fun resetFrameStats() {
        lastFrameTs = 0L; glDroppedFrames = 0L; glConsumedFrames = 0L; dropLogFrames = 0
    }

    /** (consumed, dropped) camera-frame counts since the last reset, for the take summary (P1). */
    fun frameStats(): Pair<Long, Long> = glConsumedFrames to glDroppedFrames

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
            // Photographic Styles grade (Iter17): set once per frame; applies to all texture draws
            // (preview + encoders), never to solid overlays. Neutral grade is a no-op.
            prog.setGrade(p.style)
            // Frame-drop diagnostics (P1): a sensor-timestamp gap larger than ~1.5 frame periods means
            // intermediate camera frames were dropped (updateTexImage latches only the latest). Count
            // and log them so missing opening frames are REPORTED, never hidden by the PTS anchor.
            if (lastFrameTs != 0L && ts > lastFrameTs) {
                val gap = ts - lastFrameTs
                val period = 1_000_000_000L / p.fps.coerceAtLeast(1)
                if (gap > period * 3 / 2) {
                    val dropped = (gap / period) - 1
                    glDroppedFrames += dropped
                    if (clock != null && dropLogFrames < 30) {
                        dropLogFrames++
                        android.util.Log.w("TwinTakeRec", "GL drop ~$dropped frames gapMs=${gap / 1_000_000} (total ${glDroppedFrames})")
                    }
                }
            }
            lastFrameTs = ts
            glConsumedFrames++
            val frontReady = p.frontBackMode && frontSt != null
            if (frontReady) {
                frontSt?.let { runCatching { it.updateTexImage() }; it.getTransformMatrix(frontMat) }
            }

            // Only advance the recorder clock (which anchors the shared time origin) when an encoder
            // window is actually valid, so t0 = the first frame that can really be encoded — not a frame
            // consumed while the encoder surfaces were still attaching (P3 startup sync).
            val encReady = portrait?.isValid == true || landscape?.isValid == true
            val pts = if (encReady) clock?.pts(ts) else null
            // Live previews FIRST (Iteration 18): the live view updates before any (possibly blocking)
            // 4K encoder swap, so pressing Record never stalls the viewfinder. Encoders draw after.
            // Live previews (always, independent of recording AND of whether the landscape FILE is
            // enabled — the PiP/Split mini always shows the 16:9 crop so the layout never goes blank).
            // 9:16 main: full upright frame clipped left/right (never squeezed sideways).
            previewA?.let {
                drawCoverClip(it, prog, p, ts)
                if (it.width > 0 && it.height > 0) mainAspect = it.width.toFloat() / it.height.toFloat()
            }
            // The mini (B) is a floating rounded window in PiP: round it in GL with a transparent clear
            // so its corners are alpha-0 and reveal the main preview (P3). In Split it is a full panel
            // (radius 0 -> square, opaque). frontReady = front camera mini; else the 16:9 back crop.
            val miniR = miniRadiusPx
            if (frontReady) {
                previewB?.let { drawFront(it, prog, p, ts, rounded = miniR > 0f, radiusPx = miniR) }
            } else {
                previewB?.let { drawCoverClip(it, prog, p, ts, rounded = miniR > 0f, radiusPx = miniR) }
            }
            // Zoom guide map: a SEPARATE floating window (wide overview + yellow crop rect), never an
            // inset in the main view and never recorded. Only drawn when active (>=15x) to save GPU.
            if (p.trackerActive && !frontReady) {
                previewC?.let { drawGuideMap(it, prog, p, ts) }
            }
            // Encoders LAST (after previews). Back outputs use the offscreen-target fast path (one
            // expensive graded/zoomed pass + cheap blits); the front encoder stays direct. If the FBO
            // is unavailable, fall back to the proven direct draws so recording never breaks.
            if (pts != null) {
                val useFbo = !frontReady && ensureFbo(p) && renderBackToFbo(prog, p)
                if (useFbo) {
                    portrait?.let { blitCover(it, p, pts) }
                    if (p.landscapeEnabled) landscape?.let { blitCover(it, p, pts) }
                } else {
                    portrait?.let { drawCoverClip(it, prog, p, pts) }
                    if (frontReady) landscape?.let { drawFront(it, prog, p, pts) }
                    else if (p.landscapeEnabled) landscape?.let { drawCoverClip(it, prog, p, pts) }
                }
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
    private fun drawCoverClip(win: WindowSurface, prog: FrameProgram, p: RenderParams, pts: Long,
                              rounded: Boolean = false, radiusPx: Float = 0f) {
        if (!win.makeCurrent()) return
        GLES20.glDisable(GLES20.GL_SCISSOR_TEST)
        GLES20.glViewport(0, 0, win.width, win.height)
        // Rounded floating windows clear to TRANSPARENT so the SDF-discarded corners are alpha-0 and
        // reveal the main preview behind them (never black wedges). Full-bleed outputs clear opaque.
        if (rounded) GLES20.glClearColor(0f, 0f, 0f, 0f) else GLES20.glClearColor(0f, 0f, 0f, 1f)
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
        // Intentional crop pan (tap-to-recenter, P2): convert the upright-space offset to sensor space
        // via the shader rotation and add it to the EIS warp. Applied to preview AND encoders (WYSIWYG).
        val shaderRot = Orientation.appliedRotation(p.rotationPortrait, baked, p.rotationOffset)
        val th = Math.toRadians(shaderRot.toDouble())
        val pc = kotlin.math.cos(th).toFloat(); val ps = kotlin.math.sin(th).toFloat()
        val warpX = p.eisDx + (pc * p.panX - ps * p.panY)
        val warpY = p.eisDy + (ps * p.panX + pc * p.panY)
        val tex = TexTransform.build(backMat, TexTransform.FULL, p.rotationPortrait, p.glScale, warpX, warpY, p.rollDeg, p.mirror, guardInset, p.rotationOffset)
        prog.draw(backTex, tex, 1f / p.sensorW, 1f / p.sensorH, p.sharpen, p.blur, rounded, radiusPx, win.width.toFloat(), win.height.toFloat())
        win.swap(pts)
    }

    /** Draw the front camera filling the surface (Front/Back second file/preview). */
    private fun drawFront(win: WindowSurface, prog: FrameProgram, p: RenderParams, pts: Long,
                          rounded: Boolean = false, radiusPx: Float = 0f) {
        if (!win.makeCurrent()) return
        GLES20.glViewport(0, 0, win.width, win.height)
        GLES20.glDisable(GLES20.GL_SCISSOR_TEST)
        if (rounded) GLES20.glClearColor(0f, 0f, 0f, 0f) else GLES20.glClearColor(0f, 0f, 0f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        val baked = Orientation.stHasBakedRotation(frontMat)
        val aspectRot = Orientation.aspectRotation(p.frontRotation, baked, p.rotationOffset)
        val inputAspect = CropGeometry.screenAspect(TexTransform.FULL, 1280, 720, aspectRot)
        val (uvX, uvY) = CropGeometry.coverUvScale(inputAspect, win.width.toFloat() / win.height.toFloat())
        val tex = TexTransform.build(frontMat, TexTransform.FULL, p.frontRotation, 1f, 0f, 0f, 0f, p.frontMirror, 0f, p.rotationOffset, uvX, uvY)
        prog.draw(frontTex, tex, 1f / 1280f, 1f / 720f, 0f, 0f, rounded, radiusPx, win.width.toFloat(), win.height.toFloat())
        win.swap(pts)
    }

    /**
     * Samsung-style zoom guide map (P2, Iter16), rendered into its OWN floating window (previewC) —
     * never an inset in the main view, never recorded. Shows the GENUINE wide live scene (hardware
     * pinned at min while active; digital zoom lives only in the primary) with a prominent yellow
     * rectangle marking the EXACT primary crop. The rectangle is computed from the real sampler chain
     * (GuideMap.effectiveCrop) so it shrinks with zoom and moves with the actual crop (pan + EIS), not
     * a fabricated gyro offset. A visibility floor keeps it legible at 100x; a small center marker
     * shows the precise aim point. No grid, no dominant crosshair. Rounded in GL with a transparent
     * clear (alpha-0 corners reveal the main preview), so there are no black corners here (P3).
     */
    private fun drawGuideMap(win: WindowSurface, prog: FrameProgram, p: RenderParams, ts: Long) {
        if (!win.makeCurrent()) return
        GLES20.glDisable(GLES20.GL_SCISSOR_TEST)
        GLES20.glViewport(0, 0, win.width, win.height)
        val rounded = mapRadiusPx > 0f
        if (rounded) GLES20.glClearColor(0f, 0f, 0f, 0f) else GLES20.glClearColor(0f, 0f, 0f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        val baked = Orientation.stHasBakedRotation(backMat)
        val aspectRot = Orientation.aspectRotation(p.rotationPortrait, baked, p.rotationOffset)
        val shaderRot = Orientation.appliedRotation(p.rotationPortrait, baked, p.rotationOffset)
        val fullAspect = CropGeometry.screenAspect(TexTransform.FULL, p.sensorW, p.sensorH, aspectRot)
        val overviewAspect = win.width.toFloat() / win.height.toFloat()
        // Wide overview: full feed, no zoom/warp/pan, cover-fit to this window (never distorted).
        val (uvX, uvY) = CropGeometry.coverUvScale(fullAspect, overviewAspect)
        val wide = TexTransform.build(backMat, TexTransform.FULL, p.rotationPortrait, 1f, 0f, 0f, 0f, p.mirror, 0f, p.rotationOffset, uvX, uvY)
        prog.draw(backTex, wide, 1f / p.sensorW, 1f / p.sensorH, 0f, 0f, rounded, mapRadiusPx, win.width.toFloat(), win.height.toFloat())
        // Effective primary crop, using the SAME parameters as drawCoverClip (incl. pan + EIS warp).
        val guardInset = maxOf(p.eisInset, EisMath.EDGE_GUARD_INSET)
        val overscan = EisMath.coverOverscan(p.eisDx, p.eisDy, p.rollDeg, fullAspect, guardInset)
        val th = Math.toRadians(shaderRot.toDouble())
        val pc = kotlin.math.cos(th).toFloat(); val ps = kotlin.math.sin(th).toFloat()
        val warpX = p.eisDx + (pc * p.panX - ps * p.panY)
        val warpY = p.eisDy + (ps * p.panX + pc * p.panY)
        val rect = com.twintake.camera.domain.GuideMap.effectiveCrop(
            p.sensorW, p.sensorH, shaderRot, aspectRot, p.glScale, guardInset,
            warpX, warpY, p.rollDeg, p.mirror, mainAspect, overscan, overviewAspect,
        )
        // Pixel box with a visibility floor that PRESERVES aspect (the true crop is sub-pixel at 100x).
        var boxW = rect.w * win.width
        var boxH = rect.h * win.height
        val minLong = win.width * 0.12f
        val long = maxOf(boxW, boxH)
        if (long < minLong && long > 0f) { val f = minLong / long; boxW *= f; boxH *= f }
        val bw = boxW.toInt().coerceAtLeast(6)
        val bh = boxH.toInt().coerceAtLeast(6)
        val cxp = (rect.cx * win.width).toInt().coerceIn(bw / 2, win.width - bw / 2)
        val cyp = (rect.cy * win.height).toInt().coerceIn(bh / 2, win.height - bh / 2)
        val bx = cxp - bw / 2
        val by = cyp - bh / 2
        // Samsung-style (Iter17 reference): thin white quadrant grid + a crisp WHITE framing rectangle
        // with a subtle dark outline + a small white center dot. Clean, not a dominating grid.
        val grid = (win.width * 0.006f).toInt().coerceIn(1, 2)
        val t = (win.width * 0.016f).toInt().coerceIn(2, 5)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        // Thin white cross grid (quadrants), low alpha so the scene reads through.
        solidRect(prog, win.width / 2 - grid / 2, 0, grid, win.height, 1f, 1f, 1f, 0.45f)
        solidRect(prog, 0, win.height / 2 - grid / 2, win.width, grid, 1f, 1f, 1f, 0.45f)
        // Dark outline just outside the white frame so it reads on bright AND dark scenes.
        val o = (t * 0.8f).toInt().coerceAtLeast(1)
        solidRect(prog, bx - o, by + bh, bw + 2 * o, o, 0f, 0f, 0f, 0.7f)
        solidRect(prog, bx - o, by - o, bw + 2 * o, o, 0f, 0f, 0f, 0.7f)
        solidRect(prog, bx - o, by - o, o, bh + 2 * o, 0f, 0f, 0f, 0.7f)
        solidRect(prog, bx + bw, by - o, o, bh + 2 * o, 0f, 0f, 0f, 0.7f)
        // White framing rectangle.
        solidRect(prog, bx, by + bh - t, bw, t, 1f, 1f, 1f, 1f)
        solidRect(prog, bx, by, bw, t, 1f, 1f, 1f, 1f)
        solidRect(prog, bx, by, t, bh, 1f, 1f, 1f, 1f)
        solidRect(prog, bx + bw - t, by, t, bh, 1f, 1f, 1f, 1f)
        // Small white center dot (precise aim point) with a dark halo.
        val m = (t * 1.8f).toInt().coerceAtLeast(4)
        solidRect(prog, cxp - m / 2 - 1, cyp - m / 2 - 1, m + 2, m + 2, 0f, 0f, 0f, 0.7f)
        solidRect(prog, cxp - m / 2, cyp - m / 2, m, m, 1f, 1f, 1f, 1f)
        GLES20.glDisable(GLES20.GL_BLEND)
        win.swap(ts)
    }

    // ---- Iter18 4K FBO path (encoders only; previews stay on the proven direct path) ----

    /** Upright (rotated) sensor dims for the offscreen target. */
    private fun uprightDims(p: RenderParams): Pair<Int, Int> {
        val baked = Orientation.stHasBakedRotation(backMat)
        val aspectRot = Orientation.aspectRotation(p.rotationPortrait, baked, p.rotationOffset)
        val swap = ((aspectRot % 360) / 90) % 2 == 1
        return if (swap) p.sensorH to p.sensorW else p.sensorW to p.sensorH
    }

    /** Create/resize the offscreen target + blit program; true when the FBO path is usable. */
    private fun ensureFbo(p: RenderParams): Boolean {
        val b = blit ?: runCatching { BlitProgram().apply { init() } }.getOrNull()?.also { blit = it }
        if (b == null) return false
        val (w, h) = uprightDims(p)
        val cur = backTarget
        if (cur == null || cur.width != w || cur.height != h || !cur.isValid) {
            cur?.release()
            backTarget = FrameTarget(w, h)
        }
        return backTarget?.isValid == true
    }

    /** Render the graded/zoomed upright back crop into the offscreen target (one expensive pass). */
    private fun renderBackToFbo(prog: FrameProgram, p: RenderParams): Boolean {
        val target = backTarget ?: return false
        val c = core ?: return false
        target.bind()
        GLES20.glDisable(GLES20.GL_SCISSOR_TEST)
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        val baked = Orientation.stHasBakedRotation(backMat)
        val shaderRot = Orientation.appliedRotation(p.rotationPortrait, baked, p.rotationOffset)
        val th = Math.toRadians(shaderRot.toDouble())
        val pc = kotlin.math.cos(th).toFloat(); val ps = kotlin.math.sin(th).toFloat()
        val warpX = p.eisDx + (pc * p.panX - ps * p.panY)
        val warpY = p.eisDy + (ps * p.panX + pc * p.panY)
        val guardInset = maxOf(p.eisInset, EisMath.EDGE_GUARD_INSET)
        val tex = TexTransform.build(backMat, TexTransform.FULL, p.rotationPortrait, p.glScale, warpX, warpY, p.rollDeg, p.mirror, guardInset, p.rotationOffset)
        prog.draw(backTex, tex, 1f / p.sensorW, 1f / p.sensorH, p.sharpen, p.blur, false, 0f)
        // Restore a neutral draw target; the caller makes each encoder window current next.
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        return true
    }

    /** Cheap cover-clip blit of the offscreen target to an encoder window (no re-sampling/sharpen). */
    private fun blitCover(win: WindowSurface, p: RenderParams, pts: Long) {
        val target = backTarget ?: return
        val b = blit ?: return
        if (!win.makeCurrent()) return
        GLES20.glDisable(GLES20.GL_SCISSOR_TEST)
        GLES20.glViewport(0, 0, win.width, win.height)
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        val fullAspect = target.width.toFloat() / target.height.toFloat()
        val windowAspect = win.width.toFloat() / win.height.toFloat()
        var vw: Int; var vh: Int
        if (fullAspect < windowAspect) { vw = win.width; vh = (vw / fullAspect).toInt().coerceAtLeast(win.height) }
        else { vh = win.height; vw = (vh * fullAspect).toInt().coerceAtLeast(win.width) }
        val baked = Orientation.stHasBakedRotation(backMat)
        val aspectRot = Orientation.aspectRotation(p.rotationPortrait, baked, p.rotationOffset)
        val guardInset = maxOf(p.eisInset, EisMath.EDGE_GUARD_INSET)
        val overscan = EisMath.coverOverscan(p.eisDx, p.eisDy, p.rollDeg, fullAspect, guardInset)
        vw = (vw * overscan).toInt().coerceAtLeast(win.width)
        vh = (vh * overscan).toInt().coerceAtLeast(win.height)
        GLES20.glViewport((win.width - vw) / 2, (win.height - vh) / 2, vw, vh)
        b.draw(target.texture)
        win.swap(pts)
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
                previewA?.release(); previewB?.release(); previewC?.release(); portrait?.release(); landscape?.release()
                backTarget?.release(); backTarget = null
                blit?.release(); blit = null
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
