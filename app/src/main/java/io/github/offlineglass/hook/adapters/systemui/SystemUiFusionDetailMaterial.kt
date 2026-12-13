package io.github.offlineglass.hook.adapters.systemui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Path
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.widget.TextView
import io.github.offlineglass.config.ConfigContract
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.hook.HookConfigReader
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Modifier
import java.util.ArrayDeque
import java.util.WeakHashMap

/** The native device list and the card surfaces hosted by the fusion services. */
internal class SystemUiFusionDetailMaterial(loader: ClassLoader, private val miHome: Boolean) {
    private val world = if (miHome) null else loader.loadClass("com.miui.circulate.world.CirculateWorldActivity")
    private val service = loader.loadClass(if (miHome) "com.xiaomi.smarthome.fusion.MiJiaControlViewHostService"
        else "com.miui.circulate.world.MLCardViewHostService")
    private val worldRoot = if (miHome) null else loader.loadClass("com.miui.circulate.world.view.FrozenLayout")
    private val panelHost = if (miHome) null else loader.loadClass("com.miui.circulate.world.sticker.MainCardView")
    private val panelView = panelHost?.getMethod("getCurrentPanel")?.returnType?.let {
        SystemUiMemberContract.unique(it, "getView", View::class.java)
    }
    private val native = View::class.java
    private val int = Int::class.javaPrimitiveType!!
    private val materialType = native.getDeclaredField("mMaterialType").apply {
        require(type == int)
        isAccessible = true
    }
    private val backgroundBlur = SystemUiMemberContract.unique(native, "getMiBackgroundBlurMode", int)
    private val viewBlur = SystemUiMemberContract.unique(native, "getMiViewBlurMode", int)
    private val setters = listOf("setMiViewMaterialType", "setMiBackgroundBlurMode", "setMiViewBlurMode")
        .map { SystemUiMemberContract.unique(native, it, Void.TYPE, int) }
    private val setBackgroundBounds = runCatching {
        SystemUiMemberContract.unique(native, "setBackgroundBounds", Void.TYPE).apply { isAccessible = true }
    }.onFailure { SystemUiGlass.diagnostic("fusion background bounds contract: ${it.javaClass.simpleName}") }.getOrNull()
    private val bindings = WeakHashMap<View, Binding>()
    private val hostedWindows = WeakHashMap<View, Unit>()
    private val glassFills = WeakHashMap<View, Int>()
    private val outline = Outline()
    private val rect = Rect()
    private var config: GlassConfig? = null
    private var connected = false
    private var writing = false
    private enum class Surface { PANEL, BUTTON, COMPONENT }

