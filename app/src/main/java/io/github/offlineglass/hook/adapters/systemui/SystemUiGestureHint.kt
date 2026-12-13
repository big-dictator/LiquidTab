package io.github.offlineglass.hook.adapters.systemui

import android.animation.ValueAnimator
import android.app.ActivityManager
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.view.View
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import io.github.libxposed.api.XposedInterface
import java.util.WeakHashMap

internal object SystemUiGestureHint {
    private const val DISPLAY_TIME_MS = 3000L
    private const val FADE_TIME_MS = 350L
    private const val STANDARD_ACTIVITY = 1
    private val main = Handler(Looper.getMainLooper())
    private val handles = WeakHashMap<View, Unit>()
    private var readTask: (() -> ActivityManager.RunningTaskInfo?)? = null
    private var listenToTasks: ((Boolean) -> Unit)? = null
    private var bindingStatus = "initializing"
    private var active = false
    private var requested = false
    private var recents = false
    private var overviewVisible = false
    private var overviewBound = false
    private var awaitingOverviewReturn = false
    private var pendingReveal = false
    private var autoHide = false
    private var followWindow = true
    private var hiddenByAutoHide = false
    private var reveal: ValueAnimator? = null
    private val releaseOverviewReturn = Runnable {
        awaitingOverviewReturn = false
        refreshHandlePresentation()
    }
    private var taskId: Int? = null
    private var opacity = 255
    private var fade: ValueAnimator? = null
    private var queued = false
    private val refresh = Runnable { queued = false; updateTask() }
    private val hide = Runnable {
        fade = ValueAnimator.ofInt(255, 0).apply {
            duration = FADE_TIME_MS
            addUpdateListener {
                val value = it.animatedValue as Int
                if (value == 0) hiddenByAutoHide = true
                setOpacity(value)
            }
            start()
        }
    }

