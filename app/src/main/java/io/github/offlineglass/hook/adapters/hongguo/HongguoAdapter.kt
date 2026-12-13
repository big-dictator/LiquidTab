package io.github.offlineglass.hook.adapters.hongguo

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import io.github.offlineglass.hook.GlassHostLayout
import io.github.offlineglass.hook.NavigationCandidate
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.hook.adapters.AdapterBarLayout
import io.github.offlineglass.hook.adapters.AdapterNavigationFrame
import io.github.offlineglass.hook.adapters.AppNavigationState
import io.github.offlineglass.hook.adapters.TargetAdapter
import io.github.offlineglass.hook.compat.callbacks.XC_LoadPackage
import io.github.offlineglass.hook.navigation.FeedCollapsePage
import io.github.offlineglass.targets.TargetSpec
import java.lang.reflect.Method
import java.lang.reflect.Modifier

internal object HongguoAdapter : TargetAdapter {
    override val key = "hongguo"
    override val usesShortVideoTint = true
    override fun absoluteBarOpacity(config: GlassConfig): Float? =
        config.shortVideoBarOpacity.takeIf { !config.glassmioEnabled || config.hasShortVideoTint }
    override val ownsNavigationFinding = true
    override val ownsNavigationTap = true
    override val ownsNavigationDrawing = true
    override val skipNavigationSnapshot = true
    override val suppressPlatformElevation = true
    override val nativeSelectionReliable = true
    override val recheckNavigationBindingOnLayout = true
    override val simpleSceneVisibilityAnimation = true
    override val preserveNativeSourceMetrics = true
    override val foregroundNavigationOverSelection = true
    override val usesNavigationOpticalMix = true
    override val drawsNavigationInOptics = true
    override val foregroundUsesRenderedSelectionOutline = true
    override val foregroundRequiresSubmittedIndicatorArtwork = true
    override val retainsExistingBackdropRenderNode = true
    override val reuseSettledCollapseScene = true
    override val hasPerFrameScene = true
    override val updatesSceneDuringTapTransition = true
    override fun pageFeedCollapseEnabled(config: GlassConfig) = config.feedScrollCollapse
    private data class DetachedGeometry(val width: Int, val height: Int, val density: Float, val slots: Int, val mask: Int)
    private var detachedGeometry: DetachedGeometry? = null
    private var detachedLayout: AdapterBarLayout? = null

    override fun normalizeConfig(config: GlassConfig): GlassConfig =
        config.copy(customAccentEnabled = true, customAccentColor = HONGGUO_BRAND_ACCENT)

    override fun onConfigurationReady(context: Context, param: XC_LoadPackage.LoadPackageParam) {
        HongguoVideoTexture.install(context, param.classLoader)
    }

    private fun detachedSearchEnabled(config: GlassConfig): Boolean =
        config.hongguoDetachedSearch

    override fun hostWidthSlotCount(slots: Int, config: GlassConfig): Int =
        if (detachedSearchEnabled(config) && slots in 3..4) 5 else slots

    override fun barLayout(config: GlassConfig, width: Int, height: Int, density: Float, slots: Int): AdapterBarLayout? {
        if (!detachedSearchEnabled(config) || height <= 0) return null
        val actionLeft = width - height.toFloat()
        val mainWidth = actionLeft - 12f * density
        if (mainWidth <= 0f) return null
        val key = detachedGeometry
        if (key?.width == width && key.height == height && key.density == density &&
            key.slots == slots && key.mask == config.hiddenMask
        ) return detachedLayout
        val indices = (0 until slots).filter { config.hiddenMask and (1 shl it) == 0 }
        detachedGeometry = DetachedGeometry(width, height, density, slots, config.hiddenMask)
        return indices.takeIf { it.isNotEmpty() }?.let {
            AdapterBarLayout(
                mainWidth, actionLeft, height.toFloat(), HongguoTopBars.SEARCH_INDEX, it,
                localActionOptics = true, localMainOptics = true,
                indicatorPressSlots = 5,
            )
        }.also { detachedLayout = it }
    }

    // Public, semantically named accessors from the native bar and button interface.
    // Their result must still own the actual children in the host's slot order.
    private val rowAccessors = mutableMapOf<Class<*>, Method?>()
    private val buttonAccessors = mutableMapOf<Class<*>, Method?>()
    private val tabTypeAccessors = mutableMapOf<Class<*>, Method?>()

