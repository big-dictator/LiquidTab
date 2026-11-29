package io.github.offlineglass.hook.adapters.hongguo

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.hook.GlassHostLayout
import io.github.offlineglass.hook.adapters.AdapterNavigationFrame
import io.github.offlineglass.hook.adapters.AdapterOwnedOverlay
import io.github.offlineglass.hook.adapters.AppNavigationState
import io.github.offlineglass.hook.adapters.TargetAdapter
import io.github.offlineglass.hook.topbar.TopBarChannelHost
import io.github.offlineglass.hook.topbar.TopBarMaterialPolicy
import io.github.offlineglass.hook.topbar.TopBarRole
import io.github.offlineglass.hook.topbar.TopBarTabLayout
import io.github.offlineglass.hook.topbar.TopBarTabMeasure
import java.util.WeakHashMap
import kotlin.math.abs
import kotlin.math.roundToInt

internal object HongguoTopBars {
    const val SEARCH_INDEX = 7
    private val sessions = WeakHashMap<FrameLayout, HongguoTopBar>()

    fun forContent(content: FrameLayout): HongguoTopBar = sessions.getOrPut(content) {
        HongguoTopBar(content).also { session ->
            content.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(view: View) = Unit
                override fun onViewDetachedFromWindow(view: View) {
                    sessions.remove(content)
                    session.dispose()
                    view.removeOnAttachStateChangeListener(this)
                }
            })
        }
    }
}

internal class HongguoTopBar(private val content: FrameLayout) {
    private class Overlay(context: Context) : FrameLayout(context), AdapterOwnedOverlay
    private enum class Role { DRAWER, CHANNELS, SEARCH }
    private data class NativeInput(val clickable: Boolean, val focusable: Boolean)
    private data class Slot(val title: String, val x: Float, val span: Float, val alpha: Float = 1f)

    private val overlay = Overlay(content.context).apply {
        clipChildren = false
        clipToPadding = false
    }
    private val strip = FrameLayout(content.context).apply {
        clipChildren = false
        clipToPadding = false
    }
    private val titles = TopBarTabMeasure()
    private val position = IntArray(2)
    private val origin = IntArray(2)
    private val originalAlphas = WeakHashMap<View, Float>()
    private val originalA11y = WeakHashMap<View, Int>()
    private val inputs = WeakHashMap<View, NativeInput>()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var drawer: Pair<ViewGroup, View>? = null
    private var drawerScanAt = 0L
    private var binding: HongguoTopBarBinding? = null
    private var channels = emptyList<HongguoTopBarBinding.Channel>()
    private var selectedNative: Int? = null
    private var projectedChannels: List<HongguoTopBarBinding.Channel>? = null
    private var projectedNativeSelection: Int? = null
    private var projectedAvailableWidth = 0
    private var selected = -1
    private var measured: TopBarTabLayout? = null
    private var channelWidth = 0
    private var scanAt = 0L
    private var selectionAt = 0L
    private var active = false
    private var inFeed = false
    private var shownStrip = false
    private var detachedSearch = false
    private var drawerHost: GlassHostLayout? = null
    private var channelsHost: GlassHostLayout? = null
    private var searchHost: GlassHostLayout? = null
    private var animator: ValueAnimator? = null
    private var slots = emptyList<Slot>()
    private var animatedIndicator: Pair<Float, Float>? = null
    private var config = GlassConfig()
    private val density = content.resources.displayMetrics.density
    private val acceleration = PathInterpolator(.2f, 0f, 0f, 1f)
    private val brandAccent by lazy(LazyThreadSafetyMode.NONE) {
        val context = content.context
        val color = content.resources.getIdentifier("skin_color_hongguo_new_brand", "color", context.packageName)
        if (color != 0) context.getColor(color) else HONGGUO_BRAND_ACCENT
    }

    var drawerOpen = false
        private set

    fun ownsContent(view: FrameLayout): Boolean = content === view

    fun allowsBottomNavigationInput(): Boolean = !drawerOpen

