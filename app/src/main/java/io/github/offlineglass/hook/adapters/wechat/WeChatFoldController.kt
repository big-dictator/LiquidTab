package io.github.offlineglass.hook.adapters.wechat

import android.animation.ValueAnimator
import android.graphics.Rect
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import io.github.offlineglass.hook.GlassHostLayout
import io.github.offlineglass.hook.adapters.AdapterBarLayout
import io.github.offlineglass.hook.compat.XposedBridge
import kotlin.math.abs
import kotlin.math.roundToInt

/** Owns the folded-pinned-chats lift and touch proxy for one WeChat host. */
internal class WeChatFoldController {
    private val tabIndices = listOf(0, 1, 2, 3)
    private val visibleBounds = Rect()
    private var detachedProgress = 0f
    private var detachedTarget = false
    private var widthAnimation: ValueAnimator? = null
    private var tabLayout: AdapterBarLayout? = null
    private val weChatFoldBarBaseTranslations = java.util.WeakHashMap<View, Float>()
    private var managedRoot = java.lang.ref.WeakReference<View>(null)

    private fun nativeVisible(view: View): Boolean {
        if (!view.isShown || !view.getGlobalVisibleRect(visibleBounds)) return false
        var ancestor: View? = view
        while (ancestor != null) {
            if (ancestor.alpha <= 0.05f || ancestor.visibility != View.VISIBLE) return false
            ancestor = ancestor.parent as? View
        }
        return true
    }

    var weChatFoldBarTarget: View? = null
    var weChatFoldBarTouchProxy: WeChatFoldTouchProxy? = null
    private var lastWeChatFoldDiagMessage: String? = null
    private var lastWeChatFoldDiagTime = 0L
    private var lastWeChatFoldBarProbe = 0L
    private var weChatFoldInteractionHoldUntil = 0L
    private companion object {
        const val FOLD_BAR_PROBE_INTERVAL_MS = 120L
        const val FOLD_INTERACTION_SETTLE_MS = 420L
        const val DETACHED_GAP_DP = 12f
    }

    fun layout(width: Int, height: Int): AdapterBarLayout? {
        if (detachedProgress == 0f || height <= 0 || width <= 0) return null
        val reserved = height + DETACHED_GAP_DP * (managedRoot.get()?.resources?.displayMetrics?.density ?: 1f)
        val mainWidth = (width - reserved * detachedProgress).coerceAtLeast(1f)
        return tabLayout?.takeIf { it.mainWidth == mainWidth && it.actionLeft == width.toFloat() }
            ?: AdapterBarLayout(mainWidth, width.toFloat(), 0f, -1, tabIndices, localMainOptics = true,
                indicatorPressSlots = tabIndices.size + 1).also { tabLayout = it }
    }

