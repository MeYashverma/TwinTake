package com.twintake.camera.domain

/** Take filenames: TT_<project>_<take>_<P|L>[_yyyyMMdd_HHmmss].mp4 — stable, sortable, safe. */
object FileNaming {

    private val UNSAFE = Regex("[^\\p{L}\\p{N} ._\\-]")

    fun sanitizeProject(name: String): String {
        val cleaned = name.trim().replace(UNSAFE, "").replace(Regex("\\s+"), " ")
        return cleaned.ifEmpty { "Untitled" }.take(40)
    }

    fun takeFileBase(project: String, takeNumber: Int, portrait: Boolean, timestamp: String?): String {
        val p = sanitizeProject(project).replace(' ', '_')
        val fmt = if (portrait) "P" else "L"
        val suffix = if (timestamp != null) "_$timestamp" else ""
        return "TT_${p}_${takeNumber.toString().padStart(3, '0')}_$fmt$suffix"
    }

    fun takeFileName(project: String, takeNumber: Int, portrait: Boolean, timestamp: String?): String =
        takeFileBase(project, takeNumber, portrait, timestamp) + ".mp4"

    /** yyyyMMdd_HHmmss from epoch millis, UTC-independent (uses the device default zone). */
    fun timestamp(epochMillis: Long, zone: java.util.TimeZone = java.util.TimeZone.getDefault()): String {
        val cal = java.util.Calendar.getInstance(zone)
        cal.timeInMillis = epochMillis
        return String.format(
            "%04d%02d%02d_%02d%02d%02d",
            cal.get(java.util.Calendar.YEAR),
            cal.get(java.util.Calendar.MONTH) + 1,
            cal.get(java.util.Calendar.DAY_OF_MONTH),
            cal.get(java.util.Calendar.HOUR_OF_DAY),
            cal.get(java.util.Calendar.MINUTE),
            cal.get(java.util.Calendar.SECOND),
        )
    }

    fun trimmedFileName(original: String): String =
        original.removeSuffix(".mp4") + "_trim.mp4"
}
