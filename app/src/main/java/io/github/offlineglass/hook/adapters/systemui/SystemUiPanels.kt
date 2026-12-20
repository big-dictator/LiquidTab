package io.github.offlineglass.hook.adapters.systemui

import android.content.Context
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.SeekBar
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.util.WeakHashMap

/** Native secondary controllers and volume columns retain every action, layout and animation. */
internal object SystemUiPanels {
    private data class Column(val slider: Method, val radius: Method, val progress: Method)
    private data class MediaPanel(val type: Class<*>, val frame: Method, val content: Method)
    private val columns = WeakHashMap<Class<*>, Result<Column>>()
    private val volumeClips = WeakHashMap<ViewGroup, SystemUiFillClip>()
    // The two ringer rows occupy separate rectangles. Group opacity would put
    // their live backdrop lenses into a transparent layer until alpha reaches 1.
    private val ringerFades = WeakHashMap<ViewGroup, Boolean>()
    private val directFades = WeakHashMap<ViewGroup, Boolean>()
    private fun updateFade(view: ViewGroup, original: Boolean) {
        val direct = SystemUiGlass.enabled(SystemUiScope.Mode.SHADE)
        if (direct && directFades.put(view, true) == null) {
            view.forceHasOverlappingRendering(false)
            view.invalidate()
        } else if (!direct && directFades.remove(view) != null) {
            view.forceHasOverlappingRendering(original)
            view.invalidate()
        }
    }
    private fun bindFade(group: ViewGroup) {
        updateFade(group, ringerFades.getOrPut(group) { group.hasOverlappingRendering() })
    }
    fun configChanged() { ringerFades.forEach { (view, original) -> updateFade(view, original) } }
    fun forget(loader: ClassLoader) {
        columns.keys.removeAll { it.classLoader === loader }
        volumeClips.keys.removeAll { it.javaClass.classLoader === loader }
    }

    private fun column(owner: Any, embedded: Boolean? = null, colors: SystemUiPanelPalette.Colors? = null) {
        val binding = columns.getOrPut(owner.javaClass) { runCatching {
            Column(SystemUiMemberContract.unique(owner.javaClass, "getSlider", SeekBar::class.java),
                SystemUiMemberContract.unique(owner.javaClass, "getRadius", Int::class.javaPrimitiveType),
                SystemUiMemberContract.unique(owner.javaClass, "getProgressView", View::class.java))
        } }.getOrThrow()
        val view = binding.slider.invoke(owner) as? View ?: return
        require(view.parent is ViewGroup && view.resources.getResourceEntryName(view.id) == "volume_column_slider")
        SystemUiGlass.slider(view, radius = radius(owner, binding.radius), secondary = embedded, controlColors = colors)
        val root = view.parent as ViewGroup
        id(root, "volume_column_icon")?.takeIf { it is ImageView && it.parent === root }
            ?.let(SystemUiControlBlend::preserveIndicator)
        val scope = SystemUiWindowBlur.scope(root)
        val grouped = embedded == true || scope == SystemUiScope.Mode.SHADE ||
            SystemUiMaterial.livePopup && (embedded == false || scope == SystemUiScope.Mode.POPUP)
        if (grouped) {
            if (scope == SystemUiScope.Mode.POPUP) bindFade(root)
            SystemUiVolumeContour.bind(root, view, root, view)
            SystemUiGlass.bindSliderContainer(view, root)
        }
        val backings = listOf("volume_column_slider_bg_glass", "volume_column_slider_bg_blend").mapNotNull { name ->
            id(root, name)?.takeIf { it.parent === root }?.also {
                SystemUiGlass.slider(it, radius(owner, binding.radius), nativeDecoration = true, secondary = embedded,
                    controlColors = colors)
                if (grouped) SystemUiVolumeContour.bind(root, view, it)
            }
        }
        if (embedded == true && backings.size == 2) SystemUiVolumeContour.shareSliderBackdrop(root, view, backings)
        (binding.progress.invoke(owner) as? View)?.let { fill ->
            SystemUiGlass.fill(fill, view, "miui_volume_color_accent")
            val group = fill.parent as? ViewGroup
            if (group != null && group.parent === root && id(root, "volume_column_view") === group &&
                volumeClips[group]?.host?.get() !== view) volumeClips[group] = SystemUiFillClip(view)
        }
    }

