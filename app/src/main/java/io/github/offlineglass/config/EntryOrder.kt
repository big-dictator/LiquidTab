package io.github.offlineglass.config

// Only move slots present in both lists. Preserve automatic actions and new slots.
internal fun orderedEntries(indices: List<Int>, saved: String): List<Int> {
    if (saved.isEmpty() || indices.size < 2) return indices
    val movable = saved.split(',').mapNotNull { it.toIntOrNull() }.distinct().filter { it in indices }
    val iterator = movable.iterator()
    return indices.map { if (it in movable) iterator.next() else it }
}
