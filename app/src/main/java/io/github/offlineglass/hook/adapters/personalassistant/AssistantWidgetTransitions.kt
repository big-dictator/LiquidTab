package io.github.offlineglass.hook.adapters.personalassistant

import android.app.ActivityOptions
import android.app.PendingIntent
import android.appwidget.AppWidgetHostView
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorSpace
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Picture
import android.graphics.Rect
import android.os.Binder
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Parcel
import android.os.Parcelable
import android.os.Process
import android.os.SystemClock
import android.os.Trace
import android.util.Log
import android.util.Pair
import android.view.AttachedSurfaceControl
import android.view.Display
import android.view.SurfaceControl
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.WindowManager
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XC_MethodHook.MethodHookParam
import io.github.offlineglass.hook.compat.XposedBridge
import java.lang.reflect.Modifier
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import java.util.IdentityHashMap
import kotlin.math.min
import kotlin.math.sqrt

/** Supplies the overlay card to HyperOS's existing opening and closing element transition. */
internal object AssistantWidgetTransitions {
    private const val TAG = "LiquidTabAssistant"
    private const val LAUNCHER = "com.miui.home"
    private const val MAX_THUMBNAIL_PIXELS = 512 * 512
    private const val MAX_RETAINED_FLIGHTS = 3
    private const val EARLY_PREVIEW_UPDATE_MS = 32L
    private const val CLOSE_TIMEOUT_MS = 2400L
    private const val DRAW_HANDOFF_TIMEOUT_MS = 180L
    private const val CLOSE_HANDOFF_TRACE = "LiquidTab Widget source hidden"
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private val flights = ArrayDeque<Flight>(MAX_RETAINED_FLIGHTS)
    private var returnOwner: Flight? = null

    fun install(context: Context, loader: ClassLoader) = runCatching {
        val api = ElementApi(loader)
        AssistantDesktopReturn.prepare(context)
        val launcherUid = context.packageManager.getApplicationInfo(LAUNCHER, 0).uid
        runCatching { api.observeCardBinding(::onCardBound) }
            .onFailure { Log.w(TAG, "Widget rebinding observer unavailable", it) }
        runCatching { installRemoteViews(api, launcherUid) }
            .onFailure { Log.w(TAG, "RemoteViews transition binding unavailable", it) }
        runCatching { installMaml(api, launcherUid, loader) }
            .onFailure { Log.w(TAG, "MAML transition binding unavailable", it) }
    }.onFailure { Log.w(TAG, "Widget element transition binding unavailable", it) }

    private fun installRemoteViews(api: ElementApi, launcherUid: Int) {
        val remoteViews = Class.forName("android.widget.RemoteViews", false, null)
        val response = Class.forName("android.widget.RemoteViews\$RemoteResponse", false, null)
        val handler = Class.forName("android.widget.RemoteViews\$InteractionHandler", false, null)
        val launchOptions = response.getMethod("getLaunchOptions", View::class.java).also {
            require(it.returnType == Pair::class.java)
        }
        class Interaction(val view: View, val responseObject: Any, val action: PendingIntent) {
            var flight: Flight? = null
        }
        var interaction: Interaction? = null
        val outerInteractions = IdentityHashMap<MethodHookParam, Interaction?>()
        fun attach(clicked: View, action: PendingIntent, options: ActivityOptions): Flight? {
            if (!action.isActivity || !inDefaultOverlay(clicked)) return null
            val host = findRemoteHost(api, clicked) ?: return null
            val source = api.source(host) ?: return null
            val destination = action.creatorPackage ?: return null
            return offer(api, launcherUid, source, destination, options, action)
        }
        val observeInteraction = object : XC_MethodHook() {
            override fun beforeHookedMethod(p: MethodHookParam) {
                if (Looper.myLooper() != main.looper) return
                val clicked = p.args[0] as? View ?: return
                val action = p.args[1] as? PendingIntent ?: return
                if (!action.isActivity || !inDefaultOverlay(clicked)) return
                val native = p.args[2] ?: return
                outerInteractions[p] = interaction
                interaction = Interaction(clicked, native, action)
            }

            override fun afterHookedMethod(p: MethodHookParam) {
                if (Looper.myLooper() != main.looper || !outerInteractions.containsKey(p)) return
                val flight = interaction?.flight
                interaction = outerInteractions.remove(p)
                if (p.hasThrowable() || p.result != true) flight?.dispose()
            }
        }
        XposedBridge.hookMethod(launchOptions, object : XC_MethodHook() {
            override fun afterHookedMethod(p: MethodHookParam) {
                if (Looper.myLooper() != main.looper || p.hasThrowable()) return
                val current = interaction ?: return
                if (current.responseObject !== p.thisObject || current.view !== p.args[0]) return
                val options = (p.result as? Pair<*, *>)?.second as? ActivityOptions ?: return
                runCatching { current.flight = attach(current.view, current.action, options) }
                    .onFailure { Log.w(TAG, "RemoteViews launch options unavailable for this widget", it) }
            }
        })
        runCatching {
            val producer = response.getDeclaredMethod("handleViewInteraction", View::class.java, handler)
            // Bind the framework handler actually supplied for this click, including the first click.
            // Only framework-owned handlers are candidates. Application handlers still use the sender hook.
            val observed = mutableSetOf<Class<*>>()
            XposedBridge.hookMethod(producer, object : XC_MethodHook() {
                override fun beforeHookedMethod(p: MethodHookParam) {
                    if (Looper.myLooper() != main.looper) return
                    val type = p.args[1]?.javaClass ?: return
                    if (type.classLoader !== remoteViews.classLoader || type in observed) return
                    val clicked = p.args[0] as? View ?: return
                    if (!inDefaultOverlay(clicked)) return
                    runCatching {
                        val callback = type.getMethod("onInteraction", View::class.java, PendingIntent::class.java, response)
                        require(callback.returnType == Boolean::class.javaPrimitiveType && !Modifier.isStatic(callback.modifiers))
                        XposedBridge.hookMethod(callback, observeInteraction)
                        observed.add(type)
                        XposedBridge.framework().deoptimize(callback)
                    }.onFailure { Log.w(TAG, "RemoteViews interaction handler unavailable", it) }
                }
            })
            XposedBridge.framework().deoptimize(producer)
        }.onFailure { Log.w(TAG, "RemoteViews interaction producer could not be deoptimized", it) }

        // Xposed observes this OEM sender at dispatch. The module never invokes the hidden method.
        @android.annotation.SuppressLint("BlockedPrivateApi")
        val send = remoteViews.getDeclaredMethod("startPendingIntent", View::class.java, PendingIntent::class.java,
            Pair::class.java).also { require(it.returnType == Boolean::class.javaPrimitiveType && Modifier.isStatic(it.modifiers)) }
        val staged = IdentityHashMap<MethodHookParam, Flight>()
        XposedBridge.hookMethod(send, object : XC_MethodHook() {
            override fun beforeHookedMethod(p: MethodHookParam) {
                if (Looper.myLooper() != main.looper) return
                val action = p.args[1] as? PendingIntent ?: return
                val clicked = p.args[0] as? View ?: return
                runCatching {
                    val launch = p.args[2] as? Pair<*, *> ?: return
                    val options = launch.second as? ActivityOptions ?: return
                    attach(clicked, action, options)?.let { staged[p] = it }
                }.onFailure { Log.w(TAG, "RemoteViews widget transition unavailable for this launch", it) }
            }

            override fun afterHookedMethod(p: MethodHookParam) {
                if (Looper.myLooper() != main.looper) return
                val flight = staged.remove(p) ?: return
                if (p.hasThrowable() || p.result != true) flight.dispose()
            }
        })
    }

