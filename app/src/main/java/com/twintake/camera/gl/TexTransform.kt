package com.twintake.camera.gl

import android.opengl.Matrix
import com.twintake.camera.domain.CropGeometry
import com.twintake.camera.domain.Orientation
import kotlin.math.cos
import kotlin.math.sin

/**
 * Builds the sampler transform that maps the unit output quad to sensor texture coordinates:
 * output-orientation rotation + horizon roll about the crop center, optional mirror, digital-zoom
 * scale, EIS shift, then the SurfaceTexture's own buffer transform.
 *
 * Rotation convention: positive degrees rotate the image clockwise on screen. The SurfaceTexture
 * matrix supplies the buffer Y-flip (the quad UVs are standard 0..1, no manual `1 - v`). When the
 * ST matrix already contains the sensor orientation (pre-rotating HAL) we do NOT add it again.
 */
object TexTransform {

    fun build(
        st: FloatArray,
        crop: CropGeometry.Rect,
        rotationDeg: Int,
        glScale: Float,
        eisDx: Float,
        eisDy: Float,
        rollDeg: Float,
        mirror: Boolean,
        eisInset: Float = 0f,
        calibration: Int = 0,
        uvScaleX: Float = 1f,
        uvScaleY: Float = 1f,
    ): FloatArray {
        // Use the ST transform as-is when it already carries the sensor orientation; otherwise apply
        // the desired upright rotation. The user calibration offset is always added. Horizon roll on top.
        val upright = Orientation.appliedRotation(rotationDeg, Orientation.stHasBakedRotation(st), calibration)
        val theta = Math.toRadians((upright + rollDeg).toDouble())
        val c = cos(theta).toFloat()
        val s = sin(theta).toFloat()
        // Reserve headroom so the EIS warp / horizon roll never samples outside the buffer.
        val region = if (eisInset > 0f) crop.inset(eisInset) else crop
        val wc = region.width * glScale
        val hc = region.height * glScale
        val cx = (region.left + region.right) / 2f
        val cy = (region.top + region.bottom) / 2f
        val sign = if (mirror) -1f else 1f

        // sx = sign*wc*(c*(x-.5) - s*(y-.5)) + cx + eisDx
        // sy = hc*(s*(x-.5) + c*(y-.5)) + cy + eisDy
        val a = FloatArray(16)
        a[0] = sign * wc * c
        a[1] = hc * s
        a[4] = -sign * wc * s
        a[5] = hc * c
        a[10] = 1f
        a[12] = cx - 0.5f * sign * wc * c + 0.5f * sign * wc * s + eisDx
        a[13] = cy - 0.5f * hc * s - 0.5f * hc * c + eisDy
        a[15] = 1f

        // Exact center-crop UV scaling (CropGeometry.coverUvScale): scale the output quad about 0.5 in
        // SCREEN space so the displayed image fills the viewport with 1:1 proportions (cover, never
        // stretch). Applied first (to the quad), before rotation/zoom/EIS and the ST buffer transform.
        val mapped = if (uvScaleX != 1f || uvScaleY != 1f) {
            val sMat = FloatArray(16)
            sMat[0] = uvScaleX; sMat[5] = uvScaleY; sMat[10] = 1f; sMat[15] = 1f
            sMat[12] = 0.5f * (1f - uvScaleX)
            sMat[13] = 0.5f * (1f - uvScaleY)
            val a2 = FloatArray(16)
            Matrix.multiplyMM(a2, 0, a, 0, sMat, 0)
            a2
        } else a

        val out = FloatArray(16)
        Matrix.multiplyMM(out, 0, st, 0, mapped, 0)
        return out
    }

    val FULL = CropGeometry.Rect(0f, 0f, 1f, 1f)
}
