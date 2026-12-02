package com.twintake.camera.domain

/**
 * Dual-format crop geometry.
 *
 * The camera streams its native sensor rectangle (landscape, e.g. 4032x3024). When the phone is
 * held upright (quarterTurns = 0):
 *  - the PORTRAIT file keeps the full sensor WIDTH (which becomes the vertical extent after the
 *    90-degree output rotation) and crops the height to width * 9/16;
 *  - the LANDSCAPE file keeps the full sensor HEIGHT (the horizontal extent on screen) and crops
 *    the width to height * 9/16.
 * Neither file is a crop of the other — both are crops of the sensor (ContentCam parity).
 *
 * When the phone is physically rotated to landscape (odd quarterTurns) the two roles swap so the
 * saved files stay upright relative to gravity. All rects are normalized 0..1 in sensor space.
 */
object CropGeometry {

    const val PORTRAIT_ASPECT = 9f / 16f
    const val LANDSCAPE_ASPECT = 16f / 9f

    data class Rect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
        val width: Float get() = right - left
        val height: Float get() = bottom - top

        fun inset(fraction: Float): Rect {
            val dx = width * fraction / 2f
            val dy = height * fraction / 2f
            return Rect(left + dx, top + dy, right - dx, bottom - dy)
        }

        fun scaledAboutCenter(scale: Float): Rect {
            val cx = (left + right) / 2f
            val cy = (top + bottom) / 2f
            val hw = width * scale / 2f
            val hh = height * scale / 2f
            return Rect(cx - hw, cy - hh, cx + hw, cy + hh)
        }

        fun shifted(dx: Float, dy: Float): Rect {
            val w = width
            val h = height
            var l = left + dx
            var t = top + dy
            l = l.coerceIn(0f, 1f - w)
            t = t.coerceIn(0f, 1f - h)
            return Rect(l, t, l + w, t + h)
        }
    }

    private fun centered(fullWidth: Float, fullHeight: Float, w: Float, h: Float): Rect {
        val cw = w.coerceAtMost(fullWidth)
        val ch = h.coerceAtMost(fullHeight)
        val l = (fullWidth - cw) / 2f
        val t = (fullHeight - ch) / 2f
        return Rect(l / fullWidth, t / fullHeight, (l + cw) / fullWidth, (t + ch) / fullHeight)
    }

    /** Crop that becomes the upright 9:16 file for the given device rotation. */
    fun portraitCrop(sensorW: Int, sensorH: Int, quarterTurns: Int = 0): Rect {
        val w = sensorW.toFloat()
        val h = sensorH.toFloat()
        return if (quarterTurns % 2 == 0) {
            // Full sensor width, height = width * 9/16.
            centered(w, h, w, w * PORTRAIT_ASPECT)
        } else {
            // Phone held sideways: full sensor height, width = height * 9/16.
            centered(w, h, h * PORTRAIT_ASPECT, h)
        }
    }

    /** Crop that becomes the upright 16:9 file for the given device rotation. */
    fun landscapeCrop(sensorW: Int, sensorH: Int, quarterTurns: Int = 0): Rect {
        val w = sensorW.toFloat()
        val h = sensorH.toFloat()
        return if (quarterTurns % 2 == 0) {
            centered(w, h, h * PORTRAIT_ASPECT, h)
        } else {
            centered(w, h, w, w * PORTRAIT_ASPECT)
        }
    }

    /**
     * Rotation (degrees, clockwise) to apply when drawing the crop into its output buffer so the
     * result is upright. Back camera: sensorOrientation - deviceRotation; front: + deviceRotation
     * (mirroring is handled separately in the shader).
     */
    fun outputRotation(sensorOrientation: Int, front: Boolean, quarterTurns: Int, displayRotationDeg: Int = 0): Int {
        val device = quarterTurns * 90 + displayRotationDeg
        val r = if (front) sensorOrientation + device else sensorOrientation - device
        return ((r % 360) + 360) % 360
    }

    /** Output pixel sizes for a resolution tier. */
    fun portraitSize(uhd: Boolean): Pair<Int, Int> = if (uhd) 2160 to 3840 else 1080 to 1920
    fun landscapeSize(uhd: Boolean): Pair<Int, Int> = if (uhd) 3840 to 2160 else 1920 to 1080
}
