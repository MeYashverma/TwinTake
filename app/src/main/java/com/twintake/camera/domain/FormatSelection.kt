package com.twintake.camera.domain

/** Resolution tiers offered per format. */
enum class Resolution(val label: String) { HD("HD"), UHD4K("4K") }

enum class LensMode(val label: String) { SINGLE("Single Lens"), FRONT_BACK("Front/Back") }

/** What the user asked for in the format drawer. Landscape null = Off (single-file mode). */
data class FormatRequest(
    val portrait: Resolution = Resolution.HD,
    val landscape: Resolution? = Resolution.HD,
    val fps: Int = 30,
    val lensMode: LensMode = LensMode.SINGLE,
)

/** Probed device limits that constrain the request. */
data class FormatCapabilities(
    val supports4k: Boolean = false,
    val supports4k60: Boolean = false,
    val supports1080p60: Boolean = false,
    val concurrentFrontBack: Boolean = false,
    val concurrentMaxFps: Int = 30,
)

data class ResolvedFormats(
    val portrait: Resolution,
    val landscape: Resolution?,
    val fps: Int,
    val lensMode: LensMode,
    /** One-line explanations for every downgrade, shown as a banner. */
    val notes: List<String>,
) {
    val dualFile: Boolean get() = landscape != null
}

/**
 * Resolves a request against real capabilities. Never offers what the phone can't deliver:
 * unsupported options are downgraded with a plain-language reason (ContentCam's own rule).
 */
object FormatSelection {

    val FPS_OPTIONS = listOf(24, 30, 60)

    fun resolve(request: FormatRequest, caps: FormatCapabilities): ResolvedFormats {
        val notes = mutableListOf<String>()
        var portrait = request.portrait
        var landscape = request.landscape
        var fps = request.fps
        var lensMode = request.lensMode

        if (lensMode == LensMode.FRONT_BACK) {
            if (!caps.concurrentFrontBack) {
                lensMode = LensMode.SINGLE
                notes += "Front/Back needs a phone that supports two cameras at once — using Single Lens."
            } else {
                if (portrait == Resolution.UHD4K || landscape == Resolution.UHD4K) {
                    notes += "Front/Back records in HD — 4K is only available in Single Lens."
                }
                portrait = Resolution.HD
                // Front/Back always records both cameras as two 9:16 files, even if the
                // landscape output was switched off in Single Lens mode.
                landscape = Resolution.HD
                if (fps > caps.concurrentMaxFps) {
                    fps = caps.concurrentMaxFps
                    notes += "Front/Back is limited to ${caps.concurrentMaxFps}fps on this phone."
                }
            }
        }

        if (portrait == Resolution.UHD4K && !caps.supports4k) {
            portrait = Resolution.HD
            notes += "This phone can't record 4K — portrait set to HD."
        }
        if (landscape == Resolution.UHD4K && !caps.supports4k) {
            landscape = Resolution.HD
            notes += "This phone can't record 4K — landscape set to HD."
        }

        val any4k = portrait == Resolution.UHD4K || landscape == Resolution.UHD4K
        if (fps == 60) {
            val ok = if (any4k) caps.supports4k60 else caps.supports1080p60
            if (!ok) {
                fps = 30
                notes += if (any4k) "4K 60fps isn't supported here — recording at 30fps."
                else "60fps isn't supported here — recording at 30fps."
            }
        }
        return ResolvedFormats(portrait, landscape, fps, lensMode, notes)
    }

    /** Which drawer options should be disabled (with reason) given capabilities. */
    fun disabledOptions(caps: FormatCapabilities): Map<String, String> = buildMap {
        if (!caps.supports4k) put("4k", "4K isn't supported by this phone's camera encoder.")
        if (!caps.supports4k60) put("4k60", "4K at 60fps isn't supported on this phone.")
        if (!caps.supports1080p60) put("hd60", "60fps isn't supported on this phone.")
        if (!caps.concurrentFrontBack) put("frontback", "This phone can't run the front and back cameras together.")
    }
}
