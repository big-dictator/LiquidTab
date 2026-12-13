package io.github.offlineglass.hook.adapters.personalassistant

import android.appwidget.AppWidgetHostView
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.os.Trace
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/** The floating preview and the cell placeholder have separate native clipping owners. */
internal object AssistantWidgetDrag {
    private val previews = WeakHashMap<View, Unit>()
    private class PreviewSource(val host: WeakReference<View>, val replayed: Boolean, val editor: Boolean,
                                val image: WeakReference<ImageView>, val material: AssistantDragMaterial?)
    private val materialPreviews = WeakHashMap<View, PreviewSource>()
    private var stackShape: AssistantStackDragShape? = null
    private var ownsPreview: (View) -> Boolean = { false }
    private class Placeholder(val original: Drawable, val fill: Drawable, val nativeClip: Boolean)
    private val placeholders = WeakHashMap<ImageView, Placeholder>()
    private var updatingPlaceholder = false

    fun isPreviewOwner(view: View) = ownsPreview(view) && AssistantGlass.inOverlay(view)

    fun materialSource(view: View): View? = materialPreviews[view]?.host?.get()?.takeIf { isPreviewOwner(view) }

    fun replayedHost(view: View): View? = materialPreviews[view]?.takeIf { it.replayed }?.host?.get()
        ?.takeIf { isPreviewOwner(view) }

    fun isMaterialPreview(view: View) = materialSource(view) != null
    fun inheritsMaterial(view: View) = materialPreviews[view]?.material != null
    fun previewGeometry(view: View): AssistantDesktopWidgetEffect.Geometry? {
        val source = materialPreviews[view] ?: return null
        val image = source.image.get()?.takeIf { it.parent === view } ?: return null
        return source.material?.geometry(image, !source.replayed)
    }
    fun isEditorReplay(view: View) = materialPreviews[view]?.editor == true && isMaterialPreview(view)

