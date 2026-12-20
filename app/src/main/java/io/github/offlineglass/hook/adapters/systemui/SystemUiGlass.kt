package io.github.offlineglass.hook.adapters.systemui

import io.github.offlineglass.config.ConfigContract
import android.content.*
import android.graphics.Canvas
import android.graphics.Outline
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.os.Handler
import android.os.Looper
import android.view.*
import android.widget.ImageView
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.util.WeakHashMap

/** SystemUI-only ownership. Stable semantic names plus signatures/resources/parent contracts. */
internal object SystemUiGlass {
    private const val PACKAGE = "com.android.systemui"
    private val main = Handler(Looper.getMainLooper())
    private val plates = WeakHashMap<View, Plate>()
    private val notificationMedia = WeakHashMap<View, Boolean>()
    private val candidates = WeakHashMap<View, Pair<Boolean, Boolean>>()
    // The plugin can detach and reattach a cached detail tile without publishing
    // its style again. Keep just its role and last native state, never its controller.
    private class DetailControl(val colors: SystemUiPanelPalette.Colors, var active: Boolean?)
    private val detailControls = WeakHashMap<View, DetailControl>()
    private data class DetailFooter(val radius: Float, val pressedColor: Int)
    private val detailFooters = WeakHashMap<View, DetailFooter>()
    private enum class SmallGlassButton { EDIT, COMPLETE_EDIT, GROUP_COLLAPSE }
    private data class ButtonMaterial(val role: SmallGlassButton, val colors: SystemUiPanelPalette.Colors?)
    private val smallGlassButtons = WeakHashMap<View, ButtonMaterial>()
    private val nativeBackgroundMode by lazy {
        runCatching { SystemUiMemberContract.unique(View::class.java, "getMiBackgroundBlurMode", Int::class.javaPrimitiveType) }
            .getOrNull()
    }
    private val nativeSliderDecorations = WeakHashMap<View, Boolean>()
    private val cardRoots = WeakHashMap<View, String>()
    private val brightnessFills = WeakHashMap<View, WeakReference<View>>()
    private val brightnessTracks = WeakHashMap<View, SystemUiBrightnessMask>()
    private val mirrorTracks = WeakHashMap<View, Boolean>()
    private val sliderFills = WeakHashMap<View, WeakReference<View>>()
    private val sliderCompanions = WeakHashMap<View, WeakReference<View>>()
    private val sdfMorphs = WeakHashMap<View, Boolean>()
    private val sliderTracks = WeakHashMap<View, WeakReference<View>>()
    // The track can detach and reattach without rebuilding its holder.
    private val sliderCornerContainers = WeakHashMap<View, WeakReference<View>>()
    // A volume window samples the shade beneath it; it must not share the shade's excluded input.
    private val scenes = WeakHashMap<View, MutableMap<SystemUiScope.Mode, SystemUiScene>>()
    fun modeFor(view: View) = modeFor(view, plates[view])
    private fun modeFor(view: View, plate: Plate?, notificationRow: Boolean = plate?.notification == true): SystemUiScope.Mode {
        // The long-press window outlives the shade's expansion flag.
        if (plate?.material?.modalSource != null) return SystemUiScope.Mode.SHADE
        if (SystemUiControlGeometry.isStackDetail(view)) return SystemUiScope.Mode.SHADE
        val button = smallGlassButtons[view]?.role
        if (button == SmallGlassButton.EDIT || button == SmallGlassButton.COMPLETE_EDIT) return SystemUiScope.Mode.SHADE
        val mode = SystemUiScope.mode(view)
        if (mode == SystemUiScope.Mode.KEYGUARD &&
            (notificationRow || notificationMedia.containsKey(view) || isGroupCollapseButton(view) ||
                SystemUiLockscreen.isShortcut(view)))
            return SystemUiScope.Mode.LOCKSCREEN_NOTIFICATION
        if (notificationRow && mode == SystemUiScope.Mode.SHADE && SystemUiHeadsUp.ownsBackground(view))
            return SystemUiScope.Mode.OVERLAY
        return mode
    }
    fun cornerSmoothing(view: View, value: GlassConfig, mode: SystemUiScope.Mode = modeFor(view)): Float =
        if (mode.usesShadeSettings) {
            when {
                !value.systemUiShadeContinuousCorners -> 0f
                value.systemUiGlasmioCurve -> GLASMIO_CURVE
                SystemUiVolumePopup.isButton(view) -> 0f
                SystemUiControlGeometry.isStackDetail(view) || usesSliderCurve(view) || isSmallGlassButton(view) -> SLIDER_CURVE
                else -> SHADE_MIUIX_CURVE
            }
        } else value.cornerSmoothing

    // Outside the global preference's [-2, 1] range. Only shade surfaces use this contour.
    const val SHADE_MIUIX_CURVE = -3f
    const val SLIDER_CURVE = -4f
    const val GLASMIO_CURVE = -5f

    fun isSlider(view: View) = sliderTracks[view]?.get() != null

    fun usesSliderCurve(view: View) = isSlider(view) ||
        preservesNativeRadius(view) ||
        (SystemUiControlGeometry.usesSliderCurve(view) && !SystemUiFusionLayout.isExpanded(view))

    fun slider(view: View, radius: (() -> Float)? = null, nativeDecoration: Boolean = false,
        secondary: Boolean? = null, controlColors: SystemUiPanelPalette.Colors? = null) {
        if (nativeDecoration) nativeSliderDecorations[view] = true
        if (sliderTracks[view]?.get() !== view) sliderTracks[view] = WeakReference(view)
        surface(view, radius, secondary = secondary, controlColors = controlColors)
    }

    fun radiusScale(view: View, notificationRow: Boolean = plates[view]?.notification == true): Float {
        val value = config ?: return 1f
        if (!value.enabled || preservesNativeRadius(view)) return 1f
        val percent = (if (detailFooters.containsKey(view)) SystemUiControlGeometry.horizontalButtonPercent()
            else SystemUiControlGeometry.percent(view)) ?: if (notificationRow || notificationMedia.containsKey(view) ||
                view is ViewGroup && plates[view]?.material?.modalSource != null)
            value.systemUiNotificationCornerPercent else value.systemUiShadeCornerPercent
        return if (percent != 100f && !circular(view) && usesPanelRadius(view, notificationRow)) percent / 100f else 1f
    }

    fun scaledCornerRadius(view: View, nativeRadius: Float): Float {
        val plate = plates[view]
        if (plate?.nativeRadiusOnly == true) {
            return plate.radiusReader?.invoke()?.takeIf { it.isFinite() && it >= 0f } ?: nativeRadius
        }
        if (isNativeSdfMorph(view)) {
            SystemUiSecondaryRadius.corrected(view, nativeRadius, radiusScale(view))?.let { return it }
        }
        val expanded = SystemUiFusionLayout.expandedMetrics(view) ?:
            SystemUiMediaCardCorners.expandedMetrics(view)?.takeIf { SystemUiScope.mainPanel(view) != null }
        if (expanded != null && config?.enabled == true)
            return (expanded.nativeRadius * radiusScale(view))
            .coerceAtMost(expanded.maxRadius(view.width.toFloat(), view.height.toFloat()))
        val radius = nativeRadius * radiusScale(view)
        val limit = SystemUiMediaCardCorners.limit(view) ?: SystemUiControlGeometry.stackRadiusLimit(view)
        return limit?.let(radius::coerceAtMost) ?: radius
    }
    fun preservesNativeRadius(view: View) = plates[view]?.nativeRadiusOnly == true
    fun usesPanelRadius(view: View, notificationRow: Boolean = plates[view]?.notification == true): Boolean {
        val mode = modeFor(view, plates[view], notificationRow)
        if (mode == SystemUiScope.Mode.LOCKSCREEN_NOTIFICATION && config?.lockEnabled != true) return false
        return (mode.usesShadeSettings || SystemUiControlGeometry.isStackDetail(view)) &&
            !SystemUiScope.isIslandWindow(view)
    }

    fun pairSliderTransitionLayer(decoration: View, track: View) {
        if (decoration.parent === track.parent && decoration.parent != null)
            sliderCompanions[decoration] = WeakReference(track)
    }

    fun sliderCompanion(decoration: View): View? =
        sliderCompanions[decoration]?.get()?.takeIf { it.parent === decoration.parent && it.parent != null }

    fun nativeSdfMorph(view: View, active: Boolean, keepLens: Boolean = false) {
        val previous = sdfMorphs[view]
        if (active && previous == keepLens || !active && previous == null) return
        if (active) sdfMorphs[view] = keepLens else sdfMorphs.remove(view)
        plates[view]?.let { plate ->
            if (active) {
                plate.clearNativeCurve(view)
                if (keepLens) plate.material.volumeMorphTarget = true else plate.material.stopMotion()
            } else if (previous == false && plate.nativeBase && view.isShown && view.alpha > 0f) {
                plate.material.resumeShadeOptics()
            }
            view.invalidateOutline()
            view.invalidate()
        }
    }

    fun isNativeSdfMorph(view: View) = sdfMorphs.containsKey(view)

    private fun nativeCurve(view: View, mode: SystemUiScope.Mode = modeFor(view),
        island: Boolean = SystemUiScope.isIslandWindow(view)): Boolean = config?.let {
        it.enabled && it.systemUiShadeContinuousCorners && mode.usesShadeSettings && !island &&
            (mode != SystemUiScope.Mode.LOCKSCREEN_NOTIFICATION || it.lockEnabled) &&
            !isSmallGlassButton(view) && !drawsSecondaryMaterial(view) && !sdfMorphs.containsKey(view) &&
            (!enabled(mode) || plates[view]?.nativeBase == true || nativeSliderDecorations.containsKey(view))
    } == true

    fun sceneFor(view: View): SystemUiScene {
        val mode = modeFor(view)
        return scenes.getOrPut(view.rootView) { mutableMapOf() }.getOrPut(mode) { SystemUiScene(mode) }
    }
    private inline fun eachScene(action: (SystemUiScene) -> Unit) { scenes.values.forEach { it.values.forEach(action) } }
    fun nativeBlurMaximumChanged() {
        SystemUiVolumePopup.configChanged()
        eachScene { it.nativeBlurMaximumChanged() }
    }
    fun surface(view: View, radius: (() -> Float)? = null, nativeRadiusOnly: Boolean = false,
        secondary: Boolean? = null, panelColors: SystemUiPanelPalette.Palettes? = null,
        controlColors: SystemUiPanelPalette.Colors? = null) {
        val plate = register(view, false)
        if (secondary != null) {
            plate.secondary = secondary
            // The animator binds the same track again without publishing a palette.
            if (!secondary || controlColors != null) bindDetailControl(view, plate, controlColors, null)
        }
        if (radius != null) plate.radiusReader = radius
        if (panelColors != null) {
            plate.panelColors = panelColors.current()
            if (radius != null) plate.useControllerRadius = true
        }
        if (nativeRadiusOnly) {
            plate.nativeRadiusOnly = true
            plate.useControllerRadius = true
        }
        // Controllers publish the background while preparing layout. Let the
        // animation bind it once the native panel has measured its content.
        if (panelColors == null) plate.ready()
        view.invalidate()
    }
    fun drawsSecondaryMaterial(view: View) = plates[view]?.secondaryReplaced == true
    fun drawsSecondaryPanel(view: View) = plates[view]?.let { it.secondaryPanel && it.secondaryReplaced } == true
    fun secondaryPalette(view: View) = plates[view]?.takeIf { it.secondaryReplaced }?.let {
        if (it.material.modalSource != null || isGroupCollapseButton(view)) notificationColors else it.neutralColors
    }
    private var notificationColors = SystemUiPanelPalette.clear
    private var notificationBaseColor: Int? = null
    fun notificationPalette(view: View): SystemUiPanelPalette.Colors? =
        notificationColors.takeIf { drawsNotification(view) }
    fun lockscreenNotificationFill(view: View, config: GlassConfig): Int =
        notificationBaseColor ?: config.surfaceTintColor(darkSurface(view))
    fun isMediaSurface(view: View) = cardRoots[view] == "media" || preservesNativeRadius(view)
    fun isSmallGlassButton(view: View) = smallGlassButtons.containsKey(view)
    fun isGroupCollapseButton(view: View) = smallGlassButtons[view]?.role == SmallGlassButton.GROUP_COLLAPSE
    fun smallButtonHasClip(view: View) =
        isSmallGlassButton(view) && plates[view]?.secondaryOwnsOutline == true && view.clipToOutline
    fun hasBackgroundBlur(view: View) = runCatching { (nativeBackgroundMode?.invoke(view) as? Int ?: 0) > 0 }
        .getOrDefault(false)
    fun editHeaderBackdrop(view: View): View? {
        if (smallGlassButtons[view]?.role != SmallGlassButton.COMPLETE_EDIT) return null
        val parent = view.parent as? View ?: return null
        return parent.takeIf { resource(it) == "customize_header" && it.isAttachedToWindow &&
            hasBackgroundBlur(it) }
    }
    fun modalSurface(view: View, source: SystemUiNotificationModal.Source, radius: Float? = null, overlay: Int = 0) {
        val plate = register(view, false)
        // Only the binder's attachment listener may opt a reused view back in.
        candidates.remove(view)
        plate.material.modalSource = source
        plate.secondary = true
        plate.circular = radius == null
        plate.useControllerRadius = radius != null
        if (radius != null) plate.radiusReader = { radius }
        plate.modalOverlay = overlay
        plate.panelColors = notificationColors
        view.invalidate()
    }
    private fun smallGlassButton(view: View, kind: SmallGlassButton, colors: SystemUiPanelPalette.Colors? = null) {
        smallGlassButtons[view] = ButtonMaterial(kind, colors)
        val plate = register(view, false)
        plate.secondary = true
        plate.panelColors = colors
        view.invalidateOutline()
        view.invalidate()
    }
    fun panelOverlayColor(view: View): Int {
        val color = plates[view]?.modalOverlay ?: 0
        if (!view.isPressed) return color
        if (color == 0) return detailFooters[view]?.pressedColor ?: 0
        return (color and 0xffffff) or (((color ushr 24) + 22).coerceAtMost(255) shl 24)
    }