    private inner class Binding(private val primaryPanel: Boolean) :
        View.OnAttachStateChangeListener, View.OnLayoutChangeListener {
        val states = IntArray(setters.size)
        var registration: Surface? = null
        var fallbackDrawable = 0
        private var fallbackRadius = 0f
        private var fallback: Drawable? = null
        private var fill = Color.TRANSPARENT
        private var radius = 0f
        private var skipDraw = false
        private var pending = false
        var adopted = false
        private var renderFailed = false
        private var material: SystemUiMaterial? = null
        private var nativeContour: Path? = null
        private var contourWidth = 0
        private var contourHeight = 0
        private var contourRadius = 0f

        fun draw(view: View, canvas: Canvas): Boolean {
            val settings = config?.takeIf { it.enabled && it.usesShadeLiquidGlass } ?: return false
            if (!adopted || renderFailed || !canvas.isHardwareAccelerated) return false
            val save = canvas.save()
            try {
                canvas.translate(view.scrollX.toFloat(), view.scrollY.toFloat())
                val plate = material ?: return false
                val backing = drawableFill(view.background, view.drawableState) ?: fill
                plate.drawDeviceCenterPlate(canvas, view, settings, radius, backing)
                return true
            } catch (error: Exception) {
                renderFailed = true
                refresh(view)
                SystemUiGlass.diagnostic("fusion detail plate: ${error.javaClass.simpleName}")
                return false
            } finally {
                canvas.restoreToCount(save)
            }
        }

        fun refresh(view: View) {
            if (pending || !view.isAttachedToWindow) return
            pending = true
            view.post {
                pending = false
                if (bindings[view] === this && view.isAttachedToWindow) safe { update(view) }
            }
        }

        fun clipBackground(view: View, canvas: Canvas): Int? {
            val contour = nativeContour ?: return null
            val save = canvas.save()
            canvas.translate(view.scrollX.toFloat(), view.scrollY.toFloat())
            canvas.clipPath(contour)
            canvas.translate(-view.scrollX.toFloat(), -view.scrollY.toFloat())
            return save
        }

        fun register(role: Surface, drawable: Int) {
            registration = role
            if (fallbackDrawable != drawable) {
                fallbackDrawable = drawable
                fallbackRadius = 0f
                fallback = null
            }
        }

        fun update(view: View) {
            val settings = config
            val width = view.width
            val height = view.height
            if (settings?.enabled != true || width <= 0 || height <= 0 || renderFailed) {
                restore(view)
                return
            }
            if (!adopted) readStates(view, states)
            val nativeRadius = if (readOutline(view)) outline.radius else 0f
            if (fallback == null && fallbackDrawable != 0) {
                fallback = view.context.getDrawable(fallbackDrawable)
            }
            val stock = fallback
            if (fallbackRadius <= 0f && stock != null) {
                stock.state = view.drawableState
                stock.setBounds(0, 0, width, height)
                outline.setEmpty()
                stock.getOutline(outline)
                if (validOutline(view)) fallbackRadius = outline.radius
            }
            val nativePanelRadius = if (nativeRadius <= 0f && primaryPanel) {
                val id = view.resources.getIdentifier("circulate_panel_card_shape", "dimen", view.context.packageName)
                if (id != 0) view.resources.getDimension(id) else 0f
            } else 0f
            radius = maxOf(if (nativeRadius > 0f) nativeRadius else fallbackRadius, nativePanelRadius)
                .coerceAtMost(minOf(width, height) * .5f)
            if (radius <= 0f) { restore(view); return }
            if (registration == null && !primaryPanel && width == height && radius >= width * .5f) {
                restore(view)
                return
            }
            stock?.state = view.drawableState
            fill = glassFills[view]?.takeIf { states[0] != 0 }
                ?: drawableFill(stock, view.drawableState) ?: Color.TRANSPARENT

            val prepareBackground = setBackgroundBounds
            if (!settings.usesShadeLiquidGlass || !SystemUiMaterial.livePopup || !view.isHardwareAccelerated ||
                prepareBackground == null) {
                if (adopted) restore(view)
                if (settings.systemUiShadeContinuousCorners) {
                    SystemUiNativeCorners.update(view)
                    if (nativeContour == null || contourWidth != width || contourHeight != height || contourRadius != radius) {
                        nativeContour = SystemUiGlassCurve.contour(width.toFloat(), height.toFloat(), radius, slider = true)
                        contourWidth = width; contourHeight = height; contourRadius = radius
                        view.invalidate()
                    }
                } else clearCorners(view)
                return
            }
            clearCorners(view)
            // Registration and the panel interface identify the actual surface.
            // Its outline supplies the radius; view layout supplies the extent.
            val plate = material ?: SystemUiMaterial(view).also { material = it }
            plate.setBounds(0, 0, width, height)
            if (!adopted) {
                if (view.background != null) prepareBackground.invoke(view)
                skipDraw = view.willNotDraw()
                adopted = true
                try {
                    write {
                        for (index in setters.indices.reversed()) {
                            if (states[index] != 0) setters[index].invoke(view, 0)
                        }
                        if (skipDraw) view.setWillNotDraw(false)
                    }
                    val role = registration?.name ?: if (primaryPanel) "MiLink panel" else "MiLink surface"
                    SystemUiGlass.diagnostic("fusion detail material attached $role ${width}x$height")
                } catch (error: Exception) {
                    restore(view)
                    throw error
                }
            }
            view.invalidate()
        }

        fun restore(view: View) {
            clearCorners(view)
            if (!adopted) return
            adopted = false
            write {
                setters.forEachIndexed { index, setter -> setter.invoke(view, states[index]) }
                if (skipDraw) view.setWillNotDraw(true)
            }
            material?.release()
            material = null
            view.invalidate()
        }

        private fun clearCorners(view: View) {
            if (nativeContour != null) {
                nativeContour = null
                view.invalidate()
            }
            SystemUiNativeCorners.clear(view)
        }

        override fun onViewAttachedToWindow(view: View) = refresh(view)
        override fun onViewDetachedFromWindow(view: View) {
            safe { restore(view) }
            if (registration != null) return
            view.removeOnLayoutChangeListener(this)
            view.removeOnAttachStateChangeListener(this)
            bindings.remove(view)
            glassFills.remove(view)
        }
        override fun onLayoutChange(view: View, l: Int, t: Int, r: Int, b: Int, oldL: Int, oldT: Int, oldR: Int, oldB: Int) {
            if (r - l != oldR - oldL || b - t != oldB - oldT) safe { update(view) }
        }
    }