    private fun installMaml(api: ElementApi, launcherUid: Int, loader: ClassLoader) {
        val mamlHost = Class.forName("${AssistantGlass.PACKAGE}.core.view.MaMlHostView", false, loader)
            .asSubclass(View::class.java)
        val mamlView = Class.forName("com.miui.maml.component.MamlView", false, loader)
        val rootType = Class.forName("com.miui.maml.ScreenElementRoot", false, loader)
        val init = mamlView.getMethod("initMamlview", Context::class.java, rootType)
        val rootField = mamlView.getDeclaredField("mRoot").apply {
            require(type == rootType && !Modifier.isStatic(modifiers))
            isAccessible = true
        }
        val command = Class.forName("com.miui.maml.ActionCommand\$IntentCommand", false, loader)
        val screenElement = command.getMethod("getScreenElement")
        val getRoot = screenElement.returnType.getMethod("getRoot").also { require(it.returnType == rootType) }
        val launch = command.getDeclaredMethod("startActivity", Context::class.java, Intent::class.java,
            Bundle::class.java, Int::class.javaPrimitiveType).also { require(it.returnType == Void.TYPE) }
        val fromBundle = ActivityOptions::class.java.getMethod("fromBundle", Bundle::class.java).also {
            require(it.returnType == ActivityOptions::class.java && Modifier.isStatic(it.modifiers))
        }
        val hosts = WeakHashMap<Any, WeakReference<View>>()
        XposedBridge.hookMethod(init, object : XC_MethodHook() {
            override fun afterHookedMethod(p: MethodHookParam) {
                val view = p.thisObject as? View ?: return
                if (p.hasThrowable() || !mamlHost.isInstance(view)) return
                val root = p.args[1] ?: return
                if (rootField.get(view) === root) synchronized(hosts) { hosts[root] = WeakReference(view) }
            }
        })
        XposedBridge.hookMethod(launch, object : XC_MethodHook() {
            override fun beforeHookedMethod(p: MethodHookParam) {
                if (Looper.myLooper() != main.looper) return
                runCatching {
                    val root = getRoot.invoke(screenElement.invoke(p.thisObject)) ?: return
                    val host = synchronized(hosts) { hosts[root]?.get() } ?: return
                    if (!inDefaultOverlay(host) || rootField.get(host) !== root) return
                    val card = api.source(host) ?: return
                    val intent = p.args[1] as? Intent ?: return
                    val destination = intent.resolveActivity(host.context.packageManager)?.packageName ?: return
                    val existing = p.args[2] as? Bundle
                    val options = if (existing == null) ActivityOptions.makeBasic()
                        else fromBundle.invoke(null, existing) as? ActivityOptions ?: return
                    if (offer(api, launcherUid, card, destination, options) != null) {
                        p.args[2] = Bundle(existing ?: Bundle.EMPTY).apply { putAll(options.toBundle()) }
                    }
                }.onFailure { Log.w(TAG, "MAML widget transition unavailable for this launch", it) }
            }
        })
    }

