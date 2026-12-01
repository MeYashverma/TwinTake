package com.twintake.camera.record

import android.media.MediaCodec
import android.media.MediaFormat
import android.media.MediaMuxer
import java.nio.ByteBuffer

/**
 * Thread-safe MediaMuxer wrapper. The muxer may only start once every expected track has been
 * added (video format arrives asynchronously from the encoder; audio from the AAC encoder).
 * Video drain threads and the audio thread all write here concurrently.
 */
class Muxer(muxer: MediaMuxer, private var expectedTracks: Int) {

    private val muxer = muxer
    private val lock = Any()
    private var addedTracks = 0
    private var started = false
    private var stopped = false
    var failed = false
        private set

    /** Returns the track index, or -1 if the muxer already failed. */
    fun addTrack(format: MediaFormat): Int = synchronized(lock) {
        if (failed || stopped) return -1
        val index = try {
            muxer.addTrack(format)
        } catch (e: Exception) {
            failed = true
            return -1
        }
        addedTracks++
        if (addedTracks >= expectedTracks && !started) {
            try {
                muxer.start()
                started = true
            } catch (e: Exception) {
                failed = true
            }
        }
        index
    }

    /** Drop the audio expectation (mic failed) so the muxer can start with video alone. */
    fun setExpectedTracks(n: Int) {
        synchronized(lock) {
            if (stopped || failed) return
            expectedTracks = n
            if (addedTracks >= expectedTracks && !started) {
                try { muxer.start(); started = true } catch (e: Exception) { failed = true }
            }
        }
    }

    fun writeSample(track: Int, buffer: ByteBuffer, info: MediaCodec.BufferInfo) {
        synchronized(lock) {
            if (!started || stopped || failed || track < 0) return
            try {
                muxer.writeSampleData(track, buffer, info)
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
            runCatching { muxer.release() }
        }
    }

    val isStarted: Boolean get() = synchronized(lock) { started }
}
