package io.github.offlineglass.hook.adapters.personalassistant

import android.graphics.ColorSpace
import android.graphics.Rect
import android.hardware.HardwareBuffer
import android.hardware.SyncFence
import android.os.Handler
import android.os.Process
import android.util.Log
import android.view.SurfaceControl
import android.view.View
import java.util.function.ObjIntConsumer
import kotlin.math.abs

/** Requests a single bounded GPU crop from the assistant's own overlay window. */
internal class AssistantWidgetFrameCapture(private val main: Handler) {
    private val capture = Class.forName("android.window.ScreenCaptureInternal", false, null)
    private val args = Class.forName("${capture.name}\$LayerCaptureArgs", false, null)
    private val builder = Class.forName("${args.name}\$Builder", false, null)
    private val listener = Class.forName("${capture.name}\$ScreenCaptureListener", false, null)
    private val result = Class.forName("${capture.name}\$ScreenshotHardwareBuffer", false, null)
    private val root = Class.forName("android.view.ViewRootImpl", false, null)
    private val getViewRoot = View::class.java.getMethod("getViewRootImpl").also { require(it.returnType == root) }
    private val getSurface = root.getMethod("getSurfaceControl").also { require(it.returnType == SurfaceControl::class.java) }
    private val newArgs = builder.getConstructor(SurfaceControl::class.java)
    private val childrenOnly = builder.getMethod("setChildrenOnly", Boolean::class.javaPrimitiveType)
    private val crop = builder.getMethod("setSourceCrop", Rect::class.java)
    private val scale = builder.getMethod("setFrameScale", Float::class.javaPrimitiveType, Float::class.javaPrimitiveType)
    private val owner = builder.getMethod("setUid", Long::class.javaPrimitiveType)
    private val build = builder.getMethod("build").also { require(it.returnType == args) }
    private val newListener = listener.getConstructor(ObjIntConsumer::class.java)
    private val submit = capture.getMethod("captureLayers", args, listener)
        .also { require(it.returnType == Int::class.javaPrimitiveType) }
    private val hasSecure = result.getMethod("containsSecureLayers")
    private val getBuffer = result.getMethod("getHardwareBuffer")
    private val getColorSpace = result.getMethod("getColorSpace")

    private var ticket = 0
    private var pending: ((Frame) -> Unit)? = null
    private var keepListener: Any? = null
    private var denied = false
    private val timeout = Runnable { clear() }

    class Frame(val buffer: HardwareBuffer, val dataSpace: Int, val fence: SyncFence? = null) : AutoCloseable {
        override fun close() {
            fence?.close()
            buffer.close()
        }
    }

    fun request(card: View, width: Int, height: Int, publish: (Frame) -> Unit) {
        if (denied || pending != null || !card.hasWindowFocus() || !AssistantGlass.inOverlay(card)) return
        runCatching {
            val overlay = card.rootView
            val viewRoot = getViewRoot.invoke(overlay) ?: return
            val surface = getSurface.invoke(viewRoot) as? SurfaceControl ?: return
            if (!surface.isValid) return
            val window = IntArray(2).also(overlay::getLocationInWindow)
            val view = IntArray(2).also(card::getLocationInWindow)
            val left = view[0] - window[0]
            val top = view[1] - window[1]
            val bounds = Rect(left, top, left + card.width, top + card.height)
            if (!Rect(0, 0, overlay.width, overlay.height).contains(bounds) || bounds.isEmpty) return
            val request = newArgs.newInstance(surface)
            childrenOnly.invoke(request, false)
            crop.invoke(request, bounds)
            scale.invoke(request, width.toFloat() / bounds.width(), height.toFloat() / bounds.height())
            owner.invoke(request, Process.myUid().toLong())

            val id = ++ticket
            val native = newListener.newInstance(ObjIntConsumer<Any?> { value, status ->
                val frame = if (status == 0 && result.isInstance(value)) readFrame(value!!, width, height) else null
                main.post {
                    val callback = pending.takeIf { id == ticket }
                    if (callback == null) {
                        frame?.close()
                        return@post
                    }
                    clear()
                    if (status == -1 || status == -13) denied = true
                    if (frame != null) callback(frame)
                }
            })
            pending = publish
            keepListener = native
            val status = submit.invoke(null, build.invoke(request), native) as Int
            if (status == 0) main.postDelayed(timeout, 250L)
            else {
                if (status == -1 || status == -13) denied = true
                clear()
            }
        }.onFailure {
            clear()
            denied = true
            Log.w("LiquidTabAssistant", "Widget overlay crop unavailable", it)
        }
    }

    private fun readFrame(value: Any, width: Int, height: Int): Frame? {
        val buffer = runCatching { getBuffer.invoke(value) as? HardwareBuffer }.getOrNull() ?: return null
        val frame = runCatching {
            if (hasSecure.invoke(value) == true || abs(buffer.width - width) > 1 || abs(buffer.height - height) > 1) null
            else Frame(buffer, (getColorSpace.invoke(value) as? ColorSpace)?.dataSpace ?: 0)
        }.getOrNull()
        if (frame == null) buffer.close()
        return frame
    }

    private fun clear() {
        ++ticket
        pending = null
        keepListener = null
        main.removeCallbacks(timeout)
    }
}
