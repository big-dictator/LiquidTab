package io.github.offlineglass.hook.adapters.douyin

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Path
import android.view.View
import android.view.ViewGroup
import io.github.offlineglass.hook.adapters.AdapterNavigationFrame
import io.github.offlineglass.hook.adapters.AppNavigationState
import io.github.offlineglass.hook.adapters.AppVideoBackdrop
import io.github.offlineglass.hook.GlassHostLayout
import io.github.offlineglass.hook.navigation.FeedCollapsePage

/** All per-host Douyin navigation and page state lives with the Douyin adapter. */
internal class DouyinNavigationState(context: Context) : AppNavigationState {
    override val reserveContactHairline = true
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
    override fun glasmioArtworkNormal(index: Int, dark: Boolean) = renderer.normalTint(index, dark)
    override fun glasmioArtworkAccent(index: Int, dark: Boolean) = renderer.selectedTint(index, dark)
    private val pageController = DouyinPageController(context)
    private val videoSampler = DouyinVideoSampler(context, pageController::logDiagnostic)
    private var outerRecordedVideoEpoch = Int.MIN_VALUE
    private var outerRecordedBackdrop: Bitmap? = null
    private var outerRecordedWidth = 0
    private var outerRecordedHeight = 0
    private var outerRecordedSamplingBlocked = false
    private var chromeRoot = java.lang.ref.WeakReference<View>(null)
    override val blocksBackdropSampling: Boolean get() = pageController.shopPageActive
    override fun pauseBackdropWork(host: View): Boolean =
        (!host.isShown || host.alpha <= 0.001f) &&
            (commentSheetVisible(host.rootView) || pageController.profilePageActive() ||
                pageController.messageComposerVisible(host.rootView) || DouyinSidebarPages.isVisible(host.rootView))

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
        !pageController.messageComposerVisible(root) && !pageController.profilePageActive() &&
            !DouyinSidebarPages.isVisible(root) && !commentSheetVisible(root)

    private fun commentSheetVisible(root: View?): Boolean =
        root?.let(DouyinCommentLayoutHooks::visibleSheet) != null

    private var nativeFeedRowHidden = false

    override fun skipNavigationExitAnimation(root: View?): Boolean =
        pageController.messageComposerVisible(root) || commentSheetVisible(root) ||
            (nativeFeedRowHidden && pageAllowsNavigation(root))

    override fun consumeImmediateNavigationEntrance(root: View?): Boolean =
        root?.let(DouyinChatInsets::consumeImmediateEntrance) == true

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
        !pageController.requiresNativeNavigationFit(host.rootView)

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
        return FeedCollapsePage(key, dwellMs, collapseOnScroll = true).also { collapsePage = it }
    }

    override fun feedCollapseGestureScene(): View? = gestureContent.get()

    override fun onHostFrame(host: View) {
        val panel = host as? GlassHostLayout ?: return
        if (panel.config.enabled && !commentSheetVisible(host.rootView)) {
            pageController.updateMessageViewport(panel)
        }
    }

    override fun performTap(host: View, source: ViewGroup?, index: Int, slotCount: Int): Boolean {
        if (index != DouyinTopBar.SEARCH_INDEX || host !is GlassHostLayout ||
            !host.config.enabled || !host.config.douyinDetachedSearch) return false
        return when (host.adapterSelectedIndex) {
            0, 1 -> DouyinTopBar.openSearch(host.rootView)
            3 -> DouyinPageSearch.open(host.rootView, messages = true)
            4 -> DouyinPageSearch.open(host.rootView, messages = false) || DouyinTopBar.openSearch(host.rootView)
            else -> false
        }
    }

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
            (host as? GlassHostLayout)?.let(pageController::bindMessageHandoff)
            gestureContent = java.lang.ref.WeakReference(root.findViewById(android.R.id.content))
            sampledHomeChannel = null
            dwellSampleAt = -200L
            DouyinCommentLayoutHooks.markHome(root)
        }
        if (commentSheetVisible(root)) return
        if (enabled) DouyinTopBar.recoverAttachedRow(root)
        (host as? io.github.offlineglass.hook.GlassHostLayout)?.let(DouyinTopBar::observeBottomHost)
        if (!DouyinSidebarPages.isVisible(root)) pageController.update(host, barHeightPx)
    }

    override fun onHostDetached() {
        nativeFeedRowHidden = false
        DouyinBottomDecorations.restore(chromeRoot.get())
        pageController.dispose()
        videoSampler.dispose()
    }
}