    fun detailButton(view: View, colors: SystemUiPanelPalette.Colors?, active: Boolean, tileIcon: Boolean = false) {
        if (colors == null && plates[view]?.statefulControl != true) return
        val plate = register(view, false, tileIcon)
        if (plate.control?.colors === colors && plate.control?.active == active) return
        bindDetailControl(view, plate, colors, active)
        plate.highlighted = active
        plate.ready()
        view.invalidate()
    }
    private fun bindDetailControl(view: View, plate: Plate, colors: SystemUiPanelPalette.Colors?, active: Boolean?) {
        if (colors == null) {
            if (plate.control != null) detailControls.remove(view)
            plate.control = null
        } else if (plate.control?.colors === colors) {
            plate.control?.active = active
        } else {
            plate.control = DetailControl(colors, active).also { detailControls[view] = it }
        }
    }
    fun secondaryPanelRadiusChanged(view: View, radius: Float) {
        val plate = plates[view]?.takeIf { it.secondaryOwnsOutline } ?: return
        if (plate.lastSecondaryRadius == radius) return
        plate.lastSecondaryRadius = radius
        view.invalidateOutline()
        view.invalidate()
    }
    fun owns(view: View) = plates[view]?.owned == true
    fun highlight(view: View, active: Boolean) {
        val plate = register(view, false)
        if (plate.highlighted != active) {
            plate.highlighted = active
            if (plate.statefulControl) {
                plate.control?.active = active
                plate.ready()
            }
            view.invalidate()
        }
    }
    fun bindSliderContainer(track: View, container: ViewGroup) {
        if (track.parent !== container) return
        val previous = sliderCornerContainers[track]?.get()
        if (previous === container) return
        previous?.let {
            SystemUiNativeCorners.clear(it)
            SystemUiShadeOutline.forget(it)
        }
        sliderCornerContainers[track] = WeakReference(container)
        SystemUiShadeOutline.bind(container, track)
    }

    fun preferControllerRadius(view: View) { plates[view]?.useControllerRadius = true }

    fun bindBrightnessFill(track: View, fill: View, active: Boolean) {
        if (track.parent == null || track.parent !== fill.parent) return
        val previous = brightnessTracks[track]
        if (active && previous?.fill?.get() === fill || !active && previous == null) return
        previous?.fill?.get()?.let(brightnessFills::remove)
        if (active) {
            brightnessFills[fill] = WeakReference(track)
            brightnessTracks[track] = SystemUiBrightnessMask(fill)
            plates[track]?.material?.volumeMorphTarget = true
        } else brightnessTracks.remove(track)
        track.invalidate()
        (track.parent as? View)?.invalidate()
    }

    fun fill(view: View, backdrop: View, indicatorColor: String? = null) {
        require(view !== backdrop && view.parent != null)
        SystemUiControlBlend.preserveIndicator(view)
        if (indicatorColor != null) SystemUiSliderColor.bind(view, indicatorColor)
        if (isSlider(backdrop)) {
            if (sliderFills[view]?.get() !== backdrop) sliderFills[view] = WeakReference(backdrop)
            plates.remove(view)?.let { plate ->
                plate.stopObserving(view)
                plate.leaveScene()
                SystemUiShadeOutline.forget(view)
            }
            candidates.remove(view)
            return
        }
        val plate = register(view, false)
        if (plate.fillClip?.host?.get() !== backdrop) plate.fillClip = SystemUiFillClip(backdrop)
        plate.highlighted = true
        plate.ready()
        view.invalidate()
    }
    fun filledArea(view: View): SystemUiFillClip? {
        val plate = plates[view] ?: return null
        return plate.fillClip?.also { it.read(view, if (plate.nativeBase) view.outlineProvider else plate.outline) }
    }
    fun isPlate(view: View) = plates.containsKey(view)
    fun drawsNotification(view: View) = plates[view]?.let { it.notification && (it.owned || it.nativeBase) } == true
    fun isNotificationBackground(view: View) = plates[view]?.notification == true
    fun isFill(view: View) = sliderFills[view]?.get() != null || plates[view]?.fillClip != null
    fun circular(view: View): Boolean = nativeCircular(view) &&
        (config?.enabled != true || (SystemUiControlGeometry.percent(view) ?: 100f) >= 100f)

    fun nativeCircular(view: View): Boolean {
        if (SystemUiVolumePopup.isButton(view) || SystemUiControlGeometry.wideTileRadius(view) != null) return false
        if (SystemUiControlGeometry.compactNetwork(view)) return true
        val plate = plates[view] ?: return false
        val drawable = if (plate.owned) plate.background else view.background
        return plate.circular || (drawable is android.graphics.drawable.GradientDrawable &&
            drawable.shape == android.graphics.drawable.GradientDrawable.OVAL)
    }
    fun circle(view: View) {
        val plate = register(view, false)
        if (!plate.circular) { plate.circular = true; view.invalidateOutline(); view.invalidate() }
    }
    fun volumeOutline(view: View): android.graphics.Path? {
        val value = config ?: return null
        return plates[view]?.material?.outline(view.width.toFloat(), view.height.toFloat(),
            radius(view), cornerSmoothing(view, value))
    }
    private val loaders = WeakHashMap<ClassLoader, Boolean>()
    private val pluginHooks = WeakHashMap<ClassLoader, MutableList<XC_MethodHook.Unhook>>()
    private val diagnostics = mutableSetOf<String>()
    private var writing = false
    private var installed = false
    @Volatile var config: GlassConfig? = null
        private set
    fun diagnostic(message: String) { if (diagnostics.size < 64 && diagnostics.add(message)) android.util.Log.i("LiquidTab-SystemUI", message) }
    fun renderFailed(view: View, error: Throwable) {
        diagnostic("render failure: ${error.javaClass.simpleName}: ${error.message}")
        runCatching { plates[view]?.restore() }
    }
    fun suspend(view: View) { runCatching { plates[view]?.restore() } }
    fun wakeChanged(ready: Boolean) {
        if (Looper.myLooper() != Looper.getMainLooper()) { main.post { wakeChanged(ready) }; return }
        eachScene { it.wakeChanged(ready) }
        SystemUiLockscreen.refresh()
        if (!ready) plates.values.forEach { it.material.stopMotion() }
    }
    fun nativeSamplingFrame(ancestor: View) {
        if (!enabled() || !SystemUiWake.ready || config?.solidBarEnabled == true) return
        scenes[ancestor.rootView]?.values?.forEach { scene ->
            scene.forEachVisibleClient { view ->
                val plate = plates[view] ?: return@forEachVisibleClient
                if (plate.owned && plate.material.follows(ancestor)) runCatching {
                    plate.material.refreshGeometry(invalidate = false)
                }.onFailure { diagnostic("spring sample: ${it.javaClass.simpleName}"); plate.restore() }
            }
        }
    }

