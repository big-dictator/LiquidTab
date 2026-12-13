package io.github.offlineglass.hook.adapters.xhs

import android.animation.ValueAnimator
import android.app.Activity
import android.content.ContextWrapper
import android.graphics.Rect
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowInsets
import io.github.offlineglass.hook.GlassHostLayout
import io.github.offlineglass.hook.adapters.AdapterBarLayout
import io.github.offlineglass.hook.adapters.AdapterOwnedOverlay
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import io.github.offlineglass.hook.navigation.EdgeNavigationCollapse
import io.github.offlineglass.hook.navigation.TextNavigationStyle
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import kotlin.math.abs

/** Home feed gesture ownership stays with XHS. Observe input without forwarding or consuming it. */
internal class XhsFeedCollapse(private val renderer: XhsNavigationRenderer, initialHost: GlassHostLayout) {
    private val taskId = generateSequence(initialHost.context) { context ->
        (context as? ContextWrapper)?.baseContext?.takeUnless { it === context }
    }.take(12).filterIsInstance<Activity>().firstOrNull()?.taskId?.takeIf { it >= 0 }
    private var host: GlassHostLayout? = initialHost
    private var page = -1
    private var feed: View? = null
    private var trackingGesture = false
    private var downX = 0f
    private var touchSlop = ViewConfiguration.get(initialHost.context).scaledTouchSlop
    private var directionOrigin = 0f
    private var previousY = 0f
    private var vertical = false
    private var target = initialHost.config.feedScrollCollapse && taskId?.let(collapsedTasks::get) == true
    var progress = if (target) 1f else 0f
        private set
    private var animation: ValueAnimator? = null
    private var compactTouch = false
    private var compactDownX = 0f
    private var compactDownY = 0f
    private val bounds = Rect()
    private val rootLocation = IntArray(2)
    private var downY = 0f
    private var canScrollForwardAtDown = false
    private var nextFeedLookup = 0L
    private var cachedBase: AdapterBarLayout? = null
    private var cachedLayout: AdapterBarLayout? = null
    private var cachedWidth = 0
    private var cachedHeight = 0
    private var cachedCompactWidth = 0f

    fun update(view: View, enabled: Boolean, selected: Int) {
        val bar = view as? GlassHostLayout ?: return
        if (!bar.config.feedScrollCollapse) {
            detach()
            return
        }
        if (!enabled) {
            pauseInput()
            return
        }
        if (host !== bar) {
            host = bar
            touchSlop = ViewConfiguration.get(bar.context).scaledTouchSlop
        }
        if (page != selected) {
            pauseInput()
            page = selected
        }
        if ((selected in 0..1 || bar.isGlasmioNavigation && selected in 3..4) && view.hasWindowFocus() && view.isShown && XhsSidebar.progress(view) == 0f &&
            view.rootWindowInsets?.isVisible(WindowInsets.Type.ime()) != true) {
            if (owners[bar.rootView]?.get() !== this) owners[bar.rootView] = WeakReference(this)
        } else pauseInput()
    }

    fun layout(base: AdapterBarLayout?, width: Int, height: Int): AdapterBarLayout? {
        if (progress <= 0f || width <= height || height <= 0) return base
        val bar = host ?: return base
        if (bar.isGlasmioNavigation) return base
        val metrics = bar.resources.displayMetrics
        val labelWidth = renderer.compactLabelWidth(metrics.scaledDensity, bar.config.localizeNavigationLabels)
        val compactWidth = TextNavigationStyle.compactCapsuleWidth(
            labelWidth, height, base?.mainHeight ?: height.toFloat(), metrics.density,
        )
        cachedLayout?.let {
            if (cachedBase === base && cachedWidth == width && cachedHeight == height &&
                cachedCompactWidth == compactWidth && it.collapseProgress == progress) return it
        }
        val expanded = base ?: AdapterBarLayout(
            mainWidth = width.toFloat(), actionLeft = width.toFloat(), actionSize = 0f,
            actionIndex = -1,
            navigationIndices = homeIndices,
        )
        return EdgeNavigationCollapse.layout(expanded, width, height, progress, compactWidth, metrics.density).also {
            cachedBase = base
            cachedWidth = width
            cachedHeight = height
            cachedCompactWidth = compactWidth
            cachedLayout = it
        }
    }

    fun indicator(center: Float, width: Float): Pair<Float, Float>? {
        val layout = host?.animatedNavigationLayout() ?: return null
        val p = layout.collapseProgress
        if (p <= 0f) return null
        val inset = 4f * (host?.resources?.displayMetrics?.density ?: return null)
        val innerWidth = (layout.mainWidth - 2f * inset).coerceAtLeast(1f)
        return EdgeNavigationCollapse.selectedCenter(layout, (center - inset) / innerWidth, inset) to
            EdgeNavigationCollapse.selectedWidth(layout, innerWidth / width, inset)
    }

    fun expand() = move(false)

    private fun move(collapsed: Boolean) {
        val bar = host ?: return
        if (target == collapsed) return
        target = collapsed
        taskId?.let { id ->
            if (collapsed) collapsedTasks[id] = true else collapsedTasks.remove(id)
        }
        animation?.cancel()
        animation = EdgeNavigationCollapse.animatePanels(progress, if (collapsed) 1f else 0f) { next ->
            if (progress != next) {
                progress = next
                bar.refreshAnimatedBarGeometry(progress)
            }
        }.also { it.start() }
    }

