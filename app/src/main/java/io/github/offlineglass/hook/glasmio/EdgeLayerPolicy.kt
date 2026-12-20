package io.github.offlineglass.hook.glasmio

internal fun statusStripOverlap(statusBottom: Int, contentTop: Int): Int =
    (statusBottom - contentTop).coerceIn(0, statusBottom.coerceAtLeast(0))

/** Index after removing the old strip. Recompute against direct children only,
 * so page replacement or a newly detached button cannot invert the order.
 * A second edge (old host being disposed) is neither page nor control. */
internal inline fun edgeInsertionIndex(
    hostIndex: Int, current: Int, isControl: (Int) -> Boolean, isOtherEdge: (Int) -> Boolean,
): Int {
    var afterPage = 0
    for (index in 0 until hostIndex) {
        if (index == current) continue
        if (isOtherEdge(index)) {
            if (index < current) afterPage = index + 1
            continue
        }
        if (isControl(index)) break
        afterPage = if (current in 0 until index) index else index + 1
    }
    return afterPage
}
