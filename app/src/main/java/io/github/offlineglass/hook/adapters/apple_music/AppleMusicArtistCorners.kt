package io.github.offlineglass.hook.adapters.apple_music

import android.graphics.Matrix
import android.graphics.Path
import android.graphics.RectF
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.unit.Density
import com.kyant.capsule.ContinuousRoundedRectangle
import io.github.offlineglass.hook.setBottomBarSquircle

/** Use the shared smooth curve with tangent extents aligned to the frame. */
internal object AppleMusicArtistCorners {
    // Leave room for the tangent transitions on the short sides of the play capsule.
    fun albumPlayRadius(height: Float) = height * .42f

    // All coordinates here are already in physical pixels, including the radius.
    private val pixels = Density(1f)
    fun glassShape(radius: Float) = ContinuousRoundedRectangle(with(pixels) { radius.toDp() })

    fun glassPath(width: Float, height: Float, radius: Float): Path {
        val outline = glassShape(radius).createOutline(androidx.compose.ui.geometry.Size(width, height),
            androidx.compose.ui.unit.LayoutDirection.Ltr, pixels)
        return androidx.compose.ui.graphics.Path().apply { addOutline(outline) }.asAndroidPath()
    }

    fun artwork(width: Float, height: Float, outerRadius: Float, insetX: Float, insetY: Float): Path {
        require(insetX in 0f..<outerRadius && insetY in 0f..<outerRadius)
        // A fully smoothed corner reaches the straight edge at 2R, not R.
        val rx = outerRadius - insetX / 2f
        val ry = outerRadius - insetY / 2f
        val scale = ry / rx
        return Path().apply {
            setBottomBarSquircle(RectF(0f, 0f, width, height / scale), rx, -1f)
            transform(Matrix().apply { setScale(1f, scale) })
        }
    }
}
