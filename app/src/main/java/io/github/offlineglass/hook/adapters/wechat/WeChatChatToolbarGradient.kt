package io.github.offlineglass.hook.adapters.wechat

import android.graphics.Color
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import io.github.offlineglass.hook.compat.XposedHelpers
import io.github.offlineglass.hook.HookConfigReader
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/** Reconstruct the launcher header above the four main tabs. */
internal object WeChatChatToolbarGradient {
    private val states = WeakHashMap<ViewGroup, State>()
    private val containers = WeakHashMap<View, State>()
    private val layers = WeakHashMap<View, State>()
    private val primaryColors = WeakHashMap<View, Int>()
    private val clippingOwners = WeakHashMap<ViewGroup, State>()
    private val lastWindowBind = WeakHashMap<View, Long>()
    private var applying = false
    private var bindingTypes: Pair<Class<*>, Class<*>>? = null

    fun bindWindow(window: View) {
        val types = bindingTypes ?: return
        val now = android.os.SystemClock.uptimeMillis()
        if (now - (lastWindowBind[window] ?: 0L) < 400L) return
        lastWindowBind[window] = now
        val queue = ArrayDeque<View>()
        queue += window
        var visited = 0
        while (queue.isNotEmpty() && visited++ < 384) {
            val view = queue.removeFirst()
            if (types.first.isInstance(view)) {
                val parent = view.parent as? ViewGroup ?: continue
                refresh(parent, types.first, types.second)
            }
            if (view is android.widget.AbsListView) continue
            if (view is ViewGroup) for (i in 0 until view.childCount) queue += view.getChildAt(i)
        }
    }

    private class State(root: ViewGroup, container: ViewGroup, toolbar: ViewGroup, pager: View) {
        val root = WeakReference(root)
        val container = WeakReference(container)
        val toolbar = WeakReference(toolbar)
        val pager = WeakReference(pager)
        val actions = (container as? FrameLayout)?.let { WeChatTopActions(it, toolbar, pager) }
        val title = WeChatLauncherTitleVisibility()
        val conversationTop = WeChatConversationTopInset()
        var conversations = WeakReference<ViewGroup>(null)
        var nextConversationProbe = 0L
        var config: GlassConfig? = null
        val originals = WeakHashMap<View, Drawable?>()
        val originalClips = WeakHashMap<ViewGroup, Pair<Boolean, Boolean>>()
        var originalContainerBackground: Drawable? = container.background
        var enabled = true
        var baseColor = themeBackground(root)
        val pullMaterial = WeChatTopPullMaterialState()
        // setBackgroundColor edits ColorDrawable in place. Keep this
        // transparent and route native writes through the background hook.
        val transparentHeader = object : Drawable() {
            override fun draw(canvas: Canvas) = Unit

            override fun setAlpha(alpha: Int) = Unit
            override fun setColorFilter(colorFilter: ColorFilter?) = Unit
            @Deprecated("Android no longer uses this value for rendering")
            override fun getOpacity(): Int = PixelFormat.TRANSPARENT
        }
        val statusGradient = object : GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, statusColors(baseColor)) {
            override fun draw(canvas: Canvas) {
                if (!pullMaterial.isHidden) super.draw(canvas)
            }
        }
        val originalElevation = container.elevation
        val originalTranslationZ = container.translationZ
        val originalOutline = container.outlineProvider
        var lastConfigCheck = 0L
        var layoutLogged = false
        var evidenceWritten = false
        private val headerLocation = IntArray(2)
        private val rowLocation = IntArray(2)

        fun scrolledPastTop(toolbar: View, pager: ViewGroup, selected: Int?): Boolean {
            val list = when (selected) {
                0 -> conversations.get()
                1, 2 -> WeChatMainPageTopContent.viewport(pager, contacts = selected == 1)
                else -> null
            } ?: return false
            if (!list.isShown || !list.canScrollVertically(-1)) return false
            if (selected == 0 && list is ViewGroup) {
                // The native mini-program header is partly scrolled offscreen
                // at rest, so canScrollVertically alone misidentifies the top.
                for (index in 0 until minOf(list.childCount, 3)) {
                    val row = WeChatLauncherPages.taskbarHeader(list.getChildAt(index)) ?: continue
                    row.getLocationInWindow(rowLocation)
                    toolbar.getLocationInWindow(headerLocation)
                    return rowLocation[1] + row.height < headerLocation[1] + toolbar.height - 1
                }
            }
            return true
        }