    fun install(loader: ClassLoader, onPreviewChanged: (View) -> Unit) {
        fun view(name: String) = Class.forName("${AssistantGlass.PACKAGE}.$name", false, loader).asSubclass(View::class.java)
        val present = view("core.blur.BlurPresentDrawView")
        val drag = view("core.blur.BlurDragView").asSubclass(ViewGroup::class.java)
        val dragLayer = view("homepage.cell.view.DragLayer").asSubclass(ViewGroup::class.java)
        val cell = view("homepage.cell.view.CellLayout").asSubclass(ViewGroup::class.java)
        val placeholder = view("homepage.cell.view.CellBackground").asSubclass(ImageView::class.java)
        ownsPreview = { target -> present.isInstance(target) && drag.isInstance(target.parent) &&
            dragLayer.isInstance(target.parent?.parent) }
        runCatching {
            installPreviewMaterial(present, view("core.blur.BlurBitmapPresentDrawView").asSubclass(present),
                dragLayer, view("core.view.WidgetCardView"),
                view("core.view.WidgetHostView").asSubclass(AppWidgetHostView::class.java),
                runCatching { view("core.view.MaMlHostView") }.getOrNull(), onPreviewChanged)
        }.onFailure { Log.w("LiquidTabAssistant", "Drag preview material binding unavailable", it) }

        val wrapPreview = object : XC_MethodHook() {
            override fun afterHookedMethod(p: MethodHookParam) {
                if (p.hasThrowable() || !AssistantGlass.onMain()) return
                val target = p.thisObject as View
                val parent = target.parent as? View ?: return
                if (!drag.isInstance(parent) || !dragLayer.isInstance(parent.parent) || !AssistantGlass.inOverlay(parent)) return
                previews[target] = Unit
                traced("LiquidTab Assistant drag preview outline") { AssistantGlass.refreshContour(target) }
            }
        }
        fun hook(name: String, vararg types: Class<*>) {
            val method = present.getMethod(name, *types).also { require(it.returnType == Void.TYPE) }
            XposedBridge.hookMethod(method, wrapPreview)
        }
        hook("setWidgetRadius", Float::class.javaPrimitiveType!!)
        hook("setClipRoundCorner", Boolean::class.javaPrimitiveType!!)

        fun accepts(target: ImageView): Boolean = placeholder.isInstance(target) &&
            cell.isInstance(target.parent) && AssistantGlass.inOverlay(target)
        fun applyPlaceholder(target: ImageView) {
            if (updatingPlaceholder || !accepts(target)) return
            stackShape?.setPlaceholder(target)
            val previous = placeholders[target]
            val original = target.drawable
            if (previous != null && previous.fill === original) {
                AssistantGlass.refreshContour(target)
                return
            }
            if (previous != null) {
                placeholders.remove(target)
                target.clipToOutline = previous.nativeClip
            }
            if (original == null || !AssistantGlass.usesLiquidBackdrops()) return
            val fill = if (original is BitmapDrawable) {
                val id = target.resources.getIdentifier(
                    "pa_stack_widget_card_view_background_color", "color", AssistantGlass.PACKAGE,
                )
                if (id == 0) return
                // Preserve the native matrix's dimensions. The outline now masks the fill.
                val width = original.intrinsicWidth
                val height = original.intrinsicHeight
                object : ColorDrawable(target.context.getColor(id)) {
                    override fun getIntrinsicWidth() = width
                    override fun getIntrinsicHeight() = height
                }
            } else original
            traced("LiquidTab Assistant drag placeholder outline") {
                placeholders[target] = Placeholder(original, fill, target.clipToOutline)
                target.clipToOutline = true
                AssistantGlass.refreshContour(target)
                if (fill !== original) {
                    updatingPlaceholder = true
                    try { target.setImageDrawable(fill) } finally { updatingPlaceholder = false }
                }
            }
        }
        val updateImage = object : XC_MethodHook() {
            override fun afterHookedMethod(p: MethodHookParam) {
                if (!p.hasThrowable() && AssistantGlass.onMain()) applyPlaceholder(p.thisObject as ImageView)
            }
        }
        XposedBridge.hookMethod(placeholder.getMethod("setImageBitmap", Bitmap::class.java), updateImage)
        XposedBridge.hookMethod(placeholder.getMethod("setImageDrawable", Drawable::class.java), updateImage)
        // The first native image is assigned before the placeholder is attached to its cell.
        val add = cell.getDeclaredMethod("addView", View::class.java, Int::class.javaPrimitiveType,
            ViewGroup.LayoutParams::class.java).also { require(it.returnType == Void.TYPE) }
        XposedBridge.hookMethod(add, object : XC_MethodHook() {
            override fun afterHookedMethod(p: MethodHookParam) {
                val target = p.args[0] as? ImageView ?: return
                if (!p.hasThrowable() && AssistantGlass.onMain() && placeholder.isInstance(target)) applyPlaceholder(target)
            }
        })
    }

