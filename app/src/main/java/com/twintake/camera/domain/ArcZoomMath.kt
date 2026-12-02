package com.twintake.camera.domain

import kotlin.math.ln
import kotlin.math.exp
import kotlin.math.abs

/**
 * Geometry for the curved ("3D circular") zoom ruler (Iteration 17, Huawei-style arc). The value is
 * mapped logarithmically to a dial parameter t in [0,1] (same feel as the linear dial), then laid out
 * along a shallow concave-up arc: the centre of the ruler sits lowest and the ends curve upward, so
 * the tick row reads as a segment of a large circle. Pure + unit-tested; the Compose canvas only draws
 * what these helpers return.
 */
object ArcZoomMath {

    /** Log-scale zoom -> dial t in [0,1]. */
    fun zoomToT(zoom: Float, min: Float, max: Float): Float {
        val lo = min.coerceAtLeast(0.1f)
        val hi = max.coerceAtLeast(lo * 1.01f)
        val z = zoom.coerceIn(lo, hi)
        return (ln(z / lo) / ln(hi / lo)).coerceIn(0f, 1f)
    }

    /** Dial t in [0,1] -> log-scale zoom. */
    fun tToZoom(t: Float, min: Float, max: Float): Float {
        val lo = min.coerceAtLeast(0.1f)
        val hi = max.coerceAtLeast(lo * 1.01f)
        return lo * exp(t.coerceIn(0f, 1f) * ln(hi / lo))
    }

    /** t in [0,1] -> horizontal unit u in [-1,1] (left..right). */
    fun tToU(t: Float): Float = (t.coerceIn(0f, 1f) * 2f) - 1f

    /**
     * Vertical position of the arc baseline at horizontal unit u in [-1,1]. Concave-up valley:
     * centre (u=0) is lowest (centerY + sag), ends (u=±1) rise to centerY. [sag] is the arc depth in
     * pixels. Never exceeds centerY + sag, so ticks stay inside the widget.
     */
    fun arcY(u: Float, centerY: Float, sag: Float): Float {
        val c = u.coerceIn(-1f, 1f)
        return centerY + sag * (1f - c * c)
    }

    /** A tick on the ruler: horizontal unit, whether it is a major (labelled) tick. */
    data class Tick(val u: Float, val major: Boolean)

    /**
     * Evenly spaced minor ticks with a major every [majorEvery]. [count] is the number of minor
     * intervals. Returns count+1 ticks spanning u=-1..1.
     */
    fun ticks(count: Int = 40, majorEvery: Int = 5): List<Tick> {
        val n = count.coerceAtLeast(2)
        val every = majorEvery.coerceAtLeast(1)
        return (0..n).map { i -> Tick(tToU(i.toFloat() / n), i % every == 0) }
    }

    /** Label anchor (horizontal unit) for a preset zoom on the log ruler. */
    fun labelU(zoom: Float, min: Float, max: Float): Float = tToU(zoomToT(zoom, min, max))

    /** Whether a zoom is close enough to a preset to highlight its label. */
    fun isActive(zoom: Float, preset: Float): Boolean = abs(zoom - preset) < preset * 0.06f + 0.05f
}
