package com.twintake.camera.domain

/**
 * Trim math for the review screen. Trimming copies samples between sync frames (no re-encode),
 * so the effective start snaps to the previous keyframe; the UI shows the requested range and
 * the copy honors it. These helpers keep the range sane and decide sample inclusion.
 */
object TrimPlan {

    const val MIN_TRIM_US = 500_000L // half a second minimum so a trim is never a degenerate file

    data class Range(val startUs: Long, val endUs: Long) {
        val durationUs: Long get() = endUs - startUs
        val isFullClip: Boolean get() = startUs <= 0
    }

    fun normalize(startUs: Long, endUs: Long, durationUs: Long): Range {
        val dur = durationUs.coerceAtLeast(0)
        var s = startUs.coerceIn(0, dur)
        var e = endUs.coerceIn(0, dur)
        if (e - s < MIN_TRIM_US) {
            // Preserve the user's start when possible; otherwise anchor to the end.
            e = (s + MIN_TRIM_US).coerceAtMost(dur)
            s = (e - MIN_TRIM_US).coerceAtLeast(0)
        }
        return Range(s, e)
    }

    /** A sample belongs in the trimmed file when its PTS lies in [start, end). */
    fun includeSample(ptsUs: Long, range: Range): Boolean =
        ptsUs >= range.startUs && ptsUs < range.endUs

    /** PTS rebased so the trimmed file starts at zero. */
    fun rebasePts(ptsUs: Long, range: Range): Long = (ptsUs - range.startUs).coerceAtLeast(0)
}
