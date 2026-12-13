package io.github.offlineglass.hook.adapters.personalassistant

import android.app.ActivityOptions
import android.content.pm.ApplicationInfo
import android.os.IInterface
import android.os.SystemClock
import android.os.Trace
import android.view.Display
import android.view.SurfaceControl
import io.github.libxposed.api.XposedInterface
import io.github.offlineglass.hook.compat.XposedBridge
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.WeakHashMap

/** Keeps a widget element across native app routing in the task that received the widget launch. */
internal object AssistantWidgetTaskBridge {
    private const val RELAY_WINDOW_MS = 4_000L
    private const val MAX_TRACKED_TASKS = 4

    fun install(loader: ClassLoader) {
        val binding = Binding(loader)
        val framework = XposedBridge.framework()
        val activeLaunch = ThreadLocal<XposedInterface.Chain>()
        // ActivityStarter and the native task holder run under the activity-task lock.
        val origins = WeakHashMap<Any, Origin>(MAX_TRACKED_TASKS)
        val storageHook = framework.hook(binding.storeElement)
            .setExceptionMode(XposedInterface.ExceptionMode.PASSTHROUGH)
            .intercept { write ->
                val launch = activeLaunch.get() ?: return@intercept write.proceed()
                val change = runCatching { binding.classify(write, launch, origins) }
                    .onFailure { XposedBridge.log("Assistant widget task binding failed: $it") }
                    .getOrNull()
                when (change) {
                    is Change.Keep -> {
                        Trace.beginSection("LiquidTab Assistant widget route preserved")
                        try {
                            write.proceed(arrayOf(change.element))
                        } finally {
                            Trace.endSection()
                        }
                    }
                    is Change.Remember -> {
                        val result = write.proceed()
                        if (origins.size >= MAX_TRACKED_TASKS) {
                            origins.entries.minByOrNull { it.value.startedAt }?.key?.let(origins::remove)
                        }
                        origins[change.task] = change.origin
                        Trace.beginSection("LiquidTab Assistant widget origin registered")
                        Trace.endSection()
                        result
                    }
                    null -> write.proceed()
                }
            }
        try {
            framework.hook(binding.startActivity)
                .setExceptionMode(XposedInterface.ExceptionMode.PASSTHROUGH)
                .intercept { launch ->
                    val outer = activeLaunch.get()
                    activeLaunch.set(launch)
                    try {
                        launch.proceed()
                    } finally {
                        if (outer == null) activeLaunch.remove() else activeLaunch.set(outer)
                    }
                }
        } catch (failure: Throwable) {
            storageHook.unhook()
            throw failure
        }
        // The native task setter is trivial. Deoptimize the two producers so an inlined
        // assignment does not bypass the same retention policy on either path.
        binding.producers.forEach { producer ->
            runCatching { framework.deoptimize(producer) }
                .onFailure { XposedBridge.log("Assistant widget producer could not be deoptimized: $it") }
        }
        XposedBridge.log("Assistant widget task bridge ready")
    }

    private data class Origin(
        val element: WeakReference<Any>,
        val appPackage: String,
        val appUid: Int,
        val startedAt: Long,
    )

    private sealed interface Change {
        data class Keep(val element: Any) : Change
        data class Remember(val task: Any, val origin: Origin) : Change
    }

    private class Binding(private val loader: ClassLoader) {
        private fun wm(name: String) = Class.forName("com.android.server.wm.$name", false, loader)
        private fun platform(name: String) = Class.forName(name, false, null)

        private val starter = wm("ActivityStarter")
        private val task = wm("Task")
        private val activity = wm("ActivityRecord")
        private val request = wm("ActivityStarter\$Request")
        private val atms = wm("ActivityTaskManagerService")
        private val process = wm("WindowProcessController")
        private val options = ActivityOptions::class.java
        private val number = Int::class.javaPrimitiveType!!
        private val boolean = Boolean::class.javaPrimitiveType!!
        private val element = platform("android.app.ElementSurfaceTransition")
        private val callback = platform("android.app.ISurfaceInfoUpdateCallback").asSubclass(IInterface::class.java)

