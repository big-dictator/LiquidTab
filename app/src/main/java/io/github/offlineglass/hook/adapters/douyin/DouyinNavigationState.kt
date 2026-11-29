package io.github.offlineglass.hook.adapters.douyin

import android.content.Context
import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Path
import android.view.View
import android.view.ViewGroup
import io.github.offlineglass.hook.adapters.AdapterNavigationFrame
import io.github.offlineglass.hook.adapters.AdapterBarLayout
import io.github.offlineglass.hook.adapters.AppNavigationState
import io.github.offlineglass.hook.adapters.AppVideoBackdrop
import io.github.offlineglass.hook.GlassHostLayout
import io.github.offlineglass.hook.navigation.FeedCollapsePage
import io.github.offlineglass.hook.navigation.EdgeNavigationCollapse

/** All per-host Douyin navigation and page state lives with the Douyin adapter. */
internal class DouyinNavigationState(context: Context) : AppNavigationState {
    private val haloPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        style = android.graphics.Paint.Style.STROKE
        color = android.graphics.Color.argb(28, 255, 255, 255)
    }
    private var haloDensity = 0f
    override fun drawPanelEdgeGlow(canvas: Canvas, path: Path, density: Float) {
        if (density != haloDensity) {
            haloDensity = density
            haloPaint.strokeWidth = 0.8f * density
            haloPaint.setShadowLayer(18f * density, 0f, 0f, android.graphics.Color.argb(45, 255, 255, 255))
        }
        // The supplied path includes both surfaces when the action is detached.
        canvas.drawPath(path, haloPaint)
    }

    private val renderer = DouyinNavigationRenderer(context)
    private val pageController = DouyinPageController(context)
    private val videoSampler = DouyinVideoSampler(context, pageController::logDiagnostic)
    private var outerRecordedVideoEpoch = Int.MIN_VALUE
    private var outerRecordedBackdrop: Bitmap? = null
    private var outerRecordedWidth = 0
    private var outerRecordedHeight = 0
    private var outerRecordedSamplingBlocked = false
    private var messageInputId = 0
    private var messageInputRef = java.lang.ref.WeakReference<View>(null)
    private var chromeRoot = java.lang.ref.WeakReference<View>(null)
    private val messageInputRect = android.graphics.Rect()
    private fun messageComposerVisible(root: View?): Boolean {
        root ?: return false
        if (messageInputId == 0) {
            messageInputId = root.resources.getIdentifier("msg_et", "id", "com.ss.android.ugc.aweme")
        }
        if (messageInputId == 0) return false
        var input = messageInputRef.get()
        if (input == null || !input.isAttachedToWindow || input.rootView !== root) {
            input = root.findViewById<View>(messageInputId)
            messageInputRef = java.lang.ref.WeakReference(input)
        }
        return input != null && input.isShown && input.alpha > 0.01f &&
            input.getGlobalVisibleRect(messageInputRect) && !messageInputRect.isEmpty
    }
    override val blocksBackdropSampling: Boolean get() = pageController.shopPageActive
    override fun pauseBackdropWork(host: View): Boolean =
        (pageController.profilePageActive() || pageController.messageComposerVisible() ||
            DouyinSidebarPages.isVisible(host.rootView)) &&
            (!host.isShown || host.alpha <= 0.001f)

    // The shared host retains its outer RenderNode while the live view scene is
    // active. Douyin's PixelCopy bitmap is painted into that node by value, so
    // a new video frame must invalidate the node even though the view tree and
    // the host's ordinary backdrop bitmap have not changed. The indicator
    // records every frame independently; without this policy only it moves.
    override fun outerBackdropNeedsRecord(
        backdrop: Bitmap?, width: Int, height: Int, hasDisplayList: Boolean,
    ): Boolean = !hasDisplayList ||
        outerRecordedVideoEpoch != (videoSampler.snapshot()?.epoch ?: -1) ||
        outerRecordedBackdrop !== backdrop ||
        outerRecordedWidth != width || outerRecordedHeight != height ||
        outerRecordedSamplingBlocked != blocksBackdropSampling

    override fun onOuterBackdropRecorded(backdrop: Bitmap?, width: Int, height: Int) {
        outerRecordedVideoEpoch = videoSampler.snapshot()?.epoch ?: -1
        outerRecordedBackdrop = backdrop
        outerRecordedWidth = width
        outerRecordedHeight = height
        outerRecordedSamplingBlocked = blocksBackdropSampling
    }

    override fun draw(canvas: Canvas, frame: AdapterNavigationFrame) = renderer.draw(canvas, frame)
    override fun logDiagnostic(message: String) = pageController.logDiagnostic(message)
    override fun requestVideoBackdrop(host: View, pageAllowed: Boolean) =
        videoSampler.request(host, pageAllowed, blocksBackdropSampling || pageController.grouponPageActive)
    override fun videoBackdrop(): AppVideoBackdrop? = videoSampler.snapshot()
    override fun pageAllowsNavigation(root: View?): Boolean =
        !pageController.messageComposerVisible() && !pageController.profilePageActive() &&
            !DouyinSidebarPages.isVisible(root) && !commentSheetVisible(root)

    private fun commentSheetVisible(root: View?): Boolean =
        root?.let(DouyinCommentLayoutHooks::visibleSheet) != null

    private var nativeFeedRowHidden = false

    override fun skipNavigationExitAnimation(root: View?): Boolean =
        commentSheetVisible(root) || (nativeFeedRowHidden && pageAllowsNavigation(root))

    override fun drawForeground(
        canvas: Canvas,
        frame: AdapterNavigationFrame,
        selectionPath: Path,
        drawSource: () -> Unit,
    ): Boolean {
        renderer.drawForeground(canvas, frame, selectionPath, drawSource)
        return true
    }

    override fun forceNavigationBarImmersed(host: io.github.offlineglass.hook.GlassHostLayout) =
        !DouyinCommentLayoutHooks.requiresNativeNavigationFit(host.rootView)

    private var dwellSampleAt = -200L
    private var sampledHomeChannel: String? = null
    private var topBinding: DouyinTopBarBinding? = null
    private var collapsePage: FeedCollapsePage? = null
    private var gestureContent: java.lang.ref.WeakReference<View> = java.lang.ref.WeakReference(null)

    override fun feedCollapsePage(host: GlassHostLayout): FeedCollapsePage? {
        val root = host.rootView
        if (!pageAllowsNavigation(root) || nativeFeedRowHidden) return null
        val tab = host.adapterSelectedIndex
        if (tab != 0) return collapsePage(tab, null)
        val now = android.os.SystemClock.uptimeMillis()
        if (now - dwellSampleAt >= 200L) {
            dwellSampleAt = now
            sampledHomeChannel = runCatching {
                val binding = topBinding ?: DouyinTopBarBinding.shared(host.context.classLoader).also { topBinding = it }
                binding.state()?.current
            }.getOrNull() ?: sampledHomeChannel
        }
        return collapsePage(sampledHomeChannel ?: tab, host.config.douyinCollapseSeconds.coerceIn(15, 120) * 1_000L)
    }

    private fun collapsePage(key: Any, dwellMs: Long?): FeedCollapsePage {
        val cached = collapsePage
        if (cached?.key == key && cached.dwellMs == dwellMs) return cached
        return FeedCollapsePage(key, dwellMs).also { collapsePage = it }
    }

    override fun feedCollapseGestureScene(): View? = gestureContent.get()

    private var searchTarget: Boolean? = null
    private var searchProgress = 0f
    private var searchMotion: ValueAnimator? = null
    private var searchLayoutBase: AdapterBarLayout? = null
    private var searchLayoutProgress = -1f
    private var searchLayout: AdapterBarLayout? = null

    override fun onHostFrame(host: View) {
        val panel = host as? GlassHostLayout ?: return
        val config = panel.config
        if (!config.enabled || !config.douyinTopBar || !config.douyinDetachedSearch) {
            searchMotion?.cancel()
            searchMotion = null
            searchTarget = null
            return
        }
        val show = panel.adapterSelectedIndex == 0
        val previous = searchTarget
        if (show == previous) return
        searchTarget = show
        searchMotion?.cancel()
        val end = if (show) 1f else 0f
        if (previous == null || !panel.isShown || searchProgress == end) {
            searchMotion = null
            searchProgress = end
            panel.refreshAnimatedBarGeometry()
        } else {
            searchMotion = EdgeNavigationCollapse.animatePanels(searchProgress, end) {
                searchProgress = it
                panel.refreshAnimatedBarGeometry()
            }.also { it.start() }
        }
    }

    override fun animatedBarLayout(base: AdapterBarLayout?, width: Int, height: Int): AdapterBarLayout? {
        if (base?.actionIndex != DouyinTopBar.SEARCH_INDEX || searchTarget == null || searchProgress >= 1f) {
            return base
        }
        if (searchLayoutBase == base && searchLayoutProgress == searchProgress) return searchLayout
        val availableWidth = base.actionLeft + base.actionSize
        val mainWidth = availableWidth - (availableWidth - base.mainWidth) * searchProgress
        val actionSize = base.actionSize * searchProgress
        return base.copy(
            mainWidth = mainWidth,
            expandedMainWidth = mainWidth,
            actionLeft = availableWidth - actionSize,
            actionSize = actionSize,
            actionIndex = if (actionSize > 0f) base.actionIndex else -1,
        ).also {
            searchLayoutBase = base
            searchLayoutProgress = searchProgress
            searchLayout = it
        }
    }

    override fun performTap(host: View, source: ViewGroup?, index: Int, slotCount: Int): Boolean =
        index == DouyinTopBar.SEARCH_INDEX && (host as? GlassHostLayout)?.adapterSelectedIndex == 0 &&
            DouyinTopBar.openSearch(host.rootView)

    override fun onHostPreDraw(
        host: View,
        source: ViewGroup?,
        selected: () -> Int,
        enabled: Boolean,
        
        density: Float,
        barHeightPx: Int,
        surfaceColor: () -> Int,
    ) {
        // Freeze homepage reservations while the native drawer owns the
        // viewport. Visibility still uses the shared animated exit/entry path.
        val root = host.rootView
        val selectedTab = selected()
        // Use the existing native row visibility signal on the feed.
        nativeFeedRowHidden = source != null && source.isAttachedToWindow &&
            source.rootView === root && !source.isShown && selectedTab == 0
        if (chromeRoot.get() !== root) {
            chromeRoot = java.lang.ref.WeakReference(root)
            gestureContent = java.lang.ref.WeakReference(root.findViewById(android.R.id.content))
            sampledHomeChannel = null
            dwellSampleAt = -200L
            DouyinCommentLayoutHooks.markHome(root)
        }
        if (enabled) DouyinTopBar.recoverAttachedRow(root)
        (host as? io.github.offlineglass.hook.GlassHostLayout)?.let(DouyinTopBar::observeBottomHost)
        if (!DouyinSidebarPages.isVisible(root)) pageController.update(host, barHeightPx, selectedTab)
    }

    override fun onHostDetached() {
        searchMotion?.cancel()
        searchMotion = null
        searchTarget = null
        nativeFeedRowHidden = false
        DouyinBottomDecorations.restore(chromeRoot.get())
        pageController.dispose()
        videoSampler.dispose()
    }
}