    private fun observe(event: MotionEvent) {
        val bar = host ?: return
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                feed = null
                vertical = false
                val root = bar.rootView
                root.getLocationOnScreen(rootLocation)
                downX = event.rawX - rootLocation[0]
                downY = event.rawY - rootLocation[1]
                trackingGesture = !bar.getGlobalVisibleRect(bounds) || downY < bounds.top
                if (!trackingGesture) return
                directionOrigin = downY
                previousY = downY
                feed = findFeed(root, downX.toInt(), downY.toInt(), bounds)
                canScrollForwardAtDown = feed?.canScrollVertically(1) == true
                nextFeedLookup = event.eventTime + 48L
            }
            MotionEvent.ACTION_MOVE -> {
                if (!trackingGesture) return
                val slop = touchSlop
                val y = event.rawY - rootLocation[1]
                val dy = y - directionOrigin
                val dx = abs(event.rawX - rootLocation[0] - downX)
                if (!vertical && dx > slop && dx > abs(dy)) {
                    trackingGesture = false
                    return
                }
                if (vertical && ((y > previousY && dy < 0) || (y < previousY && dy > 0))) {
                    directionOrigin = previousY
                }
                previousY = y
                if (abs(y - directionOrigin) < slop * 2) return
                vertical = true
                if (feed?.let { it.isAttachedToWindow && it.isShown } != true) {
                    if (event.eventTime < nextFeedLookup) return
                    nextFeedLookup = event.eventTime + 48L
                    feed = findFeed(bar.rootView, downX.toInt(), y.toInt(), bounds)
                    canScrollForwardAtDown = feed?.canScrollVertically(1) == true
                }
                val source = feed ?: return
                if (y > directionOrigin) move(false)
                else if (!target && (canScrollForwardAtDown || source.canScrollVertically(1))) move(true)
                directionOrigin = y
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> {
                trackingGesture = false
                feed = null
            }
        }
    }

    fun intercept(view: View, event: MotionEvent): Boolean? {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            val layout = (view as? GlassHostLayout)?.animatedNavigationLayout()
            compactTouch = progress > 0f && layout != null &&
                EdgeNavigationCollapse.containsMain(layout, view.height, event.x, event.y)
            compactDownX = event.x
            compactDownY = event.y
        }
        if (!compactTouch) return null
        when (event.actionMasked) {
            MotionEvent.ACTION_UP -> {
                compactTouch = false
                if (abs(event.x - compactDownX) <= touchSlop &&
                    abs(event.y - compactDownY) <= touchSlop) move(false)
            }
            MotionEvent.ACTION_CANCEL -> compactTouch = false
        }
        return true
    }

    fun pauseInput() {
        host?.rootView?.let { if (owners[it]?.get() === this) owners.remove(it) }
        feed = null
        trackingGesture = false
        compactTouch = false
    }

    fun detach(reset: Boolean = true) {
        val oldHost = host
        pauseInput()
        animation?.cancel()
        animation = null
        host = null
        page = -1
        if (reset) {
            taskId?.let(collapsedTasks::remove)
            target = false
        }
        cachedLayout = null
        val settled = if (target) 1f else 0f
        if (progress != settled) {
            progress = settled
            oldHost?.refreshAnimatedBarGeometry(progress)
        }
    }

    companion object {
        // Window transitions may dispose of a host and create another one in
        // the same Android task. Retain only the intent, never views or animators.
        private val collapsedTasks = object : LinkedHashMap<Int, Boolean>(16, .75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, Boolean>?): Boolean = size > 16
        }
        fun findFeed(root: View, x: Int, y: Int, bounds: Rect): View? {
            val queue = ArrayDeque<View>()
            queue.add(root)
            repeat(160) {
                val view = queue.removeFirstOrNull() ?: return null
                if (!view.isShown || view is GlassHostLayout || view is AdapterOwnedOverlay ||
                    !view.getGlobalVisibleRect(bounds) || !bounds.contains(x, y)) return@repeat
                if (XhsTopBinding.isRecycler(view) || view is android.widget.ScrollView ||
                    view is android.widget.AbsListView || view is ViewGroup && view.isNestedScrollingEnabled) {
                    if (view.width >= root.width / 2 && view.height >= root.height / 3 &&
                        (view.canScrollVertically(1) || view.canScrollVertically(-1))) return view
                }
                if (view is ViewGroup) for (i in view.childCount - 1 downTo 0) queue.add(view.getChildAt(i))
            }
            return null
        }


        private val homeIndices = (0..4).toList()
        private val owners = WeakHashMap<View, WeakReference<XhsFeedCollapse>>()

        fun install() {
            XposedBridge.hookAllMethods(Activity::class.java, "dispatchTouchEvent", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val activity = param.thisObject as? Activity ?: return
                    val root = activity.window?.peekDecorView() ?: return
                    val event = param.args.firstOrNull() as? MotionEvent ?: return
                    owners[root]?.get()?.observe(event)
                }
            })
        }
    }
}
