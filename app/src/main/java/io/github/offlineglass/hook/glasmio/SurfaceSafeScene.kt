package io.github.offlineglass.hook.glasmio

import android.graphics.Canvas
import android.graphics.RenderNode
import android.view.SurfaceView
import android.webkit.WebView
import android.view.View
import android.view.ViewGroup
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import java.util.WeakHashMap

// A SurfaceView's HWUI position listener also runs in a clipped, transformed
// replay. Leave that node exclusively in the window's native traversal.
internal object SurfaceSafeScene {
    private val roots = WeakHashMap<View, Unit>()
    private val changes = java.util.concurrent.atomic.AtomicLong()
    private val listener = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) { changes.incrementAndGet() }
        override fun onViewDetachedFromWindow(v: View) { changes.incrementAndGet() }
    }

    private fun track(surface: View) {
        if (surfaces.put(surface, Unit) != null) return
        surface.addOnAttachStateChangeListener(listener)
        changes.incrementAndGet()
    }

    fun revision(): Long = changes.get()
    private val surfaces = WeakHashMap<View, Unit>()
    private val node by lazy {
        runCatching { View::class.java.getDeclaredField("mRenderNode").apply { isAccessible = true } }.getOrNull()
    }

    fun retained(view: View): RenderNode? =
        (node?.get(view) as? RenderNode)?.takeIf { it.hasDisplayList() }

    fun canReplay(): Boolean = node != null && observing
    private val observing by lazy {
        runCatching {
            // Chromium Vulkan functors must not execute again in an offscreen
            // blur pass. Keep the native window traversal as their only owner.
            XposedBridge.hookMethod(SurfaceView::class.java.getDeclaredMethod("onAttachedToWindow"),
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        val surface = param.thisObject as? SurfaceView ?: return
                        synchronized(surfaces) { track(surface) }
                    }
                })
            runCatching {
                XposedBridge.hookMethod(WebView::class.java.getDeclaredMethod("onAttachedToWindow"),
                    object : XC_MethodHook() {
                        override fun afterHookedMethod(param: MethodHookParam) {
                            val web = param.thisObject as? WebView ?: return
                            synchronized(surfaces) { track(web) }
                        }
                    })
            }.onFailure { android.util.Log.w("LiquidTabGlasmio", "WebView tracking unavailable", it) }
        }.onFailure { android.util.Log.w("LiquidTabGlasmio", "Surface tracking unavailable", it) }.isSuccess
    }

    private fun seed(view: View, depth: Int) {
        if (view is SurfaceView || view is WebView) track(view)
        if (view is ViewGroup && depth < 96)
            for (i in 0 until view.childCount) seed(view.getChildAt(i), depth + 1)
    }

    fun paths(owner: View): Set<View>? = synchronized(surfaces) {
        val root = owner.rootView
        if (roots.put(root, Unit) == null) {
            if (!observing) return@synchronized setOf(root)
            seed(root, 0)
        }
        if (!observing) return@synchronized setOf(root)
        var branch: MutableSet<View>? = null
        for (surface in surfaces.keys) {
            if (!surface.isAttachedToWindow || surface.rootView !== root) continue
            val path = branch ?: HashSet<View>().also { branch = it }
            var v: View? = surface
            while (v != null && path.add(v)) v = v.parent as? View
        }
        branch
    }

    fun draw(c: Canvas, view: View, original: RenderNode, path: Set<View>?) {
        if (view is SurfaceView || (view is WebView && view.layerType != View.LAYER_TYPE_HARDWARE) || (path != null && !observing)) return
        if (view is WebView || path == null || view !in path) {
            c.drawRenderNode(original)
            return
        }
        if (view !is ViewGroup) return
        val save = c.save()
        try {
            c.translate(view.left.toFloat(), view.top.toFloat())
            c.concat(view.matrix)
            if (view.clipChildren) c.clipRect(0, 0, view.width, view.height)
            view.background?.draw(c)
            if (view.clipToPadding) c.clipRect(view.paddingLeft, view.paddingTop,
                view.width - view.paddingRight, view.height - view.paddingBottom)
            c.translate(-view.scrollX.toFloat(), -view.scrollY.toFloat())
            for (i in 0 until view.childCount) {
                val child = view.getChildAt(i)
                if (child.visibility != View.VISIBLE || child.alpha <= 0f || child is SurfaceView) continue
                val retained = node?.get(child) as? RenderNode ?: continue
                if (retained.hasDisplayList()) draw(c, child, retained, path)
            }
        } finally { c.restoreToCount(save) }
    }
}