    fun update(bottom: GlassHostLayout, mayShowFeed: Boolean) {
        config = bottom.config
        val now = SystemClock.uptimeMillis()
        var drawerBinding = drawer
        if (drawerBinding == null || drawerBinding.first.parent !== content ||
            drawerBinding.second.parent !== drawerBinding.first
        ) {
            if (drawerBinding != null) drawerScanAt = 0L
            drawerBinding = if (now >= drawerScanAt) {
                drawerScanAt = now + 250L
                HongguoTopBarBinding.drawer(content)
            } else null
            drawer = drawerBinding
        }
        drawerOpen = drawerBinding?.let { (owner, main) ->
            // The native drawer offsets its directly owned content child.
            abs(main.x - owner.scrollX) > dp(2f)
        } == true

        if (!config.enabled || !config.hongguoTopBar) {
            restoreNative()
            removeOverlay()
            return
        }
        if (inFeed != mayShowFeed) {
            inFeed = mayShowFeed
            scanAt = 0L
            selectionAt = 0L
        }
        if (!mayShowFeed) {
            active = false
            setVisible(false)
            return
        }
        val owner = drawerBinding?.second
        if (owner != null && now >= scanAt && !drawerOpen) {
            scanAt = now + 250L
            val current = binding
            val stillBound = current?.row?.isShown == true && current.row.isAttachedToWindow &&
                current.slider.parent === current.row && current.left.parent === current.row &&
                current.search.isAttachedToWindow
            val replacement = if (stillBound) current else HongguoTopBarBinding.find(owner, ::wasClickable)
            val items = replacement?.channels(::wasClickable)
            if (!items.isNullOrEmpty() && items.any { it.title == "推荐" }) {
                binding = replacement
                if (channels != items) channels = items
            } else if (!stillBound) {
                binding = null
            }
        }
        val native = binding
        val hasNative = native?.row?.isShown == true && native.row.isAttachedToWindow
        if (native != null && hasNative) {
            if (now >= selectionAt) {
                selectionAt = now + 32L
                selectedNative = native.selectedIndex()?.takeIf { it in channels.indices }
            }
        }
        active = hasNative && !drawerOpen
        if (hasNative) {
            ensureOverlay()
            detachedSearch = bottom.config.hongguoDetachedSearch && hasNativeSearch()
            projectChannels()
            positionPanels()
        }
        val ready = channelsHost?.let { it.isAttachedToWindow && it.width > 1 && it.height > 1 } == true
        if (native != null && hasNative && ready) suppress(native.row, native.left, native.search)
        // Layout readiness only gates first ownership. A transient re-layout
        // cannot clear the previous native suppression or expose a fresh row.
        setVisible(active && ready)
    }

    fun hasNativeSearch(): Boolean = binding?.search?.let(::canClick) == true

    fun activeChannelTitle(): String? = selectedNative?.takeIf { active }?.let { channels.getOrNull(it)?.title }

    fun openSearch(): Boolean = tap(binding?.search)

    private fun wasClickable(view: View): Boolean = view.isClickable || inputs[view]?.clickable == true

    private fun canClick(view: View): Boolean = view.isAttachedToWindow && view.isShown &&
        view.isEnabled && wasClickable(view)

    private fun tap(view: View?): Boolean {
        val row = binding?.row ?: return false
        if (!active || view == null || !canClick(view) ||
            generateSequence(view.parent as? View) { it.parent as? View }.take(8).none { it === row }
        ) return false
        val clickable = view.isClickable
        // SlidingTabLayout's own listener checks isClickable even when called
        // through performClick. Restore it only for this synchronous dispatch.
        if (!clickable) view.isClickable = true
        return try {
            view.performClick()
        } finally {
            if (!clickable && inputs.containsKey(view)) view.isClickable = false
        }
    }

    private fun suppress(row: View, left: View, search: View) {
        if (!originalAlphas.containsKey(row)) originalAlphas[row] = row.alpha
        if (!originalA11y.containsKey(row)) originalA11y[row] = row.importantForAccessibility
        if (row.alpha != 0f) row.alpha = 0f
        if (row.importantForAccessibility != View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS) {
            row.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }
        suppressInput(left)
        suppressInput(search)
        channels.forEach { suppressInput(it.cell) }
    }

