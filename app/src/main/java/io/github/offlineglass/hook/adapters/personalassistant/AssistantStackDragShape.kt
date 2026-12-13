package io.github.offlineglass.hook.adapters.personalassistant

import android.graphics.Matrix
import android.graphics.Outline
import android.graphics.Rect
import android.graphics.RectF
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.util.WeakHashMap
import kotlin.math.roundToInt

/** A stack shadow displays just the selected page, while its cell placeholder spans the stack. */
internal class AssistantStackDragShape(
    loader: ClassLoader,
    private val card: Class<out View>,
    private val getHost: Method,
    private val isWidgetHost: (View) -> Boolean,
) {
    private val stack = Class.forName("${AssistantGlass.PACKAGE}.homepage.stack.StackHostView", false, loader)
        .asSubclass(ViewGroup::class.java)
    private val loop = Class.forName("${AssistantGlass.PACKAGE}.homepage.stack.StackLoopView", false, loader)
        .asSubclass(ViewGroup::class.java)
    private val getLoop = stack.getMethod("getStackLoopView").also { require(it.returnType == loop) }
    private val getShown = loop.getMethod("getCurrentShownCardView").also { require(it.returnType == View::class.java) }

    class Page(
        val outer: WeakReference<View>, val card: WeakReference<View>, val host: WeakReference<View>,
        val cardOutline: ViewOutlineProvider, val stackOutline: ViewOutlineProvider,
    )

    private class Owned(val original: ViewOutlineProvider?, var nativeClip: Boolean, var shape: ViewOutlineProvider)
    private val pages = WeakHashMap<View, Page>()
    private val pageAtRoot = WeakHashMap<View, WeakReference<View>>()
    private val owned = WeakHashMap<View, Owned>()
    private val committedPreview = WeakHashMap<View, ViewOutlineProvider>()

    fun selected(source: View): View? {
        if (!card.isInstance(source)) return null
        val container = getHost.invoke(source) as? View ?: return null
        if (!stack.isInstance(container) || container.parent !== source) return null
        val pagesView = getLoop.invoke(container) as? ViewGroup ?: return null
        if (pagesView.parent !== container) return null
        val selected = getShown.invoke(pagesView) as? View ?: return null
        return selected.takeIf { card.isInstance(it) && it.parent === pagesView }
    }

    fun start(layer: View, source: View): Page? {
        if (!AssistantGlass.inOverlay(source) || source.rootView !== layer.rootView) return null
        val selected = selected(source) ?: return null
        val host = getHost.invoke(selected) as? View ?: return null
        if (!isWidgetHost(host) || host.parent !== selected || !host.clipToOutline) return null
        val outline = Outline()
        val provider = host.outlineProvider ?: return null
        unwrap(provider)?.getOutline(host, outline)
        val rect = Rect()
        if (!outline.getRect(rect) || rect.isEmpty || !outline.radius.isFinite() || outline.radius < 0f) return null
        val inner = mappedOutline(host, selected, rect, outline.radius) ?: return null
        val outer = mappedOutline(host, source, rect, outline.radius) ?: return null
        return Page(WeakReference(source), WeakReference(selected), WeakReference(host), inner, outer).also {
            pages[layer] = it
            pageAtRoot[layer.rootView] = WeakReference(layer)
        }
    }

    fun finish(layer: View) {
        if (pageAtRoot[layer.rootView]?.get() === layer) pageAtRoot.remove(layer.rootView)
        pages.remove(layer)
    }

    fun page(layer: View?) = pages[layer]

    // Some callers populate the preview directly. The native selected page and owning loop
    // still identify the same stack without depending on the order of setDragging/attachment.
    fun fromSelection(layer: View?, source: View?): Page? {
        if (layer == null || source == null || !card.isInstance(source)) return null
        val owner = source.parent as? View ?: return null
        if (!loop.isInstance(owner) || getShown.invoke(owner) !== source) return null
        var parent = owner.parent as? View
        repeat(6) {
            val candidate = parent ?: return null
            if (stack.isInstance(candidate)) {
                val outer = candidate.parent as? View ?: return null
                if (getLoop.invoke(candidate) !== owner || !card.isInstance(outer) || getHost.invoke(outer) !== candidate)
                    return null
                return start(layer, outer)
            }
            parent = candidate.parent as? View
        }
        return null
    }

    fun setPreview(view: View, shape: ViewOutlineProvider?, nativeClip: Boolean) {
        if (shape == null) committedPreview.remove(view) else committedPreview[view] = shape
        apply(view, shape, nativeClip)
    }

    fun setPlaceholder(view: View) {
        val shape = pageAtRoot[view.rootView]?.get()?.let { pages[it] }?.stackOutline
        apply(view, shape, true)
    }

    fun refresh() {
        if (AssistantGlass.usesLiquidBackdrops()) {
            committedPreview.forEach { (view, shape) ->
                if (AssistantGlass.inOverlay(view)) apply(view, shape, owned[view]?.nativeClip ?: false)
            }
        } else {
            for ((view, state) in owned.entries.toList()) apply(view, null, state.nativeClip)
        }
    }

    private fun apply(view: View, shape: ViewOutlineProvider?, nativeClip: Boolean) {
        val previous = owned[view]
        val current = unwrap(view.outlineProvider)
        if (shape == null || !AssistantGlass.usesLiquidBackdrops()) {
            if (previous != null) {
                owned.remove(view)
                if (current === previous.shape) {
                    view.outlineProvider = previous.original
                    view.clipToOutline = nativeClip
                }
            }
            return
        }
        if (previous == null || current !== previous.shape) owned[view] = Owned(current, nativeClip, shape)
        else {
            previous.nativeClip = nativeClip
            previous.shape = shape
        }
        if (current !== shape) view.outlineProvider = shape
        if (!view.clipToOutline) view.clipToOutline = true
        AssistantGlass.refreshContour(view)
    }

    private fun unwrap(provider: ViewOutlineProvider?) =
        if (provider is AssistantWidgetContour) provider.nativeProvider() else provider

    // On collapse the editor has already moved the selected page out of its loop.
    // PresentDrawImageView draws that page directly in the image's local coordinates.
    fun replayOutline(host: View, page: View, image: View): ViewOutlineProvider? {
        if (!card.isInstance(page) || getHost.invoke(page) !== host || host.parent !== page || !host.clipToOutline)
            return null
        val outline = Outline()
        unwrap(host.outlineProvider)?.getOutline(host, outline) ?: return null
        val rect = Rect()
        if (!outline.getRect(rect) || rect.isEmpty || !outline.radius.isFinite() || outline.radius < 0f) return null
        return mappedOutline(host, page, rect, outline.radius, image)
    }

    private fun mappedOutline(host: View, reference: View, rect: Rect, radius: Float, replayImage: View? = null): ViewOutlineProvider? {
        val width = reference.width
        val height = reference.height
        if (width <= 0 || height <= 0) return null
        val matrix = Matrix()
        host.transformMatrixToGlobal(matrix)
        reference.transformMatrixToLocal(matrix)
        if (!matrix.rectStaysRect()) return null
        val local = RectF(rect)
        matrix.mapRect(local)
        if (!local.intersect(0f, 0f, width.toFloat(), height.toFloat())) return null
        val r = matrix.mapRadius(radius)
        if (!r.isFinite()) return null
        val imageRef = replayImage?.let(::WeakReference)
        return object : ViewOutlineProvider() {
            override fun getOutline(v: View, outline: Outline) {
                if (imageRef != null) {
                    val image = imageRef.get() ?: return
                    if (image.parent !== v) return
                    val x = image.left - image.scrollX
                    val y = image.top - image.scrollY
                    outline.setRoundRect(local.left.roundToInt() + x, local.top.roundToInt() + y,
                        local.right.roundToInt() + x, local.bottom.roundToInt() + y, r)
                    outline.alpha = 1f
                    return
                }
                val sx = v.width.toFloat() / width
                val sy = v.height.toFloat() / height
                outline.setRoundRect((local.left * sx).roundToInt(), (local.top * sy).roundToInt(),
                    (local.right * sx).roundToInt(), (local.bottom * sy).roundToInt(), r * minOf(sx, sy))
                outline.alpha = 1f
            }
        }
    }
}
