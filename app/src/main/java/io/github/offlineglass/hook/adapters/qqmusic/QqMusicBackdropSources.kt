package io.github.offlineglass.hook.adapters.qqmusic

import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.webkit.WebView
import io.github.offlineglass.hook.GlassHostLayout
import java.util.WeakHashMap

/** Select ordinary drawing nodes without replaying WebView or independent surface content. */
internal object QqMusicBackdropSources {
    private const val X5_WEB_VIEW = "com.tencent.smtt.sdk.WebView"
    private const val MAX_VIEWS = 4096
    private const val MAX_DEPTH = 48

    // null descendants means the whole root is safe. An empty list denies sampling.
    data class Sources(val descendants: List<View>?, val independent: List<View> = emptyList())

    private val observations = WeakHashMap<View, Observation>()
    private val webTypes = WeakHashMap<Class<*>, Boolean>()

    fun forScene(scene: View): Sources = observations.getOrPut(scene) { Observation(scene) }.sources(scene)

    private class Observation(scene: View) : ViewTreeObserver.OnGlobalLayoutListener,
        View.OnAttachStateChangeListener {
        private val observer = scene.viewTreeObserver
        private var dirty = true
        private var current = Sources(emptyList())

        init {
            scene.addOnAttachStateChangeListener(this)
            observer.addOnGlobalLayoutListener(this)
        }

        override fun onGlobalLayout() { dirty = true }
        override fun onViewAttachedToWindow(view: View) = Unit
        override fun onViewDetachedFromWindow(view: View) {
            if (observer.isAlive) observer.removeOnGlobalLayoutListener(this)
            else view.viewTreeObserver.removeOnGlobalLayoutListener(this)
            view.removeOnAttachStateChangeListener(this)
            observations.remove(view)
        }

        fun sources(scene: View): Sources {
            if (dirty) {
                dirty = false
                val next = classify(scene)
                if (next != current) current = next
            }
            return current
        }
    }

    private fun isIndependent(view: View): Boolean {
        if (view is WebView || view is SurfaceView || view is TextureView || view is GlassHostLayout) return true
        return webTypes.getOrPut(view.javaClass) {
            generateSequence(view.javaClass as Class<*>) { it.superclass }.any {
                it.name == X5_WEB_VIEW || it.name.startsWith("$X5_WEB_VIEW\$")
            }
        }
    }

    private fun classify(scene: View): Sources {
        val safe = ArrayList<View>()
        val independent = ArrayList<View>()
        var remaining = MAX_VIEWS
        var complete = true
        fun collect(view: View, depth: Int) {
            if (!complete) return
            if (--remaining < 0 || depth > MAX_DEPTH) {
                complete = false
                return
            }
            if (isIndependent(view)) {
                if (view !is GlassHostLayout) independent.add(view)
                return
            }
            val start = safe.size
            if (view is ViewGroup) {
                // A hidden child may become visible without changing the drawing
                // node's identity. Inspect attached children regardless of visibility.
                for (i in 0 until view.childCount) collect(view.getChildAt(i), depth + 1)
                if (!complete) return
                val wholeSubtree = safe.size - start == view.childCount &&
                    (0 until view.childCount).all { safe[start + it] === view.getChildAt(it) }
                if (!wholeSubtree) return
                safe.subList(start, safe.size).clear()
            }
            safe.add(view)
        }
        collect(scene, 0)
        if (!complete) return Sources(emptyList())
        return Sources(if (safe.singleOrNull() === scene) null else safe, independent)
    }
}
