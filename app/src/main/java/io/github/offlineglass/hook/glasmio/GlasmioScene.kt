package io.github.offlineglass.hook.glasmio

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.HardwareRenderer
import android.graphics.RenderNode
import android.os.Handler
import android.os.Looper
import android.view.View
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/**
 * Single boundary between live app nodes and Glasmio's transformed lens passes.
 * HWUI dispatches position updates for every retained occurrence of a node,
 * even when clipped. During a tracked transition only the native tree may
 * replay the source. The glasses themselves stay mounted and interactive.
 */
internal class GlasmioScene(
    val host: View,
    private val paint: (Canvas) -> Unit,
    private val refresh: () -> Unit,
) {
    private val input = RenderNode("GlasmioScene").apply { setClipToBounds(false) }
    private var suspended = false
    private var still: Bitmap? = null
    private var paused = false
    private var tracking = false
    private var liveRecordingPending = false
    private val resume = Runnable { if (!paused && !tracking) suspendReplay(false) }

    // The host may be detached or reparented when Activity.onResume runs.
    // A focused window is another reliable return signal. Never replay while
    // the platform is tracking transformed positions.
    fun windowReady() {
        if (!host.isAttachedToWindow) return
        if (paused) returning()
        // Focus confirms return even when the feed has not scrolled yet.
        if (!tracking && host.hasWindowFocus()) {
            host.removeCallbacks(resume)
            suspendReplay(false)
        }
        if (!tracking && !suspended) liveRecordingPending = true
    }

    fun onScroll() {
        if (!suspended || tracking || !host.hasWindowFocus() || !host.isShown) return
        host.removeCallbacks(resume)
        paused = false
        suspendReplay(false)
    }

    // A Compose layer can be reused even after a sibling has changed.
    // Update the bridge that existing layers already reference before replay.
    private var preparedForPaint = false

    fun invalidateInput() {
        if (!suspended) liveRecordingPending = true
    }

    fun beforePaint() {
        if (!liveRecordingPending || suspended || tracking || paused ||
            host.width <= 0 || host.height <= 0 || !host.isShown) return
        recordInput(host.width, host.height)
        preparedForPaint = true
    }

    fun afterPaint() {
        preparedForPaint = false
    }

    // The same scene can be sampled by several Glasmio passes (lens, rim, tint,
    // and trailing action). Resolve it at the control's native size once on HWUI.
    private var overscan = 0
    fun isolateInput(padding: Int) {
        overscan = padding
        input.setUseCompositingLayer(true, null)
    }

    fun leaving() {
        paused = true
        host.removeCallbacks(resume)
        suspendReplay(true)
    }

    fun returning() {
        if (!paused) return
        paused = false
        // No registration follows a cancelled launch or a non-animated return.
        if (!tracking) {
            if (host.isAttachedToWindow && host.hasWindowFocus() && host.isShown) suspendReplay(false)
            else host.postDelayed(resume, 650L)
        }
    }

    fun track(value: Boolean) {
        if (tracking == value) return
        tracking = value
        host.removeCallbacks(resume)
        if (value || !paused) suspendReplay(value)
    }

    fun attach() = PositionTracking.attach(this)

    fun release() {
        host.removeCallbacks(resume)
        still = null
        PositionTracking.detach(this)
        input.discardDisplayList()
    }

    private fun suspendReplay(value: Boolean) {
        if (suspended == value) return
        suspended = value
        // Preserve the exact pre-transition pixels once, in GPU memory. Re-record
        // the bridge itself so even already-retained lens layers see the change.
        still = if (value && input.hasDisplayList() && input.width > 0 && input.height > 0 &&
            input.width.toLong() * input.height <= 1024 * 1024) runCatching {
            copyFrame(input)
        }.getOrNull() else null
        liveRecordingPending = !value
        if (value && input.width > 0 && input.height > 0) {
            val recording = input.beginRecording()
            try { drawStill(recording) } finally { input.endRecording() }
        }
        // The next host paint must replace the bitmap in the original node
        // even when Compose reuses its display list without calling draw().
        refresh()
        host.invalidate()
    }

    private fun drawStill(canvas: Canvas) {
        val image = still
        if (image != null) canvas.drawBitmap(image, 0f, 0f, null)
        else canvas.drawColor(if (host.resources.configuration.isNightModeActive) 0xff282828.toInt() else Color.WHITE)
    }

    // Only used during a transition. The wrapped bitmap retains its own buffer reference.
    private fun copyFrame(node: RenderNode): Bitmap? {
        val usage = android.hardware.HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE or
            android.hardware.HardwareBuffer.USAGE_GPU_COLOR_OUTPUT
        android.media.ImageReader.newInstance(node.width, node.height,
            android.graphics.PixelFormat.RGBA_8888, 1, usage).use { reader ->
            val renderer = HardwareRenderer()
            try {
                renderer.setSurface(reader.surface)
                renderer.setContentRoot(node)
                renderer.setOpaque(false)
                renderer.createRenderRequest().setWaitForPresent(true).syncAndDraw()
                reader.acquireNextImage()?.use { image ->
                    image.hardwareBuffer?.use { buffer ->
                        return Bitmap.wrapHardwareBuffer(buffer, null)
                    }
                }
            } finally {
                renderer.destroy()
            }
        }
        return null
    }

    fun draw(canvas: Canvas) {
        if (!canvas.isHardwareAccelerated) return
        val w = host.width
        val h = host.height
        if (w <= 0 || h <= 0) return
        // A newly recorded Compose source and a reused one must see the
        // same scene. Only share inside this paint, never across frames.
        if (!input.hasDisplayList() || (!suspended && (!preparedForPaint || liveRecordingPending ||
                input.width != w + 2 * overscan || input.height != h + 2 * overscan))) {
            recordInput(w, h)
        }
        // The transition bitmap includes the entire gutter. Offset only when
        // presenting it, never in the node copied for the transition.
        val p = overscan
        if (p == 0) {
            canvas.drawRenderNode(input)
        } else {
            val save = canvas.save()
            canvas.translate(-p.toFloat(), -p.toFloat())
            canvas.drawRenderNode(input)
            canvas.restoreToCount(save)
        }
    }

    private fun recordInput(w: Int, h: Int) {
        // HWUI clips the offscreen texture to its allocation even when the
        // RenderNode itself is unclipped. Keep adjacent scene pixels for the
        // magnified slider. The transition bitmap already includes this gutter.
        val p = overscan
        input.setPosition(0, 0, w + 2 * p, h + 2 * p)
        val recording = input.beginRecording()
        try {
            if (suspended) drawStill(recording) else {
                if (p != 0) recording.translate(p.toFloat(), p.toFloat())
                paint(recording)
            }
        } finally {
            input.endRecording()
        }
        if (!suspended) liveRecordingPending = false
    }
}

