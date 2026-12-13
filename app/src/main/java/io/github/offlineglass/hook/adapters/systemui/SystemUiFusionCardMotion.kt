package io.github.offlineglass.hook.adapters.systemui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.TimeInterpolator
import android.animation.ValueAnimator
import android.app.Activity
import android.content.ContextWrapper
import android.graphics.Outline
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.os.Binder
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.Parcel
import android.os.ResultReceiver
import android.os.SystemClock
import android.view.MotionEvent
import android.view.Choreographer
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.view.animation.PathInterpolator
import android.view.animation.LinearInterpolator
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import io.github.libxposed.api.XposedInterface
import java.lang.ref.WeakReference
import java.lang.reflect.Modifier
import java.util.WeakHashMap
import kotlin.math.abs
import kotlin.math.roundToInt

/** Shared motion for the local sticker and the windowless Mi Home surface inside MLCard. */
internal object SystemUiFusionCardMotion {
    private const val BOUNDS = "io.github.offlineglass.fusion.CONTENT_BOUNDS"
    private const val SOURCE = "io.github.offlineglass.fusion.SOURCE_BOUNDS"
    private const val SOURCE_RELAY = "io.github.offlineglass.fusion.SOURCE_RELAY"
    private const val HOST_LIFETIME = "io.github.offlineglass.fusion.HOST_LIFETIME"
    private const val WINDOW = "com.milink.card.frame.library.host.MLCard"
    private const val CREATE_CARD = 1
    private const val UPDATE_REMOTE_VIEW = 8
    private const val REMOTE_VIEW_READY = 12
    private const val CARD_ID = "mlCardId"
    private const val OPEN_DURATION = 340L
    private const val CLOSE_DURATION = 230L
    private const val TAP_TIMEOUT = 750L
    private val easing = PathInterpolator(.22f, .8f, .22f, 1f)
    private val location = IntArray(2)
    private val outline = Outline()
    private val outlineBounds = Rect()
    private val remotePanels = WeakHashMap<View, Unit>()

    private var host: Host? = null

    fun installHost(service: Class<*>, enabled: () -> Boolean) {
        val binding = Host(service.classLoader!!, enabled)
        binding.install(service)
        host = binding
    }
    fun installProvider(loader: ClassLoader, service: Class<*>) = Provider(loader, service).install()

    fun hosted(root: ViewGroup) { host?.serviceRoot(root) }
    fun takesHandoff(root: ViewGroup) = host?.ownsIncoming(root) == true
    fun registerRemotePanel(view: View) { remotePanels[view] = Unit }

    fun installControlCenter(loader: ClassLoader, hooks: MutableList<XC_MethodHook.Unhook>) = protectedCall {
        val controller = loader.loadClass("miui.systemui.devicecenter.DeviceCenterController")
        val wrapper = loader.loadClass("miui.systemui.devicecenter.devices.DeviceInfoWrapper")
        val holder = loader.loadClass("miui.systemui.controlcenter.panel.main.devicecenter.devices.DeviceItemViewHolder")
        val list = loader.loadClass("miui.systemui.controlcenter.panel.main.devicecenter.entry.DeviceCenterEntryRecyclerView")
        val holderFor = list.getMethod("getChildViewHolder", View::class.java)
        val getBinding = holder.getMethod("getBinding")
        val boundCircle = getBinding.returnType.getField("container").also { require(View::class.java.isAssignableFrom(it.type)) }
        val click = controller.declaredMethods.single {
            it.name == "deviceClick" && it.returnType == Void.TYPE && it.parameterTypes.toList().let { types ->
                types.size == 5 && types[0] == wrapper && types[1] == View::class.java &&
                    types[2] == Integer.TYPE && types[3] == Integer.TYPE && types[4].simpleName == "ActivityStarter"
            }
        }
        val model = wrapper.declaredMethods.single {
            it.name == "getDeviceInfo" && it.parameterCount == 0 &&
                android.os.Parcelable::class.java.isAssignableFrom(it.returnType)
        }
        var device: Any? = null
        var source: Rect? = null
        var relay: ResultReceiver? = null
        var session: PanelRelay? = null
        val quickAction = controller.getMethod("isMijiaIotControl", String::class.java)
        val deviceType = wrapper.getMethod("getType")
        var expires = 0L
        val main = Handler(Looper.getMainLooper())
        val expire = Runnable { source = null; device = null; relay = null }
        hooks += XposedBridge.hookMethod(click, object : XC_MethodHook() {
            override fun beforeHookedMethod(p: MethodHookParam) = protectedCall {
                if (SystemUiGlass.config?.enabled != true) return@protectedCall
                val view = p.args[1] as View
                if (SystemUiFusionLayout.circleForClick(view) !== view) {
                    // A row created before the layout hooks attached still has its native holder.
                    val item = view.parent as? View ?: return@protectedCall
                    val recycler = item.parent?.takeIf(list::isInstance) ?: return@protectedCall
                    val live = holderFor.invoke(recycler, item)?.takeIf(holder::isInstance) ?: return@protectedCall
                    if (boundCircle.get(getBinding.invoke(live)) !== view) return@protectedCall
                }
                if (!view.isShown || view.width <= 0 || view.height <= 0) return@protectedCall
                if (quickAction.invoke(p.thisObject, deviceType.invoke(p.args[0])) == true) return@protectedCall
                val page = SystemUiFusionNavigation.anchored(view) ?: return@protectedCall
                session?.restore()
                device = model.invoke(p.args[0])
                val origin = screenBounds(view)
                source = origin
                val current = PanelRelay(page) { session = null }
                session = current
                current.begin()
                // Only parcel the platform ResultReceiver. Its local subclass is unknown
                // to the remote app's Parcelable class loader.
                val parcel = Parcel.obtain()
                relay = try {
                    current.writeToParcel(parcel, 0)
                    parcel.setDataPosition(0)
                    ResultReceiver.CREATOR.createFromParcel(parcel)
                } finally { parcel.recycle() }
                expires = SystemClock.uptimeMillis() + 5000L
                main.removeCallbacks(expire)
                main.postAtTime(expire, expires)
            }
        })
        hooks += XposedBridge.hookMethod(Messenger::class.java.getMethod("send", Message::class.java),
            object : XC_MethodHook() {
                override fun beforeHookedMethod(p: MethodHookParam) = protectedCall {
                    val bounds = source ?: return@protectedCall
                    if (SystemClock.uptimeMillis() > expires) {
                        source = null; device = null; relay = null
                        return@protectedCall
                    }
                    val msg = p.args[0] as Message
                    if (msg.what != CREATE_CARD || msg.replyTo == null || msg.peekData()?.getParcelable("deviceInfo",
                            android.os.Parcelable::class.java) !== device) return@protectedCall
                    msg.data.putParcelable(SOURCE, bounds)
                    relay?.let { msg.data.putParcelable(SOURCE_RELAY, it) }
                    SystemUiFusionNavigation.trace("sent control-center circle ${bounds.width()}x${bounds.height()} at ${bounds.left},${bounds.top}")
                    main.removeCallbacks(expire)
                    expire.run()
                }
            })
    }

