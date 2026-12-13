package io.github.offlineglass.hook.adapters.facebook

import android.graphics.BlendMode
import android.graphics.BlendModeColorFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.util.Log
import android.view.View
import io.github.offlineglass.hook.adapters.AdapterNavigationFrame
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import kotlin.math.abs

/** Read the native icon and badge separately. Never change the tab's selection or badge state. */
internal class FacebookArtwork private constructor(
    private val drawable: Field,
    private val bounds: Field,
    private val badge: Field,
    private val drawBadge: Method,
) {
    private val tint = Paint()
    private var tintColor = Color.TRANSPARENT
    private var failed = false

    /** Caller has centered the canvas on the tab and applied the original host scale. */
    fun draw(canvas: Canvas, cell: View, avatar: Boolean, frame: AdapterNavigationFrame): Boolean {
        if (failed) return false
        val saved = canvas.save()
        return try {
            val icon = drawable.get(cell) as? Drawable ?: return false
            val box = bounds.get(cell) as? Rect ?: return false
            val counter = badge.get(cell) ?: return false
            if (!centered(box, cell)) return false
            val layer = canvas.save()
            canvas.scale(ICON_SCALE, ICON_SCALE)
            canvas.translate(-box.exactCenterX(), -box.exactCenterY())
            // Tint only the icon pixels in the optical source. Both the avatar
            // and the live badge keep their own colors in both passes.
            if (!avatar && frame.navigationOpticalMix > 0f) {
                val color = when {
                    frame.hideSelectedForOptics -> frame.accentColor
                    frame.darkGlass -> Color.WHITE
                    else -> Color.BLACK
                }
                if (tintColor != color) {
                    tintColor = color
                    tint.colorFilter = BlendModeColorFilter(color, BlendMode.SRC_IN)
                }
                canvas.saveLayer(box.left.toFloat(), box.top.toFloat(), box.right.toFloat(), box.bottom.toFloat(), tint)
            }
            icon.bounds = box
            icon.draw(canvas)
            canvas.restoreToCount(layer)
            // Translate the badge anchor to the enlarged icon's upper corner.
            // The badge is drawn at its unmodified scale, including its outline.
            canvas.translate(-box.exactCenterX() + box.width() * ANCHOR_DELTA,
                -box.exactCenterY() - box.height() * ANCHOR_DELTA)
            drawBadge.invoke(counter, canvas)
            true
        } catch (error: ReflectiveOperationException) {
            failed = true
            Log.w("LiquidTabFacebook", "Native badge renderer unavailable", error)
            false
        } finally {
            canvas.restoreToCount(saved)
        }
    }

    companion object {
        private const val ICON_SCALE = 1.15f
        private const val ANCHOR_DELTA = (ICON_SCALE - 1f) / 2f

        private fun centered(rect: Rect, cell: View) = !rect.isEmpty &&
            rect.width() <= cell.width && rect.height() <= cell.height &&
            abs(rect.exactCenterX() - cell.width * .5f) <= 1f &&
            abs(rect.exactCenterY() - cell.height * .5f) <= 1f

        // The tab measures a shared icon rect, passes it to the badge layout,
        // then draws the drawable and calls the badge's Canvas renderer.
        fun resolve(cells: List<View>): FacebookArtwork? = runCatching {
            val type = cells.first().javaClass
            val members = type.declaredFields.filterNot { Modifier.isStatic(it.modifiers) }
            val drawable = members.single { it.type == Drawable::class.java &&
                !Modifier.isFinal(it.modifiers) }.apply { isAccessible = true }
            val bounds = members.single { it.type == Rect::class.java &&
                Modifier.isFinal(it.modifiers) }.apply { isAccessible = true }
            val candidates = members.filter { Modifier.isFinal(it.modifiers) &&
                !it.type.isPrimitive && it.type.classLoader == type.classLoader }
            val (badge, draw) = candidates.mapNotNull { field ->
                val holder = field.type
                if (holder.declaredFields.none { it.type == Path::class.java && !Modifier.isStatic(it.modifiers) })
                    return@mapNotNull null
                val methods = holder.declaredMethods.filter {
                    Modifier.isPublic(it.modifiers) && !Modifier.isStatic(it.modifiers) &&
                        it.returnType == Void.TYPE && it.parameterCount == 1
                }
                if (methods.count { it.parameterTypes[0] == Rect::class.java } != 1) return@mapNotNull null
                val render = methods.singleOrNull { it.parameterTypes[0] == Canvas::class.java }
                    ?: return@mapNotNull null
                field to render
            }.single()
            badge.isAccessible = true
            draw.isAccessible = true
            require(cells.all { it.javaClass == type && badge.get(it) != null &&
                (bounds.get(it) as? Rect)?.let { rect -> centered(rect, it) } == true }) {
                "Icon bounds or badge ownership mismatch"
            }
            FacebookArtwork(drawable, bounds, badge, draw)
        }.onFailure {
            Log.w("LiquidTabFacebook", "No unique native icon/rectangle/badge contract", it)
        }.getOrNull()
    }
}
