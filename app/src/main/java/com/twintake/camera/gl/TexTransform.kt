package com.twintake.camera.gl

import android.opengl.Matrix
import com.twintake.camera.domain.CropGeometry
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
    ): FloatArray {
        val theta = Math.toRadians((rotationDeg + rollDeg).toDouble())
        val c = cos(theta).toFloat()
        val s = sin(theta).toFloat()
        val wc = crop.width * glScale
        val hc = crop.height * glScale
        val cx = (crop.left + crop.right) / 2f
        val cy = (crop.top + crop.bottom) / 2f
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