    override fun findNavigation(root: View, spec: TargetSpec): NavigationCandidate? {
        val queue = ArrayDeque<Pair<View, Int>>()
        queue.add(root to 0)
        var result: NavigationCandidate? = null
        var budget = 4096
        while (queue.isNotEmpty() && budget-- > 0) {
            val (view, depth) = queue.removeFirst()
            if (view !is ViewGroup || !view.isShown) continue
            val cells = cells(view)
            if (cells != null && selectedIndex(cells) != null &&
                view.width >= root.width * .65f && view.height in 1..(root.height / 5)
            ) {
                if (result != null) return null
                result = NavigationCandidate(view, cells.size, 1000)
            }
            if (depth < 16) {
                for (index in 0 until view.childCount) queue.add(view.getChildAt(index) to depth + 1)
            }
        }
        return result.takeIf { queue.isEmpty() }
    }

    override fun acceptsNavigationSource(navigation: ViewGroup): Boolean = cells(navigation) != null

    override fun estimateSlotCount(group: ViewGroup, spec: TargetSpec): Int? = cells(group)?.size

    override fun createNavigationState(context: Context): AppNavigationState = HongguoNavigationState()

    internal fun isNativeRow(row: ViewGroup): Boolean =
        generateSequence(row as View?) { it.parent as? View }.take(5).any {
            it.javaClass.name == "com.dragon.read.widget.BottomTabFrameLayout"
        } && row.javaClass.name == "com.dragon.read.widget.BottomTabBarLayout"

    internal fun cells(row: ViewGroup): List<View>? {
        if (row.childCount !in targetSpec.preferredSlots || !row.isAttachedToWindow) return null
        val buttons = buttons(row)
        val native = isNativeRow(row)
        if (!native && buttons?.size != row.childCount) return null
        val cells = List(row.childCount, row::getChildAt)
        for ((index, cell) in cells.withIndex()) {
            if (!cell.isClickable || cell.width <= 0 || cell.height <= 0 ||
                (index > 0 && cells[index - 1].right > cell.left)) return null
            val button = buttons?.getOrNull(index)?.let(::buttonView)
            if (button !== cell) {
                if (!native || HongguoNavigationArtwork.title(cell) == null) return null
                if (button != null && button.isAttachedToWindow &&
                    generateSequence(button.parent) { it.parent }.none { it === cell }) return null
            }
        }
        return cells
    }

    internal fun pageRoles(row: ViewGroup, cells: List<View>): List<HongguoPage?>? {
        val buttons = buttons(row).orEmpty()
        if (buttons.size != cells.size || cells.indices.any { buttons[it]?.let(::buttonView) !== cells[it] })
            return cells.map { HongguoPage.fromNativeLabel(HongguoNavigationArtwork.title(it)?.text?.toString()) }
        val roles = buttons.mapIndexed { index, button ->
            if (button == null || buttonView(button) !== cells[index]) return null
            val getter = tabTypeAccessors.getOrPutNullable(button.javaClass) {
                runCatching {
                    button.javaClass.methods.singleOrNull {
                        !Modifier.isStatic(it.modifiers) && it.parameterCount == 0 && it.returnType.isEnum &&
                            it.returnType.name == "com.dragon.read.rpc.model.BottomTabBarItemType"
                    }?.apply { isAccessible = true }
                }.getOrNull()
            }
            val type = runCatching { getter?.invoke(button) as? Enum<*> }.getOrNull()
            HongguoPage.fromNativeType(type?.name)
                ?: HongguoPage.fromNativeLabel(HongguoNavigationArtwork.title(cells[index])?.text?.toString())
        }
        return roles.takeIf { it.filterNotNull().distinct().size == it.count { role -> role != null } }
    }

    private fun buttons(row: ViewGroup): List<*>? {
        val method = accessor(rowAccessors, row.javaClass, "getTabButtonList", List::class.java) ?: return null
        return runCatching { method.invoke(row) as? List<*> }.getOrNull()
    }

    private fun buttonView(button: Any): View? {
        val method = accessor(buttonAccessors, button.javaClass, "getView", View::class.java) ?: return null
        return runCatching { method.invoke(button) as? View }.getOrNull()
    }

    private fun accessor(
        cache: MutableMap<Class<*>, Method?>,
        type: Class<*>,
        name: String,
        result: Class<*>,
    ): Method? {
        return cache.getOrPutNullable(type) {
            runCatching {
                type.getMethod(name).takeIf { result.isAssignableFrom(it.returnType) }
                    ?.apply { isAccessible = true }
            }.getOrNull()
        }
    }

    private inline fun MutableMap<Class<*>, Method?>.getOrPutNullable(
        type: Class<*>, resolve: () -> Method?,
    ): Method? {
        if (!containsKey(type)) this[type] = resolve()
        return this[type]
    }