    private fun ringer(root: View, embedded: Boolean? = null, colors: SystemUiPanelPalette.Colors? = null) {
        if (embedded != null) {
            val fade = id(root, "miui_ringer_state_layout") as? ViewGroup
            val rows = fade?.let { id(it, "miui_ringer_btn_layout") as? ViewGroup }
            if (fade != null && rows?.parent === fade && id(rows, "ringer_layout")?.parent === rows &&
                id(rows, "dnd_layout")?.parent === rows) {
                bindFade(fade)
            }
        }
        for (name in listOf("ringer_layout", "dnd_layout")) id(root, name)?.let { button ->
            id(button, "miui_standard_btn")?.let {
                if (embedded == true) {
                    SystemUiGlass.circle(it)
                    SystemUiGlass.detailButton(it, colors, it.isSelected)
                    SystemUiVolumeContour.bind(it, it, it)
                } else {
                    SystemUiGlass.surface(it)
                    if (embedded == false) {
                        SystemUiGlass.detailButton(it, null, it.isSelected)
                        SystemUiVolumePopup.bind(it, id(button, "bg_blur"))
                    }
                }
            }
            id(button, "timer_seekbar")?.takeIf { it is SeekBar }?.let { timer ->
                SystemUiGlass.surface(timer, secondary = embedded, controlColors = colors)
                val group = timer.parent as? ViewGroup
                if (group != null && (embedded == true || embedded == false && SystemUiMaterial.livePopup)) {
                    // The standalone animator fades and scales this exact layout. A
                    // translucent offscreen layer starves its lens of the window below.
                    if (embedded == false && id(button, "timer_layout") === group) bindFade(group)
                    SystemUiVolumeContour.bind(group, timer, timer)
                    id(group, "volume_timer_view")?.takeIf { it.parent === group }?.let {
                        volumeClips[it as? ViewGroup ?: return@let] = SystemUiFillClip(timer)
                    }
                }
                id(button, "volume_timer_progress_view")?.let { SystemUiGlass.fill(it, timer) }
            }
        }
    }

    private fun radius(owner: Any, getter: Method): () -> Float {
        val ref = WeakReference(owner)
        return { ref.get()?.let { (getter.invoke(it) as Number).toFloat() } ?: Float.NaN }
    }
    private fun id(root: View, name: String): View? {
        val identifier = root.resources.getIdentifier(name, "id", "miui.systemui.plugin")
        return if (identifier != 0) root.findViewById(identifier) else null
    }
    private fun install(label: String, block: () -> Unit) {
        runCatching(block).onSuccess { SystemUiGlass.diagnostic("$label surface contracts installed") }
            .onFailure { SystemUiGlass.diagnostic("$label surface contract: ${it.javaClass.simpleName}: ${it.message}") }
    }

