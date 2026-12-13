package io.github.offlineglass.hook.adapters.wechat

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/** Keep the native history and quick-select hints anchored to the original scene top. */
internal class WeChatChatFloatingHints(private val scene: FrameLayout) :
    View.OnLayoutChangeListener {
    private var watching = false
    private var needsBinding = true
    private var childCount = 0
    private var hints = emptyList<Hint>()

    override fun onLayoutChange(view: View, l: Int, t: Int, r: Int, b: Int, ol: Int, ot: Int, or: Int, ob: Int) {
        needsBinding = true
    }

    fun update(extension: Int) {
        if (extension == 0) {
            if (!watching) return
            scene.removeOnLayoutChangeListener(this)
            watching = false
            hints.forEach { it.place(scene, 0) }
            hints = emptyList()
            needsBinding = true
            return
        }
        if (!watching) {
            scene.addOnLayoutChangeListener(this)
            watching = true
        }
        if (needsBinding || childCount != scene.childCount) {
            childCount = scene.childCount
            val candidates = (0 until childCount).map(scene::getChildAt).filter(::isHint)
            hints.filter { it.view.parent === scene && it.view !in candidates }.forEach { it.place(scene, 0) }
            hints = candidates.map { view -> hints.firstOrNull { it.view === view } ?: Hint(view) }
            needsBinding = false
        }
        // History hints may move to the bottom as their native state changes.
        // Re-read gravity, but keep discovery scoped to the cached hint views.
        val left = hints.singleOrNull { it.topEdge(scene) == Gravity.LEFT }
        val right = hints.singleOrNull { it.topEdge(scene) == Gravity.RIGHT }
        hints.forEach { it.place(scene, if (it === left || it === right) extension else 0) }
    }

    private fun isHint(view: View): Boolean {
        val params = view.layoutParams as? FrameLayout.LayoutParams ?: return false
        if (params.width != ViewGroup.LayoutParams.WRAP_CONTENT || params.height != ViewGroup.LayoutParams.WRAP_CONTENT ||
            view !is LinearLayout || view.orientation != LinearLayout.HORIZONTAL || view.childCount != 2 ||
            view.background == null) return false
        val icon = view.getChildAt(0) as? ImageView ?: return false
        val label = view.getChildAt(1) as? TextView ?: return false
        return icon.drawable != null && !label.isClickable
    }

    private class Hint(val view: View) {
        private var ownedTop: Int? = null
        private var offset = 0

        fun topEdge(scene: FrameLayout): Int {
            val params = view.layoutParams as? FrameLayout.LayoutParams ?: return 0
            if (view.parent !== scene || view.visibility == View.GONE || params.topMargin <= 0 ||
                params.gravity < 0 || !usesTop(params)) return 0
            return Gravity.getAbsoluteGravity(params.gravity, scene.layoutDirection) and Gravity.HORIZONTAL_GRAVITY_MASK
        }

        fun place(scene: FrameLayout, extension: Int) {
            val params = view.layoutParams as? FrameLayout.LayoutParams ?: return
            if (view.parent !== scene || !view.isLaidOut || view.height <= 0) return
            val anchoredTop = scene.paddingTop + params.topMargin
            val isTop = usesTop(params)
            val current = view.top
            val nativeTop = when {
                // FrameLayout can relay out the child with the same parameters.
                isTop && current == anchoredTop -> current
                !isTop && current == scene.height - scene.paddingBottom - params.bottomMargin - view.height -> current
                current == ownedTop -> current - offset
                else -> current
            }
            val correction = if (isTop && nativeTop == anchoredTop) extension else 0
            val target = nativeTop + correction
            if (target != current) view.offsetTopAndBottom(target - current)
            ownedTop = target.takeIf { correction != 0 }
            offset = correction
        }

        private fun usesTop(params: FrameLayout.LayoutParams): Boolean =
            when (params.gravity and Gravity.VERTICAL_GRAVITY_MASK) {
                // FrameLayout's default branch also places RIGHT-only hints at the top.
                Gravity.NO_GRAVITY, Gravity.TOP -> true
                else -> false
            }
    }
}
