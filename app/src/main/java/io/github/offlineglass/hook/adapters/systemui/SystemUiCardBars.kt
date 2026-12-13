package io.github.offlineglass.hook.adapters.systemui

import android.animation.ValueAnimator
import android.app.ActivityManager
import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.Rect
import android.graphics.RectF
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Surface
import android.view.SurfaceControl
import android.view.View
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import java.lang.ref.WeakReference
import java.lang.reflect.Proxy
import java.util.concurrent.Executor

/** Renders temporary copies inside the app task leash, inheriting its native transform. */
internal object SystemUiCardBars {
    private val main = Handler(Looper.getMainLooper())
    private var statusBar = WeakReference<View>(null)
    private val statusNames = arrayOf("clock", "notification_icon_area", "system_icon_area", "privacy_area", "battery_indicator")
    private var statusIds: IntArray? = null
    private var current: Flight? = null
    private var shellLayers: ShellLayers? = null
    @Volatile private var enabled = false
    private var observe: ((Boolean) -> Unit)? = null
    private val releaseBuffers = Runnable { if (current == null) shellLayers?.clear() }
    private var frames = 0
    private var diagnostic = "unavailable"
    @Volatile var canAnimate = false
        private set
    private var renderingHandle = false
    private var renderHandle: (() -> View?)? = null
    private var pillBounds: ((View) -> RectF?)? = null
    private var drawHandle: ((View, Canvas) -> Unit)? = null
    private var missingHandle = 0
    private var openingLayers = 0
    private var refreshHint: (() -> Unit)? = null
    private var showExitHint: (() -> Boolean)? = null

    val drawingHandle get() = renderingHandle
    val ownsHandle get() = current?.ownsHint == true
    fun dump() = "card bars: $diagnostic flights=$frames hint=$ownsHandle status=${current?.icons != null} openingLayers=$openingLayers missingHandle=$missingHandle"

    fun configure(value: Boolean) {
        if (enabled == value) return
        enabled = value
        observe?.invoke(value)
        if (!value) {
            finish()
            main.removeCallbacks(releaseBuffers)
            shellLayers?.clear()
        }
    }