    private data class Tap(val page: WeakReference<View>?, val bounds: Rect, val time: Long,
        val relay: ResultReceiver? = null)

    /** SystemUI owns its panel's visibility, including recovery when the remote host exits. */
    private class PanelRelay(private val page: SystemUiFusionNavigation.Anchor, private val released: () -> Unit) : ResultReceiver(Handler(Looper.getMainLooper())),
        View.OnAttachStateChangeListener, ViewTreeObserver.OnWindowFocusChangeListener {
        private val main = Handler(Looper.getMainLooper())
        private val death = IBinder.DeathRecipient { main.post { restore() } }
        private var lifetime: IBinder? = null
        private val timeout = Runnable { restore() }
        private var ended = false
        private var dim: ValueAnimator? = null
        private val original = page.content.map { it.transitionAlpha }
        private var lostFocus = false

        fun begin() {
            page.root.addOnAttachStateChangeListener(this)
            page.root.viewTreeObserver.addOnWindowFocusChangeListener(this)
            main.postDelayed(timeout, 7000)
        }

        override fun onReceiveResult(resultCode: Int, resultData: Bundle?) {
            if (resultCode == 0) { restore(); return }
            if (lifetime != null || ended || !page.root.isAttachedToWindow) return
            val signal = resultData?.getBinder(HOST_LIFETIME) ?: return
            if (runCatching { signal.linkToDeath(death, 0) }.isFailure) return
            lifetime = signal
            main.removeCallbacks(timeout)
            dim = ValueAnimator.ofFloat(1f, 0f).apply {
                duration = 130
                addUpdateListener { a ->
                    val alpha = a.animatedValue as Float
                    page.content.forEachIndexed { i, v -> v.transitionAlpha = original[i] * alpha }
                }
                start()
            }
        }

        fun restore() {
            if (ended) return
            ended = true
            main.removeCallbacks(timeout)
            dim?.let { animation ->
                animation.cancel()
                page.content.forEachIndexed { i, view -> view.transitionAlpha = original[i] }
            }
            page.root.removeOnAttachStateChangeListener(this)
            if (page.root.viewTreeObserver.isAlive) page.root.viewTreeObserver.removeOnWindowFocusChangeListener(this)
            lifetime?.let { runCatching { it.unlinkToDeath(death, 0) } }
            lifetime = null
            released()
        }
        override fun onViewAttachedToWindow(view: View) = Unit
        override fun onViewDetachedFromWindow(view: View) = restore()
        override fun onWindowFocusChanged(focus: Boolean) {
            if (!focus) lostFocus = true else if (lostFocus) restore()
        }
    }

    private class PanelBinding(loader: ClassLoader) {
        val type = loader.loadClass("com.miui.circulate.world.sticker.MainCardView")
        private val current = type.getMethod("getCurrentPanel")
        private val getView = SystemUiMemberContract.unique(current.returnType, "getView", View::class.java)

        fun view(container: View): View? = current.invoke(container)?.let { getView.invoke(it) as? View }
    }

