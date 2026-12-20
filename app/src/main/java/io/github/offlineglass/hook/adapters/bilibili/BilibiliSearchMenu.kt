package io.github.offlineglass.hook.adapters.bilibili

import android.graphics.Color
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.Shader
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.widget.PopupWindow
import android.widget.TextView
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.glass.GlasmioMenuAnchorState
import io.github.neoruaa.glasmio.glass.trackBackdropPosition
import io.github.neoruaa.glasmio.glass.render.backdrops.layerBackdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberLayerBackdrop
import io.github.neoruaa.glasmio.ui.GlasmioCascadingMenu
import io.github.neoruaa.glasmio.ui.GlasmioCascadingMenuItem as Item
import io.github.offlineglass.hook.glasmio.GlasmioContext
import io.github.offlineglass.hook.glasmio.GlasmioWindow
import io.github.offlineglass.hook.glasmio.SurfaceSafeScene
import kotlinx.coroutines.Dispatchers
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.math.roundToInt

internal class BilibiliSearchFilters(private val icon: View, private val tabs: View) {
    private val owner = BilibiliSearchFilterOwner(PopupWindow::class.java)
    private fun id(name: String) = icon.resources.getIdentifier(name, "id", icon.context.packageName)
    private val fragmentTag = id("fragment_container_view_tag")
    private val groupId = id("filter_flow_layout")
    private val tag = id("tag_search_filter_view_type")
    private val labelId = id("content_tv")

    // AndroidX tags the direct pager child with its Fragment. Only that live
    // Fragment can tell us which of several controllers using this strip won.
    private fun current(pager: ViewGroup): PopupWindow? {
        if (fragmentTag == 0 || pager.childCount !in 1..32 || !pager.isShown ||
            !icon.isShown || !tabs.isAttachedToWindow || icon.rootView !== pager.rootView ||
            tabs.rootView !== pager.rootView) return null
        var match: PopupWindow? = null
        for (i in 0 until pager.childCount) {
            val child = pager.getChildAt(i)
            if (!child.isAttachedToWindow || child.visibility != View.VISIBLE ||
                child.right <= pager.scrollX || child.left >= pager.scrollX + pager.width) continue
            val fragment = child.getTag(fragmentTag) ?: continue
            val candidate = owner.current(fragment, icon, tabs) as? PopupWindow ?: continue
            if (match != null && candidate !== match) return null
            match = candidate
        }
        return match
    }

    fun items(pager: ViewGroup): List<Item>? {
        val popup = current(pager) ?: return null
        if (groupId == 0 || tag == 0 || labelId == 0) return null
        val flow = popup.contentView?.findViewById<ViewGroup>(groupId) ?: return null
        if (flow.childCount !in 2..256) return null
        val result = ArrayList<Item>()
        var heading = ""
        var detail: String? = null
        var choices = ArrayList<Item>()
        fun finish(): Boolean {
            if (heading.isBlank()) return false
            // The server may supply a category explanation without any actions.
            if (choices.isNotEmpty() || !detail.isNullOrBlank())
                result.add(Item(heading, children = choices, subtitle = detail, enabled = choices.isNotEmpty()))
            return true
        }
        fun option(row: View, target: View, label: TextView, prefix: String = ""): Boolean {
            val text = label.text.toString()
            if (!target.hasOnClickListeners() || text.isBlank()) return false
            choices += Item(prefix + text, checked = label.isSelected, enabled = target.isEnabled, onClick = {
                // The library calls this after its closing spring. Recheck ownership then.
                if (runCatching { current(pager) }.getOrNull() === popup &&
                    popup.contentView?.findViewById<View>(groupId) === flow &&
                    row.parent === flow && target.isEnabled && target.hasOnClickListeners() &&
                    label.text.toString() == text
                ) target.performClick()
            })
            return true
        }
        for (n in 0 until flow.childCount) {
            val child = flow.getChildAt(n)
            when {
                child is TextView && !child.isClickable -> {
                    // Native tag_search_filter_view_type distinguishes title (0)
                    // from explanatory text (3), even between two empty groups.
                    if (child.getTag(tag) == 3 && heading.isNotEmpty() && choices.isEmpty()) {
                        detail = child.text.toString()
                        continue
                    }
                    if (n > 0 && !finish()) return null
                    heading = child.text.toString()
                    detail = null
                    choices = ArrayList()
                }
                child.getTag(tag) != null && child is ViewGroup -> {
                    val label = child.findViewById<View>(labelId) as? TextView
                    if (label != null && child.hasOnClickListeners()) {
                        if (!option(child, child, label)) return null
                    } else {
                        // Native custom date range has two independent picker actions.
                        val dates = ArrayList<TextView>()
                        fun collect(v: View, depth: Int) {
                            if (v is TextView && v.hasOnClickListeners()) dates += v
                            if (v is ViewGroup && depth < 3 && v.childCount <= 12)
                                for (i in 0 until v.childCount) collect(v.getChildAt(i), depth + 1)
                        }
                        collect(child, 0)
                        if (dates.size != 2 || !option(child, dates[0], dates[0], "从 ") ||
                            !option(child, dates[1], dates[1], "至 ")) return null
                    }
                }
                else -> return null
            }
        }
        if (!finish() || result.none { it.children.isNotEmpty() }) return null
        return result
    }
}

