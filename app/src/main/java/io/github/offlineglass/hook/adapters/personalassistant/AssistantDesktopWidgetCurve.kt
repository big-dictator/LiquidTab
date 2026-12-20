package io.github.offlineglass.hook.adapters.personalassistant

import android.graphics.Path
import android.graphics.RectF
import io.github.offlineglass.hook.adapters.mi_home.DesktopGlasmioCorner

/** Each outline provider owns its cache. Card motion reuses the same geometry. */
internal class AssistantDesktopWidgetCurve {
    private val corner = DesktopGlasmioCorner()

    fun setPath(path: Path, rect: RectF, radius: Float, curve: Float) {
        path.rewind()
        if (rect.isEmpty) return
        corner.outline(rect.left, rect.top, rect.width(), rect.height(), radius, curve) { x, y, first ->
            if (first) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
    }
}
