package io.github.offlineglass.hook.adapters.apple_classical

import android.app.Application
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.hook.HookConfigReader
import io.github.offlineglass.hook.GlassHostLayout
import io.github.offlineglass.hook.NavigationCandidate
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import io.github.offlineglass.hook.compat.callbacks.XC_LoadPackage
import io.github.offlineglass.hook.adapters.AdapterNavigationFrame
import io.github.offlineglass.hook.adapters.AppNavigationState
import io.github.offlineglass.hook.adapters.TargetAdapter
import io.github.offlineglass.targets.AdapterSource
import io.github.offlineglass.targets.TargetSpec
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import kotlin.math.roundToInt

internal val targetSpec = TargetSpec(
    key = "apple_classical",
    packageName = "com.apple.android.music.classical",
    displayName = "Apple Music 古典乐",
    source = AdapterSource.DEDICATED,
    activityHints = setOf("com.apple.android.music.classical.app.MainActivity"),
    preferredSlots = 3..3,
    defaultAccentColor = 0xFF0088FF.toInt(),
)

internal object AppleClassicalAdapter : TargetAdapter {
    override val key = targetSpec.key
    override val ownsNavigationFinding = true
    override val ownsNavigationDrawing = true
    override val ownsNavigationTap = true
    override val hasPerFrameScene = true
    override val managesNavigationSourceAppearance = true
    override val skipNavigationSnapshot = true
    override val nativeSelectionReliable = true
    override val commitSelectionAfterTap = true
    override val recheckNavigationBindingOnLayout = true
    override val usesContentDarkMode = true
    override val observeWindowTouches = true
    override fun onWindowTouch(host: View, event: android.view.MotionEvent) {
        ((host as? GlassHostLayout)?.appNavigationState as? State)?.observe(event)
    }
    override fun hostWidthSlotCount(slots: Int, config: GlassConfig): Int = if (slots == 3) 5 else slots

    override val accentColor get() = ClassicalAccent.color

    private val sessions = WeakHashMap<FrameLayout, WeakReference<Source>>()