    fun adjust(host: GlassHostLayout, selected: Int, density: Float, recentVisible: Boolean) {
        if (!host.config.enabled) {
            if (managedRoot.get() != null) {
                dispose()
                host.refreshAnimatedBarGeometry()
            }
            return
        }
        if (managedRoot.get() !== host.rootView) {
            restoreAllWeChatFoldBarTranslations()
            weChatFoldBarTarget = null
            weChatFoldBarTouchProxy?.hideWithHost()
            lastWeChatFoldBarProbe = 0L
            weChatFoldInteractionHoldUntil = 0L
            managedRoot.get()?.let(WeChatFoldPresentation::release)
            managedRoot = java.lang.ref.WeakReference(host.rootView)
            WeChatFoldPresentation.manage(host.rootView)
        }

        if (!host.isShown || host.width <= 0 || host.height <= 0 || !host.hasWindowFocus()) {
            restoreAllWeChatFoldBarTranslations()
            weChatFoldBarTouchProxy?.hideWithHost()
            return
        }
        // The host's animation owns this exit, even after the native banner
        // stops being visible or the selected tab is no longer available.
        if (!host.barVisibilityTarget) {
            syncHost(host)
            return
        }
        if (!host.getGlobalVisibleRect(visibleBounds)) {
            weChatFoldBarTouchProxy?.hideWithHost()
            return
        }
        val useDetachedButton = host.config.wechatDetachedFoldButton &&
            host.width > host.height * 2 + DETACHED_GAP_DP * density
        val showDetachedButton = useDetachedButton && selected == 0
        if (showDetachedButton != detachedTarget) {
            if (host.isShown && !recentVisible && host.isSelectionMotionRunning()) {
                host.postInvalidateOnAnimation()
            } else {
                animateWidth(host, showDetachedButton)
            }
        }
        if (recentVisible) {
            restoreAllWeChatFoldBarTranslations()
            hideWeChatFoldTouchProxy()
            return
        }

        if (detachedTarget) {
            val root = host.rootView as? ViewGroup ?: return
            restoreAllWeChatFoldBarTranslations()
            weChatFoldBarTarget = null
            val action = WeChatFoldPresentation.nativeAction(root)
            val proxy = obtainProxy(host) ?: return
            proxy.setPlanB(true)
            proxy.configure(host, null, WeChatFoldPresentation.nativeFeed(root))
            proxy.clickTarget = null
            proxy.beforeClick = null
            val collapsed = action?.state()
            proxy.setFoldState(collapsed)
            proxy.togglePinnedChats = if (selected == 0 && collapsed != null) action.onToggle else null
            positionButton(host, proxy)
            proxy.showAnimated()
            proxy.isEnabled = proxy.togglePinnedChats != null
            return
        }

        val now = SystemClock.uptimeMillis()

        if (selected != 0 || detachedProgress > 0f || useDetachedButton) {

            restoreAllWeChatFoldBarTranslations()

            weChatFoldBarTarget = null

            hideWeChatFoldTouchProxy()

            return

        }

        if (now < weChatFoldInteractionHoldUntil) {

            // WeChat removes/inserts the pinned rows with RecyclerView item

            // animations. During that interval the old fold-header instance can

            // remain attached while already rebound as an ordinary chat row.

            // Never retain a translated/clickable reference across that reuse.

            restoreAllWeChatFoldBarTranslations()

            weChatFoldBarTarget = null

            hideWeChatFoldTouchProxy()

            return

        }



        val root = host.rootView as? ViewGroup ?: return

        // Throttle the expensive view-tree search, but update the translation

        // every frame so the fold bar doesn't jump during list scrolling.

        val doSearch = now - lastWeChatFoldBarProbe >= FOLD_BAR_PROBE_INTERVAL_MS

        if (doSearch) lastWeChatFoldBarProbe = now



        val cachedTarget = weChatFoldBarTarget as? ViewGroup

        var target = cachedTarget

            ?.takeIf { it.rootView === root && it.isAttachedToWindow && nativeVisible(it) && WeChatFoldPresentation.isFloating(it) }

        if (cachedTarget != null && target == null) {

            // A fold/unfold rebuild can detach the banner and later recycle the same

            // instance as a normal conversation row. Restore even while it is

            // detached; checking isAttachedToWindow here leaves the negative

            // translation on the recycled row and creates permanent blank gaps.

            logWeChatFoldDiag("target LOST(detach/invisible) last=${cachedTarget.javaClass.name}")

            restoreWeChatFoldBarTranslation(cachedTarget)

            weChatFoldBarTarget = null

            hideWeChatFoldTouchProxy()

        }

        if (target != null &&

            !isFoldBanner(target, density)

        ) {

            logWeChatFoldDiag("target LOST(no edge controls) last=${target.javaClass.name}")

            restoreWeChatFoldBarTranslation(target)

            weChatFoldBarTarget = null

            hideWeChatFoldTouchProxy()

            target = null

        }

        if (target == null && doSearch) {

            target = WeChatFoldPresentation.nativeBanner(root)?.takeIf { nativeVisible(it) }

            if (target != null) {

                val previous = weChatFoldBarTarget

                if (previous != null && previous !== target) {

                    restoreWeChatFoldBarTranslation(previous)

                }

                weChatFoldBarTarget = target

                weChatFoldBarBaseTranslations.getOrPut(target) { target.translationY }

                XposedBridge.log(

                    "[OfflineGlass][WeChatFoldBar] target FOUND=${target.javaClass.name} " +

                        "id=${viewResourceEntryName(target)} size=${target.width}x${target.height} " +

                        "translationY=${target.translationY}",

                )

            }

        }



        val bar = target ?: run { hideWeChatFoldTouchProxy(); return }

        if (bar.width <= 0 || bar.height <= 0) return



        // Leave native geometry and clipping untouched: native visibility and
        // scrolling decide whether a replacement button may be presented.

        updateWeChatFoldTouchProxy(root, bar, host)

    }

    private fun animateWidth(host: GlassHostLayout, show: Boolean) {
        detachedTarget = show
        widthAnimation?.cancel()
        widthAnimation = ValueAnimator.ofFloat(detachedProgress, if (show) 1f else 0f).apply {
            duration = WeChatFoldTouchProxy.DETACHED_DURATION_MS
            interpolator = WeChatFoldTouchProxy.detachedInterpolator
            addUpdateListener {
                detachedProgress = it.animatedValue as Float
                host.refreshAnimatedBarGeometry()
            }
            start()
        }
    }

