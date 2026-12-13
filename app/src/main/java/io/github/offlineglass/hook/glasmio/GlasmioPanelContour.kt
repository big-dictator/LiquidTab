package io.github.offlineglass.hook.glasmio

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection

/** Native popup outlines are supplied in host pixels, including any pointer. */
internal class GlasmioPanelContour(path: android.graphics.Path) : Shape {
    // The adapter mutates its path when the popup anchors or resizes.
    private val outline = Outline.Generic(android.graphics.Path(path).asComposePath())

    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density) = outline
}
