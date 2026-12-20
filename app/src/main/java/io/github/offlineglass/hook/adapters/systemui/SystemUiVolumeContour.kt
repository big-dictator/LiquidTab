package io.github.offlineglass.hook.adapters.systemui

import android.graphics.Matrix
import android.graphics.Outline
import android.graphics.Path
import android.graphics.RenderNode
import android.view.View
import android.view.ViewTreeObserver
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.util.WeakHashMap

/** Keep clipping on the HWUI container so it moves with the native Z/scale animation. */
internal object SystemUiVolumeContour {
    private var getNode: Method? = null
    private val hosts = WeakHashMap<View, Clip>()
    private val nodes = WeakHashMap<RenderNode, Clip>()
    private val members = WeakHashMap<View, WeakReference<View>>()

    fun install(getter: Method) { getNode = getter }

    private class Backings(layers: List<View>, drawBefore: View?) {
        val layers = layers.map(::WeakReference)
        val drawBefore = drawBefore?.let(::WeakReference)
        var shared = false
            private set

        fun refresh(group: View, owner: View?) {
            val anchor = drawBefore?.get()
            val drawsOwner = if (drawBefore == null) owner?.alpha == 1f
                else anchor?.parent === group && anchor?.visibility == View.VISIBLE
            val current = owner != null && owner.parent === group && owner.isShown &&
                owner.width > 0 && owner.height > 0 && drawsOwner &&
                SystemUiGlass.drawsSecondaryMaterial(owner) && layers.all { ref ->
                    val layer = ref.get() ?: return@all false
                    layer.parent === group && (layer.visibility != View.VISIBLE || layer.alpha <= 0f ||
                        (layer.left == owner.left && layer.top == owner.top &&
                            layer.width == owner.width && layer.height == owner.height && layer.matrix == owner.matrix))
                }
            setShared(group, current)
        }

        fun setShared(group: View, value: Boolean) {
            if (value == shared) return
            shared = value
            layers.forEach { it.get()?.invalidate() }
            group.invalidate()
        }

        fun matches(other: List<View>, anchor: View?) =
            drawBefore?.get() === anchor && layers.size == other.size &&
                layers.indices.all { layers[it].get() === other[it] }
    }

    private class Clip(host: View, surface: View) : View.OnAttachStateChangeListener,
        ViewTreeObserver.OnPreDrawListener {
        val host = WeakReference(host)
        val surface = WeakReference(surface)
        val output = Outline()
        val path = Path()
        var backings: Backings? = null
        private val matrix = Matrix()
        private var observer = WeakReference<ViewTreeObserver>(null)
        private var original = false
        var active = false
        var publications = 0
        private var left = Int.MIN_VALUE
        private var top = Int.MIN_VALUE
        private var width = 0
        private var height = 0
        private var radius = Float.NaN
        private var smoothing = Float.NaN

        fun observe(view: View) {
            val tree = view.viewTreeObserver
            if (observer.get() === tree || !tree.isAlive) return
            observer.get()?.takeIf { it.isAlive }?.removeOnPreDrawListener(this)
            tree.addOnPreDrawListener(this)
            observer = WeakReference(tree)
        }

        override fun onPreDraw(): Boolean {
            val group = host.get() ?: return true
            val owner = surface.get()
            backings?.refresh(group, owner)
            if (owner == null || owner.parent !== group || !owner.isShown ||
                owner.width <= 0 || owner.height <= 0 || !enabled(owner)) {
                restore(group)
                return true
            }
            val config = SystemUiGlass.config ?: return true
            val r = SystemUiGlass.radius(owner)
            val smooth = SystemUiGlass.cornerSmoothing(owner, config)
            val x = owner.left - group.scrollX
            val y = owner.top - group.scrollY
            if (!active || left != x || top != y || width != owner.width || height != owner.height ||
                matrix != owner.matrix || r != radius || smoothing != smooth) {
                val contour = SystemUiGlass.volumeOutline(owner) ?: return true
                matrix.set(owner.matrix)
                contour.transform(matrix, path)
                path.offset(x.toFloat(), y.toFloat())
                output.setPath(path)
                // This transparent container supplies coverage only, including
                // when the vendor's background outline has zero shadow alpha.
                output.alpha = 0f
                left = x; top = y; width = owner.width; height = owner.height
                radius = r; smoothing = smooth
                if (!active) original = group.clipToOutline
                active = true
                group.invalidateOutline()
            }
            if (!group.clipToOutline) group.clipToOutline = true
            return true
        }

        private fun restore(view: View) {
            if (!active) return
            active = false
            view.clipToOutline = original
            view.invalidateOutline()
        }

        override fun onViewAttachedToWindow(v: View) = observe(v)
        override fun onViewDetachedFromWindow(v: View) {
            observer.get()?.takeIf { it.isAlive }?.removeOnPreDrawListener(this)
            observer.clear()
            backings?.setShared(v, false)
            restore(v)
        }
    }

