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
 * Rotation convention: positive degrees rotate sampling counter-clockwise in GL texture space;
 * the SurfaceTexture matrix supplies the buffer Y-flip. Sign may need a per-device-class flip
 * after on-device verification (see docs/TESTING.md) — the structure is orientation-agnostic.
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
    ): FloatArray {
        // Remove any rotation the SurfaceTexture transform already applies (pre-rotating HALs),
        // so standard and pre-rotated devices both end up upright. Horizon roll is added on top.
        val upright = Orientation.effectiveRotation(rotationDeg, Orientation.stRotationDegrees(st))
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

        val out = FloatArray(16)
        Matrix.multiplyMM(out, 0, st, 0, a, 0)
        return out
    }

    val FULL = CropGeometry.Rect(0f, 0f, 1f, 1f)
}
