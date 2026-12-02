package com.twintake.camera.record

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaRecorder
import kotlin.math.abs
import kotlin.math.sqrt

/** Live audio level for the HUD meter. peak/rms are 0..1; clipping pulses the meter red. */
data class AudioLevel(val peak: Float, val rms: Float, val clipping: Boolean)

/**
 * AudioRecord PCM -> metering + AAC encode -> shared samples into every muxer. One read thread.
 * Stereo when the device allows it, mono otherwise. PTS comes from the recorder's audio clock so
 * both files stay in sync with the video (and pause/timelapse behave correctly).
 */
class AudioCapture(
    private val muxers: List<Muxer>,
    private val ptsUs: (Long) -> Long?,
    private val onLevel: (AudioLevel) -> Unit,
    private val clockNs: () -> Long = { System.nanoTime() },
) {
    private val sampleRate = 48_000
    private var channelCount = 2
    private var record: AudioRecord? = null
    private lateinit var codec: MediaCodec
    private val bufferInfo = MediaCodec.BufferInfo()
    private val tracks = mutableListOf<Int>()
    @Volatile private var running = false
    private var thread: Thread? = null
    private var audioStartNs = 0L
    private var firstAudioLogged = false
    var onError: ((String) -> Unit)? = null

    /** Returns true if capture started; false means record video-only (muxer must not wait for audio). */
    @SuppressLint("MissingPermission")
    fun start(): Boolean {
        // Try CAMCORDER then MIC, stereo then mono, so a device that rejects one combination still
        // records sound instead of silently falling back to video-only.
        var bufferSize = 0
        for ((source, mask, chans) in listOf(
            Triple(MediaRecorder.AudioSource.CAMCORDER, AudioFormat.CHANNEL_IN_STEREO, 2),
            Triple(MediaRecorder.AudioSource.CAMCORDER, AudioFormat.CHANNEL_IN_MONO, 1),
            Triple(MediaRecorder.AudioSource.MIC, AudioFormat.CHANNEL_IN_STEREO, 2),
            Triple(MediaRecorder.AudioSource.MIC, AudioFormat.CHANNEL_IN_MONO, 1),
        )) {
            val minBuf = runCatching { AudioRecord.getMinBufferSize(sampleRate, mask, AudioFormat.ENCODING_PCM_16BIT) }.getOrDefault(-1)
            if (minBuf <= 0) continue
            val rec = runCatching { AudioRecord(source, sampleRate, mask, AudioFormat.ENCODING_PCM_16BIT, minBuf * 2) }.getOrNull()
            if (rec?.state == AudioRecord.STATE_INITIALIZED) {
                record = rec; channelCount = chans; bufferSize = minBuf * 2; break
            }
            runCatching { rec?.release() }
        }
        if (record == null || bufferSize <= 0) {
            onError?.invoke("Microphone unavailable — recording without sound")
            return false
        }

        val mime = "audio/mp4a-latm"
        codec = MediaCodec.createEncoderByType(mime)
        val format = MediaFormat.createAudioFormat(mime, sampleRate, channelCount).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 192_000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, bufferSize)
        }
        return try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            record?.startRecording()
            // Verify the mic actually entered RECORDSTATE_RECORDING; never claim audio otherwise.
            if (record?.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                onError?.invoke("Microphone did not start — recording without sound")
                runCatching { codec.release() }; runCatching { record?.release() }; record = null
                return false
            }
            running = true
            audioStartNs = clockNs()
            android.util.Log.i("TwinTakeRec", "audio start rate=$sampleRate chans=$channelCount startNs=$audioStartNs")
            thread = Thread({ loop(bufferSize) }, "TwinTake-Audio").apply { start() }
            true
        } catch (e: Exception) {
            onError?.invoke("Audio encoder failed — recording without sound")
            runCatching { codec.release() }
            runCatching { record?.release() }
            record = null
            false
        }
    }

    private fun loop(bufferSize: Int) {
        val rec = record ?: return
        val samples = ShortArray(bufferSize / 2)
        while (running) {
            val read = rec.read(samples, 0, samples.size)
            if (read <= 0) continue
            meter(samples, read)
            val pts = ptsUs(clockNs())
            if (pts != null) {
                if (!firstAudioLogged) {
                    firstAudioLogged = true
                    android.util.Log.i("TwinTakeRec", "first audio ptsUs=$pts (vs video origin; lead-in trimmed by muxer if negative)")
                }
                encode(samples, read, pts)
            }
            drain(false)
        }
        // Flush: queue EOS then drain to completion.
        runCatching {
            val index = codec.dequeueInputBuffer(10_000)
            if (index >= 0) codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
        }
        drain(true)
        runCatching { codec.stop() }
        runCatching { codec.release() }
        runCatching { rec.stop() }
        runCatching { rec.release() }
    }

    private fun meter(samples: ShortArray, count: Int) {
        var peak = 0
        var sumSq = 0.0
        for (i in 0 until count) {
            val v = abs(samples[i].toInt())
            if (v > peak) peak = v
            sumSq += v.toDouble() * v
        }
        val peakN = peak / 32767f
        val rmsN = (sqrt(sumSq / count) / 32767.0).toFloat()
        onLevel(AudioLevel(peakN, rmsN, peakN >= 0.985f))
    }

    private fun encode(samples: ShortArray, count: Int, pts: Long) {
        val index = codec.dequeueInputBuffer(10_000)
        if (index < 0) return
        val buffer = codec.getInputBuffer(index) ?: return
        buffer.clear()
        for (i in 0 until count) buffer.putShort(samples[i])
        codec.queueInputBuffer(index, 0, count * 2, pts, 0)
    }

    private fun drain(toEos: Boolean) {
        while (true) {
            val index = codec.dequeueOutputBuffer(bufferInfo, if (toEos) 10_000 else 0)
            when {
                index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    tracks.clear()
                    for (m in muxers) tracks.add(m.addTrack(codec.outputFormat))
                }
                index >= 0 -> {
                    val buffer = codec.getOutputBuffer(index)
                    if (buffer != null && bufferInfo.size > 0) {
                        for (i in muxers.indices) {
                            val t = tracks.getOrElse(i) { -1 }
                            if (t >= 0) {
                                // Re-position the SHARED buffer for EVERY muxer (writeSampleData may consume
                                // it) and give each its own BufferInfo copy, so BOTH files get the full sample.
                                buffer.position(bufferInfo.offset)
                                buffer.limit(bufferInfo.offset + bufferInfo.size)
                                val copy = MediaCodec.BufferInfo().apply {
                                    set(bufferInfo.offset, bufferInfo.size, bufferInfo.presentationTimeUs, bufferInfo.flags)
                                }
                                muxers[i].writeSample(t, buffer, copy)
                            }
                        }
                    }
                    codec.releaseOutputBuffer(index, false)
                    if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                }
                else -> if (!toEos) return
            }
        }
    }

    fun stop() {
        running = false
        runCatching { thread?.join(3_000) }
    }
}