        val startActivity = starter.instanceMethod("startActivityUnchecked", number,
            activity, activity, platform("android.service.voice.IVoiceInteractionSession"),
            platform("com.android.internal.app.IVoiceInteractor"), number, options, task, wm("TaskFragment"),
            wm("BackgroundActivityStartController\$BalVerdict"),
            Class.forName("com.android.server.uri.NeededUriGrants", false, loader), number,
            wm("Transition"), boolean, number)
        val producers = listOf(
            wm("ActivityStarterImpl").instanceMethod("setElementSurfaceTransition", Void.TYPE, task, activity, options),
            activity.instanceMethod("setOptions", Void.TYPE, options),
        )
        private val taskStub = task.instanceField("mTaskStub")
        private val stub = wm("TaskStubImpl").asSubclass(taskStub.type)
        private val stubTask = stub.instanceField("mTask", task)
        val storeElement = stub.instanceMethod("setElementSurfaceTransition", Void.TYPE, element)
        private val storedElement = stub.instanceMethod("getElementSurfaceTransition", element)
        private val ownerPackage = element.instanceMethod("getPackageName", String::class.java)
        private val elementSurface = element.instanceMethod("getElementSurface", SurfaceControl::class.java)
        private val elementCallback = element.instanceMethod("getUpdateCallback", callback)
        private val activityPackage = activity.instanceField("packageName", String::class.java)
        private val activityUid = activity.instanceMethod("getUid", number)
        private val activityRootTask = activity.instanceMethod("getRootTask", task)
        private val displayId = task.instanceMethod("getDisplayId", number)
        private val activeRequest = starter.instanceField("mRequest", request)
        private val realCallingUid = request.instanceField("realCallingUid", number)
        private val realCallingPid = request.instanceField("realCallingPid", number)
        private val taskManager = starter.instanceField("mService", atms)
        private val callerProcess = atms.instanceMethod("getProcessController", process, number, number)
        private val processInfo = process.instanceField("mInfo", ApplicationInfo::class.java)

        fun classify(
            write: XposedInterface.Chain,
            launch: XposedInterface.Chain,
            origins: MutableMap<Any, Origin>,
        ): Change? {
            val holder = write.thisObject ?: return null
            val owner = stubTask.get(holder) ?: return null
            val current = origins[owner]
            val incoming = write.getArg(0)
            if (current == null && incoming == null) return null
            if (incoming != null && current?.element?.get() === incoming) return null
            if (taskStub.get(owner) !== holder || displayId.invoke(owner) != Display.DEFAULT_DISPLAY) return null
            val destination = launch.getArg(0) ?: return null
            val resolvedRoot = activityRootTask.invoke(destination)
            if (resolvedRoot != null && resolvedRoot !== owner) return null
            val request = activeRequest.get(launch.thisObject) ?: return null
            val packageName = activityPackage.get(destination) as? String ?: return null
            val uid = activityUid.invoke(destination) as Int
            val callingUid = realCallingUid.getInt(request)
            val now = SystemClock.uptimeMillis()

            if (incoming != null) {
                origins.remove(owner)
                if (ownerPackage.invoke(incoming) != AssistantGlass.PACKAGE ||
                    packageName == AssistantGlass.PACKAGE || !alive(incoming)) return null
                val manager = taskManager.get(launch.thisObject) ?: return null
                val controller = callerProcess.invoke(manager, realCallingPid.getInt(request), callingUid) ?: return null
                val info = processInfo.get(controller) as ApplicationInfo
                if (info.uid != callingUid || info.packageName != AssistantGlass.PACKAGE) return null
                return Change.Remember(owner, Origin(WeakReference(incoming), packageName, uid, now))
            }

            val previous = current?.element?.get()
            val sameSource = launch.getArg(1)?.let { activityRootTask.invoke(it) === owner }
            if (current == null || previous == null ||
                !isSameAssistantWidgetRelay(current.appPackage, current.appUid, current.startedAt,
                    packageName, uid, callingUid, now, sameSource) ||
                storedElement.invoke(holder) !== previous || !alive(previous)) {
                origins.remove(owner)
                return null
            }
            return Change.Keep(previous)
        }

        private fun alive(value: Any): Boolean =
            (elementSurface.invoke(value) as? SurfaceControl)?.isValid == true &&
                (elementCallback.invoke(value) as? IInterface)?.asBinder()?.isBinderAlive == true

        private fun Class<*>.instanceMethod(name: String, result: Class<*>, vararg params: Class<*>): Method =
            generateSequence(this) { it.superclass }.firstNotNullOfOrNull { type ->
                try { type.getDeclaredMethod(name, *params) } catch (_: NoSuchMethodException) { null }
            }?.apply {
                require(returnType == result && !Modifier.isStatic(modifiers))
                isAccessible = true
            } ?: error("Missing method ${this.name}.$name")

        private fun Class<*>.instanceField(name: String, expected: Class<*>): Field =
            generateSequence(this) { it.superclass }.mapNotNull { type ->
                try { type.getDeclaredField(name) } catch (_: NoSuchFieldException) { null }
            }.singleOrNull()?.apply {
                require(expected == type && !Modifier.isStatic(modifiers))
                isAccessible = true
            } ?: error("Missing or ambiguous field ${this.name}.$name")

        private fun Class<*>.instanceField(name: String): Field =
            getDeclaredField(name).apply {
                require(!Modifier.isStatic(modifiers))
                isAccessible = true
            }
    }

    internal fun isSameAssistantWidgetRelay(
        originPackage: String,
        originUid: Int,
        startedAt: Long,
        packageName: String,
        targetUid: Int,
        callerUid: Int,
        now: Long,
        sourceMatchesTask: Boolean?,
    ): Boolean {
        if (originPackage != packageName || originUid != targetUid || targetUid != callerUid) return false
        // A Context launch has no source Activity. Only carry it across the immediate router chain.
        return sourceMatchesTask ?: (now - startedAt in 0L..RELAY_WINDOW_MS)
    }
}
