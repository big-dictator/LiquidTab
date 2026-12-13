package io.github.offlineglass.hook.adapters.facebook

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.LinearLayout
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.hook.GlassHostLayout
import io.github.offlineglass.hook.NavigationCandidate
import io.github.offlineglass.hook.adapters.TargetAdapter
import io.github.offlineglass.targets.TargetSpec
import kotlin.math.abs

internal object FacebookAdapter : TargetAdapter {
    override val key = "facebook"
    override val ownsNavigationFinding = true
    override val recheckNavigationBindingOnLayout = true
    override val refreshHostGeometryOnRebind = true
    // The six live cells are recorded once in the expanded host coordinate
    // space. Only Glasmio's slot placement should animate them into the circle.
    override val glasmioHostArtwork = true

    // The platform outline spans the whole host, even when only the circle
    // remains. The material already draws a shadow along its actual contour.
    override val suppressPlatformElevation = true
    override val managesNavigationSourceAppearance = true
    override val ownsNavigationTap = true
    override val ownsNavigationDrawing = true
    override val drawsNavigationInOptics = true
    override val usesNavigationOpticalMix = true
    override val foregroundNavigationOverSelection = true
    override val foregroundMaskInsetDp = 0f
    // The feed can commit a new frame without changing its outer View identity.
    override val allowRenderNodeRefresh = true
    override val forceCompositorFrames = true
    override val liveBackdropFramePump = true
    override val refreshOpticsOnBarShow = true
    override val skipBackdropStableDelay = true
    override val skipNavigationSnapshot = true
    override val usesContentDarkMode = true
    override val keepsBackdropDuringTapTransition = true

    override fun normalizeConfig(config: GlassConfig) =
        if (config.fullBarSideMarginPercent > 100f) config.copy(fullBarSideMarginPercent = 100f)
        else config

    override fun pageFeedCollapseEnabled(config: GlassConfig) = config.feedScrollCollapse

    private val point = IntArray(2) // Host layout runs on the UI thread.

    override fun hostBottomMarginPx(view: View, defaultGap: Int): Int {
        val root = view.rootView
        if (view.height <= 0 || root.height <= 0) return defaultGap
        // The content frame may already stop above the navigation inset. Keep
        // that fixed offset separate from the slider and the collapse curve.
        val inset = view.rootWindowInsets?.getInsetsIgnoringVisibility(
            WindowInsets.Type.navigationBars() or WindowInsets.Type.displayCutout()
        )?.bottom ?: 0
        if (inset <= 0) return defaultGap
        view.getLocationInWindow(point)
        val bottom = point[1] + view.height
        root.getLocationInWindow(point)
        val reserved = (point[1] + root.height - bottom).coerceAtLeast(0) + view.paddingBottom
        return defaultGap - reserved.coerceAtMost(inset)
    }

    override fun createNavigationState(context: Context, host: GlassHostLayout) =
        FacebookNavigationState(host)

    override fun findNavigation(root: View, spec: TargetSpec): NavigationCandidate? {
        val content = root.findViewById<ViewGroup>(android.R.id.content) ?: return null
        val pending = ArrayDeque<ViewGroup>()
        pending.add(content)
        var visited = 0
        var match: ViewGroup? = null
        // Search only full-width branches. The pager pages contain their own toolbars.
        while (pending.isNotEmpty()) {
            if (++visited > 320) return null
            val group = pending.removeFirst()
            if (group is LinearLayout && FacebookTabs.resolve(group) != null) {
                if (match != null) return null
                match = group
                continue
            }
            for (i in 0 until group.childCount) {
                val child = group.getChildAt(i) as? ViewGroup ?: continue
                if (child is GlassHostLayout || child.id == android.R.id.content ||
                    child.visibility != View.VISIBLE || child.width < content.width * .85f) continue
                pending.add(child)
            }
        }
        return match?.let { NavigationCandidate(it, it.childCount, 1000) }
    }

