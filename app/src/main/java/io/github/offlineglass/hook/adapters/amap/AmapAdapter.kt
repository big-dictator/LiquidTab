package io.github.offlineglass.hook.adapters.amap

import android.content.Context
import android.view.View
import android.view.ViewGroup
import io.github.offlineglass.hook.NavigationCandidate
import io.github.offlineglass.hook.adapters.AdapterNavigationSearch
import io.github.offlineglass.hook.adapters.TargetAdapter
import io.github.offlineglass.hook.adapters.AppNavigationState
import io.github.offlineglass.hook.adapters.TargetHookSignal
import io.github.offlineglass.targets.TargetSpec
import io.github.offlineglass.hook.compat.callbacks.XC_LoadPackage

/** Amap home navigation and search. Secondary pages stay native. */
internal object AmapAdapter : TargetAdapter {
    override val key = "amap"
    override val ownsNavigationFinding = true
    override val ownsNavigationDrawing = true
    override val ownsNavigationTap = true
    override val commitSelectionAfterTap = true
    override val reverseVisualSlotOrder = false
    override val usesCommittedSelection = true
    override val floatingPillUsesSharedInsets = true
    override fun createNavigationState(context: Context): AppNavigationState = AmapNavigationState(context)
    override fun installHooks(lpparam: XC_LoadPackage.LoadPackageParam, spec: TargetSpec) {
        AmapSplashAd.install(lpparam)
        AmapHomeSearch.install(lpparam)
    }
    override fun suppressNativeBottomChrome(navigation: ViewGroup) {
        runCatching { AmapChrome.suppress(navigation) }
    }

    override fun suppressNativeBottomChrome(host: View, navigation: ViewGroup) {
        // The whole native row is transparent after binding. Do not schedule cleanup every draw.
        if (navigation.alpha != 0f && (host as? io.github.offlineglass.hook.GlassHostLayout)
                ?.appNavigationState?.readyForDrawing == true) navigation.alpha = 0f
    }

    override fun findNavigation(root: View, spec: TargetSpec): NavigationCandidate? {
        val navigation = AdapterNavigationSearch.findFirst(root) { view ->
            view.javaClass.name == "com.autonavi.bundle.uitemplate.tab.LiteTabBar" &&
                view.isAttachedToWindow && view.visibility == View.VISIBLE &&
                view.width > 0 && view.height > 0
        } ?: return null
        val slots = cells(navigation).size
        if (slots !in 2..7) return null
        return NavigationCandidate(navigation, slots, 1_000)
    }

    fun cells(source: ViewGroup): List<ViewGroup> {
        val id = source.resources.getIdentifier("tab_bar_item_parent", "id", source.context.packageName)
        val rows = (0 until source.childCount).mapNotNull { source.getChildAt(it) as? ViewGroup }
            .filter { it.isShown && it.childCount in 2..16 } + source
        return rows.mapNotNull { row ->
            if (row.childCount !in 2..16) return@mapNotNull null
            val cells = (0 until row.childCount).mapNotNull { row.getChildAt(it) as? ViewGroup }
                .filter { it.isShown && it.width > 0 && it.height > 0 && it.isClickable &&
                    ((id != 0 && it.id == id) || it.javaClass.name.endsWith(".TabItemLayoutV2")) }
                .sortedBy { it.left }
            cells.takeIf { it.size in 2..7 && it.zipWithNext().all { (a,b) -> a.right <= b.left } }
        }.singleOrNull().orEmpty()
    }
    override fun hookSignals() = listOf(
        TargetHookSignal("com.autonavi.bundle.uitemplate.tab.LiteTabBar", listOf("onAttachedToWindow", "updateThemeMode")),
        TargetHookSignal("com.autonavi.bundle.amaphome.page.BootHomeTabPage", listOf("showTab")),
    )

}
