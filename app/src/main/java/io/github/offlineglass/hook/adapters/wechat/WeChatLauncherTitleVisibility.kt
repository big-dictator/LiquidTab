package io.github.offlineglass.hook.adapters.wechat

import android.animation.ValueAnimator
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.animation.PathInterpolator
import android.widget.RelativeLayout
import android.widget.TextView
import java.lang.ref.WeakReference
import kotlin.math.abs
import kotlin.math.roundToLong

/** Use the native title and keep its measured space during list scrolling. */
internal class WeChatLauncherTitleVisibility {
    private var fade: TitleFade? = null
    private var page: Int? = null
    private var nextProbe = 0L
    fun update(toolbar: ViewGroup, selected: Int?, hide: Boolean) {
        if (page != selected) {
            clear()
            page = selected
        }
        if (!hide && fade == null) return
        val current = fade?.takeIf { it.title.get()?.let { label -> belongsTo(label, toolbar) } == true } ?: run {
            clear()
            val now = SystemClock.uptimeMillis()
            if (now < nextProbe) return
            nextProbe = now + 250L
            val candidates = (0 until toolbar.childCount).asSequence()
                .mapNotNull { toolbar.getChildAt(it) as? RelativeLayout }
                .mapNotNull { it.findViewById<View>(android.R.id.text1) as? TextView }
            val label = candidates.toList().singleOrNull() ?: return
            TitleFade(label).also { fade = it }
        }
        current.show(!hide)
    }

    fun clear() {
        fade?.restore()
        fade = null
    }

    private fun belongsTo(view: View, owner: View): Boolean {
        var current: View? = view.parent as? View
        repeat(8) {
            if (current === owner) return true
            current = current?.parent as? View ?: return false
        }
        return false
    }

    private class TitleFade(label: TextView) {
        val title = WeakReference(label)
        private val nativeAlpha = label.transitionAlpha
        private var appliedAlpha = nativeAlpha
        private var opacity = 1f
        private var target = 1f
        private var hidden = false
        private val animator = ValueAnimator().apply {
            interpolator = PathInterpolator(.2f, 0f, 0f, 1f)
            addUpdateListener { animation ->
                opacity = animation.animatedValue as Float
                title.get()?.let { view ->
                    appliedAlpha = nativeAlpha * opacity
                    view.transitionAlpha = appliedAlpha
                    if (opacity == 0f && target == 0f && view.visibility == View.VISIBLE) {
                        hidden = true
                        view.visibility = View.INVISIBLE
                    }
                }
            }
        }

        fun show(visible: Boolean) {
            val next = if (visible) 1f else 0f
            if (next == target) {
                // Native code may show the TextView again when refreshing its title.
                if (target == 0f && opacity == 0f) title.get()?.let { view ->
                    if (view.visibility == View.VISIBLE) {
                        view.visibility = View.INVISIBLE
                        hidden = true
                    }
                }
                return
            }
            target = next
            animator.cancel()
            if (visible) restoreVisibility()
            animator.setFloatValues(opacity, next)
            animator.duration = (180f * abs(next - opacity)).roundToLong()
            animator.start()
        }

        fun restore() {
            animator.cancel()
            title.get()?.let { if (it.transitionAlpha == appliedAlpha) it.transitionAlpha = nativeAlpha }
            restoreVisibility()
        }

        private fun restoreVisibility() {
            if (!hidden) return
            hidden = false
            title.get()?.let { if (it.visibility == View.INVISIBLE) it.visibility = View.VISIBLE }
        }
    }
}