    override fun acceptsNavigationSource(navigation: ViewGroup) = FacebookTabs.resolve(navigation) != null
}

/** The main pager and the bottom chrome are siblings. Tab resources have stripped names. */
internal class FacebookTabs private constructor(
    val row: ViewGroup,
    val shell: ViewGroup,
    val pager: ViewGroup,
    val cells: List<View>,
) {
    private val strip = row.parent as ViewGroup
    private val stage = shell.parent as ViewGroup
    private val point = IntArray(2)

    fun current(source: ViewGroup?): Boolean {
        if (source !== row || !row.isAttachedToWindow || row.childCount != cells.size ||
            row.parent !== strip || strip.parent !== shell || shell.parent !== stage ||
            pager.parent !== stage) return false
        for (i in cells.indices) {
            val cell = cells[i]
            if (row.getChildAt(i) !== cell || cell.visibility != View.VISIBLE ||
                !cell.hasOnClickListeners() || cell.width <= 0 || cell.height <= 0) return false
        }
        return true
    }

    fun selected(): Int? = cells.indices.singleOrNull { cells[it].isSelected }

    fun mainPageVisible(): Boolean {
        if (!row.isShown || !pager.isShown || pager.alpha <= .01f) return false
        stage.getLocationInWindow(point)
        return abs(point[0]) < stage.width / 2 && stage.width > 0 && stage.height > 0
    }

    // Scrolling translates the bottom chrome without changing the row's layout bounds.
    fun nativeBarVisible(): Boolean {
        if (row.alpha <= .01f || strip.alpha <= .01f || shell.alpha <= .01f) return false
        stage.getLocationInWindow(point)
        val bottom = point[1] + stage.height
        row.getLocationInWindow(point)
        return point[1] < bottom - row.height / 2
    }

    companion object {
        fun resolve(row: ViewGroup): FacebookTabs? {
            if (row !is LinearLayout || row.orientation != LinearLayout.HORIZONTAL ||
                row.childCount != 6 || !row.isShown || row.height <= 0 || row.width <= row.height * 3) return null
            val strip = row.parent as? LinearLayout ?: return null
            val shell = strip.parent as? ViewGroup ?: return null
            val stage = shell.parent as? ViewGroup ?: return null
            if (shell.top < stage.height / 2 || abs(shell.bottom - stage.height) > row.height / 2 ||
                abs(shell.height - row.height) > row.height / 3 || row.width < stage.width * .9f) return null
            val pager = (0 until stage.childCount).mapNotNull { stage.getChildAt(it) as? ViewGroup }
                .singleOrNull { view ->
                    view !== shell && view.width == stage.width && view.height >= stage.height * .7f &&
                        (0 until view.childCount).any { view.getChildAt(it).id == android.R.id.content }
                } ?: return null
            val cells = List(row.childCount) { row.getChildAt(it) }
            // Edge-to-edge Facebook includes the gesture inset in the row, but
            // the six actual hit targets still end above the system gesture line.
            val cellHeight = cells.first().height
            val gap = row.height - cellHeight
            if (cellHeight <= 0 || gap < 0) return null
            if (gap > 0) {
                val inset = row.rootWindowInsets?.getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars())
                    ?.bottom ?: return null
                if (abs(gap - inset) > 1) return null
            }
            if (cells.any { it is ViewGroup || it.visibility != View.VISIBLE || !it.hasOnClickListeners() ||
                    it.javaClass != cells.first().javaClass || it.id == View.NO_ID ||
                    abs(it.width * cells.size - row.width) > cells.size ||
                    it.top != 0 || it.height != cellHeight }) return null
            if (cells.map { it.id }.distinct().size != cells.size ||
                cells.sortedBy { it.left }.withIndex().any { (i, cell) ->
                    abs(cell.left - i * row.width / cells.size) > cells.size
                }) return null
            return FacebookTabs(row, shell, pager, cells).takeIf { it.selected() != null }
        }
    }
}
