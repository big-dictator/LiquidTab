package io.github.offlineglass.config

enum class LockScreenMaterial(val key: String) {
    GLASMIO("glasmio"), LEGACY("legacy"), NATIVE("native");

    companion object {
        fun decode(key: String?) = entries.firstOrNull { it.key == key } ?: GLASMIO
    }
}

/** Optical background only. The keyguard owns the icon, hit area and action. */
data class LockShortcut(val glass: Boolean = false, val diameterDp: Int = 56) {
    fun normalized() = if (diameterDp in MIN..MAX) this else copy(diameterDp = diameterDp.coerceIn(MIN, MAX))

    companion object {
        const val MIN = 40
        const val MAX = 88

        // Older installs saved two sides. Keep the enabled side, preferring left on ties.
        internal fun shared(leftOn: Boolean, leftDp: Int, rightOn: Boolean, rightDp: Int) =
            LockShortcut(leftOn || rightOn, if (rightOn && !leftOn) rightDp else leftDp).normalized()
    }
}