    private fun restoreWeChatFoldBarTranslation(view: View?) {

        if (view == null) return

        val base = weChatFoldBarBaseTranslations.remove(view) ?: 0f

        if (abs(view.translationY - base) > 0.5f) view.translationY = base

    }

    private fun logWeChatFoldDiag(message: String) {

        val now = SystemClock.uptimeMillis()

        if (message == lastWeChatFoldDiagMessage &&

            now - lastWeChatFoldDiagTime < 4000L

        ) return

        lastWeChatFoldDiagMessage = message

        lastWeChatFoldDiagTime = now

        XposedBridge.log("[OfflineGlass][WeChatFoldDiag] $message")

    }

    fun restoreAllWeChatFoldBarTranslations() {

        if (weChatFoldBarBaseTranslations.isEmpty()) return
        val tracked = weChatFoldBarBaseTranslations.entries

            .map { (view, base) -> view to base }

        weChatFoldBarBaseTranslations.clear()

        tracked.forEach { (view, base) ->

            if (abs(view.translationY - base) > 0.5f) view.translationY = base

        }

    }

    fun hideWeChatFoldTouchProxy() {
        weChatFoldBarTouchProxy?.hideAnimated()

    }



    /**

     * WeChat performs hit testing for this strip using its unshifted layout

     * bounds. A transparent top-level proxy mirrors the lifted strip's exact

     * screen rectangle and invokes WeChat's real clickable wrapper. The visible

     * kh7 strip is presentation-only; its j8f ancestor owns the click listener.

     * Never redispatch through the root: the wrapper's original screen position

     * overlaps the liquid navigation host, which would make the navigation bar

     * consume the tap and switch pages instead of folding the pinned chats.

     */

    private fun updateWeChatFoldTouchProxy(root: ViewGroup, bar: ViewGroup, host: View) {
        val glass = host as? io.github.offlineglass.hook.GlassHostLayout ?: return

        val proxy = obtainProxy(glass) ?: return
        proxy.togglePinnedChats = null
        proxy.clickTarget = WeChatFoldTouchProxy.findClickTarget(bar)
        if (proxy.clickTarget == null) { hideWeChatFoldTouchProxy(); return }
        proxy.configure(glass, bar, WeChatFoldPresentation.nativeFeed(root))
        proxy.setPlanB(false)

        if (proxy.beforeClick == null) proxy.beforeClick = {

            // Native fold/unfold recycles several rows asynchronously. Restore

            // every tracked object (not only the visible header) and retire the

            // proxy before invoking WeChat, then wait for its item animator to

            // settle before discovering the replacement header. This prevents

            // a fast second tap from clicking a View that has become chat #1/#2/#3.

            weChatFoldInteractionHoldUntil = SystemClock.uptimeMillis() +

                FOLD_INTERACTION_SETTLE_MS

            restoreAllWeChatFoldBarTranslations()

            weChatFoldBarTarget = null

            hideWeChatFoldTouchProxy()

        }

        positionButton(glass, proxy)

        proxy.showAnimated()

    }

    private fun obtainProxy(host: GlassHostLayout): WeChatFoldTouchProxy? {
        val parent = host.parent as? ViewGroup ?: return null
        val proxy = weChatFoldBarTouchProxy ?: WeChatFoldTouchProxy(host.context).also {
            weChatFoldBarTouchProxy = it
        }
        // Use the bar's real parent so native content animations and clipping
        // also apply to the button. Insert after the bar to exclude it from
        // the bar's backdrop sweep, below any later chat or dialog layers.
        if (proxy.parent !== parent || parent.indexOfChild(proxy) < parent.indexOfChild(host)) {
            (proxy.parent as? ViewGroup)?.removeView(proxy)
            parent.addView(proxy, parent.indexOfChild(host) + 1, ViewGroup.LayoutParams(1, 1))
        }
        return proxy
    }

    fun syncHost(host: GlassHostLayout) {
        val proxy = weChatFoldBarTouchProxy ?: return
        if (proxy.visibility != View.VISIBLE) return
        if (!host.isShown || proxy.parent !== host.parent || !host.barVisibilityTarget && host.alpha <= 0f) {
            proxy.hideWithHost()
            return
        }
        if (!host.barVisibilityTarget || host.alpha <= 0f) proxy.stopInteraction()
        positionButton(host, proxy)
    }