    internal fun selectedIndex(cells: List<View>): Int? =
        cells.indices.singleOrNull { hasSelectedArtwork(cells[it], 3) }

    private fun hasSelectedArtwork(view: View, remainingDepth: Int): Boolean {
        if (view.visibility != View.VISIBLE) return false
        if ((view is TextView || view is ImageView || view.isClickable) && view.isSelected) return true
        if (view !is ViewGroup || remainingDepth == 0) return false
        return (0 until view.childCount).any { hasSelectedArtwork(view.getChildAt(it), remainingDepth - 1) }
    }
}

private class HongguoNavigationState : AppNavigationState {
    private val playback = HongguoPlaybackLayout()
    private val pageViewport = HongguoPageViewport()
    private val backdrop = HongguoBackdrop()
    private val artwork = HongguoNavigationArtwork()
    private val actionBounds = RectF()
    private var topBar: HongguoTopBar? = null
    private val transparent = ColorDrawable(Color.TRANSPARENT)
    private var row: ViewGroup? = null
    private var tabs: List<View>? = null
    private var pages: List<HongguoPage?>? = null
    private var publishedLabels = emptyList<String>()
    private var nextPageProbe = 0L
    private var detachedLayoutActive: Boolean? = null
    private var collapsePage: FeedCollapsePage? = null
    private var nativeIndex: Int? = null
    private var previousTapIndex: Int? = null
    private var selectionAcknowledgementUntil = 0L
    private var chromeSource: ViewGroup? = null
    private var chrome: FrameLayout? = null
    private var nativeBackground: Drawable? = null
    private var touchHost: GlassHostLayout? = null
    private var touchSource: ViewGroup? = null

    private fun boundTabs(source: ViewGroup?, slotCount: Int): List<View>? {
        if (source?.isAttachedToWindow != true) return null
        val cached = tabs
        if (source === row && cached != null && cached.size == source.childCount &&
            cached.size == slotCount && cached.indices.all { source.getChildAt(it) === cached[it] }
        ) return cached
        // Never discard artwork on an intermediate layout or dispatch via stale cells.
        val fresh = HongguoAdapter.cells(source)?.takeIf { it.size == slotCount } ?: return null
        adopt(source, fresh)
        return fresh
    }

    private fun adopt(source: ViewGroup, fresh: List<View>) {
        row = source
        tabs = fresh
        updateTabLabels(source, fresh)
        nextPageProbe = 0L
        nativeIndex = HongguoAdapter.selectedIndex(fresh)
        previousTapIndex = null
    }

    // The window router and native row guard own touch suppression. Recursively
    // rewriting clickable would invalidate the native button contract.
    override fun setNativeBarTouchable(view: View?, touchable: Boolean) =
        view != null && (view === row || view === touchSource)

    private fun updateTabLabels(source: ViewGroup, cells: List<View>?) {
        pages = cells?.let { HongguoAdapter.pageRoles(source, it) }
        artwork.bind(cells, pages)
        val labels = cells?.map { cell ->
            HongguoNavigationArtwork.title(cell)?.text?.toString()?.trim()
                ?.takeIf { it.isNotEmpty() } ?: return
        } ?: return
        if (labels == publishedLabels || labels.distinct().size != labels.size) return
        publishedLabels = labels
        val context = source.context.applicationContext
        java.util.concurrent.ForkJoinPool.commonPool().execute {
            val contract = io.github.offlineglass.config.ConfigContract
            runCatching {
                context.contentResolver.call(contract.URI, contract.METHOD_REPORT_NAVIGATION,
                    context.packageName, android.os.Bundle().apply {
                        putStringArrayList(contract.KEY_NAVIGATION_LABELS, ArrayList(labels))
                    })
            }
        }
    }

    override fun resolveSelectedIndex(source: ViewGroup?, slotCount: Int): Int? {
        val selected = boundTabs(source, slotCount)?.let(HongguoAdapter::selectedIndex)
        if (selected != null) nativeIndex = selected
        return selected
    }

    private fun currentPage(): HongguoPage? = nativeIndex?.let { pages?.getOrNull(it) }

    override fun surfaceTintFraction(): Float = if (currentPage() == HongguoPage.HOME) 0f else 1f

