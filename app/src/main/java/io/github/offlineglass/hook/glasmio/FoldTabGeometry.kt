package io.github.offlineglass.hook.glasmio

import kotlin.math.roundToInt

/** Same rounding for accessible hit slots and the moving artwork, including overlapping tabs. */
internal class FoldTabGeometry(val width: Int, val height: Int, val tabWidth: Int, val count: Int) {
    private val item = tabWidth.coerceAtMost(width.coerceAtLeast(1))
    private val step = if (count > 1) (width - item).toFloat() / (count - 1) else 0f

    fun start(index: Int): Int = maxOf(
        (index * step).roundToInt(),
        if (index == 0) 0 else (item * .5f + (index - .5f) * step).roundToInt(),
    )

    fun end(index: Int): Int = minOf(
        (index * step).roundToInt() + item,
        if (index == count - 1) width else (item * .5f + (index + .5f) * step).roundToInt(),
    )

    fun shiftFrom(expanded: FoldTabGeometry, index: Int): Float =
        center(index) - expanded.center(index) + (expanded.width - width) * .5f

    fun center(index: Int): Float = when (index) {
        0 -> tabWidth * .5f
        count - 1 -> end(index) - tabWidth * .5f
        else -> (start(index) + end(index)) * .5f
    }
}
