package com.twintake.camera.domain

/**
 * Encoder bitrate targets and the live storage-time estimate shown above the shutter.
 * Numbers are conservative "visually transparent" targets for phone footage; HEVC gets ~35%
 * off the H.264 target at the same quality.
 */
object Bitrates {

    const val AUDIO_BPS = 192_000
    private const val HEVC_FACTOR = 0.65f
    private const val STORAGE_SAFETY = 0.95

    fun videoBps(resolution: Resolution, fps: Int, hevc: Boolean): Int {
        val base = when (resolution) {
            Resolution.HD -> when {
                fps >= 60 -> 20_000_000
                fps <= 24 -> 10_000_000
                else -> 12_000_000
            }
            Resolution.UHD4K -> when {
                fps >= 60 -> 80_000_000
                fps <= 24 -> 40_000_000
                else -> 48_000_000
            }
        }
        return if (hevc) (base * HEVC_FACTOR).toInt() else base
    }

    fun totalBps(portrait: Resolution, landscape: Resolution?, fps: Int, hevc: Boolean, audio: Boolean): Int {
        var sum = videoBps(portrait, fps, hevc)
        if (landscape != null) sum += videoBps(landscape, fps, hevc)
        if (audio) sum += AUDIO_BPS
        return sum
    }

    /** Seconds of recording left on the volume, given free bytes and the active format. */
    fun remainingSeconds(
        freeBytes: Long,
        portrait: Resolution,
        landscape: Resolution?,
        fps: Int,
        hevc: Boolean,
        audio: Boolean,
    ): Long {
        val bps = totalBps(portrait, landscape, fps, hevc, audio)
        if (bps <= 0) return 0
        return ((freeBytes.toDouble() * STORAGE_SAFETY) * 8.0 / bps).toLong()
    }
}
