package io.github.offlineglass.hook.adapters.hongguo

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import io.github.offlineglass.hook.adapters.AdapterNavigationFrame
import io.github.offlineglass.hook.adapters.NavigationLabelLocalization
import io.github.offlineglass.hook.adapters.localizeNavigationLabel
import io.github.offlineglass.hook.navigation.EdgeNavigationCollapse
import io.github.offlineglass.hook.navigation.TextNavigationStyle

/** Redraw text in both passes while the verified native cells retain selection and clicks. */
internal class HongguoNavigationArtwork {
    private data class Label(val text: String, val native: TextView?, val badge: View?, val dot: View?)

    private val paint = TextNavigationStyle.labelPaint()
    private val metrics = Paint.FontMetrics()
    private var labels: List<Label>? = null
    private var measuredDensity = 0f
    private var measuredEnglish = false
    private var measuredWidth = 0f
    val ready get() = labels != null

    fun bind(cells: List<View>?, pages: List<HongguoPage?>?) {
        labels = cells?.takeIf { it.isNotEmpty() }?.mapIndexed { index, cell ->
            val native = title(cell)
            val value = native?.text?.toString()?.takeIf { it.isNotBlank() }
                ?: pages?.getOrNull(index)?.label ?: return clear()
            val siblings = (native?.parent as? ViewGroup)?.let { parent ->
                (0 until parent.childCount).map(parent::getChildAt).filter {
                    it !== native && !it.isClickable && it.background is GradientDrawable
                }
            }.orEmpty()
            // The native tab owns a small text badge and a separate plain-view dot.
            val badge = native?.let { title ->
                siblings.filterIsInstance<TextView>().singleOrNull { it.textSize < title.textSize }
            }
            val dot = siblings.singleOrNull { it.javaClass == View::class.java }
            Label(value, native, badge, dot)
        }
        measuredDensity = 0f
    }

    private fun clear() {
        labels = null
        measuredDensity = 0f
    }

    fun compactLabelWidth(scaledDensity: Float, english: Boolean): Float? {
        val current = labels ?: return null
        if (measuredDensity != scaledDensity || measuredEnglish != english) {
            val previousSize = paint.textSize
            paint.textSize = TextNavigationStyle.compactTextSize(scaledDensity)
            measuredWidth = current.maxOf { label ->
                paint.measureText(if (english) NavigationLabelLocalization.localize("hongguo", label.text) else label.text)
            }
            paint.textSize = previousSize
            measuredDensity = scaledDensity
            measuredEnglish = english
        }
        return measuredWidth
    }

    fun draw(canvas: Canvas, frame: AdapterNavigationFrame, home: Boolean, nativeSelection: Int?): Unit = with(frame) {
        val current = labels ?: return
        val selected = nativeSelection ?: selectedIndex
        val masking = navigationOpticalMix > 0f
        val maskColor = if (!masking) null else if (hideSelectedForOptics) {
            current.getOrNull(selected)?.native?.currentTextColor
        } else {
            current.getOrNull(enabledIndices.firstOrNull { it != selected } ?: selected)?.native?.currentTextColor
        }
        val layout = barLayout
        val progress = layout?.collapseProgress ?: 0f
        val centerY = layout?.mainCenterY(height.toFloat()) ?: height / 2f
        val inset = 4f * density
        paint.textSize = TextNavigationStyle.expandedTextSize(scaledDensity)
        paint.getFontMetrics(metrics)
        val baseline = centerY - (metrics.ascent + metrics.descent) / 2f
        val scale = TextNavigationStyle.labelScale(extraScale, progress)
        val badgeOpacity = (1f - 2f * progress).coerceAtLeast(0f)
        for ((visual, index) in enabledIndices.withIndex()) {
            val label = current.getOrNull(index) ?: continue
            val active = index == selectedIndex
            val opacity = if (active) 1f else badgeOpacity
            if (opacity == 0f) continue
            val x = if (active && layout != null && progress > 0f) {
                EdgeNavigationCollapse.selectedCenter(layout, (visual + .5f) / enabledIndices.size, inset)
            } else inset + (visual + .5f) * slotWidth
            val nativeColor = maskColor ?: label.native?.currentTextColor
            paint.color = nativeColor?.takeIf { Color.alpha(it) >= 16 }
                ?: if (home || darkGlass) Color.WHITE else Color.rgb(40, 40, 40)
            paint.alpha = (paint.alpha * opacity).toInt()
            val save = canvas.save()
            canvas.scale(scale, scale, x, centerY)
            val text = localizeNavigationLabel(label.text)
            canvas.drawText(text, x, baseline, paint)
            val badge = label.badge?.takeIf { it.visibility == View.VISIBLE }
            val dot = label.dot?.takeIf { it.visibility == View.VISIBLE }
            if (badgeOpacity > 0f && label.native != null && (badge != null || dot != null)) {
                val textRight = x + paint.measureText(text) / 2f
                val textTop = baseline + metrics.ascent
                drawBadge(canvas, badge, label.native, textRight, textTop, density, badgeOpacity)
                drawBadge(canvas, dot, label.native, textRight, textTop, density, badgeOpacity)
            }
            canvas.restoreToCount(save)
        }
    }

    private fun drawBadge(
        canvas: Canvas, badge: View?, title: TextView, textRight: Float, textTop: Float, density: Float, opacity: Float,
    ) {
        if (badge == null || badge.width <= 0 || badge.height <= 0) return
        val x = textRight + (badge.x - title.x - title.width).coerceIn(-8f * density, 8f * density)
        val y = textTop + (badge.y - title.y).coerceIn(-8f * density, 8f * density)
        val saved = canvas.save()
        canvas.translate(x, y)
        if (opacity < 1f) {
            canvas.saveLayerAlpha(0f, 0f, badge.width.toFloat(), badge.height.toFloat(), (255f * opacity).toInt())
        }
        badge.draw(canvas)
        canvas.restoreToCount(saved)
    }

    companion object {
        fun title(cell: View): TextView? = titleViews(cell, 3).singleOrNull()

        private fun titleViews(view: View, depth: Int): Sequence<TextView> = sequence {
            // Only the title uses the semantic scale-text type. Badges and the
            // native tap handler stay on the original cell.
            if (view is TextView && view.javaClass.name == "com.dragon.read.base.basescale.ScaleTextView") yield(view)
            if (view is ViewGroup && depth > 0) {
                for (index in 0 until view.childCount) yieldAll(titleViews(view.getChildAt(index), depth - 1))
            }
        }
    }
}