    fun install(loader: ClassLoader, handle: () -> View?, bounds: (View) -> RectF?, draw: (View, Canvas) -> Unit,
        refresh: () -> Unit, showExit: () -> Boolean) {
        renderHandle = handle
        pillBounds = bounds
        drawHandle = draw
        refreshHint = refresh
        showExitHint = showExit
        val status = Class.forName("com.android.systemui.statusbar.phone.MiuiPhoneStatusBarView", false, loader)
        XposedBridge.hookAllConstructors(status, object : XC_MethodHook() {
            override fun afterHookedMethod(p: MethodHookParam) {
                val view = p.thisObject as View
                view.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                    override fun onViewAttachedToWindow(v: View) {
                        statusBar = WeakReference(v)
                        statusIds = null
                    }
                    override fun onViewDetachedFromWindow(v: View) {
                        if (statusBar.get() === v) statusBar.clear()
                    }
                })
            }
        })
        val transitions = Class.forName("com.android.wm.shell.transition.Transitions", false, loader)
        val register = transitions.methods.single {
            it.name == "registerObserver" && it.parameterTypes.singleOrNull()?.isInterface == true
        }
        val observer = register.parameterTypes.single()
        val unregister = transitions.getMethod("unregisterObserver", observer)
        val executor = transitions.getMethod("getMainExecutor")
        require(Executor::class.java.isAssignableFrom(executor.returnType))
        val tx = SurfaceControl.Transaction::class.java
        SystemUiMemberContract.unique(observer, "onTransitionReady", Void.TYPE, IBinder::class.java,
            Class.forName("android.window.TransitionInfo"), tx, tx)
        val recentsType = transitions.getField("TRANSIT_START_RECENTS_TRANSITION").getInt(null)
        val api = ShellLayers()
        shellLayers = api
        val callback = Proxy.newProxyInstance(observer.classLoader, arrayOf(observer)) { self, method, args ->
            when (method.name) {
                "onTransitionReady" -> if (enabled && args != null) {
                    val token = args[0] as IBinder
                    val info = args[1]
                    if (Looper.myLooper() == main.looper) {
                        runCatching { ready(api, token, info, recentsType, args[2] as? SurfaceControl.Transaction) }
                            .onFailure { diagnostic = "transition: " + (it.cause ?: it) }
                    } else {
                        main.post {
                            runCatching { ready(api, token, info, recentsType, null) }
                                .onFailure { diagnostic = "transition: " + (it.cause ?: it) }
                        }
                    }
                }
                "onTransitionFinished", "onTransitionMerged" -> if (enabled) {
                    val token = args?.get(0)
                    main.post { if (current?.token == token) finish() }
                }
                "hashCode" -> return@newProxyInstance System.identityHashCode(self)
                "equals" -> return@newProxyInstance self === args?.get(0)
                "toString" -> return@newProxyInstance "LiquidTab card bar observer"
            }
            null
        }
        XposedBridge.hookAllConstructors(transitions, object : XC_MethodHook() {
            override fun afterHookedMethod(p: MethodHookParam) {
                if (p.hasThrowable()) return
                val host = p.thisObject
                val shell = executor.invoke(host) as? Executor ?: return
                // The observer list belongs to Shell, which can run on its own thread.
                main.post {
                    observe?.invoke(false)
                    var subscribed = false
                    observe = { subscribe ->
                        runCatching {
                            shell.execute {
                                if (subscribed != subscribe) runCatching {
                                    (if (subscribe) register else unregister).invoke(host, callback)
                                    subscribed = subscribe
                                    canAnimate = subscribe
                                    diagnostic = if (subscribe) "observer registered" else "idle"
                                }.onFailure { diagnostic = "observer: ${it.cause ?: it}" }
                            }
                        }.onFailure { diagnostic = "shell executor: $it" }
                    }
                    if (enabled) observe?.invoke(true)
                }
            }
        })
    }

    private fun ready(api: ShellLayers, token: IBinder, info: Any, recentsType: Int, startTransaction: SurfaceControl.Transaction?) {
        if (!enabled) return
        var toHome = api.type.invoke(info) == recentsType
        var closing: Any? = null
        var opening: Any? = null
        for (change in api.changes.invoke(info) as List<*>) {
            if (change == null) continue
            val task = api.task.invoke(change) as? ActivityManager.RunningTaskInfo ?: continue
            if (api.display.getInt(task) != 0) continue
            val mode = api.mode.invoke(change) as Int
            val entering = mode == 1 || mode == 3
            when (api.activity.invoke(task) as Int) {
                1 -> if (entering && opening == null) opening = change
                     else if ((mode == 2 || mode == 4) && closing == null) closing = change
                2, 3 -> if (entering) toHome = true
            }
            if (toHome && closing != null) break
        }
        val leaving = closing != null && toHome
        val selected = (if (leaving) closing else opening) ?: return
        val leash = api.leash.invoke(selected) as? SurfaceControl ?: return
        if (!leash.isValid) return
        val bounds = (if (leaving) api.startBounds else api.endBounds).invoke(selected) as Rect
        if (bounds.isEmpty) return

        // Capture before releasing a previous flight, which can reveal the app hint.
        val includeHint = !leaving || showExitHint?.invoke() != false
        finish()
        main.removeCallbacks(releaseBuffers)
        val flight = Flight(token, api)
        current = flight
        try {
            val handle = if (includeHint) renderHandle?.invoke() else null
            if (handle != null) {
                renderingHandle = true
                try {
                    flight.hint = snapshot(api, leash, handle, bounds, "gesture hint", listOf(handle), 0f, startTransaction)
                } finally {
                    renderingHandle = false
                }
            }
            if (includeHint && handle == null) missingHandle++
            if (!leaving && flight.hint != null) openingLayers++
            if (leaving) {
                val root = statusBar.get()
                if (root != null && root.isShown) {
                    val ids = statusIds ?: IntArray(statusNames.size) {
                        root.resources.getIdentifier(statusNames[it], "id", root.context.packageName)
                    }.also { statusIds = it }
                    val icons = ArrayList<View>(ids.size)
                    for (id in ids) if (id != 0) root.findViewById<View>(id)?.takeIf { it.isShown }?.let(icons::add)
                    flight.icons = snapshot(api, leash, root, bounds, "status icons", icons, 1f, startTransaction)
                }
            }
            if (flight.hint == null && flight.icons == null) {
                finish()
                return
            }
            flight.ownsHint = flight.hint != null
            frames++
            refreshHint?.invoke()
            flight.fade = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = if (leaving) 260L else 130L
                interpolator = android.view.animation.LinearInterpolator()
                addUpdateListener { frame ->
                    val elapsed = frame.currentPlayTime
                    val exitAlpha = (1f - (elapsed - 105L) / 155f).coerceIn(0f, 1f)
                    val hintAlpha = if (leaving) {
                        (elapsed / 80f).coerceAtMost(1f) * exitAlpha
                    } else {
                        frame.animatedFraction
                    }
                    if (current === flight) runCatching { flight.updateAlpha(hintAlpha, exitAlpha) }
                        .onFailure { diagnostic = "transition alpha: $it"; finish() }
                }
                addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        if (current !== flight) return
                        if (leaving) flight.removeLayers()
                    }
                })
                start()
            }
            if (current === flight) main.postDelayed(flight.timeout, 2500L)
        } catch (error: Throwable) {
            finish()
            throw error
        }
    }

    private fun snapshot(
        api: ShellLayers, leash: SurfaceControl, anchor: View, bounds: Rect, name: String, parts: List<View>,
        initialAlpha: Float, startTransaction: SurfaceControl.Transaction?,
    ): SurfaceControl? {
        if (anchor.width <= 0 || anchor.height <= 0 || parts.isEmpty()) return null
        val location = IntArray(2)
        val frame = Rect()
        val point = IntArray(2)
        for (part in parts) {
            if (part.width <= 0 || part.height <= 0) continue
            part.getLocationOnScreen(point)
            frame.union(point[0], point[1], point[0] + part.width, point[1] + part.height)
        }
        // NavigationHandle can span the entire display. Only its antialiased
        // pill needs a buffer. The rotated quick-switch handle has its own geometry.
        if (name == "gesture hint") pillBounds?.invoke(anchor)?.let { cropPill(frame, it) }
        if (frame.isEmpty || !frame.intersect(bounds)) return null
        return api.create(leash, name, frame.width(), frame.height(),
            frame.left - bounds.left, frame.top - bounds.top, initialAlpha, startTransaction) { canvas ->
            for (part in parts) {
                if (part.width <= 0 || part.height <= 0) continue
                part.getLocationOnScreen(location)
                val save = canvas.save()
                canvas.translate((location[0] - frame.left).toFloat(), (location[1] - frame.top).toFloat())
                val alpha = if (name == "gesture hint") 255 else (part.alpha * 255).toInt().coerceIn(0, 255)
                if (alpha < 255) {
                    canvas.saveLayerAlpha(0f, 0f, part.width.toFloat(), part.height.toFloat(), alpha)
                }
                if (name == "gesture hint") drawHandle?.invoke(part, canvas) else part.draw(canvas)
                canvas.restoreToCount(save)
            }
        }
    }

    internal fun cropPill(frame: Rect, pill: RectF) {
        if (pill.isEmpty || !pill.left.isFinite() || !pill.top.isFinite() ||
            !pill.right.isFinite() || !pill.bottom.isFinite()) return
        frame.intersect(frame.left + kotlin.math.floor(pill.left).toInt() - 2,
            frame.top + kotlin.math.floor(pill.top).toInt() - 2,
            frame.left + kotlin.math.ceil(pill.right).toInt() + 2,
            frame.top + kotlin.math.ceil(pill.bottom).toInt() + 2)
    }

    private fun finish() {
        val flight = current ?: return
        current = null
        main.removeCallbacks(flight.timeout)
        flight.fade?.cancel()
        flight.removeLayers()
        // Keep cropped buffers for adjoining transitions, not the whole SystemUI lifetime.
        if (enabled) main.postDelayed(releaseBuffers, 3500L)
        refreshHint?.invoke()
    }

    private class Flight(val token: IBinder, val api: ShellLayers) {
        var hint: SurfaceControl? = null
        var icons: SurfaceControl? = null
        var fade: ValueAnimator? = null
        var ownsHint = false
        private var lastHintAlpha = 0f
        private var lastIconAlpha = 1f

        fun updateAlpha(hintAlpha: Float, iconAlpha: Float) {
            val changedHint = hint?.takeIf { hintAlpha != lastHintAlpha }
            val changedIcons = icons?.takeIf { iconAlpha != lastIconAlpha }
            if (changedHint == null && changedIcons == null) return
            api.updateAlpha(changedHint, hintAlpha, changedIcons, iconAlpha)
            lastHintAlpha = hintAlpha
            lastIconAlpha = iconAlpha
        }

        fun removeLayers() {
            if (hint != null || icons != null) runCatching { api.remove(hint, icons) }
            hint = null
            icons = null
        }
        val timeout = Runnable { if (current === this) finish() }
    }

    private class ShellLayers {
        private val info = Class.forName("android.window.TransitionInfo")
        private val change = Class.forName("android.window.TransitionInfo\$Change")
        private val taskInfo = ActivityManager.RunningTaskInfo::class.java
        val changes = info.getMethod("getChanges")
        val type = info.getMethod("getType")
        val task = change.getMethod("getTaskInfo")
        val mode = change.getMethod("getMode")
        val leash = change.getMethod("getLeash")
        val startBounds = change.getMethod("getStartAbsBounds")
        val endBounds = change.getMethod("getEndAbsBounds")
        val activity = taskInfo.getMethod("getActivityType")
        val display = taskInfo.getField("displayId")
        private val buffers = mutableMapOf<String, Buffer>()
        private var idleTransaction: SurfaceControl.Transaction? = null
        private class Buffer(val layer: SurfaceControl, val output: Surface, val width: Int, val height: Int)

        fun create(parent: SurfaceControl, name: String, width: Int, height: Int, x: Int, y: Int, initialAlpha: Float,
            startTransaction: SurfaceControl.Transaction?, draw: (Canvas) -> Unit): SurfaceControl {
            var buffer = buffers[name]
            if (buffer != null && (buffer.width != width || buffer.height != height)) {
                buffers.remove(name)
                destroy(buffer)
                buffer = null
            }
            if (buffer == null) {
                val layer = SurfaceControl.Builder().setName("LiquidTab $name")
                    .setBufferSize(width, height).setFormat(PixelFormat.TRANSLUCENT).setHidden(true).build()
                try {
                    buffer = Buffer(layer, Surface(layer), width, height)
                    buffers[name] = buffer
                } catch (error: Throwable) {
                    layer.release()
                    throw error
                }
            }
            val layer = buffer.layer
            try {
                val canvas = buffer.output.lockCanvas(null)
                try {
                    canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
                    draw(canvas)
                } finally {
                    buffer.output.unlockCanvasAndPost(canvas)
                }
                val showLayer: (SurfaceControl.Transaction) -> Unit = {
                    it.reparent(layer, parent).setPosition(layer, x.toFloat(), y.toFloat())
                        .setLayer(layer, 100).setAlpha(layer, initialAlpha).setVisibility(layer, true)
                }
                if (startTransaction == null) transact(showLayer) else showLayer(startTransaction)
                return layer
            } catch (error: Throwable) {
                runCatching { remove(layer) }
                throw error
            }
        }

        fun updateAlpha(hint: SurfaceControl?, hintAlpha: Float, icons: SurfaceControl?, iconAlpha: Float) = transact { tx ->
            if (hint != null) tx.setAlpha(hint, hintAlpha)
            if (icons != null) tx.setAlpha(icons, iconAlpha)
        }

        fun remove(hint: SurfaceControl?, icons: SurfaceControl? = null) = transact { tx ->
            if (hint != null) tx.setVisibility(hint, false).reparent(hint, null)
            if (icons != null) tx.setVisibility(icons, false).reparent(icons, null)
        }

        private fun destroy(buffer: Buffer) {
            // finish() already hid and detached both layers in one transaction.
            try { buffer.output.release() } finally { buffer.layer.release() }
        }

        fun clear() {
            buffers.values.forEach { runCatching { destroy(it) } }
            buffers.clear()
            idleTransaction?.let { runCatching { it.close() } }
            idleTransaction = null
        }

        private inline fun transact(block: (SurfaceControl.Transaction) -> Unit) {
            val tx = idleTransaction ?: SurfaceControl.Transaction().also { idleTransaction = it }
            try {
                block(tx)
                tx.apply()
            } catch (error: Throwable) {
                idleTransaction = null
                tx.close()
                throw error
            }
        }
    }
}
