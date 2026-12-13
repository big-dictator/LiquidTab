package io.github.offlineglass.hook.navigation

import android.animation.ValueAnimator
import android.app.Activity
import android.graphics.Rect
import android.os.Trace
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowInsets
import io.github.offlineglass.BuildConfig
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.hook.GlassHostLayout
import io.github.offlineglass.hook.adapters.AdapterBarLayout
import io.github.offlineglass.hook.adapters.AdapterOwnedOverlay
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import kotlin.math.abs

/** A verified page can use the idle timer, the scroll gesture, or both. */
internal data class FeedCollapsePage(
    val key: Any,
    val dwellMs: Long? = null,
    val collapseOnScroll: Boolean = dwellMs == null,
)

/** One non-consuming window observer, with gesture state owned by the active main bar. */
internal class FeedNavigationCollapse(
    private val host: GlassHostLayout,
    private val enabled: () -> Boolean,
    private val eligible: () -> Boolean,
    private val geometryChanged: () -> Unit = host::refreshAnimatedBarGeometry,
    private val feedRoot: () -> View? = { host.rootView },
    private val dwellPage: (() -> Any?)? = null,
    private val dwellDelayMs: () -> Long = { 30_000L },
    private val pageMode: (() -> FeedCollapsePage?)? = null,
    private val gestureScene: (() -> View?)? = null,
    private val compactLabelWidth: (() -> Float?)? = null,
) {
    private class Session {
        val motion = FeedCollapseMotion()
        var owner = WeakReference<FeedNavigationCollapse>(null)
    }
    private var session = Session()
    private var window = WeakReference<View>(null)
    val progress get() = session.motion.progress
    private val bounds = Rect()
    private val rootLocation = IntArray(2)
    private val feedSearch = ArrayDeque<View>()
    private val slop = ViewConfiguration.get(host.context).scaledTouchSlop
    private var root: View? = null
    private var feed: View? = null
    private var downX = 0f
    private var origin = 0f
    private var lastY = 0f
    private var vertical = false
    private var animation: ValueAnimator? = null
    private var currentDwellPage: Any? = null
    private val collapseAfterDwell = Runnable {
        val page = if (pageMode != null) pageMode.invoke()?.takeIf { it.dwellMs != null } else dwellPage?.invoke()
        if (enabled() && eligible() && hasGestureWindow() && currentDwellPage != null &&
            page == currentDwellPage) move(true, timed = true) else update()
    }
    private var tap = false
    private var tapX = 0f
    private var tapY = 0f
    private var cachedBase: AdapterBarLayout? = null
    private var cachedLayout: AdapterBarLayout? = null
    private var cachedWidth = 0
    private var cachedHeight = 0
    private var cachedSlots = 0
    private var cachedCompactWidth: Float? = null
    private var singlePanelBase: AdapterBarLayout? = null
    private var expandedConfig: GlassConfig? = null
    private var expandedWidth = 0
    private var expandedHeight = 0
    private var expandedSlots = 0
    private var expandedDensity = 0f
    private var expandedLayout: AdapterBarLayout? = null

    inline fun reuseExpandedLayout(
        config: GlassConfig, width: Int, height: Int, slots: Int, density: Float,
        build: () -> AdapterBarLayout?,
    ): AdapterBarLayout? {
        if (expandedConfig === config && expandedWidth == width && expandedHeight == height &&
            expandedSlots == slots && expandedDensity == density) return expandedLayout
        expandedLayout = build()
        expandedConfig = config; expandedWidth = width; expandedHeight = height
        expandedSlots = slots; expandedDensity = density
        return expandedLayout
    }

    fun update() {
        if (!enabled()) {
            deactivate()
            return
        }
        if (!host.isAttachedToWindow) { suspend(); return }
        val current = host.rootView
        if (window.get() !== current) {
            val before = progress
            suspend()
            window = WeakReference(current)
            session = sessions.getOrPut(current) { Session() }
            session.owner.get()?.suspend()
            session.owner = WeakReference(this)
            if (before != progress) geometryChanged()
        }
        if (session.owner.get() !== this || !hasGestureWindow()) {
            suspend()
            return
        }
        if (pageMode != null) {
            val page = if (eligible()) pageMode.invoke() else null
            if (page != currentDwellPage) {
                currentDwellPage = page
                unbindInput()
                move(false)
                restartDwell()
            }
            if (page?.collapseOnScroll == true) bindInput(current) else unbindInput()
        } else if (dwellPage != null) {
            val page = if (eligible()) dwellPage.invoke() else null
            if (page != currentDwellPage) {
                currentDwellPage = page
                move(false)
                restartDwell()
            }
            if (page == null) move(false)
        } else if (eligible()) {
            bindInput(current)
        } else {
            unbindInput()
        }
        resumeMotion()
    }

    fun layout(base: AdapterBarLayout?, width: Int, height: Int, slots: Int): AdapterBarLayout? {
        if (progress <= 0f || width <= height || height <= 0) return base
        val density = host.resources.displayMetrics.density
        val compactWidth = compactLabelWidth?.invoke()?.let {
            TextNavigationStyle.compactCapsuleWidth(it, height, base?.mainHeight ?: height.toFloat(), density)
        }
        cachedLayout?.let {
            if (cachedBase == base && cachedWidth == width && cachedHeight == height && cachedSlots == slots &&
                cachedCompactWidth == compactWidth && it.collapseProgress == progress) return it
        }
        val expanded = base ?: singlePanelBase?.takeIf {
            it.mainWidth == width.toFloat() && it.navigationIndices.size == slots
        } ?: AdapterBarLayout(width.toFloat(), width.toFloat(), 0f, -1, List(slots) { it })
            .also { singlePanelBase = it }
        return EdgeNavigationCollapse.layout(expanded, width, height, progress,
            compactMainWidth = compactWidth, density = density).also {
            cachedBase = base; cachedWidth = width; cachedHeight = height; cachedSlots = slots
            cachedCompactWidth = compactWidth; cachedLayout = it
        }
    }

    private fun restartDwell() {
        host.removeCallbacks(collapseAfterDwell)
        val delay = (currentDwellPage as? FeedCollapsePage)?.dwellMs
            ?: if (pageMode == null && dwellPage != null && currentDwellPage != null) dwellDelayMs() else null
        if (delay != null) host.postDelayed(collapseAfterDwell, delay)
    }

    private fun move(collapsed: Boolean, timed: Boolean = false) {
        if (!session.motion.request(collapsed)) return
        if (collapsed) host.removeCallbacks(collapseAfterDwell)
        if (BuildConfig.DEBUG && pageMode != null && Trace.isEnabled()) {
            val marker = when {
                !collapsed -> "LiquidTab.FeedExpand"
                timed -> "LiquidTab.FeedCollapseTimed"
                else -> "LiquidTab.FeedCollapseScroll"
            }
            Trace.beginSection(marker)
            Trace.endSection()
        }
        stopMotion()
        resumeMotion()
    }

    private fun hasGestureWindow() = host.isAttachedToWindow && host.isShown && host.hasWindowFocus() &&
        host.alpha > .01f && host.resources.configuration.orientation != android.content.res.Configuration.ORIENTATION_LANDSCAPE &&
        host.rootWindowInsets?.isVisible(WindowInsets.Type.ime()) != true

    private fun resumeMotion() {
        val motion = session.motion
        if (progress == motion.target || animation?.isStarted == true || !hasGestureWindow()) return
        val next = EdgeNavigationCollapse.animatePanels(progress, motion.target) { value ->
            if (motion.advance(value)) geometryChanged()
        }
        animation = next
        next.start()
    }

    private fun stopMotion() {
        animation?.cancel()
        animation = null
    }

    fun intercept(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            if (progress <= 0f || session.owner.get() !== this || !enabled() || !hasGestureWindow()) return false
            val layout = host.animatedNavigationLayout()
            tap = layout != null && layout.collapseProgress > 0f &&
                EdgeNavigationCollapse.containsMain(layout, host.height, event.x, event.y)
            tapX = event.x; tapY = event.y
        }
        if (!tap) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_UP -> {
                tap = false
                if (abs(event.x - tapX) <= slop && abs(event.y - tapY) <= slop) {
                    move(false)
                    restartDwell()
                }
            }
            MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> tap = false
        }
        return true
    }

    private fun observe(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                feed = null; vertical = false
                if (!hasGestureWindow() || !enabled() || !eligible()) { unbindInput(); return }
                val decor = root ?: return
                decor.getLocationOnScreen(rootLocation)
                val x = (event.rawX - rootLocation[0]).toInt()
                val y = (event.rawY - rootLocation[1]).toInt()
                if (!host.getGlobalVisibleRect(bounds) || y >= bounds.top) return
                feed = if (gestureScene != null) {
                    // The adapter owns this scene. Native containers can handle
                    // vertical gestures without exposing Android scrollability.
                    gestureScene.invoke()?.takeIf {
                        it.isShown && it.getGlobalVisibleRect(bounds) && bounds.contains(x, y)
                    }
                } else {
                    feedRoot()?.let { findFeed(decor, it, x, y) }
                }
                downX = event.rawX; origin = event.rawY; lastY = origin
            }
            MotionEvent.ACTION_MOVE -> {
                val source = feed?.takeIf { it.isAttachedToWindow && it.isShown } ?: return
                val y = event.rawY
                val dy = y - origin
                if (!vertical && abs(event.rawX - downX) > slop && abs(event.rawX - downX) > abs(dy)) {
                    feed = null; return
                }
                if (vertical && ((y > lastY && dy < 0) || (y < lastY && dy > 0))) origin = lastY
                lastY = y
                if (abs(y - origin) < slop * 2) return
                vertical = true
                val wantCollapse = y < origin
                // Pre-draw owns the recurring availability check. Revalidate
                // before an actual animation change, not on every MOVE.
                if (wantCollapse != (session.motion.target > 0f) &&
                    (!wantCollapse || gestureScene != null || source.canScrollVertically(1))) {
                    if (!hasGestureWindow() || !enabled() || !eligible()) { unbindInput(); return }
                    if (pageMode != null && pageMode.invoke() != currentDwellPage) { update(); return }
                    move(wantCollapse)
                    if (!wantCollapse) restartDwell()
                }
                origin = y
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> feed = null
        }
    }

    private fun findFeed(root: View, scope: View, x: Int, y: Int): View? {
        // At DOWN only. Require a broad, actually scrollable page, not a horizontal
        // carousel, native tab, floating widget or a class-name match.
        val pending = feedSearch
        pending.add(scope)
        var remaining = 160
        try {
            while (pending.isNotEmpty() && remaining-- > 0) {
                val view = pending.removeLast()
                if (!view.isShown || view.alpha < .01f || view is AdapterOwnedOverlay || view is GlassHostLayout ||
                    !view.getGlobalVisibleRect(bounds) || !bounds.contains(x, y)) continue
                if (view !== root && bounds.width() >= root.width / 2 && bounds.height() >= root.height / 3 &&
                    (view.canScrollVertically(1) || view.canScrollVertically(-1))) return view
                if (view is ViewGroup) for (index in 0 until view.childCount) {
                    if (pending.size >= 160) break
                    pending.add(view.getChildAt(index))
                }
            }
            return null
        } finally { pending.clear() }
    }

    private fun unbindInput() {
        root?.let { if (owners[it]?.get() === this) owners.remove(it) }
        root = null
        feed = null
        vertical = false
    }

    private fun bindInput(current: View) {
        if (root === current || !install()) return
        root = current
        owners[current] = WeakReference(this)
    }

    /** A hidden/defocused window stops drawing animation frames but keeps its geometry. */
    fun suspend() {
        host.removeCallbacks(collapseAfterDwell)
        currentDwellPage = null
        unbindInput()
        stopMotion()
        tap = false
    }

    /** Only an explicitly disabled feature forgets the window's preferred shape. */
    fun deactivate() {
        suspend()
        cachedLayout = null
        expandedConfig = null; expandedLayout = null
        if ((window.get() == null || session.owner.get() === this) && session.motion.reset()) geometryChanged()
    }

    companion object {
        // No view/activity is retained by the value; recreated hosts in this window inherit the motion.
        private val sessions = WeakHashMap<View, Session>()
        private val owners = WeakHashMap<View, WeakReference<FeedNavigationCollapse>>()
        private var installed: Boolean? = null
        private fun install(): Boolean = installed ?: runCatching {
            XposedBridge.hookAllMethods(Activity::class.java, "dispatchTouchEvent", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val root = (param.thisObject as? Activity)?.window?.peekDecorView() ?: return
                    val owner = owners[root]?.get() ?: return
                    (param.args.firstOrNull() as? MotionEvent)?.let(owner::observe)
                }
            }).isNotEmpty()
        }.onFailure { android.util.Log.w("LiquidTab", "Unable to observe feed scroll", it) }
            .getOrDefault(false).also { installed = it }
    }
}