    private fun inDefaultOverlay(view: View): Boolean =
        view.display?.displayId == Display.DEFAULT_DISPLAY && AssistantGlass.inOverlay(view)

    private fun findRemoteHost(api: ElementApi, clicked: View): AppWidgetHostView? {
        var view = clicked
        repeat(16) {
            val host = view as? AppWidgetHostView
            if (host != null && api.remoteHost.isInstance(host)) return host
            view = view.parent as? View ?: return null
        }
        return null
    }

    private data class WidgetKey(val id: Int, val hostType: Class<*>, val provider: ComponentName?)
    private data class Card(val host: View, val visual: View, val key: WidgetKey)
    private data class Anchor(val bounds: Rect, val radius: Float)

    private fun onCardBound(card: Card) {
        if (flights.isEmpty()) return
        for (flight in flights) {
            if (flight.key == card.key) flight.rebind(card)
        }
    }

    private fun offer(api: ElementApi, launcherUid: Int, source: Card, destination: String,
                      options: ActivityOptions, click: PendingIntent? = null): Flight? {
        val host = source.host
        if (destination.isBlank() || !host.isShown || api.getElement.invoke(options) != null) return null
        val anchor = api.anchor(source) ?: return null
        AssistantDesktopReturn.prepare(host.context)
        val local = Rect(0, 0, host.width, host.height)
        val displayWidth = host.context.getSystemService(WindowManager::class.java)
            ?.maximumWindowMetrics?.bounds?.width()?.takeIf { it >= local.width() } ?: return null
        returnOwner?.interruptReturn()
        val tint = (host as? AppWidgetHostView)?.let { runCatching { AssistantGlass.transitionTint(it) }.getOrNull() }
        val flight = Flight(api, launcherUid, source.key, anchor,
            api.capture(host, local, displayWidth, tint, anchor.radius))
        try {
            val descriptor = api.asCallback.invoke(null, flight.callback)
            val element = api.element.newInstance(
                source.key.id, destination, AssistantGlass.PACKAGE, flight.layers.root,
                api.info(anchor.bounds, anchor.radius, true), descriptor,
            )
            api.setElement.invoke(options, element)
            if (click != null && source.key.provider?.packageName == AssistantStepHandoff.HEALTH) {
                AssistantStepHandoff.offer(host.context, source.key.id, click, element)
            }
            // Each launch owns a new surface. A late finish only parks its own surface.
            flights.addLast(flight)
            flight.rebind(source)
            flight.holdOpeningScale(host)
            if (flights.size > MAX_RETAINED_FLIGHTS) flights.first().dispose()
        } catch (error: Throwable) {
            flight.dispose()
            throw error
        }
        Trace.beginSection("LiquidTab Assistant widget element offered")
        Trace.endSection()
        Log.i(TAG, "Widget element offered: id=${source.key.id} target=$destination")
        val width = flight.layers.sampleWidth
        val height = flight.layers.sampleHeight
        val visible = Rect()
        if (host.getLocalVisibleRect(visible) && visible == local) {
            api.frameCapture?.request(host, width, height, flight::acceptFrame)
        }
        return flight
    }

    private class Flight(
        private val api: ElementApi,
        private val launcherUid: Int,
        val key: WidgetKey,
        initialAnchor: Anchor,
        val layers: ElementLayers,
    ) : View.OnAttachStateChangeListener, View.OnLayoutChangeListener,
        ViewTreeObserver.OnWindowFocusChangeListener {
        private val createdAt = SystemClock.uptimeMillis()
        private val returnCycle = AssistantWidgetReturnCycle()
        @Volatile private var anchor: Anchor? = initialAnchor
        private var source: Card? = null
        private var focusObserver: ViewTreeObserver? = null
        private var hiddenVisual: View? = null
        private var savedAlpha = 1f
        private var displayedReturn: AssistantWidgetReturnCycle.Request? = null
        private var disposed = false
        private val refresh = Runnable { refreshAnchor() }
        private var backdropScale: AssistantBackdropInput.WidgetScale? = null
        private val openingToken = System.nanoTime()
        private val endOpening = Runnable {
            AssistantDesktopReturn.update(openingToken, false)
            AssistantWallpaperHold.release(openingToken)
        }

        fun holdOpeningScale(host: View) {
            AssistantDesktopReturn.update(openingToken, true, CLOSE_TIMEOUT_MS)
            AssistantWallpaperHold.begin(host, openingToken)
            main.postDelayed(endOpening, CLOSE_TIMEOUT_MS)
            val input = AssistantGlass.backdropInput ?: return
            backdropScale = input.captureWidgetScale(host).also { input.hold(it, CLOSE_TIMEOUT_MS) }
        }

        val callback = object : Binder() {
            init { attachInterface(null, api.callback.name) }

            override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
                if (code != api.update && code != api.finish && code != api.start) {
                    return super.onTransact(code, data, reply, flags)
                }
                data.enforceInterface(api.callback.name)
                val caller = getCallingUid()
                if (caller != Process.SYSTEM_UID && caller != launcherUid) return false
                when (code) {
                    api.update -> {
                        val taskPackage = data.readString()
                        data.enforceNoDataAvail()
                        // The system selects this callback from the actual task's launch options.
                        // The PendingIntent creator may be a relay and need not equal that task.
                        val target = anchor?.takeIf { !taskPackage.isNullOrBlank() &&
                            taskPackage != LAUNCHER && taskPackage != AssistantGlass.PACKAGE }
                        val accepted = target?.let {
                            returnCycle.request { generation ->
                                AssistantDesktopReturn.update(generation.desktopToken, true, CLOSE_TIMEOUT_MS)
                                main.postAtFrontOfQueue { beginReturn(generation) }
                                main.postAtTime({ finishReturn(generation) }, generation,
                                    SystemClock.uptimeMillis() + CLOSE_TIMEOUT_MS)
                            }
                        } ?: false
                        val result = if (accepted && target != null) api.info(target.bounds, target.radius, true)
                            else api.info(Rect(), 0f, false)
                        reply?.writeNoException()
                        reply?.writeTypedObject(result, Parcelable.PARCELABLE_WRITE_RETURN_VALUE)
                    }
                    api.finish -> {
                        data.enforceNoDataAvail()
                        val generation = returnCycle.active()
                        if (generation != null) {
                            // Home can remove its animation parent as soon as this synchronous reply returns.
                            layers.landBeforeReply(generation)
                            main.post { finishReturn(generation) }
                        } else endOpening.run()
                        reply?.writeNoException()
                    }
                    api.start -> data.enforceNoDataAvail()
                }
                return true
            }
        }

