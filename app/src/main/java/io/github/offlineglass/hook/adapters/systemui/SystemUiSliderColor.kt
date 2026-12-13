package io.github.offlineglass.hook.adapters.systemui

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Point
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.os.Looper
import android.view.View
import io.github.offlineglass.config.GlassConfig
import java.lang.reflect.Method
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/** Share the active tile's complete color stack on native progress masks. */
internal object SystemUiSliderColor {
    private class Fill(view: View, val colorResource: Int) : Drawable() {
        private val target = WeakReference(view)
        var original: ArrayList<Point>? = null
        var selected = false
        private val outline = Outline()
        private val area = Rect()
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        fun setColor(color: Int) {
            if (paint.color == color) return
            paint.color = color
            invalidateSelf()
        }

        override fun draw(canvas: Canvas) {
            val view = target.get() ?: return
            outline.setEmpty()
            view.outlineProvider?.getOutline(view, outline)
            drawFill(canvas, outline, bounds, area, paint)
        }

        override fun setAlpha(alpha: Int) { paint.alpha = alpha }
        override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
        @Deprecated("Drawable opacity")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    private val fills = WeakHashMap<View, Fill>()
    private var selectedPalette = arrayListOf<Point>()
    private var activePalettes = emptySet<List<Point>>()
    private var getBlurMode: Method? = null
    private var getPalette: Method? = null
    private var setPalette: Method? = null
    private var writing = false

    fun install(getter: Method) {
        getBlurMode = getter
        val list = ArrayList::class.java
        getPalette = SystemUiMemberContract.unique(View::class.java, "getMiBackgroundBlendColors", list)
        setPalette = SystemUiMemberContract.unique(View::class.java, "setMiBackgroundBlendColors", Void.TYPE, list)
    }

    fun configurePalette(selected: ArrayList<Point>, active: Set<List<Point>>) {
        selectedPalette = selected
        activePalettes = active
        fills.keys.toList().forEach(::update)
    }

    private fun copyPalette(value: Any?) = arrayListOf<Point>().apply {
        (value as? List<*>)?.forEach { if (it is Point) add(Point(it)) }
    }

    fun bind(view: View, colorResource: String) {
        if (fills.containsKey(view)) return
        val id = view.resources.getIdentifier(colorResource, "color", "miui.systemui.plugin")
        if (id == 0) return
        fills[view] = Fill(view, id).also { it.original = copyPalette(getPalette?.invoke(view)) }
        update(view)
    }

    fun publishBlend(view: View, raw: Any?): ArrayList<Point>? {
        if (writing || Looper.myLooper() !== Looper.getMainLooper()) return null
        val fill = fills[view] ?: return null
        val original = fill.original?.takeIf { it == raw } ?: copyPalette(raw)
        fill.original = original
        fill.selected = usesSolidFill(SystemUiGlass.config) && selectedPalette.isNotEmpty() && original in activePalettes
        if (original.isNotEmpty() && view.foreground === fill) view.foreground = null
        return selectedPalette.takeIf { fill.selected }
    }

    fun update(view: View) {
        if (writing || Looper.myLooper() !== Looper.getMainLooper()) return
        val fill = fills[view] ?: return
        val current = view.foreground
        val original = fill.original ?: return
        val enabled = usesSolidFill(SystemUiGlass.config)
        val select = enabled && selectedPalette.isNotEmpty() && original in activePalettes
        if (select != fill.selected) {
            writing = true
            try { setPalette?.invoke(view, if (select) selectedPalette else original) }
            finally { writing = false }
            fill.selected = select
        }
        val lacksPalette = original.isEmpty() && getBlurMode?.invoke(view) == 1
        if (enabled && view.clipToOutline && lacksPalette && (current == null || current === fill)) {
            fill.setColor(view.context.getColor(fill.colorResource))
            if (current == null) view.foreground = fill
        } else if (current === fill) {
            view.foreground = null
        }
    }

    fun geometryChanged(view: View) {
        if (Looper.myLooper() !== Looper.getMainLooper()) return
        fills[view]?.takeIf { it === view.foreground }?.invalidateSelf()
    }

    fun refresh(previous: GlassConfig?, current: GlassConfig?) {
        if (usesSolidFill(previous) != usesSolidFill(current)) fills.keys.toList().forEach(::update)
    }

    private fun usesSolidFill(config: GlassConfig?) = config?.let { it.enabled && it.usesShadeLiquidGlass } == true

    fun activeCount() = fills.count { (view, fill) -> view.isAttachedToWindow && (fill.selected || view.foreground === fill) }

    private fun drawFill(canvas: Canvas, outline: Outline, bounds: Rect, area: Rect, paint: Paint) {
        if (!outline.getRect(area) || !area.intersect(bounds)) return
        val radius = outline.radius
        if (!radius.isFinite() || radius < 0f) return
        canvas.drawRoundRect(area.left.toFloat(), area.top.toFloat(), area.right.toFloat(),
            area.bottom.toFloat(), radius, radius, paint)
    }

    fun verify(): Int {
        val bitmap = android.graphics.Bitmap.createBitmap(32, 80, android.graphics.Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bitmap)
            val outline = Outline()
            val area = Rect()
            val bounds = Rect(0, 0, 32, 80)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            for (color in listOf(0xebffffff.toInt(), 0x99ffffff.toInt())) for (height in listOf(0, 20, 40, 80)) {
                bitmap.eraseColor(android.graphics.Color.TRANSPARENT)
                paint.color = color
                outline.setRoundRect(0, 80 - height, 32, 80, 4f)
                drawFill(canvas, outline, bounds, area, paint)
                for (y in 0 until 80) {
                    val pixel = bitmap.getPixel(16, y)
                    check(pixel == if (y >= 80 - height) paint.color else 0)
                }
            }
            return 8
        } finally { bitmap.recycle() }
    }
}