    override fun installBootstrapHooks(param: XC_LoadPackage.LoadPackageParam) {
        if (param.processName != targetSpec.packageName) return
        XposedBridge.hookAllMethods(Application::class.java, "attach", object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                val app = param.thisObject as? Application ?: return
                ClassicalAccent.install(app)
            }
        })
    }

    override fun onConfigurationReady(context: Context, param: XC_LoadPackage.LoadPackageParam) {
        HookConfigReader.startupSnapshot(targetSpec.packageName)?.let(ClassicalAccent::update)
        ClassicalFeedViewport.install(context, param.classLoader)
        ClassicalPlayerTypography.install(context, param.classLoader)
        ClassicalMainInsets.install(context, param.classLoader)
    }

    override fun acceptPushedConfig(config: GlassConfig): Boolean {
        ClassicalAccent.update(config)
        return true
    }

    override fun findNavigation(root: View, spec: TargetSpec): NavigationCandidate? {
        val content = root.findViewById<View>(android.R.id.content) as? FrameLayout ?: return null
        val source = sessions[content]?.get()?.takeIf { it.parent === content }
            ?: Source(content).also {
                content.addView(it, FrameLayout.LayoutParams(1, 1))
                sessions[content] = WeakReference(it)
            }
        source.refresh()
        return if (source.ready && source.width > 1) NavigationCandidate(source, 3, 1000) else null
    }

    override fun acceptsNavigationSource(navigation: ViewGroup) = navigation is Source
    override fun estimateSlotCount(group: ViewGroup, spec: TargetSpec): Int? =
        if (group is Source && group.ready) 3 else null

    override fun createNavigationState(context: Context, host: GlassHostLayout): AppNavigationState = State(host)

    private data class Artwork(val icon: Drawable, val label: String)

    private class Source(private val content: FrameLayout) : FrameLayout(content.context) {
        private var lastRead = -1L
        var row: ClassicalNavigationSemantics.Row? = null
            private set
        var native: ClassicalNavigationDraw.Binding? = null
            private set
        var artwork: List<Artwork> = emptyList()
            private set
        val ready get() = row != null && native != null && artwork.size == 3 && isAttachedToWindow

        init {
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            isClickable = false
            alpha = 0f
        }

        fun refresh(force: Boolean = false) {
            val now = SystemClock.uptimeMillis()
            if (!force && lastRead >= 0L && now - lastRead < 280L) return
            lastRead = now
            val next = ClassicalNavigationSemantics.find(content)
            val previous = row
            if (next == null || next.owner !== previous?.owner ||
                next.branchId != previous.branchId || next.tabs.map { it.virtualId } != previous.tabs.map { it.virtualId }) {
                setMask(false)
                native = next?.let(ClassicalNavigationDraw::bind)
                if (next != null && native == null) {
                    XposedBridge.log("[LiquidTab][Classical] navigation draw rejected: ${ClassicalNavigationDraw.trace}")
                }
            }
            row = next
            if (next == null) return
            if (artwork.isEmpty()) artwork = next.tabs.mapNotNull { load(it.tag) }
                .takeIf { it.size == 3 }.orEmpty()
            val origin = IntArray(2).also(content::getLocationOnScreen)
            val bounds = next.bounds
            val params = layoutParams as FrameLayout.LayoutParams
            if (params.width != bounds.width() || params.height != bounds.height() ||
                params.leftMargin != bounds.left - origin[0] || params.topMargin != bounds.top - origin[1]) {
                params.width = bounds.width()
                params.height = bounds.height()
                params.leftMargin = bounds.left - origin[0]
                params.topMargin = bounds.top - origin[1]
                layoutParams = params
            }
        }

        fun setMask(value: Boolean): Boolean = native?.setMasked(value) == true

        private fun load(tag: String): Artwork? = runCatching {
            val name = tag.removePrefix("navigation_")
            val pack = targetSpec.packageName
            val iconId = resources.getIdentifier("ic_tab_$name", "drawable", pack)
            val labelId = resources.getIdentifier(tag, "string", pack)
            Artwork(requireNotNull(context.getDrawable(iconId)).mutate(), resources.getString(labelId))
        }.getOrNull()

        override fun onDetachedFromWindow() {
            setMask(false)
            row = null
            native = null
            super.onDetachedFromWindow()
        }
    }

    private class State(private val host: GlassHostLayout) : AppNavigationState {
        private val player = ClassicalMiniPlayer(host)
        private val topBar = ClassicalTopBar(host)
        private val compact = ClassicalCompactNavigation(host, ::drawCompactIcon, ::clickCompact)
        private val iconPoses = Array(3) { IconPose() }
        private var currentTab = 0
        private var searchTab = 2
        private var pendingSelection = -1
        private var pendingUntil = 0L
        private var selectionProbe = 0
        private var sampleTime = -1L
        private var sampledRow: ClassicalNavigationSemantics.Row? = null
        private var sampledIndex: Int? = null
        private var lastObservedIndex: Int? = null

        private class IconPose(var x: Float = 0f, var y: Float = 0f, var size: Float = 0f, var color: Int = Color.BLACK)

        private fun drawCompactIcon(canvas: Canvas, search: Boolean, x: Float, y: Float, size: Int, progress: Float) {
            val index = if (search) searchTab else currentTab
            val icon = source?.artwork?.getOrNull(index)?.icon ?: return
            val pose = iconPoses.getOrNull(index) ?: return
            if (pose.size <= 0f) return
            val centerX = pose.x + (x - pose.x) * progress
            val centerY = pose.y + (y - pose.y) * progress
            val width = pose.size + (size * .45f - pose.size) * progress
            val half = width / 2f
            icon.setTint(pose.color)
            icon.setBounds((centerX - half).roundToInt(), (centerY - half).roundToInt(),
                (centerX + half).roundToInt(), (centerY + half).roundToInt())
            icon.draw(canvas)
        }

        private fun clickCompact(search: Boolean) {
            player.expand()
            if (!search) return
            val current = source ?: return
            dispatch(current, searchTab)
        }

        override fun allowsHostTouch() = compact.fraction < .65f
        override fun pauseBackdropWork(host: View) = compact.fraction >= 1f
        override fun selectionOpticalFraction() = 1f - compact.fraction
        fun observe(event: android.view.MotionEvent) = player.observe(event)
        private var source: Source? = null
        private var ownsBranch = false
        private val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
        override val readyForDrawing get() = ownsBranch && source?.ready == true

        override fun onHostPreDraw(host: View, source: ViewGroup?, selected: () -> Int, enabled: Boolean,
                                   density: Float, barHeightPx: Int, surfaceColor: () -> Int) {
            val current = source as? Source
            if (current !== this.source) this.source?.setMask(false)
            this.source = current
            if (enabled) current?.refresh()
            ownsBranch = enabled && current?.ready == true && current.setMask(true)
            if (!ownsBranch) current?.setMask(false)
            if (ownsBranch && current != null) {
                val row = current.row
                val tabs = row?.tabs.orEmpty()
                val live = resolveSelectedIndex(current, tabs.size)
                if (live != null && live != lastObservedIndex) {
                    lastObservedIndex = live
                    host.postInvalidateOnAnimation()
                }
                val selectedTab = pendingSelection.takeIf { pendingUntil > SystemClock.uptimeMillis() && it >= 0 }
                    ?: live ?: selected()
                searchTab = tabs.indexOfFirst { it.tag == "navigation_search" }.takeIf { it >= 0 } ?: 2
                currentTab = if (selectedTab == searchTab) tabs.indexOfFirst { it.tag == "navigation_home" }.coerceAtLeast(0)
                    else selectedTab
                player.update(current.native, row)
                topBar.update(current.native, row, barHeightPx, player.compactHeight)
                compact.update(player.progress, player.compactHeight, row?.owner,
                    current.artwork.getOrNull(currentTab)?.label, current.artwork.getOrNull(searchTab)?.label)
            } else {
                topBar.clear()
                player.clear()
                compact.clear()
            }
        }

        override fun pageAllowsNavigation(root: View?) = readyForDrawing
        override fun resolveSelectedIndex(source: ViewGroup?, slotCount: Int): Int? {
            val current = source as? Source ?: return null
            val row = current.row ?: return null
            val now = SystemClock.uptimeMillis()
            if (sampledRow !== row || now - sampleTime >= 16L) {
                sampleTime = now
                sampledRow = row
                sampledIndex = runCatching(row::liveSelection).getOrNull()
            }
            return sampledIndex
        }

        override fun acceptNativeNavigationSelection(index: Int, now: Long): Boolean {
            if (pendingSelection < 0) return true
            if (index != pendingSelection && now < pendingUntil) return false
            pendingSelection = -1
            return true
        }

        private fun dispatch(current: Source, index: Int): Boolean {
            if (current.row?.select(index) != true) return false
            sampleTime = -1L
            pendingSelection = index
            pendingUntil = SystemClock.uptimeMillis() + 850L
            val probe = ++selectionProbe
            for (delay in listOf(0L, 40L, 120L, 280L, 850L)) {
                host.postDelayed({
                    if (selectionProbe == probe && source === current && host.isAttachedToWindow) {
                        if (delay > 0L && resolveSelectedIndex(current, 3) == null) current.refresh()
                        host.postInvalidateOnAnimation()
                    }
                }, delay)
            }
            return true
        }

        override fun performTap(host: View, source: ViewGroup?, index: Int, slotCount: Int): Boolean {
            val current = source as? Source ?: return false
            return ownsBranch && compact.fraction < .65f && dispatch(current, index)
        }

        override val glasmioTabLabels get() = source?.takeIf { ownsBranch }?.artwork?.map { it.label }
        override fun draw(canvas: Canvas, frame: AdapterNavigationFrame) {
            val current = source?.takeIf { ownsBranch } ?: return
            paint.textSize = frame.textSize * frame.scaledDensity * frame.extraScale
            val textHeight = if (frame.iconOnly) 0f else paint.descent() - paint.ascent()
            val gap = if (frame.iconOnly) 0f else 2f * frame.density
            val size = minOf(if (frame.glasmio) frame.glasmioIconPx else 28.8f * frame.density * frame.iconScale * frame.extraScale,
                frame.slotWidth * 0.8f, frame.height - textHeight - gap - 4f * frame.density)
                .coerceAtLeast(0f)
            val top = (frame.height - size - textHeight - gap) / 2f
            frame.enabledIndices.forEachIndexed { visual, index ->
                val item = current.artwork.getOrNull(index) ?: return@forEachIndexed
                val center = frame.density * 4f + (visual + 0.5f) * frame.slotWidth
                paint.color = when {
                    index == frame.selectedIndex -> frame.accentColor
                    frame.darkGlass -> Color.WHITE
                    else -> Color.BLACK
                }
                iconPoses[index].apply {
                    x = center
                    y = top + size / 2f
                    this.size = size
                    color = paint.color
                }
                if (!compact.ownsIcons || (index != currentTab && index != searchTab)) {
                    item.icon.setTint(paint.color)
                    item.icon.setBounds((center - size / 2f).roundToInt(), top.roundToInt(),
                        (center + size / 2f).roundToInt(), (top + size).roundToInt())
                    item.icon.draw(canvas)
                }
                if (!frame.iconOnly) {
                    val label = TextUtils.ellipsize(item.label, paint,
                        (frame.slotWidth - 4f * frame.density).coerceAtLeast(1f), TextUtils.TruncateAt.END)
                    canvas.drawText(label, 0, label.length, center, top + size + gap - paint.ascent(), paint)
                }
            }
        }

        override fun onHostDetached() {
            selectionProbe++
            sampledRow = null
            sampledIndex = null
            lastObservedIndex = null
            pendingSelection = -1
            topBar.clear()
            compact.clear()
            player.clear()
            source?.setMask(false)
            source = null
            ownsBranch = false
        }

        override fun dispose() = onHostDetached()
    }
}