        fun updateColor(color: Int) {
            if (Color.alpha(color) < 224 || baseColor == color) return
            baseColor = color
            statusGradient.colors = statusColors(color)
        }

        fun valid(root: ViewGroup): Boolean = container.get()?.parent === root &&
            toolbar.get()?.parent === container.get() && pager.get()?.isAttachedToWindow == true
    }

    private fun statusColors(color: Int) = IntArray(17) { index ->
        val t = index / 16f
        val alpha = (200f * (1f - t * t * (3f - 2f * t))).toInt()
        (alpha shl 24) or (color and 0x00FFFFFF)
    }

    private fun applyStatus(state: State) {
        val container = state.container.get() ?: return
        updatePullMaterial(state)
        val status = state.root.get() ?: return
        if (!headerVisible(container)) {
            WeChatStatusGradientSurface.hide(status)
            return
        }
        WeChatStatusGradientSurface.show(container, state.statusGradient, status)
    }

    private fun updatePullMaterial(state: State) {
        val container = state.container.get() ?: return
        if (!state.pullMaterial.update(true, container.translationY)) return
        // Translation normally moves a cached RenderNode without recording its
        // background again. Retire that cache on BOTH pull entry and return.
        state.statusGradient.invalidateSelf()
        container.invalidate()
    }

    private fun headerVisible(view: View): Boolean {
        if (!view.isShown) return false
        val bounds = android.graphics.Rect()
        if (!view.getGlobalVisibleRect(bounds) || bounds.height() < view.height * .5f) return false
        var current: View? = view
        while (current != null) {
            if (current.alpha <= .01f) return false
            current = current.parent as? View
        }
        return true
    }

    private fun themeBackground(view: View): Int {
        val value = TypedValue()
        return if (view.context.theme.resolveAttribute(android.R.attr.colorBackground, value, true) &&
            value.type in TypedValue.TYPE_FIRST_COLOR_INT..TypedValue.TYPE_LAST_COLOR_INT) value.data
        else if (view.resources.configuration.uiMode and 0x30 == 0x20) 0xFF191919.toInt()
        else 0xFFEDEDED.toInt()
    }

    private fun nativeBackgroundColor(background: Drawable?): Int? {
        if (background == null) return null
        if (background is ColorDrawable) return background.color
        // AppCompat wraps its primary background. Sample that drawable alone,
        // without drawing chat content or reading private/obfuscated fields.
        return runCatching {
            val pixel = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
            try {
                background.draw(Canvas(pixel))
                pixel.getPixel(0, 0).takeIf { Color.alpha(it) >= 224 }
            } finally { pixel.recycle() }
        }.getOrNull()
    }

    fun install(loader: ClassLoader) {
        WeChatStatusGradientSurface.install(loader)
        XposedBridge.hookAllMethods(View::class.java, "setTranslationY", object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                val state = containers[param.thisObject] ?: return
                if (state.enabled) updatePullMaterial(state)
            }
        })
        val containerType = XposedHelpers.findClass("androidx.appcompat.widget.ActionBarContainer", loader)
        val toolbarType = XposedHelpers.findClass("androidx.appcompat.widget.Toolbar", loader)
        bindingTypes = containerType to toolbarType
        XposedBridge.hookAllMethods(android.app.Activity::class.java, "onPostResume", object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                val activity = param.thisObject as? android.app.Activity ?: return
                if (activity.packageName != "com.tencent.mm") return
                val decor = activity.window.decorView
                decor.post { bindWindow(decor) }
                decor.postDelayed({ bindWindow(decor) }, 400)
            }
        })
        // The launcher owns one AppCompat container paired with the main pager.
        var containerOwner: Class<*>? = containerType
        while (containerOwner != null && containerOwner.declaredMethods.none {
            it.name == "onLayout" && it.parameterTypes.contentEquals(arrayOf(
                Boolean::class.javaPrimitiveType, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType, Int::class.javaPrimitiveType))
        }) containerOwner = containerOwner.superclass
        XposedBridge.hookAllMethods(containerOwner ?: error("Missing AppCompat layout contract"), "onLayout", object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                val container = param.thisObject as? ViewGroup ?: return
                if (!containerType.isInstance(container)) return
                val parent = container.parent as? ViewGroup ?: return
                refresh(parent, containerType, toolbarType)
            }
        })
        XposedBridge.hookAllMethods(containerType, "setPrimaryBackground", object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (applying) return
                val target = param.thisObject as? View ?: return
                val native = param.args.firstOrNull() as? Drawable
                (native as? ColorDrawable)?.let { primaryColors[target] = it.color }
                val state = containers[param.thisObject] ?: return
                if (!state.enabled) return
                if (native === state.transparentHeader) return
                (native as? ColorDrawable)?.let { state.updateColor(it.color) }
            }
        })
        XposedBridge.hookAllMethods(View::class.java, "setBackgroundDrawable", object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (applying) return
                val view = param.thisObject as? View ?: return
                containers[view]?.let { state ->
                    if (state.enabled) {
                        val native = param.args.firstOrNull() as? Drawable
                        if (native !== state.transparentHeader) {
                            state.originalContainerBackground = native
                            (native as? ColorDrawable)?.let { state.updateColor(it.color) }
                            param.args[0] = state.transparentHeader
                        }
                    }
                    return
                }
                val state = layers[view] ?: return
                if (!state.enabled) return
                val native = param.args.firstOrNull() as? Drawable
                state.originals[view] = native
                (native as? ColorDrawable)?.let { state.updateColor(it.color) }
                param.args[0] = null
            }
        })
        for (method in listOf("setClipToPadding", "setClipChildren")) {
            XposedBridge.hookAllMethods(ViewGroup::class.java, method, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (applying) return
                    val group = param.thisObject as? ViewGroup ?: return
                    val state = clippingOwners[group]?.takeIf { it.enabled } ?: return
                    val native = param.args.firstOrNull() as? Boolean ?: return
                    val original = state.originalClips[group] ?: return
                    state.originalClips[group] = if (method == "setClipChildren") native to original.second
                        else original.first to native
                    param.args[0] = false
                }
            })
        }
        WeChatTaskbarTitleGuard.install(loader)
    }

    private fun findLauncherPager(parent: ViewGroup): View? {
        var context = parent.context
        while (context is android.content.ContextWrapper && context !is android.app.Activity) context = context.baseContext
        if (context.javaClass.name != "com.tencent.mm.ui.LauncherUI") return null
        val pending = ArrayDeque<Pair<View, Int>>()
        pending += parent to 0
        var visited = 0
        while (pending.isNotEmpty() && visited++ < 256) {
            val (view, depth) = pending.removeFirst()
            if (WeChatLauncherPages.isMainPager(view)) return view
            // Navigation structure is above all list rows. Do not inspect them.
            if (view is android.widget.AbsListView || view.javaClass.name.contains("RecyclerView")) continue
            if (view is ViewGroup && depth < 10) for (i in 0 until view.childCount) pending += view.getChildAt(i) to depth + 1
        }
        return null
    }

    private fun refresh(root: ViewGroup, containerType: Class<*>, toolbarType: Class<*>) {
        if (root.width <= 0 || root.height <= 0) return
        var state = states[root]?.takeIf { it.valid(root) }
        if (state == null) {
            val pager = findLauncherPager(root) ?: return
            val candidates = (0 until root.childCount).mapNotNull { root.getChildAt(it) as? ViewGroup }
                .filter { containerType.isInstance(it) }
            val container = candidates.singleOrNull() ?: return
            val toolbar = (0 until container.childCount).mapNotNull { container.getChildAt(it) as? ViewGroup }
                .filter { toolbarType.isInstance(it) }.singleOrNull() ?: return
            states[root]?.actions?.dispose()
            states[root]?.title?.clear()
            val installed = State(root, container, toolbar, pager)
            state = installed
            states[root] = state
            containers[container] = state
            // Observe the actual native background writer to capture its current
            // primary drawable without inspecting private AppCompat fields.
            val background = toolbar.background as? ColorDrawable
            background?.let { state.updateColor(it.color) }
            primaryColors[container]?.let(state::updateColor)
            nativeBackgroundColor(state.originalContainerBackground)?.let(state::updateColor)
            root.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
                override fun onPreDraw(): Boolean {
                    if (states[root] !== installed) {
                        root.viewTreeObserver.takeIf { it.isAlive }?.removeOnPreDrawListener(this)
                        return true
                    }
                    val current = installed
                    // The launcher can become hidden while its shared window keeps
                    // drawing an embedded chat. Release its window flags in that frame.
                    if (current.enabled) {
                        applying = true
                        try { applyStatus(current) } finally { applying = false }
                    }
                    if (root.isShown) {
                        if (current.enabled) {
                            if (!current.evidenceWritten) {
                                current.evidenceWritten = true
                                val report = StringBuilder("header=${current.container.get()?.background?.javaClass?.name}\n")
                                val pending = ArrayDeque<View>(); pending += root
                                var visited = 0
                                while (pending.isNotEmpty() && visited++ < 384) {
                                    val view = pending.removeFirst()
                                    if (WeChatLauncherPages.isConversationList(view)) {
                                        var node: View? = view
                                        while (node != null) {
                                            val bg = node.background
                                            report.append("${node.javaClass.name} top=${node.top} height=${node.height} pad=${node.paddingTop} clip=${node.clipBounds} bg=${bg?.javaClass?.name} color=${(bg as? ColorDrawable)?.color} flags=${(node as? ViewGroup)?.clipChildren}/${(node as? ViewGroup)?.clipToPadding}\n")
                                            node = node.parent as? View
                                        }
                                        break
                                    }
                                    if (view is android.widget.AbsListView) continue
                                    if (view is ViewGroup) for (i in 0 until view.childCount) pending += view.getChildAt(i)
                                }
                                val context = root.context.applicationContext
                                val content = report.toString()
                                if (io.github.offlineglass.BuildConfig.DEBUG) Thread {
                                    runCatching { java.io.File(context.getExternalFilesDir(null), "liquidtab-wechat-top-evidence.txt").writeText(content) }
                                }.start()
                            }
                        }
                        val now = android.os.SystemClock.uptimeMillis()
                        if (now - current.lastConfigCheck >= 1000L) {
                            current.lastConfigCheck = now
                            val config = HookConfigReader.cachedSnapshot("com.tencent.mm")
                            if (config != null && config != current.config) {
                                current.config = config
                                setEnabled(current, config.enabled)
                            }
                        }
                    }
                    val toolbar = current.toolbar.get()
                    val pager = current.pager.get() as? ViewGroup
                    val selected = pager?.let(WeChatLauncherPages::selectedPage)
                    val showActionGlass = if (current.enabled && toolbar != null && pager != null) {
                        val conversations = current.conversations.get()
                        val container = current.container.get()
                        if (conversations != null && container != null) {
                            current.conversationTop.alignInitialAnchor(conversations, container, pager)
                        }
                        val scrolled = current.scrolledPastTop(toolbar, pager, selected)
                        current.title.update(toolbar, selected, hide = scrolled && selected in 0..1)
                        scrolled
                    } else {
                        current.title.clear()
                        false
                    }
                    current.actions?.update(current.config, selected, showActionGlass)
                    return true
                }
            })
        }
        val bound = state
        bindContentClipping(root, bound)
        val toolbar = bound.toolbar.get() ?: return
        // Only full-toolbar covering backgrounds; button ripples, title and
        // menu artwork remain native. Cache these bindings across frames.
        val pending = ArrayDeque<Pair<View, Int>>()
        pending += toolbar to 0
        var visited = 0
        while (pending.isNotEmpty() && visited++ < 128) {
            val (view, depth) = pending.removeFirst()
            if (view === toolbar || (view.width >= toolbar.width * .85f && view.height >= toolbar.height * .85f)) {
                if (!bound.originals.containsKey(view)) {
                    bound.originals[view] = view.background
                    (view.background as? ColorDrawable)?.let { bound.updateColor(it.color) }
                    layers[view] = bound
                }
            }
            if (view is ViewGroup && depth < 4) for (i in 0 until view.childCount) pending += view.getChildAt(i) to depth + 1
        }
        val config = HookConfigReader.cachedSnapshot("com.tencent.mm") ?: return
        setEnabled(bound, config.enabled)
    }

    private fun bindContentClipping(root: ViewGroup, state: State) {
        val existing = state.conversations.get()
        val pager = state.pager.get() ?: return
        var ancestor: View? = existing
        while (ancestor != null && ancestor !== pager) ancestor = ancestor.parent as? View
        if (ancestor === pager && existing?.isAttachedToWindow == true) return
        val now = android.os.SystemClock.uptimeMillis()
        if (now < state.nextConversationProbe) return
        state.nextConversationProbe = now + 250L
        state.conversations = WeakReference(null)
        val pending = ArrayDeque<Pair<View, Int>>()
        pending += pager to 0
        var visited = 0
        while (pending.isNotEmpty() && visited++ < 384) {
            val (view, depth) = pending.removeFirst()
            val role = view.javaClass.name
            if (view is ViewGroup && WeChatLauncherPages.isConversationList(view)) {
                state.conversations = WeakReference(view)
                WeChatStatusMaskBinding.bind(view)
                if (!state.layoutLogged && view.height > 0) {
                    state.layoutLogged = true
                    val chain = ArrayList<String>()
                    var node: View? = view
                    var limit = 0
                    while (node != null && limit++ < 18) {
                        val params = node.layoutParams
                        chain += "${node.javaClass.simpleName}:top=${node.top},h=${node.height},pad=${node.paddingTop},fit=${node.fitsSystemWindows},lp=${params?.height},margin=${(params as? ViewGroup.MarginLayoutParams)?.topMargin}"
                        if (node === root) break
                        node = node.parent as? View
                    }
                    android.util.Log.i("LiquidTabWeChatTop", "launcher layout ${chain.joinToString("|")}")
                }
                var current: View? = view
                while (current != null) {
                    if (current is ViewGroup && !state.originalClips.containsKey(current)) {
                        state.originalClips[current] = current.clipChildren to current.clipToPadding
                        clippingOwners[current] = state
                    }
                    if (current === root) break
                    current = current.parent as? View
                }
                for (i in 0 until view.childCount) {
                    val list = view.getChildAt(i)
                    if (list is android.widget.AbsListView && !state.originalClips.containsKey(list)) {
                        state.originalClips[list] = list.clipChildren to list.clipToPadding
                        clippingOwners[list] = state
                    }
                }
                return
            }
            if (role == "com.tencent.mm.pluginsdk.ui.chat.ChattingUILayout") continue
            if (view is android.widget.AbsListView || role.contains("RecyclerView")) continue
            if (view is ViewGroup && depth < 14) for (i in 0 until view.childCount) pending += view.getChildAt(i) to depth + 1
        }
    }

    internal fun visibleHeaderForPager(pager: View): View? {
        val state = states.values.singleOrNull { it.enabled && it.pager.get() === pager } ?: return null
        return state.container.get()?.takeIf { it.rootView === pager.rootView && headerVisible(it) }
    }

    internal fun nativeMainHeaderVisible(window: View): Boolean = states.values.any { state ->
        state.enabled && state.container.get()?.let {
            it.rootView === window && headerVisible(it)
        } == true
    }

    internal fun managesHeader(root: ViewGroup): Boolean = states[root]?.enabled == true

    private fun setEnabled(state: State, enabled: Boolean) {
        val container = state.container.get() ?: return
        applying = true
        try {
            if (enabled) {
                if (!state.enabled) {
                    // Native backgrounds can change while top reconstruction is
                    // disabled (for example a theme switch). Adopt those current
                    // values before reclaiming the material/restore ownership.
                    state.originalContainerBackground = container.background
                    nativeBackgroundColor(container.background)?.let(state::updateColor)
                    state.originals.keys.toList().forEach { view ->
                        state.originals[view] = view.background
                        (view.background as? ColorDrawable)?.let { state.updateColor(it.color) }
                    }
                }
                state.enabled = true
                container.elevation = 0f
                container.outlineProvider = null
                container.translationZ = 1f
                state.originals.keys.toList().forEach { view -> if (view.background != null) view.background = null }
                state.originalClips.keys.toList().forEach { group ->
                    if (group.clipChildren) group.clipChildren = false
                    if (group.clipToPadding) group.clipToPadding = false
                }
                if (container.background !== state.transparentHeader) container.background = state.transparentHeader
                applyStatus(state)
            } else if (state.enabled) {
                state.enabled = false
                state.originals.forEach { (view, original) -> view.background = original }
                state.originalClips.forEach { (group, flags) ->
                    group.clipChildren = flags.first; group.clipToPadding = flags.second
                }
                container.background = state.originalContainerBackground
                container.elevation = state.originalElevation
                container.translationZ = state.originalTranslationZ
                container.outlineProvider = state.originalOutline
                state.root.get()?.let(WeChatStatusGradientSurface::hide)
            }
        } finally { applying = false }
    }
}
