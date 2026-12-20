package io.github.offlineglass.hook.adapters.systemui

import android.graphics.Outline
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.ImageView
import android.widget.TextView
import io.github.offlineglass.R
import io.github.offlineglass.config.ControlCenterExpandedCardMetrics
import io.github.offlineglass.config.ControlCenterMediaCardMetrics
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import kotlin.math.roundToInt

/** Layout and corner geometry of the Control Center media player. */
internal object SystemUiMediaCardCorners {
    private const val PLUGIN = "miui.systemui.plugin"
    private val entries = WeakHashMap<View, Entry>()
    private val roots = WeakHashMap<Any, WeakReference<ViewGroup>>()
    private val wideLoaders = WeakHashMap<ClassLoader, Boolean>()

    private class Entry(root: ViewGroup, cover: ImageView, device: ImageView, var metrics: ControlCenterMediaCardMetrics,
        private val wideViews: WideViews?) :
        View.OnLayoutChangeListener, View.OnAttachStateChangeListener {
        private val host = WeakReference(root)
        private val cover = WeakReference(cover)
        private val device = WeakReference(device)
        private var nativeLeft = device.left
        private var nativeTop = device.top
        private var coverGlasmio = false
        private var appliedCoverRadius: Float? = null
        private var nativeCoverOutline: ViewOutlineProvider? = null
        private val wideOutline = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                val radius = appliedCoverRadius ?: return
                if (view.width <= 0 || view.height <= 0) return
                outline.setPath(SystemUiGlassCurve.contour(view.width.toFloat(), view.height.toFloat(), radius, slider = true, glasmio = coverGlasmio))
            }
        }
        private var stockCoverBackground: Drawable? = null
        private var wideCoverBackground: Drawable? = null
        var expandedMetrics = ControlCenterExpandedCardMetrics.read(root.resources)
        var wide = false
            private set

        fun setWide(value: Boolean): Boolean {
            val root = host.get() ?: return false
            if (wide == value) return true
            if (value && wideViews == null) return false
            wide = value
            wideViews?.setVisible(root, value)
            updateCoverBackground()
            root.forceLayout()
            root.invalidateOutline()
            update()
            return true
        }

        fun coverRadius(radius: Float): Float {
            val side = if (wide) host.get()?.let { metrics.wideLayout(it.width, it.height)?.cover } else null
            return metrics.coverRadius(radius, side ?: metrics.coverSize)
        }
        fun timeline() = if (wide) wideViews?.timeline() else null

        fun updateCoverBackground() {
            val artwork = cover.get() ?: return
            if (!wide) {
                if (wideCoverBackground != null && artwork.background === wideCoverBackground) {
                    artwork.background = stockCoverBackground
                }
                stockCoverBackground = null
                return
            }
            if (wideCoverBackground == null) {
                val note = runCatching {
                    val module = artwork.context.createPackageContext("io.github.offlineglass", 0)
                    module.getDrawable(R.drawable.cc_media_cover_note)
                }.getOrNull() ?: return
                wideCoverBackground = LayerDrawable(arrayOf(ColorDrawable(0x1affffff), note))
            }
            if (artwork.background !== wideCoverBackground) {
                stockCoverBackground = artwork.background
                artwork.background = wideCoverBackground
            }
        }

        fun measureWide() {
            if (!wide) return
            val root = host.get() ?: return
            val geometry = metrics.wideLayout(root.measuredWidth, root.measuredHeight) ?: return
            cover.get()?.measure(exact(geometry.cover), exact(geometry.cover))
            wideViews?.measure(geometry)
        }

        fun layoutWide() {
            if (!wide) return
            val root = host.get() ?: return
            val geometry = metrics.wideLayout(root.width, root.height) ?: return
            place(root, cover.get(), geometry.inset, geometry.inset)
            wideViews?.layout(root, geometry)
            update()
        }

        init {
            root.addOnLayoutChangeListener(this)
            root.addOnAttachStateChangeListener(this)
            device.addOnLayoutChangeListener(this)
        }

        fun owns(cover: View, device: View) = this.cover.get() === cover && this.device.get() === device

        override fun onLayoutChange(view: View, left: Int, top: Int, right: Int, bottom: Int,
            oldLeft: Int, oldTop: Int, oldRight: Int, oldBottom: Int) {
            if (view === device.get()) {
                nativeLeft = left
                nativeTop = top
            }
            update()
        }

        override fun onViewAttachedToWindow(view: View) = update()
        override fun onViewDetachedFromWindow(view: View) = update(restore = true)

        fun unbind() {
            setWide(false)
            update(restore = true)
            host.get()?.let {
                it.removeOnLayoutChangeListener(this)
                it.removeOnAttachStateChangeListener(this)
            }
            device.get()?.removeOnLayoutChangeListener(this)
        }

        fun update(restore: Boolean = false) {
            val root = host.get() ?: return
            val output = device.get()?.takeIf { it.parent === root } ?: return
            val artwork = cover.get()?.takeIf { it.parent === root } ?: return
            val radius = if (!restore && limit(root) != null) runCatching { SystemUiGlass.radius(root) }
                .onFailure { SystemUiGlass.diagnostic("media card radius: ${it.javaClass.simpleName}") }.getOrNull()
                else null
            val artworkRadius = radius?.let(::coverRadius)
            val continuous = wide && artworkRadius != null && SystemUiGlass.config?.systemUiShadeContinuousCorners == true
            if (continuous && artwork.outlineProvider !== wideOutline) {
                nativeCoverOutline = artwork.outlineProvider
                artwork.outlineProvider = wideOutline
            } else if (!continuous && artwork.outlineProvider === wideOutline) {
                artwork.outlineProvider = nativeCoverOutline
                nativeCoverOutline = null
            }
            val glasmio = continuous && SystemUiGlass.config?.systemUiGlasmioCurve == true
            if (appliedCoverRadius != artworkRadius || coverGlasmio != glasmio) {
                coverGlasmio = glasmio
                appliedCoverRadius = artworkRadius
                artwork.invalidateOutline()
            }
            if (output.width <= 0 || output.height <= 0) return
            val inset = radius?.let(metrics::deviceCenterInset)
            val left = if (inset == null) nativeLeft else if (root.layoutDirection == View.LAYOUT_DIRECTION_RTL)
                (inset - output.width * .5f).roundToInt()
            else (root.width - inset - output.width * .5f).roundToInt()
            val top = inset?.let { (it - output.height * .5f).roundToInt() } ?: nativeTop
            if (output.left != left) output.offsetLeftAndRight(left - output.left)
            if (output.top != top) output.offsetTopAndBottom(top - output.top)
        }
    }

    fun limit(view: View): Float? {
        val entry = entries[view] ?: return null
        if (SystemUiGlass.config?.enabled != true || !view.isAttachedToWindow ||
            view.width <= 0 || view.height <= 0 || SystemUiScope.mainPanel(view) == null) return null
        return expandedMetrics(view)?.maxRadius(view.width.toFloat(), view.height.toFloat())
            ?: entry.metrics.maxRadius(view.width.toFloat(), view.height.toFloat(), entry.wide)
    }

    fun expandedMetrics(view: View) = entries[view]?.takeIf { it.wide }?.expandedMetrics

    fun isWide(view: View) = entries[view]?.wide == true
    fun timeline(view: View) = entries[view]?.timeline()
    fun wideAvailable(loader: ClassLoader?) = wideLoaders[loader] == true
    fun setWide(view: View, wide: Boolean) = entries[view]?.setWide(wide) == true

    fun refresh() {
        entries.values.toList().forEach { it.update() }
    }

    fun install(holder: Class<*>, handles: MutableList<XC_MethodHook.Unhook>) {
        val hooks = mutableListOf<XC_MethodHook.Unhook>()
        runCatching {
            val loader = holder.classLoader ?: error("Missing media holder class loader")
            val fromView = loader.loadClass("miui.systemui.controlcenter.panel.secondary.MediaFromView")
            require(fromView.isAssignableFrom(holder))
            val binding = holder.declaredFields.single { field ->
                field.type.enclosingClass == holder.enclosingClass &&
                    runCatching { SystemUiMemberContract.unique(field.type, "isWide", Boolean::class.javaPrimitiveType) }.isSuccess
            }.apply { isAccessible = true }
            val wide = SystemUiMemberContract.unique(binding.type, "isWide", Boolean::class.javaPrimitiveType)
            val root = SystemUiMemberContract.unique(holder, "getContentView", ViewGroup::class.java)
            val cover = SystemUiMemberContract.unique(holder, "getCoverView", View::class.java)
            val device = SystemUiMemberContract.unique(holder, "getDeviceIconView", View::class.java)
            val update = SystemUiMemberContract.unique(holder, "updateRadius", Void.TYPE)
            val cardRadius = SystemUiMemberContract.unique(holder, "getCornerRadius", Float::class.javaPrimitiveType)
            val coverRadius = SystemUiMemberContract.unique(holder, "getCoverRadius", Float::class.javaPrimitiveType)
            val panelType = loader.loadClass("miui.systemui.controlcenter.panel.main.media.MediaPlayerPanel")
            val timeline by lazy(LazyThreadSafetyMode.NONE) {
                runCatching { SystemUiMediaCardProgress.Source(loader) }
                    .onFailure { SystemUiGlass.diagnostic("media timeline contract: ${it.message}") }.getOrNull()
            }
            hooks += XposedBridge.hookMethod(update, object : XC_MethodHook() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    if (p.hasThrowable() || wide.invoke(binding.get(p.thisObject)) != false) return
                    val panel = root.invoke(p.thisObject) as? ViewGroup ?: return
                    val artwork = cover.invoke(p.thisObject) as? ImageView ?: return
                    val output = device.invoke(p.thisObject) as? ImageView ?: return
                    val metrics = ControlCenterMediaCardMetrics.read(panel.resources)
                    if (!panelType.isInstance(panel) || !named(panel, "media_player") || artwork.parent !== panel || output.parent !== panel ||
                        !named(artwork, "cover") || !named(output, "device_icon") || metrics == null) {
                        entries.remove(panel)?.unbind()
                        roots.remove(p.thisObject)
                        SystemUiGlass.diagnostic("media card corners: square player resources or child structure unavailable")
                        return
                    }
                    val previous = entries[panel]
                    val entry = if (previous != null && previous.owns(artwork, output)) previous else {
                        previous?.unbind()
                        Entry(panel, artwork, output, metrics, WideViews.bind(panel) { timeline }).also { entries[panel] = it }
                    }
                    roots[p.thisObject] = WeakReference(panel)
                    entry.metrics = metrics
                    entry.expandedMetrics = ControlCenterExpandedCardMetrics.read(panel.resources)
                    entry.updateCoverBackground()
                    entry.update()
                }
            })
            hooks += XposedBridge.hookMethod(coverRadius, object : XC_MethodHook() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    if (p.hasThrowable()) return
                    val panel = roots[p.thisObject]?.get() ?: return
                    val entry = entries[panel] ?: return
                    if (limit(panel) != null) p.result = entry.coverRadius(SystemUiGlass.radius(panel))
                }
            })
            hooks += XposedBridge.hookMethod(cardRadius, object : XC_MethodHook() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    if (p.hasThrowable()) return
                    val panel = roots[p.thisObject]?.get() ?: return
                    if (limit(panel) != null && !SystemUiGlass.isNativeSdfMorph(panel)) p.result = SystemUiGlass.radius(panel)
                }
            })
            val wideHooks = mutableListOf<XC_MethodHook.Unhook>()
            runCatching {
                val parent = panelType.superclass
                val measure = SystemUiMemberContract.unique(parent, "onMeasure", Void.TYPE,
                    Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
                val layout = SystemUiMemberContract.unique(parent, "onLayout", Void.TYPE, Boolean::class.javaPrimitiveType,
                    Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
                wideHooks += XposedBridge.hookMethod(measure, object : XC_MethodHook() {
                    override fun afterHookedMethod(p: MethodHookParam) {
                        if (!p.hasThrowable() && panelType.isInstance(p.thisObject)) entries[p.thisObject as View]?.measureWide()
                    }
                })
                wideHooks += XposedBridge.hookMethod(layout, object : XC_MethodHook() {
                    override fun afterHookedMethod(p: MethodHookParam) {
                        if (!p.hasThrowable() && panelType.isInstance(p.thisObject)) entries[p.thisObject as View]?.layoutWide()
                    }
                })
                wideLoaders[loader] = true
            }.onSuccess { hooks += wideHooks }.onFailure {
                wideHooks.forEach(XC_MethodHook.Unhook::unhook)
                SystemUiGlass.diagnostic("wide media layout: ${it.message}")
            }
        }.onSuccess { handles += hooks }.onFailure {
            hooks.forEach(XC_MethodHook.Unhook::unhook)
            SystemUiGlass.diagnostic("media card corners: ${it.message}")
        }
    }

    private fun named(view: View, name: String): Boolean =
        view.id != View.NO_ID && view.id == view.resources.getIdentifier(name, "id", PLUGIN)

    private fun exact(size: Int) = View.MeasureSpec.makeMeasureSpec(size, View.MeasureSpec.EXACTLY)

    private fun place(root: View, child: View?, start: Int, top: Int) {
        if (child == null || child.visibility == View.GONE) return
        val width = child.measuredWidth
        val left = if (root.layoutDirection == View.LAYOUT_DIRECTION_RTL) root.width - start - width else start
        child.layout(left, top, left + width, top + child.measuredHeight)
    }

    private class WideViews(title: TextView, artist: TextView, empty: TextView, audio: ViewGroup,
        private val source: () -> SystemUiMediaCardProgress.Source?) {
        private val title = WeakReference(title)
        private val artist = WeakReference(artist)
        private val empty = WeakReference(empty)
        private val audio = WeakReference(audio)
        private var timeline = WeakReference<SystemUiMediaCardProgress>(null)
        fun timeline() = timeline.get()?.takeIf { it.visibility == View.VISIBLE }

        fun setVisible(root: ViewGroup, visible: Boolean) {
            val progress = timeline.get() ?: if (visible) {
                val model = source() ?: return
                runCatching {
                    SystemUiMediaCardProgress(root.context, model).also { view ->
                        view.visibility = View.GONE
                        root.addView(view, 0, 0)
                        timeline = WeakReference(view)
                    }
                }.onFailure { SystemUiGlass.diagnostic("media timeline view: ${it.javaClass.simpleName}") }.getOrNull()
                    ?: return
            } else return
            progress.visibility = if (visible) View.VISIBLE else View.GONE
        }

        fun measure(g: ControlCenterMediaCardMetrics.WideLayout) {
            val line = View.MeasureSpec.makeMeasureSpec(g.lineHeight, View.MeasureSpec.AT_MOST)
            title.get()?.measure(exact(g.headerWidth), line)
            artist.get()?.measure(exact(g.headerWidth), line)
            empty.get()?.measure(exact(g.headerWidth), line)
            audio.get()?.measure(exact(g.width), exact(g.controlsHeight))
            timeline.get()?.measure(exact(g.width), exact(g.progressHeight))
        }

        fun layout(root: ViewGroup, g: ControlCenterMediaCardMetrics.WideLayout) {
            place(root, title.get(), g.start, g.inset)
            place(root, artist.get(), g.start, g.inset + g.lineHeight)
            place(root, empty.get(), g.start, g.inset)
            place(root, audio.get(), g.start, g.controlsTop)
            val progress = timeline.get()
            if (progress != null) {
                title.get()?.let { progress.setTint(it.currentTextColor) }
                place(root, progress, g.start, g.progressTop)
            }
        }

        companion object {
            fun bind(root: ViewGroup, source: () -> SystemUiMediaCardProgress.Source?): WideViews? {
                fun child(name: String): View? {
                    val id = root.resources.getIdentifier(name, "id", PLUGIN)
                    return if (id == 0) null else root.findViewById<View>(id)?.takeIf { it.parent === root }
                }
                return WideViews(child("title") as? TextView ?: return null, child("artist") as? TextView ?: return null,
                    child("empty_state") as? TextView ?: return null, child("audio_container") as? ViewGroup ?: return null, source)
            }
        }
    }
}