    fun shareSliderBackdrop(host: View, surface: View, layers: List<View>, drawBefore: View? = null) {
        val clip = hosts[host] ?: return
        if (clip.surface.get() !== surface || layers.isEmpty() || layers.any { it === surface || it.parent !== host } ||
            (drawBefore != null && drawBefore.parent !== host)) return
        val previous = clip.backings
        if (previous?.matches(layers, drawBefore) == true) return
        previous?.setShared(host, false)
        clip.backings = Backings(layers, drawBefore)
    }

    fun sharesSliderBackdrop(layer: View): Boolean {
        val host = members[layer]?.get() ?: return false
        val backing = hosts[host]?.backings ?: return false
        return backing.shared && layer.parent === host && backing.layers.any { it.get() === layer }
    }

    fun bind(host: View, surface: View, vararg layers: View) {
        if (host !== surface && surface.parent !== host) return
        if (host !== surface && hosts[host]?.surface?.get() !== surface) {
            val node = getNode?.invoke(host) as? RenderNode ?: return
            val clip = Clip(host, surface)
            hosts[host]?.let { previous ->
                host.removeOnAttachStateChangeListener(previous)
                previous.onViewDetachedFromWindow(host)
            }
            hosts[host] = clip
            nodes[node] = clip
            host.addOnAttachStateChangeListener(clip)
            if (host.isAttachedToWindow) clip.observe(host)
        }
        for (layer in layers) {
            if (layer !== host && layer.parent !== host) continue
            if (members[layer]?.get() !== host) {
                members[layer] = WeakReference(host)
                layer.invalidateOutline()
            }
        }
    }

    private fun enabled(view: View) = SystemUiGlass.config?.let {
        it.enabled && (SystemUiGlass.circular(view) || it.systemUiGlasmioCurve || it.usesShadeLiquidGlass && it.systemUiShadeContinuousCorners) &&
            SystemUiMaterial.liveBackdrop(SystemUiGlass.modeFor(view))
    } == true

    fun hostOf(layer: View): View? {
        val host = members[layer]?.get() ?: return null
        return host.takeIf { (layer === it || layer.parent === it) && enabled(layer) }
    }

    fun popupClips(surface: View): Boolean {
        val parent = surface.parent as? View ?: return false
        val clip = hosts[parent] ?: return false
        return clip.active && clip.surface.get() === surface && parent.clipToOutline &&
            SystemUiGlass.modeFor(surface) == SystemUiScope.Mode.POPUP
    }

    fun outline(node: RenderNode): Outline? {
        val clip = nodes[node] ?: return null
        if (!clip.active) return null
        if (io.github.offlineglass.BuildConfig.DEBUG) clip.publications++
        return clip.output
    }

    fun status() = hosts.values.filter { it.active }.mapNotNull { clip ->
        clip.surface.get()?.let { "${it.resources.getResourceEntryName(it.id)}/${clip.publications}" }
    }.joinToString(",")
}

