package io.github.offlineglass.hook.adapters.wechat

import android.animation.ValueAnimator
import android.app.Activity
import android.content.ContextWrapper
import android.graphics.Canvas
import android.graphics.Rect
import io.github.offlineglass.hook.glasmio.EdgeBlurBackdrop
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.RelativeLayout
import android.widget.TextView
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.hook.HookConfigReader
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedHelpers
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import kotlin.math.abs
import kotlin.math.ceil

/** Reuse the native Moments feed, title progress and action callbacks. */
internal object WeChatMomentsTopGradient {
    private val states = WeakHashMap<View, State>()
    private val backgrounds = WeakHashMap<View, State>()
    private val lastBind = WeakHashMap<Activity, Long>()
    private var writing = false
    private lateinit var activityType: Class<*>
    private lateinit var frostType: Class<*>
    private lateinit var feedType: Class<*>
    private lateinit var overlayType: Class<*>
    private lateinit var headerType: Class<*>
    private lateinit var toolbarType: Class<*>

    private class State(binding: WeChatMomentsBindingContract.Binding<View>, title: TextView) {
        val title = WeakReference(title)
        val frost = WeakReference(binding.frost())
        val header = WeakReference(binding.header())
        private val toolbar = WeakReference(binding.toolbar())
        val source = WeakReference(binding.source())
        private val messages = WeakReference(binding.feed())
        val originals = WeakHashMap<View, Drawable?>()
        private val blur = EdgeBlurBackdrop()
        private val blurArea = Rect()
        val gradient = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0, 0))
        var enabled = false
        private var config: GlassConfig? = null
        private var actions: WeChatMomentsActions? = null
        private var refresh: RefreshAlignment? = null
        private var nextActionProbe = 0L
        private var nextRefreshProbe = 0L
        var target = 0f
        var opacity = 0f
        var lastConfig = 0L
        var lastColor = 0
        var lastHeight = 0
        private val rootPosition = IntArray(2)
        private val headerPosition = IntArray(2)
        private val frostPosition = IntArray(2)
        private var drawOffsetX = 0f
        private var drawOffsetY = 0f
        var observer: ViewTreeObserver? = null
        val animator = ValueAnimator().apply {
            interpolator = LinearInterpolator()
            addUpdateListener {
                opacity = it.animatedValue as Float
                frost.get()?.invalidate()
            }
        }
        val preDraw = ViewTreeObserver.OnPreDrawListener {
            val view = frost.get()
            if (view != null && view.isShown) {
                if (android.os.SystemClock.uptimeMillis() - lastConfig > 1000) configure()
                if (enabled) {
                    geometry()
                    this.title.get()?.let { animateTo(it.alpha) }
                    updateActions()
                    updateRefresh()
                }
            }
            true
        }

        init {
            val pending = ArrayDeque<Pair<View, Int>>()
            pending += binding.toolbar() to 0
            originals[binding.header()] = original(binding.header())
            var count = 0
            while (pending.isNotEmpty() && count++ < 96) {
                val (view, depth) = pending.removeFirst()
                if (view === binding.toolbar() || (view.width >= binding.toolbar().width * .85f &&
                        view.height >= binding.toolbar().height * .85f)) originals[view] = original(view)
                if (view is ViewGroup && depth < 4) for (i in 0 until view.childCount) pending += view.getChildAt(i) to depth + 1
            }
            originals.keys.forEach { backgrounds[it] = this }
        }

        private fun original(view: View): Drawable? = backgrounds[view]?.let {
            if (it.originals.containsKey(view)) it.originals[view] else view.background
        } ?: view.background

        fun valid(): Boolean = source.get()?.parent === frost.get() && header.get()?.isAttachedToWindow == true &&
            toolbar.get()?.parent === header.get() && title.get()?.isAttachedToWindow == true

        private fun updateActions() {
            val settings = config ?: return
            val bound = actions?.takeIf(WeChatMomentsActions::valid) ?: run {
                val now = android.os.SystemClock.uptimeMillis()
                if (now < nextActionProbe) return
                nextActionProbe = now + 300L
                dropActions()
                val bar = header.get() as? FrameLayout ?: return
                val toolbar = toolbar.get() as? ViewGroup ?: return
                val feed = messages.get() ?: return
                val label = title.get() ?: return
                WeChatMomentsActions.bind(bar, toolbar, feed, label)?.also { actions = it } ?: return
            }
            bound.update(settings, opacity)
        }

        private fun dropActions() {
            actions?.dispose()
            actions = null
        }

        private fun dropRefresh() {
            refresh?.restore()
            refresh = null
        }

        private fun updateRefresh() {
            val feed = messages.get() ?: return
            val parent = feed.parent as? RelativeLayout ?: return
            if (refresh?.valid(parent) == true) return
            val now = android.os.SystemClock.uptimeMillis()
            if (now < nextRefreshProbe) return
            nextRefreshProbe = now + 400L
            dropRefresh()
            refresh = RefreshAlignment.bind(parent)
        }

        fun attach() {
            val view = frost.get() ?: return
            if (observer?.isAlive == true) observer?.removeOnPreDrawListener(preDraw)
            observer = view.viewTreeObserver.also { it.addOnPreDrawListener(preDraw) }
            configure()
            geometry()
        }

        fun detach() {
            blur.clear()
            animator.cancel()
            dropActions()
            dropRefresh()
            if (observer?.isAlive == true) observer?.removeOnPreDrawListener(preDraw)
            observer = null
        }

        fun configure() {
            val view = frost.get() ?: return
            lastConfig = android.os.SystemClock.uptimeMillis()
            val config = HookConfigReader.read(view.context, "com.tencent.mm")
            this.config = config
            val topEnabled = config.enabled
            if (enabled != topEnabled) {
                enabled = topEnabled
                writing = true
                try { originals.forEach { (layer, background) -> layer.background = if (enabled) null else background } }
                finally { writing = false }
                if (!enabled) {
                    blur.clear()
                    animator.cancel()
                    opacity = 0f
                    dropActions()
                    dropRefresh()
                } else animateTo(target)
                view.invalidate()
            }
        }

        fun animateTo(value: Float) {
            val next = value.coerceIn(0f, 1f)
            if (next == target && (animator.isRunning || abs(opacity - next) < .001f)) return
            target = next
            if (!enabled || !frost.get().let { it?.isAttachedToWindow == true && it.isShown }) return
            animator.cancel()
            if (abs(target - opacity) < .001f) return
            animator.setFloatValues(opacity, target)
            animator.duration = (180f * abs(target - opacity)).toLong().coerceAtLeast(1L)
            animator.start()
        }

        fun geometry() {
            val view = frost.get() ?: return
            val bar = header.get() ?: return
            view.rootView.getLocationInWindow(rootPosition)
            view.getLocationInWindow(frostPosition)
            drawOffsetX = (rootPosition[0] - frostPosition[0]).toFloat()
            drawOffsetY = (rootPosition[1] - frostPosition[1]).toFloat()
            bar.getLocationInWindow(headerPosition)
            val extension = ceil(24f * view.resources.displayMetrics.density).toInt()
            val progressive = config?.topGradientBlurEnabled == true
            val height = if (progressive) WeChatStatusGradientSurface.statusHeight(view)
                else (headerPosition[1] - rootPosition[1] + bar.height + extension).coerceAtLeast(1)
            val tint = XposedHelpers.callMethod(view, "getFrostedColor") as Int
            val color = Color.rgb(Color.red(tint), Color.green(tint), Color.blue(tint))
            if (lastColor != color || lastHeight != height) {
                view.invalidate()
                lastColor = color; lastHeight = height
                gradient.colors = intArrayOf((200 shl 24) or (color and 0xffffff),
                    (100 shl 24) or (color and 0xffffff), color and 0xffffff)
            }
            gradient.setBounds(0, 0, bar.width, height)
            blurArea.set(gradient.bounds)
            blurArea.offset(drawOffsetX.toInt(), drawOffsetY.toInt())
            val page = if (progressive && height > 0 && opacity > 0f) source.get() else null
            if (blur.sync(view, page)) view.invalidate()
        }

        fun draw(canvas: Canvas) {
            val view = frost.get() ?: return
            if (!enabled || opacity <= 0f || !view.isShown || gradient.bounds.isEmpty) return
            if (config?.topGradientBlurEnabled == true) {
                blur.draw(canvas, view, blurArea, opacity)
                return
            }
            val saved = canvas.save()
            canvas.translate(drawOffsetX, drawOffsetY)
            gradient.alpha = (opacity * 255).toInt()
            gradient.draw(canvas)
            canvas.restoreToCount(saved)
        }
    }

    private class RefreshAlignment(private val icon: View, private val parent: RelativeLayout) {
        private var nativeX = icon.translationX
        private var appliedX = nativeX
        private val trackLayout = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> center() }

        init {
            parent.addOnLayoutChangeListener(trackLayout)
            icon.addOnLayoutChangeListener(trackLayout)
            center()
        }

        fun valid(parent: RelativeLayout) = this.parent === parent && icon.parent === parent

        private fun center() {
            if (icon.parent !== parent || parent.width == 0 || icon.width == 0) return
            if (icon.translationX != appliedX) nativeX = icon.translationX
            appliedX = (parent.width - icon.width) / 2f - icon.left
            if (icon.translationX != appliedX) icon.translationX = appliedX
        }

        fun restore() {
            parent.removeOnLayoutChangeListener(trackLayout)
            icon.removeOnLayoutChangeListener(trackLayout)
            if (icon.translationX == appliedX) icon.translationX = nativeX
        }

        companion object {
            fun bind(parent: RelativeLayout): RefreshAlignment? {
                // ImproveOverScrollView rotates this sibling and only animates
                // its Y position. Leave the drawable, bounds and pull callbacks native.
                if (parent.javaClass.name != "com.tencent.mm.plugin.sns.ui.improve.view.ImproveOverScrollView") return null
                val icon = (0 until parent.childCount).asSequence().map(parent::getChildAt)
                    .singleOrNull {
                        it.javaClass.name == "com.tencent.mm.ui.widget.QFadeImageView" && !it.isClickable
                    } ?: return null
                return RefreshAlignment(icon, parent)
            }
        }
    }

    private fun bind(activity: Activity): State? {
        if (!activityType.isInstance(activity)) return null
        val root = activity.window.decorView
        val previous = states.entries.firstOrNull { it.key.rootView === root && it.key.isAttachedToWindow }?.value
        if (previous?.valid() == true) return previous
        val now = android.os.SystemClock.uptimeMillis()
        if (now - (lastBind[activity] ?: 0L) < 400) return previous
        lastBind[activity] = now
        val views = ArrayList<View>()
        val pending = ArrayDeque<View>(); pending += root
        while (pending.isNotEmpty() && views.size < 256) {
            val view = pending.removeFirst(); views += view
            if (feedType.isInstance(view) || view is android.widget.AbsListView) continue
            if (view is ViewGroup) for (i in 0 until view.childCount) pending += view.getChildAt(i)
        }
        if (pending.isNotEmpty()) return null
        val binding = WeChatMomentsBindingContract.resolve(views, { it.parent as? View },
            frostType::isInstance, feedType::isInstance, overlayType::isInstance,
            headerType::isInstance, toolbarType::isInstance) ?: return null
        val title = binding.toolbar().findViewById<View>(android.R.id.text1) as? android.widget.TextView ?: return null
        val state = State(binding, title)
        previous?.detach()
        previous?.frost?.get()?.let { if (it !== binding.frost()) states.remove(it) }
        states[binding.frost()] = state
        binding.frost().addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = state.attach()
            override fun onViewDetachedFromWindow(v: View) = state.detach()
        })
        state.target = title.alpha
        state.attach()
        android.util.Log.i("LiquidTabWeChatTop", "Moments gradient bound to native frost/feed/header contract")
        return state
    }

    private fun owner(view: View): Activity? {
        var context = view.context
        repeat(12) {
            if (context is Activity) return context
            context = (context as? ContextWrapper)?.baseContext ?: return null
        }
        return null
    }

    fun bindExisting(activity: Activity) {
        if (::toolbarType.isInitialized && activityType.isInstance(activity)) bind(activity)?.configure()
    }

    fun install(loader: ClassLoader) {
        activityType = WeChatUiHooks.findClass("com.tencent.mm.plugin.sns.ui.improve.ImproveSnsTimelineUI", loader)
        frostType = WeChatUiHooks.findClass("com.tencent.mm.ui.FrostedContentView", loader)
        feedType = WeChatUiHooks.findClass("com.tencent.mm.plugin.sns.ui.improve.view.ImproveRecyclerView", loader)
        overlayType = WeChatUiHooks.findClass("androidx.appcompat.widget.ActionBarOverlayLayout", loader)
        headerType = WeChatUiHooks.findClass("androidx.appcompat.widget.ActionBarContainer", loader)
        toolbarType = WeChatUiHooks.findClass("androidx.appcompat.widget.Toolbar", loader)
        // Native onScrolled writes the same 0..1 progress to android.R.id.text1
        // via MMActivity.setTitleAlpha after updating its frost. Read that public
        // View property at pre-draw, so AOT inlining of the tiny setter is harmless.
        // WeChatUiStartup routes the shared onPostResume event to bindExisting.
        WeChatUiHooks.hookAllMethods(frostType, "dispatchDraw", object : XC_MethodHook() {
            private val saved = ThreadLocal.withInitial { ArrayDeque<Pair<View, Int>>() }
            override fun beforeHookedMethod(param: MethodHookParam) {
                val view = param.thisObject as? View ?: return
                val state = states[view]?.takeIf { it.valid() } ?: owner(view)?.let(::bind) ?: return
                if (!state.enabled) return
                val height = XposedHelpers.callMethod(view, "getTopBlurAreaHeight") as Int
                checkNotNull(saved.get()).addLast(view to height)
                // Leave native enable/colour/progress/bottom frost intact. Only
                // remove its uniform TOP paint pass, for this draw call alone.
                XposedHelpers.callMethod(view, "setTopBlurAreaHeight", 0)
            }
            override fun afterHookedMethod(param: MethodHookParam) {
                val stack = saved.get() ?: return
                val entry = stack.lastOrNull()?.takeIf { it.first === param.thisObject } ?: return
                stack.removeLast()
                XposedHelpers.callMethod(entry.first, "setTopBlurAreaHeight", entry.second)
                states[entry.first]?.draw(param.args[0] as Canvas)
            }
        })
        WeChatUiHooks.hookAllMethods(View::class.java, "setBackgroundDrawable", object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (writing) return
                val view = param.thisObject as? View ?: return
                val state = backgrounds[view] ?: return
                state.originals[view] = param.args[0] as? Drawable
                if (state.enabled) param.args[0] = null
            }
        })
    }
}
