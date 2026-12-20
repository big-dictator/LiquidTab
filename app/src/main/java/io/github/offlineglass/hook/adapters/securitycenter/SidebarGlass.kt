package io.github.offlineglass.hook.adapters.securitycenter

import io.github.offlineglass.BuildConfig
import android.content.Context
import android.app.Application
import android.database.ContentObserver
import android.graphics.Point
import android.graphics.drawable.ColorDrawable
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.RelativeLayout
import io.github.offlineglass.config.ConfigContract
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import io.github.offlineglass.hook.adapters.personalassistant.AssistantDesktopWidgetEffect
import io.github.offlineglass.hook.adapters.personalassistant.AssistantLiveGlass
import java.lang.reflect.Method
import java.lang.ref.WeakReference
import kotlin.math.roundToInt
import java.util.WeakHashMap

/** Write material uniforms on the same RenderNode that owns the live PassBlur texture. */
internal object SidebarGlass {
    private const val TAG = "LiquidTabSidebar"
    private val main = Handler(Looper.getMainLooper())
    private val panels = WeakHashMap<RelativeLayout, Unit>()
    private val pending = WeakHashMap<RelativeLayout, androidx.core.view.OneShotPreDrawListener>()
    private val active = WeakHashMap<ViewGroup, Surface>()
    private val originalTokens = WeakHashMap<ViewGroup, FloatArray>()
    private lateinit var getter: Method
    private lateinit var appsGetter: Method
    private var boxGetter: Method? = null
    private var previewGetter: Method? = null
    private val previews = WeakHashMap<ViewGroup, Unit>()
    private val videoHosts = WeakHashMap<RelativeLayout, WeakReference<ViewGroup>>()
    private val transitionPlates = WeakHashMap<RelativeLayout, SidebarTransitionPlate>()
    private var sampling: SidebarBackdropScale? = null
    private lateinit var dockType: Class<*>
    private lateinit var appsType: Class<*>
    private var io: Handler? = null
    private lateinit var api: Api
    private var appearance: SidebarMaterial.Appearance? = null
    private var settingsLoaded = false
    private var observer: ContentObserver? = null
    private var refreshSettings: (() -> Unit)? = null
    private var writing = false
    private var boundLoader: ClassLoader? = null
    private val events = HashSet<String>()
    private var processContext: Context? = null
    fun installAtAttach() {
        val attach = Application::class.java.getDeclaredMethod("attach", Context::class.java)
        XposedBridge.hookMethod(attach, object : XC_MethodHook() {
            override fun afterHookedMethod(p: MethodHookParam) {
                val context = p.args[0] as? Context ?: return
                if (p.hasThrowable() || context.packageName != SECURITY_PACKAGE) return
                processContext = context
                observe(context)
                runCatching { install(context.classLoader) }.onFailure { note("bind-error", it.toString()) }
                note("attach", "bound=${boundLoader != null}")
            }
        })
    }