    private class Host(private val loader: ClassLoader, private val enabled: () -> Boolean) {
        private val panels = runCatching { PanelBinding(loader) }.getOrNull()
        private val positionSpring = spring(loader, .9f, .3f)
        private val sizeSpring = spring(loader, .82f, .4f)
        private val closeSpring = spring(loader, .9f, .3f, CLOSE_DURATION)
        private val manager = loader.loadClass("com.milink.cardframelibrary.host.MLCardManagerHost")
        private val managerInstance = manager.declaredFields.single {
            Modifier.isStatic(it.modifiers) && it.type == manager
        }.apply { isAccessible = true }.get(null)
        private val getHostRoot = manager.declaredMethods.single {
            Modifier.isPublic(it.modifiers) && !Modifier.isStatic(it.modifiers) &&
                it.parameterCount == 0 && it.returnType == View::class.java
        }
        // The manager owns the only protected void(Message) override for the card protocol.
        private val receive = manager.declaredMethods.single {
            Modifier.isProtected(it.modifiers) && it.returnType == Void.TYPE &&
                it.parameterTypes.contentEquals(arrayOf(Message::class.java))
        }.apply { isAccessible = true }
        private var tap: Tap? = null
        private var active: Opening? = null
        private var incoming: Tap? = null

        fun install(service: Class<*>) {
            listenForControlCenter(service)
            XposedBridge.hookMethod(receive, object : XC_MethodHook() {
                override fun afterHookedMethod(p: MethodHookParam) = protectedCall {
                    val opening = active ?: return@protectedCall
                    if (p.hasThrowable()) return@protectedCall
                    val msg = p.args[0] as Message
                    val root = opening.root ?: return@protectedCall
                    if (getHostRoot.invoke(managerInstance) !== root) return@protectedCall
                    if (msg.what == UPDATE_REMOTE_VIEW) {
                        opening.remoteId = msg.data.getInt(CARD_ID)
                        val width = msg.data.getInt("remoteViewWidth")
                        val height = msg.data.getInt("remoteViewHeight")
                        opening.remoteSize = if (width > 0 && height > 0) Rect(0, 0, width, height) else null
                        if (!msg.data.getBoolean("isSupportViewReady")) opening.remoteReady(null)
                    }
                    if (msg.what != REMOTE_VIEW_READY || opening.remoteId != msg.data.getInt(CARD_ID)) return@protectedCall
                    opening.remoteReady(msg.data.getParcelable(BOUNDS, Rect::class.java))
                }
            })
            protectedCall {
                // The private dispatcher schedules removal after its native hide duration.
                val hide = manager.declaredMethods.single {
                    Modifier.isPrivate(it.modifiers) && !Modifier.isStatic(it.modifiers) &&
                        it.parameterTypes.contentEquals(arrayOf(Integer.TYPE, java.lang.Long.TYPE, java.lang.Boolean.TYPE))
                }.apply { isAccessible = true }
                XposedBridge.hookMethod(hide, object : XC_MethodHook() {
                    override fun beforeHookedMethod(p: MethodHookParam) = protectedCall {
                        val opening = active?.takeIf { it.fragment == null } ?: return@protectedCall
                        if (opening.root !== getHostRoot.invoke(managerInstance)) return@protectedCall
                        val id = p.args[0] as Int
                        if (id != 0 && opening.remoteId?.let { it != id } == true) return@protectedCall
                        opening.releaseSource()
                        if (p.args[2] == true) return@protectedCall
                        if (opening.collapse()) p.args[1] = maxOf(p.args[1] as Long, CLOSE_DURATION + 32L)
                    }
                })
            }
        }

        private fun listenForControlCenter(service: Class<*>) {
            val loader = service.classLoader!!
            val contract = loader.loadClass("com.milink.cardframelibrary.host.AbsMLCardViewHostService")
            val protocol = checkNotNull(contract.superclass)
            val device = loader.loadClass("com.miui.circulate.device.api.DeviceInfo")
            require(contract.isAssignableFrom(service) && android.app.Service::class.java.isAssignableFrom(protocol))
            val handlers = protocol.declaredMethods.filter {
                Modifier.isAbstract(it.modifiers) && Modifier.isProtected(it.modifiers) && it.returnType == Void.TYPE &&
                    it.parameterTypes.contentEquals(arrayOf(Message::class.java))
            }.map { contract.getDeclaredMethod(it.name, Message::class.java) }
            require(handlers.size == 2)
            val loadingPolicy = contract.declaredMethods.single {
                Modifier.isPublic(it.modifiers) && it.returnType == Boolean::class.javaPrimitiveType &&
                    it.parameterTypes.contentEquals(arrayOf(device))
            }
            val loading = service.getMethod(loadingPolicy.name, device)
            XposedBridge.hookMethod(loading, object : XC_MethodHook() {
                override fun beforeHookedMethod(p: MethodHookParam) {
                    if (incoming != null && Looper.myLooper() == Looper.getMainLooper()) p.result = false
                }
            })
            for (method in handlers) XposedBridge.framework().hook(method).setExceptionMode(XposedInterface.ExceptionMode.PASSTHROUGH)
                .intercept { chain ->
                    val msg = chain.args[0] as Message
                    if (msg.what != CREATE_CARD || msg.replyTo == null || !service.isInstance(chain.thisObject) ||
                        Looper.myLooper() != Looper.getMainLooper()) return@intercept chain.proceed()
                    val source = runCatching {
                        val app = chain.thisObject as android.app.Service
                        val systemUi = app.packageManager.getApplicationInfo("com.android.systemui", 0)
                        if (msg.sendingUid != systemUi.uid) return@runCatching null
                        val data = msg.peekData() ?: return@runCatching null
                        data.classLoader = device.classLoader
                        val rect = data.getParcelable(SOURCE, Rect::class.java) ?: return@runCatching null
                        val relay = data.getParcelable(SOURCE_RELAY, ResultReceiver::class.java) ?: return@runCatching null
                        if (rect.isEmpty || !device.isInstance(data.getParcelable("deviceInfo", android.os.Parcelable::class.java))) return@runCatching null
                        Tap(null, rect, SystemClock.uptimeMillis(), relay)
                    }.getOrNull() ?: return@intercept chain.proceed()
                    val old = incoming
                    incoming = source
                    try { chain.proceed() } finally { incoming = old }
                }
            val wm = loader.loadClass("android.view.WindowManagerImpl")
            XposedBridge.hookMethod(wm.getMethod("addView", View::class.java, ViewGroup.LayoutParams::class.java),
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(p: MethodHookParam) {
                        if (incoming == null || Looper.myLooper() != Looper.getMainLooper()) return
                        val attrs = p.args[1] as? WindowManager.LayoutParams ?: return
                        if (attrs.title != WINDOW || resource(p.args[0] as View) != "ml_key_event_layout") return
                        attrs.windowAnimations = 0
                        attrs.flags = attrs.flags and (WindowManager.LayoutParams.FLAG_DIM_BEHIND or
                            WindowManager.LayoutParams.FLAG_BLUR_BEHIND).inv()
                    }
                })
        }