// Observe, never replace, the platform registration. No hook in system_server,
// SystemUI or the launcher. Scoped to processes with Glasmio scene consumers.
private object PositionTracking : Application.ActivityLifecycleCallbacks {
    private val windows = WeakHashMap<Activity, Unit>()

    private fun visit(activity: Activity, action: (GlasmioScene) -> Unit) {
        val root = activity.window?.peekDecorView() ?: return
        scenes.keys.toList().filter { it.host.rootView === root }.forEach(action)
    }

    override fun onActivityPrePaused(activity: Activity) {
        if (!activity.isFinishing && !activity.isChangingConfigurations)
            visit(activity) { it.leaving() }
    }
    override fun onActivityResumed(activity: Activity) = visit(activity) { it.returning() }
    override fun onActivityCreated(activity: Activity, state: Bundle?) = Unit
    override fun onActivityStarted(activity: Activity) = Unit
    override fun onActivityStopped(activity: Activity) = Unit
    override fun onActivityPaused(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
    override fun onActivityDestroyed(activity: Activity) { windows.remove(activity) }

    private val main = Handler(Looper.getMainLooper())
    private val scenes = WeakHashMap<GlasmioScene, Unit>()
    private val tracked = WeakHashMap<Any, WeakReference<View>>()
    private var installed = false
    private val supported by lazy {
        runCatching { Class.forName("android.app.hyperviewscale.HyperViewScale", false, null) }.isSuccess
    }
    private val expire = Runnable {
        tracked.clear()
        update()
    }

    fun attach(scene: GlasmioScene) {
        if (!supported) return
        val activity = scene.host.context.findActivity()
        if (activity != null && windows.put(activity, Unit) == null) activity.registerActivityLifecycleCallbacks(this)
        if (!installed) {
            installed = true
            runCatching {
                val type = RenderNode::class.java
                val listener = Class.forName("android.graphics.RenderNode\$PositionUpdateListener")
                val add = type.getDeclaredMethod("addPositionUpdateListener", listener)
                val remove = type.getDeclaredMethod("removePositionUpdateListener", listener)
                val unregister = XposedBridge.hookMethod(remove, observer(false))
                try {
                    XposedBridge.hookMethod(add, observer(true))
                } catch (error: Throwable) {
                    unregister.unhook()
                    throw error
                }
            }.onFailure {
                android.util.Log.w("LiquidTabGlasmio", "Position tracking unavailable", it)
            }
        }
        scenes[scene] = Unit
        if (tracked.isNotEmpty()) update()
    }

    private fun android.content.Context.findActivity(): Activity? {
        var current = this
        repeat(12) {
            (current as? Activity)?.let { return it }
            current = (current as? android.content.ContextWrapper)?.baseContext ?: return null
        }
        return null
    }

    fun detach(scene: GlasmioScene) {
        scenes.remove(scene)
    }

    private fun observer(added: Boolean) = object : XC_MethodHook() {
        override fun afterHookedMethod(param: MethodHookParam) {
            if (param.hasThrowable()) return
            val listener = param.args.singleOrNull() ?: return
            if (!listener.javaClass.name.startsWith("android.app.hyperviewscale.")) return
            // Registration can be on the animation thread. Never touch Views there.
            main.post {
                if (added) {
                    val view = sourceView(listener) ?: return@post
                    tracked[listener] = WeakReference(view)
                } else if (tracked.remove(listener) == null) return@post
                main.removeCallbacks(expire)
                // Only a safety net for an aborted transition with no unregister.
                if (tracked.isNotEmpty()) main.postDelayed(expire, 5000L)
                update()
            }
        }
    }

    private fun sourceView(listener: Any): View? = runCatching {
        listener.javaClass.declaredFields.asSequence()
            .filter { it.type == WeakReference::class.java && !java.lang.reflect.Modifier.isStatic(it.modifiers) }
            .mapNotNull { field ->
                field.isAccessible = true
                (field.get(listener) as? WeakReference<*>)?.get() as? View
            }.singleOrNull()
    }.getOrNull()

    private fun update() {
        scenes.keys.toList().forEach { scene ->
            val root = scene.host.rootView
            scene.track(tracked.values.any { it.get()?.rootView === root })
        }
    }
}