    private fun suppressInput(view: View) {
        if (!inputs.containsKey(view)) inputs[view] = NativeInput(view.isClickable, view.isFocusable)
        if (view.isClickable) view.isClickable = false
        if (view.isFocusable) view.isFocusable = false
    }

    private fun restoreNative() {
        originalAlphas.forEach { (view, alpha) -> if (view.alpha == 0f) view.alpha = alpha }
        originalA11y.forEach { (view, mode) ->
            if (view.importantForAccessibility == View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS) {
                view.importantForAccessibility = mode
            }
        }
        inputs.forEach { (view, input) ->
            if (!view.isClickable) view.isClickable = input.clickable
            if (!view.isFocusable) view.isFocusable = input.focusable
        }
        originalAlphas.clear()
        originalA11y.clear()
        inputs.clear()
    }

    private fun ensureOverlay() {
        if (overlay.parent != null) return
        strip.visibility = View.INVISIBLE
        overlay.addView(strip, FrameLayout.LayoutParams(-1, -1))
        content.addView(overlay, FrameLayout.LayoutParams(-1, -1))
        drawerHost = panel(Role.DRAWER).also {
            it.contentDescription = "展开侧边栏"
            strip.addView(it, FrameLayout.LayoutParams(1, 1))
        }
        channelsHost = panel(Role.CHANNELS).also { strip.addView(it, FrameLayout.LayoutParams(1, 1)) }
        searchHost = panel(Role.SEARCH).also {
            it.contentDescription = "搜索"
            strip.addView(it, FrameLayout.LayoutParams(1, 1))
        }
    }

    private fun removeOverlay() {
        active = false
        if (overlay.parent == null) return
        animator?.cancel()
        animator = null
        strip.animate().cancel()
        strip.removeAllViews()
        overlay.removeView(strip)
        content.removeView(overlay)
        drawerHost = null
        channelsHost = null
        searchHost = null
        shownStrip = false
        slots = emptyList()
        animatedIndicator = null
        projectedChannels = null
    }

    fun dispose() {
        removeOverlay()
        restoreNative()
    }

