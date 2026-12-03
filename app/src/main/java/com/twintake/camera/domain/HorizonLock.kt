package com.twintake.camera.domain

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Full-range Horizon Lock geometry (Iteration 25, Priority 1).
 *
 * Samsung "Super Steady with Horizontal Lock" and vivo "360° Horizon Level Stabilization" keep the
 * recorded horizon level through a COMPLETE device rotation by counter-rotating a crop window inside a
 * larger sensor buffer (Samsung uses the full 8K sensor as the buffer for a 4K window). The price is a
 * dynamic crop that grows with the roll angle. This object computes that crop exactly, so the renderer
 * can zoom the cover viewport by just enough that the rotated output window NEVER exposes black corners
 * — at any angle, including upside-down and full 360° rolls.
 *
 * Model: the upright sensor image is a rectangle of aspect [imageAspect] (w/h). The output window has
 * aspect [outputAspect]. Holding the horizon level means the window stays axis-aligned in the WORLD frame
 * while the image is rotated by the device roll θ. The largest window of the output aspect that fits inside
 * the image rotated by θ is the classic "largest inscribed axis-aligned rectangle in a rotated rectangle":
 *
 *   image half-size A = imageAspect/2, B = 1/2 (height normalized to 1)
 *   window half-size x = r·y, r = outputAspect
 *   a corner (x,y) lies inside the rotated image iff its projection on each image axis is within A,B:
 *       x·|cosθ| + y·|sinθ| ≤ A      and      x·|sinθ| + y·|cosθ| ≤ B
 *   ⇒ y_max(θ) = min( A/(r·c+s), B/(r·s+c) ),  c=|cosθ|, s=|sinθ|
 *
 * The cover viewport already fits the window at θ=0 (y_max(0)); the extra zoom needed at θ is
 *   cropScale(θ) = y_max(0) / y_max(θ)  ≥ 1.
 *
 * This is pure and unit-tested. It does NOT clamp the angle — the roll itself is continuous (LevelMath
 * handles the ±180 wrap); only the crop responds to the angle. The renderer applies the roll in screen
 * space (SamplerRoll, isotropic) and multiplies the viewport by this scale.
 */
object HorizonLock {

    /**
     * Multiplicative zoom (≥ 1) the cover viewport needs so the horizon-locked output window of
     * [outputAspect] stays fully covered by the upright image of [imageAspect] when rolled by [rollDeg].
     * 1.0 at θ=0 (and every multiple of 180°); grows toward a worst case at an intermediate angle
     * (≈60° for a 16:9 window from a 4:3 sensor). Symmetric in ±θ and 180°-periodic. Safe for any real angle.
     */
    fun cropScale(imageAspect: Float, outputAspect: Float, rollDeg: Float): Float {
        val a = if (imageAspect > 0f) imageAspect else 1f
        val r = if (outputAspect > 0f) outputAspect else 1f
        val halfW = a / 2f
        val halfH = 0.5f
        val th = Math.toRadians(rollDeg.toDouble())
        val c = abs(cos(th)).toFloat()
        val s = abs(sin(th)).toFloat()
        val base = min(halfW / r, halfH)                       // θ = 0 fit
        val cur = min(halfW / (r * c + s), halfH / (r * s + c)) // θ fit
        if (cur <= 1e-6f) return 1f
        return (base / cur).coerceAtLeast(1f)
    }

    /**
     * Worst-case crop over a full rotation (the maximum of [cropScale] across all angles). The distinct
     * (|cos|,|sin|) pairs all occur within 0..90°, so sampling that quadrant captures the true maximum.
     * Used to advertise the operating cost / decide whether a configuration is worth offering.
     */
    fun maxCropScale(imageAspect: Float, outputAspect: Float): Float {
        var worst = 1f
        var deg = 0f
        while (deg <= 90f) {
            worst = maxOf(worst, cropScale(imageAspect, outputAspect, deg))
            deg += 0.5f
        }
        return worst
    }

    /**
     * Fraction of the upright image's LINEAR dimension the output window keeps at [rollDeg]
     * (1/cropScale, in (0,1]). Area fraction is this squared. Handy for an honest "field of view" hint.
     */
    fun linearFraction(imageAspect: Float, outputAspect: Float, rollDeg: Float): Float =
        1f / cropScale(imageAspect, outputAspect, rollDeg)

    /**
     * Whether full horizon lock is worth offering for this geometry given a [maxCrop] budget (e.g. 2.0 =
     * never zoom more than 2×). A 16:9 window from a 4:3 sensor peaks at ~1.53×, so it is comfortably
     * inside a 2× budget; a square window from a very wide sensor could exceed it and should be gated.
     */
    fun isSupported(imageAspect: Float, outputAspect: Float, maxCrop: Float = 2.0f): Boolean =
        maxCropScale(imageAspect, outputAspect) <= maxCrop

    /**
     * Geometric coverage check (used by tests): true when every corner of the output window — sized to
     * the inscribed rectangle at [rollDeg] — lies inside the upright image rotated by [rollDeg]. Proves
     * the crop never exposes black. Image height normalized to 1.
     */
    fun covers(imageAspect: Float, outputAspect: Float, rollDeg: Float): Boolean {
        val a = if (imageAspect > 0f) imageAspect else 1f
        val r = if (outputAspect > 0f) outputAspect else 1f
        val halfW = a / 2f
        val halfH = 0.5f
        val th = Math.toRadians(rollDeg.toDouble())
        val c = abs(cos(th)).toFloat()
        val s = abs(sin(th)).toFloat()
        val y = min(halfW / (r * c + s), halfH / (r * s + c))
        val x = r * y
        // Rotate each window corner into the image frame and test both axis projections (with a tiny eps).
        val ct = cos(th).toFloat(); val st = sin(th).toFloat()
        val eps = 1e-3f
        for (sx in floatArrayOf(-1f, 1f)) for (sy in floatArrayOf(-1f, 1f)) {
            val px = sx * x; val py = sy * y
            val u = px * ct + py * st
            val v = -px * st + py * ct
            if (abs(u) > halfW + eps || abs(v) > halfH + eps) return false
        }
        return true
    }
}