/** One set of mutable Glasmio programs per filter button. The worker never owns
 * a View or Activity. An early tap uses Glasmio's normal path without waiting. */
internal class BilibiliMenuPrograms {
    private var started = false
    @Volatile private var ready: GlasmioMenuAnchorState? = null

    fun prepare() {
        if (started || android.os.Build.VERSION.SDK_INT < 33) return
        started = true
        Dispatchers.Default.dispatch(EmptyCoroutineContext) {
            runCatching { GlasmioMenuAnchorState().apply { prewarmShaders() } }
                .onSuccess { ready = it }
                .onFailure { Log.w("LiquidTabSearch", "Menu shader warm-up unavailable", it) }
        }
    }

    fun bind(rect: Rect) = ready?.takeUnless { it.isAcquired }?.also { it.bind(null, rect) }
}

/** The Glasmio popup, its source layer and scheduler lease live only while open.
 * Keep the composition resumed during focus transfer to the popup window. */
internal class BilibiliSearchMenu(private val host: ViewGroup, private val anchor: View) : SavedStateRegistryOwner {
    override val lifecycle = LifecycleRegistry(this)
    private val controller = SavedStateRegistryController.create(this)
    override val savedStateRegistry get() = controller.savedStateRegistry
    private val view = ComposeView(GlasmioContext(host.context))
    private val window = GlasmioWindow.acquire(host.context)
    private var disposed = false
    private val underlay = RenderNode("Bilibili search menu frost")

    fun show(page: View, pager: View?, programs: BilibiliMenuPrograms, dark: Boolean,
             groups: List<Item>, dismiss: () -> Unit) {
        val xy = IntArray(2)
        anchor.getLocationInWindow(xy)
        val rect = Rect(xy[0].toFloat(), xy[1].toFloat(), (xy[0]+anchor.width).toFloat(), (xy[1]+anchor.height).toFloat())
        val menuAnchor = programs.bind(rect)
        // Do not feed the fading trigger, status blur and other lenses back into
        // the menu. Retain just the results, in their parent's coordinate space.
        val results = pager?.takeIf { it.isShown && it.rootView === host.rootView }
        val listNode = results?.let(SurfaceSafeScene::retained)
        val input = results?.takeIf { listNode != null } ?: page
        val source = listNode ?: requireNotNull(SurfaceSafeScene.retained(page))
        val parent = input.parent as View
        host.getLocationInWindow(xy)
        val hostX = xy[0]
        val hostY = xy[1]
        parent.getLocationInWindow(xy)
        // Keep about six texels per blur radius on dense screens. Only the
        // shared frost input changes resolution, never menu text or optics.
        val blurPx = 9f * host.resources.displayMetrics.density
        val scale = (blurPx / 6f).roundToInt().coerceIn(2, 6)
        val radius = blurPx / scale
        underlay.setPosition(0, 0, (host.width + scale - 1) / scale, (host.height + scale - 1) / scale)
        underlay.setClipToBounds(true)
        underlay.setRenderEffect(RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP))
        val layer = underlay.beginRecording()
        try {
            layer.drawColor(if (dark) 0xff17181a.toInt() else Color.WHITE)
            layer.scale(1f / scale, 1f / scale)
            layer.translate((xy[0] - hostX - parent.scrollX).toFloat(), (xy[1] - hostY - parent.scrollY).toFloat())
            SurfaceSafeScene.draw(layer, input, source, SurfaceSafeScene.paths(input))
            layer.drawColor(if (dark) 0x48777581 else 0x44ffffff)
        } finally { underlay.endRecording() }
        controller.performRestore(null)
        lifecycle.currentState = Lifecycle.State.RESUMED
        view.setViewTreeLifecycleOwner(this)
        view.setViewTreeSavedStateRegistryOwner(this)
        view.setParentCompositionContext(window.recomposer)
        view.setContent {
            GlasmioTheme(isDark = dark) {
                val scene = rememberLayerBackdrop {
                    val canvas = drawContext.canvas.nativeCanvas
                    val save = canvas.save()
                    try {
                        canvas.scale(scale.toFloat(), scale.toFloat())
                        canvas.drawRenderNode(underlay)
                    } finally { canvas.restoreToCount(save) }
                }
                Box(Modifier.fillMaxSize()) {
                    // Popup coordinates belong to a different Compose owner. Both menu
                    // levels resolve the recorded layer through its screen position.
                    Box(Modifier.fillMaxSize().graphicsLayer().layerBackdrop(scene).trackBackdropPosition(scene))
                    GlasmioCascadingMenu(
                        anchorBounds = rect, items = groups, title = "筛选",
                        expandedDescription = "收起", collapsedDescription = "展开",
                        backdrop = scene, morphFromAnchor = true, menuAnchorState = menuAnchor,
                        onTriggerAlphaChanged = { if (!disposed) anchor.alpha = it.coerceIn(0f, 1f) },
                        onDismiss = { if (!disposed) host.post { if (!disposed) dismiss() } },
                    )
                }
            }
        }
        host.addView(view, -1, -1)
    }

    fun dispose() {
        if (disposed) return
        disposed = true
        anchor.alpha = 1f
        view.disposeComposition()
        underlay.discardDisplayList()
        host.removeView(view)
        lifecycle.currentState = Lifecycle.State.DESTROYED
        window.release(host.context, true)
    }
}
