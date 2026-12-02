package com.twintake.camera.domain

/**
 * Pure start-synchronization origin anchor for the recorder muxer (P3).
 *
 * The shared time origin is the first VIDEO sample actually written. Every sample's presentation
 * timestamp is shifted by that constant origin so the file begins at PTS 0 on the first real frame
 * with audio aligned. This is a constant shift (re-anchoring), never per-frame stretching: real-time
 * motion, frame intervals and total duration are preserved. Samples that precede the first video
 * frame (audio lead-in with no picture, or a negative shifted PTS) are dropped.
 */
class PtsAnchor {
    /** The first video PTS (microseconds); -1 until the first video sample arrives. */
    var originUs: Long = -1L
        private set

    /** Record the first video sample's PTS as the origin (idempotent). */
    fun onVideo(ptsUs: Long) {
        if (originUs < 0) originUs = ptsUs
    }

    /**
     * Map a sample PTS to the anchored timeline. Returns null when the sample must be dropped:
     * no video frame has defined the origin yet, or the sample lies before the first video frame.
     */
    fun map(ptsUs: Long): Long? {
        if (originUs < 0) return null
        val p = ptsUs - originUs
        return if (p < 0) null else p
    }

    val hasOrigin: Boolean get() = originUs >= 0
}