    fun install(loader: ClassLoader) {
        fun type(name: String) = Class.forName("com.android.systemui." + name, false, loader)
        val controller = type("navigationbar.NavigationBarControllerImpl")
        XposedBridge.hookMethod(controller.getMethod("dump", java.io.PrintWriter::class.java, Array<String>::class.java),
            object : XC_MethodHook() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    (p.args[0] as java.io.PrintWriter).println(
                        "LiquidTab gesture hint: binding=$bindingStatus active=$active follow=$followWindow autoHide=$autoHide overview=$overviewBound views=${handles.size} opacity=$opacity ${SystemUiCardBars.dump()} ${SystemUiNativePathGlass.dump()}",
                    )
                }
            })
        try {
            bind(loader)
            bindingStatus = "ready"
        } catch (error: Throwable) {
            bindingStatus = "${error.javaClass.simpleName}: ${error.message}"
            throw error
        }
    }

    private fun bind(loader: ClassLoader) {
        fun type(name: String) = Class.forName("com.android.systemui." + name, false, loader)
        val wrapper = type("shared.system.ActivityManagerWrapper")
        val singleton = wrapper.getField("sInstance")
        val getTask = wrapper.getMethod("getRunningTask")
        val stack = type("shared.system.TaskStackChangeListeners")
        val stackSingleton = stack.getField("INSTANCE")
        val listener = type("shared.system.TaskStackChangeListener")
        val register = stack.getMethod("registerTaskStackListener", listener)
        val unregister = stack.getMethod("unregisterTaskStackListener", listener)
        val taskType = ActivityManager.RunningTaskInfo::class.java.getMethod("getActivityType")
        val overview = type("navigationbar.views.NavigationBar")
            .getMethod("onRecentsAnimationStateChanged", Boolean::class.javaPrimitiveType)
        val handle = type("navigationbar.gestural.NavigationHandle").getDeclaredMethod("onDraw", Canvas::class.java)
        val quickSwitch = type("navigationbar.gestural.QuickswitchOrientedNavHandle")
            .getDeclaredMethod("onDraw", Canvas::class.java)
        val base = handle.declaringClass.asSubclass(View::class.java)
        require(base.isAssignableFrom(quickSwitch.declaringClass) && listener.isInterface)
        val brush = runCatching { base.getField("mPaint").apply {
            require(type == Paint::class.java && !java.lang.reflect.Modifier.isStatic(modifiers))
        } }.getOrNull()
        runCatching {
            val pill = runCatching { SystemUiMemberContract.unique(base, "getPillRect", RectF::class.java) }
                .onFailure { SystemUiGlass.diagnostic("gesture hint bounds unavailable: ${it.message}") }.getOrNull()
            SystemUiCardBars.install(loader, {
                handles.keys.firstOrNull { it.isAttachedToWindow && it.width > 0 && it.height > 0 &&
                    base.isInstance(it) && !quickSwitch.declaringClass.isInstance(it) }
                    ?: handles.keys.firstOrNull { it.isAttachedToWindow && it.width > 0 && it.height > 0 }
            }, { view ->
                if (view.javaClass == base) pill?.invoke(view) as? RectF else null
            }, { view, canvas ->
                (if (quickSwitch.declaringClass.isInstance(view)) quickSwitch else handle).invoke(view, canvas)
            }, ::refreshHandlePresentation, { !autoHide || !hiddenByAutoHide })
        }.onFailure { android.util.Log.w("LiquidTab-GestureHint", "App card bar animation unavailable", it) }
        for (draw in arrayOf(handle, quickSwitch)) {
            XposedBridge.framework().hook(draw).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept { chain ->
                val view = chain.thisObject as View
                if (!handles.containsKey(view)) handles[view] = Unit
                if (!active || SystemUiCardBars.drawingHandle) return@intercept chain.proceed()
                if (opacity == 0 || awaitingOverviewReturn || SystemUiCardBars.ownsHandle) return@intercept null
                if (opacity == 255) return@intercept chain.proceed()
                // Both native variants draw one pill with this paint. Preserve its tint,
                // press geometry and original alpha without a full navigation-bar layer.
                val paint = brush?.get(view) as? Paint
                if (paint != null) {
                    val original = paint.alpha
                    paint.alpha = fadedAlpha(original, opacity)
                    try { chain.proceed() } finally { paint.alpha = original }
                } else {
                    val canvas = chain.args[0] as Canvas
                    val save = canvas.saveLayerAlpha(0f, 0f, view.width.toFloat(), view.height.toFloat(), opacity)
                    try { chain.proceed() } finally { canvas.restoreToCount(save) }
                }
            }
        }
        val taskListener = java.lang.reflect.Proxy.newProxyInstance(loader, arrayOf(listener)) { proxy, method, args ->
            when (method.name) {
                "onTaskStackChanged", "onTaskMovedToFront" -> {
                    if (active && !queued && !recents && !overviewVisible) {
                        queued = true
                        main.post(refresh)
                    }
                    null
                }
                "equals" -> proxy === args?.get(0)
                "hashCode" -> System.identityHashCode(proxy)
                "toString" -> "LiquidTab gesture hint task listener"
                else -> null
            }
        }
        XposedBridge.hookMethod(overview, object : XC_MethodHook() {
            override fun afterHookedMethod(p: MethodHookParam) {
                val running = p.args[0] as Boolean
                if (active && recents && !running) waitForOverviewReturn()
                recents = running
                updateTask()
            }
        })
        val launcherService = type("LauncherProxyService")
        val proxyInterface = type("shared.recents.ISystemUiProxy")
        val proxyField = launcherService.declaredFields.single { it.type == proxyInterface }
            .apply { isAccessible = true }
        XposedBridge.hookAllConstructors(launcherService, object : XC_MethodHook() {
            override fun afterHookedMethod(p: MethodHookParam) {
                if (p.hasThrowable() || overviewBound) return
                runCatching { bindOverview(proxyField.get(p.thisObject).javaClass) }
                    .onSuccess { overviewBound = true }
                    .onFailure { bindingStatus = "launcher overview: $it" }
            }
        })
        android.util.Log.i("LiquidTab-GestureHint", "SystemUI navigation callbacks bound")
        main.post {
            runCatching {
                val tasks = stackSingleton.get(null)
                val manager = singleton.get(null)
                var registered = false
                listenToTasks = { listen ->
                    if (registered != listen) {
                        (if (listen) register else unregister).invoke(tasks, taskListener)
                        registered = listen
                    }
                }
                readTask = {
                    (getTask.invoke(manager) as? ActivityManager.RunningTaskInfo)
                        ?.takeIf { taskType.invoke(it) == STANDARD_ACTIVITY }
                }
                configure(requested, autoHide, followWindow)
            }.onFailure { bindingStatus = "task listener: $it" }
        }
    }

    private fun bindOverview(proxy: Class<*>) {
        val dispatchOverview = proxy.getDeclaredMethod(
            "verifyCallerAndClearCallingIdentityPostMain", Runnable::class.java, String::class.java,
        )
        XposedBridge.hookMethod(dispatchOverview, object : XC_MethodHook() {
            override fun beforeHookedMethod(p: MethodHookParam) {
                val visible = when (p.args[1]) {
                    "onOverviewShown" -> true
                    "onOverviewHidden" -> false
                    else -> return
                }
                val callback = p.args[0] as Runnable
                // This runs only after the native caller check and main-thread dispatch.
                p.args[0] = Runnable {
                    if (active && overviewVisible && !visible) waitForOverviewReturn()
                    overviewVisible = visible
                    updateTask()
                    callback.run()
                }
            }
        })
    }

    fun configure(enabled: Boolean, hideInApp: Boolean, follow: Boolean) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post { configure(enabled, hideInApp, follow) }
            return
        }
        requested = enabled
        var next = enabled && readTask != null
        if (next != active) runCatching { listenToTasks?.invoke(next) }.onFailure {
            bindingStatus = "task listener: $it"
            next = false
        }
        if (enabled && !next) android.util.Log.w("LiquidTab-GestureHint", "Enabled in settings but navigation binding unavailable")
        val modeChanged = autoHide != hideInApp
        autoHide = hideInApp
        val changed = next != active
        val motionChanged = followWindow != follow
        followWindow = follow
        active = next
        if (changed || motionChanged) {
            if (!active || !follow) {
                main.removeCallbacks(releaseOverviewReturn)
                awaitingOverviewReturn = false
            }
            SystemUiCardBars.configure(active && follow)
            refreshHandlePresentation()
        }
        if (!changed) {
            if (active && modeChanged && taskId != null) {
                stopFade()
                pendingReveal = true
                revealIfReady()
            }
            return
        }
        hiddenByAutoHide = false
        if (active) updateTask() else {
            main.removeCallbacks(refresh)
            queued = false
            pendingReveal = false
            taskId = null
            stopFade()
            setOpacity(255)
        }
    }

    private fun updateTask() {
        if (!active) return
        val task = runCatching {
            if (recents || overviewVisible) null else readTask?.invoke()
        }.onFailure {
            bindingStatus = "foreground task: $it"
            configure(false, autoHide, followWindow)
            XposedBridge.log("LiquidTab gesture hint task state unavailable: $it")
        }.getOrNull()
        if (!active) return
        val next = task?.taskId
        if (next == null) {
            taskId = null
            pendingReveal = false
            stopFade()
            setOpacity(0)
        } else if (next != taskId) {
            taskId = next
            stopFade()
            setOpacity(0)
            pendingReveal = true
            revealIfReady()
        }
    }

    private fun waitForOverviewReturn() {
        if (!followWindow || !SystemUiCardBars.canAnimate || SystemUiCardBars.ownsHandle) return
        awaitingOverviewReturn = true
        main.removeCallbacks(releaseOverviewReturn)
        main.postDelayed(releaseOverviewReturn, 220L)
        refreshHandlePresentation()
    }

    private fun refreshHandlePresentation() {
        if (awaitingOverviewReturn && SystemUiCardBars.ownsHandle) {
            main.removeCallbacks(releaseOverviewReturn)
            awaitingOverviewReturn = false
        }
        handles.keys.forEach(View::invalidate)
        revealIfReady()
    }

    private fun revealIfReady() {
        if (!active || !pendingReveal || awaitingOverviewReturn || SystemUiCardBars.ownsHandle) return
        pendingReveal = false
        hiddenByAutoHide = false
        reveal = ValueAnimator.ofInt(opacity, 255).apply {
            duration = 130L
            addUpdateListener { setOpacity(it.animatedValue as Int) }
            start()
        }
        if (autoHide) main.postDelayed(hide, DISPLAY_TIME_MS)
    }

    private fun stopFade() {
        reveal?.cancel()
        reveal = null
        main.removeCallbacks(hide)
        fade?.cancel()
        fade = null
    }

    private fun setOpacity(value: Int) {
        if (opacity == value) return
        opacity = value
        handles.keys.forEach { if (it.isAttachedToWindow) it.invalidate() }
    }

    internal fun fadedAlpha(original: Int, opacity: Int) = (original * opacity + 127) / 255
}



