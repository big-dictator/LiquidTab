package io.github.offlineglass.hook.adapters.personalassistant

import android.graphics.Canvas
import android.graphics.RecordingCanvas
import android.view.View
import android.view.ViewGroup
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import io.github.libxposed.api.XposedInterface
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge

/** Record each page's backdrop and foreground consecutively, in the editor's actual Z order. */
internal object AssistantStackEditorDrawing {
    fun install(loader: ClassLoader, ownsPage: (View) -> Boolean) {
        val gridType = Class.forName("${AssistantGlass.PACKAGE}.homepage.stack.view.StackGridContainer", false, loader)
            .asSubclass(ViewGroup::class.java)
        val editor = Class.forName("${AssistantGlass.PACKAGE}.homepage.stack.view.StackExpandLayer", false, loader)
        val getGrid = editor.getMethod("getContentContainer").also { require(it.returnType == gridType) }
        val attach = editor.getDeclaredMethod("onAttachedToWindow")
        val detach = editor.getDeclaredMethod("onDetachedFromWindow")
        val group = ViewGroup::class.java
        require(gridType.superclass == group && gridType.declaredMethods.none {
            it.name in setOf("dispatchDraw", "drawChild", "getChildDrawingOrder")
        })
        val dispatch = group.getDeclaredMethod("dispatchDraw", Canvas::class.java)
        val child = group.getDeclaredMethod("drawChild", Canvas::class.java, View::class.java, Long::class.javaPrimitiveType)
            .also { it.isAccessible = true }
        val transientCount = group.getDeclaredMethod("getTransientViewCount").also { it.isAccessible = true }
        val disappearing = group.getDeclaredField("mDisappearingChildren").also { it.isAccessible = true }
        val orders = WeakHashMap<View, Order>()
        val frames = AssistantWidgetFrames { grid ->
            val order = orders[grid] ?: return@AssistantWidgetFrames
            if (order.changed(grid as ViewGroup)) grid.invalidate()
        }
        val active = WeakHashMap<ViewGroup, Boolean>()
        fun hookDraw() = XposedBridge.framework().hook(dispatch).intercept { call ->
            val grid = call.thisObject as ViewGroup
            if (!gridType.isInstance(grid) || grid !in active) return@intercept call.proceed()
            val canvas = call.getArg(0) as Canvas
            if (canvas !is RecordingCanvas || !AssistantGlass.usesLiquidBackdrops() ||
                !AssistantGlass.inOverlay(grid) || grid.clipToPadding || grid.layoutAnimation != null ||
                grid.layoutTransition != null || transientCount.invoke(grid) != 0 ||
                !(disappearing.get(grid) as? List<*>).isNullOrEmpty() ||
                (0 until grid.childCount).none { ownsPage(grid.getChildAt(it)) }) {
                frames.remove(grid)
                orders.remove(grid)
                return@intercept call.proceed()
            }
            val order = orders.getOrPut(grid) { Order() }
            order.record(grid)
            frames.add(grid)
            val time = grid.drawingTime
            for (ref in order.pages) {
                val page = ref.get() ?: continue
                if (page.visibility == View.VISIBLE || page.animation != null) {
                    if (child.invoke(grid, canvas, page, time) == true) grid.postInvalidateOnAnimation()
                }
            }
            null
        }
        var drawing: XposedInterface.HookHandle? = null
        XposedBridge.hookMethod(attach, object : XC_MethodHook() {
            override fun afterHookedMethod(p: MethodHookParam) {
                val layer = p.thisObject as View
                if (p.hasThrowable() || !AssistantGlass.inOverlay(layer) || !AssistantGlass.usesLiquidBackdrops()) return
                val grid = getGrid.invoke(layer) as ViewGroup
                active[grid] = true
                if (drawing == null) drawing = hookDraw()
            }
        })
        XposedBridge.hookMethod(detach, object : XC_MethodHook() {
            override fun beforeHookedMethod(p: MethodHookParam) {
                val grid = getGrid.invoke(p.thisObject) as ViewGroup
                active.remove(grid)
                frames.remove(grid)
                orders.remove(grid)
                if (active.isEmpty()) {
                    drawing?.unhook()
                    drawing = null
                }
            }
        })
    }

    private class Order {
        val pages = ArrayList<WeakReference<View>>()
        private var indices = IntArray(0)

        fun record(grid: ViewGroup) {
            val size = grid.childCount
            if (indices.size != size) indices = IntArray(size)
            for (i in 0 until size) {
                val z = grid.getChildAt(i).z
                var pos = i
                while (pos > 0 && grid.getChildAt(indices[pos - 1]).z > z) {
                    indices[pos] = indices[pos - 1]
                    pos--
                }
                indices[pos] = i
            }
            while (pages.size > size) pages.removeAt(pages.lastIndex)
            for (i in 0 until size) {
                val page = grid.getChildAt(indices[i])
                if (i == pages.size) pages.add(WeakReference(page))
                else if (pages[i].get() !== page) pages[i] = WeakReference(page)
            }
        }

        // Translation/scale change the page's RenderNode without re-recording the grid.
        // Only a crossover (including a tie returning to child order) requires a new list.
        fun changed(grid: ViewGroup): Boolean {
            if (pages.size != grid.childCount) return true
            var previous = Float.NEGATIVE_INFINITY
            for (i in pages.indices) {
                val page = grid.getChildAt(indices[i])
                if (page !== pages[i].get() || page.z < previous ||
                    i > 0 && page.z == previous && indices[i] < indices[i - 1]) return true
                previous = page.z
            }
            return false
        }
    }
}