    override fun feedCollapsePage(host: GlassHostLayout): FeedCollapsePage? {
        val page = currentPage() ?: return null
        val key = if (page == HongguoPage.HOME) topBar?.activeChannelTitle() ?: page else page
        val delay = if (page == HongguoPage.HOME) host.config.hongguoCollapseSeconds * 1_000L else null
        val cached = collapsePage
        if (cached?.key == key && cached.dwellMs == delay) return cached
        return FeedCollapsePage(key, delay).also { collapsePage = it }
    }

    override fun feedCollapseGestureScene(): View? = topBar?.nativeBackdrop()

    override fun feedCircleArtworkReady() = artwork.ready

    override fun feedCollapseCompactLabelWidth(scaledDensity: Float, english: Boolean): Float? =
        artwork.compactLabelWidth(scaledDensity, english)

    override fun performTap(host: View, source: ViewGroup?, index: Int, slotCount: Int): Boolean {
        if (io.github.offlineglass.BuildConfig.DEBUG) android.util.Log.i("LiquidTab.Hongguo",
            "release=$index slots=$slotCount source=${source?.childCount} bound=${tabs?.size} drawer=${topBar?.drawerOpen}")
        if (topBar?.drawerOpen == true) return false
        if (index == HongguoTopBars.SEARCH_INDEX)
            return HongguoSearchNavigation.open(host.context, currentPage(), topBar)
        val cell = boundTabs(source, slotCount)?.getOrNull(index)?.takeIf { it.isShown && it.isEnabled }
            ?: return false
        val previous = nativeIndex?.takeUnless { it == index }
        previousTapIndex = previous
        selectionAcknowledgementUntil = SystemClock.uptimeMillis() + 300L
        return cell.performClick().also {
            if (!it) previousTapIndex = null
            if (io.github.offlineglass.BuildConfig.DEBUG) android.util.Log.d("LiquidTab.Hongguo",
                "target=$index slots=$slotCount page=${currentPage()} artwork=${artwork.ready} click=$it")
        }
    }

    override fun acceptNativeNavigationSelection(index: Int, now: Long): Boolean? {
        val previous = previousTapIndex ?: return null
        if (index == previous && now < selectionAcknowledgementUntil) return false
        previousTapIndex = null
        return null
    }

    override fun onHostWindowFocusChanged(hasFocus: Boolean) {
        if (!hasFocus) previousTapIndex = null
    }

    override fun hostPageAllowsNavigation(host: GlassHostLayout, root: View?): Boolean? =
        if (topBar?.drawerOpen == true) false else null

    override fun allowsHostTouch(): Boolean = topBar?.allowsBottomNavigationInput() != false

    override val allowsSoftwareBackdropCapture = false

    override fun resolveBackdropScene(host: View): View? = backdrop.resolve(host, topBar?.nativeBackdrop())

    override fun skipLiveBackdrop(selectedIndex: Int): Boolean = topBar?.nativeBackdrop() == null

    override fun canReuseLiveBackdrop(selectedIndex: Int): Boolean = backdrop.canReuse(topBar?.nativeBackdrop())

    override fun onLiveBackdropRecorded(selectedIndex: Int) = backdrop.recorded()

    override fun pauseBackdropWork(host: View): Boolean = topBar?.drawerOpen == true

    override val readyForDrawing: Boolean get() = artwork.ready

    override fun draw(canvas: Canvas, frame: AdapterNavigationFrame) =
        artwork.draw(canvas, frame, currentPage() == HongguoPage.HOME, nativeIndex)

    override fun navigationOpticalMixEnabled() = artwork.ready

    override fun drawForeground(
        canvas: Canvas,
        frame: AdapterNavigationFrame,
        selectionPath: Path,
        drawSource: () -> Unit,
    ): Boolean {
        val mix = frame.navigationOpticalMix
        if (mix <= 0f || selectionPath.isEmpty) return false
        val outside = canvas.save()
        canvas.clipOutPath(selectionPath)
        try { drawSource() } finally { canvas.restoreToCount(outside) }
        if (mix < 1f) {
            val inside = canvas.save()
            canvas.clipPath(selectionPath)
            canvas.saveLayerAlpha(null, ((1f - mix) * 255f).toInt())
            try { drawSource() } finally { canvas.restoreToCount(inside) }
        }
        return true
    }

    override fun onTapSucceeded(requestRefresh: (Long) -> Unit) {
        requestRefresh(0L)
        requestRefresh(80L)
        if (previousTapIndex != null) requestRefresh(300L)
    }

    override fun onHostPreDraw(
        host: View, source: ViewGroup?, selected: () -> Int, enabled: Boolean,
        density: Float, barHeightPx: Int, surfaceColor: () -> Int,
    ) {
        val glass = host as? GlassHostLayout ?: return
        update(glass, source)
    }

