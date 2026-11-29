package io.github.offlineglass.hook.adapters.reddit

import android.animation.ValueAnimator
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import java.lang.reflect.Field
import java.lang.reflect.Modifier

/** Reddit's activity layout defines the content and community drawer as siblings. */
internal class RedditDrawer private constructor(
    val content: FrameLayout, private val panel: View, private val slide: Field,
) {
    private val fraction: Float get() {
        val params = panel.layoutParams ?: return 0f
        return if (panel.visibility == View.GONE || !slide.declaringClass.isInstance(params)) 0f
        else slide.getFloat(params).coerceIn(0f, 1f)
    }
    val showing get() = fraction > 0f || panel.visibility == View.VISIBLE
    var chromeFraction = 1f; private set
    private var previousSlide = 0f
    private var closing = false
    private var wasShowing = false
    private var resume: ValueAnimator? = null
    private val restore = Runnable {
        if (!showing) {
            resume = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 150L
                addUpdateListener {
                    chromeFraction = it.animatedValue as Float
                    content.postInvalidateOnAnimation()
                }
                start()
            }
        }
    }

    fun updateChrome() {
        val slide = fraction
        val active = slide > 0f || panel.visibility == View.VISIBLE
        if (active) {
            content.removeCallbacks(restore)
            resume?.cancel()
            resume = null
            if (slide < previousSlide || slide >= 1f || chromeFraction == 0f) closing = true
            chromeFraction = if (closing) 0f else 1f - slide
        } else if (wasShowing) {
            chromeFraction = 0f
            closing = false
            // Let DrawerLayout draw its fully closed frame before restoring either bar.
            content.postOnAnimation(restore)
        }
        previousSlide = slide
        wasShowing = active
    }

    fun dispose() {
        content.removeCallbacks(restore)
        resume?.cancel()
        resume = null
        wasShowing = showing
        previousSlide = fraction
        closing = wasShowing
        chromeFraction = if (wasShowing) 0f else 1f
    }

    companion object {
        fun find(root: ViewGroup): RedditDrawer? {
            fun view(name: String): View? {
                val id = root.resources.getIdentifier(name, "id", root.context.packageName)
                return if (id != 0) root.findViewById(id) else null
            }
            val drawer = view("drawer_layout") as? ViewGroup ?: return null
            if (drawer.javaClass.name != "androidx.drawerlayout.widget.DrawerLayout") return null
            val content = view("frame_container") as? FrameLayout ?: return null
            val panel = view("community_drawer_container") ?: return null
            if (content.parent !== drawer || panel.parent !== drawer) return null
            val slide = panel.layoutParams.javaClass.declaredFields.singleOrNull {
                it.type == Float::class.javaPrimitiveType && !Modifier.isStatic(it.modifiers)
            }?.apply { isAccessible = true } ?: return null
            return RedditDrawer(content, panel, slide)
        }
    }
}
