package io.github.offlineglass.hook.glasmio

import kotlin.math.ceil

// GlasmioHairlineFactory draws .30 dp outside the lens. Include the antialias
// fringe, then round to even pixels to preserve the half-resolution sample grid.
internal fun contactHairlinePadding(density: Float): Int =
    (ceil(.30f * density + 1f).toInt() + 1) and -2

/**
 * Extra pixels on BOTH ends of a material axis. Keep the original viewport while
 * folding inside the host. When a press crosses either edge, reserve a whole
 * step so that moving the platter between the two edges doesn't resize the layer.
 * An even offset preserves the sampling phase of Glasmio's half-size capture.
 */
internal fun contactOutset(start: Float, end: Float, extent: Int, stepPx: Int): Int {
    val overflow = maxOf(-start, end - extent)
    if (extent <= 0 || overflow <= 0f || !overflow.isFinite()) return 0
    val step = (stepPx.coerceAtLeast(1) + 1) and -2
    return ceil(overflow / step).toInt() * step
}