    fun install() {
        // safe {
            // if (miHome) SystemUiFusionCardMotion.installProvider(service.classLoader!!, service)
            // else SystemUiFusionCardMotion.installHost(service) { config?.enabled == true }
        // }
        val connect = object : XC_MethodHook() {
            override fun beforeHookedMethod(p: MethodHookParam) { safe { connect(p.thisObject as Context) } }
        }
        XposedBridge.hookMethod(service.getDeclaredMethod("onCreate"), connect)
        world?.let {
            XposedBridge.hookMethod(it.getDeclaredMethod("onCreate", Bundle::class.java), connect)
        }
        // Expanded cards use the stock material. Keep the old host hook available for development.
        // if (!miHome) safe { installHostedCards() }
        if (miHome) {
            val role = service.declaredClasses.single { it.simpleName == "BlurApplyType" && it.isEnum }
            val register = SystemUiMemberContract.unique(service, "registerBlurView", Void.TYPE, View::class.java, role, int)
            XposedBridge.hookMethod(register, object : XC_MethodHook() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    if (p.hasThrowable() || !onMain()) return
                    val kind = when ((p.args[1] as? Enum<*>)?.name) {
                        "MAIN_CARD" -> Surface.PANEL
                        "BUTTON" -> Surface.BUTTON
                        "COMPONENT" -> Surface.COMPONENT
                        else -> return
                    }
                    val view = p.args[0] as View
                    safe {
                        // if (kind == Surface.PANEL) SystemUiFusionCardMotion.registerRemotePanel(view)
                        val binding = bindings[view] ?: bind(view)
                        binding.register(kind, p.args[2] as Int)
                        binding.refresh(view)
                    }
                }
            })
        }
        for ((index, setter) in setters.withIndex()) {
            XposedBridge.hookMethod(setter, object : XC_MethodHook() {
                override fun beforeHookedMethod(p: MethodHookParam) {
                    if (writing || !onMain()) return
                    val view = p.thisObject as View
                    val binding = bindings[view]?.takeIf { it.adopted } ?: return
                    val value = p.args[0] as Int
                    if (value != binding.states[index]) {
                        binding.states[index] = value
                        binding.refresh(view)
                    }
                    p.args[0] = 0
                }

                override fun afterHookedMethod(p: MethodHookParam) {
                    if (writing || p.hasThrowable() || !connected || !onMain()) return
                    val view = p.thisObject as View
                    safe { bindings[view]?.refresh(view) ?: considerMiLink(view) }
                }
            })
        }
        runCatching {
            val glass = SystemUiMemberContract.unique(native, "setMiGlass", Void.TYPE, FloatArray::class.java)
            XposedBridge.hookMethod(glass, object : XC_MethodHook() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    if (p.hasThrowable() || !connected || !onMain()) return
                    val view = p.thisObject as View
                    if (!bindings.containsKey(view) && (miHome || !inDeviceCenter(view))) return
                    val token = p.args[0] as? FloatArray
                    val fill = token?.takeIf { it.size == 42 && it.all(Float::isFinite) }
                        ?.let { SystemUiPanelPalette.Colors(it).baseColor() }
                    if (fill == null) glassFills.remove(view) else glassFills[view] = fill
                    safe { bindings[view]?.refresh(view) ?: considerMiLink(view) }
                }
            })
        }.onFailure { SystemUiGlass.diagnostic("fusion native glass colors: ${it.message}") }
        if (!miHome) XposedBridge.hookAllMethods(native, "dispatchAttachedToWindow", object : XC_MethodHook() {
            override fun afterHookedMethod(p: MethodHookParam) {
                if (!p.hasThrowable() && connected && onMain()) safe { considerMiLink(p.thisObject as View) }
            }
        })
        val styleChanged = object : XC_MethodHook() {
            override fun afterHookedMethod(p: MethodHookParam) {
                if (writing || p.hasThrowable() || !connected || !onMain()) return
                val view = p.thisObject as View
                safe { bindings[view]?.refresh(view) ?: considerMiLink(view) }
            }
        }
        XposedBridge.hookMethod(native.getMethod("setBackgroundDrawable", Drawable::class.java), styleChanged)
        XposedBridge.hookMethod(native.getMethod("setOutlineProvider", ViewOutlineProvider::class.java), styleChanged)
        val draw = SystemUiMemberContract.unique(native, "drawBackground", Void.TYPE, Canvas::class.java)
        XposedBridge.framework().hook(draw).setExceptionMode(XposedInterface.ExceptionMode.PASSTHROUGH)
            .intercept { chain ->
                val view = chain.thisObject as View
                val binding = bindings[view] ?: return@intercept chain.proceed()
                val canvas = chain.args[0] as Canvas
                val prepareBackground = setBackgroundBounds
                if (binding.adopted && canvas.isHardwareAccelerated && prepareBackground != null &&
                    (view !is ViewGroup || view.background != null)) {
                    // View.drawBackground initializes the drawable's bounds and rebuilds its outline.
                    // Replacing its paint must still initialize the clip used by the card's children.
                    val ready = runCatching { prepareBackground.invoke(view) }
                        .onFailure { SystemUiGlass.diagnostic("fusion background bounds: ${it.javaClass.simpleName}") }
                        .isSuccess
                    if (ready && binding.draw(view, canvas)) return@intercept null
                }
                val save = binding.clipBackground(view, canvas)
                try { chain.proceed() } finally { if (save != null) canvas.restoreToCount(save) }
            }
        val dispatch = SystemUiMemberContract.unique(ViewGroup::class.java, "dispatchDraw", Void.TYPE, Canvas::class.java)
        XposedBridge.hookMethod(dispatch, object : XC_MethodHook() {
            override fun beforeHookedMethod(p: MethodHookParam) {
                val view = p.thisObject as ViewGroup
                val binding = bindings[view] ?: return
                // A card without a drawable can bypass View.drawBackground entirely.
                if (view.background == null) binding.draw(view, p.args[0] as Canvas)
            }
        })
    }

    private fun considerMiLink(view: View) {
        if (miHome || !view.isAttachedToWindow || bindings.containsKey(view) ||
            (view !is ViewGroup && (view !is TextView || !view.isClickable))) return
        if (!inDeviceCenter(view)) return
        val panel = panelView?.let { it.declaringClass.isInstance(view) && it.invoke(view) === view } == true
        val states = IntArray(setters.size)
        readStates(view, states)
        if (panel || isCardSurface(view, states)) bind(view, panel).refresh(view)
    }

    private fun installHostedCards() {
        val host = Class.forName("com.milink.cardframelibrary.host.AbsMLCardViewHostService", false, service.classLoader)
        require(host.isAssignableFrom(service))
        // The sole overridable void(View) callback hands the shared window to this service.
        val callback = host.declaredMethods.filter { method ->
            method.returnType == Void.TYPE && method.parameterTypes.contentEquals(arrayOf(View::class.java)) &&
                !Modifier.isStatic(method.modifiers) && !Modifier.isFinal(method.modifiers) &&
                (Modifier.isPublic(method.modifiers) || Modifier.isProtected(method.modifiers))
        }.single()
        val handoff = service.getDeclaredMethod(callback.name, View::class.java)
        XposedBridge.hookMethod(handoff, object : XC_MethodHook() {
            // override fun beforeHookedMethod(p: MethodHookParam) {
                // val root = p.args[0] as? ViewGroup ?: return
                // // The native override stores this root solely to start and stop its fullscreen blur.
                // // A control-center detail already has a backdrop owned by the secondary-panel router.
                // if (SystemUiFusionCardMotion.takesHandoff(root)) p.result = null
            // }
            override fun afterHookedMethod(p: MethodHookParam) {
                if (p.hasThrowable() || !onMain()) return
                val root = p.args[0] as? ViewGroup ?: return
                val window = root.layoutParams as? WindowManager.LayoutParams ?: return
                if (resource(root) != "ml_key_event_layout" ||
                    window.title.toString() != "com.milink.card.frame.library.host.MLCard") return
                hostedWindows[root] = Unit
                // SystemUiFusionCardMotion.hosted(root)
                // The window and some descendants can already be attached at this point.
                val pendingViews = ArrayDeque<View>()
                fun appendChildren(view: ViewGroup) {
                    for (i in 0 until minOf(view.childCount, 256 - pendingViews.size)) pendingViews.add(view.getChildAt(i))
                }
                appendChildren(root)
                repeat(256) {
                    val view = pendingViews.pollFirst() ?: return
                    safe { considerMiLink(view) }
                    if (view is ViewGroup) appendChildren(view)
                }
            }
        })
    }


    private fun bind(view: View, primaryPanel: Boolean = false): Binding = Binding(primaryPanel).also {
        bindings[view] = it
        view.addOnLayoutChangeListener(it)
        view.addOnAttachStateChangeListener(it)
    }

    private fun readStates(view: View, states: IntArray) {
        states[0] = materialType.getInt(view)
        states[1] = backgroundBlur.invoke(view) as Int
        states[2] = viewBlur.invoke(view) as Int
    }

    private fun isCardSurface(view: View, states: IntArray): Boolean {
        if (states[0] != 0 || states[1] == 1 || states[2] == 1) return true
        val fill = view.background as? GradientDrawable ?: return false
        val color = fill.color ?: return false
        return fill.shape == GradientDrawable.RECTANGLE && fill.alpha > 0 &&
            Color.alpha(color.getColorForState(view.drawableState, color.defaultColor)) > 0
    }

    private fun readOutline(view: View): Boolean {
        outline.setEmpty()
        view.outlineProvider?.getOutline(view, outline)
        if (validOutline(view)) return true
        // A transparent platform material can leave its outline on the original drawable.
        val fill = view.background as? GradientDrawable ?: return false
        if (fill.shape != GradientDrawable.RECTANGLE || fill.cornerRadius <= 0f) return false
        outline.setRoundRect(0, 0, view.width, view.height, fill.cornerRadius)
        return validOutline(view)
    }

    private fun validOutline(view: View): Boolean =
        outline.radius.isFinite() && outline.radius > 0f && outline.getRect(rect) && !rect.isEmpty &&
            rect.left >= 0 && rect.top >= 0 && rect.right <= view.width && rect.bottom <= view.height

    private fun inDeviceCenter(view: View): Boolean {
        if (panelHost?.isInstance(view) == true) return false
        if (hostedWindows.containsKey(view)) return false
        if (hostedWindows.containsKey(view.rootView)) return true
        var context = view.context
        var inWorld = false
        for (depth in 0..8) {
            if (world?.isInstance(context) == true) inWorld = true
            val base = (context as? ContextWrapper)?.baseContext ?: break
            if (base === context) break
            context = base
        }
        var parent = view.parent
        repeat(24) {
            val ancestor = parent as? ViewGroup ?: return false
            if (hostedWindows.containsKey(ancestor)) return true
            // if (panelHost?.isInstance(ancestor) == true) return true
            if (panelHost?.isInstance(ancestor) == true) return false
            if (inWorld && worldRoot?.isInstance(ancestor) == true && resource(ancestor) == "fragment_content") return true
            parent = ancestor.parent
        }
        return false
    }

    private fun resource(view: View) = runCatching { view.resources.getResourceEntryName(view.id) }.getOrNull()

    private fun connect(context: Context) {
        if (connected) return
        val app = context.applicationContext ?: context
        app.registerReceiver(object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                val extras = intent.extras ?: return
                if (extras.getString(ConfigContract.KEY_PACKAGE) != SYSTEM_UI ||
                    !extras.containsKey(ConfigContract.KEY_REVISION)) return
                HookConfigReader.acceptPushedConfig(SYSTEM_UI, GlassConfig.fromBundle(extras),
                    revision = extras.getLong(ConfigContract.KEY_REVISION))
                apply(HookConfigReader.startupSnapshot(SYSTEM_UI))
            }
        }, IntentFilter(ConfigContract.ACTION_CONFIG_RESPONSE), ConfigContract.CONFIG_SYNC_PERMISSION,
            null, Context.RECEIVER_EXPORTED)
        connected = true
        HookConfigReader.readFreshAsync(app, SYSTEM_UI, ::apply)
    }

    private fun apply(value: GlassConfig?) {
        if (config == value) return
        config = value
        bindings.entries.toList().forEach { (view, binding) -> safe { binding.update(view) } }
    }

    private fun onMain() = Looper.myLooper() == Looper.getMainLooper()

    private fun write(block: () -> Unit) {
        writing = true
        try { block() } finally { writing = false }
    }

    private fun safe(block: () -> Unit) {
        runCatching(block).onFailure { SystemUiGlass.diagnostic("fusion detail material: ${it.javaClass.simpleName}") }
    }

    companion object {
        private const val SYSTEM_UI = "com.android.systemui"

        private fun drawableFill(drawable: Drawable?, state: IntArray): Int? {
            val current = drawable?.current ?: return null
            val color = when (current) {
                is ColorDrawable -> current.color
                is GradientDrawable -> {
                    val colors = current.color ?: return null
                    val argb = colors.getColorForState(state, colors.defaultColor)
                    Color.argb(Color.alpha(argb) * current.alpha / 255, Color.red(argb), Color.green(argb), Color.blue(argb))
                }
                else -> return null
            }
            return color.takeIf { Color.alpha(it) > 0 }
        }

        fun verifyNativeFill(): Int {
            val dark = 0x66000000
            check(drawableFill(ColorDrawable(dark), intArrayOf()) == dark)
            val button = GradientDrawable().apply { setColor(0x14ffffff); alpha = 128 }
            check(drawableFill(button, intArrayOf()) == 0x0affffff)
            button.alpha = 0
            check(drawableFill(button, intArrayOf()) == null)
            return 3
        }
    }
}

