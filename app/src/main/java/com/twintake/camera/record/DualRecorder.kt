package com.twintake.camera.record

import android.media.MediaMuxer
import android.os.ParcelFileDescriptor
import com.twintake.camera.domain.Bitrates
import com.twintake.camera.domain.Resolution
import com.twintake.camera.gl.FrameClock
import java.io.FileDescriptor

/** Where a recording is written: a pending MediaStore item (FD) or an app-private path. */
sealed class OutputTarget {
    data class Fd(val descriptor: ParcelFileDescriptor) : OutputTarget()
    data class Path(val path: String) : OutputTarget()
}

data class RecordingResult(val success: Boolean, val error: String?)

enum class RecorderState { IDLE, RECORDING, PAUSED, STOPPING }

/**
 * Orchestrates two surface-input video encoders + one shared AAC encoder into two MP4 files.
 * Implements FrameClock so the GL thread asks it for each frame's PTS (and timelapse dropping).
 * Pause/resume works by accumulating a paused-duration offset — the top ContentCam review request.
 */
class DualRecorder(
    private val portraitRes: Resolution,
    private val landscapeRes: Resolution?,
    private val fps: Int,
    private val hevc: Boolean,
    private val portraitTarget: OutputTarget,
    private val landscapeTarget: OutputTarget?,
    private val timelapseSpeed: Int = 1,   // 1 = realtime; >1 = timelapse factor, audio off
    private val frontBack: Boolean = false, // true: second file is the front camera (also 9:16)
    private val realtimeClock: Boolean = false, // sensor timestamps are boottime (REALTIME), not nanoTime
) : FrameClock {

    /**
     * The clock that matches the camera sensor timestamps. Video PTS is derived from sensor timestamps;
     * audio must be stamped on the SAME clock or (audioNs - t0) goes negative on REALTIME devices and every
     * audio sample is dropped (silent recordings). Pause/elapsed use it too so all bases agree.
     */
    private fun nowNs(): Long =
        if (realtimeClock) android.os.SystemClock.elapsedRealtimeNanos() else System.nanoTime()

    private val audioEnabled = timelapseSpeed <= 1
    private val mime = if (hevc) "video/hevc" else "video/avc"

    private var portraitMuxer: Muxer? = null
    private var landscapeMuxer: Muxer? = null
    private var portraitEncoder: VideoEncoder? = null
    private var landscapeEncoder: VideoEncoder? = null
    private var audio: AudioCapture? = null

    @Volatile var state: RecorderState = RecorderState.IDLE
        private set
    @Volatile private var t0Ns = 0L
    @Volatile private var pausedNs = 0L
    @Volatile private var pauseStartNs = 0L
    @Volatile private var lastEncodedNs = 0L
    @Volatile private var encodedIndex = 0L
    @Volatile private var lastVideoPts = -1L
    private var dbgFrames = 0
    private var dbgPrevPts = 0L
    // P1 startup diagnostics: record-button time, first-frame delay, and first-90 interval statistics
    // so a slow 4K warmup / dropped opening is MEASURED and reported, never hidden by the PTS anchor.
    private var startNs = 0L
    private var totalVideoFrames = 0L
    private var dbgMinGap = Long.MAX_VALUE
    private var dbgMaxGap = 0L
    private var dbgSumGap = 0L
    private var dbgIrregular = 0
    private val timelapseIntervalNs = if (timelapseSpeed > 1) 1_000_000_000L * timelapseSpeed / fps else 0L

    var onLevel: ((AudioLevel) -> Unit)? = null
    var onError: ((String) -> Unit)? = null
    // GL frame-drop stats (set by the ViewModel at stop) so the take summary reports genuine capture
    // drops alongside the encoded frame count (P1). -1 = not available.
    @Volatile var glDroppedFrames = -1L
    @Volatile var glConsumedFrames = -1L

    val portraitSurface get() = portraitEncoder?.inputSurface
    val landscapeSurface get() = landscapeEncoder?.inputSurface

    fun start() {
        check(state == RecorderState.IDLE) { "already started" }
        startNs = nowNs()
        android.util.Log.i(
            "TwinTakeRec",
            "REC start portrait=$portraitRes landscape=$landscapeRes fps=$fps hevc=$hevc " +
                "timelapse=$timelapseSpeed frontBack=$frontBack realtimeClock=$realtimeClock startNs=$startNs",
        )
        try {
            val tracks = if (audioEnabled) 2 else 1
            portraitMuxer = Muxer(createMuxer(portraitTarget), tracks)
            val (pw, ph) = sizeFor(portraitRes, portrait = true)
            portraitEncoder = VideoEncoder(mime, pw, ph, Bitrates.videoBps(portraitRes, fps, hevc), fps, portraitMuxer!!)
                .also { it.onError = { onError?.invoke(it) }; it.startDrain() }

            if (landscapeRes != null && landscapeTarget != null) {
                landscapeMuxer = Muxer(createMuxer(landscapeTarget), tracks)
                // Front/Back: the second file is the front camera, framed 9:16 like the first.
                val (lw, lh) = sizeFor(landscapeRes, portrait = frontBack)
                landscapeEncoder = VideoEncoder(mime, lw, lh, Bitrates.videoBps(landscapeRes, fps, hevc), fps, landscapeMuxer!!)
                    .also { it.onError = { onError?.invoke(it) }; it.startDrain() }
            }

            if (audioEnabled) {
                val muxers = listOfNotNull(portraitMuxer, landscapeMuxer)
                val capture = AudioCapture(muxers, ::audioPtsUs, { onLevel?.invoke(it) }, ::nowNs)
                capture.onError = { onError?.invoke(it) }
                if (capture.start()) {
                    audio = capture
                } else {
                    // Mic unavailable: don't leave muxers waiting for an audio track that never comes.
                    muxers.forEach { it.setExpectedTracks(1) }
                }
            }
            state = RecorderState.RECORDING
        } catch (e: Exception) {
            onError?.invoke("Couldn't start recording: ${e.message}")
            cleanupFailed()
        }
    }

    private fun createMuxer(target: OutputTarget): MediaMuxer = when (target) {
        is OutputTarget.Fd -> MediaMuxer(target.descriptor.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        is OutputTarget.Path -> MediaMuxer(target.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    }

    private fun sizeFor(res: Resolution, portrait: Boolean): Pair<Int, Int> {
        val uhd = res == Resolution.UHD4K
        return if (portrait) com.twintake.camera.domain.CropGeometry.portraitSize(uhd)
        else com.twintake.camera.domain.CropGeometry.landscapeSize(uhd)
    }

    // ---- FrameClock (called on the GL thread) ----
    override fun pts(sensorTimestampNs: Long): Long? {
        if (state == RecorderState.IDLE || state == RecorderState.STOPPING) return null
        if (timelapseSpeed > 1) {
            if (t0Ns == 0L) { t0Ns = sensorTimestampNs; lastEncodedNs = sensorTimestampNs; return 0L }
            if (sensorTimestampNs - lastEncodedNs < timelapseIntervalNs) return null
            lastEncodedNs = sensorTimestampNs
            return encodedIndex++ * 1_000_000_000L / fps
        }
        if (state == RecorderState.PAUSED) return null
        // Shared time origin = first valid video frame; audio stamps against the same t0 (audioPtsUs).
        if (t0Ns == 0L) {
            t0Ns = sensorTimestampNs; lastVideoPts = -1L
            // Startup delay = record-button -> first frame that can actually be encoded. A large value
            // here means the opening was lost to encoder warmup (REPORTED, not hidden by the anchor).
            android.util.Log.i("TwinTakeRec", "first video frame delayMs=${(sensorTimestampNs - startNs) / 1_000_000} sensorTs=$sensorTimestampNs")
        }
        var p = sensorTimestampNs - t0Ns - pausedNs
        if (p < 0) p = 0
        // Strictly-monotonic PTS: a duplicate/backwards timestamp at startup makes MediaMuxer produce
        // discontinuous timing that players render as fast-forward/skips. Nudge duplicates by +1us (no
        // stretching of real motion); never emit a non-increasing PTS.
        if (lastVideoPts >= 0 && p <= lastVideoPts) p = lastVideoPts + 1_000
        lastVideoPts = p
        totalVideoFrames++
        if (dbgFrames < 90) {
            dbgFrames++
            val gapUs = (p - dbgPrevPts) / 1000
            android.util.Log.i("TwinTakeRec", "v#$dbgFrames ts=$sensorTimestampNs ptsUs=${p / 1000} dUs=$gapUs")
            if (dbgFrames > 1) {
                val periodUs = 1_000_000L / fps
                dbgMinGap = minOf(dbgMinGap, gapUs); dbgMaxGap = maxOf(dbgMaxGap, gapUs); dbgSumGap += gapUs
                if (gapUs > periodUs * 3 / 2) dbgIrregular++
            }
            if (dbgFrames == 90) {
                val n = 89L
                android.util.Log.i(
                    "TwinTakeRec",
                    "first90 intervals us: min=$dbgMinGap max=$dbgMaxGap avg=${dbgSumGap / n} irregular=$dbgIrregular (period=${1_000_000L / fps})",
                )
            }
            dbgPrevPts = p
        }
        return p
    }

    private fun audioPtsUs(audioNs: Long): Long? {
        if (!audioEnabled || state != RecorderState.RECORDING || t0Ns == 0L) return null
        val us = (audioNs - t0Ns - pausedNs) / 1_000
        return if (us < 0) null else us
    }

    fun pause() {
        if (state == RecorderState.RECORDING && timelapseSpeed <= 1) {
            pauseStartNs = nowNs()
            state = RecorderState.PAUSED
        }
    }

    fun resume() {
        if (state == RecorderState.PAUSED) {
            pausedNs += nowNs() - pauseStartNs
            state = RecorderState.RECORDING
        }
    }

    fun elapsedSeconds(): Long {
        if (t0Ns == 0L) return 0
        val pausedNow = if (state == RecorderState.PAUSED) nowNs() - pauseStartNs else 0
        return ((nowNs() - t0Ns - pausedNs - pausedNow) / 1_000_000_000L).coerceAtLeast(0)
    }

    /** Stops cleanly, finalizing both files. Blocks until encoders drain. */
    fun stop(): RecordingResult {
        if (state == RecorderState.IDLE) return RecordingResult(false, "not recording")
        state = RecorderState.STOPPING
        audio?.stop()
        portraitEncoder?.signalEnd()
        landscapeEncoder?.signalEnd()
        portraitEncoder?.awaitStopped()
        landscapeEncoder?.awaitStopped()

        val failed = portraitEncoder?.failed == true || landscapeEncoder?.failed == true ||
            portraitMuxer?.failed == true || landscapeMuxer?.failed == true
        portraitMuxer?.stop()
        landscapeMuxer?.stop()
        portraitEncoder?.release()
        landscapeEncoder?.release()
        closeFd(portraitTarget)
        landscapeTarget?.let { closeFd(it) }
        // Take summary (P1): actual duration vs expected frame count, plus genuine GL capture drops.
        // A 10s @30fps take should encode ~300 frames; a shortfall is REPORTED here, never hidden.
        val durMs = if (t0Ns != 0L) (nowNs() - t0Ns - pausedNs) / 1_000_000 else 0L
        val expected = durMs * fps / 1000
        android.util.Log.i(
            "TwinTakeRec",
            "REC stop durationMs=$durMs videoFrames=$totalVideoFrames expected~$expected " +
                "glConsumed=$glConsumedFrames glDropped=$glDroppedFrames failed=$failed",
        )
        state = RecorderState.IDLE
        return if (failed) RecordingResult(false, "Recording failed mid-take") else RecordingResult(true, null)
    }

    private fun cleanupFailed() {
        runCatching { audio?.stop() }
        runCatching { portraitEncoder?.release() }
        runCatching { landscapeEncoder?.release() }
        runCatching { portraitMuxer?.stop() }
        runCatching { landscapeMuxer?.stop() }
        closeFd(portraitTarget)
        landscapeTarget?.let { closeFd(it) }
        state = RecorderState.IDLE
    }

    private fun closeFd(target: OutputTarget) {
        if (target is OutputTarget.Fd) runCatching { target.descriptor.close() }
    }
}
