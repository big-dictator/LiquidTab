package io.github.offlineglass.hook.navigation

/** Window-session geometry, independent of focus, listeners and Android animators. */
internal class FeedCollapseMotion {
    var progress = 0f
        private set
    var target = 0f
        private set

    fun request(collapsed: Boolean): Boolean {
        val next = if (collapsed) 1f else 0f
        if (next == target) return false
        target = next
        return true
    }

    fun advance(value: Float): Boolean {
        if (value == progress) return false
        progress = value
        return true
    }

    fun reset(): Boolean {
        target = 0f
        return advance(0f)
    }
}