        fun ownsIncoming(root: ViewGroup) = incoming != null && resource(root) == "ml_key_event_layout" &&
            (root.layoutParams as? WindowManager.LayoutParams)?.title == WINDOW

        fun serviceRoot(root: ViewGroup) = protectedCall {
            val source = incoming ?: return@protectedCall
            active?.finish()
            val opening = Opening(null, source)
            active = opening
            opening.attach(root)
            opening.watchLocalRoot()
        }

        private inner class Opening(val fragment: Any?, private val source: Tap) : View.OnAttachStateChangeListener {
            var root: ViewGroup? = null
                private set
            var remoteId: Int? = null
            var remoteSize: Rect? = null
            private var observer: ViewTreeObserver.OnPreDrawListener? = null
            private var target: View? = null
            private var animator: ValueAnimator? = null
            private var initialAlpha: Float? = null
            private var plate: OpeningPlate? = null
            private var endpoints: Pair<RectF, RectF>? = null
            private var targetRadius: Float = 0f
            private var directAlpha = 1f
            private var directProgress = 0f
            private var localPanel: WeakReference<View>? = null
            private var originalOutline: ViewOutlineProvider? = null
            private var originalClip = false
            private var shapeFraction = 0f
            private val shapePath = Path()
            private val clipFrame = RectF()
            private val morphOutline = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    val (from, end) = endpoints ?: return
                    val initialScale = maxOf(from.width() / end.width(), from.height() / end.height())
                    val insetX = (end.width() - from.width() / initialScale) * .5f * (1f - shapeFraction)
                    val insetY = (end.height() - from.height() / initialScale) * .5f * (1f - shapeFraction)
                    clipFrame.set(end)
                    clipFrame.inset(insetX, insetY)
                    val initialRadius = minOf(from.width(), from.height()) * .5f / initialScale
                    val radius = initialRadius + (targetRadius - initialRadius) * shapeFraction
                    shapePath.rewind()
                    shapePath.addRoundRect(clipFrame, radius, radius, Path.Direction.CW)
                    outline.setPath(shapePath)
                }
            }
            private var closing = false
            private var pageAlpha: Float? = null
            private var started = false
            private var releasedSource = false
            fun releaseSource() {
                if (releasedSource) return
                releasedSource = true
                protectedCall { source.relay?.send(0, null) }
            }
            private val readyTimeout = Runnable {
                if (active === this && !started) {
                    SystemUiFusionNavigation.trace("detail content did not report its bounds")
                    finish()
                }
            }
            private var localProbe: ViewTreeObserver.OnGlobalLayoutListener? = null

            fun attach(view: ViewGroup) {
                root = view
                if (fragment == null) {
                    directAlpha = view.alpha
                    view.alpha = 0f
                    SystemUiFusionNavigation.trace("accepted shared detail window")
                }
                view.addOnAttachStateChangeListener(this)
                view.postDelayed(readyTimeout, 5500L)
            }

            fun watchLocalRoot() {
                val host = root ?: return
                val listener = ViewTreeObserver.OnGlobalLayoutListener {
                    if (!started && target == null) {
                        val children = (0 until host.childCount).map(host::getChildAt)
                        val content = if (remoteId == null) children.singleOrNull {
                            it is ViewGroup && it !is android.widget.inline.InlineContentView && it.isShown &&
                                it.width > 0 && it.height > 0
                        } else null
                        protectedCall {
                            val wrapper = content as? ViewGroup ?: return@protectedCall
                            val panel = nativePanel(wrapper) ?: wrapper.takeIf(::roundSurface) ?: findPanel(wrapper)
                                ?: wrapper.takeIf { it.width < host.width && it.height < host.height }
                            localPanel = panel?.let(::WeakReference)
                            if (panel != null) launch(wrapper, boundsIn(wrapper, panel))
                        }
                    }
                }
                localProbe = listener
                host.viewTreeObserver.addOnGlobalLayoutListener(listener)
            }

            // Host service supplies MainCardView itself or a wrapper around it. Its panel
            // interface reports the same content view for every local device type.
            private fun nativePanel(wrapper: ViewGroup): View? {
                val binding = panels ?: return null
                val candidates = ArrayDeque<View>()
                candidates.add(wrapper)
                var count = 0
                while (candidates.isNotEmpty() && count++ < 64) {
                    val node = candidates.removeFirst()
                    if (binding.type.isInstance(node)) {
                        val panel = binding.view(node)
                        return panel?.takeIf { it.width > 0 && it.height > 0 && descendantOf(it, wrapper) }
                    }
                    if (node is ViewGroup) for (i in 0 until minOf(node.childCount, 64 - candidates.size))
                        candidates.add(node.getChildAt(i))
                }
                return null
            }

            private fun clearLocalProbe() {
                localProbe?.let { root?.viewTreeObserver?.takeIf(ViewTreeObserver::isAlive)?.removeOnGlobalLayoutListener(it) }
                localProbe = null
            }

            fun remoteReady(published: Rect?) {
                val host = root ?: return
                val surface = findRemoteSurface(host) ?: return
                // Some providers publish the panel as a card-sized SurfacePackage directly.
                // Treating a fullscreen input surface as the card would use the wrong pivot.
                val bounds = published?.takeUnless { it.isEmpty } ?: remoteSize?.takeIf {
                    it.width() <= host.width && it.height() < host.height
                }
                if (bounds != null) watch(surface, bounds)
                else if (fragment == null) finish()
            }

            fun watch(view: View, remoteBounds: Rect?, panel: View? = null) {
                val host = root ?: return
                if (started) {
                    // Native loading content can be swapped for the remote surface during the same card.
                    if (!closing && remoteBounds != null && fragment != null) {
                        host.getLocationOnScreen(location)
                        val x = location[0]; val y = location[1]
                        view.getLocationOnScreen(location)
                        val destination = RectF(remoteBounds).apply {
                            offset((location[0] - x).toFloat(), (location[1] - y).toFloat())
                        }
                        endpoints = endpoints?.first?.let { it to destination }
                        target = view
                    }
                    return
                }
                if (target != null) return
                clearLocalProbe()
                target = view
                if (remoteBounds != null && view.isLaidOut && !view.isLayoutRequested && view.isShown &&
                    !remoteBounds.isEmpty && remoteBounds.left >= 0 && remoteBounds.top >= 0 &&
                    remoteBounds.right <= view.width && remoteBounds.bottom <= view.height) {
                    launch(view, remoteBounds)
                    return
                }
                val listener = ViewTreeObserver.OnPreDrawListener {
                    if (view.isShown && view.width > 0 && view.height > 0 &&
                        (panel == null || panel.isShown && panel.width > 0 && panel.height > 0)) {
                        clearObserver()
                        val local = remoteBounds ?: boundsIn(view as ViewGroup, checkNotNull(panel))
                        if (local.width() > 0 && local.height() > 0 &&
                            local.left >= 0 && local.top >= 0 && local.right <= view.width && local.bottom <= view.height) {
                            protectedCall { launch(view, local) }
                        } else finish()
                    }
                    true
                }
                observer = listener
                view.viewTreeObserver.addOnPreDrawListener(listener)
                view.invalidate()
            }

            private fun launch(view: View, local: Rect) {
                try {
                    startTransition(view, local)
                } catch (failure: Exception) {
                    finish()
                    SystemUiGlass.diagnostic("fusion detail transition: " + failure.javaClass.simpleName)
                }
            }

            private fun startTransition(view: View, local: Rect) {
                val page = source.page?.get()
                if (source.page != null && page == null) { finish(); return }
                val host = root ?: return
                clearLocalProbe()
                host.removeCallbacks(readyTimeout)
                started = true
                target = view
                val start = RectF(source.bounds)
                host.getLocationOnScreen(location)
                val hostX = location[0]; val hostY = location[1]
                start.offset(-hostX.toFloat(), -hostY.toFloat())
                view.getLocationOnScreen(location)
                val end = RectF(local).apply { offset((location[0] - hostX).toFloat(), (location[1] - hostY).toFloat()) }
                val endRadius = (localPanel?.get() ?: (if (view is ViewGroup) findPanel(view) else null))
                    ?.let(::radius) ?: (minOf(end.width(), end.height()) * .1f)
                endpoints = start to end
                targetRadius = endRadius
                if (fragment == null) {
                    // Move the single ancestor of the live panel, its SurfaceView and video.
                    // Their native content is drawn exactly once in the same coordinate space.
                    host.pivotX = end.centerX()
                    host.pivotY = end.centerY()
                    originalClip = host.clipToOutline
                    originalOutline = host.outlineProvider
                    host.outlineProvider = morphOutline
                    host.clipToOutline = true
                    renderDirect(0f)
                    source.relay?.send(1, Bundle().apply { putBinder(HOST_LIFETIME, Binder()) })
                    if (ValueAnimator.areAnimatorsEnabled()) animateDirect(true) else {
                        directProgress = 1f
                        renderDirect(1f)
                        host.outlineProvider = originalOutline
                        host.clipToOutline = originalClip
                    }
                    SystemUiFusionNavigation.trace("live detail expand ${start.toShortString()} to ${end.toShortString()}")
                    return
                }
                val proxy = OpeningPlate(start, end, endRadius, positionSpring, sizeSpring)
                plate = proxy
                proxy.setBounds(0, 0, host.width, host.height)
                host.overlay.add(proxy)
                val contentAlpha = view.alpha
                initialAlpha = contentAlpha
                view.alpha = 0f
                pageAlpha = page?.alpha
                protectedCall { source.relay?.send(1, Bundle().apply { putBinder(HOST_LIFETIME, Binder()) }) }
                val route = if (source.page == null) "control center" else "device center"
                val layer = if (view is SurfaceView) "remote surface" else "local card"
                SystemUiGlass.diagnostic("fusion motion started: $route, $layer")
                val initialAlpha = pageAlpha ?: 1f
                val effect = ValueAnimator.ofFloat(0f, 1f).apply {
                    duration = OPEN_DURATION
                    interpolator = LinearInterpolator()
                    addUpdateListener {
                        val progress = it.animatedValue as Float
                        val content = ((progress - .60f) / .4f).coerceIn(0f, 1f)
                        // Only the independent contour moves. The remote surface stays at native
                        // coordinates so its backdrop and video buffers are never stretched.
                        proxy.update(progress, 1f - content)
                        view.alpha = contentAlpha * content
                        if (page != null) page.alpha = initialAlpha * (1f - (progress * 3f).coerceAtMost(1f))
                    }
                    addListener(object : AnimatorListenerAdapter() {
                        override fun onAnimationEnd(animation: Animator) {
                            view.alpha = contentAlpha
                            this@Opening.initialAlpha = null
                            host.overlay.remove(proxy)
                            plate = null
                            animator = null
                        }
                    })
                }
                animator = effect
                effect.start()
            }

            private fun renderDirect(progress: Float) {
                val host = root ?: return
                val (from, to) = endpoints ?: return
                val move = positionSpring.getInterpolation(progress)
                val size = sizeSpring.getInterpolation(progress)
                // The destination center is also the transform pivot, in root-local coordinates.
                host.translationX = (from.centerX() - to.centerX()) * (1f - move)
                host.translationY = (from.centerY() - to.centerY()) * (1f - move)
                host.scaleX = 1f + (maxOf(from.width() / to.width(), from.height() / to.height()) - 1f) * (1f - size)
                host.scaleY = host.scaleX
                host.alpha = directAlpha * (progress * 4f).coerceIn(0f, 1f)
                shapeFraction = size.coerceIn(0f, 1f)
                host.invalidateOutline()
            }

            private fun animateDirect(opening: Boolean) {
                val start = directProgress
                val finish = if (opening) 1f else 0f
                // Reversing an interrupted spring must start from the actual displayed pose.
                val host = root ?: return
                val oldX = host.translationX; val oldY = host.translationY
                val oldSx = host.scaleX; val oldAlpha = host.alpha
                val oldFraction = shapeFraction
                val (from, to) = endpoints ?: return
                animator?.cancel()
                animator = ValueAnimator.ofFloat(0f, 1f).apply {
                    duration = if (opening) OPEN_DURATION else CLOSE_DURATION
                    interpolator = LinearInterpolator()
                    addUpdateListener {
                        val t = it.animatedValue as Float
                        directProgress = start + (finish - start) * t
                        if (opening) renderDirect(directProgress)
                        else {
                            val f = closeSpring.getInterpolation(t)
                            host.translationX = oldX + (from.centerX() - to.centerX() - oldX) * f
                            host.translationY = oldY + (from.centerY() - to.centerY() - oldY) * f
                            host.scaleX = oldSx + (maxOf(from.width() / to.width(), from.height() / to.height()) - oldSx) * f
                            host.scaleY = host.scaleX
                            host.alpha = oldAlpha * ((1f - t) * 4f).coerceIn(0f, 1f)
                            shapeFraction = (oldFraction * (1f - f)).coerceIn(0f, 1f)
                            host.invalidateOutline()
                        }
                    }
                    if (opening) addListener(object : AnimatorListenerAdapter() {
                        override fun onAnimationEnd(animation: Animator) {
                            if (!closing && host.outlineProvider === morphOutline) {
                                host.outlineProvider = originalOutline
                                host.clipToOutline = originalClip
                            }
                        }
                    })
                    start()
                }
            }

            fun collapse(): Boolean {
                if (closing) return true
                val host = root ?: return false
                val view = target ?: return false
                val (start, destination) = endpoints ?: return false
                if (!view.isShown) return false
                closing = true
                if (fragment == null) {
                    if (!ValueAnimator.areAnimatorsEnabled()) return false
                    // Content may have resized while open. Read its current local bounds
                    // only at the gesture boundary while the root is at rest.
                    if (directProgress == 1f) localPanel?.get()?.takeIf { descendantOf(it, host) }?.let {
                        val latest = RectF(boundsIn(host, it))
                        if (!latest.isEmpty) {
                            endpoints = start to latest
                            host.pivotX = latest.centerX()
                            host.pivotY = latest.centerY()
                        }
                    }
                    host.outlineProvider = morphOutline
                    host.clipToOutline = true
                    SystemUiFusionNavigation.trace("live detail returning to its source")
                    animateDirect(false)
                    return true
                }
                animator?.cancel()
                val proxy = OpeningPlate(destination, start, minOf(start.width(), start.height()) * .5f,
                    closeSpring, closeSpring, targetRadius)
                proxy.update(0f, 0f)
                plate = proxy
                proxy.setBounds(0, 0, host.width, host.height)
                host.overlay.add(proxy)
                val original = view.alpha
                initialAlpha = original
                animator = ValueAnimator.ofFloat(0f, 1f).apply {
                    duration = CLOSE_DURATION
                    interpolator = LinearInterpolator()
                    addUpdateListener {
                        val progress = it.animatedValue as Float
                        val reveal = (progress * 5f).coerceAtMost(1f)
                        proxy.update(progress, reveal)
                        view.alpha = original * (1f - reveal)
                    }
                    start()
                }
                return true
            }

            private fun clearObserver() {
                observer?.let { target?.viewTreeObserver?.takeIf(ViewTreeObserver::isAlive)?.removeOnPreDrawListener(it) }
                observer = null
            }

            fun finish() {
                if (active !== this) return
                active = null
                clearLocalProbe()
                clearObserver()
                root?.removeCallbacks(readyTimeout)
                root?.removeOnAttachStateChangeListener(this)
                animator?.cancel()
                if (fragment == null) root?.let {
                    if (it.outlineProvider === morphOutline) {
                        it.outlineProvider = originalOutline
                        it.clipToOutline = originalClip
                    }
                    it.translationX = 0f
                    it.translationY = 0f
                    it.scaleX = 1f
                    it.scaleY = 1f
                    it.alpha = directAlpha
                    it.resetPivot()
                }
                val alpha = initialAlpha
                val content = target
                if (alpha != null && content != null) {
                    if (closing) Choreographer.getInstance().postFrameCallback {
                        if (active?.target !== content) content.alpha = alpha
                    } else content.alpha = alpha
                }
                plate?.let { root?.overlay?.remove(it) }
                pageAlpha?.let { alpha -> source.page?.get()?.alpha = alpha }
                releaseSource()
                target = null
                root = null
            }

            override fun onViewAttachedToWindow(view: View) = Unit
            override fun onViewDetachedFromWindow(view: View) = finish()
        }
    }

    private class OpeningPlate(private val from: RectF, private val to: RectF, private val endRadius: Float,
        private val position: TimeInterpolator, private val size: TimeInterpolator,
        private val startRadius: Float = minOf(from.width(), from.height()) * .5f) : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val frame = RectF(from)
        private var corner = startRadius
        private var alpha = 255

        fun update(progress: Float, opacity: Float) {
            val travel = position.getInterpolation(progress).coerceIn(0f, 1f)
            val growth = size.getInterpolation(progress).coerceIn(0f, 1f)
            val width = from.width() + (to.width() - from.width()) * growth
            val height = from.height() + (to.height() - from.height()) * growth
            val left = from.centerX() + (to.centerX() - from.centerX()) * travel - width * .5f
            val top = from.centerY() + (to.centerY() - from.centerY()) * travel - height * .5f
            frame.set(left, top, left + width, top + height)
            corner = startRadius + (endRadius - startRadius) * growth
            setAlpha((255 * opacity).roundToInt())
        }

        override fun draw(canvas: Canvas) {
            if (alpha == 0) return
            val radius = corner.coerceAtMost(minOf(frame.width(), frame.height()) * .5f)
            val contour = SystemUiGlassCurve.contour(frame.width(), frame.height(), radius, slider = true)
            val save = canvas.save()
            try {
                canvas.translate(frame.left, frame.top)
                paint.style = Paint.Style.FILL
                paint.color = 0x66ffffff
                paint.alpha = 102 * alpha / 255
                canvas.drawPath(contour, paint)
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 1f
                paint.color = 0x55ffffff
                paint.alpha = 85 * alpha / 255
                canvas.drawPath(contour, paint)
            } finally {
                canvas.restoreToCount(save)
            }
        }

        override fun setAlpha(alpha: Int) { this.alpha = alpha; invalidateSelf() }
        override fun setColorFilter(colorFilter: ColorFilter?) = Unit
        @Deprecated("Drawable opacity") override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    private class Provider(loader: ClassLoader, private val service: Class<*>) {
        private val publisher = loader.loadClass("com.milink.cardframelibrary.provider.AbsMLCardViewProviderService")
        private var cardId = 0
        private var cardRoot: WeakReference<View>? = null
        private var publishing: Rect? = null

        fun install() {
            require(publisher.isAssignableFrom(service))
            val ready = SystemUiMemberContract.unique(service, "checkViewReady", Void.TYPE, View::class.java, Integer.TYPE)
            XposedBridge.hookMethod(ready, object : XC_MethodHook() {
                override fun beforeHookedMethod(p: MethodHookParam) {
                    cardRoot = WeakReference(p.args[0] as View)
                    cardId = p.args[1] as Int
                }
            })
            XposedBridge.hookMethod(SystemUiMemberContract.unique(publisher, "viewReady", Void.TYPE, Integer.TYPE),
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(p: MethodHookParam) = protectedCall {
                        if (!service.isInstance(p.thisObject) || p.args[0] != cardId ||
                            Looper.myLooper() != Looper.getMainLooper()) return@protectedCall
                        val root = cardRoot?.get() ?: return@protectedCall
                        val registered = remotePanels.keys.singleOrNull { descendantOf(it, root) && it.isShown }
                        publishing = (registered ?: findPanel(root))?.let { panel ->
                            root.getLocationInWindow(location)
                            val rootX = location[0]; val rootY = location[1]
                            panel.getLocationInWindow(location)
                            val x = location[0] - rootX; val y = location[1] - rootY
                            Rect(x, y, x + panel.width, y + panel.height)
                        }
                    }
                    override fun afterHookedMethod(p: MethodHookParam) { publishing = null }
                })
            XposedBridge.hookMethod(Messenger::class.java.getMethod("send", Message::class.java), object : XC_MethodHook() {
                override fun beforeHookedMethod(p: MethodHookParam) {
                    val bounds = publishing ?: return
                    if (Looper.myLooper() != Looper.getMainLooper()) return
                    val msg = p.args[0] as Message
                    if (msg.what == REMOTE_VIEW_READY && msg.data.getInt(CARD_ID) == cardId)
                        msg.data.putParcelable(BOUNDS, bounds)
                }
            })
        }
    }

    private fun findActivity(view: View): Activity? {
        var context = view.context
        repeat(12) {
            if (context is Activity) return context
            val next = (context as? ContextWrapper)?.baseContext ?: return null
            if (next === context) return null
            context = next
        }
        return null
    }

    private fun hitCard(view: View, x: Int, y: Int, pageWidth: Int, depth: Int = 0): Rect? {
        if (depth > 12 || !view.isShown || view.width <= 0 || view.height <= 0) return null
        view.getLocationOnScreen(location)
        val left = location[0]; val top = location[1]
        if (x < left || x >= left + view.width || y < top || y >= top + view.height) return null
        if (depth > 0 && view.width < pageWidth * .9f && view.width >= view.height * .65f && roundSurface(view))
            return Rect(left, top, left + view.width, top + view.height)
        if (view is ViewGroup) for (i in view.childCount - 1 downTo 0) {
            hitCard(view.getChildAt(i), x, y, pageWidth, depth + 1)?.let { return it }
        }
        return null
    }

    private fun findPanel(root: View): View? {
        val candidates = ArrayList<View>(2)
        var visited = 0
        fun search(view: View, depth: Int) {
            if (++visited > 128 || depth > 6 || !view.isShown || view.width < root.width / 2 || view.height <= 0) return
            if (view is ViewGroup && view !== root && roundSurface(view)) {
                candidates.add(view)
                return
            }
            if (view is ViewGroup) for (i in 0 until view.childCount) search(view.getChildAt(i), depth + 1)
        }
        search(root, 0)
        val largest = candidates.maxByOrNull { it.width.toLong() * it.height } ?: return null
        return largest.takeIf { target -> candidates.none {
            it !== target && abs(target.width.toLong() * target.height - it.width.toLong() * it.height) <
                target.width.toLong() * target.height / 10
        } }
    }

    private fun roundSurface(view: View): Boolean {
        outline.setEmpty()
        view.outlineProvider?.getOutline(view, outline)
        if (outline.getRect(outlineBounds)) return outline.radius > 0f && !outlineBounds.isEmpty
        if (!outline.isEmpty) return true
        return (view.background?.current as? android.graphics.drawable.GradientDrawable)?.cornerRadius?.let { it > 0 } == true
    }

    private fun radius(view: View): Float? {
        outline.setEmpty()
        view.outlineProvider?.getOutline(view, outline)
        return outline.radius.takeIf { it.isFinite() && it > 0f }
    }

    private fun descendantOf(view: View, root: View): Boolean {
        var current: View? = view
        repeat(20) {
            if (current === root) return true
            current = current?.parent as? View ?: return false
        }
        return false
    }

    private fun screenBounds(view: View): Rect {
        val matrix = Matrix().also(view::transformMatrixToGlobal)
        val bounds = RectF(0f, 0f, view.width.toFloat(), view.height.toFloat())
        matrix.mapRect(bounds)
        view.getLocationOnScreen(location)
        return Rect(location[0], location[1], location[0] + bounds.width().roundToInt(),
            location[1] + bounds.height().roundToInt())
    }

    private fun boundsIn(container: ViewGroup, panel: View): Rect =
        Rect(0, 0, panel.width, panel.height).also {
            if (panel !== container) container.offsetDescendantRectToMyCoords(panel, it)
        }

    private fun findRemoteSurface(root: ViewGroup): SurfaceView? {
        val inline = (0 until root.childCount).map(root::getChildAt)
            .filterIsInstance<android.widget.inline.InlineContentView>().singleOrNull() ?: return null
        return (0 until inline.childCount).map(inline::getChildAt).filterIsInstance<SurfaceView>().singleOrNull()
    }

    private fun resource(view: View): String? =
        if (view.id == View.NO_ID) null else runCatching { view.resources.getResourceEntryName(view.id) }.getOrNull()

    // Bluetooth/WLAN DetailPanelAnimator uses separate Folme springs for position and size.
    private fun spring(loader: ClassLoader, damping: Float, response: Float, duration: Long = OPEN_DURATION): TimeInterpolator = runCatching {
        val type = loader.loadClass("miuix.animation.utils.EaseManager\$SpringInterpolator")
        val value = type.getConstructor().newInstance() as TimeInterpolator
        type.getMethod("setDamping", Float::class.javaPrimitiveType).invoke(value, damping)
        type.getMethod("setResponse", Float::class.javaPrimitiveType).invoke(value, response)
        type.getMethod("setDuration", Long::class.javaPrimitiveType).invoke(value, duration)
        val end = value.getInterpolation(1f)
        require(end.isFinite() && end > .9f)
        TimeInterpolator { value.getInterpolation(it) / end }
    }.getOrDefault(easing)

    private inline fun protectedCall(block: () -> Unit) {
        runCatching(block).onFailure { SystemUiGlass.diagnostic("fusion card motion: ${it.javaClass.simpleName}") }
    }
}