    private fun note(event: String, detail: String) {
        if (!BuildConfig.DEBUG || event in events) return
        val context = processContext ?: return
        val worker = io ?: return
        events.add(event)
        worker.post { runCatching {
            context.getExternalFilesDir(null)?.resolve("liquidtab-sidebar-trace.txt")
                ?.appendText("pid=${android.os.Process.myPid()} $event $detail\n")
        } }
    }
    private val reported = mutableSetOf<String>()
    private val hostLifetime = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) = Unit
        override fun onViewDetachedFromWindow(v: View) { release(v as ViewGroup) }
    }

    private class Api {
        val view = View::class.java
        val int = Int::class.javaPrimitiveType!!
        val radius = view.getMethod("getMiBackgroundBlurRadius")
        val setRadius = view.getMethod("setMiBackgroundBlurRadius", int)
        val type = view.getDeclaredField("mMaterialType").apply { require(type == int); isAccessible = true }
        val setType = view.getMethod("setMiViewMaterialType", int)
        val colors = view.getMethod("getMiBackgroundBlendColors")
        val setColors = view.getMethod("setMiBackgroundBlendColors", ArrayList::class.java)
        val pass = view.getMethod("getPassWindowBlurEnabled")
        val mode = view.getMethod("getMiBackgroundBlurMode")
        val setGlass = view.getMethod("setMiGlass", FloatArray::class.java)
        val setGlassBlur = view.getMethod("setMiGlassBlurRadius", int, int)
        val small = view.getDeclaredField("mGlassSmallRadius").apply { require(type == int); isAccessible = true }
        val big = view.getDeclaredField("mGlassBigRadius").apply { require(type == int); isAccessible = true }
    }

    private class Surface(var type: Int, var radius: Int, var colors: ArrayList<*>,
                          var small: Int, var big: Int, var spec: AssistantDesktopWidgetEffect.Spec,
                          var density: Float, var rangeDp: Float, val role: String) {
        val blurPx: Int get() = (spec.blurDp * density).roundToInt().coerceAtLeast(0)
        var edge: SidebarEdge? = null
        var lens: SidebarGlasmio? = null
        var appliedToken: FloatArray? = null
        var previewBackground: ColorDrawable? = null
        var layout: DockLayout? = null
    }

    private class DockLayout(private val params: RelativeLayout.LayoutParams, private var direction: Int) {
        private var width = params.width
        private var height = params.height
        private var left = params.leftMargin
        private var right = params.rightMargin
        private var top = params.topMargin
        private var bottom = params.bottomMargin
        private var align = params.alignWithParent
        private val rules = params.rules.clone()

        fun refresh(next: RelativeLayout.LayoutParams, layoutDirection: Int): Boolean {
            if (params !== next) return false
            direction = layoutDirection
            width = next.width
            height = next.height
            left = next.leftMargin
            right = next.rightMargin
            top = next.topMargin
            bottom = next.bottomMargin
            align = next.alignWithParent
            next.rules.copyInto(rules)
            return true
        }

        fun matches(view: View, next: RelativeLayout.LayoutParams): Boolean =
            next === params && view.layoutParams === params && view.layoutDirection == direction &&
                next.width == width && next.height == height && next.leftMargin == left &&
                next.rightMargin == right && next.topMargin == top && next.bottomMargin == bottom &&
                next.alignWithParent == align && next.rules.contentEquals(rules)
    }

    fun install(loader: ClassLoader) {
        if (boundLoader === loader) return
        if (!AssistantLiveGlass.supported) return
        val panel = Class.forName("com.miui.gamebooster.windowmanager.newbox.TurboLayout", false, loader)
        require(RelativeLayout::class.java.isAssignableFrom(panel))
        getter = panel.declaredMethods.single {
            it.name == "getDockLayout" && it.parameterCount == 0 && FrameLayout::class.java.isAssignableFrom(it.returnType)
        }
        appsGetter = panel.declaredMethods.single {
            it.name == "getAppsLayout" && it.parameterCount == 0 && LinearLayout::class.java.isAssignableFrom(it.returnType)
        }
        appsType = appsGetter.returnType
        previewGetter = panel.declaredMethods.singleOrNull {
            it.name == "getAbstractDockLayout" && it.parameterCount == 0 && it.returnType == View::class.java
        }
        dockType = getter.returnType
        boxGetter = panel.declaredMethods.singleOrNull {
            it.name == "getBoxView" && it.parameterCount == 0 && it.returnType == View::class.java
        }
        sampling = runCatching { SidebarBackdropScale() }
            .onFailure { note("source-api", it.toString()); Log.w(TAG, "Pass texture scale unavailable", it) }.getOrNull()
        api = Api()
        skipDuplicateDockLayouts(panel)
        track(api.setType) { _, state, args ->
            state.type = args[0] as Int
            args[0] = AssistantLiveGlass.MATERIAL_TYPE
        }
        track(api.setRadius) { _, state, args -> state.radius = args[0] as Int; args[0] = 0 }
        track(api.setColors) { host, state, args ->
            state.colors = ArrayList(args[0] as? List<*> ?: emptyList<Any>())
            args[0] = emptyColors
            if (state.role == "video" && state.spec.tint != videoTint(state.colors)) {
                host.post { if (active[host] === state) updateSurface(host, state.role) }
            }
        }
        track(api.setGlassBlur) { _, state, args ->
            state.small = args[0] as Int
            state.big = args[1] as Int
            args[0] = state.blurPx
            args[1] = state.blurPx
        }
        XposedBridge.hookMethod(api.setGlass, object : XC_MethodHook() {
            override fun beforeHookedMethod(p: MethodHookParam) {
                if (writing || !isSurface(p.thisObject) || Looper.myLooper() != main.looper) return
                val dock = p.thisObject as ViewGroup
                val token = p.args[0] as? FloatArray ?: return
                if (token.size != AssistantLiveGlass.TOKEN_SIZE || token.any { !it.isFinite() }) {
                    release(dock)
                    originalTokens.remove(dock)
                    return
                }
                val same = originalTokens[dock]?.contentEquals(token) == true
                if (!same) originalTokens[dock] = token.clone()
                active[dock]?.let {
                    val previous = it.appliedToken
                    val configured = if (same && previous != null) previous else
                        SidebarMaterial.token(it.spec, it.density, it.rangeDp, token)
                    if (previous?.contentEquals(configured) == true) {
                        p.result = null
                        return
                    }
                    it.appliedToken = configured
                    p.args[0] = configured
                }
            }
            override fun afterHookedMethod(p: MethodHookParam) = onNativeSurfaceChanged(p)
        })
        for (method in listOf(api.view.getMethod("setMiViewBlurMode", api.int),
            api.view.getMethod("setPassWindowBlurEnabled", java.lang.Boolean.TYPE),
            api.view.getMethod("onVisibilityAggregated", java.lang.Boolean.TYPE))) {
            XposedBridge.hookMethod(method, object : XC_MethodHook() {
                override fun afterHookedMethod(p: MethodHookParam) = onNativeSurfaceChanged(p)
            })
        }

        XposedBridge.hookMethod(View::class.java.getMethod("setOutlineProvider", ViewOutlineProvider::class.java),
            object : XC_MethodHook() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    val host = p.thisObject as? ViewGroup ?: return
                    if (p.hasThrowable() || Looper.myLooper() != main.looper) return
                    if (!isSurface(host)) {
                        val parent = host.parent as? RelativeLayout ?: return
                        if (parent !in panels || !matches(parent) || !isPreview(host, parent)) return
                        previews[host] = Unit
                    }
                    active[host]?.let { it.edge?.outlineChanged(host); return }
                    val owner = host.parent as? RelativeLayout ?: return
                    if (panels.containsKey(owner)) scheduleUpdate(owner)
                }
            })
        XposedBridge.hookAllConstructors(panel, object : XC_MethodHook() {
            override fun afterHookedMethod(p: MethodHookParam) {
                if (p.hasThrowable() || Looper.myLooper() != main.looper) return
                val owner = p.thisObject as RelativeLayout
                if (panels.put(owner, Unit) != null) return
                owner.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> scheduleUpdate(owner) }
                owner.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                    override fun onViewAttachedToWindow(v: View) {
                        if (!matches(owner)) return
                        processContext = owner.context.applicationContext
                        observe(owner.context.applicationContext)
                        note("panel", "attached")
                        scheduleUpdate(owner)
                    }
                    override fun onViewDetachedFromWindow(v: View) {
                        pending.remove(owner)?.removeListener()
                        transitionPlates.remove(owner)?.close()
                        videoHosts.remove(owner)?.get()?.let(::release)
                        (getter.invoke(owner) as? ViewGroup)?.let(::release)
                        (appsGetter.invoke(owner) as? ViewGroup)?.let(::release)
                        (previewGetter?.invoke(owner) as? ViewGroup)?.let(::release)
                    }
                })
            }
        })
        boundLoader = loader
        Log.i(TAG, "Sidebar panel and material interfaces bound")
    }

    private fun scheduleUpdate(panel: RelativeLayout) {
        if (!panel.isAttachedToWindow || panel in pending) return
        pending[panel] = androidx.core.view.OneShotPreDrawListener.add(panel) {
            pending.remove(panel)
            update(panel)
        }
    }

    private fun skipDuplicateDockLayouts(panelType: Class<*>) {
        // View.setLayoutParams also notifies its parent. Leave custom policy intact.
        val overrides = generateSequence(panelType) { it.superclass }
            .takeWhile { it != ViewGroup::class.java }
            .any { type -> type.declaredMethods.any { it.name == "onSetLayoutParams" } }
        if (overrides) return
        XposedBridge.hookMethod(api.view.getMethod("setLayoutParams", ViewGroup.LayoutParams::class.java),
            object : XC_MethodHook() {
                private fun layoutState(p: MethodHookParam): Surface? {
                    val host = p.thisObject as? ViewGroup ?: return null
                    if (Looper.myLooper() !== main.looper || !panelType.isInstance(host.parent)) return null
                    val state = active[host] ?: return null
                    return state.takeIf { it.role == "shortcuts" || it.role == "preview" }
                }

                override fun beforeHookedMethod(p: MethodHookParam) {
                    val state = layoutState(p) ?: return
                    val host = p.thisObject as View
                    val params = p.args[0] as? RelativeLayout.LayoutParams ?: return
                    if (params.isMarginRelative || params.javaClass != RelativeLayout.LayoutParams::class.java ||
                        (host.scaleX == 1f && host.scaleY == 1f && host.alpha == 1f)) return
                    // The spring submits integer heights and margins on every animation tick.
                    // Identical submissions only invalidate layout again.
                    if (state.layout?.matches(host, params) == true) p.result = null
                }

                override fun afterHookedMethod(p: MethodHookParam) {
                    if (p.hasThrowable()) return
                    val state = layoutState(p) ?: return
                    val host = p.thisObject as View
                    val params = host.layoutParams as? RelativeLayout.LayoutParams ?: return
                    if (params.isMarginRelative || params.javaClass != RelativeLayout.LayoutParams::class.java) {
                        state.layout = null
                    } else if (state.layout?.refresh(params, host.layoutDirection) != true) {
                        state.layout = DockLayout(params, host.layoutDirection)
                    }
                }
            })
    }

    private fun onNativeSurfaceChanged(p: XC_MethodHook.MethodHookParam) {
        if (writing || p.hasThrowable() || Looper.myLooper() !== main.looper) return
        val host = p.thisObject as? ViewGroup ?: return
        if (!host.isAttachedToWindow || active.containsKey(host)) return
        val parent = host.parent as? ViewGroup ?: return
        val owner = when {
            host is RelativeLayout && panels.containsKey(host) -> host
            parent is RelativeLayout && panels.containsKey(parent) -> parent
            host is FrameLayout && parent is FrameLayout -> (parent.parent as? RelativeLayout)?.takeIf { panels.containsKey(it) }
            else -> null
        } ?: return
        scheduleUpdate(owner)
    }

    private fun isSurface(value: Any?) = dockType.isInstance(value) || appsType.isInstance(value) ||
        (value is ViewGroup && (value in previews || value in active))

    private fun isPreview(host: ViewGroup, panel: RelativeLayout): Boolean =
        host.parent === panel && host.childCount == 3 && previewGetter?.invoke(panel) === host &&
            named(host.getChildAt(0), "abstract_dock_view_1") && named(host.getChildAt(1), "abstract_dock_view_2") &&
            named(host.getChildAt(2), "abstract_dock_view_3")

    private val emptyColors = ArrayList<Point>()
    private fun track(method: Method, replace: (ViewGroup, Surface, Array<Any?>) -> Unit) {
        XposedBridge.hookMethod(method, object : XC_MethodHook() {
            override fun beforeHookedMethod(p: MethodHookParam) {
                if (writing || !isSurface(p.thisObject) || Looper.myLooper() != main.looper) return
                val host = p.thisObject as ViewGroup
                val state = active[host] ?: return
                replace(host, state, p.args)
            }
        })
    }

    private fun named(view: View, name: String): Boolean = view.id != View.NO_ID &&
        runCatching { view.resources.getResourceEntryName(view.id) == name }.getOrDefault(false)

    private fun matches(panel: RelativeLayout): Boolean {
        val container = panel.parent as? FrameLayout ?: return false
        return named(panel, "sidebar_panel") && named(container, "sidebar_panel_container")
    }

    private fun observe(context: Context) {
        if (observer != null && settingsLoaded) return
        if (refreshSettings == null) {
            val worker = Handler(HandlerThread("LiquidTab-SidebarSettings").apply { start() }.looper)
            io = worker
            val read = Runnable {
                val config = runCatching {
                    val b = context.contentResolver.call(ConfigContract.URI, ConfigContract.METHOD_GET,
                        SECURITY_PACKAGE, null) ?: return@Runnable
                    if (b.getString(ConfigContract.KEY_PACKAGE) != SECURITY_PACKAGE ||
                        !b.containsKey(ConfigContract.KEY_REVISION)) return@Runnable
                    SidebarMaterial.appearance(GlassConfig.fromBundle(b))
                }.getOrElse { Log.w(TAG, "Sidebar settings unavailable", it); return@Runnable }
                main.post {
                    settingsLoaded = true
                    note("settings", "mode=${config?.mode ?: "NATIVE"}")
                    if (config != appearance) {
                        val changed = config?.mode != appearance?.mode
                        appearance = config
                        // Do not leave a shared transition plate or a hidden apps
                        // panel using the previous recipe between attach events.
                        if (changed) active.keys.toList().forEach(::release)
                        panels.keys.toList().filter { it.isAttachedToWindow }.forEach(::update)
                    }
                }
            }
            val reload: () -> Unit = { worker.removeCallbacks(read); worker.post(read) }
            val listener = object : ContentObserver(null) {
                override fun onChange(selfChange: Boolean) = reload()
            }
            // Some ROMs deny observers to overlays. A fresh attach can still load a snapshot.
            observer = runCatching {
                context.contentResolver.registerContentObserver(ConfigContract.URI, false, listener)
                listener
            }.onFailure { Log.w(TAG, "Settings observer unavailable", it) }.getOrNull()
            refreshSettings = reload
        }
        refreshSettings?.invoke()
    }

    private fun update(panel: RelativeLayout) {
        if (appearance == null || !panel.isAttachedToWindow || !matches(panel)) return
        val shortcuts = (getter.invoke(panel) as? FrameLayout)?.takeIf { it.parent === panel }
        shortcuts?.let { updateSurface(it, "shortcuts") }
        val preview = previewGetter?.invoke(panel) as? ViewGroup
        if (preview != null && isPreview(preview, panel)) {
            previews[preview] = Unit
            updateSurface(preview, "preview")
            if (shortcuts != null && active[shortcuts]?.spec?.glasmio == false && preview in active) {
                bindTransitionPlate(panel, shortcuts, preview)
            }
        }
        val box = boxGetter?.invoke(panel) as? FrameLayout
        val previous = videoHosts[panel]?.get()
        if (previous != null && (box == null || box.parent !== panel || previous.parent !== box)) {
            videoHosts.remove(panel)
            release(previous)
        }
        if (box != null && box.parent === panel && named(box, "root")) {
            val video = previous?.takeIf { it.parent === box } ?: videoContent(box)
            if (video != null) {
                if (video !== previous) videoHosts[panel] = WeakReference(video)
                updateSurface(video, "video")
            }
        }
        val apps = appsGetter.invoke(panel) as? LinearLayout ?: return
        if (apps.parent !== panel || apps.childCount != 1) return
        val content = apps.getChildAt(0) as? LinearLayout ?: return
        if (named(content, "root_view") && content.left == 0 && content.top == 0 &&
            apps.width == content.width && apps.height == content.height) updateSurface(apps, "apps")
    }

    private fun bindTransitionPlate(panel: RelativeLayout, dock: ViewGroup, preview: ViewGroup) {
        if (panel in transitionPlates) return
        val parent = panel.parent as? FrameLayout ?: return
        val sampler = sampling ?: return
        var token: FloatArray? = null
        var blur = -1
        val plate = SidebarTransitionPlate(parent, panel, dock, preview, sampler, prepare = { view ->
            val surface = active[dock]
            val other = active[preview]
            val current = surface?.appliedToken
            if (surface == null || other == null || current == null ||
                !current.contentEquals(other.appliedToken) || surface.blurPx != other.blurPx) {
                false
            } else if (token === current && blur == surface.blurPx) {
                true
            } else {
                runCatching {
                    if (token == null) api.setType.invoke(view, AssistantLiveGlass.MATERIAL_TYPE)
                    if (blur != surface.blurPx) api.setGlassBlur.invoke(view, surface.blurPx, surface.blurPx)
                    if (token !== current) api.setGlass.invoke(view, current)
                    token = current
                    blur = surface.blurPx
                    true
                }.getOrElse { note("transition-error", it.toString()); false }
            }
        }, onShared = { note("transition-material", "shared glass for coincident dock and preview") })
        if (plate.attach()) transitionPlates[panel] = plate
    }

    private fun videoContent(box: FrameLayout): FrameLayout? {
        val content = (0 until box.childCount).map { box.getChildAt(it) }.filterIsInstance<FrameLayout>()
            .singleOrNull { named(it, "main_content") } ?: return null
        return content.takeIf {
            (0 until it.childCount).count { i ->
                val child = content.getChildAt(i)
                child is ListView && named(child, "lv_main_container")
            } == 1
        }
    }

    // The toolbox's native SRC_OVER blend is its base coat. Its drawable, if present,
    // is already drawn by the host. Never add a second copy of the shared widget tint.
    private fun videoTint(colors: List<*>): Int {
        for (blend in colors) if (blend is Point && blend.y == 3) return blend.x
        return android.graphics.Color.TRANSPARENT
    }

    private fun updateSurface(dock: ViewGroup, role: String) {
        try {
            val settings = appearance
            val old = active[dock]
            if (BuildConfig.DEBUG && "eligible-$role" !in events) note("eligible-$role",
                "hardware=${dock.isHardwareAccelerated} clip=${dock.clipToOutline} pass=${api.pass.invoke(dock)} mode=${api.mode.invoke(dock)} sampling=${sampling != null}")
            if (settings == null || !dock.isHardwareAccelerated) {
                release(dock)
                return
            }
            val preview = role == "preview"
            if (!dock.clipToOutline) return
            val density = dock.resources.displayMetrics.density
            val colors = old?.colors ?: ArrayList(api.colors.invoke(dock) as? List<*> ?: emptyList<Any>())
            val spec = settings.material(dock, if (role == "video") videoTint(colors) else null)
            if (old?.spec == spec && old.density == density && old.rangeDp == settings.rangeDp) {
                return
            }
            val type = api.type.getInt(dock)
            val source = originalTokens[dock]
            // A glass host must provide a recoverable native token. A legacy blur
            // host can use the same verified 42-float ABI and return to type zero.
            if (old == null && type != 0 && (type != AssistantLiveGlass.MATERIAL_TYPE || source == null)) {
                note("native-$role", "type=$type token=${source != null}")
                return
            }
            val state = old ?: Surface(type, api.radius.invoke(dock) as Int,
                colors, api.small.getInt(dock), api.big.getInt(dock), spec, density, settings.rangeDp, role)
            val previousBlur = old?.blurPx
            state.spec = spec
            state.density = density
            state.rangeDp = settings.rangeDp
            if (old == null) {
                val panel = (dock.parent as? RelativeLayout)?.takeIf { it in panels }
                    ?: ((dock.parent as? View)?.parent as? RelativeLayout)?.takeIf { it in panels } ?: return
                val sampler = sampling ?: return
                sampler.attach(dock, panel)
                if (!sampler.owns(dock)) { note("source-$role", "native source unavailable"); return }
            }
            active[dock] = state
            writing = true
            try {
                val materialType = AssistantLiveGlass.MATERIAL_TYPE
                if (old == null) {
                    api.setRadius.invoke(dock, 0)
                    api.setColors.invoke(dock, emptyColors)
                    api.setType.invoke(dock, materialType)
                }
                val blur = state.blurPx
                if (previousBlur != blur) api.setGlassBlur.invoke(dock, blur, blur)
                val token = SidebarMaterial.token(spec, density, state.rangeDp, source)
                if (state.appliedToken?.contentEquals(token) != true) {
                    api.setGlass.invoke(dock, token)
                    state.appliedToken = token
                }
                check(api.type.getInt(dock) == materialType &&
                    api.small.getInt(dock) == state.blurPx && api.big.getInt(dock) == state.blurPx)
            } finally { writing = false }
            if (old == null) {
                dock.addOnAttachStateChangeListener(hostLifetime)
                if (preview) {
                    state.previewBackground = dock.background as? ColorDrawable
                    if (state.previewBackground != null) dock.background = null
                }
            }
            state.lens?.close()
            state.lens = null
            if (spec.glasmio) {
                removeEdge(dock, state)
                val lens = SidebarGlasmio(dock, spec) { error ->
                    note("glasmio-error-$role", (error.cause ?: error).toString())
                    if (active[dock] === state) release(dock)
                }
                state.lens = lens
                lens.attach()
            } else if (spec.edgesEnabled) {
                val edge = state.edge ?: SidebarEdge().also {
                    state.edge = it
                    dock.overlay.add(it)
                    dock.addOnLayoutChangeListener(it)
                }
                edge.update(dock, spec.highlight.coerceIn(0f, 2f))
            } else removeEdge(dock, state)
            if (BuildConfig.DEBUG || reported.add(role)) {
                val receipt = "pid=${android.os.Process.myPid()} role=$role mode=${settings.mode} backend=pass-glass type=1 " +
                    "blurPx=${state.blurPx} rangeDp=${state.rangeDp} refraction=${spec.refraction} tint=${spec.tint} " +
                    "widgetEdge=${state.edge != null}"
                Log.i(TAG, receipt)
                note("material-$role", receipt)
                val context = dock.context.applicationContext
                if (BuildConfig.DEBUG) dock.postDelayed({
                    if (active[dock] === state) {
                        val details = sampling?.describe(dock).orEmpty()
                        val message = "$receipt $details rim=${state.edge?.bounds?.toShortString()} glasmioReady=${state.lens?.ready}"
                        io?.post {
                            runCatching { context.getExternalFilesDir(null)?.resolve("liquidtab-sidebar-$role.txt")?.writeText(message) }
                        }
                    }
                }, 400L)
            }
        } catch (error: Exception) {
            note("error-$role", (error.cause ?: error).toString())
            runCatching { release(dock) }
            Log.w(TAG, "Could not apply pass-through glass", error)
        }
    }

    private fun removeEdge(dock: ViewGroup, state: Surface) {
        state.edge?.let {
            it.cancelUpdate()
            dock.removeOnLayoutChangeListener(it)
            dock.overlay.remove(it)
            state.edge = null
        }
    }

    private fun release(dock: ViewGroup) {
        val state = active.remove(dock) ?: return
        if (state.role == "shortcuts" || state.role == "preview") {
            (dock.parent as? RelativeLayout)?.let { transitionPlates.remove(it)?.close() }
        }
        dock.removeOnAttachStateChangeListener(hostLifetime)
        state.lens?.close()
        state.lens = null
        removeEdge(dock, state)
        sampling?.detach(dock)
        if (dock.background == null) state.previewBackground?.let { dock.background = it }
        writing = true
        try {
            originalTokens[dock]?.let { api.setGlass.invoke(dock, it) }
            api.setGlassBlur.invoke(dock, state.small, state.big)
            api.setRadius.invoke(dock, state.radius)
            api.setColors.invoke(dock, state.colors)
            api.setType.invoke(dock, state.type)
        } finally { writing = false }
    }
}
