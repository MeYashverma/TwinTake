package com.twintake.camera.record

import android.media.MediaCodec
import android.media.MediaFormat
import android.media.MediaMuxer
import java.nio.ByteBuffer

/**
 * Thread-safe MediaMuxer wrapper. The muxer may only start once every expected track has been
 * added (video format arrives asynchronously from the encoder; audio from the AAC encoder).
 * Video drain threads and the audio thread all write here concurrently.
 *
 * STARTUP SYNC (P3): the shared time origin is re-anchored to the FIRST video sample actually
 * written. At 4K the encoder can drop/lag its first frames during warmup, so the first encoded
 * video frame may carry a large PTS while audio started near the GL origin — an initial A/V offset
 * that players render as a fast-forwarded/skipped opening. Subtracting the first video PTS from
 * every sample (video AND audio) makes the file begin at PTS 0 on the first real frame with audio
 * aligned. This is a constant origin shift, NOT timestamp stretching: real-time motion and duration
 * are preserved. Audio that precedes the first video frame is trimmed (it has no picture anyway).
 */
class Muxer(muxer: MediaMuxer, private var expectedTracks: Int) {

    private val muxer = muxer
    private val lock = Any()
    private var addedTracks = 0
    private var started = false
    private var stopped = false
    private var videoTrack = -1
    private val anchor = com.twintake.camera.domain.PtsAnchor()
    private var droppedPreStart = 0L
    private var droppedAudioLead = 0L
    private var loggedFirst = false
    var failed = false
        private set

    /** Returns the track index, or -1 if the muxer already failed. [isVideo] marks the video track
     *  whose first sample defines the shared start origin. */
    fun addTrack(format: MediaFormat, isVideo: Boolean = false): Int = synchronized(lock) {
        if (failed || stopped) return -1
        val index = try {
            muxer.addTrack(format)
        } catch (e: Exception) {
            failed = true
            return -1
        }
        if (isVideo) videoTrack = index
        addedTracks++
        maybeStart()
        index
    }

    private fun maybeStart() {
        if (addedTracks >= expectedTracks && !started) {
            try {
                muxer.start()
                started = true
                android.util.Log.i("TwinTakeRec", "muxer.start tracks=$addedTracks")
            } catch (e: Exception) {
                failed = true
            }
        }
    }

    /** Drop the audio expectation (mic failed) so the muxer can start with video alone. */
    fun setExpectedTracks(n: Int) {
        synchronized(lock) {
            if (stopped || failed) return
            expectedTracks = n
            maybeStart()
        }
    }

    fun writeSample(track: Int, buffer: ByteBuffer, info: MediaCodec.BufferInfo) {
        synchronized(lock) {
            if (stopped || failed || track < 0) return
            if (!started) { droppedPreStart++; return }
            // Anchor the origin to the first video sample actually written.
            if (track == videoTrack && !anchor.hasOrigin) {
                anchor.onVideo(info.presentationTimeUs)
                android.util.Log.i("TwinTakeRec", "first video ptsUs=${anchor.originUs} (origin shift); preStartDrops=$droppedPreStart")
            }
            val pts = anchor.map(info.presentationTimeUs)
            if (pts == null) { droppedAudioLead++; return }   // audio lead-in before the first video frame
            val copy = MediaCodec.BufferInfo().apply {
                set(info.offset, info.size, pts, info.flags)
            }
            if (!loggedFirst && track == videoTrack) {
                loggedFirst = true
                android.util.Log.i("TwinTakeRec", "first muxed video ptsUs=$pts keyframe=${info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME != 0}")
            }
            try {
                muxer.writeSampleData(track, buffer, copy)
            } catch (e: Exception) {
                failed = true
            }
        }
    }

    fun stop() {
        synchronized(lock) {
            if (stopped) return
            stopped = true
            if (started && !failed) {
                runCatching { muxer.stop() }
            }
            android.util.Log.i("TwinTakeRec", "muxer.stop anchorUs=${anchor.originUs} preStartDrops=$droppedPreStart audioLeadDrops=$droppedAudioLead")
            runCatching { muxer.release() }
        }
    }

    val isStarted: Boolean get() = synchronized(lock) { started }
}
