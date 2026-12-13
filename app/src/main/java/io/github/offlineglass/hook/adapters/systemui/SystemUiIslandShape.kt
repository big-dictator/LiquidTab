package io.github.offlineglass.hook.adapters.systemui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import io.github.offlineglass.hook.setBottomBarSquircle
import java.util.IdentityHashMap
import java.util.WeakHashMap

/** Paints the settled collapsed island without taking ownership of a native outline provider. */
internal object SystemUiIslandShape {
    private val main = Handler(Looper.getMainLooper())
    private val plugins = mutableMapOf<ClassLoader, PluginBinding?>()
    private val backgrounds = WeakHashMap<View, Background>()
    private val clippedDraws = IdentityHashMap<XC_MethodHook.MethodHookParam, Int>()
    private var childClipMethod: java.lang.reflect.Method? = null
    private var childClipHook: XC_MethodHook.Unhook? = null
    private var continuous = false
    private var alwaysStroke = false

    fun configure(continuous: Boolean, alwaysStroke: Boolean) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post { configure(continuous, alwaysStroke) }
            return
        }
        if (this.continuous == continuous && this.alwaysStroke == alwaysStroke) return
        this.continuous = continuous
        this.alwaysStroke = alwaysStroke
        updateChildClipHook()
        backgrounds.keys.toList().forEach { it.invalidate() }
    }

    fun install(loader: ClassLoader) {
        val owner = Class.forName("com.android.systemui.statusbar.notification.DynamicIslandPluginController", false, loader)
        val plugin = Class.forName("com.android.systemui.plugins.Plugin", false, loader)
        val lifecycle = Class.forName("com.android.systemui.plugins.PluginLifecycleManager", false, loader)
        val load = SystemUiMemberContract.unique(owner, "onPluginLoaded", Void.TYPE, plugin, Context::class.java, lifecycle)
        val unload = SystemUiMemberContract.unique(owner, "onPluginUnloaded", Void.TYPE, plugin, lifecycle)
        val drawChild = ViewGroup::class.java.getDeclaredMethod("drawChild", Canvas::class.java,
            View::class.java, Long::class.javaPrimitiveType)
        val handles = mutableListOf<XC_MethodHook.Unhook>()
        try {
            handles += XposedBridge.hookMethod(load, object : XC_MethodHook() {
                override fun beforeHookedMethod(p: MethodHookParam) {
                    val context = p.args[1] as? Context ?: return
                    if (context.packageName != "miui.systemui.plugin") return
                    val actual = p.args[0]?.javaClass?.classLoader ?: return
                    if (Looper.myLooper() == Looper.getMainLooper()) installPlugin(actual, context)
                    else main.post { installPlugin(actual, context) }
                }
            })
            handles += XposedBridge.hookMethod(unload, object : XC_MethodHook() {
                override fun beforeHookedMethod(p: MethodHookParam) {
                    val actual = p.args[0]?.javaClass?.classLoader ?: return
                    if (Looper.myLooper() == Looper.getMainLooper()) unloadPlugin(actual)
                    else main.post { unloadPlugin(actual) }
                }
            })
            childClipMethod = drawChild
            updateChildClipHook()
        } catch (error: Throwable) {
            handles.forEach { it.unhook() }
            throw error
        }
    }

    private fun updateChildClipHook() {
        if (!continuous || plugins.values.none { it != null }) {
            childClipHook?.unhook()
            childClipHook = null
            return
        }
        if (childClipHook != null) return
        val method = childClipMethod ?: return
        childClipHook = runCatching {
            XposedBridge.hookMethod(method, object : XC_MethodHook() {
                override fun beforeHookedMethod(p: MethodHookParam) {
                    if (!continuous || Looper.myLooper() != Looper.getMainLooper()) return
                    val layer = p.thisObject as? View ?: return
                    val surface = backgrounds[layer] ?: return
                    val child = p.args[1] as? View ?: return
                    val binding = plugins[layer.javaClass.classLoader] ?: return
                    val canvas = p.args[0] as? Canvas ?: return
                    runCatching {
                        if (!binding.isSettledCollapsed(child) || !binding.readBounds(layer, surface)) return
                        val radius = binding.radius(layer)
                        if (radius <= 0f) return
                        val path = surface.contentPath(radius)
                        val save = canvas.save()
                        try {
                            canvas.clipPath(path)
                            clippedDraws[p] = save
                        } catch (error: Throwable) {
                            canvas.restoreToCount(save)
                            throw error
                        }
                    }.onFailure { SystemUiGlass.diagnostic("island collapsed clip: ${it.javaClass.simpleName}") }
                }

                override fun afterHookedMethod(p: MethodHookParam) {
                    val save = clippedDraws.remove(p) ?: return
                    (p.args[0] as Canvas).restoreToCount(save)
                }
            })
        }.onFailure {
            SystemUiGlass.diagnostic("island clip hook: ${it.javaClass.simpleName}")
        }.getOrNull()
    }

    fun contentOwner(view: View): View? {
        val binding = plugins[view.javaClass.classLoader] ?: return null
        var parent = view.parent as? View
        repeat(32) {
            val current = parent ?: return null
            if (binding.ownsCollapsedSurface(current)) return current
            parent = current.parent as? View
        }
        return null
    }

    fun isSettledCollapsed(owner: View): Boolean =
        plugins[owner.javaClass.classLoader]?.isSettledCollapsed(owner) == true

    private fun installPlugin(loader: ClassLoader, context: Context) {
        if (plugins.containsKey(loader)) return
        plugins[loader] = null
        SystemUiIslandExpanded.install(loader, context)
        runCatching {
            val binding = PluginBinding(loader, context)
            binding.install()
            plugins[loader] = binding
            updateChildClipHook()
            SystemUiGlass.diagnostic("island shape: native collapsed draw contracts installed")
        }.onFailure {
            SystemUiGlass.diagnostic("island shape unavailable: ${it.javaClass.simpleName}: ${it.message}")
        }
    }

    private fun unloadPlugin(loader: ClassLoader) {
        SystemUiIslandExpanded.unload(loader)
        plugins.remove(loader)?.unhook()
        updateChildClipHook()
        backgrounds.keys.filter { it.javaClass.classLoader === loader }.forEach {
            backgrounds.remove(it)
            it.invalidate()
        }
    }

    private class PluginBinding(loader: ClassLoader, context: Context) {
        private val prefix = "miui.systemui.dynamicisland."
        private val background = Class.forName(prefix + "DynamicIslandBackgroundView", false, loader)
        private val base = Class.forName(prefix + "window.content.DynamicIslandBaseContentView", false, loader)
        private val content = Class.forName(prefix + "window.content.DynamicIslandContentView", false, loader)
        private val stateType = Class.forName(prefix + "event.DynamicIslandState", false, loader)
        private val delegate = Class.forName(prefix + "anim.DynamicIslandAnimationDelegate", false, loader)
        private val collapsedStates = setOf("BigIsland", "SmallIsland", "ShowOnceBigIsland").map {
            Class.forName(stateType.name + "\$" + it, false, loader).also { type ->
                require(type.superclass == stateType)
            }
        }.toSet()
        private val rootId = resource(context, "id", "island_container")
        private val contentId = resource(context, "id", "island_content")
        private val strokeColorId = resource(context, "color", "stroke_color")
        private val strokeSizeId = resource(context, "dimen", "island_stroke")
        private val draw = SystemUiMemberContract.unique(background, "onDraw", Void.TYPE, Canvas::class.java)
        private val drawable = SystemUiMemberContract.unique(background, "getDrawable", Drawable::class.java)
        // GradientDrawable exposes the fill but no stroke getter. Read the paint
        // that Android's draw() uses, including the current state-list color.
        private val nativeStroke = GradientDrawable::class.java.getDeclaredField("mStrokePaint").apply {
            require(type == Paint::class.java)
            isAccessible = true
        }
        private val left = coordinate("getActualLeft")
        private val top = coordinate("getActualTop")
        private val right = coordinate("getActualWidth")
        private val bottom = coordinate("getActualHeight")
        private val backgroundView = SystemUiMemberContract.unique(base, "getBackgroundView", background)
        private val state = SystemUiMemberContract.unique(base, "getState", stateType)
        private val animating = SystemUiMemberContract.unique(base, "isAnimating", Boolean::class.javaPrimitiveType!!)
        private val animator = SystemUiMemberContract.unique(base, "getAnimatorDelegate", delegate)
        private val setState = SystemUiMemberContract.unique(base, "setState", Void.TYPE, stateType)
        private val updateDarkLight = SystemUiMemberContract.unique(base, "updateDarkLightMode", Void.TYPE,
            stateType, String::class.java, Boolean::class.javaPrimitiveType!!, Boolean::class.javaPrimitiveType!!)
        private val setAnimating = SystemUiMemberContract.unique(delegate, "setAnimating", Void.TYPE, Boolean::class.javaPrimitiveType!!)
        private val handles = mutableListOf<XC_MethodHook.Unhook>()
        private val animationStates = WeakHashMap<Any, Boolean>()

        init {
            require(FrameLayout::class.java.isAssignableFrom(background))
            require(FrameLayout::class.java.isAssignableFrom(base) && content.superclass == base)
        }

        fun ownsCollapsedSurface(view: View): Boolean =
            view.id == contentId && content.isInstance(view) && (view.parent as? View)?.let {
                it.id == rootId && background.isInstance(it)
            } == true

        fun isSettledCollapsed(view: View): Boolean =
            ownsCollapsedSurface(view) && state.invoke(view)?.javaClass in collapsedStates && animating.invoke(view) == false

        private fun invalidateShape(view: View) {
            if (!continuous && !alwaysStroke || !ownsCollapsedSurface(view)) return
            view.invalidate()
            (view.parent as? View)?.invalidate()
        }

        fun unhook() { handles.forEach { it.unhook() }; handles.clear() }

        fun install() {
            try {
                installHooks()
            } catch (error: Throwable) {
                unhook()
                throw error
            }
        }

        private fun installHooks() {
            handles += XposedBridge.hookMethod(updateDarkLight, object : XC_MethodHook() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    if (Looper.myLooper() != Looper.getMainLooper() || p.hasThrowable()) return
                    val owner = p.thisObject as? View ?: return
                    if (!ownsCollapsedSurface(owner)) return
                    val layer = owner.parent as View
                    if (backgroundView.invoke(owner) !== layer) return
                    val highlight = (p.args[1] as? String)?.takeIf { it.isNotBlank() }
                    val color = highlight?.let { runCatching { Color.parseColor(it) }.getOrNull() }
                    val themed = color?.let { (it and 0x00ffffff) or ((Color.alpha(it) / 5) shl 24) }
                    val surface = backgrounds.getOrPut(layer) { Background() }
                    if (surface.highlightStroke != themed) {
                        surface.highlightStroke = themed
                        if (continuous || alwaysStroke) layer.invalidate()
                    }
                }
            })
            handles += XposedBridge.hookMethod(setState, object : XC_MethodHook() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    if (Looper.myLooper() == Looper.getMainLooper() && !p.hasThrowable()) {
                        (p.thisObject as? View)?.let { owner ->
                            if (ownsCollapsedSurface(owner)) SystemUiIslandAudio.presentationChanged()
                            invalidateShape(owner)
                        }
                    }
                }
            })
            handles += XposedBridge.hookMethod(setAnimating, object : XC_MethodHook() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    if (Looper.myLooper() != Looper.getMainLooper() || p.hasThrowable()) return
                    val animation = p.thisObject ?: return
                    val active = p.args[0] as? Boolean ?: return
                    if (animationStates.put(animation, active) == active) return
                    SystemUiIslandAudio.presentationChanged()
                    if (!continuous && !alwaysStroke) return
                    backgrounds.keys.toList().forEach { layer ->
                        val owner = (layer as? FrameLayout)?.getChildAt(0) ?: return@forEach
                        if (ownsCollapsedSurface(owner) && animator.invoke(owner) === p.thisObject) invalidateShape(owner)
                    }
                }
            })
            handles += XposedBridge.hookMethod(draw, object : XC_MethodHook() {
                override fun beforeHookedMethod(p: MethodHookParam) {
                    if (Looper.myLooper() != Looper.getMainLooper()) return
                    val view = p.thisObject as? View ?: return
                    if (view.id != rootId) return
                    val state = backgrounds.getOrPut(view) { Background() }
                    if (!continuous && !alwaysStroke) return
                    val canvas = p.args[0] as? Canvas ?: return
                    runCatching {
                        val owner = (view as? FrameLayout)?.getChildAt(0) ?: return
                        if (!isSettledCollapsed(owner) || backgroundView.invoke(owner) !== view) return
                        val native = drawable.invoke(view) as? GradientDrawable ?: return
                        if (native.shape != GradientDrawable.RECTANGLE || native.colors != null ||
                            native.cornerRadii != null || native.colorFilter != null) return
                        val width = view.resources.getDimensionPixelSize(strokeSizeId)
                        val color = view.resources.getColor(strokeColorId, view.context.theme)
                        val body = native.color?.let { it.getColorForState(native.state, it.defaultColor) }
                            ?: Color.TRANSPARENT
                        val strokePaint = nativeStroke.get(native) as? Paint
                        if (strokePaint?.pathEffect != null) return
                        val present = strokePaint != null && strokePaint.strokeWidth > 0f && strokePaint.alpha > 0
                        if (!continuous && (present || Color.alpha(body) != 0) ||
                            !alwaysStroke && !present && Color.alpha(body) == 0) return
                        if (!readBounds(view, state) || width <= 0) return
                        state.draw(canvas, native, body, width.toFloat(),
                            if (present) strokePaint else null, color)
                        p.result = null
                    }.onFailure { SystemUiGlass.diagnostic("island shape draw: ${it.javaClass.simpleName}") }
                }
            })
        }

        fun readBounds(layer: View, state: Background): Boolean {
            state.inner.set(
                (left.invoke(layer) as Int).toFloat(), (top.invoke(layer) as Int).toFloat(),
                (right.invoke(layer) as Int).toFloat(), (bottom.invoke(layer) as Int).toFloat(),
            )
            return !state.inner.isEmpty
        }

        fun radius(layer: View): Float =
            (drawable.invoke(layer) as? GradientDrawable)?.cornerRadius ?: 0f

        private fun coordinate(name: String) = SystemUiMemberContract.unique(background, name, Int::class.javaPrimitiveType!!)
        private fun resource(context: Context, type: String, name: String) =
            context.resources.getIdentifier(name, type, context.packageName).also {
                require(it != 0) { "missing island resource $type/$name" }
            }
    }

    private class Background {
        val inner = RectF()
        var highlightStroke: Int? = null
        private val outer = RectF()
        private val innerContour = Contour()
        private val outerContour = Contour()
        private val strokeInner = RectF()
        private val strokeContour = Contour()
        private val ring = Path()
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        fun contentPath(radius: Float): Path = innerContour.path(inner, radius, true)

        fun draw(canvas: Canvas, native: GradientDrawable, body: Int, outset: Float,
            nativeStroke: Paint?, fallback: Int) {
            outer.set(inner)
            outer.inset(-outset, -outset)
            val radius = minOf(native.cornerRadius, inner.width() / 2f, inner.height() / 2f)
            val hasFill = Color.alpha(body) != 0
            val outerRadius = if (continuous) radius + outset else native.cornerRadius
            val outerPath = outerContour.path(outer, outerRadius, continuous)
            val stroke = nativeStroke?.strokeWidth ?: if (hasFill && highlightStroke == null) 0f else outset
            if (native.alpha == 0) return
            val save = if (hasFill && stroke > 0f && native.alpha < 255) {
                canvas.saveLayerAlpha(outer.left - 1f, outer.top - 1f, outer.right + 1f,
                    outer.bottom + 1f, native.alpha)
            } else null
            val alpha = if (save == null) native.alpha else 255
            try {
                if (hasFill) {
                    paint.color = body
                    paint.alpha = (paint.alpha * (alpha + (alpha shr 7))) shr 8
                    canvas.drawPath(outerPath, paint)
                }
                if (stroke > 0f) {
                    paint.color = nativeStroke?.color ?: highlightStroke ?: fallback
                    paint.alpha = (paint.alpha * (alpha + (alpha shr 7))) shr 8
                    ring.rewind()
                    ring.fillType = Path.FillType.EVEN_ODD
                    ring.addPath(outerPath)
                    strokeInner.set(outer)
                    strokeInner.inset(stroke, stroke)
                    if (!strokeInner.isEmpty) {
                        ring.addPath(strokeContour.path(strokeInner, (outerRadius - stroke).coerceAtLeast(0f), continuous))
                    }
                    canvas.drawPath(ring, paint)
                }
            } finally {
                if (save != null) canvas.restoreToCount(save)
            }
        }
    }

    private class Contour {
        private val previous = RectF()
        private var radius = -1f
        private var continuous = false
        private val path = Path()

        fun path(rect: RectF, radius: Float, continuous: Boolean): Path {
            if (rect == previous && radius == this.radius && continuous == this.continuous) return path
            if (continuous) {
                path.setBottomBarSquircle(rect, radius, -1f, useSharedCache = false)
            } else {
                path.rewind()
                path.addRoundRect(rect, radius, radius, Path.Direction.CW)
            }
            previous.set(rect)
            this.radius = radius
            this.continuous = continuous
            return path
        }
    }
}
