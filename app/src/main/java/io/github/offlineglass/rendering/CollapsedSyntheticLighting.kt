package io.github.offlineglass.rendering

import android.graphics.Canvas
import android.graphics.RenderNode
import kotlin.math.ceil
import kotlin.math.floor

/** Keep the complete synthetic fill and blur margin; discard only empty columns.
 * Not a crop of the real backdrop, a drawn shadow, or the final slider mask.
 */
internal object CollapsedSyntheticLighting {
    fun begin(
        node: RenderNode, hostWidth: Int, hostHeight: Int, sourceLeft: Float, sourceRight: Float, blurRadius: Float,
    ): Canvas {
        // More than the filter support; preserve the original host boundaries.
        // Integer shifts keep raster sampling and antialias phase unchanged.
        val margin = ceil(8f * blurRadius + 8f).toInt()
        val neededLeft = (floor(sourceLeft).toInt() - margin).coerceIn(0, hostWidth - 1)
        val neededRight = (ceil(sourceRight).toInt() + margin).coerceIn(neededLeft + 1, hostWidth)
        val neededWidth = neededRight - neededLeft
        // Keep the backing filter size stable during motion. The spare columns
        // stay empty; bounding the recording to the exact varying width would
        // make HWUI resize its layer even for one-pixel geometry changes.
        val width = (Integer.highestOneBit(neededWidth - 1).coerceAtLeast(16) * 2).coerceAtMost(hostWidth)
        val left = if (node.width == width && node.left >= 0 && node.right <= hostWidth &&
            node.left <= neededLeft && node.right >= neededRight) node.left
            else (neededLeft - (width - neededWidth) / 2).coerceIn(0, hostWidth - width)
        if (node.left != left || node.width != width || node.top != 0 || node.bottom != hostHeight)
            node.setPosition(left, 0, left + width, hostHeight)
        return node.beginRecording(width, hostHeight).apply { translate(-left.toFloat(), 0f) }
    }
}
