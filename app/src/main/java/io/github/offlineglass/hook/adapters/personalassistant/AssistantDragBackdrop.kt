package io.github.offlineglass.hook.adapters.personalassistant

import android.graphics.BlendMode
import android.graphics.BlendModeColorFilter
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.RenderEffect
import android.view.View
import android.view.SurfaceControl
import android.view.WindowManager
import java.lang.ref.WeakReference
import kotlin.math.ceil
import kotlin.math.floor

/** Maps HWUI's visible, axis-aligned surface snapshot back onto the widget being drawn. */
internal class AssistantDragBackdrop(
    view: View,
    val spec: AssistantDesktopWidgetEffect.Spec,
    shape: AssistantDesktopWidgetEffect.Geometry,
    private val panel: Boolean = false,
) {
    var shape = shape
        private set

    fun resize(next: AssistantDesktopWidgetEffect.Geometry) {
        check(panel)
        if (shape == next) return
        shape = next
        mapping = null
        current = null
        session?.resize(next)
    }
    private val transform = Matrix()
    private val inverse = Matrix()
    private val values = FloatArray(9)
    private val bounds = RectF()
    // StackBlurColorUtil writes this native role tag after every setMiSelfBlur change.
    private val selfBlurTag = if (panel) 0 else view.resources.getIdentifier("tag_current_blur_radius", "id", AssistantGlass.PACKAGE)
    private var density = view.resources.displayMetrics.density
    private var dark = AssistantLiveGlass.isDark(view)
    private var mapping: AssistantDesktopWidgetEffect.Mapping? = null
    private var lastSurface: WeakReference<View>? = null
    private var lastTarget: WeakReference<View>? = null
    private var session: AssistantDesktopWidgetEffect.DragSession? = null
    var current: RenderEffect? = null
        private set

    fun release() {
        session = null
        mapping = null
        current = null
        lastSurface = null
        lastTarget = null
    }

    // Backdrops read the current render target. The parent's rotation/translation is only applied
    // *after* a promoted parent layer has finished drawing its children on that local target.
    private fun layerAbove(view: View): View? {
        var parent = view.parent as? View
        while (parent != null) {
            if (parent.layerType == View.LAYER_TYPE_HARDWARE ||
                (selfBlurTag != 0 && ((parent.getTag(selfBlurTag) as? Int) ?: 0) > 0)) return parent
            val alpha = parent.alpha * parent.transitionAlpha
            if (alpha > 0f && alpha < 1f && parent.getHasOverlappingRendering()) return parent
            parent = parent.parent as? View
        }
        return null
    }

    // Off-window pages can become visible in a single native reorder. Keep a prepared
    // material on the node even before the compositor has a non-empty crop to sample.
    private fun uncropped(view: View): RenderEffect? =
        current ?: if (panel) resolveEffect(view, 0f, 0f, 1f, 0f, 0f, 1f, view.width, view.height, 1f)
        else AssistantDesktopWidgetEffect.create(view, spec, shape)?.also { current = it }

    fun resolve(view: View, target: View = view, bufferTransform: Int = 0): RenderEffect? {
        // The grid animates expandedAlpha on the widget host, then transfers it to the
        // card for collapse. The backdrop on the card must inherit just the intervening
        // content opacity. The compositor already applies the card's own alpha.
        var node = view
        var opacity = 1f
        while (node !== target) {
            opacity *= if (node.visibility == View.VISIBLE) node.alpha * node.transitionAlpha else 0f
            node = node.parent as? View ?: return null
        }
        opacity = opacity.coerceIn(0f, 1f)
        if (opacity == 0f) {
            mapping = null
            current = transparent
            return transparent
        }
        val newDensity = view.resources.displayMetrics.density
        val newDark = AssistantLiveGlass.isDark(view)
        if (newDensity != density || newDark != dark) {
            release()
            density = newDensity
            dark = newDark
        }
        val root = target.rootView
        if (view !== target && view.rootView !== root) return null
        val layer = layerAbove(target)
        val surface = layer ?: root
        if (lastSurface?.get() !== surface || lastTarget?.get() !== target) {
            // Grid, drag preview and loop may have identical sizes but unrelated crop origins.
            lastSurface = WeakReference(surface)
            lastTarget = WeakReference(target)
            mapping = null
            current = null
        }
        if (view.width <= 0 || view.height <= 0 || target.width <= 0 || target.height <= 0) return uncropped(view)
        val insetLeft: Int
        val insetTop: Int
        val surfaceWidth: Int
        val surfaceHeight: Int
        if (layer != null) {
            insetLeft = 0
            insetTop = 0
            // SkiaGpuPipeline allocates render-layer textures in 64-pixel blocks. View clips are
            // applied to the output independently; HWUI crops its input against the texture.
            surfaceWidth = layerExtent(surface.width)
            surfaceHeight = layerExtent(surface.height)
        } else {
            val lp = root.layoutParams as? WindowManager.LayoutParams
            val insets = lp?.let { surfaceInsets?.get(it) as? Rect }
            insetLeft = insets?.left ?: 0
            insetTop = insets?.top ?: 0
            surfaceWidth = root.width + insetLeft + (insets?.right ?: 0)
            surfaceHeight = root.height + insetTop + (insets?.bottom ?: 0)
        }
        fun toSurface(node: View) {
            transform.reset()
            node.transformMatrixToGlobal(transform)
            surface.transformMatrixToLocal(transform)
            if (layer == null) {
                transform.postConcat(root.matrix)
                transform.postTranslate(insetLeft.toFloat(), insetTop.toFloat())
            }
        }
        // A stack card can isolate its contents in a transparent layer. Its own backdrop
        // samples the parent composition, while the lens shape lives in the padded child.
        toSurface(view)
        if (!transform.isAffine || !transform.invert(inverse)) return uncropped(view)
        if (view !== target) toSurface(target)
        if (!transform.isAffine) return uncropped(view)
        bounds.set(0f, 0f, target.width.toFloat(), target.height.toFloat())
        transform.mapRect(bounds)
        val left = maxOf(0f, bounds.left)
        val top = maxOf(0f, bounds.top)
        val right = minOf(surfaceWidth.toFloat(), bounds.right)
        val bottom = minOf(surfaceHeight.toFloat(), bounds.bottom)
        if (right <= left || bottom <= top) {
            // A clipped or transparent effect belongs to the previous frame. The page
            // may reverse direction and reuse its display list before the next pre-draw.
            return resolveEffect(view, 0f, 0f, 1f, 0f, 0f, 1f, 0, 0, opacity)
        }

        // BackdropFilterDrawable rounds out the texture and stretches it to the *fractional*
        // visible bbox. One image texel is therefore not necessarily one surface pixel.
        val width = (ceil(right) - floor(left)).toInt()
        val height = (ceil(bottom) - floor(top)).toInt()
        if (width <= 0 || height <= 0) return uncropped(view)
        val stepX = (right - left) / width
        val stepY = (bottom - top) / height
        inverse.getValues(values)
        val a = values[Matrix.MSCALE_X]
        val b = values[Matrix.MSKEW_Y]
        val c = values[Matrix.MSKEW_X]
        val d = values[Matrix.MSCALE_Y]
        val ox = a * left + c * top + values[Matrix.MTRANS_X]
        val oy = b * left + d * top + values[Matrix.MTRANS_Y]
        val xx = a * stepX
        val yx = b * stepX
        val xy = c * stepY
        val yy = d * stepY
        // An overlay's root buffer can be pre-rotated by Vulkan. Offscreen layers
        // are always in local coordinates, even on a rotated display.
        if (panel && layer == null) when (bufferTransform) {
            SurfaceControl.BUFFER_TRANSFORM_ROTATE_90 -> return resolveEffect(view,
                ox + xy * height, oy + yy * height, -xy, -yy, xx, yx, height, width, opacity)
            SurfaceControl.BUFFER_TRANSFORM_ROTATE_180 -> return resolveEffect(view,
                ox + xx * width + xy * height, oy + yx * width + yy * height,
                -xx, -yx, -xy, -yy, width, height, opacity)
            SurfaceControl.BUFFER_TRANSFORM_ROTATE_270 -> return resolveEffect(view,
                ox + xx * width, oy + yx * width, xy, yy, -xx, -yx, height, width, opacity)
        }
        val clipped = panel || left != bounds.left || top != bounds.top || right != bounds.right || bottom != bounds.bottom
        val clampWidth = if (clipped) width else 0
        val clampHeight = if (clipped) height else 0
        return resolveEffect(view, ox, oy, xx, yx, xy, yy, clampWidth, clampHeight, opacity)
    }

    private fun resolveEffect(view: View, ox: Float, oy: Float, xx: Float, yx: Float,
                              xy: Float, yy: Float, clampWidth: Int, clampHeight: Int, opacity: Float): RenderEffect? {
        val old = mapping
        if (old != null && old.offsetLocalX == ox && old.offsetLocalY == oy &&
            old.localPerPixelX == xx && old.localYPerPixelX == yx &&
            old.localXPerPixelY == xy && old.localPerPixelY == yy &&
            old.imageWidth == clampWidth && old.imageHeight == clampHeight && old.opacity == opacity) return current
        val next = AssistantDesktopWidgetEffect.Mapping(ox, oy, xx, yy, clampWidth, clampHeight, yx, xy, opacity)
        val shared = !panel && opacity == 1f && clampWidth == 0 && clampHeight == 0 &&
            ox == 0f && oy == 0f && xx == 1f && yy == 1f && yx == 0f && xy == 0f
        val effect = if (shared) {
            AssistantDesktopWidgetEffect.create(view, spec, shape)
        } else {
            val moving = session ?: AssistantDesktopWidgetEffect.createDrag(view, spec, shape, panel)?.also { session = it }
            moving?.effect(next)
        } ?: return current
        mapping = next
        current = effect
        return effect
    }

    private companion object {
        val transparent by lazy {
            RenderEffect.createColorFilterEffect(BlendModeColorFilter(Color.TRANSPARENT, BlendMode.SRC))
        }
        fun layerExtent(size: Int) = (size + 63) / 64 * 64
        val surfaceInsets = runCatching {
            WindowManager.LayoutParams::class.java.getField("surfaceInsets").also { require(it.type == Rect::class.java) }
        }.getOrNull()
    }
}