    private fun positionButton(host: io.github.offlineglass.hook.GlassHostLayout, proxy: WeChatFoldTouchProxy) {
        val d = host.resources.displayMetrics.density
        val b = proxy.planB
        val w = if (b) host.height else host.width
        val h = if (b) host.height else (48f * d).roundToInt()
        val padding = proxy.shadowInset
        val params = proxy.layoutParams
        if (params.width != w + padding * 2 || params.height != h + padding * 2) {
            params.width = w + padding * 2; params.height = h + padding * 2; proxy.layoutParams = params
        }
        // Keep the button's own fold animation independent of scene opacity.
        if (proxy.transitionAlpha != host.alpha) proxy.transitionAlpha = host.alpha
        val x = host.x + (if (b) host.width - w else 0) - padding - proxy.left
        val y = host.y - (if (b) 0f else h + 8f * d) - padding - proxy.top
        if (proxy.translationX != x || proxy.translationY != y) {
            proxy.translationX = x
            proxy.translationY = y
            proxy.invalidateBackdrop()
        }
    }

    private fun isFoldBanner(group: ViewGroup, density: Float): Boolean {
        val avatarMin = (40f * density).roundToInt()
        var hasFoldText = false
        fun containsAvatar(parent: ViewGroup, depth: Int): Boolean {
            for (index in 0 until parent.childCount) {
                val view = parent.getChildAt(index)
                if (view is ImageView && view.visibility == View.VISIBLE &&
                    view.width >= avatarMin && view.height >= avatarMin) return true
                if (!hasFoldText && view is TextView) {
                    val text = view.text?.toString().orEmpty()
                    hasFoldText = text.contains("折叠") || text.contains("个聊天")
                }
                if (view is ViewGroup && depth < 5 && containsAvatar(view, depth + 1)) return true
            }
            return false
        }
        return !containsAvatar(group, 0) && hasFoldText
    }

    /**

     * YouTube's pivot_bar row is a HorizontalScrollView of Buttons. Its native

     * per-button ripple/pill backgrounds and the scroll view's fading edges are

     * captured by the projection snapshot and would resurface on the glass as

     * grey residue. Strip only container surfaces: the icon/label content of

     * each Button is drawn by the Button itself and stays intact.

     */

    /**

     * Tieba's native bottom strip fights passive suppression: it re-asserts

     * the tab-row background through FragmentTabWidget.setNavigationBarBg on

     * tab switches and parks a full-width nav-bar scrim View below the app

     * root - each resurfacing as the leftover line / colour block around the

     * floating glass panel.

     *

     * v6 tried translating the whole bar shell off-screen (the WeChat

     * recipe) but the geometry change dragged the glass panel's sampling and

     * layout along with it and the bottom bar vanished entirely. v7 keeps

     * the strip exactly where it is - the background restore is neutralised

     * at the source by an Xposed hook on setNavigationBarBg (see

     * TargetHooks.installTiebaNavigationBarBgSuppression) - clears any

     * surfaces that still slip through every pre-draw, hides the scrim, and

     * stretches the window's own view chain to full height so page content,

     * not a flat background, shows behind the glass.

     */

    /**

     * Keep Home's bottom action controls above LiquidTab using the common safe

     * gap. Only the two confirmed floating controls are moved; feed cards and

     * RecyclerView content keep their native geometry.

     */

    private fun viewResourceEntryName(view: View): String? = runCatching {
        if (view.id == View.NO_ID) null else view.resources.getResourceEntryName(view.id)
    }.getOrNull()

    private fun isDescendantOf(view: View, ancestor: View?): Boolean {
        if (ancestor == null) return false
        var current = view.parent
        while (current is View) {
            if (current === ancestor) return true
            current = current.parent
        }
        return false
    }

    fun dispose() {
        widthAnimation?.cancel()
        widthAnimation = null
        detachedTarget = false
        detachedProgress = 0f
        tabLayout = null
        managedRoot.get()?.let(WeChatFoldPresentation::release)
        managedRoot.clear()
        weChatFoldBarTouchProxy?.let { proxy ->
            proxy.hideWithHost()
            val parent = proxy.parent as? ViewGroup ?: return@let
            // The host and button may be in the same detach traversal.
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                if (proxy.parent === parent) parent.removeView(proxy)
            }
        }
        weChatFoldBarTouchProxy = null
        restoreAllWeChatFoldBarTranslations()
        weChatFoldBarTarget = null
    }

}

