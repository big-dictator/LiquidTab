package io.github.offlineglass.hook.adapters

import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.graphics.Rect
import android.hardware.HardwareBuffer
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.view.SurfaceControl
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import io.github.offlineglass.hook.GlassHostLayout
import io.github.offlineglass.rendering.NativeBackdropBlur
import org.lsposed.hiddenapibypass.HiddenApiBypass
import java.util.function.ObjIntConsumer
import kotlin.math.ceil

/** A decoder Surface is composited separately from the page RenderNode. Only
 * the visible band behind this host belongs in the shared glass input. */
internal class DecoderBandBackdrop(
    private val host: GlassHostLayout,
    private val tag: String,
    private val accept: (SurfaceView) -> Boolean = { true },
) {
    private val main = Handler(Looper.getMainLooper())
    private var worker: Handler? = null
    private var api: LayerApi? = null
    private var source: SurfaceView? = null
    private var owner: ViewGroup? = null
    private var nextProbe = 0L
    private var nextFrame = 0L
    private var pendingSince = 0L
    private var epoch = 0
    private var loggedFailure = false
    private var reportedFrame = false
    private var reportedSource = false
    private val queue = ArrayDeque<View>()
    private val retired = ArrayDeque<Bitmap>()
    private val band = Rect()
    private val intersection = Rect()
    private val viewport = Rect()
    private val point = IntArray(2)
    @Volatile private var pending: Request? = null
    var frame: AppVideoBackdrop? = null
        private set

    private class Request(val crop: Rect) {
        @Volatile var listener: Any? = null
    }

    private class LayerApi {
        val capture = runCatching { Class.forName("android.window.ScreenCaptureInternal") }
            .getOrElse { Class.forName("android.window.ScreenCapture") }
        val builder = Class.forName(capture.name + "\$LayerCaptureArgs\$Builder")
        val base = Class.forName(capture.name + "\$CaptureArgs\$Builder")
        val listener = Class.forName(capture.name + "\$ScreenCaptureListener")
    }

    fun request(pager: ViewGroup) {
        val now = SystemClock.uptimeMillis()
        if (pager !== owner) {
            pause()
            owner = pager
        }
        host.getLocationInWindow(point)
        val density = host.resources.displayMetrics.density
        val pad = ceil(NativeBackdropBlur.padding(host.config.blurRadius * density, 24f * density)).toInt() + 1
        band.set(point[0] - pad, point[1] - pad, point[0] + host.width + pad, point[1] + host.height + pad)
        if (now >= nextProbe) {
            val found = findSource(pager)
            if (source !== found) changeSource(found)
            nextProbe = now + if (found == null) 120L else 250L
        }
        val video = source ?: return
        val control = video.surfaceControl
        if (control == null || !control.isValid || !overlaps(video)) {
            changeSource(null)
            nextProbe = now + 48L
            return
        }
        if (pending != null && now - pendingSince > 500L) {
            pending = null
            discardFrame()
            nextFrame = now + 300L
        }
        if (pending != null || now < nextFrame) return
        video.getLocationInWindow(point)
        val crop = Rect(intersection).apply { offset(-point[0], -point[1]) }
        if (!crop.intersect(0, 0, video.width, video.height)) return
        val request = Request(crop)
        if (!reportedSource && io.github.offlineglass.BuildConfig.DEBUG) {
            Log.d(tag, "Bound decoder ${video.width}x${video.height} at ${point[0]},${point[1]} crop=$crop")
            reportedSource = true
        }
        val handler = worker ?: Handler(HandlerThread("$tag-Video").apply { start() }.looper)
            .also { worker = it }
        pending = request
        pendingSince = now
        handler.post { if (pending === request) capture(control, request) }
    }

    private fun overlaps(view: View): Boolean {
        if (!view.isShown || view.alpha <= .01f) return false
        val anchor = view.parent as? ViewGroup
        if (view is SurfaceView && anchor != null && anchor.width == 0 && anchor.height == 0) {
            // The player centers its separate surface on a zero-sized anchor.
            // The next ancestor, not the anchor, clips the decoded picture.
            val player = anchor.parent as? ViewGroup ?: return false
            if (!player.getGlobalVisibleRect(viewport)) return false
            view.getLocationInWindow(point)
            intersection.set(point[0], point[1], point[0] + view.width, point[1] + view.height)
            if (!intersection.intersect(viewport)) return false
        } else if (!view.getGlobalVisibleRect(intersection)) return false
        return intersection.intersect(band)
    }

    private fun findSource(pager: ViewGroup): SurfaceView? {
        var best: SurfaceView? = null
        var largest = 0L
        var visited = 0
        queue.add(pager)
        try {
            while (queue.isNotEmpty()) {
                if (++visited > 512) return null
                val child = queue.removeFirst()
                if (child.visibility != View.VISIBLE) continue
                if (child is SurfaceView) {
                    // Facebook can attach its own decoder layer below this control
                    // without ever creating a valid SurfaceHolder buffer queue.
                    if (!accept(child) || child.surfaceControl?.isValid != true || !overlaps(child)) continue
                    val size = intersection.width().toLong() * intersection.height()
                    if (size == largest) best = null
                    if (size > largest) {
                        largest = size
                        best = child
                    }
                } else if (child is ViewGroup) {
                    // Only the current pager page is relevant. The player's
                    // intermediate layout boxes are not decoder visibility bounds.
                    if (child.parent === pager && !overlaps(child)) continue
                    for (i in 0 until child.childCount) {
                        val item = child.getChildAt(i)
                        if (item is SurfaceView || item is ViewGroup) {
                            if (queue.size >= 512) return null
                            queue.add(item)
                        }
                    }
                }
            }
            return best
        } finally {
            queue.clear()
        }
    }

    private fun capture(control: SurfaceControl, request: Request) {
        fun deliver(bitmap: Bitmap?, reason: String? = null) {
            main.post {
                val video = source
                if (pending !== request || video == null) {
                    bitmap?.recycle()
                    return@post
                }
                pending = null
                request.listener = null
                if (bitmap == null) {
                    discardFrame()
                    nextFrame = SystemClock.uptimeMillis() + 1_000L
                    if (!loggedFailure) Log.w(tag, "Decoder layer unavailable: $reason")
                    loggedFailure = true
                    return@post
                }
                if (!host.isShown || !host.hasWindowFocus() || !overlaps(video) ||
                    !control.isValid || video.surfaceControl !== control) {
                    bitmap.recycle()
                    discardFrame()
                    return@post
                }
                video.getLocationInWindow(point)
                val crop = request.crop
                // A recycled feed cell may have moved while the capture completed.
                if (!intersection.intersect(point[0] + crop.left, point[1] + crop.top,
                        point[0] + crop.right, point[1] + crop.bottom)) {
                    bitmap.recycle()
                    discardFrame()
                    return@post
                }
                discardFrame()
                frame = AppVideoBackdrop(bitmap, point[0] + crop.left, point[1] + crop.top,
                    crop.width(), crop.height(), ++epoch)
                if (!reportedFrame && io.github.offlineglass.BuildConfig.DEBUG) {
                    Log.d(tag, "Decoder band ${bitmap.width}x${bitmap.height} at ${frame?.surfaceTop}")
                    reportedFrame = true
                }
                if (epoch == 30 && io.github.offlineglass.BuildConfig.DEBUG)
                    Log.d(tag, "Delivered 30 decoder frames to the bar")
                host.postInvalidateOnAnimation()
            }
        }
        runCatching {
            val contract = api ?: LayerApi().also { api = it }
            val builder = HiddenApiBypass.newInstance(contract.builder, control)
            HiddenApiBypass.invoke(contract.base, builder, "setUid", Process.myUid().toLong())
            HiddenApiBypass.invoke(contract.base, builder, "setSourceCrop", request.crop)
            val args = HiddenApiBypass.invoke(contract.builder, builder, "build")
            val consumer = ObjIntConsumer<Any?> { result, status ->
                val bitmap = if (status != 0 || result == null) null else runCatching {
                    val type = result.javaClass
                    val buffer = type.getMethod("getHardwareBuffer").invoke(result) as HardwareBuffer
                    buffer.use {
                        Bitmap.wrapHardwareBuffer(it, type.getMethod("getColorSpace").invoke(result) as? ColorSpace)
                    }
                }.getOrNull()
                deliver(bitmap, "status=$status")
            }
            val listener = HiddenApiBypass.newInstance(contract.listener, consumer)
            request.listener = listener
            val status = HiddenApiBypass.invoke(contract.capture, null, "captureLayers", args, listener) as Int
            if (status != 0) deliver(null, "request=$status")
        }.onFailure { deliver(null, it.javaClass.simpleName) }
    }

    private fun discardFrame() {
        val previous = frame ?: return
        frame = null
        retired.addLast(previous.bitmap)
        // The render thread may still be playing the preceding display list.
        while (retired.size > 3) retired.removeFirst().recycle()
    }

    private fun changeSource(next: SurfaceView?) {
        pending = null
        discardFrame()
        source = next
        nextFrame = 0L
    }

    fun pause() {
        changeSource(null)
        owner = null
        nextProbe = 0L
    }

    fun close() {
        pause()
        worker?.looper?.quitSafely()
        worker = null
        retired.clear()
    }


}
