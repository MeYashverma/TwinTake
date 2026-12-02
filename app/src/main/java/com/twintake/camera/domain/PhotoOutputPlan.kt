package com.twintake.camera.domain

/** One aspect output of a photo shutter: the 9:16 portrait or the 16:9 landscape, with its filename. */
data class PhotoOutputSpec(
    val portrait: Boolean,
    val fileName: String,
    val format: PhotoFormat,
)

/**
 * The complete plan for ONE shutter press. Both aspect outputs are generated from the SAME full-res
 * sensor frame; the plan only names them and records the format/style/original-preservation policy.
 * A single take number is shared by the P+L pair (and the optional RAW), via ProjectRepository.
 */
data class PhotoOutputPlan(
    val project: String,
    val takeNumber: Int,
    val outputs: List<PhotoOutputSpec>,
    val rawFileName: String?,
    /** True only when a non-neutral style is applied AND the user keeps originals. */
    val keepOriginal: Boolean,
    val style: StyleGrade,
    val timestamp: String?,
) {
    val hasPortrait: Boolean get() = outputs.any { it.portrait }
    val hasLandscape: Boolean get() = outputs.any { !it.portrait }
}

object PhotoOutputPlanner {

    fun plan(
        project: String,
        takeNumber: Int,
        aspects: PhotoAspects,
        format: PhotoFormat,
        rawEnabled: Boolean,
        keepOriginal: Boolean,
        style: StyleGrade,
        withDateTime: Boolean,
        epochMillis: Long,
        zone: java.util.TimeZone = java.util.TimeZone.getDefault(),
    ): PhotoOutputPlan {
        val ts = if (withDateTime) FileNaming.timestamp(epochMillis, zone) else null
        val outputs = mutableListOf<PhotoOutputSpec>()
        if (aspects.portrait) {
            outputs += PhotoOutputSpec(true, FileNaming.photoFileName(project, takeNumber, true, ts, format.ext), format)
        }
        if (aspects.landscape) {
            outputs += PhotoOutputSpec(false, FileNaming.photoFileName(project, takeNumber, false, ts, format.ext), format)
        }
        val rawName = if (rawEnabled) FileNaming.rawFileName(project, takeNumber, ts) else null
        // Preserve a separate un-graded original only when a style actually changes the image.
        val keepOrig = keepOriginal && !style.isNeutral
        return PhotoOutputPlan(project, takeNumber, outputs, rawName, keepOrig, style, ts)
    }
}
