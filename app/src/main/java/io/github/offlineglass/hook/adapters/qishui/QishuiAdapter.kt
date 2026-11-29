package io.github.offlineglass.hook.adapters.qishui

import android.content.Context
import android.graphics.Canvas
import android.graphics.RenderNode
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import io.github.offlineglass.hook.GlassHostLayout
import io.github.offlineglass.hook.NavigationCandidate
import io.github.offlineglass.hook.adapters.AdapterNavigationFrame
import io.github.offlineglass.hook.adapters.AdapterNavigationSearch
import io.github.offlineglass.hook.adapters.AppNavigationState
import io.github.offlineglass.hook.adapters.TargetAdapter
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import io.github.offlineglass.hook.compat.callbacks.XC_LoadPackage
import io.github.offlineglass.targets.TargetSpec
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.util.WeakHashMap

internal object QishuiAdapter : TargetAdapter {
    private const val NATIVE_ROW = "com.luna.biz.main.main.bottombar.BottomNavigationView"
    override val key = "qishui"
    override val ownsNavigationFinding = true
    override val ownsNavigationTap = true
    override val ownsNavigationDrawing = true
    override val nativeSelectionReliable = true
    override val recheckNavigationBindingOnLayout = true
    override val refreshHostGeometryOnRebind = true
    override val managesNavigationSourceAppearance = true
    override val preserveNativeSourceMetrics = true
    override val suppressPlatformElevation = true
    override val skipNavigationSnapshot = true
    override val usesContentDarkMode = true
    override val hasPerFrameScene = true
    override val updatesSceneDuringTapTransition = true

    private val redrawHosts = WeakHashMap<ViewGroup, WeakReference<View>>()
    private val getterByType = HashMap<Class<*>, Method?>()