    override fun onHostPreDrawDuringTapTransition(host: View) {
        val glass = host as? GlassHostLayout ?: return
        update(glass, glass.adapterNavigationSource)
    }

    private fun update(glass: GlassHostLayout, source: ViewGroup?) {
        val content = glass.parent as? FrameLayout ?: return
        if (touchHost !== glass || touchSource !== source) {
            if (touchHost !== glass) touchHost?.let(HongguoSliderTouch::unbind)
            touchHost = glass
            touchSource = source
            HongguoSliderTouch.bind(glass)
        }
        if (source != null) {
            if (source.childCount != glass.adapterSlotCount) {
                val fresh = HongguoAdapter.cells(source) ?: return
                val actual = HongguoAdapter.selectedIndex(fresh) ?: return
                adopt(source, fresh)
                glass.updateAdapterSlotCount(fresh.size, actual)
                glass.refreshAdapterDerivedConfig()
            } else {
                resolveSelectedIndex(source, glass.adapterSlotCount)
            }
        }
        val top = topBar?.takeIf { it.ownsContent(content) }
            ?: HongguoTopBars.forContent(content).also { topBar = it }
        if ((currentPage() == null || !artwork.ready) && source != null) {
            val now = SystemClock.uptimeMillis()
            if (now >= nextPageProbe) {
                nextPageProbe = now + 300L
                boundTabs(source, glass.adapterSlotCount)?.let { updateTabLabels(source, it) }
            }
        }
        val page = currentPage()
        val mayShowFeed = page == null || page == HongguoPage.HOME
        top.update(glass, mayShowFeed)
        val detached = glass.config.enabled && glass.config.hongguoDetachedSearch
        if (detachedLayoutActive != detached) {
            detachedLayoutActive = detached
            glass.refreshAdapterDerivedConfig()
        }
        val scene = top.nativeBackdrop()
        if (!glass.config.enabled) playback.clear()
        else if (mayShowFeed && !top.drawerOpen && glass.hasWindowFocus()) {
            playback.update(glass, source, scene, top.activeChannelTitle())
        }
        if (!glass.config.enabled) {
            restoreChrome()
            pageViewport.clear()
            return
        }
        if (source != null && (source !== chromeSource || chrome?.isAttachedToWindow != true)) {
            val nextFrame = generateSequence(source.parent as? View) { it.parent as? View }
                .take(4).filterIsInstance<FrameLayout>().firstOrNull {
                    it.javaClass.name == "com.dragon.read.widget.BottomTabFrameLayout"
                }
            if (nextFrame != null) {
                if (chrome !== nextFrame) restoreChrome()
                chromeSource = source
                chrome = nextFrame
            }
        }
        val frame = chrome?.takeIf { it.isAttachedToWindow } ?: return
        if (frame.background !== transparent && frame.background != null) {
            nativeBackground = frame.background
            frame.background = transparent
        }
        val selected = nativeIndex ?: glass.adapterSelectedIndex
        if (scene is ViewGroup && page != null && page != HongguoPage.HOME &&
            glass.barVisibilityTarget && !top.drawerOpen
        ) {
            pageViewport.update(scene, frame, selected)
        } else if (page == HongguoPage.HOME) pageViewport.clear()
    }

    override fun drawAppBadgeOverlay(canvas: Canvas, host: View, contentScale: Float) {
        val glass = host as? GlassHostLayout ?: return
        if (glass.drawingNavigationForIndicatorOptics) return
        if (!glass.adapterDetachedActionBounds(actionBounds)) return
        HongguoTopGlyph.search(
            canvas, actionBounds.centerX(), actionBounds.centerY(),
            host.resources.displayMetrics.density * (actionBounds.height() / glass.height.coerceAtLeast(1)),
            if (surfaceTintFraction() == 0f || glass.isDarkGlass()) Color.WHITE else Color.rgb(70, 70, 73),
        )
    }

    private fun restoreChrome() {
        chrome?.takeIf { it.background === transparent }?.background = nativeBackground
        chrome = null
        chromeSource = null
        nativeBackground = null
    }

    override fun onHostDetached() {
        touchHost?.let(HongguoSliderTouch::unbind)
        touchHost = null
        touchSource = null
        playback.clear()
        pageViewport.clear()
        artwork.bind(null, null)
        backdrop.clear()
        restoreChrome()
        topBar = null
        row = null
        tabs = null
        pages = null
        detachedLayoutActive = null
        collapsePage = null
        nativeIndex = null
        previousTapIndex = null
    }

    override fun dispose() = onHostDetached()
}