    private val animationQueued = java.util.concurrent.atomic.AtomicBoolean()
    fun nativeAnimationFrame() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            if (animationQueued.compareAndSet(false, true)) main.post {
                animationQueued.set(false)
                nativeAnimationFrame()
            }
            return
        }
        if (!enabled() || !SystemUiWake.ready || config?.solidBarEnabled == true) return
        runCatching {
            eachScene { scene ->
                scene.refreshNativeInputs { view ->
                    if (plates[view]?.owned == true && !view.isDirty) view.invalidate()
                }
            }
        }.onFailure { diagnostic("animation frame protected: ${it.javaClass.simpleName}") }
    }
    private fun enabled() = config?.let {
        it.enabled && (it.systemUiShadeEnabled || it.systemUiGlassEnabled || it.usesLockGlass)
    } == true

    fun enabled(mode: SystemUiScope.Mode, value: GlassConfig? = config): Boolean =
        value?.enabled == true && when (mode) {
            SystemUiScope.Mode.LOCKSCREEN_NOTIFICATION -> value.usesLockGlass
            SystemUiScope.Mode.SHADE, SystemUiScope.Mode.OVERLAY, SystemUiScope.Mode.POPUP ->
                value.usesShadeLiquidGlass
            SystemUiScope.Mode.WAIT -> false
            SystemUiScope.Mode.KEYGUARD -> value.lockEnabled && value.systemUiGlassEnabled
        }
    // Verified framework setter writes this semantic int field; there is no getter.
    private val platform by lazy { runCatching {
        val field = View::class.java.getDeclaredField("mMaterialType").apply {
            require(type == Int::class.javaPrimitiveType); isAccessible = true
        }
        Triple(field, View::class.java.getMethod("getMiViewBlurMode"), listOf("setMiViewMaterialType", "setMiViewBlurMode").map {
            View::class.java.getMethod(it, Int::class.javaPrimitiveType)
        })
    }.onFailure { diagnostic("platform material: ${it.javaClass.simpleName}") } }

    private class FusionIcon(var background: Drawable?, val modes: IntArray, var deviceCircle: Drawable?)
    private val fusionIcons = WeakHashMap<View, FusionIcon>()
    private val fusionIconDetach = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(view: View) = Unit
        override fun onViewDetachedFromWindow(view: View) = setSurfaceSuppressed(view, false)
    }

    fun setFusionButtonBackground(view: View, iconOnly: Boolean) {
        setSurfaceSuppressed(view, true, deviceCircle = !iconOnly)
    }

    private fun fusionCircle(view: View): Drawable {
        val res = view.resources
        val id = res.getIdentifier("ic_device_center_item_background_default", "drawable", "miui.systemui.plugin")
        return if (id != 0) runCatching { res.getDrawable(id, view.context.theme).mutate() }.getOrNull()
            ?: fallbackFusionCircle() else fallbackFusionCircle()
    }

    private fun fallbackFusionCircle() = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(0x38ffffff)
    }

    fun setSurfaceSuppressed(view: View, iconOnly: Boolean, deviceCircle: Boolean = false) {
        val previous = fusionIcons[view]
        if (!iconOnly && previous == null || iconOnly && previous != null && (previous.deviceCircle != null) == deviceCircle) return
        val (type, getMode, setters) = platform.getOrNull() ?: return
        runCatching {
            if (iconOnly && previous == null) plates[view]?.leaveScene()
            writing = true
            try {
                if (iconOnly) {
                    val surface = previous ?: FusionIcon(view.background,
                        intArrayOf(type.getInt(view), (getMode.invoke(view) as Number).toInt()), null).also {
                        fusionIcons[view] = it
                        view.addOnAttachStateChangeListener(fusionIconDetach)
                    }
                    surface.deviceCircle = if (deviceCircle) fusionCircle(view) else null
                    view.background = surface.deviceCircle
                    setters.forEach { it.invoke(view, 0) }
                } else {
                    val icon = fusionIcons.remove(view) ?: return
                    view.removeOnAttachStateChangeListener(fusionIconDetach)
                    view.background = icon.background
                    setters.forEachIndexed { index, setter -> setter.invoke(view, icon.modes[index]) }
                }
            } finally { writing = false }
            view.invalidate()
        }.onFailure { diagnostic("fusion icon material: ${it.javaClass.simpleName}") }
    }

    fun install(loader: ClassLoader) {
        if (installed) return
        installed = true
        SystemUiScope.install(loader)
        SystemUiShadeHeader.install(loader)
        // Archived media-card layout experiment. Enable only for explicitly requested debugging.
        // SystemUiMediaLayout.install(loader)
        SystemUiBlur.install(loader)
        SystemUiShadeBlend.install(loader)
        SystemUiControlBlend.install(loader)
        runCatching { SystemUiWindowBlur.installRadii() }.onFailure { diagnostic("window blur radii: ${it.message}") }
        if (!SystemUiMaterial.livePopup) {
            SystemUiWindowBlur.install()
            SystemUiRtSampling.install()
        }
        SystemUiMotion.installHost(loader)
        runCatching {
            val owner = Class.forName("com.android.systemui.shade.NotificationDismissViewController", false, loader)
            val button = owner.getDeclaredField("dismissView").apply {
                isAccessible = true
                require(type.name == "com.miui.systemui.widget.CircleAndTickAnimView")
            }
            val init = SystemUiMemberContract.unique(owner, "onInit", Void.TYPE)
            XposedBridge.hookMethod(init, object : XC_MethodHook() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    (button.get(p.thisObject) as? View)?.takeIf { resource(it) == "notification_dismiss_view" }?.let(::circle)
                }
            })
        }.onFailure { diagnostic("notification clear button: ${it.javaClass.simpleName}") }
        // Do not couple these hooks or settings to the Bilibili island capability.
        runCatching {
        val notification = Class.forName("com.android.systemui.statusbar.notification.row.NotificationBackgroundView", false, loader)
        require(View::class.java.isAssignableFrom(notification))
        val draw = notification.getDeclaredMethod("onDraw", Canvas::class.java)
        val geometry = NotificationGeometry(notification)
        // Group expansion can reparent these backgrounds. Bind the actual field once
        // on inflation, before the first draw, for both summaries and child rows.
        val row = Class.forName("com.android.systemui.statusbar.notification.row.ExpandableNotificationRow", false, loader)
        val normal = row.getField("mBackgroundNormal").apply { require(type == notification) }
        val inflate = SystemUiMemberContract.unique(row, "onFinishInflate", Void.TYPE)
        notificationGeometry = geometry
        runCatching { SystemUiHeadsUp.install(row, normal) }
            .onFailure { diagnostic("heads-up background contract: ${it.message}") }
        runCatching { SystemUiNotificationModal.install(loader, row, normal) }
            .onFailure { diagnostic("notification modal contract: ${it.message}") }
        // These two getters supply both the row background and the starting state
        // of a notification-to-app transition. The destination keeps its own radius.
        runCatching {
            val getters = listOf("getTopCornerRadius", "getBottomCornerRadius").map {
                SystemUiMemberContract.unique(row, it, Float::class.javaPrimitiveType)
            } + row.getMethod("getBgRadius").also { require(it.returnType == Float::class.javaPrimitiveType) }
            for (getter in getters) XposedBridge.hookMethod(getter, object : XC_MethodHook() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    // getBgRadius is also used by other ExpandableView subclasses.
                    if (Looper.myLooper() !== Looper.getMainLooper() || !row.isInstance(p.thisObject)) return
                    val r = p.result as? Float ?: return
                    val background = normal.get(p.thisObject) as? View ?: return
                    val scale = radiusScale(background, notificationRow = true)
                    if (scale != 1f && background.width > 0)
                        p.result = SystemUiMaterial.fittedRadius(background.width.toFloat(),
                            geometry.height(background).toFloat(), r * scale)
                }
            })
            SystemUiShadeOutline.installRows(row, normal)
            val refresh = SystemUiMemberContract.unique(row, "applyRoundnessAndInvalidate", Void.TYPE)
            refreshNotificationRadius = { background ->
                val parent = background.parent
                if (row.isInstance(parent) && normal.get(parent) === background && geometry.launchRadii(background) == null)
                    refresh.invoke(parent)
            }
        }.onFailure { diagnostic("notification roundness: ${it.message}") }
        XposedBridge.hookMethod(inflate, object : XC_MethodHook() {
            override fun afterHookedMethod(p: MethodHookParam) {
                val background = normal.get(p.thisObject) as? View ?: return
                if (resource(background) != "backgroundNormal") return
                if (Looper.myLooper() === Looper.getMainLooper()) register(background, true)
                else background.post { register(background, true) }
            }
        })
        runCatching {
            val binder = loader.loadClass("com.android.systemui.statusbar.notification.style.view.GroupCollapseButtonViewBinder")
            val state = loader.loadClass("com.android.systemui.statusbar.notification.style.domain.NotificationMaterialStateInteractor")
            val header = loader.loadClass("com.android.systemui.statusbar.notification.stack.ui.view.NotificationGroupHeader")
            val bind = SystemUiMemberContract.unique(binder, "bind", Void.TYPE, ImageView::class.java, row, state)
            require(java.lang.reflect.Modifier.isStatic(bind.modifiers))
            XposedBridge.hookMethod(bind, object : XC_MethodHook() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    val button = p.args[0] as ImageView
                    if (!p.hasThrowable() && resource(button) == "collapse_button" && header.isInstance(button.parent))
                        smallGlassButton(button, SmallGlassButton.GROUP_COLLAPSE)
                }
            })
        }.onFailure { diagnostic("notification group collapse contract: ${it.message}") }
        runCatching {
            val header = Class.forName("com.android.systemui.statusbar.notification.mediacontrol.MiuiMediaHeaderView", false, loader)
            require(ViewGroup::class.java.isAssignableFrom(header))
            val getter = SystemUiMemberContract.unique(header, "getMediaViewHolder", Any::class.java)
            val holderType = getter.returnType
            val setHolder = SystemUiMemberContract.unique(header, "setMediaViewHolder", Void.TYPE, holderType)
            val player = holderType.getDeclaredField("player").apply {
                require(View::class.java.isAssignableFrom(type))
                isAccessible = true
            }
            val background = holderType.getDeclaredField("mediaBg").apply {
                require(ImageView::class.java.isAssignableFrom(type))
                isAccessible = true
            }
            XposedBridge.hookMethod(setHolder, object : XC_MethodHook() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    if (p.hasThrowable()) return
                    val holder = getter.invoke(p.thisObject) ?: return
                    val surface = background.get(holder) as? ImageView ?: return
                    val card = player.get(holder) as? ViewGroup ?: return
                    if (surface.parent !== card || resource(surface) != "media_bg") return
                    notificationMedia[surface] = true
                    register(surface, false).material.notificationSurface = true
                    diagnostic("notification media background bound")
                }
            })
        }.onFailure { diagnostic("notification media: ${it.javaClass.simpleName}") }

        fun drawNotification(view: View, plate: Plate, canvas: Canvas, headsUp: Boolean = false): Int? {
            val settings = config ?: return null
            val bounds = geometry.read(view)
            val launch = geometry.launchRadii(view)
            val outline = plate.notificationOutline
            // A group animation publishes its backdrop outline separately from
            // the drawable's layout. Use its current cut-off and raw radius.
            val height = SystemUiGeometry.materialHeight(bounds.height, outline?.height ?: -1, launch != null)
            val alpha = if (headsUp) geometry.backgroundAlpha(view) else bounds.alpha
            if (bounds.width <= 0 || height <= 0 || alpha <= 0) return null
            val top = launch?.get(0) ?: notificationTopRadius(view, outline)
            val bottom = launch?.get(4) ?: top
            val save = canvas.save()
            var retainClip = false
            try {
                if (!headsUp) canvas.clipRect(0, 0, view.width, height)
                canvas.translate(bounds.left.toFloat(), 0f)
                if (headsUp) canvas.clipPath(plate.material.outline(bounds.width.toFloat(), height.toFloat(), top,
                    cornerSmoothing(view, settings), bottom))
                plate.material.alpha = alpha
                plate.material.drawPlate(canvas, settings, bounds.width, height, top, bounds.left.toFloat(),
                    bottomRadius = bottom,
                    nativeNotificationPalette = if (headsUp) plate.headsUpPalette(view) else null)
                if (!headsUp) return null
                canvas.translate(-bounds.left.toFloat(), 0f)
                retainClip = true
                return save
            } finally { if (!retainClip) canvas.restoreToCount(save) }
        }

        XposedBridge.hookMethod(draw, object : XC_MethodHook() {
            private val nativeClips = java.util.IdentityHashMap<MethodHookParam, Int>()

            override fun beforeHookedMethod(p: MethodHookParam) {
                val view = p.thisObject as? View ?: return
                val canvas = p.args[0] as Canvas
                if (!canvas.isHardwareAccelerated || config?.enabled != true || (candidates[view]?.first != true &&
                    (!row.isInstance(view.parent) || normal.get(view.parent) !== view))) return
                val plate = register(view, true)
                // A pinned row can retain its heads-up flag across the keyguard handoff.
                // Only a real overlay needs SystemUI to paint its drawable over the lens.
                val headsUp = modeFor(view, plate) == SystemUiScope.Mode.OVERLAY && SystemUiHeadsUp.ownsBackground(view)
                if (!plate.ready() && !plate.secondaryReplaced) {
                    if (!plate.nativeBase) plate.restore()
                    return
                }
                try {
                    drawNotification(view, plate, canvas, headsUp)?.let { nativeClips[p] = it }
                    // The stock drawable paints its state/tint/alpha above our optical pass.
                    if (!headsUp) p.result = null
                } catch (error: Throwable) { renderFailed(view, error) }
            }

            override fun afterHookedMethod(p: MethodHookParam) {
                val view = p.thisObject as View
                nativeClips.remove(p)?.let { save ->
                    val canvas = p.args[0] as Canvas
                    try {
                        if (!p.hasThrowable() && config?.outlineEnabled == true)
                            plates[view]?.material?.finishHeadsUpRim(canvas, view)
                    } catch (error: Throwable) { renderFailed(view, error) }
                    finally { canvas.restoreToCount(save) }
                    return
                }
                val plate = plates[view] ?: return
                if (!plate.nativeBase || plate.secondaryReplaced || p.hasThrowable()) return
                try { drawNotification(view, plate, p.args[0] as Canvas) }
                catch (error: Throwable) { renderFailed(view, error) }
            }
        })
        }.onFailure { diagnostic("notification contract: ${it.javaClass.simpleName}: ${it.message}") }
        // Capture plugin lifecycle using its semantic public listener, then the actual loader.
        runCatching {
        val controller = Class.forName("com.miui.systemui.controlcenter.container.ControlCenterContentController", false, loader)
        val loaded = controller.declaredMethods.single { it.name == "onPluginLoaded" && it.parameterCount == 3 &&
            it.parameterTypes[1] == Context::class.java }
        XposedBridge.hookMethod(loaded, object : XC_MethodHook() {
            override fun beforeHookedMethod(p: MethodHookParam) {
                // setPlugin reads the current theme synchronously before subscribing.
                p.args[0]?.javaClass?.classLoader?.let(SystemUiThemeMaterial::install)
            }
            override fun afterHookedMethod(p: MethodHookParam) {
                val loader = p.args[0]?.javaClass?.classLoader ?: return
                if (p.hasThrowable()) SystemUiThemeMaterial.forget(loader) else installPlugin(loader)
            }
        })
        XposedBridge.hookAllMethods(controller, "onPluginUnloaded", object : XC_MethodHook() {
            override fun beforeHookedMethod(p: MethodHookParam) {
                val old = p.args[0]?.javaClass?.classLoader ?: return
                SystemUiThemeMaterial.forget(old)
                SystemUiMediaPanelWarmup.forget(old)
                SystemUiMediaCardArtwork.forget(old)
                // SystemUiFusionNavigation.forget(old)
                pluginHooks.remove(old)?.forEach { it.unhook() }
                SystemUiSampling.forget(old)
                SystemUiPanels.forget(old)
                SystemUiRtSampling.forget(old)
                loaders.remove(old)
                plates.entries.toList().filter { entry ->
                    var v: View? = entry.key
                    var found = false
                    repeat(16) { v?.let { node -> if (node.javaClass.classLoader === old) found = true; v = node.parent as? View } }
                    found
                }.forEach { (view, plate) ->
                    plate.clearNativeCurve(view)
                    plate.restore()
                    if (view.viewTreeObserver.isAlive) view.viewTreeObserver.removeOnPreDrawListener(plate)
                    view.removeOnAttachStateChangeListener(plate)
                    plate.scene?.forget(view)
                    SystemUiShadeOutline.forget(view)
                    sliderCornerContainers.remove(view)?.get()?.let(SystemUiShadeOutline::forget)
                    cardRoots.remove(view)
                    brightnessTracks.remove(view)
                    mirrorTracks.remove(view)
                    nativeSliderDecorations.remove(view)
                    sliderTracks.remove(view)
                    detailControls.remove(view)
                    detailFooters.remove(view)
                    candidates.remove(view); plates.remove(view)
                }
            }
        })
        }.onFailure { diagnostic("plugin lifecycle: ${it.javaClass.simpleName}") }
        runCatching { hookBackgroundAndMaterial() }
            .onFailure { diagnostic("background contract: ${it.message}") }
        SystemUiShadeOutline.install()
        SystemUiNativePathGlass.install()
        diagnostic("host contracts installed")
    }

    private var probeConnected = false
    private var notificationDraws = 0L
    private var controlDraws = 0L
    private var volumeMorphPanelDraws = 0L
    private var volumeMorphSliderDraws = 0L
    fun noteLensDraw(view: View) {
        if (io.github.offlineglass.BuildConfig.DEBUG) {
            if (sdfMorphs[view] == true) {
                if (isSlider(view)) volumeMorphSliderDraws++ else volumeMorphPanelDraws++
            }
            if (plates[view]?.notification == true) notificationDraws++ else controlDraws++
        }
    }

    private fun panelDragStatus(): String {
        val panels = mutableMapOf<View, Int>()
        val targets = mutableSetOf<String>()
        val tileCrops = mutableListOf<Int>()
        val volume = mutableListOf<String>()
        val inputOwners = mutableSetOf<String>()
        val controlCrops = mutableSetOf<String>()
        val backdropRotations = mutableSetOf<String>()
        val modal = mutableListOf<String>()
        var mediaPanel = ""
        plates.forEach { (view, plate) ->
            if (plate.material.modalSource != null && view is ViewGroup && view.id == View.NO_ID && view.isShown)
                modal.add("dialog/replaced=${plate.secondaryReplaced}/${plate.material.shadeLensState()}")
            if (view.isShown && view.alpha > 0f && view.id != View.NO_ID) {
                val id = resource(view)
                if (plate.material.modalSource != null)
                    modal.add("$id/replaced=${plate.secondaryReplaced}/${plate.material.shadeLensState()}")
                if (id == "volume_column_slider" || id == "blur_frame") {
                    volume.add("$id/${modeFor(view)}/${plate.nativeBase}/${plate.owned}")
                }
                if (id == "media_panel_bg" && plate.nativeRadiusOnly) {
                    val native = view.resources.getIdentifier("detail_panel_background_corner_radius", "dimen", "miui.systemui.plugin")
                    val expected = if (native == 0) 0 else view.resources.getDimensionPixelSize(native)
                    mediaPanel = "${radius(view)}/$expected/${config?.systemUiShadeContinuousCorners}/${SystemUiNativePathGlass.debugInput(view)}" +
                        "/module=${plate.secondaryReplaced}"
                }
            }
            if (cardRoots.containsKey(view) && view.isShown && !plate.material.hasVisibleShadeLens()) {
                targets.add("${cardRoots[view]}(base=${plate.nativeBase},alpha=${view.alpha},lens=${plate.material.shadeLensState()})")
            }
            if (plate.nativeBase && view.isShown && plate.material.hasVisibleShadeLens()) {
                val mode = if (plate.notification) "row" else cardRoots[view] ?: resource(view) ?: view.javaClass.simpleName
                backdropRotations += "$mode:${plate.material.backdropRotationState() * 90}"
                cardRoots[view]?.let(targets::add)
                if (mirrorTracks.containsKey(view)) targets.add("brightnessMirror")
                SystemUiScope.mainPanel(view)?.let {
                    panels[it] = (panels[it] ?: 0) + 1
                    if (plate.material.tileCropLeft() > 0) tileCrops += plate.material.tileCropLeft()
                    if (!circular(view)) {
                        val role = cardRoots[view] ?: resource(view) ?: view.javaClass.simpleName
                        inputOwners.add("$role/${SystemUiNativePathGlass.debugInput(view)}")
                        plate.material.controlledCrop()?.let { crop -> controlCrops.add("$role/$crop") }
                    }
                }
            }
        }
        return panels.entries.joinToString(prefix = " panelDrag(offsetPx/lenses)=", separator = ",") { (panel, count) ->
            "${SystemUiSampling.panelVerticalDistance(panel)}/$count"
        } + " cardLenses=" + targets.joinToString(",") + " panelMaterialY=" +
            panels.keys.joinToString(",") { SystemUiSampling.panelMaterialY(it).toString() } +
            " rectangularInputs=" + inputOwners.joinToString(",") + " leftTileCrops=" + tileCrops.joinToString(",") +
            " controlCrops=" + controlCrops.joinToString(",") + " backdropAngles=" + backdropRotations.joinToString(",") +
            " notificationModal=" + modal.joinToString(",") + " modalBlur=" + SystemUiBlur.modalStatus() +
            " wideTileRadii=" + SystemUiControlGeometry.wideTileStatus() +
            " volume(scope/nativeBase/replaced)=" + volume.joinToString(",") + " mediaPanel(radius/native/continuous/input)=$mediaPanel"
    }

    private fun lockCardStatus(): String {
        val counts = mutableMapOf<String, Int>()
        plates.forEach { (view, plate) ->
            if (!view.isShown || view.alpha <= 0f || view.windowVisibility != View.VISIBLE) return@forEach
            val role = when {
                plate.notification -> "row"
                notificationMedia.containsKey(view) -> "media"
                else -> return@forEach
            }
            if (modeFor(view, plate) != SystemUiScope.Mode.LOCKSCREEN_NOTIFICATION) return@forEach
            val state = when {
                plate.nativeBase || plate.secondaryReplaced -> "shade"
                plate.owned -> plate.material.lockCardState()
                else -> "native"
            }
            val key = "$role/$state"
            counts[key] = (counts[key] ?: 0) + 1
        }
        return "lockEnabled=${config?.lockEnabled} lockBlurPx=${config?.lockBlurPx} lockMaterial=${config?.lockMaterial?.key} lockCards=$counts"
    }

    fun connect(context: Context) {
        if (!io.github.offlineglass.BuildConfig.DEBUG || probeConnected) return
        context.registerReceiver(object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                if (isOrderedBroadcast) resultData = "pid=${android.os.Process.myPid()} liquid=${config?.usesShadeLiquidGlass}" +
                    " ${lockCardStatus()}" +
                    " master=${config?.enabled} ${SystemUiShadeBlend.status()} hosts=${plates.size} rowDraws=$notificationDraws otherDraws=$controlDraws" +
                    " nativeSliderFills=${sliderFills.size} nativeSliderIndicators=${SystemUiControlBlend.indicatorCount()} solidSliderFills=${SystemUiSliderColor.activeCount()} activeSdfMorphs=${sdfMorphs.size} volumeMorphLensDraws=$volumeMorphPanelDraws/$volumeMorphSliderDraws volumeContours=${SystemUiVolumeContour.status()}" +
                    (if (intent?.getBooleanExtra("panelDrag", false) == true) panelDragStatus() + " " + SystemUiVolumePopup.status() + " nativeScale=" + SystemUiBlur.debugScales() else "") +
                    " ${SystemUiNativePathGlass.dump()} ${SystemUiControlArrangement.status()} headerMask=${SystemUiShadeHeader.draws} scalePercent=${SystemUiBlur.scalePercent(config)} contracts=${diagnostics.joinToString(" | ")}"
            }
        }, IntentFilter("io.github.offlineglass.action.SYSTEMUI_RENDER_STATUS"), android.Manifest.permission.DUMP, main, Context.RECEIVER_EXPORTED)
        probeConnected = true
        if (io.github.offlineglass.BuildConfig.DEBUG) context.registerReceiver(object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                // Explicit, signature-protected, one-shot inspection. No capture,
                // setting mutation or recurring pixel readback is introduced.
                val directory = java.io.File(context.cacheDir, "systemui-input-probe").apply { mkdirs() }
                val lines = mutableListOf("uptime=${android.os.SystemClock.uptimeMillis()} ${SystemUiWake.debugState()}")
                var index = 0
                eachScene { lines += it.debugSnapshot(directory, index++) }
                plates.forEach { (view, plate) ->
                    if (plate.notification && plate.owned) lines += "notification shown=${view.isShown} window=${view.windowVisibility} alpha=${view.alpha} scope=${SystemUiScope.mode(view)} ${plate.material.debugState()}"
                }
                java.io.File(directory, "state.txt").writeText(lines.joinToString("\n"))
                diagnostic("one-shot input snapshot saved")
            }
        }, IntentFilter("io.github.offlineglass.action.DEBUG_SYSTEMUI_INPUT"), ConfigContract.CONFIG_SYNC_PERMISSION, main, Context.RECEIVER_EXPORTED)
    }

    fun applyConfig(value: GlassConfig?) {
        val glass = value?.copy(
            systemUiIslandEnabled = true,
            systemUiIslandAudio = false,
        )
        if (config == glass) return
        val previous = config
        config = glass
        if (previous?.lockShortcut != glass?.lockShortcut || previous?.lockMaterial != glass?.lockMaterial ||
            previous?.lockEnabled != glass?.lockEnabled || previous?.lockBlurPx != glass?.lockBlurPx ||
            previous?.enabled != glass?.enabled) {
            SystemUiLockscreen.refresh()
            if (previous != null && glass != null &&
                previous.copy(lockShortcut = glass.lockShortcut, lockMaterial = glass.lockMaterial,
                    lockEnabled = glass.lockEnabled, lockBlurPx = glass.lockBlurPx) == glass) {
                val switchChanged = previous.lockEnabled != glass.lockEnabled
                if (switchChanged || previous.lockMaterial != glass.lockMaterial || previous.lockBlurPx != glass.lockBlurPx) {
                    eachScene {
                        if (it.mode == SystemUiScope.Mode.LOCKSCREEN_NOTIFICATION || it.mode == SystemUiScope.Mode.KEYGUARD)
                            it.configChanged(previous, glass)
                    }
                    plates.entries.toList().forEach { (view, plate) ->
                        val mode = modeFor(view, plate)
                        if (mode != SystemUiScope.Mode.LOCKSCREEN_NOTIFICATION && mode != SystemUiScope.Mode.KEYGUARD) return@forEach
                        if (switchChanged || previous.lockMaterial != glass.lockMaterial) {
                            if (!enabled(mode, glass)) plate.leaveScene()
                            plate.clearNativeCurve(view)
                            if (switchChanged && plate.notification) {
                                runCatching { refreshNotificationRadius?.invoke(view) }
                                (view.parent as? View)?.invalidateOutline()
                            }
                            view.invalidateOutline()
                        }
                        view.invalidate()
                    }
                }
                return
            }
        }
        SystemUiIslandExpanded.refresh()
        if (previous?.enabled != glass?.enabled) SystemUiMediaCardArtwork.refresh()
        if (previous?.systemUiControlRadii != glass?.systemUiControlRadii) {
            SystemUiControlGeometry.setOverrides(glass?.systemUiControlRadii.orEmpty())
        }
        if (previous?.enabled != glass?.enabled || previous?.systemUiControlRadii != glass?.systemUiControlRadii ||
            previous?.systemUiShadeCornerPercent != glass?.systemUiShadeCornerPercent ||
            previous?.systemUiGlasmioCurve != glass?.systemUiGlasmioCurve) SystemUiMediaCardCorners.refresh()
        SystemUiSliderColor.refresh(previous, glass)
        if (previous?.systemUiShadeBackgroundBlendPercent != glass?.systemUiShadeBackgroundBlendPercent ||
            SystemUiShadeBlend.percent(previous) != SystemUiShadeBlend.percent(glass)) {
            SystemUiShadeBlend.refresh()
            SystemUiControlBlend.refresh()
            plates.forEach { (view, plate) ->
                if (plate.notification || plate.neutralColors != null && plate.secondaryReplaced) view.invalidate()
            }
            if (previous != null && glass != null &&
                previous.copy(systemUiShadeBackgroundBlendPercent = glass.systemUiShadeBackgroundBlendPercent) == glass) return
        }
        // if (previous?.enabled != glass?.enabled) SystemUiMediaLayout.refresh()
        val materialChanged = enabled(SystemUiScope.Mode.SHADE, previous) != enabled(SystemUiScope.Mode.SHADE, glass)
        if (materialChanged) SystemUiThemeMaterial.refresh()
        if (materialChanged || SystemUiBlur.scalePercent(previous) != SystemUiBlur.scalePercent(glass)) SystemUiBlur.refreshScale()
        if (SystemUiBlur.fraction(previous) != SystemUiBlur.fraction(glass)) SystemUiBlur.configure()
        else if (materialChanged) SystemUiBlur.refreshNotificationModals()
        SystemUiPanels.configChanged()
        SystemUiVolumePopup.configChanged()
        eachScene { it.configChanged(previous, glass) }
        plates.entries.toList().forEach { (view, plate) ->
            if (plate.notification && (previous?.systemUiNotificationCornerPercent != glass?.systemUiNotificationCornerPercent ||
                previous?.lockEnabled != glass?.lockEnabled ||
                previous?.systemUiShadeContinuousCorners != glass?.systemUiShadeContinuousCorners ||
                previous?.systemUiGlasmioCurve != glass?.systemUiGlasmioCurve ||
                previous?.enabled != glass?.enabled)) runCatching { refreshNotificationRadius?.invoke(view) }
                    .onFailure { diagnostic("notification outline refresh: ${it.message}") }
            if (previous?.systemUiGlasmioCurve != glass?.systemUiGlasmioCurve) {
                plate.clearNativeCurve(view)
                if (plate.notification) (view.parent as? View)?.invalidateOutline()
            }
            if (!enabled(modeFor(view))) plate.leaveScene()
            if (!nativeCurve(view)) plate.clearNativeCurve(view)
            view.invalidateOutline()
            SystemUiFusionLayout.geometryChanged(view)
            sliderCornerContainers[view]?.get()?.invalidateOutline()
            view.invalidate()
        }
    }

    private fun installPlugin(loader: ClassLoader) {
        if (loaders.containsKey(loader)) return
        loaders[loader] = false // Cache misses; a replacement loader gets a fresh contract audit.
        val handles = mutableListOf<XC_MethodHook.Unhook>()
        pluginHooks[loader] = handles
        SystemUiMediaCardArtwork.install(loader, handles)
        val panelColors = lazy(LazyThreadSafetyMode.NONE) { SystemUiPanelPalette.read(loader) }
        SystemUiControlGeometry.install(loader, handles)
        SystemUiControlArrangement.install(loader, handles, panelColors)
        SystemUiButtonColors.install(loader, handles)
        SystemUiMotion.installPlugin(loader, handles)
        SystemUiFusionLayout.install(loader, handles)
        // runCatching { SystemUiFusionNavigation.install(loader) }
            // .onFailure { diagnostic("fusion navigation contract: ${it.message}") }
        // SystemUiFusionCardMotion.installControlCenter(loader, handles)
        SystemUiSampling.install(loader, handles)
        SystemUiPanels.install(loader, handles, panelColors)
        notificationColors = panelColors.value.current()
        notificationBaseColor = notificationColors.baseColor() ?: panelColors.value.glass.baseColor()
        plates.forEach { (view, plate) ->
            if (plate.notification || plate.material.modalSource != null || notificationMedia.containsKey(view)) view.invalidate()
        }
        fun viewContract(name: String, resourceName: String?, notification: Boolean = false) {
            runCatching {
                val type = Class.forName(name, false, loader)
                require(View::class.java.isAssignableFrom(type))
                handles.addAll(XposedBridge.hookAllConstructors(type, object : XC_MethodHook() {
                    override fun afterHookedMethod(p: MethodHookParam) {
                        val view = p.thisObject as? View ?: return
                        view.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                            override fun onViewAttachedToWindow(v: View) {
                                if (resourceName == null || resource(v) == resourceName) register(v, notification)
                            }
                            override fun onViewDetachedFromWindow(v: View) { plates.remove(v)?.restore() }
                        })
                    }
                }))
            }.onFailure { diagnostic("contract $name: ${it.javaClass.simpleName}") }
        }
        viewContract("miui.systemui.controlcenter.qs.tileview.QSCardItemView", "big_tile")
        runCatching {
            val type = Class.forName("miui.systemui.controlcenter.qs.tileview.QSCardItemView", false, loader)
            val update = type.declaredMethods.single { it.name == "updateState" && it.parameterCount == 3 &&
                it.parameterTypes[1] == Boolean::class.javaPrimitiveType && it.parameterTypes[2] == Boolean::class.javaPrimitiveType }
            val state = update.parameterTypes[0].getField("state")
            val spec = update.parameterTypes[0].getField("spec").apply { require(this.type == String::class.java) }
            require(state.type == Int::class.javaPrimitiveType)
            handles.add(XposedBridge.hookMethod(update, object : XC_MethodHook() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    val view = p.thisObject as View
                    if (!p.hasThrowable() && resource(view) == "big_tile" && p.args[0] != null) {
                        val active = state.getInt(p.args[0]) == 2
                        (spec.get(p.args[0]) as? String)?.let {
                            val key = "card:$it"
                            SystemUiControlGeometry.identify(view, key)
                            SystemUiControlOrder.updateCardLabel(view, key, active)
                        }
                        highlight(view, active)
                    }
                }
            }))
        }.onFailure { diagnostic("card state: ${it.javaClass.simpleName}") }
        // Native init() attaches the icon AFTER inflation; bind only once it exists.
        runCatching {
            val type = Class.forName("miui.systemui.controlcenter.qs.tileview.QSTileItemView", false, loader)
            val target = type.getDeclaredMethod("getBlendTarget")
            require(target.returnType == View::class.java)
            val init = SystemUiMemberContract.unique(type, "init", Void.TYPE, ViewGroup::class.java)
            SystemUiMemberContract.unique(init.parameterTypes[0], "getIcon", ImageView::class.java)
            handles.add(XposedBridge.hookMethod(init, object : XC_MethodHook() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    val owner = p.thisObject as View
                    if (resource(owner) != "qs_tile") return
                    val image = target.invoke(owner) as? ImageView ?: return
                    require(image.parent is ViewGroup)
                    SystemUiControlGeometry.bindTile(owner, image)
                    register(image, false, true)
                }
            }))
            val update = type.declaredMethods.single { it.name == "updateState" && it.parameterCount == 3 &&
                it.parameterTypes[1] == Boolean::class.javaPrimitiveType && it.parameterTypes[2] == Boolean::class.javaPrimitiveType }
            val state = update.parameterTypes[0].getField("state").apply { require(this.type == Int::class.javaPrimitiveType) }
            val spec = update.parameterTypes[0].getField("spec").apply { require(this.type == String::class.java) }
            val label = update.parameterTypes[0].getField("label").apply { require(this.type == CharSequence::class.java) }
            handles.add(XposedBridge.hookMethod(update, object : XC_MethodHook() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    val owner = p.thisObject as? View ?: return
                    if (p.hasThrowable() || resource(owner) != "qs_tile" || p.args[0] == null) return
                    val image = target.invoke(owner) as? ImageView ?: return
                    if (plates[image]?.statefulControl == true) {
                        highlight(image, state.getInt(p.args[0]) == 2)
                        return
                    }
                    SystemUiControlGeometry.bindTile(owner, image)
                    register(image, false, true)
                    val tileState = state.getInt(p.args[0])
                    val tileSpec = spec.get(p.args[0]) as? String
                    val text = if (tileSpec == "bt") {
                        val resources = image.resources
                        val id = resources.getIdentifier("quick_settings_bluetooth_label", "string", "com.android.systemui")
                        if (id == 0) label.get(p.args[0]) as? CharSequence else resources.getText(id)
                    } else label.get(p.args[0]) as? CharSequence
                    SystemUiControlGeometry.updateTileLabel(owner, image, text, tileState)
                    (tileSpec?.let { "tile:$it" } ?: SystemUiControlGeometry.tileKey(owner))?.let { key ->
                        SystemUiControlGeometry.identify(image, key)
                        reportTileIcon(owner, image, key, text)
                    }
                    highlight(image, tileState == 2)
                }
            }))
        }.onFailure { diagnostic("small tile: ${it.javaClass.simpleName}") }
        runCatching {
            val tokens = Class.forName("miui.systemui.controlcenter.material.ControlCenterMaterialTokens", false, loader)
            val instance = tokens.getField("INSTANCE").get(null)
            val deviceCircle = tokens.getDeclaredMethod("getDeviceControlItemToken").invoke(instance)
            val selected = listOf("getMediaItemToken", "getDeviceItemToken", "getDeviceControlItemToken",
                "getDefaultContentBgMaterialToken", "getDetailPanelBgMaterialToken", "getSecondaryPanelInactive",
                "getDetailMoreButtonToken", "getDetailMoreButtonPressedToken", "getEditButtonToken", "getEditCompleteToken").mapNotNull { semantic ->
                runCatching { semantic to tokens.getDeclaredMethod(semantic).invoke(instance) }
                    .onFailure { diagnostic("material token $semantic: ${it.javaClass.simpleName}") }.getOrNull()
            }.toMap()
            val ext = Class.forName("miui.systemui.ui.material.MaterialBackgroundExt", false, loader)
            val method = ext.declaredMethods.single { it.name == "setMaterialBackground" && it.parameterCount == 3 &&
                it.parameterTypes[0] == View::class.java && it.parameterTypes[2] == Boolean::class.javaPrimitiveType }
            val footer = selected["getDetailMoreButtonToken"]
            val pressedFooter = selected["getDetailMoreButtonPressedToken"]
            val footerType = runCatching { loader.loadClass("miui.systemui.controlcenter.widget.DetailPanelMoreButtonView") }
                .onFailure { diagnostic("detail footer contract: ${it.message}") }.getOrNull()
            fun matches(token: Any?, from: Any?, to: Any?) = token != null && (token === from || token === to)
            fun adopt(view: View, from: Any?, to: Any? = null) {
                if (view !is android.widget.TextView && resource(view) != "progress")
                    SystemUiControlBlend.observeMaterialBackground(view)
                if (from === deviceCircle || to === deviceCircle) {
                    if (resource(view) != "container" || view.parent?.javaClass?.name !=
                        "miui.systemui.controlcenter.panel.main.devicecenter.customview.CustomRootView") {
                        diagnostic("device circle ownership rejected: native container contract changed")
                        return
                    }
                    circle(view)
                }
                if (matches(footer, from, to) || matches(pressedFooter, from, to)) {
                    val content = view.parent as? ViewGroup
                    val panel = content?.parent as? ViewGroup
                    if (footerType?.isInstance(view) != true || resource(view) != "more_button" ||
                        content == null || resource(content) != "scale_content" || panel == null ||
                        resource(panel) != "detail_container") return
                    val radius = view.resources.getIdentifier("detail_panel_more_button_corner_radius", "dimen", "miui.systemui.plugin")
                    val pressedColor = view.resources.getIdentifier("more_button_pressed", "color", "miui.systemui.plugin")
                    if (radius == 0) return
                    val native = view.resources.getDimension(radius)
                    val press = if (pressedColor != 0) view.resources.getColor(pressedColor, view.context.theme) else 0
                    detailFooters[view] = DetailFooter(native, press)
                    surface(view, secondary = true, controlColors = panelColors.value.current())
                } else if (matches(selected["getEditButtonToken"], from, to)) {
                    if (view !is android.widget.TextView || resource(view) != "text" ||
                        resource((view.parent as? View)?.parent as? View ?: return) != "qs_customize_button") return
                    SystemUiControlGeometry.identify(view, "edit")
                    smallGlassButton(view, SmallGlassButton.EDIT, panelColors.value.current())
                } else if (matches(selected["getEditCompleteToken"], from, to)) {
                    if (view !is ImageView || resource(view) != "complete_button" ||
                        resource(view.parent as? View ?: return) != "customize_header") return
                    smallGlassButton(view, SmallGlassButton.COMPLETE_EDIT, panelColors.value.current())
                } else if (selected.values.any { matches(it, from, to) }) {
                    register(view, false).ready()
                }
            }
            handles.add(XposedBridge.hookMethod(method, object : XC_MethodHook() {
                override fun beforeHookedMethod(p: MethodHookParam) {
                    adopt(p.args[0] as View, p.args[1])
                }
            }))
            val transition = ext.declaredMethods.single { it.name == "materialBackgroundTransition" && it.parameterCount == 5 &&
                it.parameterTypes[0] == View::class.java && it.parameterTypes[1] == method.parameterTypes[1] &&
                it.parameterTypes[2] == method.parameterTypes[1] && it.parameterTypes[3] == Float::class.javaPrimitiveType &&
                it.parameterTypes[4] == Boolean::class.javaPrimitiveType }
            handles.add(XposedBridge.hookMethod(transition, object : XC_MethodHook() {
                override fun beforeHookedMethod(p: MethodHookParam) {
                    adopt(p.args[0] as View, p.args[1], p.args[2])
                }
            }))
        }.onFailure { diagnostic("card material token: ${it.javaClass.simpleName}") }
        runCatching {
            val type = Class.forName("miui.systemui.controlcenter.panel.main.devicecontrol.DeviceControlsEntryController\$DeviceControlEntryViewHolder", false, loader)
            val item = type.getField("itemView")
            require(item.type == View::class.java)
            handles.addAll(XposedBridge.hookAllConstructors(type, object : XC_MethodHook() {
                override fun afterHookedMethod(p: MethodHookParam) { register(item.get(p.thisObject) as View, false) }
            }))
        }.onFailure { diagnostic("device controls entry: ${it.javaClass.simpleName}") }
        // The holder's public updateBlendBlur is the verified material ownership boundary.
        val holders = listOf(
            "miui.systemui.controlcenter.panel.main.media.MediaPlayerController\$MediaPlayerViewHolder",
            "miui.systemui.controlcenter.panel.main.devicecenter.entry.DeviceCenterEntryViewHolder",
            "miui.systemui.controlcenter.panel.main.recyclerview.ToggleSliderViewHolder")
        for (name in holders) runCatching {
            val type = Class.forName(name, false, loader)
            val item = type.getField("itemView")
            require(item.type == View::class.java)
            if (name.endsWith("\$MediaPlayerViewHolder")) SystemUiMediaCardCorners.install(type, handles)
            val toggle = name.endsWith("ToggleSliderViewHolder")
            val mirror = if (toggle) SystemUiMemberContract.unique(type, "getInMirror", Boolean::class.javaPrimitiveType) else null
            val provider = if (toggle) type.getDeclaredField("mirrorBlurProvider").apply {
                require(View::class.java.isAssignableFrom(this.type))
                isAccessible = true
            } else null
            if (provider != null) SystemUiBlur.bindMirror(type, provider, loader, handles)
            val fusion = name.endsWith("DeviceCenterEntryViewHolder")
            handles.add(XposedBridge.hookMethod(type.getDeclaredMethod("updateBlendBlur", Boolean::class.javaPrimitiveType), object : XC_MethodHook() {
                override fun beforeHookedMethod(p: MethodHookParam) {
                    // The material token hook may adopt the view inside updateBlendBlur.
                    if (fusion) (item.get(p.thisObject) as? ViewGroup)?.let { SystemUiControlGeometry.bindFusionRadius(it) }
                }
                override fun afterHookedMethod(p: MethodHookParam) {
                    val root = item.get(p.thisObject) as View
                    if (p.hasThrowable()) return
                    if (mirror != null) {
                        val group = root as? ViewGroup ?: return
                        // Bounded, event-driven resource lookup; never performed per frame.
                        val id = root.resources.getIdentifier("progress_bg", "id", "miui.systemui.plugin")
                        if (id != 0) group.findViewById<View>(id)?.let { background ->
                            val progressId = root.resources.getIdentifier("progress", "id", "miui.systemui.plugin")
                            if (progressId != 0) group.findViewById<View>(progressId)?.let { progress ->
                                val inner = background.parent as? ViewGroup
                                if (inner != null && inner.parent === group && progress.parent === inner &&
                                    resource(inner) == "toggle_slider_inner") {
                                    slider(background)
                                    bindSliderContainer(background, inner)
                                    fill(progress, background, "toggle_slider_progress_color")
                                    val iconId = root.resources.getIdentifier("icon", "id", "miui.systemui.plugin")
                                    if (iconId != 0) inner.findViewById<View>(iconId)
                                        ?.takeIf { it is ImageView && it.parent === inner }
                                        ?.let(SystemUiControlBlend::preserveIndicator)
                                    val inMirror = mirror.invoke(p.thisObject) == true
                                    if (inMirror != mirrorTracks.containsKey(background)) {
                                        if (inMirror) {
                                            mirrorTracks[background] = true
                                            bindBrightnessFill(background, progress, true)
                                        } else {
                                            mirrorTracks.remove(background)
                                            bindBrightnessFill(background, progress, false)
                                        }
                                        background.invalidate()
                                        inner.invalidate()
                                    }
                                } else {
                                    sliderCornerContainers.remove(background)?.get()?.let { old ->
                                        SystemUiNativeCorners.clear(old)
                                        SystemUiShadeOutline.forget(old)
                                    }
                                    diagnostic("native slider corner: shared track and progress container unavailable")
                                }
                            }
                        }
                        else diagnostic("slider: progress_bg resource absent")
                    } else if (root is ViewGroup) {
                        val role = if (fusion) "fusion" else "media"
                        cardRoots[root] = role
                        SystemUiControlGeometry.identify(root, role)
                        if (role == "media" && resource(root) == "media_player") {
                            SystemUiMediaPanelWarmup.schedule(loader, root, handles)
                            // Both ends of the media expansion use the same input and surface color.
                            surface(root, secondary = true, controlColors = panelColors.value.current())
                        } else if (role == "fusion") {
                            surface(root, secondary = true, controlColors = panelColors.value.current())
                        } else register(root, false).ready()
                    }
                }
            }))
        }.onFailure { diagnostic("holder $name: ${it.javaClass.simpleName}") }
        loaders[loader] = true
        diagnostic("plugin contracts inspected")
    }

    private fun hookBackgroundAndMaterial() {
        // Keep the original drawable, its callback, state, tint and vendor blur.
        // Record optics after the actual background and before labels/children.
        fun drawOptics(view: View, plate: Plate, canvas: Canvas) {
            canvas.translate(view.scrollX.toFloat(), view.scrollY.toFloat())
            plate.material.setBounds(0, 0, view.width, view.height)
            plate.material.draw(canvas)
        }
        // One-layer tile images contain only the glyph. Multi-layer images
        // have one or two additional native state-color layers before it.
        fun layeredTile(drawable: Drawable?) = drawable?.javaClass == LayerDrawable::class.java &&
            (drawable as LayerDrawable).numberOfLayers in 2..3
        val iconDraw = SystemUiMemberContract.unique(ImageView::class.java, "onDraw", Void.TYPE, Canvas::class.java)
        XposedBridge.hookMethod(iconDraw, object : XC_MethodHook() {
            override fun beforeHookedMethod(p: MethodHookParam) {
                val image = p.thisObject as ImageView
                SystemUiLockscreen.draw(image, p.args[0] as Canvas)
                val card = SystemUiControlGeometry.wideTile(image) ?: return
                val plate = plates[image] ?: return
                if (image.width <= 0 || image.height <= 0) return
                val canvas = p.args[0] as Canvas
                val drawable = image.drawable
                val layers = (drawable as? LayerDrawable)?.takeIf { it.numberOfLayers in 1..3 }
                val glyphIndex = layers?.numberOfLayers?.minus(1) ?: 0
                val glyph = layers?.getDrawable(glyphIndex) ?: drawable
                val metrics = card.metrics
                val save = canvas.save()
                try {
                    canvas.translate(image.scrollX.toFloat(), image.scrollY.toFloat())
                    val smoothing = config?.let { cornerSmoothing(image, it) } ?: 0f
                    canvas.clipPath(plate.material.outline(image.width.toFloat(), image.height.toFloat(),
                        radius(image), smoothing))
                    fun draw(part: Drawable, left: Int, top: Int, width: Int, height: Int) {
                        card.bounds.set(part.bounds)
                        try {
                            part.setBounds(left, top, left + width, top + height)
                            part.draw(canvas)
                        } finally { part.bounds = card.bounds }
                    }
                    if (layers != null) for (index in 0 until glyphIndex)
                        draw(layers.getDrawable(index), 0, 0, image.width, image.height)
                    if (plate.nativeBase && image.alpha > 0f && sdfMorphs[image] != false) {
                        plate.material.setBounds(0, 0, image.width, image.height)
                        plate.material.draw(canvas)
                    }
                    if (glyph != null) {
                        val size = minOf(metrics.iconSize, image.height)
                        val viewport = layers?.getLayerWidth(glyphIndex)?.takeIf { it > 0 }?.coerceAtMost(size) ?: size
                        val extent = card.glyphExtent(glyph, viewport)
                        draw(glyph, metrics.iconStart + (size - extent) / 2,
                            (image.height - extent) / 2, extent, extent)
                    }
                    val label = SystemUiControlGeometry.tileLabel(image)
                    if (label != null && label.text.isNotEmpty()) {
                        val left = metrics.labelLeft(image.width)
                        val available = (image.width - left - metrics.labelEnd).coerceAtLeast(0)
                        val paint = card.paint
                        if (card.label != label || card.measuredWidth != available) {
                            paint.textSize = metrics.titleSize.toFloat()
                            paint.typeface = android.graphics.Typeface.create("mipro-medium", android.graphics.Typeface.NORMAL)
                            paint.color = label.color
                            card.displayText = android.text.TextUtils.ellipsize(label.text, paint,
                                available.toFloat(), android.text.TextUtils.TruncateAt.END).toString()
                            card.label = label
                            card.measuredWidth = available
                        }
                        canvas.drawText(card.displayText, left.toFloat(),
                            (image.height - paint.ascent() - paint.descent()) * .5f, paint)
                    }
                    p.result = null
                } catch (error: Exception) { renderFailed(image, error) }
                finally { canvas.restoreToCount(save) }
            }
        })
        val backgroundDraw = SystemUiMemberContract.unique(View::class.java, "drawBackground", Void.TYPE, Canvas::class.java)
        XposedBridge.framework().hook(backgroundDraw)
            .setExceptionMode(io.github.libxposed.api.XposedInterface.ExceptionMode.PASSTHROUGH).intercept { chain ->
                val v = chain.thisObject as View
                val plate = plates[v] ?: run {
                    val result = chain.proceed()
                    SystemUiIslandExpanded.draw(v, chain.args[0] as Canvas)
                    return@intercept result
                }
                if (plate.secondaryReplaced && SystemUiVolumeContour.sharesSliderBackdrop(v)) return@intercept null
                val canvas = chain.args[0] as Canvas
                // Some native states have an ordinary tinted Drawable in addition to the
                // Bionics pass. Keep its state and pixels inside the same material contour.
                val result = if (plate.secondaryReplaced) null else if (!plate.owned && v.background != null &&
                    (SystemUiControlGeometry.compactNetwork(v) || cardRoots[v] == "fusion" && config?.enabled == true ||
                        (config?.systemUiGlasmioCurve == true || plate.nativeRadiusOnly || SystemUiControlGeometry.usesSliderCardCurve(v)) && nativeCurve(v)) &&
                    v.width > 0 && v.height > 0
                ) {
                    val smoothing = config?.let { cornerSmoothing(v, it) } ?: 0f
                    val contour = plate.material.outline(v.width.toFloat(), v.height.toFloat(), radius(v), smoothing)
                    val save = canvas.save()
                    try {
                        canvas.translate(v.scrollX.toFloat(), v.scrollY.toFloat())
                        canvas.clipPath(contour)
                        canvas.translate(-v.scrollX.toFloat(), -v.scrollY.toFloat())
                        chain.proceed()
                    } finally { canvas.restoreToCount(save) }
                } else chain.proceed()
                if (!plate.nativeBase || plate.notification || plate.drawSecondaryOnDispatch(v) ||
                    sdfMorphs[v] == false || v.alpha <= 0f || cardRoots.containsKey(v) || brightnessTracks.containsKey(v) ||
                    SystemUiControlGeometry.wideTile(v) != null ||
                    plate.icon && layeredTile((v as ImageView).drawable)) return@intercept result
                val save = canvas.save()
                try { drawOptics(v, plate, canvas) } finally { canvas.restoreToCount(save) }
                result
            }
        // Container materials are drawn before their content, including on
        // Android's skip-background fast path.
        val dispatch = SystemUiMemberContract.unique(ViewGroup::class.java, "dispatchDraw", Void.TYPE, Canvas::class.java)
        XposedBridge.hookMethod(dispatch, object : XC_MethodHook() {
            override fun beforeHookedMethod(p: MethodHookParam) {
                val host = p.thisObject as ViewGroup
                val plate = plates[host] ?: return
                if (!plate.nativeBase || host.alpha <= 0f ||
                    (!cardRoots.containsKey(host) && !plate.drawSecondaryOnDispatch(host))) return
                val canvas = p.args[0] as Canvas
                val save = canvas.save()
                try { drawOptics(host, plate, canvas) } finally { canvas.restoreToCount(save) }
            }
        })
        // Composite once between the crossfading native track backgrounds and the
        // independently clipped progress. The icon and fill keep their own display lists.
        val drawChild = SystemUiMemberContract.unique(ViewGroup::class.java, "drawChild", Boolean::class.javaPrimitiveType,
            Canvas::class.java, View::class.java, Long::class.javaPrimitiveType)
        XposedBridge.framework().hook(drawChild)
            .setExceptionMode(io.github.libxposed.api.XposedInterface.ExceptionMode.PASSTHROUGH).intercept { chain ->
                val child = chain.args[1] as View
                if (SystemUiControlStacks.hidesNativeChild(chain.thisObject, child)) return@intercept false
                val canvas = chain.args[0] as Canvas
                SystemUiHeadsUpShadow.drawBehind(chain.thisObject, child, canvas)
                val track = brightnessFills[child]?.get() ?: return@intercept chain.proceed()
                val plate = plates[track]
                val mask = brightnessTracks[track]
                if (mask != null && plate != null && track.parent === chain.thisObject &&
                    mask.fill.get() === child && plate.nativeBase && track.isShown && enabled(modeFor(track))) {
                    val save = canvas.save()
                    try {
                        mask.exclude(canvas, child)
                        canvas.translate(track.left.toFloat(), track.top.toFloat())
                        canvas.concat(track.matrix)
                        drawOptics(track, plate, canvas)
                    } finally { canvas.restoreToCount(save) }
                }
                chain.proceed()
            }
        val layersDraw = SystemUiMemberContract.unique(LayerDrawable::class.java, "draw", Void.TYPE, Canvas::class.java)
        XposedBridge.hookMethod(layersDraw, object : XC_MethodHook() {
            override fun beforeHookedMethod(p: MethodHookParam) {
                val layers = p.thisObject as LayerDrawable
                val image = layers.callback as? ImageView ?: return
                val plate = plates[image] ?: return
                if (!plate.nativeBase || !plate.icon || image.drawable !== layers || !layeredTile(layers)) return
                val inverse = plate.iconInverse
                if (!image.imageMatrix.invert(inverse)) return
                val canvas = p.args[0] as Canvas
                val glyph = layers.numberOfLayers - 1
                if (!(plate.statefulControl && plate.secondaryReplaced)) {
                    for (index in 0 until glyph) layers.getDrawable(index)?.draw(canvas)
                }
                val save = canvas.save()
                try {
                    canvas.concat(inverse)
                    canvas.translate(-image.paddingLeft.toFloat(), -image.paddingTop.toFloat())
                    drawOptics(image, plate, canvas)
                } finally { canvas.restoreToCount(save) }
                layers.getDrawable(glyph)?.draw(canvas)
                p.result = null
            }
        })
        XposedBridge.hookMethod(View::class.java.getDeclaredMethod("onWindowVisibilityChanged", Int::class.javaPrimitiveType), object : XC_MethodHook() {
            override fun afterHookedMethod(p: MethodHookParam) {
                if (p.args[0] != View.VISIBLE) plates[p.thisObject]?.trim()
            }
        })
        XposedBridge.hookAllMethods(View::class.java, "dispatchAttachedToWindow", object : XC_MethodHook() {
            override fun afterHookedMethod(p: MethodHookParam) {
                val v = p.thisObject as? View ?: return
                val role = candidates[v] ?: return
                register(v, role.first, role.second)
            }
        })
        XposedBridge.hookAllMethods(View::class.java, "setOutlineProvider", object : XC_MethodHook() {
            override fun beforeHookedMethod(p: MethodHookParam) {
                if (writing) return
                val plate = plates[p.thisObject] ?: return
                if (plate.notification || (!plate.owned && !plate.secondaryOwnsOutline)) return
                if (p.args[0] !== plate.provider) plate.outline = p.args[0] as? ViewOutlineProvider
                p.args[0] = plate.provider
            }
        })
        XposedBridge.hookAllMethods(View::class.java, "setClipToOutline", object : XC_MethodHook() {
            override fun afterHookedMethod(p: MethodHookParam) {
                if (!p.hasThrowable()) SystemUiSliderColor.update(p.thisObject as View)
            }
            override fun beforeHookedMethod(p: MethodHookParam) {
                if (writing) return
                val plate = plates[p.thisObject] ?: return
                if (!plate.fusionClip && (!plate.owned || plate.fillClip == null)) return
                plate.nativeClip = p.args[0] as Boolean
                p.args[0] = true
            }
        })
        XposedBridge.hookAllMethods(View::class.java, "setBackgroundDrawable", object : XC_MethodHook() {
            override fun beforeHookedMethod(p: MethodHookParam) {
                if (writing) return
                fusionIcons[p.thisObject]?.let {
                    it.background = p.args[0] as? Drawable
                    p.args[0] = it.deviceCircle
                    return
                }
                val plate = plates[p.thisObject] ?: return
                if (plate.notification || !plate.owned || !enabled()) return
                plate.background = p.args[0] as? Drawable
                p.args[0] = plate.material
            }
        })
        XposedBridge.hookAllMethods(ImageView::class.java, "setImageDrawable", object : XC_MethodHook() {
            override fun beforeHookedMethod(p: MethodHookParam) {
                if (writing) return
                val plate = plates[p.thisObject] ?: return
                if (!plate.icon || !plate.owned || !enabled()) return
                val original = p.args[0] as? Drawable
                plate.image = original
                p.args[0] = foreground(original)
            }
        })
        runCatching {
            val getter = SystemUiMemberContract.unique(View::class.java, "getMiViewBlurMode", Int::class.javaPrimitiveType)
            val update = SystemUiMemberContract.unique(View::class.java, "invalidateOutline", Void.TYPE)
            XposedBridge.hookMethod(update, object : XC_MethodHook() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    if (!p.hasThrowable()) SystemUiSliderColor.geometryChanged(p.thisObject as View)
                }
            })
            SystemUiSliderColor.install(getter)
        }.onFailure { diagnostic("solid slider fill contract: ${it.message}") }
        for (name in listOf("setMiViewMaterialType", "setMiViewBlurMode")) {
            val method = View::class.java.declaredMethods.singleOrNull { it.name == name && it.parameterTypes.contentEquals(arrayOf(Int::class.javaPrimitiveType)) }
            if (method == null) { diagnostic("platform $name unavailable"); continue }
            XposedBridge.hookMethod(method, object : XC_MethodHook() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    if (name == "setMiViewBlurMode" && !p.hasThrowable()) SystemUiSliderColor.update(p.thisObject as View)
                }

                override fun beforeHookedMethod(p: MethodHookParam) {
                    if (writing) return
                    fusionIcons[p.thisObject]?.let {
                        val index = if (name == "setMiViewBlurMode") 1 else 0
                        it.modes[index] = p.args[0] as Int
                        p.args[0] = 0
                        return
                    }
                    val plate = plates[p.thisObject] ?: return
                    if ((!plate.owned && !plate.secondaryReplaced) || !enabled()) return
                    plate.nativeValues[method] = p.args[0] as Int
                    p.args[0] = 0
                }
            })
        }
    }

    private fun foreground(drawable: Drawable?): Drawable? =
        if (drawable is LayerDrawable && drawable.numberOfLayers in 2..3) drawable.getDrawable(drawable.numberOfLayers - 1) else drawable

    fun reportTileIcon(owner: View, image: ImageView, key: String, label: CharSequence?) {
        val drawable = image.drawable
        val glyph = (drawable as? LayerDrawable)?.takeIf { it.numberOfLayers in 1..3 }
            ?.let { it.getDrawable(it.numberOfLayers - 1) } ?: drawable
        SystemUiControlOrder.updateTileIcon(owner, image, key, label, glyph)
    }

    private fun register(view: View, notification: Boolean, icon: Boolean = false): Plate {
        plates[view]?.let {
            if (icon && !it.icon) {
                it.icon = true
                it.circular = true
                candidates[view] = it.notification to true
            }
            return it
        }
        candidates[view] = notification to icon
        val plate = Plate(view, notification, icon)
        smallGlassButtons[view]?.let {
            plate.secondary = true
            plate.panelColors = it.colors
        }
        detailControls[view]?.let {
            plate.control = it
            plate.secondary = it.active == null
            plate.highlighted = it.active
        }
        sliderTracks[view]?.get()?.takeIf { it !== view }?.let { plate.fillClip = SystemUiFillClip(it) }
        plates[view] = plate
        SystemUiShadeOutline.bind(view, view)
        sliderCornerContainers[view]?.get()?.takeIf { view.parent === it }?.let { SystemUiShadeOutline.bind(it, view) }
        plate.observe(view)
        view.addOnAttachStateChangeListener(plate)
        return plate
    }
    private fun resource(view: View): String? = runCatching { view.resources.getResourceEntryName(view.id) }.getOrNull()
    fun darkSurface(view: View): Boolean {
        val plate = plates[view] ?: return view.resources.configuration.uiMode and 48 == 32
        plate.highlighted?.let { return !it }
        if (plate.notification || notificationMedia.containsKey(view)) {
            if (SystemUiScope.mode(view) == SystemUiScope.Mode.KEYGUARD) return true
            // Native blur/glass notification styles use light text even in a light
            // system theme. Solid styles follow uiMode. Read the captured native
            // material state, not the module's overridden zero values.
            if (plate.nativeValues.values.any { it != 0 }) return true
            return view.resources.configuration.uiMode and 48 == 32
        }
        if (plate.icon) {
            val filter = foreground((view as? ImageView)?.drawable)?.colorFilter
            val color = when (filter) {
                is android.graphics.BlendModeColorFilter -> filter.color
                else -> return plate.lightContent
            }
            return android.graphics.Color.red(color) > 220 && android.graphics.Color.green(color) > 220 && android.graphics.Color.blue(color) > 220
        }
        return plate.lightContent
    }
    fun tint(view: View, config: GlassConfig): Int {
        val native = config.surfaceTintColor(darkSurface(view))
        if (plates[view]?.highlighted != true) return native
        // Only SystemUI active surfaces get this stronger white backing. Keep the
        // configured opacity responsive and leave every other adapter unchanged.
        val alpha = android.graphics.Color.alpha(native)
        return android.graphics.Color.argb(alpha + (255 - alpha) / 2, 255, 255, 255)
    }
    fun radius(view: View): Float {
        SystemUiVolumePopup.radius(view)?.let { return it }
        if (config?.enabled == true) SystemUiControlGeometry.stackDetailRadius(view,
            config?.systemUiShadeCornerPercent ?: 100f)?.let { return it }
        plates[view]?.fillClip?.host?.get()?.let { return radius(it) }
        if (preservesNativeRadius(view)) return nativeRadius(view)
        val radius = scaledCornerRadius(view, nativeRadius(view))
        return if (SystemUiControlGeometry.percent(view) == null) radius
        else SystemUiMaterial.fittedRadius(view.width.toFloat(), view.height.toFloat(), radius)
    }

    fun stackDetailContour(view: View): android.graphics.Path? {
        val plate = plates[view] ?: return null
        val smoothing = config?.let { cornerSmoothing(view, it) } ?: 0f
        return plate.material.outline(view.width.toFloat(), view.height.toFloat(), radius(view), smoothing)
    }

    private fun nativeRadius(view: View): Float {
        if (isSmallGlassButton(view)) return minOf(view.width, view.height) * .5f
        detailFooters[view]?.let { return it.radius }
        SystemUiControlGeometry.nativeCardRadius(view)?.let { return it }
        plates[view]?.takeIf { it.useControllerRadius }?.radiusReader?.invoke()
            ?.takeIf { it.isFinite() && it >= 0f }?.let { return it }
        if (nativeCircular(view)) return minOf(view.width, view.height).coerceAtLeast(0) * .5f
        plates[view]?.takeIf { it.owned && !it.notification && it.outline != null && it.outline !== ViewOutlineProvider.BACKGROUND && it.outline !== it.provider }?.let {
            it.nativeOutline.setEmpty()
            it.outline!!.getOutline(view, it.nativeOutline)
            if (!it.nativeOutline.isEmpty && it.nativeOutline.radius >= 0f) return it.nativeOutline.radius
        }
        if (sdfMorphs[view] == true || SystemUiVolumeContour.hostOf(view) != null) {
            val outline = plates[view]?.nativeOutline
            val provider = view.outlineProvider
            if (outline != null && provider != null) {
                outline.setEmpty()
                provider.getOutline(view, outline)
                if (!outline.isEmpty && outline.radius >= 0f) return outline.radius
            }
        }
        plates[view]?.radiusReader?.invoke()?.takeIf { it.isFinite() && it >= 0f }?.let { return it }
        plates[view]?.takeIf { it.owned && !it.notification && it.outline === ViewOutlineProvider.BACKGROUND }?.let {
            val drawable = it.background
            if (drawable != null && !drawable.bounds.isEmpty) {
                it.nativeOutline.setEmpty()
                drawable.getOutline(it.nativeOutline)
                if (!it.nativeOutline.isEmpty && it.nativeOutline.radius > 0f) return it.nativeOutline.radius
            }
        }
        plates[view]?.takeIf { !it.notification && it.owned && it.cornerRadius.isFinite() }?.let { return it.cornerRadius }
        val native = plates[view]?.takeIf { it.owned && !it.notification }?.outline ?: view.outlineProvider
        if (native != null) {
            val value = plates[view]?.nativeOutline ?: Outline()
            value.setEmpty()
            native.getOutline(view, value)
            if (!value.isEmpty && (value.radius > 0f || value.radius == 0f && native !== ViewOutlineProvider.BACKGROUND)) return value.radius
        }
        val resources = view.resources
        val notification = view.context.packageName == PACKAGE &&
            resources.getIdentifier("control_center_universal_corner_radius", "dimen", "miui.systemui.plugin") == 0
        val id = resources.getIdentifier(if (notification) "notification_item_bg_radius" else "control_center_universal_corner_radius", "dimen",
            if (notification) PACKAGE else "miui.systemui.plugin")
        require(id != 0) { "Native corner geometry unavailable" }
        return resources.getDimension(id)
    }

    private data class NotificationOutline(val height: Int, val radius: Float)
    fun headsUpHeight(view: View): Int {
        val plate = plates[view]?.takeIf { it.notification } ?: return 0
        val geometry = notificationGeometry ?: return 0
        if (geometry.launchRadii(view) != null) return 0
        return maxOf(geometry.height(view), plate.notificationOutline?.height ?: 0)
    }
    fun headsUpMotion(view: View) {
        plates[view]?.scene?.takeIf { it.mode == SystemUiScope.Mode.OVERLAY }?.backgroundChanged()
    }
    private fun notificationTopRadius(view: View, outline: NotificationOutline?) =
        outline?.let { it.radius * radiusScale(view) } ?: radius(view)

    class HeadsUpContour(val path: android.graphics.Path, val left: Int, val width: Int, val height: Int)
    fun headsUpContour(view: View): HeadsUpContour? {
        val settings = config?.takeIf { it.enabled } ?: return null
        val plate = plates[view]?.takeIf { it.notification && it.owned } ?: return null
        val geometry = notificationGeometry ?: return null
        val bounds = geometry.read(view)
        val launch = geometry.launchRadii(view)
        val outline = plate.notificationOutline
        val height = SystemUiGeometry.materialHeight(bounds.height, outline?.height ?: -1, launch != null)
        if (bounds.width <= 0 || height <= 0) return null
        val top = launch?.get(0) ?: notificationTopRadius(view, outline)
        return HeadsUpContour(plate.material.outline(bounds.width.toFloat(), height.toFloat(), top,
            cornerSmoothing(view, settings), launch?.get(4) ?: top), bounds.left, bounds.width, height)
    }
    fun publishNotificationOutline(view: View, bottom: Int, rawRadius: Float) {
        if (!rawRadius.isFinite() || rawRadius < 0f) return
        val plate = plates[view]?.takeIf { it.notification } ?: return
        val previous = plate.notificationOutline
        if (previous?.height == bottom && previous.radius == rawRadius) return
        plate.notificationOutline = NotificationOutline(bottom, rawRadius)
        view.invalidate()
    }

    private class Plate(view: View, val notification: Boolean, var icon: Boolean) : ViewTreeObserver.OnPreDrawListener, View.OnAttachStateChangeListener {
        val target = WeakReference(view)
        val material = SystemUiMaterial(view).also { it.notificationSurface = notification || notificationMedia.containsKey(view) }
        var notificationOutline: NotificationOutline? = null
        var scene: SystemUiScene? = null
        var radiusReader: (() -> Float)? = null
        var circular = icon
        var highlighted: Boolean? = null
        var fillClip: SystemUiFillClip? = null
        var nativeClip = view.clipToOutline
        var fusionClip = false
            private set
        val nativeOutline = Outline()
        val iconInverse by lazy(LazyThreadSafetyMode.NONE) { android.graphics.Matrix() }
        var background = view.background
        var image = (view as? ImageView)?.drawable
        val nativeValues = mutableMapOf<Method, Int>()
        fun clearNativeCurve(v: View) {
            SystemUiNativePathGlass.clear(v)
            SystemUiNativeCorners.clear(v)
            sliderCornerContainers[v]?.get()?.let(SystemUiNativeCorners::clear)
        }
        private fun updateNativeCurve(v: View, mode: SystemUiScope.Mode, island: Boolean) {
            if (fillClip != null || owned) return
            if (SystemUiVolumeContour.hostOf(v) != null) {
                // The grouped contour includes the native color layers. Rebuilding
                // a second native path-glass atlas here would add another rim.
                clearNativeCurve(v)
                return
            }
            if (nativeCurve(v, mode, island)) {
                if (nativeRadiusOnly || config?.systemUiGlasmioCurve == true) {
                    // Do not combine the vendor smooth flag and a custom atlas.
                    sliderCornerContainers[v]?.get()?.let(SystemUiNativeCorners::clear)
                    SystemUiNativeCorners.clear(v)
                    SystemUiNativePathGlass.update(v)
                    return
                }
                // The liquid lens already renders its own continuous contour. A second
                // path-glass pass disables PassBlur on the real view and provides a
                // local material image to the lens when the list moves.
                if (SystemUiControlGeometry.usesSliderCardCurve(v) && SystemUiNativePathGlass.update(v)) {
                    // The stock round-rect pass has its own rim. For the three
                    // cards with the slider curve, use the native path pass for
                    // the base tint and keep the liquid lens layered above it.
                    SystemUiNativeCorners.clear(v)
                } else if (nativeBase) {
                    SystemUiNativePathGlass.clear(v)
                    SystemUiNativeCorners.update(v)
                } else if (SystemUiNativePathGlass.update(v)) SystemUiNativeCorners.clear(v)
                else SystemUiNativeCorners.update(v)
                sliderCornerContainers[v]?.get()?.let { container ->
                    if (v.parent === container && !isSlider(v)) SystemUiNativeCorners.update(container)
                    else SystemUiNativeCorners.clear(container)
                }
            } else {
                clearNativeCurve(v)
            }
        }
        var useControllerRadius = false
        var nativeRadiusOnly = false
        var secondary = false
        var panelColors: SystemUiPanelPalette.Colors? = null
        var modalOverlay = 0
        var control: DetailControl? = null
        val statefulControl get() = control?.active != null
        val neutralColors get() = panelColors ?: control?.takeUnless { it.active == true }?.colors
        val secondaryPanel get() = panelColors != null
        var lastSecondaryRadius = Float.NaN
        var secondaryOwnsOutline = false
            private set
        var secondaryReplaced = false
            private set
        fun drawSecondaryOnDispatch(view: View) = secondaryPanel && secondaryReplaced && view is ViewGroup
        var nativeBase = false
            private set
        private var resumeSkipDraw = false
        var owned = false
        private var trimmed = false
        var cornerRadius = Float.NaN
        var lightContent = !notification
        var outline = view.outlineProvider
        val provider = object : ViewOutlineProvider() {
            override fun getOutline(v: View, out: Outline) {
                if (v.width <= 0 || v.height <= 0) { out.setEmpty(); return }
                val radius = radius(v)
                val smoothing = config?.let { cornerSmoothing(v, it) } ?: -1f
                val full = fillClip?.backdrop(v.width, v.height, radius, smoothing)
                    ?: material.outline(v.width.toFloat(), v.height.toFloat(), radius, smoothing)
                out.setPath(full)
            }
        }
        fun installSecondaryOutline(v: View) {
            // The entry FrameLayout disables clipping on inflation. Its drawable
            // and device list must stay inside the same contour as the lens.
            val fusion = SystemUiControlGeometry.hasFusionRadius(v)
            val panelClip = v.clipToOutline && (secondaryPanel && v is ViewGroup || isSmallGlassButton(v))
            if (!fusion && !panelClip) return
            outline = v.outlineProvider
            nativeClip = v.clipToOutline
            secondaryOwnsOutline = true
            v.outlineProvider = provider
            if (fusion) {
                fusionClip = true
                v.clipToOutline = true
            }
        }
        fun restoreSecondaryOutline(v: View) {
            if (!secondaryOwnsOutline) return
            v.outlineProvider = outline
            if (fusionClip) v.clipToOutline = nativeClip
            fusionClip = false
            secondaryOwnsOutline = false
            lastSecondaryRadius = Float.NaN
            outlineWidth = -1
            outlineHeight = -1
        }
        private fun replaceSecondaryMaterial(v: View) {
            if (secondaryReplaced) return
            val (type, getMode, setters) = platform.getOrNull() ?: return
            clearNativeCurve(v)
            nativeValues[setters[0]] = type.getInt(v)
            nativeValues[setters[1]] = getMode.invoke(v) as Int
            secondaryReplaced = true
            writing = true
            try {
                setters.forEach { it.invoke(v, 0) }
                installSecondaryOutline(v)
            }
            finally { writing = false }
            v.invalidate()
        }
        fun ready(): Boolean {
            val v = target.get() ?: return false
            return ready(v, modeFor(v, this), SystemUiScope.isIslandWindow(v))
        }
        private fun ready(v: View, mode: SystemUiScope.Mode, island: Boolean): Boolean {
            if (!v.isAttachedToWindow || fusionIcons.containsKey(v) ||
                (!secondary && nativeSliderDecorations.containsKey(v)) || sliderFills[v]?.get() != null) {
                if (nativeBase) leaveScene()
                return false
            }
            if (SystemUiMaterial.liveBackdrop(mode) && enabled(mode) && !island) {
                if (!nativeBase) {
                    leaveScene()
                    nativeBase = true
                    if (mode != SystemUiScope.Mode.POPUP && material.modalSource == null) SystemUiControlBlend.bind(v)
                    if (mode == SystemUiScope.Mode.POPUP) material.volumeMorphTarget = true
                    resumeSkipDraw = !notification && v.willNotDraw()
                    if (resumeSkipDraw) v.setWillNotDraw(false)
                    v.invalidateOutline()
                    v.invalidate()
                }
                val replace = if (statefulControl) highlighted == false else secondary
                if (replace || notification) replaceSecondaryMaterial(v)
                else restoreSecondaryMaterial(v)
                return false
            }
            if (nativeBase) leaveScene()
            if (!enabled(mode)) {
                leaveScene()
                return false
            }
            // A native view can move between windows. Drop its old sampling
            // registration before handing its drawing back to the island.
            if (island) {
                leaveScene()
                return false
            }
            // A native secondary transition temporarily hides its source slider. Keep
            // ownership through that handoff; visibility changes never restore native paint.
            if (owned) {
                val current = sceneFor(v)
                if (scene !== current) {
                    scene?.forget(v); scene = current
                    material.release(); v.invalidate()
                }
                if (mode == SystemUiScope.Mode.LOCKSCREEN_NOTIFICATION &&
                    material.invalidateLockEffect(config?.lockMaterial)) v.invalidate()
                if (v.windowVisibility == View.VISIBLE) trimmed = false
                return true
            }
            val input = sceneFor(v).also { scene = it }
            val headsUp = notification && mode == SystemUiScope.Mode.OVERLAY && SystemUiHeadsUp.ownsBackground(v)
            val readyInput = !mode.capturesNotificationBackdrop && config?.solidBarEnabled == true || input.frame(v) != null
            val lockscreenMedia = input.mode == SystemUiScope.Mode.LOCKSCREEN_NOTIFICATION &&
                notificationMedia.containsKey(v)
            // Leave the first heads-up frame to SystemUI while the optical input arrives.
            if (!readyInput && (headsUp || (!notification && !lockscreenMedia) || input.mode == SystemUiScope.Mode.WAIT))
                return false
            if (!owned) {
                clearNativeCurve(v)
                cornerRadius = nativeRadius(v) // Never re-enter a native outline provider while owning it.
                background = v.background
                image = (v as? ImageView)?.drawable
                outline = v.outlineProvider
                nativeClip = v.clipToOutline
                nativeValues.clear()
                // Notifications retain our tint while input warms; other surfaces wait for GPU input.
                val contract = platform.getOrNull() ?: return false
                nativeValues[contract.third[0]] = contract.first.getInt(v)
                nativeValues[contract.third[1]] = (contract.second.invoke(v) as Number).toInt()
                owned = true // A partial adoption must also be restorable.
                writing = true
                try {
                    nativeValues.keys.forEach { it.invoke(v, 0) }
                    if (!notification) {
                        v.background = material
                        if (icon) (v as ImageView).setImageDrawable(foreground(image))
                        v.outlineProvider = provider
                        fusionClip = SystemUiControlGeometry.hasFusionRadius(v)
                        if (fillClip != null || fusionClip) v.clipToOutline = true
                    }
                    diagnostic("adopted ${v.javaClass.name} resource=${resource(v)}")
                } catch (error: Throwable) {
                    restore()
                    diagnostic("adoption restored: ${error.javaClass.simpleName}")
                    return false
                } finally { writing = false }
            }
            return true
        }
        private var outlineWidth = -1
        private var outlineHeight = -1
        private var outlineRadiusBits = 0
        private var outlineSmoothingBits = 0
        private var outlineFillKey: String? = null
        fun headsUpPalette(view: View): SystemUiPanelPalette.Colors {
            val setters = platform.getOrNull()?.third ?: return SystemUiPanelPalette.clear
            return SystemUiHeadsUp.palette(view, nativeValues[setters[0]] == 1, nativeValues[setters[1]] == 1)
        }
        fun trim() {
            if ((!owned && !nativeBase) || trimmed) return
            trimmed = true
            if (nativeBase) {
                // HWUI may reveal the very same owner display list after the shade
                // reopens. Its lens node has no recorded pixels; keep that referenced
                // node alive and stop posture updates until the owner is visible.
                material.stopMotion()
            } else {
                material.trim()
                target.get()?.invalidate()
            }
        }
        override fun onPreDraw(): Boolean {
            runCatching {
                val view = target.get() ?: return true
                if (fusionIcons.containsKey(view)) return true
                // Keep the retained nodes in place. Resume before the first
                // nonzero frame, including a reversal in the middle of a spring.
                if (nativeBase && !notification && !secondary && SystemUiScope.hiddenMainPanel(view)) {
                    trim()
                    return true
                }
                val brightness = brightnessTracks[view]
                if (!view.isShown || view.windowVisibility != View.VISIBLE || view.alpha <= 0f && brightness == null) {
                    if (notification) SystemUiHeadsUpShadow.sync(view, false)
                    trim()
                    return true
                }
                val mode = modeFor(view, this)
                val island = SystemUiScope.isIslandWindow(view)
                if (!ready(view, mode, island) && !nativeBase) restore()
                if (notification && material.modalSource == null) SystemUiHeadsUpShadow.sync(view, owned)
                if (nativeBase && brightness?.update() == true) (view.parent as? View)?.invalidate()
                if (nativeBase && !(secondaryReplaced && isNativeSdfMorph(view))) material.refreshShadeCrop(view)
                if (!secondaryReplaced && !sdfMorphs.containsKey(view)) updateNativeCurve(view, mode, island)
                if (trimmed && nativeBase) {
                    view.invalidate()
                    if (mirrorTracks.containsKey(view)) (view.parent as? View)?.invalidate()
                }
                trimmed = false
                if (secondaryOwnsOutline && (outlineWidth != view.width || outlineHeight != view.height)) {
                    outlineWidth = view.width
                    outlineHeight = view.height
                    view.invalidateOutline()
                }
                if (owned && !(view.isDirty && notification && SystemUiHeadsUp.isDragging(view))) material.refreshGeometry()
                if (owned && !notification) {
                    val v = view
                    val radiusBits = radius(v).toBits()
                    val smoothingBits = (config?.let { cornerSmoothing(v, it) } ?: -1f).toBits()
                    val fillKey = fillClip?.key(v, outline)
                    if (outlineWidth != v.width || outlineHeight != v.height || outlineRadiusBits != radiusBits ||
                        outlineSmoothingBits != smoothingBits || outlineFillKey != fillKey) {
                        outlineWidth = v.width
                        outlineHeight = v.height
                        outlineRadiusBits = radiusBits
                        outlineSmoothingBits = smoothingBits
                        outlineFillKey = fillKey
                        v.invalidateOutline()
                        v.invalidate()
                    }
                }
            }.onFailure {
                target.get()?.let(::clearNativeCurve)
                diagnostic("plate: ${it.javaClass.simpleName}")
                restore()
            }
            return true
        }
        fun leaveScene() {
            target.get()?.let { scene?.forget(it) }
            scene = null
            restore()
        }
        private fun restoreSecondaryMaterial(v: View) {
            if (secondaryReplaced) {
                secondaryReplaced = false
                writing = true
                try {
                    restoreSecondaryOutline(v)
                    nativeValues.forEach { (method, value) -> runCatching { method.invoke(v, value) } }
                }
                finally { writing = false }
                nativeValues.clear()
                v.invalidateOutline()
                v.invalidate()
            }
        }
        fun restore() {
            val v = target.get() ?: return
            restoreSecondaryMaterial(v)
            if (nativeBase) {
                nativeBase = false
                SystemUiControlBlend.release(v)
                if (resumeSkipDraw) v.setWillNotDraw(true)
                resumeSkipDraw = false
                clearNativeCurve(v)
                scene?.forget(v)
                scene = null
                material.release()
                v.invalidateOutline()
                v.invalidate()
            }
            if (!owned) return
            owned = false
            writing = true
            try {
                if (!notification) { runCatching { v.background = background }; runCatching { v.outlineProvider = outline } }
                if (fillClip != null || fusionClip) runCatching { v.clipToOutline = nativeClip }
                fusionClip = false
                if (icon) runCatching { (v as ImageView).setImageDrawable(image) }
                nativeValues.forEach { (method, value) -> runCatching { method.invoke(v, value) } }
                material.release()
                v.invalidate()
                if (notification) SystemUiHeadsUpShadow.sync(v, false)
            } finally { writing = false }
        }
        private var observer = WeakReference<ViewTreeObserver>(null)
        fun observe(view: View) {
            if (!view.isAttachedToWindow) return
            val current = view.viewTreeObserver
            if (observer.get() === current || !current.isAlive) return
            if (notification) material.modalSource = SystemUiNotificationModal.rowSource(view)
            observer.get()?.takeIf { it.isAlive }?.removeOnPreDrawListener(this)
            current.addOnPreDrawListener(this)
            observer = WeakReference(current)
        }
        fun stopObserving(view: View) {
            observer.get()?.takeIf { it.isAlive }?.removeOnPreDrawListener(this)
            observer.clear()
            view.removeOnAttachStateChangeListener(this)
        }
        override fun onViewAttachedToWindow(v: View) { observe(v) }
        override fun onViewDetachedFromWindow(v: View) {
            if (notification) SystemUiHeadsUp.forget(v)
            SystemUiShadeOutline.forget(v)
            sliderCornerContainers[v]?.get()?.let(SystemUiShadeOutline::forget)
            clearNativeCurve(v)
            stopObserving(v)
            restore()
            scene?.forget(v); scene = null
            SystemUiScope.forget(v)
            sdfMorphs.remove(v)
            if (plates[v] === this) plates.remove(v)
        }
    }

    fun verifyFusionOutline(context: Context): Int {
        val resources = runCatching { context.packageManager.getResourcesForApplication("miui.systemui.plugin") }
            .getOrNull() ?: return 0
        val root = android.widget.FrameLayout(context)
        root.outlineProvider = ViewOutlineProvider.BOUNDS
        SystemUiControlGeometry.bindFusionRadius(root, resources)
        val base = checkNotNull(SystemUiControlGeometry.nativeCardRadius(root))
        check(base > 0f)
        val out = Outline()
        var cases = 0
        for (clip in listOf(false, true)) {
            root.clipToOutline = clip
            val plate = Plate(root, false, false)
            plate.installSecondaryOutline(root)
            check(root.clipToOutline && root.outlineProvider === plate.provider)
            val unit = (base * 3).toInt()
            for ((columns, rows) in listOf(4 to 1, 4 to 2, 2 to 1, 3 to 1, 4 to 1)) {
                root.layout(0, 0, unit * columns, unit * rows)
                root.background = if (rows == 2) GradientDrawable() else null
                val compact = if (columns < 4) base * .5f else null
                SystemUiControlGeometry.setCompactFusion(root, compact)
                root.outlineProvider.getOutline(root, out)
                check(!out.isEmpty && !out.getRect(android.graphics.Rect()))
                check(radius(root) == (compact ?: base))
                cases++
            }
            plate.restoreSecondaryOutline(root)
            check(root.clipToOutline == clip && root.outlineProvider === ViewOutlineProvider.BOUNDS)
            cases++
        }
        return cases
    }

    private var refreshNotificationRadius: ((View) -> Unit)? = null
    private var notificationGeometry: NotificationGeometry? = null
    internal data class LaunchShape(val width: Int, val height: Int, val left: Int, val topRadius: Float, val bottomRadius: Float)
    fun launchShape(view: View): LaunchShape? {
        if (plates[view]?.notification != true) return null
        val native = notificationGeometry ?: return null
        val radii = native.launchRadii(view) ?: return null
        val g = native.read(view)
        return LaunchShape(g.width, g.height, g.left, radii[0], radii[4])
    }

    private class NotificationGeometry(backgroundClass: Class<*>) {
        private val background = backgroundClass.getDeclaredField("mBackground").apply {
            require(Drawable::class.java.isAssignableFrom(type))
            isAccessible = true
        }
        fun backgroundAlpha(view: View) = (background.get(view) as? Drawable)?.alpha ?: 255
        private val corners = SystemUiMemberContract.unique(backgroundClass, "getCornerRadii", FloatArray::class.java)
        fun height(view: View) = actualHeight.invoke(view) as Int
        fun launchRadii(view: View): FloatArray? {
            if (!fields.getValue("mExpandAnimationRunning").getBoolean(view)) return null
            return (corners.invoke(view) as FloatArray).takeIf { it.size == 8 }
                ?.let { SystemUiHeadsUp.resolveCorners(view, it) }
        }
        private val actualHeight = backgroundClass.getMethod("getActualHeight")
        private val actualWidth = backgroundClass.getDeclaredMethod("getActualWidth").apply { isAccessible = true }
        private val aligned = backgroundClass.getMethod("isAlignedToRight")
        private val fields = listOf("mClipTopAmount", "mTopOverlap", "mClipBottomAmount", "mBottomOverlap", "mBottomIsRounded", "mBottomAmountClips", "mExpandAnimationRunning", "mDrawableAlpha")
            .associateWith { backgroundClass.getDeclaredField(it).apply { isAccessible = true } }
        private val injector = backgroundClass.getDeclaredField("mNotificationBackgroundViewInjector").apply { isAccessible = true }
        private val summaryMode = injector.type.getDeclaredField("outlineMode").also { field ->
            require(field.type.isEnum) { "Expected an enum for ${field.name}" }
            field.isAccessible = true
        }
        private val summaryHeight = injector.type.getDeclaredField("summaryHeight").also { field ->
            require(field.type == Integer.TYPE) { "Expected an int for ${field.name}" }
            field.isAccessible = true
        }
        private val outlineAnimating = injector.type.getDeclaredField("outlineIsAnimating").also { field ->
            require(field.type == java.lang.Boolean.TYPE) { "Expected a boolean for ${field.name}" }
            field.isAccessible = true
        }
        private val extra = injector.type.getDeclaredField("extClipBottomAmount").apply { isAccessible = true }
        data class Geometry(val width: Int, val height: Int, val left: Int, val alpha: Int)
        fun read(view: View): Geometry {
            val w = (actualWidth.invoke(view) as Int).coerceAtLeast(0)
            val actual = actualHeight.invoke(view) as Int
            val expanding = fields.getValue("mExpandAnimationRunning").getBoolean(view)
            val state = injector.get(view)
            val ext = extra.getInt(state)
            val h = SystemUiGeometry.height(actual, fields.getValue("mClipTopAmount").getInt(view), fields.getValue("mTopOverlap").getInt(view),
                fields.getValue("mClipBottomAmount").getInt(view), fields.getValue("mBottomOverlap").getInt(view), ext, expanding,
                fields.getValue("mBottomIsRounded").getBoolean(view), fields.getValue("mBottomAmountClips").getBoolean(view))
            val visibleHeight = if (h > 0 && !expanding && (summaryMode.get(state) as Enum<*>).name == "SUMMARY" &&
                !outlineAnimating.getBoolean(state)) summaryHeight.getInt(state).coerceAtLeast(0) else h
            return Geometry(w, visibleHeight, SystemUiGeometry.left(view.width, w, expanding, aligned.invoke(view) as Boolean),
                fields.getValue("mDrawableAlpha").getInt(view))
        }
    }
}
