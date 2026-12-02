package com.twintake.camera.domain

object TimeFormat {

    /** Recording timer: m:ss under an hour, h:mm:ss above. */
    fun timer(seconds: Long): String {
        val s = seconds.coerceAtLeast(0)
        val h = s / 3600
        val m = (s % 3600) / 60
        val sec = s % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
    }

    /** Remaining-recording estimate above the shutter: "20h 23 min", "48 min", "<1 min". */
    fun storageDuration(seconds: Long): String {
        val s = seconds.coerceAtLeast(0)
        val h = s / 3600
        val m = (s % 3600) / 60
        return when {
            h > 0 -> "${h}h ${m} min"
            m > 0 -> "${m} min"
            else -> "<1 min"
        }
    }

    /** Trim/scrub position: m:ss.t (tenths) for frame-ish precision without a timecode font. */
    fun scrub(micros: Long): String {
        val us = micros.coerceAtLeast(0)
        val totalSeconds = us / 1_000_000
        val tenths = (us % 1_000_000) / 100_000
        val m = totalSeconds / 60
        val s = totalSeconds % 60
        return "%d:%02d.%d".format(m, s, tenths)
    }
}
