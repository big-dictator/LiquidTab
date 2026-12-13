package io.github.offlineglass.hook.adapters.wechat

import android.graphics.Matrix
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.FrameLayout
import android.widget.ImageView
import kotlin.math.roundToInt

/** Keep the native center crop in the unoccluded chat viewport during IME resize. */
internal class WeChatChatWallpaper private constructor(private val wallpaper: ImageView) {
    val host get() = wallpaper.parent as? FrameLayout

    private data class Viewport(val width: Int, val height: Int, val top: Int, val orientation: Int)

    private val position = IntArray(2)
    private val matrix = Matrix()
    private var viewport: Viewport? = null
    private var ownsMatrix = false

    fun update(resting: Boolean, imeVisible: Boolean, windowBottom: Int) {
        if (!imeVisible) {
            restoreNative()
            if (!resting) return
        }
        if (wallpaper.scaleType != ImageView.ScaleType.CENTER_CROP &&
            !(ownsMatrix && wallpaper.scaleType == ImageView.ScaleType.MATRIX)) return

        val width = wallpaper.width - wallpaper.paddingLeft - wallpaper.paddingRight
        val height = wallpaper.height - wallpaper.paddingTop - wallpaper.paddingBottom
        if (width <= 0 || height <= 0 || !wallpaper.isShown) return
        wallpaper.getLocationOnScreen(position)
        val top = position[1] + wallpaper.paddingTop
        val orientation = wallpaper.resources.configuration.orientation
        val previous = viewport
        if (!imeVisible) {
            if (previous == null || previous.width != width || previous.height != height ||
                previous.top != top || previous.orientation != orientation) {
                viewport = Viewport(width, height, top, orientation)
            }
            return
        }

        // An already open keyboard or a rotated window can arrive before any
        // resting layout. Window metrics still expose the full window bottom.
        val reference = previous?.takeIf { it.width == width && it.orientation == orientation }
            ?: Viewport(width, maxOf(height, windowBottom - top - wallpaper.paddingBottom), top, orientation)
                .also { viewport = it }
        val drawable = wallpaper.drawable ?: return
        val imageWidth = drawable.intrinsicWidth
        val imageHeight = drawable.intrinsicHeight
        if (imageWidth <= 0 || imageHeight <= 0) return
        val scale = maxOf(width.toFloat() / imageWidth, reference.height.toFloat() / imageHeight)
        val x = ((width - imageWidth * scale) / 2f).roundToInt()
        val y = ((reference.height - imageHeight * scale) / 2f).roundToInt() + reference.top - top
        matrix.setScale(scale, scale)
        matrix.postTranslate(x.toFloat(), y.toFloat())
        if (wallpaper.scaleType != ImageView.ScaleType.MATRIX) {
            wallpaper.scaleType = ImageView.ScaleType.MATRIX
            ownsMatrix = true
        }
        // WeChat can post its own matrix update when a new bitmap is set.
        if (wallpaper.imageMatrix != matrix) wallpaper.imageMatrix = matrix
    }

    fun restoreNative() {
        if (ownsMatrix && wallpaper.scaleType == ImageView.ScaleType.MATRIX) {
            wallpaper.scaleType = ImageView.ScaleType.CENTER_CROP
        }
        ownsMatrix = false
    }

    companion object {
        private const val IMAGE_VIEW = "com.tencent.mm.ui.chatting.ChattingImageBGView"

        fun bind(scene: View): WeChatChatWallpaper? {
            val content = scene as? FrameLayout ?: return null
            val image = (0 until content.childCount).asSequence().map(content::getChildAt)
                .filterIsInstance<FrameLayout>()
                .flatMap { layer -> (0 until layer.childCount).asSequence().map(layer::getChildAt) }
                .filterIsInstance<ImageView>()
                .filter { it.javaClass.name == IMAGE_VIEW && it.layoutParams?.width == MATCH_PARENT &&
                    it.layoutParams?.height == MATCH_PARENT }
                .toList().singleOrNull() ?: return null
            return WeChatChatWallpaper(image)
        }
    }
}