        fun rebind(next: Card) {
            if (disposed || next.key != key || !inDefaultOverlay(next.host)) return
            val attached = source
            if (attached?.host === next.host && attached.visual === next.visual) return
            if (attached != null && api.stillOwns(attached)) return
            restoreOriginal()
            unbind()
            source = next
            next.visual.addOnAttachStateChangeListener(this)
            next.host.addOnLayoutChangeListener(this)
            next.host.viewTreeObserver.takeIf { it.isAlive }?.let {
                focusObserver = it
                it.addOnWindowFocusChangeListener(this)
            }
            refreshAnchor()
            main.removeCallbacks(refresh)
            main.post(refresh)
            if (displayedReturn != null && returnOwner === this) hideOriginal()
        }

        override fun onViewAttachedToWindow(view: View) = Unit

        override fun onViewDetachedFromWindow(view: View) {
            if (source?.visual !== view) return
            layers.clearLanding()
            if (view.rootView.hasWindowFocus()) anchor = null
            restoreOriginal()
            unbind()
        }

        override fun onLayoutChange(view: View, l: Int, t: Int, r: Int, b: Int,
                                    oldL: Int, oldT: Int, oldR: Int, oldB: Int) = refreshAnchor()

        override fun onWindowFocusChanged(hasFocus: Boolean) {
            refreshAnchor()
            if (hasFocus) {
                val generation = displayedReturn ?: return
                source?.host?.let { layers.refreshLandingWindow(it, generation) }
            }
        }

        private fun refreshAnchor() {
            val bound = source ?: return
            if (!api.stillOwns(bound)) return
            val updated = api.anchor(bound)
            // The overlay is often temporarily hidden while the app is in the foreground.
            if (updated != null || bound.visual.hasWindowFocus()) anchor = updated
        }

        private fun unbind() {
            main.removeCallbacks(refresh)
            source?.visual?.removeOnAttachStateChangeListener(this)
            source?.host?.removeOnLayoutChangeListener(this)
            focusObserver?.takeIf { it.isAlive }?.removeOnWindowFocusChangeListener(this)
            focusObserver = null
            source = null
        }

        private fun beginReturn(generation: AssistantWidgetReturnCycle.Request) {
            if (disposed || returnCycle.active() != generation || displayedReturn == generation) return
            returnOwner?.takeUnless { it === this }?.interruptReturn()
            returnOwner = this
            displayedReturn = generation
            source?.host?.let { AssistantWallpaperHold.begin(it, generation.desktopToken) }
            backdropScale?.let { scale ->
                AssistantGlass.backdropInput?.let { input ->
                    input.hold(scale, CLOSE_TIMEOUT_MS)
                    input.refreshScale()
                }
            }
            runCatching { layers.showForReturn() }.getOrElse {
                Log.w(TAG, "Widget return preview unavailable", it)
                return
            }
            hideOriginal()
        }

        private fun hideOriginal() {
            if (hiddenVisual != null || layers.publishedReturn == null) return
            val bound = source ?: return
            if (!api.stillOwns(bound)) return
            displayedReturn?.let { layers.prepareLanding(bound.host, it) }
            val alpha = bound.visual.transitionAlpha
            if (alpha == 0f) return
            savedAlpha = alpha
            hiddenVisual = bound.visual
            bound.visual.transitionAlpha = 0f
            Trace.beginAsyncSection(CLOSE_HANDOFF_TRACE, System.identityHashCode(this))
        }

