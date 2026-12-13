package io.github.offlineglass.hook.adapters.personalassistant

import android.content.res.Configuration
import android.graphics.Canvas
import android.content.res.ColorStateList
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RenderEffect
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.hook.HookConfigReader
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.WeakHashMap
import kotlin.math.min

/** Supplies the two header visuals inside their native click and layout owners. */
internal object AssistantHeaderGlass {
    private const val TAG = "LiquidTabAssistant"
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private class NativeVisual(var background: Drawable?, var mode: Int, var backgroundMode: Int, var type: Int)
    private val owners = WeakHashMap<View, NativeVisual>()
    private val observed = WeakHashMap<View, Unit>()
    private val buttons = WeakHashMap<FrameLayout, WeakReference<Button>>()
    private interface BackdropPanel { fun syncVisibleCrop() }
    // Ancestor translations can move a button without re-recording the button's display list.
    private val frames = AssistantWidgetFrames { (it as BackdropPanel).syncVisibleCrop() }
    private var settings: GlassConfig? = null
    private var rebinding: ((FrameLayout) -> Unit)? = null
    private var headMode: Method? = null

    fun updateConfig(config: GlassConfig) {
        if (settings == config) return
        val wasEnabled = settings?.enabled
        settings = config
        buttons.values.toList().forEach { reference ->
            reference.get()?.let { button ->
                if (config.enabled) button.refresh(config) else button.remove()
            }
        }
        if (config.enabled && wasEnabled == false) {
            observed.keys.toList().forEach { rebinding?.invoke(it as FrameLayout) }
        }
    }