    private fun projectChannels() {
        var host = channelsHost ?: return
        val available = (content.width - dp(if (detachedSearch) 74f else 124f)).coerceAtLeast(1)
        if (projectedChannels === channels && projectedNativeSelection == selectedNative &&
            projectedAvailableWidth == available
        ) return
        val captions = channels.map { it.title }
        val next = titles.update(captions, density, dp(15f).toFloat()) ?: return
        val nextSelected = selectedNative ?: -1
        val previousCount = projectedChannels?.size ?: captions.size
        if (captions.size > 7 && captions.size != previousCount) {
            strip.removeView(host)
            host = panel(Role.CHANNELS)
            channelsHost = host
            strip.addView(host, FrameLayout.LayoutParams(1, 1))
        }
        projectedChannels = channels
        projectedNativeSelection = selectedNative
        projectedAvailableWidth = available
        val previousSlots = slots
        val previousWidth = channelWidth
        val previousIndicator = animatedIndicator ?: previousSlots.getOrNull(selected)?.let { it.x to it.span }
        selected = nextSelected
        measured = next
        val targetWidth = next.wrapWidth(available)
        val nextSlots = captions.mapIndexed { index, title ->
            val inset = dp(4f).toFloat()
            Slot(title, next.center(index, targetWidth, inset) - targetWidth / 2f,
                (next.edge(index + 1, targetWidth, inset) - next.edge(index, targetWidth, inset)))
        }
        host.updateAdapterSlotCount(captions.size, selected.coerceAtLeast(0))
        host.updateTopBarTabs(next)
        host.setAdapterSelectionVisible(selected >= 0)
        host.contentDescription = captions.joinToString("、")
        animator?.cancel()
        val membershipChanged = previousSlots.map(Slot::title) != nextSlots.map(Slot::title)
        if (!membershipChanged || previousSlots.isEmpty() || !shownStrip) {
            channelWidth = targetWidth
            slots = nextSlots
            animatedIndicator = null
            host.invalidate()
            return
        }
        val endSelection = nextSlots.getOrNull(selected)
        val outgoing = previousSlots.filter { old -> nextSlots.none { it.title == old.title } }
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 240L
            interpolator = acceleration
            addUpdateListener { anim ->
                val progress = anim.animatedValue as Float
                channelWidth = mix(previousWidth.toFloat(), targetWidth.toFloat(), progress).roundToInt()
                slots = nextSlots.map { target ->
                    val start = previousSlots.firstOrNull { it.title == target.title }
                        ?: target.copy(alpha = 0f)
                    Slot(target.title, mix(start.x, target.x, progress), mix(start.span, target.span, progress),
                        mix(start.alpha, 1f, progress))
                } + outgoing.map { it.copy(alpha = it.alpha * (1f - progress)) }.filter { it.alpha > 0f }
                animatedIndicator = if (progress < 1f && previousIndicator != null && endSelection != null) {
                    mix(previousIndicator.first, endSelection.x, progress) to
                        mix(previousIndicator.second, endSelection.span, progress)
                } else null
                positionPanels()
                host.invalidate()
            }
            start()
        }
    }

    private fun setVisible(visible: Boolean) {
        if (overlay.parent == null || shownStrip == visible) return
        shownStrip = visible
        strip.animate().cancel()
        if (visible) {
            if (strip.visibility != View.VISIBLE) {
                strip.translationY = -dp(56f).toFloat()
                strip.alpha = 0f
            }
            strip.visibility = View.VISIBLE
        }
        strip.animate().translationY(if (visible) 0f else -dp(56f).toFloat())
            .alpha(if (visible) 1f else 0f).setDuration(240L).setInterpolator(acceleration)
            .withEndAction { if (!shownStrip) strip.visibility = View.INVISIBLE }.start()
    }

    private fun positionPanels() {
        val native = binding ?: return
        val row = native.row
        val height = dp(40f)
        if (channelWidth <= 0 || content.width <= 0 || height <= 0) return
        row.getLocationInWindow(position)
        content.getLocationInWindow(origin)
        val y = position[1] - origin[1] + (row.height - height) / 2
        val gap = dp(12f)
        val showSearch = !detachedSearch
        val total = channelWidth + height + gap + if (showSearch) height + gap else 0
        val left = ((content.width - total) / 2).coerceAtLeast(0)
        place(drawerHost, left, y, height, height)
        place(channelsHost, left + height + gap, y, channelWidth, height)
        place(searchHost, left + height + gap + channelWidth + gap, y, height, height)
        searchHost?.let {
            val visibility = if (showSearch) View.VISIBLE else View.INVISIBLE
            if (it.visibility != visibility) it.visibility = visibility
        }
    }

    internal fun nativeBackdrop(): View? {
        val (owner, scene) = drawer ?: return null
        // The glass overlay is a sibling of the native drawer. Recording the
        // entire activity content would record this panel back into itself.
        return scene.takeIf {
            owner.parent === content && it.parent === owner &&
                it.isAttachedToWindow && it.width > 0 && it.height > 0
        }
    }

    private fun place(view: View?, x: Int, y: Int, width: Int, height: Int) {
        val params = view?.layoutParams as? FrameLayout.LayoutParams ?: return
        if (params.leftMargin == x && params.topMargin == y &&
            params.width == width && params.height == height
        ) return
        params.leftMargin = x
        params.topMargin = y
        params.width = width
        params.height = height
        view.layoutParams = params
    }

    private fun panel(role: Role): GlassHostLayout {
        val isChannel = role == Role.CHANNELS
        val backdrop = HongguoBackdrop()
        val material = when (role) {
            Role.CHANNELS -> TopBarMaterialPolicy(TopBarRole.CHANNELS, selectedAccent = true, accentColor = brandAccent)
            else -> TopBarMaterialPolicy(TopBarRole.ACTION)
        }
        val state = object : AppNavigationState {
            override fun resolveSelectedIndex(source: ViewGroup?, slotCount: Int) =
                if (isChannel) selected.takeIf { it >= 0 } else null
            override fun retainNavigationWithoutNativeSource(selectedIndex: Int) = true
            override fun allowsHostTouch() = active && (role != Role.SEARCH || !detachedSearch)
            override fun hostPageAllowsNavigation(host: GlassHostLayout, root: View?) = when (role) {
                Role.SEARCH -> !detachedSearch
                else -> true
            }
            override fun pauseBackdropWork(host: View) = !active || role == Role.SEARCH && detachedSearch
            override fun surfaceTintFraction() = 0f
            override fun resolveBackdropScene(host: View) = backdrop.resolve(host, nativeBackdrop())
            override fun skipLiveBackdrop(selectedIndex: Int) = nativeBackdrop() == null
            override fun canReuseLiveBackdrop(selectedIndex: Int) = backdrop.canReuse(nativeBackdrop())
            override fun onLiveBackdropRecorded(selectedIndex: Int) = backdrop.recorded()
            override fun onHostDetached() = backdrop.clear()
            override val allowsSoftwareBackdropCapture = false
            override fun forceDarkMode(selectedIndex: Int) = true
            override fun indicatorHorizontalGeometry(center: Float, width: Float): Pair<Float, Float>? =
                if (isChannel) animatedIndicator?.let { (x, span) -> channelWidth / 2f + x to span } else null
            override fun performTap(host: View, source: ViewGroup?, index: Int, slotCount: Int): Boolean =
                when (role) {
                    Role.DRAWER -> tap(binding?.left)
                    Role.SEARCH -> openSearch()
                    Role.CHANNELS -> tap(channels.getOrNull(index)?.cell)
                }
            override fun draw(canvas: Canvas, frame: AdapterNavigationFrame) {
                when (role) {
                    Role.CHANNELS -> drawChannels(canvas, frame)
                    Role.DRAWER -> HongguoTopGlyph.drawer(canvas, frame.width / 2f, frame.height / 2f, frame.density)
                    Role.SEARCH -> HongguoTopGlyph.search(canvas, frame.width / 2f, frame.height / 2f, frame.density)
                }
            }
        }
        val adapter = object : TargetAdapter {
            override val key = "hongguo-top"
            override val ownsNavigationDrawing = true
            override val ownsNavigationTap = true
            override val ownsHostLayout = true
            override val managesHostSiblingOrder = true
            override val skipNavigationSnapshot = true
            override val allowsSystemBackgroundBlur = false
            override val retainsExistingBackdropRenderNode = true
            override val panelHighlightFollowsAllThemes = true
            override val indicatorInteractionPolicy get() = material.indicatorInteractionPolicy
            override fun createNavigationState(context: Context) = state
            override fun normalizeConfig(config: GlassConfig) = material.apply(config)
        }
        return TopBarChannelHost.createPanel(content.context, config, if (isChannel) channels.size else 1,
            sliderEnabled = isChannel, adapterOverride = adapter, isChannel = isChannel)
    }

    private fun drawChannels(canvas: Canvas, frame: AdapterNavigationFrame) {
        paint.textSize = dp(15f).toFloat() * (measured?.fitScale(frame.width) ?: 1f)
        paint.textAlign = Paint.Align.CENTER
        val baseline = frame.height / 2f - (paint.ascent() + paint.descent()) / 2f
        slots.forEach { slot ->
            val x = frame.width / 2f + slot.x
            paint.color = Color.WHITE
            paint.alpha = (255 * slot.alpha).roundToInt()
            canvas.drawText(slot.title, x, baseline, paint)
        }
    }

    private fun dp(value: Float): Int = (value * density).roundToInt()
    private fun mix(from: Float, to: Float, progress: Float) = from + (to - from) * progress
}

internal object HongguoTopGlyph {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    fun search(canvas: Canvas, x: Float, y: Float, density: Float, color: Int = Color.WHITE) {
        paint.color = color
        paint.strokeWidth = 1.7f * density
        canvas.drawCircle(x - 1.5f * density, y - 1.5f * density, 5.6f * density, paint)
        canvas.drawLine(x + 2.6f * density, y + 2.6f * density,
            x + 7.5f * density, y + 7.5f * density, paint)
    }

    fun drawer(canvas: Canvas, x: Float, y: Float, density: Float) {
        paint.color = Color.WHITE
        paint.strokeWidth = 1.7f * density
        for (line in -1..1) {
            val yy = y + line * 5f * density
            canvas.drawLine(x - 7.5f * density, yy, x + 7.5f * density, yy, paint)
        }
    }
}