        fun acceptFrame(frame: AssistantWidgetFrameCapture.Frame) {
            frame.use {
                if (disposed || displayedReturn != null) return
                val updateOpening = SystemClock.uptimeMillis() - createdAt <= EARLY_PREVIEW_UPDATE_MS
                runCatching { layers.acceptPreview(frame, updateOpening) }
                    .onFailure { Log.w(TAG, "Widget composed preview unavailable", it) }
            }
        }

        private fun restoreOriginal() {
            val visual = hiddenVisual ?: return
            hiddenVisual = null
            if (visual.transitionAlpha == 0f) visual.transitionAlpha = savedAlpha
            Trace.endAsyncSection(CLOSE_HANDOFF_TRACE, System.identityHashCode(this))
        }

        private fun finishReturn(generation: AssistantWidgetReturnCycle.Request) {
            if (!returnCycle.finish(generation)) return
            main.removeCallbacksAndMessages(generation)
            if (returnOwner === this) returnOwner = null
            displayedReturn = null
            val bound = source
            val visual = hiddenVisual ?: bound?.takeIf { api.stillOwns(it) }?.visual
            // The retained surface already owns the terminal preview. Drawing that bitmap again
            // over live translucent glass changes its coverage for several frames. Restore the
            // live widget once and retire the surface in the transaction for that same host draw.
            restoreOriginal()
            visual?.invalidate()
            try {
                layers.park(generation, visual?.takeIf { it.isShown && it.isHardwareAccelerated }) { committed ->
                    AssistantDesktopReturn.update(generation.desktopToken, false)
                    AssistantWallpaperHold.release(generation.desktopToken)
                    if (returnCycle.active() != null || disposed) return@park
                    AssistantGlass.backdropInput?.release(backdropScale)
                    Trace.beginSection(if (committed) "LiquidTab Widget draw handoff committed" else "LiquidTab Widget handoff fallback")
                    Trace.endSection()
                }
            } catch (failure: Exception) {
                AssistantDesktopReturn.update(generation.desktopToken, false)
                AssistantWallpaperHold.release(generation.desktopToken)
                Log.w(TAG, "Widget return preview cleanup unavailable", failure)
            }
            refreshAnchor()
        }

        fun interruptReturn() {
            val generation = returnCycle.active()
            if (generation != null) finishReturn(generation)
        }