    private fun installPreviewMaterial(
        present: Class<out View>,
        bitmapPreview: Class<out View>,
        dragLayer: Class<out View>,
        card: Class<out View>,
        remote: Class<out AppWidgetHostView>,
        maml: Class<out View>?,
        onPreviewChanged: (View) -> Unit,
    ) {
        val bool = Boolean::class.javaPrimitiveType!!
        val getImage = present.getMethod("getImageView")
        val image = getImage.returnType.asSubclass(ImageView::class.java)
        val getSource = image.getMethod("getPresentDrawView").also { require(it.returnType == View::class.java) }
        val getHost = card.getMethod("getHostView").also { require(it.returnType.isInterface) }
        val getClip = present.getMethod("getClipRoundCorner").also { require(it.returnType == bool) }
        val stack = runCatching {
            AssistantStackDragShape(card.classLoader!!, card, getHost) { remote.isInstance(it) || maml?.isInstance(it) == true }
        }.onFailure { Log.w("LiquidTabAssistant", "Stack drag page binding unavailable", it) }.getOrNull()
        stackShape = stack
        val support = present.getMethod("supportWidgetBackgroundBlur").also { require(it.returnType == bool) }
        val needsBlur = present.getMethod("needBackgroundBlur").also { require(it.returnType == bool) }
        val target = present.getMethod("getTargetBackgroundBlurView").also { require(it.returnType == View::class.java) }
        val getDragging = card.getMethod("isDragging").also { require(it.returnType == bool) }
        val activeLayers = WeakHashMap<View, WeakReference<View>>()
        val dragSources = WeakHashMap<View, WeakReference<View>>()
        val bitmapSources = WeakHashMap<View, WeakReference<View>>()
        class DragOrigin(source: View, page: View, host: View,
                        val liveMaterial: AssistantDragMaterial?, val bitmapMaterial: AssistantDragMaterial?) {
            val source = WeakReference(source)
            val page = WeakReference(page)
            val host = WeakReference(host)
        }
        val origins = WeakHashMap<View, DragOrigin>()
        class ReplayLayout(source: View, val listener: View.OnLayoutChangeListener) {
            val source = WeakReference(source)
        }
        val replayLayouts = WeakHashMap<View, ReplayLayout>()
        val main = Handler(Looper.getMainLooper())

        fun releaseLayout(preview: View) {
            val previous = replayLayouts.remove(preview) ?: return
            previous.source.get()?.removeOnLayoutChangeListener(previous.listener)
        }

        fun syncReplayLayout(preview: View) {
            val content = getImage.invoke(preview) as? ImageView ?: return
            val source = getSource.invoke(content) as? View
            val old = replayLayouts[preview]
            if (old != null && source != null && old.source.get() === source) return
            releaseLayout(preview)
            // Native replaces the source pointer without invalidating the ImageView.
            // Equal-size pages reuse its display list, including the previous widget's children.
            content.invalidate()
            if (source == null || content.parent !== preview || !card.isInstance(source)) return
            val imageRef = WeakReference(content)
            val listener = View.OnLayoutChangeListener { _, l,t,r,b, oldL,oldT,oldR,oldB ->
                if (l != oldL || t != oldT || r != oldR || b != oldB) imageRef.get()?.invalidate()
            }
            source.addOnLayoutChangeListener(listener)
            replayLayouts[preview] = ReplayLayout(source, listener)
        }
        fun layerOf(preview: View) = (preview.parent as? View)?.parent as? View
        fun widgetHost(source: View): View? {
            val host = (if (card.isInstance(source)) getHost.invoke(source) else source) as? View
            return host?.takeIf { (it === source || it.parent === source) &&
                (remote.isInstance(it) || maml?.isInstance(it) == true) }
        }

        fun resolveWidgetHost(preview: View, content: ImageView, live: View?, captured: View?, inherited: View?): View? {
            if (!isPreviewOwner(preview)) return null
            val nativeClip = getClip.invoke(preview) == true
            if (needsBlur.invoke(preview) != true ||
                target.invoke(preview) !== preview || content.parent !== preview) {
                stack?.setPreview(preview, null, nativeClip)
                return null
            }
            val layer = layerOf(preview)
            if (live != null && layer != null && live.parent === layer && card.isInstance(live)) {
                val host = widgetHost(live)
                if (host != null && AssistantGlass.hasWidgetBackdrop(host)) {
                    val outline = stack?.replayOutline(host, live, content)
                    if (outline != null) {
                        stack.setPreview(preview, outline, nativeClip)
                        return host
                    }
                }
            }
            if (inherited == null && support.invoke(preview) != true) {
                stack?.setPreview(preview, null, nativeClip)
                return null
            }
            val page = stack?.page(layer) ?: stack?.fromSelection(layer, live)
            val stackBitmap = page != null && captured != null && captured === page.outer.get() &&
                dragSources[layer]?.get() === captured && getDragging.invoke(captured) == true
            val stackLive = page != null && live != null && live === page.card.get()
            // Native forwards the outer stack's false clip flag to the smaller selected page.
            // Its source view has its own outline. The origin placeholder still covers the full stack.
            if (page != null && (stackLive || stackBitmap)) {
                val shape = if (stackLive) page.cardOutline else page.stackOutline
                stack?.setPreview(preview, shape, nativeClip)
                return page.host.get()
            }
            stack?.setPreview(preview, null, nativeClip)
            if (inherited != null) return inherited
            if (!preview.clipToOutline) return null
            if (live != null) return widgetHost(live)
            val source = captured ?: return null
            if (dragSources[layer]?.get() !== source || getDragging.invoke(source) != true) return null
            return widgetHost(source)
        }

        fun update(preview: View) {
            if (!isPreviewOwner(preview)) return
            val imageView = getImage.invoke(preview) as? ImageView ?: return
            val live = getSource.invoke(imageView) as? View
            val layer = layerOf(preview)
            val captured = bitmapSources[preview]?.get()
            val origin = origins[layer]
            // Bitmap assignment and direct replay are distinct native operations. Bind the
            // material only when the assigned source belongs to this exact drag.
            val liveHost = live?.takeIf { it.rootView === preview.rootView }?.let(::widgetHost)
            val material = when {
                live != null && liveHost != null -> {
                    val saved = origin?.takeIf { it.page.get() === live && it.host.get() === liveHost }?.liveMaterial
                    saved ?: AssistantGlass.dragMaterial(liveHost, live)
                }
                live == null && captured != null && origin?.source?.get() === captured &&
                    origin.host.get() === origin.page.get()?.let(::widgetHost) -> origin.bitmapMaterial
                else -> null
            }
            val inheritedHost = material?.let { liveHost ?: origin?.host?.get() }
            val host = resolveWidgetHost(preview, imageView, live, captured, inheritedHost)
            if (host == null) {
                if (materialPreviews.remove(preview) != null) onPreviewChanged(preview)
                return
            }
            val replayed = !bitmapSources.containsKey(preview)
            val editor = replayed && host.parent?.parent === layerOf(preview)
            val prior = materialPreviews[preview]
            val transferred = material.takeIf { inheritedHost === host }
            if (prior != null && prior.host.get() === host && prior.replayed == replayed && prior.editor == editor &&
                prior.image.get() === imageView && prior.material == transferred) return
            materialPreviews[preview] = PreviewSource(WeakReference(host), replayed, editor, WeakReference(imageView), transferred)
            val label = if (replayed) "LiquidTab drag live widget material" else "LiquidTab drag bitmap widget material"
            traced(label) { onPreviewChanged(preview) }
        }

        val lifecycle = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                if (AssistantGlass.usesLiquidBackdrops()) syncReplayLayout(v)
                if (isPreviewOwner(v)) layerOf(v)?.let { activeLayers[v.rootView] = WeakReference(it) }
                update(v)
            }
            override fun onViewDetachedFromWindow(v: View) {
                releaseLayout(v)
                val layer = layerOf(v)
                if (layer != null) {
                    if (activeLayers[v.rootView]?.get() === layer) activeLayers.remove(v.rootView)
                    dragSources.remove(layer)
                    origins.remove(layer)
                    stack?.finish(layer)
                }
                stack?.setPreview(v, null, getClip.invoke(v) == true)
                bitmapSources.remove(v)
                // Complete the native subtree's detach before restoring a replayed source.
                if (materialPreviews.remove(v) != null) main.post { onPreviewChanged(v) }
            }
        }
        // DragLayer sets support before attaching, then assigns the live source. The same
        // preview is reused across drags and its sibling may only contain an empty image.
        val tracked = WeakHashMap<View, Unit>()
        fun change(replacesImage: Boolean) = object : XC_MethodHook() {
            override fun afterHookedMethod(p: MethodHookParam) {
                if (p.hasThrowable() || !AssistantGlass.onMain()) return
                val preview = p.thisObject as View
                if (!ownsPreview(preview)) return
                if (tracked.put(preview, Unit) == null) {
                    preview.addOnAttachStateChangeListener(lifecycle)
                    // Bitmap bounds are configured during ImageView layout, after the preview
                    // has already accepted its source. Refresh once for the final image bounds.
                    (getImage.invoke(preview) as? ImageView)?.addOnLayoutChangeListener { imageView, l,t,r,b, ol,ot,or,ob ->
                        if (l != ol || t != ot || r != or || b != ob) {
                            val parent = imageView.parent as? View
                            if (parent != null && inheritsMaterial(parent) && isPreviewOwner(parent)) onPreviewChanged(parent)
                        }
                    }
                }
                if (replacesImage) {
                    bitmapSources.remove(preview)
                    if (AssistantGlass.usesLiquidBackdrops() || replayLayouts.containsKey(preview)) syncReplayLayout(preview)
                }
                update(preview)
            }
        }
        val setSource = present.getMethod("setPresentDrawView", View::class.java, Float::class.javaPrimitiveType)
        for (setter in listOf(present.getMethod("setSupportBlur", bool),
            present.getMethod("setClipRoundCorner", bool), setSource)) {
            require(setter.declaringClass == present && setter.returnType == Void.TYPE)
            XposedBridge.hookMethod(setter, change(setter == setSource))
        }

        // A local drag sets support, attaches the DragLayer and marks the actual source
        // card as dragging before assigning a bitmap. External drag shadows have no source card.
        val setSupport = dragLayer.getMethod("setSupportBlur", bool).also {
            require(it.declaringClass == dragLayer && it.returnType == Void.TYPE)
        }
        XposedBridge.hookMethod(setSupport, object : XC_MethodHook() {
            override fun beforeHookedMethod(p: MethodHookParam) {
                if (!AssistantGlass.onMain()) return
                val layer = p.thisObject as View
                dragSources.remove(layer)
                origins.remove(layer)
                stack?.finish(layer)
                if (AssistantGlass.inOverlay(layer)) activeLayers[layer.rootView] = WeakReference(layer)
            }
        })
        val setDragging = card.getMethod("setDragging", bool).also {
            require(it.declaringClass == getDragging.declaringClass && it.returnType == Void.TYPE)
        }
        XposedBridge.hookMethod(setDragging, object : XC_MethodHook() {
            override fun afterHookedMethod(p: MethodHookParam) {
                if (p.hasThrowable() || !AssistantGlass.onMain()) return
                val source = p.thisObject as View
                if (!card.isInstance(source) || !AssistantGlass.inOverlay(source)) return
                val layer = activeLayers[source.rootView]?.get() ?: return
                if (!AssistantGlass.inOverlay(layer) || layer.rootView !== source.rootView) return
                if (p.args[0] == true) {
                    val page = stack?.start(layer, source)?.card?.get() ?: stack?.selected(source) ?: source
                    val host = widgetHost(page) ?: return
                    dragSources[layer] = WeakReference(source)
                    val live = AssistantGlass.dragMaterial(host, page)
                    val bitmap = if (page === source) live else AssistantGlass.dragMaterial(host, source)
                    origins[layer] = DragOrigin(source, page, host, live, bitmap)
                } else if (dragSources[layer]?.get() === source) {
                    dragSources.remove(layer)
                    origins.remove(layer)
                }
            }
        })
        val setBitmap = bitmapPreview.getDeclaredMethod("setImageBitmap", Bitmap::class.java).also {
            require(it.returnType == Void.TYPE)
        }
        XposedBridge.hookMethod(setBitmap, object : XC_MethodHook() {
            override fun afterHookedMethod(p: MethodHookParam) {
                if (p.hasThrowable() || !AssistantGlass.onMain()) return
                val preview = p.thisObject as View
                if (!isPreviewOwner(preview)) return
                bitmapSources.remove(preview)
                val bitmap = p.args[0] as? Bitmap
                if (bitmap != null && !bitmap.isRecycled) {
                    val source = dragSources[layerOf(preview)]
                    val content = getImage.invoke(preview) as ImageView
                    if (source?.get() != null && (content.drawable as? BitmapDrawable)?.bitmap === bitmap) {
                        bitmapSources[preview] = source
                    }
                }
                update(preview)
            }
        })
    }

    fun refresh() {
        stackShape?.refresh()
        previews.keys.toList().filter(AssistantGlass::inOverlay).forEach(AssistantGlass::refreshContour)
        if (AssistantGlass.usesLiquidBackdrops()) return
        val previous = placeholders.entries.map { it.key to it.value }
        placeholders.clear()
        for ((view, placeholder) in previous) {
            if (view.drawable !== placeholder.fill) continue
            view.clipToOutline = placeholder.nativeClip
            AssistantGlass.refreshContour(view)
            if (placeholder.fill !== placeholder.original) view.setImageDrawable(placeholder.original)
        }
    }

    private inline fun traced(name: String, action: () -> Unit) {
        Trace.beginSection(name)
        try {
            action()
        } finally {
            Trace.endSection()
        }
    }
}