    fun install(loader: ClassLoader, handles: MutableList<XC_MethodHook.Unhook>,
        palettes: Lazy<SystemUiPanelPalette.Palettes>) {
        val panelColors by palettes
        install("secondary panel") {
            val type = Class.forName("miui.systemui.controlcenter.panel.secondary.SecondaryPanelControllerBase", false, loader)
            val media = runCatching {
                val contract = loader.loadClass("miui.systemui.controlcenter.panel.secondary.MediaToView")
                require(contract.isInterface)
                MediaPanel(contract, SystemUiMemberContract.unique(contract, "getItemFrame", ViewGroup::class.java),
                    SystemUiMemberContract.unique(contract, "getContent", ViewGroup::class.java))
            }.onFailure { SystemUiGlass.diagnostic("expanded media geometry contract: ${it.message}") }.getOrNull()
            val background = SystemUiMemberContract.unique(type, "getContentBg", View::class.java)
            val corner = SystemUiMemberContract.unique(type, "getContentBgRadius", Float::class.javaPrimitiveType)
            val update = SystemUiMemberContract.unique(type, "updateContentBg", Void.TYPE, Boolean::class.javaPrimitiveType)
                .apply { isAccessible = true }
            val contentClips = WeakHashMap<Any, WeakReference<View>>()
            handles.add(XposedBridge.hookMethod(update, object : XC_MethodHook() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    if (p.hasThrowable()) return
                    val view = background.invoke(p.thisObject) as? View ?: return
                    val group = view.parent as? ViewGroup
                    val isBrightness = group != null && id(group, "brightness_panel_bg") === view &&
                        id(group, "toggle_slider")?.parent === group
                    // The full player animates its own background radius from the source card
                    // to the native detail-panel radius. Keep the entire transition unscaled.
                    val isMedia = media != null && group != null && media.type.isInstance(p.thisObject) &&
                        id(group, "media_panel_bg") === view && media.frame.invoke(p.thisObject) === group &&
                        (media.content.invoke(p.thisObject) as? ViewGroup)?.parent === group
                    SystemUiGlass.surface(view, radius(p.thisObject, corner), nativeRadiusOnly = isMedia,
                        secondary = true, panelColors = panelColors)
                    if (view is ViewGroup) contentClips[p.thisObject] = WeakReference(view)
                    else contentClips.remove(p.thisObject)
                    if (isBrightness && group != null) {
                        SystemUiGlass.preferControllerRadius(view)
                        SystemUiVolumeContour.bind(group, view, view)
                    }
                }
            }))
            val setRadius = SystemUiMemberContract.unique(type, "setContentBgRadius", Void.TYPE, Float::class.javaPrimitiveType)
            handles.add(XposedBridge.hookMethod(setRadius, object : XC_MethodHook() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    if (!p.hasThrowable()) contentClips[p.thisObject]?.get()?.let {
                        SystemUiGlass.secondaryPanelRadiusChanged(it, p.args[0] as Float)
                    }
                }
            }))
        }
        install("side volume geometry and blur") { SystemUiVolumePopup.install(loader, handles) }
        install("volume window") {
            val root = Class.forName("com.android.systemui.miui.volume.VolumePanelView", false, loader)
            require(ViewGroup::class.java.isAssignableFrom(root))
            val type = Class.forName("com.android.systemui.miui.volume.VolumePanelViewController", false, loader)
            val init = SystemUiMemberContract.unique(type, "initPanelView", Void.TYPE).apply { isAccessible = true }
            val panel = type.getDeclaredField("mVolumePanelView").apply { isAccessible = true; require(this.type == root) }
            SystemUiMemberContract.unique(type, "setControlCenterPanel", Void.TYPE, Boolean::class.javaPrimitiveType)
            val embedded = type.getDeclaredField("isControlCenterPanel").apply {
                require(this.type == Boolean::class.javaPrimitiveType)
                isAccessible = true
            }
            fun bindScope(owner: Any) {
                val view = panel.get(owner) as? View ?: return
                val mode = if (embedded.getBoolean(owner)) SystemUiScope.Mode.SHADE else SystemUiScope.Mode.POPUP
                SystemUiWindowBlur.anchor(view, mode)
            }
            val resources = Class.forName("com.android.systemui.miui.volume.MiuiVolumeDialogRes", false, loader)
            val corner = SystemUiMemberContract.unique(resources, "getBgRadius", Int::class.javaPrimitiveType, Context::class.java)
            val getColumns = SystemUiMemberContract.unique(type, "getColumns", List::class.java)
            val temp = type.getDeclaredField("mTempColumn").apply {
                isAccessible = true; require(this.type.name == "com.android.systemui.miui.volume.VolumeColumn")
            }
            fun bind(owner: Any) {
                val view = panel.get(owner) as? View ?: return
                val inCenter = embedded.getBoolean(owner)
                // The transparent three-dot image is inside the column, not a surface.
                for (name in listOf("blur_frame", "miui_super_volume_collapsed_bg")) {
                    id(view, name)?.let { target ->
                        if (name == "blur_frame" && (inCenter || SystemUiMaterial.livePopup)) {
                            val frame = target.parent as? ViewGroup
                            if (frame != null && id(frame, "volume_dialog")?.parent === frame)
                                SystemUiVolumeContour.bind(frame, target, target)
                        }
                        val ref = WeakReference(target)
                        SystemUiGlass.surface(target, radius = {
                            ref.get()?.let { (corner.invoke(null, it.context) as Int).toFloat() } ?: Float.NaN
                        }, secondary = inCenter, panelColors = if (inCenter && name == "blur_frame") panelColors else null)
                    }
                }
                // volume_dialog_content is a layout host. Its native expanded drawable
                // o3_miui_volume_ringer_bg_blur is transparent; it must stay transparent.
                val models = getColumns.invoke(owner) as? List<*> ?: return
                require(models.size <= 16) { "Native volume column bound exceeded" }
                val colors = if (inCenter) panelColors.current() else null
                models.filterNotNull().forEach { require(temp.type.isInstance(it)); column(it, inCenter, colors) }
                temp.get(owner)?.let { column(it, inCenter, colors) }
                ringer(view, inCenter, colors)
            }
            handles.add(XposedBridge.hookMethod(init, object : XC_MethodHook() {
                // Both initController and reInit assign the real root before initPanelView.
                // Publish its owner before native code initializes any column or blur layer.
                override fun beforeHookedMethod(p: MethodHookParam) { bindScope(p.thisObject) }
                override fun afterHookedMethod(p: MethodHookParam) { if (!p.hasThrowable()) bind(p.thisObject) }
            }))
            val show = SystemUiMemberContract.unique(type, "showVolumePanelH", Void.TYPE, Int::class.javaPrimitiveType)
                .apply { isAccessible = true }
            handles.add(XposedBridge.hookMethod(show, object : XC_MethodHook() {
                override fun beforeHookedMethod(p: MethodHookParam) {
                    bindScope(p.thisObject)
                    bind(p.thisObject)
                }
            }))
            val update = SystemUiMemberContract.unique(type, "updateExpandedH", Void.TYPE,
                Boolean::class.javaPrimitiveType, Boolean::class.javaPrimitiveType, Boolean::class.javaPrimitiveType)
            handles.add(XposedBridge.hookMethod(update, object : XC_MethodHook() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    if (!embedded.getBoolean(p.thisObject) && !SystemUiMaterial.livePopup) SystemUiGlass.nativeAnimationFrame()
                }
            }))
        }
        install("brightness transition layer") {
            val type = Class.forName("miui.systemui.controlcenter.panel.secondary.brightness.BrightnessPanelSliderDelegate", false, loader)
            val background = SystemUiMemberContract.unique(type, "getBionicsProgressBg", View::class.java)
            val ordinary = SystemUiMemberContract.unique(type, "getVProgressBg", View::class.java)
            val inner = SystemUiMemberContract.unique(type, "getVToggleSliderInner", ViewGroup::class.java).apply { isAccessible = true }
            val progress = SystemUiMemberContract.unique(type, "getVProgress", View::class.java)
            val icon = SystemUiMemberContract.unique(type, "getVIcon", ImageView::class.java)
            val corner = SystemUiMemberContract.unique(type, "getOutlineRadius", Float::class.javaPrimitiveType)
            fun bind(owner: Any) {
                val layer = background.invoke(owner) as? View ?: return
                val normal = ordinary.invoke(owner) as? View ?: return
                require(layer !== normal && layer.parent === normal.parent && layer.parent is ViewGroup)
                require(layer.resources.getResourceEntryName(layer.id) == "bionics_progress_bg")
                // Keep both native animation targets, with one module material
                // while they cover the same part of the slider.
                val colors = panelColors.current()
                SystemUiGlass.slider(layer, radius = radius(owner, corner), nativeDecoration = true, secondary = true,
                    controlColors = colors)
                SystemUiGlass.slider(normal, radius = radius(owner, corner), secondary = true, controlColors = colors)
                SystemUiGlass.pairSliderTransitionLayer(layer, normal)
                val group = inner.invoke(owner) as? ViewGroup ?: return
                val fill = progress.invoke(owner) as? View ?: return
                if (normal.parent !== group || fill.parent !== group) return
                SystemUiGlass.preferControllerRadius(normal)
                SystemUiGlass.bindSliderContainer(normal, group)
                SystemUiVolumeContour.bind(group, normal, normal, layer)
                SystemUiGlass.fill(fill, normal, "toggle_slider_detail_progress_color")
                (icon.invoke(owner) as? ImageView)?.takeIf { it.parent === group }
                    ?.let(SystemUiControlBlend::preserveIndicator)
                SystemUiGlass.bindBrightnessFill(normal, fill, true)
                SystemUiVolumeContour.shareSliderBackdrop(group, normal, listOf(layer), drawBefore = fill)
            }
            for (semantic in listOf("applyMaterialBackground", "updateTransitionLayer", "updateBlendBlur")) {
                val method = if (semantic == "applyMaterialBackground") SystemUiMemberContract.unique(type, semantic, Void.TYPE)
                    else SystemUiMemberContract.unique(type, semantic, Void.TYPE, Boolean::class.javaPrimitiveType)
                method.isAccessible = true
                handles.add(XposedBridge.hookMethod(method, object : XC_MethodHook() {
                    override fun beforeHookedMethod(p: MethodHookParam) { bind(p.thisObject) }
                }))
            }
        }
        install("brightness detail button backgrounds") {
            val delegate = loader.loadClass("miui.systemui.controlcenter.panel.secondary.brightness.BrightnessPanelTilesDelegate")
            val tileView = loader.loadClass("miui.systemui.controlcenter.qs.tileview.QSTileItemView")
            val tile = loader.loadClass("com.android.systemui.plugins.qs.QSTile")
            val target = SystemUiMemberContract.unique(tileView, "getBlendTarget", View::class.java)
            val getState = tile.getMethod("getState")
            val state = getState.returnType.getField("state").apply { require(type == Int::class.javaPrimitiveType) }
            val style = SystemUiMemberContract.unique(delegate, "applyMaterialStyle", Void.TYPE, tileView, tile)
            handles.add(XposedBridge.hookMethod(style, object : XC_MethodHook() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    if (p.hasThrowable()) return
                    val owner = p.args[0] as? ViewGroup ?: return
                    val image = target.invoke(owner) as? ImageView ?: return
                    val current = getState.invoke(p.args[1]) ?: return
                    SystemUiGlass.detailButton(image, panelColors.current(), state.getInt(current) == 2, tileIcon = true)
                }
            }))
        }
        install("volume progress contour") {
            val type = Class.forName("com.android.systemui.miui.volume.RoundRectFrameLayout", false, loader)
            require(ViewGroup::class.java.isAssignableFrom(type))
            val draw = SystemUiMemberContract.unique(type, "dispatchDraw", Void.TYPE, Canvas::class.java)
            val getRadius = SystemUiMemberContract.unique(type, "getRadius", Int::class.javaPrimitiveType)
            val setRadius = SystemUiMemberContract.unique(type, "setRadius", Void.TYPE, Int::class.javaPrimitiveType)
            val hook = XposedBridge.framework().hook(draw)
                .setExceptionMode(io.github.libxposed.api.XposedInterface.ExceptionMode.PASSTHROUGH).intercept { chain ->
                val group = chain.thisObject as ViewGroup
                val clip = volumeClips[group]
                val track = clip?.host?.get()
                val config = SystemUiGlass.config
                // Record the fill boundary inside this group's own display list.
                // A parent canvas clip is not a reliable boundary for reordered Z children.
                val grouped = track != null && SystemUiVolumeContour.hostOf(track) != null
                if (clip == null || track == null || group.parent !== track.parent || config?.enabled != true ||
                    (!grouped && (SystemUiGlass.isNativeSdfMorph(track) ||
                    !config.systemUiGlasmioCurve && SystemUiGlass.cornerSmoothing(track, config) != SystemUiGlass.SLIDER_CURVE))) return@intercept chain.proceed()
                val canvas = chain.args[0] as Canvas
                val original = getRadius.invoke(group) as Int
                val save = canvas.save()
                try {
                    val r = if (grouped) SystemUiGlass.radius(track) else original * SystemUiGlass.radiusScale(track)
                    val smoothing = SystemUiGlass.cornerSmoothing(track, config)
                    // The native container clips its children with a plain round rect.
                    // Keep its child dispatch and scope the alternate contour to this draw.
                    if (!SystemUiVolumeContour.popupClips(track)) {
                        if (SystemUiGlass.owns(track)) canvas.clipPath(clip.backdrop(group.width, group.height, r, smoothing))
                        else clip.clipBackdrop(canvas, group.width, group.height, r, smoothing)
                    }
                    setRadius.invoke(group, 0)
                } catch (error: Exception) {
                    canvas.restoreToCount(save)
                    SystemUiGlass.diagnostic("volume contour: ${error.message}")
                    return@intercept chain.proceed()
                }
                try { chain.proceed() } finally {
                    canvas.restoreToCount(save)
                    setRadius.invoke(group, original)
                }
            }
            handles.add(XC_MethodHook.Unhook { hook.unhook() })
        }
        install("volume column") {
            val type = Class.forName("com.android.systemui.miui.volume.VolumeColumn", false, loader)
            val initialize = SystemUiMemberContract.unique(type, "initColumn", Void.TYPE, Context::class.java,
                ViewGroup::class.java, Int::class.javaPrimitiveType, Boolean::class.javaPrimitiveType,
                Boolean::class.javaPrimitiveType, Boolean::class.javaPrimitiveType)
            handles.add(XposedBridge.hookMethod(initialize, object : XC_MethodHook() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    column(p.thisObject)
                }
            }))
        }
        install("ringer buttons") {
            val type = Class.forName("com.android.systemui.miui.volume.MiuiRingerModeLayout", false, loader)
            val inflate = SystemUiMemberContract.unique(type, "onFinishInflate", Void.TYPE)
            handles.add(XposedBridge.hookMethod(inflate, object : XC_MethodHook() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    val view = p.thisObject as? View ?: return
                    ringer(view)
                }
            }))
            val helper = Class.forName("com.android.systemui.miui.volume.MiuiRingerModeLayout\$RingerButtonHelper", false, loader)
            val button = helper.getDeclaredField("mStandardView").apply { isAccessible = true; require(this.type == View::class.java) }
            val state = helper.getDeclaredField("mState").apply { isAccessible = true; require(this.type == Boolean::class.javaPrimitiveType) }
            val update = SystemUiMemberContract.unique(helper, "updateState", Void.TYPE)
            handles.add(XposedBridge.hookMethod(update, object : XC_MethodHook() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    (button.get(p.thisObject) as? View)?.let { SystemUiGlass.highlight(it, state.getBoolean(p.thisObject)) }
                }
            }))
        }
        install("brightness window") {
            val window = Class.forName("miui.systemui.plugin.brightness.window.BrightnessWindowView", false, loader)
            require(ViewGroup::class.java.isAssignableFrom(window))
            handles.addAll(XposedBridge.hookAllConstructors(window, object : XC_MethodHook() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    (p.thisObject as? View)?.let { SystemUiWindowBlur.anchor(it, SystemUiScope.Mode.SHADE) }
                }
            }))
            val type = Class.forName("miui.systemui.plugin.brightness.slider.BrightnessWindowSliderView", false, loader)
            val background = SystemUiMemberContract.unique(type, "getProgressBg", View::class.java)
            val container = SystemUiMemberContract.unique(type, "getSliderContainer", ViewGroup::class.java).apply { isAccessible = true }
            val progress = SystemUiMemberContract.unique(type, "getProgress", View::class.java).apply { isAccessible = true }
            val update = SystemUiMemberContract.unique(type, "updateMaterial", Void.TYPE)
            handles.add(XposedBridge.hookMethod(update, object : XC_MethodHook() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    val track = background.invoke(p.thisObject) as? View ?: return
                    val group = container.invoke(p.thisObject) as? ViewGroup ?: return
                    val fill = progress.invoke(p.thisObject) as? View ?: return
                    if (track.parent !== group || fill.parent !== group) return
                    SystemUiGlass.slider(track)
                    SystemUiGlass.bindSliderContainer(track, group)
                    SystemUiGlass.fill(fill, track)
                }
            }))

        }
    }
}
