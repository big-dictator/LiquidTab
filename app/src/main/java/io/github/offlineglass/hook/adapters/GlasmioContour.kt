package io.github.offlineglass.hook.adapters

import android.graphics.Path
import android.graphics.RectF
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.kyant.capsule.ContinuousRoundedRectangle

private class CachedContour(val width: Float, val height: Float, val radius: Float) {
    val path = androidx.compose.ui.graphics.Path().apply {
        addOutline(ContinuousRoundedRectangle(radius.dp).createOutline(
            Size(width, height), LayoutDirection.Ltr, Density(1f)))
    }.asAndroidPath()
}
private val contours = ThreadLocal.withInitial { ArrayDeque<CachedContour>() }

internal fun Path.setGlasmioContour(rect: RectF, radius: Float) {
    rewind()
    if (rect.isEmpty) return
    val w = rect.width()
    val h = rect.height()
    val r = radius.coerceIn(0f, minOf(w, h) / 2f)
    val cache = contours.get()!!
    val shape = cache.firstOrNull { it.width == w && it.height == h && it.radius == r }
        ?: CachedContour(w, h, r).also {
            if (cache.size >= 12) cache.removeFirst()
            cache.addLast(it)
        }
    addPath(shape.path, rect.left, rect.top)
}
