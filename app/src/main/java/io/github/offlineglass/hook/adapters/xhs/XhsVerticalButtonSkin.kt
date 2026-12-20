package io.github.offlineglass.hook.adapters.xhs

import android.graphics.*
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/** Project each native action into the same centered icon-and-label layout. */
internal class XhsVerticalButtonSkin private constructor(
    private val button: ViewGroup, private val icon: ImageView, private val count: TextView,
    private val actionCapsule: RectF, private val index: Int,
) : Drawable() {
    var feedback: XhsPressFeedback? = null
    private var active = false
    private var iconAlpha = 1f
    private var countAlpha = 1f
    private var glyph: RectF? = null
    val hasGlyph get() = glyph != null
    val isBound get() = icon.parent === button && count.parent === button &&
        if (active) button.foreground === this else button.foreground == null

    private data class Source(
        val drawable: Drawable, val composition: Any?, val selected: Boolean, val width: Int, val height: Int,
    ) {
        fun matches(drawable: Drawable?, composition: Any?, icon: ImageView): Boolean =
            this.drawable === drawable && this.composition === composition && selected == icon.isSelected &&
                width == icon.width && height == icon.height
    }

    private var measuredSource: Source? = null
    private var failedSource: Source? = null
    private var lastProbe = 0L
    private var lastDrawable: Drawable? = null
    private var lastProgress: Float? = null
    private var lastSelected = false
    private var lastComposition: Any? = null
    private val progressGetter = runCatching {
        icon.javaClass.getMethod("getProgress").takeIf { it.returnType == Float::class.javaPrimitiveType }
    }.getOrNull()
    private val compositionGetter = progressGetter?.let {
        runCatching { icon.javaClass.getMethod("getComposition") }.getOrNull()
    }
    private val animatingGetter = progressGetter?.let {
        runCatching {
            icon.javaClass.getMethod("isAnimating").takeIf { it.returnType == Boolean::class.javaPrimitiveType }
        }.getOrNull()
    }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT
    }
    private val fontMetrics = Paint.FontMetrics()
    private var lastText = ""
    private var lastColor = 0
    private var lastButtonWidth = 0
    private var lastButtonHeight = 0

    fun activate() {
        if (!isBound || active) return
        iconAlpha = icon.alpha
        countAlpha = count.alpha
        active = true
        artworkOwners[icon] = WeakReference(this)
        icon.alpha = 0f
        count.alpha = 0f
        button.foreground = this
    }

    fun refresh(now: Long) {
        if (!isBound) return
        val drawable = icon.drawable
        val progress = runCatching { progressGetter?.invoke(icon) as? Float }.getOrNull()
        val composition = runCatching { compositionGetter?.invoke(icon) }.getOrNull()
        val animating = (drawable as? android.graphics.drawable.Animatable)?.isRunning == true ||
            runCatching { animatingGetter?.invoke(icon) as? Boolean }.getOrNull() == true
        if (drawable != null && icon.width > 0 && icon.height > 0 && !animating &&
            measuredSource?.matches(drawable, composition, icon) != true &&
            (failedSource?.matches(drawable, composition, icon) != true || now - lastProbe >= 250L)) {
            val source = Source(drawable, composition, icon.isSelected, icon.width, icon.height)
            val bounds = measureVisibleGlyph()
            lastProbe = now
            if (bounds != null) {
                glyph = bounds
                measuredSource = source
                failedSource = null
                invalidateSelf()
            } else {
                failedSource = source
            }
        }
        val text = count.text.toString()
        if (lastText != text || lastColor != count.currentTextColor ||
            lastButtonWidth != button.width || lastButtonHeight != button.height ||
            lastDrawable !== drawable || lastSelected != icon.isSelected ||
            lastComposition !== composition || lastProgress != progress) {
            lastText = text
            lastColor = count.currentTextColor
            lastButtonWidth = button.width
            lastButtonHeight = button.height
            lastDrawable = drawable
            lastSelected = icon.isSelected
            lastComposition = composition
            lastProgress = progress
            invalidateSelf()
        }
        if (active) {
            if (icon.alpha != 0f) icon.alpha = 0f
            if (count.alpha != 0f) count.alpha = 0f
        }
    }

    private fun measureVisibleGlyph(): RectF? {
        // Only the unanimated icon is sampled. The displayed frames are
        // still drawn live with the cached anchor, including during bursts.
        val scale = minOf(1f, 192f / maxOf(icon.width, icon.height))
        val width = maxOf(1, kotlin.math.ceil(icon.width * scale).toInt())
        val height = maxOf(1, kotlin.math.ceil(icon.height * scale).toInt())
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        return try {
            val probe = Canvas(bitmap)
            probe.scale(scale, scale)
            icon.draw(probe)
            val pixels = IntArray(width * height)
            bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
            var left = width
            var top = height
            var right = -1
            var bottom = -1
            for (y in 0 until height) for (x in 0 until width) {
                if (Color.alpha(pixels[y * width + x]) >= 64) {
                    left = minOf(left, x)
                    top = minOf(top, y)
                    right = maxOf(right, x)
                    bottom = maxOf(bottom, y)
                }
            }
            if (right <= left || bottom <= top) null
            else RectF(left / scale, top / scale, (right + 1) / scale, (bottom + 1) / scale)
        } catch (_: Exception) {
            null
        } finally {
            bitmap.recycle()
        }
    }

    override fun draw(canvas: Canvas) {
        val source = glyph ?: return
        if (button.width <= 0 || button.height <= 0) return
        val display = button.resources.displayMetrics
        val dp = display.density
        val availableHeight = minOf(48f * dp, button.height.toFloat())
        paint.color = count.currentTextColor
        paint.textSize = minOf(10f * display.scaledDensity, availableHeight / 2f)
        paint.getFontMetrics(fontMetrics)
        val lineHeight = fontMetrics.descent - fontMetrics.ascent
        val gap = minOf(3f * dp, (availableHeight - lineHeight).coerceAtLeast(0f))
        val iconHeight = minOf(18f * dp, availableHeight - lineHeight - gap).coerceAtLeast(0f)
        val centerX = if (actionCapsule.isEmpty) button.width / 2f else {
            val spacing = actionCapsule.width() / 3f * 0.88f
            actionCapsule.centerX() + (index - 1) * spacing - button.left
        }
        val centerY = button.height / 2f
        val stackTop = centerY - (iconHeight + gap + lineHeight) / 2f
        val baseline = stackTop + iconHeight + gap - fontMetrics.ascent
        val feedbackSave = canvas.save()
        val pressScale = feedback?.actionScale() ?: 1f
        val pivotX = if (actionCapsule.isEmpty) centerX else actionCapsule.centerX() - button.left
        val pivotY = if (actionCapsule.isEmpty) centerY else actionCapsule.centerY() - button.top
        canvas.scale(pressScale, pressScale, pivotX, pivotY)
        if (iconHeight > 0f) {
            val iconSave = canvas.save()
            val scale = iconHeight / source.height()
            canvas.translate(centerX, stackTop + iconHeight / 2f)
            canvas.scale(scale, scale)
            canvas.translate(-source.centerX(), -source.centerY())
            icon.draw(canvas)
            canvas.restoreToCount(iconSave)
        }
        canvas.drawText(count.text.toString(), centerX, baseline, paint)
        canvas.restoreToCount(feedbackSave)
    }

    fun restore() {
        if (!active) return
        active = false
        artworkOwners.remove(icon)
        if (button.foreground === this) button.foreground = null
        if (icon.alpha == 0f) icon.alpha = iconAlpha
        if (count.alpha == 0f) count.alpha = countAlpha
    }

    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(colorFilter: ColorFilter?) = Unit
    @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT

    companion object {
        private val artworkOwners = WeakHashMap<View, WeakReference<XhsVerticalButtonSkin>>()
        fun invalidateIcon(icon: View?) { artworkOwners[icon]?.get()?.invalidateSelf() }


        fun create(button: ViewGroup, actionCapsule: RectF, index: Int): XhsVerticalButtonSkin? {
            if (button.foreground != null) return null
            val children = (0 until button.childCount).map(button::getChildAt)
            val icon = children.filterIsInstance<ImageView>().singleOrNull() ?: return null
            val count = children.filterIsInstance<TextView>().singleOrNull() ?: return null
            return XhsVerticalButtonSkin(button, icon, count, actionCapsule, index)
        }
    }
}