        fun dispose() {
            if (disposed) return
            main.removeCallbacks(endOpening)
            endOpening.run()
            returnCycle.active()?.let(::finishReturn)
            disposed = true
            AssistantGlass.backdropInput?.release(backdropScale)
            returnCycle.dispose()?.let(main::removeCallbacksAndMessages)
            if (returnOwner === this) returnOwner = null
            flights.remove(this)
            unbind()
            restoreOriginal()
            layers.close()
        }
    }

    private fun widgetShape(host: View, radius: Float): Path {
        val path = Path()
        val provider = host.outlineProvider as? AssistantWidgetContour
        if (host.clipToOutline && provider?.copyShape(host, Outline(), path) == true) return path
        path.addRoundRect(0f, 0f, host.width.toFloat(), host.height.toFloat(),
            radius, radius, Path.Direction.CW)
        return path
    }

    private class ElementLayers(
        val root: SurfaceControl,
        val image: SurfaceControl,
        val sampleWidth: Int,
        val sampleHeight: Int,
        private val contentBounds: Rect,
        private val sampleClip: Path,
        private val tint: Int?,
        private val createLandingSurface: () -> SurfaceControl,
        initialPreview: Bitmap,
    ) : AutoCloseable {
        private var openPreview: Bitmap? = initialPreview
        private var returnPreview: Bitmap? = null
        private var terminalPublished = false
        val publishedReturn: Bitmap? get() = returnPreview.takeIf { terminalPublished }

        fun acceptPreview(frame: AssistantWidgetFrameCapture.Frame, updateOpening: Boolean) {
            val buffer = frame.buffer
            val colorSpace = ColorSpace.getFromDataSpace(frame.dataSpace) ?: ColorSpace.get(ColorSpace.Named.SRGB)
            val bitmap = Bitmap.wrapHardwareBuffer(buffer, colorSpace) ?: return
            if (updateOpening) SurfaceControl.Transaction().use { transaction ->
                transaction.setBuffer(image, buffer, frame.fence).setScale(image,
                    contentBounds.width().toFloat() / buffer.width, contentBounds.height().toFloat() / buffer.height)
                if (frame.dataSpace != 0) transaction.setDataSpace(image, frame.dataSpace)
                transaction.apply()
            }
            // A late capture must not change an opening element. Prepare its return buffer once
            // while the task is in front, so closing never flashes the unmasked raw window crop.
            returnPreview = terminalBitmap(bitmap, null)
            openPreview = null
            terminalPublished = false
        }

        private var released = false
        private class Landing(
            val request: AssistantWidgetReturnCycle.Request,
            val surface: SurfaceControl,
            val window: AttachedSurfaceControl,
            val geometry: SurfaceControl.Transaction,
        ) {
            var published = false

            fun close() {
                geometry.close()
                try {
                    SurfaceControl.Transaction().use { it.reparent(surface, null).apply() }
                } finally {
                    surface.release()
                }
            }
        }

        private var landing: Landing? = null

        @Synchronized
        fun prepareLanding(host: View, request: AssistantWidgetReturnCycle.Request) {
            clearLanding()
            val window = host.rootSurfaceControl ?: return
            val location = IntArray(2)
            host.getLocationInSurface(location)
            val bitmap = publishedReturn ?: return
            val layer = runCatching { createLandingSurface() }.getOrElse {
                Log.w(TAG, "Widget landing buffer unavailable", it)
                return
            }
            val transaction = SurfaceControl.Transaction()
            try {
                bitmap.hardwareBuffer.use { transaction.setBuffer(layer, it) }
                bitmap.colorSpace?.let { transaction.setDataSpace(layer, it.dataSpace) }
                transaction.setPosition(layer, location[0].toFloat(), location[1].toFloat())
                    .setScale(layer, host.width.toFloat() / sampleWidth, host.height.toFloat() / sampleHeight)
                    .setLayer(layer, 1).setVisibility(layer, true)
                landing = Landing(request, layer, window, transaction)
            } catch (failure: RuntimeException) {
                transaction.close()
                layer.release()
                Log.w(TAG, "Widget landing surface unavailable", failure)
            }
        }

        @Synchronized
        fun refreshLandingWindow(host: View, request: AssistantWidgetReturnCycle.Request) {
            val current = landing
            if (current?.published == true || current?.window === host.rootSurfaceControl) return
            prepareLanding(host, request)
        }

        @Synchronized
        fun landBeforeReply(request: AssistantWidgetReturnCycle.Request) {
            val next = landing?.takeIf { it.request === request && !it.published } ?: return
            try {
                // Replace the animated element in a single submission, before Home drops its leash.
                // The overlay can replace its buffer surface while the preview is flying.
                // Resolve the window's current surface just before submitting the handoff.
                val attach = next.window.buildReparentTransaction(next.surface) ?: return
                attach.use {
                    it.merge(next.geometry).setVisibility(image, false).apply()
                    next.published = true
                }
            } catch (failure: RuntimeException) {
                Log.w(TAG, "Widget landing surface submission failed", failure)
                clearLanding()
            }
        }

        @Synchronized
        fun clearLanding() {
            landing?.close()
            landing = null
        }

        private fun terminalBitmap(source: Bitmap, missingTint: Int?): Bitmap {
            val picture = Picture()
            val canvas = picture.beginRecording(sampleWidth, sampleHeight)
            try {
                canvas.clipPath(sampleClip)
                missingTint?.let { canvas.drawColor(it) }
                canvas.drawBitmap(source, null, Rect(0, 0, sampleWidth, sampleHeight),
                    Paint(Paint.FILTER_BITMAP_FLAG))
            } finally { picture.endRecording() }
            return Bitmap.createBitmap(picture, sampleWidth, sampleHeight, Bitmap.Config.HARDWARE)
        }

        fun showForReturn() {
            if (terminalPublished) {
                applyVisibility(true)
                return
            }
            val terminal = returnPreview ?: terminalBitmap(checkNotNull(openPreview), tint)
            terminal.hardwareBuffer.use { buffer ->
                SurfaceControl.Transaction().use { transaction ->
                    transaction.setBuffer(image, buffer).setScale(image, contentBounds.width().toFloat() / sampleWidth,
                        contentBounds.height().toFloat() / sampleHeight)
                    terminal.colorSpace?.let { transaction.setDataSpace(image, it.dataSpace) }
                    setVisibility(transaction, true)
                    transaction.apply()
                }
            }
            returnPreview = terminal
            terminalPublished = true
            openPreview = null
        }

        private fun applyVisibility(visible: Boolean) {
            if (released || !root.isValid) return
            SurfaceControl.Transaction().use { transaction ->
                setVisibility(transaction, visible)
                transaction.apply()
            }
        }

        private fun setVisibility(transaction: SurfaceControl.Transaction, visible: Boolean) {
            transaction.reparent(image, root).setPosition(image, 0f, 0f)
                .setScale(image, contentBounds.width().toFloat() / sampleWidth, contentBounds.height().toFloat() / sampleHeight)
                .setVisibility(image, visible)
        }

        @Synchronized
        fun park(request: AssistantWidgetReturnCycle.Request, visual: View?, ready: (Boolean) -> Unit) {
            val terminal = landing?.takeIf { it.request === request }
            if (terminal != null) landing = null
            applyVisibility(false)
            if (terminal == null || !terminal.published || visual == null) {
                terminal?.close()
                ready(false)
                return
            }

            // This transaction only removes this return's landing layer. It cannot touch a newer
            // return's element, even if its buffer is submitted after the next return starts.
            var completed = false
            val window = visual.rootSurfaceControl
            var timeout: Runnable? = null
            var observer: View.OnAttachStateChangeListener? = null
            fun complete(committed: Boolean) {
                if (completed) return
                completed = true
                timeout?.let(main::removeCallbacks)
                observer?.let(visual::removeOnAttachStateChangeListener)
                try { terminal.close() } finally { ready(committed) }
            }
            val queued = runCatching {
                SurfaceControl.Transaction().use { transaction ->
                    transaction.reparent(terminal.surface, null)
                    transaction.addTransactionCommittedListener({ command -> main.post(command) }) { complete(true) }
                    window?.applyTransactionOnDraw(transaction) == true
                }
            }.onFailure { Log.w(TAG, "Widget draw handoff unavailable", it) }.getOrDefault(false)
            if (!queued) {
                complete(false)
                return
            }
            observer = object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) = Unit
                override fun onViewDetachedFromWindow(v: View) = complete(false)
            }
            visual.addOnAttachStateChangeListener(observer)
            timeout = Runnable {
                if (!visual.isShown || visual.windowVisibility != View.VISIBLE || visual.rootSurfaceControl !== window) {
                    complete(false)
                } else {
                    // Keep the terminal image until a visible window actually draws.
                    visual.postInvalidateOnAnimation()
                }
            }
            main.postDelayed(timeout, DRAW_HANDOFF_TIMEOUT_MS)
            visual.postInvalidateOnAnimation()
        }

        private fun detach(transaction: SurfaceControl.Transaction) {
            transaction.reparent(image, null).reparent(root, null)
        }

        private fun releaseHandles() {
            if (released) return
            clearLanding()
            released = true
            openPreview = null
            returnPreview = null
            image.release()
            root.release()
        }

        override fun close() {
            destroy()
        }

        private fun destroy() {
            if (released) return
            try {
                if (root.isValid) SurfaceControl.Transaction().use {
                    detach(it)
                    it.apply()
                }
            } finally {
                releaseHandles()
            }
        }
    }

    private class ElementApi(loader: ClassLoader) {
        val frameCapture = runCatching { AssistantWidgetFrameCapture(main) }
            .onFailure { Log.w(TAG, "Widget window crop binding unavailable", it) }.getOrNull()
        private val type = Class.forName("android.app.ElementSurfaceTransition", false, null)
        private val info = Class.forName("${type.name}\$ElementSurfaceInfo", false, null).asSubclass(Parcelable::class.java)
        val callback: Class<*> = Class.forName("android.app.ISurfaceInfoUpdateCallback", false, null)
        private val stub = Class.forName("${callback.name}\$Stub", false, null)
        val asCallback = stub.getMethod("asInterface", android.os.IBinder::class.java).also {
            require(it.returnType == callback && Modifier.isStatic(it.modifiers))
        }
        private val transactionName = stub.getMethod("getDefaultTransactionName", Int::class.javaPrimitiveType)
        val update = transaction("updateSurfaceInfo")
        val finish = transaction("onTransitionFinish")
        val start = transaction("animationStart")
        val element = type.getConstructor(Int::class.javaPrimitiveType, String::class.java, String::class.java,
            SurfaceControl::class.java, info, callback)
        val setElement = ActivityOptions::class.java.getMethod("setElementSurfaceTransition", type)
        val getElement = ActivityOptions::class.java.getMethod("getElementSurfaceTransition")
            .also { require(it.returnType == type) }
        private val makeInfo = info.getConstructor(Rect::class.java, Float::class.javaPrimitiveType, Boolean::class.javaPrimitiveType)
        private val container = SurfaceControl.Builder::class.java.getMethod("setContainerLayer")
        private val imageSurface = type.getMethod("buildSurfaceControl", Rect::class.java, String::class.java, SurfaceControl::class.java)
            .also { require(it.returnType == SurfaceControl::class.java && Modifier.isStatic(it.modifiers)) }
        val remoteHost = Class.forName("${AssistantGlass.PACKAGE}.core.view.WidgetHostView", false, loader)
            .asSubclass(AppWidgetHostView::class.java)
        private val card = Class.forName("${AssistantGlass.PACKAGE}.core.view.WidgetCardView", false, loader)
            .asSubclass(ViewGroup::class.java)
        private val cardHost = card.getMethod("getHostView").also {
            require(it.returnType.isAssignableFrom(remoteHost) && !Modifier.isStatic(it.modifiers))
        }
        private val cardId = card.getMethod("getWidgetId").also { require(it.returnType == Int::class.javaPrimitiveType) }
        private val cardRadius = card.getMethod("getClipRoundCornerRadius")
            .also { require(it.returnType == Float::class.javaPrimitiveType) }
        private val remoteRadius = remoteHost.getMethod("getClipRoundCornerRadius")
            .also { require(it.returnType == Float::class.javaPrimitiveType) }
        private val screenBounds = View::class.java.getMethod("getBoundsOnScreen", Rect::class.java,
            Boolean::class.javaPrimitiveType).also { require(it.returnType == Void.TYPE) }

        private fun transaction(name: String) = (1..16).single { transactionName.invoke(null, it) == name }

        fun info(bounds: Rect, radius: Float, use: Boolean): Parcelable = makeInfo.newInstance(bounds, radius, use)

        private fun key(host: View, visual: View): WidgetKey? {
            val remote = host as? AppWidgetHostView
            val id = remote?.appWidgetId ?: cardId.invoke(visual) as Int
            if (id == 0 || id == -1) return null
            return WidgetKey(id, host.javaClass, remote?.appWidgetInfo?.provider)
        }

        fun source(host: View): Card? {
            val parent = host.parent as? View ?: return null
            val visual = if (card.isInstance(parent) && cardHost.invoke(parent) === host) parent
                else host.takeIf(remoteHost::isInstance) ?: return null
            return Card(host, visual, key(host, visual) ?: return null)
        }

        fun stillOwns(source: Card): Boolean {
            if (!inDefaultOverlay(source.host)) return false
            if (source.visual !== source.host && (source.host.parent !== source.visual ||
                    cardHost.invoke(source.visual) !== source.host)) return false
            return key(source.host, source.visual) == source.key
        }

        fun anchor(source: Card): Anchor? {
            val host = source.host
            if (!host.isShown || host.width <= 0 || host.height <= 0 ||
                !host.getLocalVisibleRect(Rect())) return null
            val bounds = Rect()
            screenBounds.invoke(host, bounds, false)
            if (bounds.isEmpty) return null
            val radius = (if (source.visual === host) remoteRadius else cardRadius).invoke(source.visual) as Float
            if (!radius.isFinite()) return null
            return Anchor(bounds, AssistantGlass.transitionRadius(host, radius)
                .coerceIn(0f, min(bounds.width(), bounds.height()) / 2f))
        }

        fun observeCardBinding(onBound: (Card) -> Unit) {
            val addHost = card.getDeclaredMethod("addView", View::class.java, Int::class.javaPrimitiveType,
                ViewGroup.LayoutParams::class.java)
            val setId = card.getDeclaredMethod("setWidgetId", Int::class.javaPrimitiveType)
            val observed = WeakHashMap<View, Unit>()

            fun publish(view: View) {
                if (flights.isEmpty() || !inDefaultOverlay(view)) return
                val host = cardHost.invoke(view) as? View ?: return
                val binding = source(host) ?: return
                if (binding.visual === view) onBound(binding)
            }

            XposedBridge.hookAllConstructors(card, object : XC_MethodHook() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    if (p.hasThrowable() || Looper.myLooper() != main.looper) return
                    val view = p.thisObject as View
                    if (observed.put(view, Unit) != null) return
                    view.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                        override fun onViewAttachedToWindow(v: View) = publish(v)
                        override fun onViewDetachedFromWindow(v: View) = Unit
                    })
                }
            })
            val changed = object : XC_MethodHook() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    if (!p.hasThrowable() && Looper.myLooper() == main.looper) publish(p.thisObject as View)
                }
            }
            XposedBridge.hookMethod(addHost, changed)
            XposedBridge.hookMethod(setId, changed)
        }

        fun capture(card: View, rect: Rect, displayWidth: Int, tintColor: Int?, radius: Float): ElementLayers {
            val width = rect.width()
            val height = rect.height()
            // Home animates the element in task-width coordinates, then maps it back to the card rectangle.
            val contentHeight = (displayWidth.toDouble() * height / width).toInt().coerceAtLeast(1)
            val factor = min(1.0, sqrt(MAX_THUMBNAIL_PIXELS / (width.toDouble() * height)))
            val w = (width * factor).toInt().coerceAtLeast(1)
            val h = (height * factor).toInt().coerceAtLeast(1)
            val shape = widgetShape(card, radius)
            val hardware = widgetPreview(card, w, h, shape)
            try {
                val builder = SurfaceControl.Builder().setName("LiquidTab Widget element").setHidden(true)
                container.invoke(builder)
                val root = builder.build()
                var image: SurfaceControl? = null
                try {
                    val layer = imageSurface.invoke(null, Rect(0, 0, w, h), "LiquidTab Widget preview", root) as SurfaceControl
                    image = layer
                    val crop = Rect(0, 0, displayWidth, contentHeight)
                    hardware.hardwareBuffer.use { buffer ->
                        SurfaceControl.Transaction().use { transaction ->
                            transaction.setBuffer(layer, buffer)
                                .setScale(layer, displayWidth.toFloat() / w, contentHeight.toFloat() / h)
                                .setVisibility(layer, true)
                                .setCrop(root, crop)
                                .apply()
                        }
                    }
                    shape.transform(android.graphics.Matrix().apply {
                        setScale(w.toFloat() / width, h.toFloat() / height)
                    })
                    return ElementLayers(root, layer, w, h, crop, shape, tintColor, {
                        imageSurface.invoke(null, Rect(0, 0, w, h), "LiquidTab Widget landing", root) as SurfaceControl
                    }, hardware)
                } catch (error: Throwable) {
                    image?.release()
                    root.release()
                    throw error
                }
            } catch (error: Throwable) {
                hardware.recycle()
                throw error
            }
        }

        private fun widgetPreview(card: View, width: Int, height: Int, path: Path): Bitmap {
            fun draw(canvas: Canvas) {
                canvas.scale(width.toFloat() / card.width, height.toFloat() / card.height)
                canvas.clipPath(path)
                card.draw(canvas)
            }

            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            try {
                draw(Canvas(bitmap))
                return requireNotNull(bitmap.copy(Bitmap.Config.HARDWARE, false))
            } catch (unsupported: IllegalArgumentException) {
                // Some providers put hardware-only images in their RemoteViews.
                val picture = Picture()
                try {
                    draw(picture.beginRecording(width, height))
                } finally {
                    picture.endRecording()
                }
                return Bitmap.createBitmap(picture, width, height, Bitmap.Config.HARDWARE)
            } finally {
                bitmap.recycle()
            }
        }
    }

}
