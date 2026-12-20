package io.github.offlineglass.hook.adapters.chatgpt

import android.graphics.Path
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.kyant.capsule.ContinuousRoundedRectangle

/** Geometry in physical pixels, shared by the analytic lens and native Canvas clips. */
internal class ChatGptContour {
    fun shape(radius: Float, scale: Float): Shape =
        ContinuousRoundedRectangle(with(Density(scale)) { radius.toDp() })

    fun resolve(path: Path, width: Float, height: Float, shape: Shape, scale: Float) {
        val density = Density(scale)

        val outline = shape.createOutline(Size(width, height), LayoutDirection.Ltr, density)
        path.set(androidx.compose.ui.graphics.Path().apply { addOutline(outline) }.asAndroidPath())

    }
}
