package com.twintake.camera.record

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface

/**
 * Surface-input H.265/H.264 encoder with its own drain thread. Frames arrive from the GL thread
 * via the input surface (PTS already set by eglPresentationTimeANDROID); this thread only drains
 * encoded buffers into the muxer. Clean stop = signalEndOfInputStream + drain to EOS.
 */
class VideoEncoder(
    mime: String,
    width: Int,
    height: Int,
    bitRate: Int,
    fps: Int,
    private val muxer: Muxer,
) {
    private val codec: MediaCodec = MediaCodec.createEncoderByType(mime)
    val inputSurface: Surface
    private var track = -1
    private val bufferInfo = MediaCodec.BufferInfo()
    private lateinit var drainThread: HandlerThread
    private lateinit var drainHandler: Handler
    @Volatile private var stopping = false
    @Volatile var failed = false
        private set
    var onError: ((String) -> Unit)? = null

    init {
        val format = MediaFormat.createVideoFormat(mime, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, bitRate)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            // The GL pipeline already bakes the upright orientation into the pixels (sensor orientation
            // + display rotation + front mirror, or the SurfaceTexture's pre-baked rotation). The stored
            // frame is therefore display-ready, so the MP4 rotation hint MUST be 0 — a non-zero value
            // would make players rotate the already-upright video a second time (sideways/upside-down).
            setInteger(MediaFormat.KEY_ROTATION, 0)
            // LOW-LATENCY STARTUP (P1, Iter16): the first 4K keyframe can take seconds on a mid-range
            // SoC; while it is produced the input BufferQueue fills and eglSwapBuffers blocks the GL
            // thread, which then drops live camera frames (the "skipped opening"). Minimize encoder
            // buffering / B-frame reordering so the first frame flows ASAP and fewer frames are lost.
            setInteger(MediaFormat.KEY_PRIORITY, 0)                 // realtime priority
            setInteger(MediaFormat.KEY_LATENCY, 1)                  // buffer at most ~1 frame
            setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0)             // no B-frame reorder delay (API 29+)
            // Hint the codec to sustain at least the target rate (helps 4K allocate realtime resources).
            runCatching { setInteger(MediaFormat.KEY_OPERATING_RATE, fps) }
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                runCatching { setInteger(MediaFormat.KEY_LOW_LATENCY, 1) }
            }
        }
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        inputSurface = codec.createInputSurface()
        codec.start()
        // Emit the first IDR immediately instead of waiting for the GOP scheduler, so the opening
        // frame is a keyframe as soon as the first surface buffer arrives (4K warm-up, P1).
        runCatching {
            codec.setParameters(android.os.Bundle().apply {
                putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0)
            })
        }
    }

    fun startDrain() {
        drainThread = HandlerThread("TwinTake-Enc").apply { start() }
        drainHandler = Handler(drainThread.looper)
        drainHandler.post { drainLoop() }
    }

    private var firstOutLogged = false
    private val drainStartNs = System.nanoTime()

    private fun drainLoop() {
        while (true) {
            try {
                val index = codec.dequeueOutputBuffer(bufferInfo, 10_000)
                when {
                    index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        track = muxer.addTrack(codec.outputFormat, isVideo = true)
                    }
                    index >= 0 -> {
                        val buffer = codec.getOutputBuffer(index)
                        if (buffer != null && bufferInfo.size > 0 && track >= 0) {
                            if (!firstOutLogged) {
                                firstOutLogged = true
                                android.util.Log.i(
                                    "TwinTakeRec",
                                    "encoder first out ptsUs=${bufferInfo.presentationTimeUs} key=${bufferInfo.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME != 0} " +
                                        "sinceDrainMs=${(System.nanoTime() - drainStartNs) / 1_000_000}",
                                )
                            }
                            buffer.position(bufferInfo.offset)
                            buffer.limit(bufferInfo.offset + bufferInfo.size)
                            muxer.writeSample(track, buffer, bufferInfo)
                        }
                        codec.releaseOutputBuffer(index, false)
                        if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                    }
                }
            } catch (e: Exception) {
                failed = true
                onError?.invoke("Encoder error: ${e.message}")
                break
            }
        }
        drainThread.quitSafely()
    }

    /** Request EOS; the drain loop finishes asynchronously. */
    fun signalEnd() {
        if (stopping) return
        stopping = true
        runCatching { codec.signalEndOfInputStream() }
    }

    /** Blocks until the drain thread has finished (call after signalEnd). */
    fun awaitStopped() {
        if (::drainThread.isInitialized) {
            runCatching { drainThread.join(5_000) }
        }
    }

    fun release() {
        runCatching { codec.stop() }
        runCatching { codec.release() }
        runCatching { inputSurface.release() }
    }
}