    fun install(loader: ClassLoader) {
        val material = HeaderMaterial()
        val search = Class.forName("${AssistantGlass.PACKAGE}.homepage.header.GlobalSearchView", false, loader)
            .asSubclass(FrameLayout::class.java)
        val searchField = search.getMethod("getSearchContainer").also { require(it.returnType == View::class.java) }
        val theme = search.getMethod("onConfigurationChanged", Configuration::class.java)
        runCatching {
            val type = Class.forName("${AssistantGlass.PACKAGE}.utils.wallpaper.WallpaperUtils", false, loader)
            val getter = type.getDeclaredMethod("getCurrentWallPaperHeadColorMode")
            val setter = type.getDeclaredMethod("setCurrentWallPaperHeadColorMode", Int::class.javaPrimitiveType)
            require(Modifier.isStatic(getter.modifiers) && getter.returnType == Int::class.javaPrimitiveType &&
                Modifier.isStatic(setter.modifiers) && setter.returnType == Void.TYPE)
            XposedBridge.hookMethod(setter, object : XC_MethodHook() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    if (p.hasThrowable()) return
                    fun update() = buttons.values.toList().forEach { it.get()?.refreshInk() }
                    if (Looper.myLooper() == main.looper) update() else main.post { update() }
                }
            })
            headMode = getter
        }.onFailure { Log.w(TAG, "Native header contrast unavailable", it) }
        XposedBridge.hookMethod(View::class.java.getMethod("setBackground", Drawable::class.java), object : XC_MethodHook() {
            override fun beforeHookedMethod(p: MethodHookParam) {
                if (Looper.myLooper() != main.looper) return
                val owner = owners[p.thisObject as View] ?: return
                owner.background = p.args[0] as? Drawable
                p.result = null
            }
        })
        material.observeNativeUpdates()

        fun bind(view: FrameLayout) {
            if (!AssistantGlass.inOverlay(view) || !view.isHardwareAccelerated) return
            val slot = view.parent as? FrameLayout ?: return
            val header = slot.parent as? ViewGroup ?: return
            fun id(name: String) = view.resources.getIdentifier(name, "id", AssistantGlass.PACKAGE)
            if (slot.id != id("head_search_container") || header.id != id("cell_header")) return
            val field = searchField.invoke(view) as? ViewGroup ?: return
            val fieldId = id("miui_widget_content_layout")
            val iconId = id("search_icon")
            val labelId = id("miui_widget_text_content")
            val pickerId = id("picker_entry_container")
            val plusId = id("picker_entry")
            val motionId = id("picker_enter_motion_view")
            val parts = headerParts(header, intArrayOf(slot.id, fieldId, iconId, labelId, pickerId, plusId, motionId))
                ?: return
            if (field.parent !== view || parts[fieldId] !== field ||
                parts[slot.id] !== slot) return
            val icon = (parts[iconId] as? ImageView)?.takeIf { it.parent === field } ?: return
            val searchLabel = parts[labelId] as? TextView ?: return
            if (field.findViewById<View>(searchLabel.id) !== searchLabel) return
            val picker = parts[pickerId] as? FrameLayout ?: return
            val plus = (parts[plusId] as? ImageView)?.takeIf { it.parent === picker } ?: return
            val motion = parts[motionId]
            if (motion != null && motion.parent !== picker) return
            val config = settings ?: HookConfigReader.read(view.context, AssistantGlass.PACKAGE)
            if (!config.enabled) return

            fun mount(target: FrameLayout, icon: View, label: TextView?,
                      visuals: List<View>, materials: List<View>) {
                val old = buttons[target]?.get()
                if (old != null && old.matches(visuals, materials, label, searchLabel)) {
                    old.bindHeader(header)
                    old.refresh(config)
                    return
                }
                old?.remove()
                val button = Button(target, icon, label, searchLabel, visuals, materials, material)
                button.bindHeader(header)
                if (!button.mount(config)) return
                buttons[target] = WeakReference(button)
            }
            // The native field fills the search owner. The plus slot is already square.
            mount(view, icon, searchLabel, listOf(icon), listOf(view, field))
            mount(picker, plus, null, listOfNotNull(plus, motion), listOf(picker))
        }

        fun schedule(view: FrameLayout) {
            if (!view.isAttachedToWindow) return
            view.post {
                runCatching { bind(view) }.onFailure { Log.w(TAG, "Reconstructed header unavailable", it) }
            }
        }
        rebinding = ::schedule
        XposedBridge.hookAllConstructors(search, object : XC_MethodHook() {
            override fun afterHookedMethod(p: MethodHookParam) {
                if (p.hasThrowable() || Looper.myLooper() != main.looper) return
                val view = p.thisObject as FrameLayout
                if (observed.put(view, Unit) != null) return
                view.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                    override fun onViewAttachedToWindow(v: View) = schedule(view)
                    override fun onViewDetachedFromWindow(v: View) = Unit
                })
                schedule(view)
            }
        })
        XposedBridge.hookMethod(theme, object : XC_MethodHook() {
            override fun afterHookedMethod(p: MethodHookParam) {
                if (!p.hasThrowable()) schedule(p.thisObject as FrameLayout)
            }
        })
    }


    /** Only called on header attach, reinflation or a configuration change. */
    private fun headerParts(header: ViewGroup, ids: IntArray): Map<Int, View>? {
        val parts = HashMap<Int, View>()
        val nodes = ArrayList<View>()
        nodes.add(header)
        var i = 0
        while (i < nodes.size) {
            val node = nodes[i++]
            if (node.id > 0 && node.id in ids && parts.put(node.id, node) != null) return null
            if (node is ViewGroup) {
                if (nodes.size + node.childCount > 64) return null
                for (j in 0 until node.childCount) nodes.add(node.getChildAt(j))
            }
        }
        return parts
    }

    /** The field can paint after the module panel. Save the native producer's latest
     * selection while all three MI drawing switches are off on the original owners. */
    private class HeaderMaterial {
        private val int = Int::class.javaPrimitiveType!!
        private val view = View::class.java
        private val mode = method("setMiViewBlurMode", int)
        private val backgroundMode = method("setMiBackgroundBlurMode", int)
        private val type = method("setMiViewMaterialType", int)
        private val backdrop = method("setBackdropRenderEffect", RenderEffect::class.java)
        private val currentMode = view.getMethod("getMiViewBlurMode").also { require(it.returnType == int) }
        private val currentBackgroundMode = view.getMethod("getMiBackgroundBlurMode").also { require(it.returnType == int) }
        private val currentType = view.getDeclaredField("mMaterialType").also {
            require(it.type == int)
            it.isAccessible = true
        }

        private fun method(name: String, vararg parameters: Class<*>) =
            view.getMethod(name, *parameters).also { require(it.returnType == Void.TYPE) }

        fun observeNativeUpdates() {
            fun intercept(setter: Method, remember: (NativeVisual, Int) -> Unit) {
                XposedBridge.hookMethod(setter, object : XC_MethodHook() {
                    override fun beforeHookedMethod(p: MethodHookParam) {
                        if (Looper.myLooper() != main.looper) return
                        val owner = owners[p.thisObject as View] ?: return
                        remember(owner, p.args[0] as Int)
                        p.result = null
                    }
                })
            }
            intercept(mode) { state, value -> state.mode = value }
            intercept(backgroundMode) { state, value -> state.backgroundMode = value }
            intercept(type) { state, value -> state.type = value }
        }

        fun mute(view: View) {
            val native = NativeVisual(view.background, currentMode.invoke(view) as Int,
                currentBackgroundMode.invoke(view) as Int, currentType.getInt(view))
            try {
                if (native.background != null) view.background = null
                if (native.mode != 0) mode.invoke(view, 0)
                if (native.type != 0) type.invoke(view, 0)
                if (native.backgroundMode != 0) backgroundMode.invoke(view, 0)
            } finally {
                // Include a partially modified owner in mount's rollback.
                owners[view] = native
            }
        }

        fun restore(view: View) {
            val native = owners.remove(view) ?: return
            view.background = native.background
            backgroundMode.invoke(view, native.backgroundMode)
            mode.invoke(view, native.mode)
            type.invoke(view, native.type)
        }

        fun setEffect(panel: View, effect: RenderEffect?) { backdrop.invoke(panel, effect) }
    }

    private class Button(
        private val target: FrameLayout,
        private val icon: View,
        private val label: TextView?,
        private val nativeLabel: TextView,
        private val visuals: List<View>,
        private val materials: List<View>,
        private val material: HeaderMaterial,
    ) {
        private val density = target.resources.displayMetrics.density
        private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            strokeCap = Paint.Cap.ROUND
            style = Paint.Style.STROKE
            strokeWidth = density * 1.8f
        }
        private val bounds = Rect()
        private val previousAlpha = visuals.map(View::getTransitionAlpha)
        private val optics = AssistantHeaderOptics()
        private var settings: GlassConfig? = null
        private var effect: RenderEffect? = null
        private var active = false
        private var headerRef: WeakReference<ViewGroup>? = null
        private var retainedHeader: WeakReference<ViewGroup>? = null
        private var originalClip = false
        private var nativeColors: ColorStateList? = null
        private var appliedColors: ColorStateList? = null
        private val lightInk = target.resources.getIdentifier("pa_white_100", "color", AssistantGlass.PACKAGE)
        private val darkInk = target.resources.getIdentifier("pa_home_time_text_color_dark", "color", AssistantGlass.PACKAGE)
        private var reportedFailure = false
        private val panel: View = object : View(target.context), BackdropPanel {
            override fun syncVisibleCrop() {
                optics.syncVisibleCrop(this)?.let(::setEffect)
            }

            override fun dispatchTouchEvent(event: MotionEvent) = false

            override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
                super.onSizeChanged(w, h, oldw, oldh)
                settings?.let { applySizeSafely(it, w, h) }
            }

            override fun onVisibilityChanged(changedView: View, visibility: Int) {
                super.onVisibilityChanged(changedView, visibility)
                optics.visibilityChanged(this)
            }

            override fun onWindowVisibilityChanged(visibility: Int) {
                super.onWindowVisibilityChanged(visibility)
                optics.visibilityChanged(this)
            }

            override fun onAttachedToWindow() {
                super.onAttachedToWindow()
                retainHeaderIfActive()
                if (active) frames.add(this)
            }

            override fun onDetachedFromWindow() {
                frames.remove(this)
                releaseHeader()
                super.onDetachedFromWindow()
                optics.visibilityChanged(this)
            }

            override fun onDraw(canvas: Canvas) {
                if (!active) return
                optics.syncPose(this)?.let { setEffect(it) }
                optics.drawFinish(canvas)
                val cy = height / 2f
                if (label == null) {
                    val cx = width / 2f
                    val r = min(cy * .48f, 9f * density)
                    canvas.drawLine(cx - r, cy, cx + r, cy, ink)
                    canvas.drawLine(cx, cy - r, cx, cy + r, ink)
                    return
                }
                if (!icon.isLaidOut) return
                bounds.set(0, 0, icon.width, icon.height)
                target.offsetDescendantRectToMyCoords(icon, bounds)
                val cx = bounds.exactCenterX()
                val iconY = bounds.exactCenterY()
                val r = min(bounds.width(), bounds.height()) * .25f
                canvas.drawCircle(cx - r * .16f, iconY - r * .16f, r, ink)
                canvas.drawLine(cx + r * .55f, iconY + r * .55f, cx + r * 1.35f, iconY + r * 1.35f, ink)
            }
        }.apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            isForceDarkAllowed = false
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    if (optics.path.isEmpty) outline.setEmpty() else outline.setPath(optics.path)
                }
            }
            clipToOutline = true
        }

        fun matches(newVisuals: List<View>, newMaterials: List<View>, newLabel: TextView?, searchLabel: TextView) =
            label === newLabel && nativeLabel === searchLabel && visuals == newVisuals &&
                materials == newMaterials && panel.parent === target

        fun bindHeader(header: ViewGroup) {
            if (headerRef?.get() !== header) {
                releaseHeader()
                headerRef = WeakReference(header)
            }
            retainHeaderIfActive()
        }

        private fun retainHeaderIfActive() {
            if (!active || !panel.isAttachedToWindow || retainedHeader?.get() != null) return
            val header = headerRef?.get() ?: return
            // The same target can be moved to a replacement header before its posted rebind.
            var ancestor: View? = target
            repeat(12) {
                val view = ancestor ?: return
                if (view === header) {
                    retainedHeader = headerRef
                    AssistantHeaderLayerWarmup.retain(header)
                    return
                }
                ancestor = view.parent as? View
            }
        }

        private fun releaseHeader() {
            retainedHeader?.get()?.let(AssistantHeaderLayerWarmup::release)
            retainedHeader = null
        }

        fun mount(config: GlassConfig): Boolean {
            try {
                target.addView(panel, 0, FrameLayout.LayoutParams(-1, -1))
                refresh(config)
                return true
            } catch (failure: Throwable) {
                remove()
                throw failure
            }
        }

        fun refresh(config: GlassConfig) {
            settings = config
            applySizeSafely(config, panel.width, panel.height)
            refreshInk()
        }

        fun refreshInk() {
            if (!active) return
            val mode = headMode?.invoke(null) as? Int
            val resource = if (mode == 0) lightInk else darkInk
            val color = if (mode != null && resource != 0) target.context.getColor(resource)
                else nativeLabel.currentTextColor
            if (label != null && label.currentTextColor != color) {
                if (label.textColors !== appliedColors) nativeColors = label.textColors
                label.setTextColor(color)
                appliedColors = label.textColors
            }
            if (ink.color != color) {
                ink.color = color
                panel.invalidate()
            }
        }

        private fun setEffect(next: RenderEffect) {
            if (next !== effect) {
                material.setEffect(panel, next)
                effect = next
            }
        }

        private fun applySize(config: GlassConfig, width: Int, height: Int) {
            if (width <= 0 || height <= 0) return
            val next = optics.prepare(panel, config, width, height) ?: return
            setEffect(next)
            panel.invalidateOutline()
            if (!active) {
                originalClip = target.clipToOutline
                try {
                    materials.forEach(material::mute)
                    // The native picker clips all its children to a second, circular outline.
                    if (originalClip) target.clipToOutline = false
                    visuals.forEach { it.transitionAlpha = 0f }
                } catch (failure: Throwable) {
                    restoreVisuals()
                    throw failure
                }
                active = true
                refreshInk()
                retainHeaderIfActive()
                if (panel.isAttachedToWindow) frames.add(panel)
                val role = if (label == null) "add" else "search"
                Log.i(TAG, "LiquidButton backdrop active: $role ${width}x$height")
            }
            panel.invalidate()
        }

        // The host controls layout and can replace its rendering backend on reattach.
        // Keep a failed capability probe local to this control during a native layout pass.
        private fun applySizeSafely(config: GlassConfig, width: Int, height: Int) {
            try {
                applySize(config, width, height)
            } catch (e: Exception) {
                if (!reportedFailure) Log.w(TAG, "Unable to apply header backdrop", e)
                reportedFailure = true
            }
        }

        private fun restoreVisuals() {
            if (label != null && label.textColors === appliedColors) nativeColors?.let(label::setTextColor)
            materials.forEach(material::restore)
            if (originalClip) target.clipToOutline = true
            visuals.forEachIndexed { index, view -> view.transitionAlpha = previousAlpha[index] }
        }

        fun remove() {
            buttons.remove(target)
            settings = null
            frames.remove(panel)
            releaseHeader()
            if (active) restoreVisuals()
            active = false
            optics.release(panel)
            if (effect != null) material.setEffect(panel, null)
            effect = null
            target.removeView(panel)
        }
    }
}
