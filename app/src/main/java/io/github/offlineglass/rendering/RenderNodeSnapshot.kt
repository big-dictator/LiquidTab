package io.github.offlineglass.rendering

import android.graphics.Bitmap
import android.graphics.HardwareRenderer
import android.graphics.PixelFormat
import android.graphics.RenderNode
import android.hardware.HardwareBuffer
import android.media.ImageReader

/** Freeze a display list into an independently owned GPU bitmap for the current transition. */
internal fun snapshotRenderNode(node: RenderNode, width: Int, height: Int): Bitmap? {
    if (width <= 0 || height <= 0 || !node.hasDisplayList()) return null
    val usage = HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE or HardwareBuffer.USAGE_GPU_COLOR_OUTPUT
    ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 1, usage).use { reader ->
        val renderer = HardwareRenderer()
        try {
            renderer.isOpaque = false
            renderer.setSurface(reader.surface)
            renderer.setContentRoot(node)
            val status = renderer.createRenderRequest().setWaitForPresent(true).syncAndDraw()
            if ((status and HardwareRenderer.SYNC_REDRAW_REQUESTED.inv()) != HardwareRenderer.SYNC_OK) return null
            reader.acquireNextImage()?.use { image ->
                image.fence.use { if (it.isValid && !it.awaitForever()) return null }
                return image.hardwareBuffer?.use { Bitmap.wrapHardwareBuffer(it, null) }
            }
            return null
        } finally {
            renderer.destroy()
        }
    }
}
