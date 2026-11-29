package io.github.offlineglass.hook.adapters.spotify

import android.view.MotionEvent
import android.view.View
import io.github.offlineglass.hook.GlassHostLayout
import io.github.offlineglass.hook.adapters.AdapterBarLayout
import io.github.offlineglass.hook.navigation.EdgeNavigationCollapse
import io.github.offlineglass.hook.navigation.FeedNavigationCollapse
import kotlin.math.roundToInt

/** Owns only Spotify's compact arrangement. All taps still go to the native controls. */
internal class SpotifyPlayerDock(
    private val host: GlassHostLayout,
    feedRoot: () -> View?,
) {
    private var eligible = false
    private var expanded: AdapterBarLayout? = null
    private var result: AdapterBarLayout? = null
    private var width = 0
    private var height = 0
    private var selectedPage = -1
    private var detached = false
    private var visibleTabs: List<Int> = emptyList()
    private val density = host.resources.displayMetrics.density
    private val collapse: FeedNavigationCollapse = FeedNavigationCollapse(host,
        { host.config.enabled && host.config.feedScrollCollapse }, { eligible }, {
        if (result?.collapseProgress == navigationProgress) host.invalidate()
        else host.refreshAnimatedBarGeometry()
    }, feedRoot)
    val page get() = selectedPage
    val progress: Float get() = collapse.progress
    private val navigationProgress: Float get() = (progress / .72f).coerceAtMost(1f)
    val gap get() = 8f * density
    var playerLeft = 0f
        private set
    var playerRight = 0f
        private set

    fun update(enabled: Boolean, selected: Int, tabs: List<Int>, hasDetachedCreate: Boolean) {
        val diameter = compactRowHeightPx(density)
        val ready = enabled && selected in 0..2 && selected in tabs && 1 in tabs &&
            host.height > 0 && host.width >= 2 * diameter + gap * 2f + 100f * density
        val geometryChanged = visibleTabs != tabs || detached != hasDetachedCreate || selectedPage != selected
        if (geometryChanged) {
            visibleTabs = tabs
            detached = hasDetachedCreate
            selectedPage = selected
            result = null
        }
        eligible = ready
        collapse.update()
        if (geometryChanged && progress > 0f) host.refreshAnimatedBarGeometry()
    }

    fun intercept(event: MotionEvent) = collapse.intercept(event)
    fun indicatorGeometry(center: Float, slotWidth: Float): Pair<Float, Float>? {
        val layout = host.animatedNavigationLayout()?.takeIf { it.collapseProgress > 0f } ?: return null
        val inset = 4f * density
        val count = layout.navigationIndices.size.coerceAtLeast(1)
        val fraction = (center - inset) / (slotWidth * count).coerceAtLeast(1f)
        return layout.mainLeft + EdgeNavigationCollapse.selectedCenter(layout, fraction, inset) to
            EdgeNavigationCollapse.selectedWidth(layout, count.toFloat(), inset)
    }
    fun suspend() {
        eligible = false
        collapse.suspend()
    }

    fun layout(base: AdapterBarLayout?, hostWidth: Int, hostHeight: Int): AdapterBarLayout? {
        // The two navigation controls make room before the player descends.
        val p = navigationProgress
        if (p <= 0f || hostHeight <= 0 || selectedPage !in 0..2 || selectedPage !in visibleTabs ||
            1 !in visibleTabs || detached != (base?.actionIndex == 4)) return base
        if (expanded == base && width == hostWidth && height == hostHeight)
            result?.takeIf { it.collapseProgress == p }?.let { return it }

        val barWidth = hostWidth.toFloat()
        val diameter = compactRowHeightPx(density).toFloat()
        if (barWidth < 2 * diameter + gap * 2f + 100f * density) return base
        val rightMain = !detached && selectedPage != 0
        val showSearch = !detached && selectedPage != 1
        val leftAction = showSearch && rightMain
        val mainLeft = if (rightMain) barWidth - diameter else 0f
        val actionLeft = if (leftAction) 0f else barWidth - diameter
        playerLeft = if (selectedPage == 1 && !detached) 0f else diameter + gap
        playerRight = barWidth - diameter - gap
        val tabs = base?.navigationIndices ?: visibleTabs
        val baseMainWidth = base?.mainWidth ?: barWidth
        val searchOrigin = 4f * density +
            (visibleTabs.indexOf(1) + .5f) * (barWidth - 8f * density) / visibleTabs.size
        val actionSize = if (detached) mix(base!!.actionSize, diameter, p)
            else if (showSearch) diameter * p else 0f
        val startActionCenter = if (detached) base!!.actionLeft + base.actionSize / 2f else searchOrigin
        val actionCenter = mix(startActionCenter, actionLeft + diameter / 2f, p)
        val layout = (base ?: AdapterBarLayout(baseMainWidth, barWidth, 0f, -1, tabs)).copy(
            mainLeft = mainLeft * p,
            mainWidth = mix(baseMainWidth, diameter, p),
            mainHeight = mix(hostHeight.toFloat(), diameter, p),
            actionLeft = actionCenter - actionSize / 2f,
            actionSize = actionSize,
            actionIndex = if (detached) 4 else if (showSearch) 1 else -1,
            localMainOptics = true,
            localActionOptics = true,
            collapseProgress = p,
            expandedMainWidth = baseMainWidth,
            compactMainWidth = diameter,
            collapsesToIconCircle = true,
            anchoredMainBottom = hostHeight.toFloat(),
            anchoredActionBottom = hostHeight.toFloat(),
        )
        expanded = base
        width = hostWidth
        height = hostHeight
        result = layout
        return layout
    }

    companion object {
        // Apple Music's phone mini_player_content uses miniplayer_height (48 dp).
        fun compactRowHeightPx(density: Float): Int = (48f * density).roundToInt()

        fun mix(start: Float, end: Float, fraction: Float) = start + (end - start) * fraction
    }
}
