package io.github.offlineglass.hook.adapters.personalassistant

import android.appwidget.AppWidgetHostView
import android.content.BroadcastReceiver
import android.content.ComponentCallbacks
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Resources
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Point
import android.graphics.RenderEffect
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.ColorDrawable
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import io.github.offlineglass.config.ConfigContract
import io.github.offlineglass.config.DESKTOP_GLASMIO_CURVE_PERCENT
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.hook.HookConfigReader
import io.github.offlineglass.hook.adapters.personalassistant.AssistantLiveGlass.BACKDROP_MODE
import io.github.offlineglass.hook.adapters.personalassistant.AssistantLiveGlass.MATERIAL_TYPE
import io.github.offlineglass.hook.adapters.personalassistant.AssistantLiveGlass.TINT_ALPHA
import io.github.offlineglass.hook.adapters.personalassistant.AssistantLiveGlass.TOKEN_SIZE
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import java.lang.reflect.Method
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import kotlin.math.roundToInt

internal object AssistantGlass {
    const val PACKAGE = "com.miui.personalassistant"
    private const val TAG = "LiquidTabAssistant"
    private const val OVERLAY_TITLE = "LauncherOverlayWindow:$PACKAGE"
    // Verified widget blend recipes use SRC_OVER for the base tint. The
    // other entries carry their own contrast and wallpaper blend modes.
    private const val SRC_OVER = 3
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private var nativeGlass: NativeGlass? = null
    private var appearance: Appearance? = null
    private var binding: WidgetBinding? = null
    var backdropInput: AssistantBackdropInput? = null
        private set
    private var desktopScalePercent = 100
    private var pageBlurPercent = 100
    internal fun widgetAppearance(config: GlassConfig) =
        Appearance(config.enabled, config.homeLiquidGlassEnabled,
            config.assistantWidgetTintPercent, config.homeLargeFolderRadiusPercent.roundToInt().toFloat(),
            DESKTOP_GLASMIO_CURVE_PERCENT.toFloat(), config.homeGlassRefractionPercent.roundToInt() / 100f,
            (config.homeGlassBlurRadius * 100f).roundToInt() / 100f,
            (config.sidebarLegacyHighlightPercent * 10f).roundToInt() / 1000f, config.outlineEnabled)

    internal data class Appearance(
        val enabled: Boolean,
        val liquid: Boolean,
        val tintPercent: Int,
        val radius: Float,
        val curve: Float,
        val refraction: Float,
        val blurDp: Float,
        val highlight: Float,
        val edgesEnabled: Boolean,
    ) {
        fun material(view: View) = AssistantDesktopWidgetEffect.Spec(
            AssistantLiveGlass.widgetTint(AssistantLiveGlass.isDark(view), tintPercent),
            blurDp, refraction, highlight, edgesEnabled,
        )
    }
    private open class TintState {
        var fallbackTint: ColorDrawable? = null
        var fallbackBackground: Drawable? = null
        var fallbackOriginal: Drawable? = null
        var fallbackFrame: java.lang.ref.WeakReference<View>? = null
    }
    private class HostState : TintState() {
        var contour: AssistantWidgetContour? = null
        var pendingDetach: Runnable? = null
        val plates = WeakHashMap<View, TintState>()
    }
    private val observed = WeakHashMap<View, HostState>()
    private val pending = AssistantWidgetFrames(once = true) { view ->
        val state = observed[view] ?: return@AssistantWidgetFrames
        runCatching {
            if (inOverlay(view)) applyHost(view, state) else restoreHost(view, state)
        }.onFailure { Log.w(TAG, "Overlay widget update failed", it) }
    }
    private val widgetFrameId by lazy {
        Resources.getSystem().getIdentifier("widget_frame", "id", "android")
    }