    override fun installHooks(lpparam: XC_LoadPackage.LoadPackageParam, spec: TargetSpec) {
        // Only invalidation reaching the bound native row can refresh its artwork.
        val method = ViewGroup::class.java.getMethod("onDescendantInvalidated", View::class.java, View::class.java)
        XposedBridge.hookMethod(method, object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                val row = param.thisObject as? ViewGroup ?: return
                redrawHosts[row]?.get()?.postInvalidateOnAnimation()
            }
        })
    }

    override fun findNavigation(root: View, spec: TargetSpec): NavigationCandidate? {
        val anchorId = root.resources.getIdentifier("navigation_tab_play", "id", spec.packageName)
        if (anchorId == 0) return null
        val player = root.findViewById<View>(anchorId) ?: return null
        val row = player.parent as? ViewGroup ?: return null
        val binding = bind(row) ?: return null
        if (binding.selectedIndex() == null || binding.nativeBlockVisible()) return null
        return NavigationCandidate(row, binding.tabs.size, 1_000)
    }

    override fun acceptsNavigationSource(navigation: ViewGroup): Boolean = bind(navigation) != null
    override fun estimateSlotCount(group: ViewGroup, spec: TargetSpec): Int? = bind(group)?.tabs?.size
    override fun createNavigationState(context: Context): AppNavigationState = State()

    private val viewportTabs = setOf(
        "navigation_tab_explore", "navigation_tab_listen_video",
        "navigation_tab_commerce_coin", "navigation_tab_me",
    )

    private data class Tab(val cell: FrameLayout, val art: View, val extendsViewport: Boolean)

    private class Binding(val row: ViewGroup, val getter: Method, val tabs: List<Tab>) {
        private val blockLayerId = row.resources.getIdentifier(
            "navigation_container_block_app_feedback", "id", row.context.packageName,
        )
        private var knownParent: ViewGroup? = null
        private var knownChildCount = -1
        private var blockLayer: View? = null

        fun nativeBlockVisible(): Boolean {
            if (blockLayerId == 0) return false
            val parent = row.parent as? FrameLayout ?: return false
            if (parent !== knownParent || parent.childCount != knownChildCount || blockLayer?.let {
                    it.parent !== parent
                } == true) {
                knownParent = parent
                knownChildCount = parent.childCount
                blockLayer = (0 until parent.childCount).asSequence().map(parent::getChildAt)
                    .singleOrNull { it.id == blockLayerId && it is FrameLayout }
            }
            return blockLayer?.let { it.isShown && it.alpha > 0f } == true
        }

        fun selectedIndex(): Int? {
            val id = runCatching { getter.invoke(row) as? Int }.getOrNull() ?: return null
            return tabs.indexOfFirst { it.cell.id == id }.takeIf { it >= 0 }
        }

        fun matches(source: ViewGroup, slots: Int): Boolean =
            row === source && row.isAttachedToWindow && row.childCount == slots && tabs.size == slots &&
                tabs.indices.all { index ->
                    val tab = tabs[index]
                    row.getChildAt(index) === tab.cell && tab.cell.childCount == 1 &&
                        tab.cell.getChildAt(0) === tab.art && tab.cell.visibility == View.VISIBLE
                }
    }

    private fun bind(row: ViewGroup): Binding? {
        if (row.javaClass.name != NATIVE_ROW || row !is View.OnClickListener ||
            !row.isAttachedToWindow || row.childCount !in targetSpec.preferredSlots) return null
        val type = row.javaClass
        if (!getterByType.containsKey(type)) {
            getterByType[type] = runCatching { type.getMethod("getSelectedItemId") }.getOrNull()
                ?.takeIf { it.returnType == Int::class.javaObjectType }
        }
        val getter = getterByType[type] ?: return null
        val ids = HashSet<Int>()
        val tabs = (0 until row.childCount).map { index ->
            val cell = row.getChildAt(index) as? FrameLayout ?: return null
            val resource = AdapterNavigationSearch.resourceEntryName(cell) ?: return null
            if (!resource.startsWith("navigation_tab_") || !ids.add(cell.id) ||
                cell.visibility != View.VISIBLE || !cell.hasOnClickListeners() || cell.childCount != 1) return null
            Tab(cell, cell.getChildAt(0), resource in viewportTabs)
        }
        return Binding(row, getter, tabs)
    }

    private class State : AppNavigationState {
        private var binding: Binding? = null
        private var hiddenRow: ViewGroup? = null
        private var originalAlpha = 1f
        private var nativeBlockVisible = false
        private val viewport = QishuiPageViewport()
        private val displayList: Method? by lazy {
            runCatching { View::class.java.getDeclaredMethod("updateDisplayListIfDirty").apply {
                isAccessible = true
            } }.getOrNull()
        }

        override val readyForDrawing: Boolean
            get() = binding != null && hiddenRow != null

        private fun bindingFor(source: ViewGroup?, slots: Int): Binding? {
            if (source == null) return null
            return binding?.takeIf { it.matches(source, slots) }
                ?: bind(source)?.takeIf { it.tabs.size == slots }.also { binding = it }
        }

        override fun resolveSelectedIndex(source: ViewGroup?, slotCount: Int): Int? =
            bindingFor(source, slotCount)?.selectedIndex()

        override fun performTap(host: View, source: ViewGroup?, index: Int, slotCount: Int): Boolean {
            val current = bindingFor(source, slotCount) ?: return false
            if (current.nativeBlockVisible()) return false
            val cell = current.tabs.getOrNull(index)?.cell ?: return false
            return hiddenRow === source && cell.isShown && cell.isEnabled && cell.performClick()
        }

        override fun hostPageAllowsNavigation(host: GlassHostLayout, root: View?): Boolean? =
            if (nativeBlockVisible) false else null

        override fun allowsHostTouch(): Boolean = !nativeBlockVisible

        override fun onTapSucceeded(requestRefresh: (Long) -> Unit) {
            requestRefresh(0L)
            requestRefresh(80L)
        }

        override fun onHostPreDraw(
            host: View, source: ViewGroup?, selected: () -> Int, enabled: Boolean,
            density: Float, barHeightPx: Int, surfaceColor: () -> Int,
        ) {
            updateSource(host as? GlassHostLayout ?: return, source, enabled)
        }

        override fun onHostPreDrawDuringTapTransition(host: View) {
            val glass = host as? GlassHostLayout ?: return
            updateSource(glass, glass.adapterNavigationSource, glass.config.enabled)
        }

        private fun updateSource(host: GlassHostLayout, source: ViewGroup?, enabled: Boolean) {
            val current = if (enabled && source?.isShown == true) {
                bindingFor(source, host.adapterSlotCount)
            } else null
            nativeBlockVisible = current?.nativeBlockVisible() == true
            val ready = current?.takeIf {
                !nativeBlockVisible && it.tabs.all { tab -> tab.art.width > 0 && tab.art.height > 0 }
            }
            val row = ready?.row
            if (hiddenRow !== row) {
                restoreSource()
                if (row != null) {
                    originalAlpha = row.alpha
                    hiddenRow = row
                    redrawHosts[row] = WeakReference(host)
                }
            }
            if (row != null && row.alpha != 0f) {
                originalAlpha = row.alpha
                row.alpha = 0f
                host.invalidate()
            }
            val extend = ready?.selectedIndex()?.let { ready.tabs[it].extendsViewport } == true
            viewport.update(row, extend)
        }

        private fun restoreSource() {
            val row = hiddenRow ?: return
            redrawHosts.remove(row)
            if (row.alpha == 0f) row.alpha = originalAlpha
            hiddenRow = null
        }

        override fun onHostDetached() {
            viewport.update(null, false)
            restoreSource()
            binding = null
            nativeBlockVisible = false
        }

        override fun setNativeBarTouchable(view: View?, touchable: Boolean): Boolean = true

        override fun draw(canvas: Canvas, frame: AdapterNavigationFrame) {
            val current = binding?.takeIf { it.row === hiddenRow } ?: return
            frame.enabledIndices.forEachIndexed { position, index ->
                val art = current.tabs.getOrNull(index)?.art ?: return@forEachIndexed
                if (art.width <= 0 || art.height <= 0) return@forEachIndexed
                val scale = minOf(1f, frame.slotWidth / art.width, frame.height.toFloat() / art.height)
                val checkpoint = canvas.save()
                try {
                    canvas.translate(frame.channelCenter(position), frame.height * .5f)
                    canvas.scale(scale, scale)
                    canvas.translate(-art.width * .5f, -art.height * .5f)
                    // Preserve live drawing, including native text, playback animation and badges.
                    val node = if (canvas.isHardwareAccelerated) {
                        runCatching { displayList?.invoke(art) as? RenderNode }.getOrNull()
                    } else null
                    if (node?.hasDisplayList() == true) {
                        canvas.translate(-art.left.toFloat(), -art.top.toFloat())
                        canvas.drawRenderNode(node)
                    } else art.draw(canvas)
                } finally {
                    canvas.restoreToCount(checkpoint)
                }
            }
        }
    }
}