    fun install(context: Context, loader: ClassLoader) {
        runCatching { AssistantFeedBackground.install(loader) }.onFailure { Log.w(TAG, "Feed background lifecycle unavailable", it) }
        HookConfigReader.startupSnapshot(PACKAGE)?.let(::applyConfig)
        nativeGlass = runCatching { NativeGlass() }.getOrElse {
            Log.w(TAG, "Native glass unavailable", it)
            null
        }
        runCatching { AssistantHeaderLayerWarmup.install(loader) }
            .onFailure { Log.w(TAG, "Overlay entry layer capability unavailable", it) }
        backdropInput = AssistantBackdropInput(
            { binding?.isBackdropInputContainer(it) == true }, ::usesLiquidBackdrops, { pageBlurPercent },
            { appearance?.enabled == true }, { desktopScalePercent },
        ).also { it.install(loader) }
        runCatching {
            val widgetBinding = WidgetBinding(loader)
            binding = widgetBinding
            widgetBinding.install()
            runCatching {
                AssistantWidgetDrag.install(loader) { view ->
                    if (inOverlay(view)) {
                        refreshContour(view)
                        nativeGlass?.applyPreview(view)
                    } else nativeGlass?.detach(view)
                }
            }
                .onFailure { Log.w(TAG, "Widget drag outline binding unavailable", it) }
            runCatching { nativeGlass?.install(widgetBinding, loader) }.onFailure {
                nativeGlass = null
                Log.w(TAG, "Overlay widget material hooks unavailable", it)
            }
        }.onFailure { Log.w(TAG, "Overlay widget binding unavailable", it) }
        runCatching {
            val app = context.applicationContext ?: context
            app.registerReceiver(object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    val extras = intent.extras ?: return
                    if (extras.getString(ConfigContract.KEY_PACKAGE) != PACKAGE ||
                        !extras.containsKey(ConfigContract.KEY_REVISION)) return
                    if (HookConfigReader.acceptPushedConfig(PACKAGE, GlassConfig.fromBundle(extras),
                            revision = extras.getLong(ConfigContract.KEY_REVISION, -1L))) {
                        HookConfigReader.startupSnapshot(PACKAGE)?.let(::applyConfig)
                    }
                }
            }, IntentFilter(ConfigContract.ACTION_CONFIG_RESPONSE), ConfigContract.CONFIG_SYNC_PERMISSION,
                main, Context.RECEIVER_EXPORTED)
            app.registerComponentCallbacks(object : ComponentCallbacks {
                private var night = app.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
                override fun onLowMemory() = Unit
                override fun onConfigurationChanged(config: Configuration) {
                    val next = config.uiMode and Configuration.UI_MODE_NIGHT_MASK
                    if (next != night) {
                        night = next
                        refreshVisible()
                    }
                }
            })
            HookConfigReader.requestConfigSync(app, PACKAGE) { config -> config?.let(::applyConfig) }
        }.onFailure {
            Log.w(TAG, "Overlay configuration sync unavailable", it)
        }
        runCatching { AssistantHeaderGlass.install(loader) }.onFailure {
            Log.w(TAG, "Overlay header binding unavailable", it)
        }
    }

    private class WidgetBinding(loader: ClassLoader) {
        val remote = Class.forName("$PACKAGE.core.view.WidgetHostView", false, loader)
            .asSubclass(AppWidgetHostView::class.java)
        private val maml = runCatching {
            Class.forName("$PACKAGE.core.view.MaMlHostView", false, loader).asSubclass(View::class.java)
        }.getOrNull()
        private val sharedBackdrop = runCatching {
            Class.forName("$PACKAGE.homepage.cell.view.ScrollCellLayout", false, loader)
                .asSubclass(ViewGroup::class.java)
        }.getOrNull()
        private val dragLayer = runCatching {
            Class.forName("$PACKAGE.homepage.cell.view.DragLayer", false, loader)
                .asSubclass(ViewGroup::class.java)
        }.getOrNull()
        private var scrollerId = 0
        private val remoteSupports = remote.method("supportWidgetBackgroundBlur", Boolean::class.javaPrimitiveType!!)
        private val remoteNeeds = remote.method("needBackgroundBlur", Boolean::class.javaPrimitiveType!!)
        private val remoteTarget = remote.method("getTargetBackgroundBlurView", View::class.java)
        private val clipChild = runCatching {
            Class.forName("$PACKAGE.core.view.BaseWidgetCardView", false, loader)
                .method("clipChildCorner", Void.TYPE, View::class.java)
        }.getOrNull()

        fun frame(host: AppWidgetHostView): View? = if (widgetFrameId == 0) null else
            host.getChildAt(0)?.findViewById<View>(widgetFrameId)

        fun hasRemoteBackdrop(view: AppWidgetHostView, frame: View?): Boolean =
            frame != null && frame.background == null && remoteSupports.invoke(view) == true &&
                remoteNeeds.invoke(view) == true && remoteTarget.invoke(view) === view

        fun isSharedBackdrop(view: View): Boolean {
            if (sharedBackdrop?.isInstance(view) != true || !inOverlay(view)) return false
            if (scrollerId == 0) scrollerId = view.resources.getIdentifier("scroller", "id", PACKAGE)
            return scrollerId != 0 && view.id == scrollerId
        }

        fun isBackdropInputContainer(view: View): Boolean =
            isSharedBackdrop(view) || dragLayer?.isInstance(view) == true

        fun isMamlHost(view: View) = maml?.isInstance(view) == true

        fun mamlOwner(view: View): View? {
            val host = view.parent as? View ?: return null
            return host.takeIf { maml?.isInstance(it) == true }
        }

        fun liveMamlHost(view: View): View? =
            mamlOwner(view)?.takeIf { inOverlay(it) && it.isHardwareAccelerated && inOverlay(view) }

        fun install() {
            val refreshHost = object : XC_MethodHook() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    if (!p.hasThrowable() && onMain()) {
                        val view = p.thisObject as View
                        observeAttach(view)
                        scheduleApply(view)
                    }
                }
            }
            runCatching {
                // The native RemoteViews path can declare this callback private.
                remote.getDeclaredMethod("setBlurIfNeed", View::class.java).also {
                    require(it.returnType == Void.TYPE)
                    it.isAccessible = true
                }.let { XposedBridge.hookMethod(it, refreshHost) }
            }.onFailure { Log.w(TAG, "Widget RemoteViews refresh callback unavailable", it) }
            runCatching {
                XposedBridge.hookMethod(remote.method("onConfigurationChanged", Void.TYPE, Configuration::class.java), refreshHost)
            }.onFailure { Log.w(TAG, "Widget theme callback unavailable", it) }
            clipChild?.let { XposedBridge.hookMethod(it, object : XC_MethodHook() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    if (p.hasThrowable() || !onMain()) return
                    val view = p.args[0] as? View ?: return
                    if (remote.isInstance(view) || maml?.isInstance(view) == true) {
                        observeAttach(view)
                        if (inOverlay(p.thisObject as View)) refreshContour(view)
                        scheduleApply(view)
                    }
                }
            }) }
            for (host in listOfNotNull(remote, maml)) {
                XposedBridge.hookAllConstructors(host, object : XC_MethodHook() {
                    override fun afterHookedMethod(p: MethodHookParam) {
                        if (!p.hasThrowable() && onMain()) observeAttach(p.thisObject as View)
                    }
                })
            }
        }
    }

    private fun applyConfig(config: GlassConfig) {
        AssistantFeedBackground.configure(config.enabled)
        val percent = if (config.enabled) config.assistantBackdropBlurPercent.coerceIn(0, 100) else 100
        if (pageBlurPercent != percent) {
            pageBlurPercent = percent
            backdropInput?.refreshPage()
        }
        AssistantHeaderGlass.updateConfig(config)
        val next = widgetAppearance(config)
        val scale = if (config.enabled) config.assistantDesktopScalePercent else 100
        val scaleChanged = desktopScalePercent != scale
        desktopScalePercent = scale
        if (appearance == next) {
            if (scaleChanged) backdropInput?.refreshScale()
            return
        }
        val priorLiquid = usesLiquidBackdrops()
        val priorEnabled = appearance?.enabled == true
        appearance = next
        if (scaleChanged || priorEnabled != next.enabled) backdropInput?.refreshScale()
        if (usesLiquidBackdrops() != priorLiquid) {
            backdropInput?.refreshContainers()
            nativeGlass?.refreshContainers()
        }
        AssistantWidgetDrag.refresh()
        refreshVisible()
    }

    private fun refreshVisible() {
        observed.keys.toList().forEach(::scheduleApply)
    }

    private fun observeAttach(view: View) {
        if (observed.containsKey(view)) return
        val state = HostState()
        observed[view] = state
        view.addOnLayoutChangeListener { v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
            if (right - left != oldRight - oldLeft || bottom - top != oldBottom - oldTop) scheduleApply(v)
        }
        view.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                state.pendingDetach?.let(main::removeCallbacks)
                state.pendingDetach = null
                if (appearance?.enabled == true && inOverlay(v) &&
                    (v is AppWidgetHostView || binding?.isMamlHost(v) == true)) AssistantDesktopReturn.prepare(v.context)
                scheduleApply(v)
            }
            override fun onViewDetachedFromWindow(v: View) {
                pending.remove(v)
                nativeGlass?.unobserveFrame(v)
                val cleanup = Runnable {
                    state.pendingDetach = null
                    if (!v.isAttachedToWindow) runCatching { restoreHost(v, state) }
                        .onFailure { Log.w(TAG, "Widget detach failed", it) }
                }
                state.pendingDetach = cleanup
                main.post(cleanup)
            }
        })
        scheduleApply(view)
    }

    private fun scheduleApply(view: View) {
        if (view.isAttachedToWindow && pending.add(view)) view.invalidate()
    }

    private fun restoreHost(view: View, state: HostState) {
        state.contour?.restore(view)
        state.contour = null
        restoreFallbackTint(state)
        state.plates.values.forEach(::restoreFallbackTint)
        state.plates.clear()
        nativeGlass?.detach(view)
    }

    private fun applyHost(view: View, state: HostState) {
        val settings = appearance?.takeIf { it.enabled && inOverlay(view) && view.isHardwareAccelerated }
        applyContour(view, state, settings)
        if (view is AppWidgetHostView) {
            val frame = binding?.frame(view)
            val backdrop = settings != null && binding?.hasRemoteBackdrop(view, frame) == true
            val materialTint = nativeGlass?.applyRemote(view, backdrop) == true
            // Leave a null native widget_frame intact: the host uses it to detect live blur.
            val root = view.getChildAt(0)
            val outer = root?.findViewById<View>(android.R.id.background)
            val managed = if (settings != null && outer is ViewGroup && frame != null) {
                widgetPlates(outer, frame)
            } else emptyList()
            val stale = state.plates.entries.iterator()
            while (stale.hasNext()) {
                val entry = stale.next()
                if (entry.key !in managed) {
                    restoreFallbackTint(entry.value)
                    stale.remove()
                }
            }
            for (plate in managed) {
                updateFallbackTint(plate, state.plates.getOrPut(plate) { TintState() }, 0, replacePlate = true)
            }
            val target = frame?.takeIf { it.background != null } ?: view
            updateFallbackTint(target, state, settings?.tintPercent?.takeUnless { materialTint },
                replacePlate = target.background.isSolidPlate())
        } else if (binding?.isMamlHost(view) == true) {
            updateFallbackTint(view, state, settings?.tintPercent?.takeUnless { nativeGlass?.hasMamlMaterial(view) == true })
        } else if (AssistantWidgetDrag.isPreviewOwner(view)) {
            nativeGlass?.applyPreview(view)
        } else {
            nativeGlass?.applyLayer(view)
        }
    }

    fun usesLiquidBackdrops(): Boolean =
        appearance?.let { it.enabled && it.liquid } == true && AssistantLiveGlass.supported

    fun hasWidgetBackdrop(host: View): Boolean = usesLiquidBackdrops() && when (host) {
        is AppWidgetHostView -> binding?.let { it.hasRemoteBackdrop(host, it.frame(host)) } == true
        else -> nativeGlass?.hasMamlMaterial(host) == true
    }

    fun dragMaterial(host: View, source: View): AssistantDragMaterial? =
        if (usesLiquidBackdrops()) nativeGlass?.dragMaterial(host, source) else null

    // Also used synchronously after the native drag preview and placeholder assign their outline.
    fun refreshContour(view: View) {
        observeAttach(view)
        applyContour(view, observed.getValue(view), appearance?.takeIf { it.enabled })
    }

    private fun applyContour(view: View, state: HostState, settings: Appearance?) {
        if (settings == null || !view.clipToOutline) {
            state.contour?.restore(view)
            state.contour = null
        } else {
            val original = view.outlineProvider
            val contour = if (original === state.contour) state.contour else original?.let(::AssistantWidgetContour)
            if (contour != null) {
                state.contour = contour
                val changed = contour.configure(settings.radius, settings.curve)
                if (original !== contour) view.outlineProvider = contour
                else if (changed) view.invalidateOutline()
            }
        }
    }

    private fun Drawable?.isSolidPlate(): Boolean = this is ColorDrawable ||
        (this is GradientDrawable && shape == GradientDrawable.RECTANGLE && colors == null && color != null)

    // Only the full-card, single-child container chain around the platform frame is a background.
    // Stop where widget content branches (text, charts, icons, and click targets).
    private fun widgetPlates(outer: ViewGroup, frame: View): List<View> {
        val plates = ArrayList<View>()
        var current = outer
        var reachedFrame = false
        repeat(8) {
            if (current !== outer && (current.layoutParams?.width != ViewGroup.LayoutParams.MATCH_PARENT ||
                    current.layoutParams?.height != ViewGroup.LayoutParams.MATCH_PARENT)) return if (reachedFrame) plates else emptyList()
            if (current === frame) reachedFrame = true
            else if (current.background.isSolidPlate()) plates.add(current)
            if (current.childCount != 1) return if (reachedFrame) plates else emptyList()
            current = current.getChildAt(0) as? ViewGroup ?: return if (reachedFrame) plates else emptyList()
        }
        return if (reachedFrame) plates else emptyList()
    }

    private fun updateFallbackTint(target: View, state: TintState, percent: Int?, replacePlate: Boolean = false) {
        if (target !== state.fallbackFrame?.get() || percent == null) restoreFallbackTint(state)
        if (percent == null) return
        val color = AssistantLiveGlass.widgetTint(AssistantLiveGlass.isDark(target), percent)
        if (state.fallbackTint != null && target.background === state.fallbackBackground) {
            if (state.fallbackTint?.color != color) state.fallbackTint?.color = color
            return
        }
        val original = target.background
        val tint = ColorDrawable(color)
        val replacement = if (original == null || original is ColorDrawable || replacePlate) tint
            else LayerDrawable(arrayOf(original, tint))
        state.fallbackFrame = WeakReference(target)
        state.fallbackOriginal = original
        state.fallbackTint = tint
        state.fallbackBackground = replacement
        target.background = replacement
        if (replacement is LayerDrawable) original?.callback = replacement
    }

    private fun restoreFallbackTint(state: TintState) {
        state.fallbackFrame?.get()?.let { frame ->
            if (frame.background === state.fallbackBackground) frame.background = state.fallbackOriginal
        }
        state.fallbackFrame = null
        state.fallbackOriginal = null
        state.fallbackTint = null
        state.fallbackBackground = null
    }

    fun inOverlay(view: View): Boolean {
        if (!view.isAttachedToWindow) return false
        return (view.rootView.layoutParams as? WindowManager.LayoutParams)
            ?.title?.contentEquals(OVERLAY_TITLE) == true
    }

    fun transitionTint(widget: AppWidgetHostView): Int? {
        if (widget.background != null) return null
        val frame = binding?.frame(widget) ?: return null
        // A drawable background is already included in the transition bitmap.
        if (frame.background != null) return null
        return nativeGlass?.transitionTint(widget)
    }

    fun transitionRadius(widget: View, nativeRadius: Float): Float {
        val contour = observed[widget]?.contour ?: return nativeRadius
        if (widget.outlineProvider !== contour) return nativeRadius
        return nativeRadius * (appearance?.radius ?: 100f) / 100f
    }

    fun onMain() = Looper.myLooper() == Looper.getMainLooper()

    private fun Class<*>.method(name: String, result: Class<*>, vararg args: Class<*>): Method =
        getMethod(name, *args).also { require(it.returnType == result) }

    private class NativeGlass {
        private val owner = View::class.java
        private val int = Int::class.javaPrimitiveType!!
        private val mode = owner.method("getMiViewBlurMode", int)
        private val setMode = owner.method("setMiViewBlurMode", Void.TYPE, int)
        private val material = owner.method("setMiViewMaterialType", Void.TYPE, int)
        private val materialType = owner.getDeclaredField("mMaterialType").apply { require(type == int); isAccessible = true }
        private val setToken = owner.method("setMiGlass", Void.TYPE, FloatArray::class.java)
        private val setBlends = owner.method("setMiBackgroundBlendColors", Void.TYPE, ArrayList::class.java)
        private val getBlends = owner.method("getMiBackgroundBlendColors", ArrayList::class.java)
        private val setBlur = owner.method("setMiGlassBlurRadius", Void.TYPE, int, int)
        private val backgroundMode = owner.method("getMiBackgroundBlurMode", int)
        private val setBackgroundMode = owner.method("setMiBackgroundBlurMode", Void.TYPE, int)
        private val setBackdrop = runCatching {
            owner.method("setBackdropRenderEffect", Void.TYPE, RenderEffect::class.java)
        }.onFailure { Log.w(TAG, "Desktop widget backdrop filter unavailable", it) }.getOrNull()
        private val setBloom = runCatching {
            owner.method("setMiBloomStroke", Void.TYPE, FloatArray::class.java)
        }.getOrNull()
        private val noBloom = FloatArray(21)

        private enum class Kind { REMOTE, MAML, PREVIEW }
        private class Surface(val kind: Kind, var nativeType: Int, var nativeMode: Int, var nativeBackgroundMode: Int) {
            var eligible = false
            var writing = false
            var nativeToken: FloatArray? = null
            var nativeBlends: ArrayList<Point>? = null
            var visibleToken: FloatArray? = null
            var visibleBlends: ArrayList<Point>? = null
            var nativeEffect: RenderEffect? = null
            var effect: RenderEffect? = null
            var mutedForReplay = false
            var mapping: AssistantDragBackdrop? = null
            var card: AssistantWidgetMaterialOwner.Card? = null
            var warmTarget: WeakReference<ViewGroup>? = null
            var effectOwner: WeakReference<View>? = null
            var nativeBloom: FloatArray? = null
            var suppressingBloom = false
            var tint = Color.TRANSPARENT
            var replaySource: java.lang.ref.WeakReference<View>? = null
            val ownsMaterial get() = effect != null || mutedForReplay
        }
        private val surfaces = WeakHashMap<View, Surface>()
        private val frames = AssistantWidgetFrames(includeHidden = true, update = ::syncTransform)
        fun unobserveFrame(view: View) = frames.remove(view)
        private var cardOwners: AssistantWidgetMaterialOwner? = null
        private val pageWriters = WeakHashMap<View, Surface>()
        private val originalPageEffects = WeakHashMap<View, RenderEffect>()
        private var writingBackdrop = false
        private val nativeSharedRadii = WeakHashMap<View, Pair<Int, Int>>()
        private var writingSharedRadii = false
        private val reported = mutableSetOf<Kind>()

        private fun surface(view: View, kind: Kind): Surface = surfaces.getOrPut(view) {
            observeAttach(view)
            Surface(kind, materialType.getInt(view), mode.invoke(view) as Int, backgroundMode.invoke(view) as Int).also { state ->
                val blends = getBlends.invoke(view) as? List<*>
                if (blends != null && blends.size <= 16 && blends.all { it is Point }) {
                    state.nativeBlends = blends.mapTo(ArrayList()) { Point(it as Point) }
                    state.visibleBlends = state.nativeBlends
                }
            }
        }

        private fun nativeTint(state: Surface): Int? {
            val t = state.nativeToken
            if (state.nativeType == MATERIAL_TYPE && t != null && (11..TINT_ALPHA).all { t[it] in 0f..1f }) {
                return AssistantLiveGlass.tint(t)
            }
            return state.nativeBlends?.lastOrNull { it.y == SRC_OVER }?.x
        }

        fun hasMamlMaterial(host: View): Boolean = surfaces.any { (view, state) ->
            state.kind == Kind.MAML && state.eligible && binding?.mamlOwner(view) === host
        }

        fun dragMaterial(host: View, source: View): AssistantDragMaterial? {
            val layer = if (host is AppWidgetHostView) host else {
                if (host !is ViewGroup || binding?.isMamlHost(host) != true) return null
                var match: View? = null
                for (i in 0 until host.childCount) {
                    val child = host.getChildAt(i)
                    val s = surfaces[child] ?: continue
                    if (s.kind != Kind.MAML || !s.eligible || s.mapping == null) continue
                    if (match != null) return null
                    match = child
                }
                match ?: return null
            }
            val state = surfaces[layer]?.takeIf { it.eligible && it.effect != null } ?: return null
            return AssistantDragMaterial.capture(layer, state.mapping?.shape ?: return null, source)
        }

        fun transitionTint(view: View): Int? {
            val state = surfaces[view]?.takeIf { it.eligible } ?: return null
            val settings = appearance?.takeIf { it.enabled } ?: return nativeTint(state)
            return AssistantLiveGlass.widgetTint(AssistantLiveGlass.isDark(view), settings.tintPercent)
        }

        private fun mapping(view: View, state: Surface): AssistantDragBackdrop? {
            val settings = appearance ?: return null
            if (!settings.enabled || !settings.liquid || !state.eligible || setBackdrop == null ||
                !view.isHardwareAccelerated || view.width <= 0 || view.height <= 0) return null
            val clip = if (state.kind == Kind.MAML && !view.clipToOutline) {
                binding?.liveMamlHost(view)?.takeIf { it.width == view.width && it.height == view.height &&
                    view.left == 0 && view.top == 0 } ?: return null
            } else view
            val geometry = (if (state.kind == Kind.PREVIEW) AssistantWidgetDrag.previewGeometry(view) else null)
                ?: AssistantDesktopWidgetEffect.geometry(clip) ?: return null
            val spec = settings.material(view)
            state.tint = spec.tint
            val previous = state.mapping
            if (previous != null && previous.shape == geometry && previous.spec == spec) return previous
            return AssistantDragBackdrop(view, spec, geometry)
        }

        private fun materialCard(view: View, state: Surface): AssistantWidgetMaterialOwner.Card? {
            val host = when (state.kind) {
                Kind.REMOTE -> view
                Kind.MAML -> binding?.mamlOwner(view) ?: return null
                Kind.PREVIEW -> return null
            }
            if (state.kind == Kind.MAML && host is ViewGroup) {
                // A single page filter cannot represent two distinct glass layers.
                for (index in 0 until host.childCount) {
                    val sibling = host.getChildAt(index)
                    if (sibling !== view && view.javaClass.isInstance(sibling)) return null
                }
            }
            return cardOwners?.cardFor(host)
        }

        private fun writeBackdrop(target: View, effect: RenderEffect?) {
            writingBackdrop = true
            try { setBackdrop?.invoke(target, effect) } finally { writingBackdrop = false }
        }

        private fun syncTransform(view: View) {
            val state = surfaces[view] ?: return
            if (state.writing || state.mutedForReplay) return
            val mapping = state.mapping ?: return
            val page = state.card?.backdropTarget()
            val target = page ?: view
            if (!target.isShown) return
            if (page != null && state.effect != null && pageWriters[page] !== state) {
                if (materialCard(view, state)?.backdropTarget() === page) refresh(view, state)
                return
            }
            val filter = mapping.resolve(view, target) ?: return
            if (state.effect == null) {
                refresh(view, state)
            } else if (filter !== state.effect) {
                val tracing = android.os.Trace.isEnabled()
                if (tracing) android.os.Trace.beginSection("LiquidTab.Assistant.WidgetTransform")
                try {
                    writeBackdrop(target, filter)
                    state.effect = filter
                } finally { if (tracing) android.os.Trace.endSection() }
            }
        }

        private fun releasePage(page: View, state: Surface) {
            if (pageWriters[page] !== state) return
            pageWriters.remove(page)
            writeBackdrop(page, originalPageEffects[page])
        }

        private fun applyFilter(view: View, state: Surface, page: View?, filter: RenderEffect?) {
            val previousPage = state.effectOwner?.get()
            val moved = previousPage !== page
            if (moved) {
                if (previousPage != null) releasePage(previousPage, state)
                state.effectOwner = page?.let(::WeakReference)
            }
            if (filter === state.effect && !moved &&
                (page == null || filter == null || pageWriters[page] === state)) return
            if (page != null && filter != null) {
                // Paint the glass beside the native page content, before HWUI isolates that
                // content for self blur or alpha. Both receive the same page transform.
                val takingOverLeaf = previousPage == null && state.effect != null
                val clearingNative = state.effect == null && state.nativeEffect != null
                if (takingOverLeaf || clearingNative) writeBackdrop(view, null)
                writeBackdrop(page, filter)
                pageWriters[page] = state
            } else {
                if (page != null) releasePage(page, state)
                writeBackdrop(view, filter ?: state.nativeEffect)
            }
            state.effect = filter
        }

        private fun updateReplay(state: Surface, next: View?) {
            val previous = state.replaySource?.get()
            if (previous === next) return
            state.replaySource = next?.let { java.lang.ref.WeakReference(it) }
            fun refreshSource(host: View) {
                for ((view, source) in surfaces.entries.toList()) {
                    if (view === host || (source.kind == Kind.MAML && binding?.mamlOwner(view) === host)) refresh(view, source)
                }
            }
            previous?.let(::refreshSource)
            next?.let(::refreshSource)
        }

        private fun refresh(view: View, state: Surface) {
            if (state.writing) return
            val candidate = if (state.eligible && usesLiquidBackdrops()) materialCard(view, state) else null
            // PresentDrawImageView calls page.draw(canvas) directly. That draws the children
            // but bypasses the page's own RenderNode backdrop. Only a child filter is replayed.
            val replay = candidate == null && state.kind != Kind.PREVIEW && state.eligible && surfaces.values.any {
                val host = it.replaySource?.get()
                host != null && (host === view || (state.kind == Kind.MAML && binding?.mamlOwner(view) === host))
            }
            val mapper = if (replay) null else mapping(view, state)
            state.card = if (mapper == null) null else candidate
            val page = state.card?.backdropTarget()
            val warm = state.card?.warmTarget?.get()
            val priorWarm = state.warmTarget?.get()
            if (priorWarm !== warm) {
                priorWarm?.let(AssistantHeaderLayerWarmup::release)
                warm?.let(AssistantHeaderLayerWarmup::retain)
                state.warmTarget = state.card?.warmTarget
            }
            if (state.mapping !== mapper) {
                state.mapping?.release()
                state.mapping = mapper
            }
            if (mapper == null) frames.remove(view) else frames.add(view)
            val filter = mapper?.resolve(view, page ?: view)
            val own = filter != null || replay
            state.writing = true
            try {
                applyFilter(view, state, page, filter)
                if (filter != null && reported.add(state.kind)) {
                    Log.i(TAG, "Desktop widget backdrop active: ${state.kind} size=${view.width}x${view.height} " +
                        "refraction=${appearance?.refraction} blurDp=${appearance?.blurDp} tint=${state.tint}")
                }
                state.mutedForReplay = replay
                val targetMode = if (own) 0 else state.nativeMode
                val targetType = if (own) 0 else state.nativeType
                // StackLoopView registers a second, independent backdrop on the widget itself.
                // It can be reapplied when page order changes or the edit grid gives the card back.
                val targetBackgroundMode = if (own) 0 else state.nativeBackgroundMode
                if (backgroundMode.invoke(view) != targetBackgroundMode) setBackgroundMode.invoke(view, targetBackgroundMode)
                if (mode.invoke(view) != targetMode) setMode.invoke(view, targetMode)
                if (materialType.getInt(view) != targetType) material.invoke(view, targetType)
                if (state.kind == Kind.PREVIEW && state.suppressingBloom != own) {
                    if (own || state.nativeBloom != null) setBloom?.invoke(view, if (own) noBloom else state.nativeBloom)
                    state.suppressingBloom = own
                }
                val tint = appearance?.takeIf { it.enabled && state.eligible }?.let {
                    AssistantLiveGlass.widgetTint(AssistantLiveGlass.isDark(view), it.tintPercent)
                }
                // Save native updates while the backdrop is active. Restore the exact material on release.
                val token = state.nativeToken
                if (!own && token != null) {
                    val target = if (tint == null) token else token.copyOf().also {
                        it[11] = Color.red(tint) / 255f
                        it[12] = it[11]
                        it[13] = it[11]
                        it[TINT_ALPHA] = Color.alpha(tint) / 255f
                    }
                    if (state.visibleToken?.contentEquals(target) != true) {
                        setToken.invoke(view, target)
                        state.visibleToken = target
                    }
                }
                val blends = when {
                    own -> null
                    tint == null -> state.nativeBlends
                    else -> state.nativeBlends?.mapTo(ArrayList()) { point ->
                        Point(if (point.y == SRC_OVER) tint else point.x, point.y)
                    }
                }
                if (blends != state.visibleBlends) {
                    setBlends.invoke(view, blends)
                    state.visibleBlends = blends
                }
                if (state.kind == Kind.PREVIEW) {
                    updateReplay(state, if (filter != null) AssistantWidgetDrag.replayedHost(view) else null)
                }
            } finally { state.writing = false }
        }

        fun applyRemote(view: AppWidgetHostView, ownedBackdrop: Boolean): Boolean {
            if (!inOverlay(view)) return false
            val state = surface(view, Kind.REMOTE)
            state.eligible = ownedBackdrop && state.nativeMode == BACKDROP_MODE &&
                (view.background == null || view.background === observed[view]?.fallbackBackground) && view.clipToOutline
            refresh(view, state)
            return state.eligible && (state.ownsMaterial || nativeTint(state) != null)
        }

        fun applyPreview(view: View) {
            val state = surfaces[view] ?: if (AssistantWidgetDrag.isMaterialPreview(view))
                surface(view, Kind.PREVIEW) else return
            state.eligible = AssistantWidgetDrag.isMaterialPreview(view) &&
                (AssistantWidgetDrag.inheritsMaterial(view) || state.nativeMode == BACKDROP_MODE || AssistantWidgetDrag.isEditorReplay(view))
            refresh(view, state)
        }

        fun applyLayer(view: View) {
            val state = surfaces[view]?.takeIf { it.kind == Kind.MAML } ?: return
            val previous = state.eligible
            state.eligible = binding?.liveMamlHost(view) != null && state.nativeMode == BACKDROP_MODE &&
                state.nativeType == MATERIAL_TYPE && state.nativeToken != null
            refresh(view, state)
            if (previous != state.eligible) binding?.mamlOwner(view)?.let(::scheduleApply)
        }

        fun detach(view: View) {
            val state = surfaces[view] ?: return
            state.eligible = false
            refresh(view, state)
        }

        // Both container textures remain live. The widget shader performs the single desktop blur.
        private fun sharedRadii(view: View, native: Pair<Int, Int>): Pair<Int, Int> =
            if (setBackdrop != null && usesLiquidBackdrops() && native.second > 0 &&
                backgroundMode.invoke(view) == BACKDROP_MODE) (1 to 1) else native

        fun refreshContainers() {
            writingSharedRadii = true
            try {
                for ((view, native) in nativeSharedRadii) {
                    if (!inOverlay(view)) continue
                    val pair = sharedRadii(view, native)
                    setBlur.invoke(view, pair.first, pair.second)
                }
            } finally { writingSharedRadii = false }
        }

        fun install(binding: WidgetBinding, loader: ClassLoader) {
            cardOwners = runCatching { AssistantWidgetMaterialOwner(loader) }
                .onFailure { Log.w(TAG, "Widget card material owner unavailable", it) }.getOrNull()
            runCatching { cardOwners?.observeEditorLayout() }
                .onFailure { Log.w(TAG, "Stack editor frame contract unavailable", it) }
            runCatching { AssistantStackEditorDrawing.install(loader) { page -> pageWriters.containsKey(page) } }
                .onFailure { Log.w(TAG, "Stack editor drawing contract unavailable", it) }
            runCatching {
                cardOwners?.observeStackOrder { host ->
                    if (observed.containsKey(host)) scheduleApply(host)
                    if (binding.isMamlHost(host) && host is ViewGroup) {
                        for (i in 0 until host.childCount) {
                            val layerView = host.getChildAt(i)
                            if (surfaces.containsKey(layerView)) scheduleApply(layerView)
                        }
                    }
                }
            }.onFailure { Log.w(TAG, "Stack order callback unavailable", it) }
            val layer = runCatching {
                Class.forName("com.miui.maml.elements.LayerScreenElement\$LayerView", false, loader)
                    .asSubclass(View::class.java)
            }.getOrNull()
            fun scoped(view: View): Surface? {
                val current = surfaces[view]
                if (current?.writing == true) return null
                if (current?.ownsMaterial == true && !view.isAttachedToWindow) return current
                val kind = when {
                    binding.remote.isInstance(view) && inOverlay(view) -> Kind.REMOTE
                    layer?.isInstance(view) == true && binding.mamlOwner(view) != null -> Kind.MAML
                    AssistantWidgetDrag.isPreviewOwner(view) -> Kind.PREVIEW
                    else -> return null
                }
                return current ?: surface(view, kind)
            }
            fun onWrite(method: Method, change: (Surface, XC_MethodHook.MethodHookParam) -> Unit) {
                XposedBridge.hookMethod(method, object : XC_MethodHook() {
                    override fun beforeHookedMethod(p: MethodHookParam) {
                        if (!onMain()) return
                        val view = p.thisObject as View
                        val state = scoped(view) ?: return
                        change(state, p)
                        scheduleApply(view)
                    }
                })
            }
            onWrite(material) { s, p ->
                s.nativeType = p.args[0] as Int
                if (s.ownsMaterial) p.args[0] = 0
            }
            onWrite(setMode) { s, p ->
                s.nativeMode = p.args[0] as Int
                if (s.ownsMaterial) p.args[0] = 0
            }
            onWrite(setBackgroundMode) { s, p ->
                s.nativeBackgroundMode = p.args[0] as Int
                if (s.ownsMaterial) p.args[0] = 0
            }
            onWrite(setToken) { s, p ->
                val raw = p.args[0] as? FloatArray
                val token = raw?.takeIf { t -> t.size == TOKEN_SIZE && t.all(Float::isFinite) && t.any { it != 0f } }
                if (token == null || s.nativeToken?.contentEquals(token) != true) s.nativeToken = token?.copyOf()
                s.visibleToken = s.nativeToken
            }
            onWrite(setBlends) { s, p ->
                val raw = p.args[0] as? List<*>
                if (raw != null && (raw.size > 16 || raw.any { it !is Point })) return@onWrite
                s.nativeBlends = raw?.mapTo(ArrayList()) { Point(it as Point) }
                s.visibleBlends = if (s.ownsMaterial) null else s.nativeBlends
                if (s.ownsMaterial) p.args[0] = null
            }
            setBackdrop?.let { method -> XposedBridge.hookMethod(method, object : XC_MethodHook() {
                override fun beforeHookedMethod(p: MethodHookParam) {
                    if (!onMain() || writingBackdrop) return
                    val view = p.thisObject as View
                    val native = p.args[0] as? RenderEffect
                    if (cardOwners?.isCard(view) == true) {
                        if (native == null) originalPageEffects.remove(view) else originalPageEffects[view] = native
                        pageWriters[view]?.effect?.let { p.args[0] = it }
                        return
                    }
                    val s = scoped(view) ?: return
                    s.nativeEffect = native
                    if (s.effect != null) p.args[0] = if (s.effectOwner?.get() == null) s.effect else null
                    scheduleApply(view)
                }
            }) }
            setBloom?.let { method ->
                XposedBridge.hookMethod(method, object : XC_MethodHook() {
                    override fun beforeHookedMethod(p: MethodHookParam) {
                        if (!onMain()) return
                        val view = p.thisObject as View
                        if (!AssistantWidgetDrag.isPreviewOwner(view)) return
                        val state = surface(view, Kind.PREVIEW)
                        if (state.writing) return
                        val value = p.args[0] as? FloatArray ?: return
                        if (value.size != noBloom.size) return
                        state.nativeBloom = value.copyOf()
                        if (state.suppressingBloom) p.args[0] = noBloom
                    }
                })
            }
            XposedBridge.hookMethod(setBlur, object : XC_MethodHook() {
                override fun beforeHookedMethod(p: MethodHookParam) {
                    if (!onMain() || writingSharedRadii) return
                    val view = p.thisObject as View
                    if (!binding.isBackdropInputContainer(view) || !inOverlay(view)) return
                    val native = (p.args[0] as Int) to (p.args[1] as Int)
                    nativeSharedRadii[view] = native
                    val pair = sharedRadii(view, native)
                    p.args[0] = pair.first
                    p.args[1] = pair.second
                }
            })
        }
    }
}
