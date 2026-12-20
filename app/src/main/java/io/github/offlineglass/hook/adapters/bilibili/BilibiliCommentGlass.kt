package io.github.offlineglass.hook.adapters.bilibili


import android.animation.ValueAnimator
import android.app.Activity
import android.graphics.*
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import io.github.offlineglass.hook.compat.XposedHelpers
import io.github.offlineglass.hook.HookConfigReader
import io.github.offlineglass.hook.glassHostBottomMarginPx
import io.github.offlineglass.hook.symmetricGlassSideMarginPx
import io.github.offlineglass.hook.setBottomBarSquircle
import io.github.offlineglass.rendering.KYANT_LENS_SHADER
import io.github.offlineglass.rendering.NativeBackdropBlur
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.util.WeakHashMap
import kotlin.math.min
import kotlin.math.max
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.roundToInt

/** A bridge into the host's Compose ABI; native text, semantics and clicks stay in Compose. */
internal object BilibiliCommentGlass {
    // A live composition and its overlay keep the owner alive. A strong value
    // here would retain the decor (and therefore the weak key) after page exit.
    private val owners = WeakHashMap<View, WeakReference<Owner>>()
    private fun ownerFor(view: View, api: Bridge): Owner = owners[view]?.get()
        ?: Owner(view, api).also { owners[view] = WeakReference(it) }
    private val composing = ThreadLocal<Owner?>()
    private var bridge: Bridge? = null
    private var sceneBaseColor = 0xFF17181A.toInt()

    fun available(): Boolean = bridge != null
    fun isRegisteredView(view: View): Boolean = owners[view]?.get() != null

    fun pageColor(packed: Long) { sceneBaseColor = (packed ushr 32).toInt() or Color.BLACK }

    fun foregroundColor(): Long? {
        val view = composing.get()?.view?.get() ?: return null
        val dark = view.resources.configuration.uiMode and 0x30 == 0x20
        return (if (dark) Color.WHITE else Color.BLACK).toLong() shl 32
    }

    fun viewport(view: View, modifier: Any, listKey: Any? = null): Any {
        val api = bridge ?: return modifier
        val owner = ownerFor(view, api)
        return owner.decorateScene(modifier, listKey)
    }

    fun replyViewport(view: View, modifier: Any, extent: Int,
        wrapHeight: Method, requiredHeight: Method, top: Any, listKey: Any? = null): Any {
        val api = bridge ?: return modifier
        val owner = ownerFor(view, api)
        return owner.decorateScene(modifier, listKey)
    }

    fun viewportHeight(view: View, container: View): Int {
        val api = bridge ?: return container.height
        return ownerFor(view, api).viewportHeight(container)
    }

    fun begin(args: Array<Any?>): Boolean {
        val api = bridge ?: return false
        return runCatching {
            val view = api.view(args[8]) ?: return false
            if (api.international && (!view.isAttachedToWindow || view.rootView !is ViewGroup)) return false
            val owner = ownerFor(view, api)
            val density = view.resources.displayMetrics.density
            val side = symmetricGlassSideMarginPx(view, density) / density
            val bottom = glassHostBottomMarginPx(view) / density
            val original = args[4] ?: api.empty()
            // Keep the native click targets above a zero-height layout slot.
            // Its sibling list can fill the released space behind both lenses.
            args[4] = api.pad(api.floatInput(original), side, 0f, side, bottom)
            args[9] = (args[9] as Int) and 24576.inv()
            composing.set(owner)
            true
        }.onFailure { XposedBridge.log("[LiquidTab/BilibiliCommentGlass] composition: $it") }.getOrDefault(false)
    }

    fun end() = composing.remove()

    fun installInternational(loader: ClassLoader, abi: HostAbi) {
        bridge = Bridge(loader, abi)
    }

    fun install(loader: ClassLoader) {
        runCatching {
            val api = Bridge(loader)
            bridge = api
            val binding = BilibiliCommentBinding.current ?: error("Comment call graph unavailable")
            XposedBridge.hookMethod(binding.capsule, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val owner = composing.get() ?: return
                    if (param.args.size != 3 || (param.args[0] as? Number)?.toFloat() != 16f || param.result == null) return
                    runCatching {
                        // The space belongs to the weighted native box, so hit regions remain separate.
                        val inset = api.pad(requireNotNull(param.result), 0f, 0f, 8f, 0f)
                        param.result = owner.text.decorate(inset)
                    }.onFailure { XposedBridge.log("[LiquidTab/BilibiliCommentGlass] text: $it") }
                }
            })
            XposedBridge.hookMethod(binding.emoji, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val owner = composing.get() ?: return
                    if (param.args.size != 4 || param.args[0] != 44f || param.result == null ||
                        !api.modifier.isInstance(param.result)) return
                    param.result = owner.emoji.decorate(param.result)
                }
            })
            val padding = XposedHelpers.findClass("androidx.compose.foundation.layout.PaddingKt", loader)
            val rowPadding = padding.declaredMethods.single {
                it.name.startsWith("padding-") && it.name.endsWith("\$default") &&
                    it.parameterTypes.contentEquals(arrayOf(api.modifier, Float::class.javaPrimitiveType,
                        Float::class.javaPrimitiveType, Float::class.javaPrimitiveType, Float::class.javaPrimitiveType,
                        Int::class.javaPrimitiveType, Any::class.java))
            }
            XposedBridge.hookAllMethods(padding, rowPadding.name, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (composing.get() == null || param.args.size != 7 || param.args[1] != 12f || param.args[5] != 10) return
                    // Shared outer margins replace the host's asymmetric 12/0 dp row padding.
                    param.args[1] = 0f
                    param.args[3] = 0f
                }
            })
            val size = XposedHelpers.findClass("androidx.compose.foundation.layout.SizeKt", loader)
            val minHeight = size.declaredMethods.single {
                it.name.startsWith("heightIn-") && it.name.endsWith("\$default") && it.parameterTypes.size == 5
            }
            XposedBridge.hookAllMethods(size, minHeight.name, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (composing.get() != null && param.args.size == 5 && param.args[1] == 30f) param.args[1] = 44f
                }
            })
            // Native click availability is preserved, but the foreground must remain fully
            // white/black and the glass must not expose sharp text from beneath an alpha layer.
            XposedBridge.hookAllMethods(XposedHelpers.findClass("androidx.compose.ui.draw.AlphaKt", loader), "alpha", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (composing.get() != null && param.args.size == 2) param.result = param.args[0]
                }
            })
            // Our continuous glass path owns clipping; native 16 dp clipping would cut off the
            // enlargement animation and reintroduce a different corner curve on the text box.
            XposedBridge.hookAllMethods(XposedHelpers.findClass("androidx.compose.ui.draw.ClipKt", loader), "clip", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (composing.get() != null && param.args.size == 2) param.result = param.args[0]
                }
            })
            XposedBridge.hookAllMethods(Activity::class.java, "dispatchTouchEvent", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val activity = param.thisObject as? Activity ?: return
                    if (activity.javaClass.name != "com.bilibili.ship.theseus.detail.UnitedBizDetailsActivity" &&
                        activity.javaClass.name != "com.bilibili.ship.theseus.playlist.UnitedPlaylistActivity") return
                    val event = param.args.firstOrNull() as? MotionEvent ?: return
                    touchActivity(activity, event)
                }
            })
        }.onFailure {
            bridge = null
            XposedBridge.log("[LiquidTab/BilibiliCommentGlass] unsupported ABI: $it")
            val error = it.stackTraceToString()
            XposedBridge.hookAllMethods(Activity::class.java, "onPostResume", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    (param.thisObject as? Activity)?.getExternalFilesDir(null)
                        ?.resolve("liquidtab-comment-glass-error.txt")?.writeText(error)
                }
            })
        }
    }

    internal fun decorateInternational(modifier: Any, circular: Boolean): Any? {
        val owner = composing.get() ?: return null
        val spaced = if (circular) modifier else owner.api.pad(modifier, 0f, 0f, 8f, 0f)
        return (if (circular) owner.emoji else owner.text).decorate(spaced)
    }
    internal fun touchActivity(activity: Activity, event: MotionEvent) {
        if (owners.isEmpty()) return
        val root = activity.window.decorView
        for (reference in owners.values) {
            val owner = reference.get() ?: continue
            if (owner.view.get()?.rootView === root) owner.touch(event)
        }
    }
    internal interface HostAbi {
        val modifier: Class<*>
        val empty: Any
        fun view(composer: Any?): View?
        fun pad(base: Any, start: Float, top: Float, end: Float, bottom: Float): Any
        fun floatInput(base: Any): Any
        fun decorate(base: Any, draw: (Any) -> Unit, position: (Any) -> Unit): Any
        fun updateBounds(coordinates: Any, view: View, bounds: RectF)
        fun newState(): Any
        fun drawContent(scope: Any)
        fun context(scope: Any): Any
        fun size(context: Any): Long
        fun canvas(context: Any): Any
        fun setCanvas(context: Any, canvas: Any)
        fun unwrapCanvas(canvas: Any): Canvas
        fun wrapCanvas(canvas: Canvas): Any
    }

    private class Bridge(loader: ClassLoader, private val intl: HostAbi? = null) {
        val international get() = intl != null
        val modifier = intl?.modifier ?: loader.loadClass("androidx.compose.ui.Modifier")
        private val function by lazy { loader.loadClass("kotlin.jvm.functions.Function1") }
        private val unit by lazy { loader.loadClass("kotlin.Unit").getField("INSTANCE").get(null) }
        private val localView by lazy {
            loader.loadClass("androidx.compose.ui.platform.AndroidCompositionLocals_androidKt")
                .getDeclaredMethod("getLocalView").invoke(null)
        }
        private val padding by lazy {
            loader.loadClass("androidx.compose.foundation.layout.PaddingKt").declaredMethods.single {
                it.name.startsWith("padding-") && it.parameterTypes.contentEquals(arrayOf(modifier,
                    Float::class.javaPrimitiveType, Float::class.javaPrimitiveType,
                    Float::class.javaPrimitiveType, Float::class.javaPrimitiveType))
            }
        }
        private val draw by lazy {
            loader.loadClass("androidx.compose.ui.draw.DrawModifierKt").getDeclaredMethod("drawWithContent", modifier, function)
        }
        private val position by lazy {
            loader.loadClass("androidx.compose.ui.layout.OnGloballyPositionedModifierKt")
                .getDeclaredMethod("onGloballyPositioned", modifier, function)
        }
        private val canvas by lazy {
            loader.loadClass("androidx.compose.ui.graphics.AndroidCanvas_androidKt").declaredMethods.single {
                it.name == "getNativeCanvas" && it.parameterTypes.size == 1
            }
        }
        private val composeCanvas by lazy {
            loader.loadClass("androidx.compose.ui.graphics.AndroidCanvas_androidKt").getDeclaredMethod("Canvas", Canvas::class.java)
        }
        private val state by lazy {
            loader.loadClass("androidx.compose.runtime.SnapshotStateKt").methods.single {
                it.name == "mutableStateOf\$default" && it.parameterTypes.size == 4
            }
        }
        private val floatingInputModifier: Any by lazy {
            val size = loader.loadClass("androidx.compose.foundation.layout.SizeKt")
            val vertical = loader.loadClass("androidx.compose.ui.Alignment\$Vertical")
            val required = size.declaredMethods.single {
                it.name.startsWith("requiredHeight-") && it.returnType == modifier &&
                    it.parameterTypes.contentEquals(arrayOf(modifier, Float::class.javaPrimitiveType))
            }
            val wrap = size.declaredMethods.single {
                it.name == "wrapContentHeight" && it.returnType == modifier &&
                    it.parameterTypes.contentEquals(arrayOf(modifier, vertical, Boolean::class.javaPrimitiveType))
            }
            val alignment = loader.loadClass("androidx.compose.ui.Alignment").getField("Companion").get(null)
            val bottom = XposedHelpers.callMethod(alignment, "getBottom")
            val zeroHeight = required.invoke(null, empty(), 0f)
            requireNotNull(wrap.invoke(null, zeroHeight, bottom, true))
        }

        fun empty(): Any = intl?.empty ?: requireNotNull(modifier.getField("Companion").get(null))
        fun view(composer: Any?): View? = if (intl != null) intl.view(composer)
            else XposedHelpers.callMethod(composer, "consume", localView) as? View
        private val thenModifier by lazy { modifier.getMethod("then", modifier) }
        fun floatInput(native: Any): Any = intl?.floatInput(native)
            ?: requireNotNull(thenModifier.invoke(floatingInputModifier, native))
        fun pad(base: Any, start: Float, top: Float, end: Float, bottom: Float): Any = intl?.pad(base, start, top, end, bottom)
            ?: requireNotNull(padding.invoke(null, base, start, top, end, bottom))
        fun newState(): Any = intl?.newState() ?: state.invoke(null, 0L, null, 2, null)
        fun wrapCanvas(canvas: Canvas): Any = intl?.wrapCanvas(canvas) ?: composeCanvas.invoke(null, canvas)
        fun unwrapCanvas(hostCanvas: Any): Canvas = intl?.unwrapCanvas(hostCanvas) ?: canvas.invoke(null, hostCanvas) as Canvas
        fun context(scope: Any): Any = intl?.context(scope) ?: XposedHelpers.callMethod(scope, "getDrawContext")
        fun canvas(context: Any): Any = intl?.canvas(context) ?: XposedHelpers.callMethod(context, "getCanvas")
        fun setCanvas(context: Any, canvas: Any) {
            if (intl != null) intl.setCanvas(context, canvas) else XposedHelpers.callMethod(context, "setCanvas", canvas)
        }
        fun drawContent(scope: Any) {
            if (intl != null) intl.drawContent(scope) else XposedHelpers.callMethod(scope, "drawContent")
        }
        // Link the packed Compose geometry accessors once per concrete receiver.
        private var drawSize: Method? = null
        private var coordinateSize: Method? = null
        private var toWindow: Method? = null
        private val origin = IntArray(2)
        private fun sizeReader(receiver: Any) = receiver.javaClass.methods.single {
            it.name.startsWith("getSize-") && it.parameterCount == 0 && it.returnType == java.lang.Long.TYPE
        }
        fun size(context: Any): Long {
            if (intl != null) return intl.size(context)
            val reader = drawSize?.takeIf { it.declaringClass.isInstance(context) }
                ?: sizeReader(context).also { drawSize = it }
            return reader.invoke(context) as Long
        }

        fun updateBounds(coordinates: Any, reference: WeakReference<View>, bounds: RectF) {
            val view = reference.get() ?: return
            if (intl != null) return intl.updateBounds(coordinates, view, bounds)
            val position = toWindow?.takeIf { it.declaringClass.isInstance(coordinates) }
                ?: coordinates.javaClass.methods.single {
                    it.name.startsWith("localToWindow-") && it.returnType == java.lang.Long.TYPE &&
                        it.parameterTypes.contentEquals(arrayOf(java.lang.Long.TYPE))
                }.also { toWindow = it }
            val reader = coordinateSize?.takeIf { it.declaringClass.isInstance(coordinates) }
                ?: sizeReader(coordinates).also { coordinateSize = it }
            val packed = position.invoke(coordinates, 0L) as Long
            val size = reader.invoke(coordinates) as Long
            view.rootView.getLocationOnScreen(origin)
            val x = Float.fromBits((packed shr 32).toInt()) + origin[0]
            val y = Float.fromBits(packed.toInt()) + origin[1]
            bounds.set(x, y, x + (size shr 32).toInt(), y + size.toInt())
        }

        fun decorate(base: Any?, onDraw: (Any) -> Unit, onPosition: (Any) -> Unit): Any {
            if (intl != null) return intl.decorate(base ?: empty(), onDraw, onPosition)
            return requireNotNull(position.invoke(null, draw.invoke(null, base, callback(onDraw)), callback(onPosition)))
        }

        fun position(base: Any, positionCallback: (Any) -> Unit): Any =
            requireNotNull(position.invoke(null, base, callback(positionCallback)))

        private val callbacks = WeakHashMap<(Any) -> Unit, WeakReference<Any>>()
        private fun callback(block: (Any) -> Unit): Any = callbacks[block]?.get() ?:
            Proxy.newProxyInstance(function.classLoader, arrayOf(function)) { proxy, method, args ->
                when (method.name) {
                    "invoke" -> { block(args!![0]); unit }
                    "hashCode" -> System.identityHashCode(proxy)
                    "equals" -> proxy === args?.firstOrNull()
                    "toString" -> "BilibiliCommentGlass"
                    else -> null
                }
            }.also { callbacks[block] = WeakReference(it) }
    }


    private class Owner(view: View, val api: Bridge) {
        val view = WeakReference(view)
        val text = Button(this, false)
        val emoji = Button(this, true)
        private var scene = RenderNode("BilibiliCommentScene")
        private val storyCommentScene = !api.international && generateSequence(view) { it.parent as? View }.any {
            it.id != View.NO_ID && runCatching {
                it.resources.getResourceEntryName(it.id)
            }.getOrNull() == "story_comment_container"
        }
        private val storyScenes = ArrayList<StoryCommentScene>()
        val sceneBounds = RectF()
        private val separateLists = api.international || storyCommentScene
        private val replyNativeHeight = api.newState()
        private var replyOuterTop = Float.NaN
        private val replyOuterBounds = RectF()
        private var replySizeListenerAdded = false
        private val replySizeReset = View.OnLayoutChangeListener { _, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
            if (right - left != oldRight - oldLeft || bottom - top != oldBottom - oldTop)
                XposedHelpers.callMethod(replyNativeHeight, "setValue", 0L)
        }
        private val replyOuterPosition: (Any) -> Unit = { coordinates ->
            api.updateBounds(coordinates, this.view, replyOuterBounds)
            val measured = replyOuterBounds.height().roundToInt()
            val previous = (XposedHelpers.callMethod(replyNativeHeight, "getValue") as Number).toInt()
            if (replyOuterTop.isFinite() && kotlin.math.abs(replyOuterTop - replyOuterBounds.top) > 1f && previous > 0) {
                XposedHelpers.callMethod(replyNativeHeight, "setValue", 0L)
            } else if (previous == 0 && measured > 0) {
                // Capture only the unextended pass. Never feed our own enlarged
                // child back as a new base height on subsequent layout callbacks.
                XposedHelpers.callMethod(replyNativeHeight, "setValue", measured.toLong())
            }
            replyOuterTop = replyOuterBounds.top
        }
        fun extendReply(original: Any, extent: Int, wrapHeight: Method, requiredHeight: Method, top: Any): Any {
            if (!replySizeListenerAdded) {
                view.get()?.addOnLayoutChangeListener(replySizeReset)
                replySizeListenerAdded = true
            }
            val nativeHeight = (XposedHelpers.callMethod(replyNativeHeight, "getValue") as Number).toInt()
            val companion = api.modifier.getField("Companion").get(null)
            // The outer position reports the parent's original constrained size.
            // Only its unbounded child receives nativeHeight + footer extension.
            var outer = api.position(requireNotNull(companion), replyOuterPosition)
            if (nativeHeight > 0) {
                outer = requireNotNull(wrapHeight.invoke(null, outer, top, true))
                val density = view.get()?.resources?.displayMetrics?.density ?: 1f
                outer = requireNotNull(requiredHeight.invoke(null, outer, (nativeHeight + extent) / density))
            }
            return requireNotNull(api.modifier.getMethod("then", api.modifier).invoke(outer, original))
        }

        private val viewportSizeState = api.newState()
        private var viewportContainer: WeakReference<View>? = null
        private val viewportSizeListener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            updateViewportSize()
        }
        private fun updateViewportSize() {
            val height = viewportContainer?.get()?.height ?: return
            if (height > 0) XposedHelpers.callMethod(viewportSizeState, "setValue", height.toLong())
        }
        fun viewportHeight(container: View): Int {
            if (viewportContainer?.get() !== container) {
                viewportContainer?.get()?.removeOnLayoutChangeListener(viewportSizeListener)
                viewportContainer = WeakReference(container)
                container.addOnLayoutChangeListener(viewportSizeListener)
            }
            updateViewportSize()
            // Recompose only when the measured available area actually changes.
            return (XposedHelpers.callMethod(viewportSizeState, "getValue") as Number).toInt()
        }
        var config = HookConfigReader.read(view.context, view.context.packageName)
        private val ambientHost = view.rootView as ViewGroup
        private val ambientLayer = object : View(view.context) {
            init { setWillNotDraw(false); importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
            override fun onDraw(canvas: Canvas) {
                val saved = canvas.save()
                text.excludeInterior(canvas, ambientHost)
                emoji.excludeInterior(canvas, ambientHost)
                text.drawAmbient(canvas, ambientHost)
                emoji.drawAmbient(canvas, ambientHost)
                canvas.restoreToCount(saved)
            }
        }
        private var ambientVisible = false
        init {
            ambientHost.overlay.add(ambientLayer)
            ambientHost.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
                override fun onPreDraw(): Boolean {
                    if (!view.isAttachedToWindow) {
                        text.release()
                        emoji.release()
                        if (separateLists) {
                            storyScenes.clear()
                            scene.discardDisplayList()
                        }
                        viewportContainer?.get()?.removeOnLayoutChangeListener(viewportSizeListener)
                        view.removeOnLayoutChangeListener(replySizeReset)
                        ambientHost.overlay.remove(ambientLayer)
                        if (ambientHost.viewTreeObserver.isAlive) ambientHost.viewTreeObserver.removeOnPreDrawListener(this)
                    } else {
                        if (ambientLayer.width != ambientHost.width || ambientLayer.height != ambientHost.height) {
                            ambientLayer.layout(0, 0, ambientHost.width, ambientHost.height)
                            ambientLayer.invalidate()
                        }
                        if (ambientVisible != view.isShown) {
                            ambientVisible = view.isShown
                            ambientLayer.invalidate()
                        }
                        if (ambientVisible && scene.hasDisplayList()) {
                            refreshScenePosition()
                            // Lazy items can move their own layers without re-recording
                            // the list modifier. Consume that damage before this traversal.
                            text.prepareFrame(view, scene)
                            emoji.prepareFrame(view, scene)
                        }
                    }
                    return true
                }
            })
        }
        fun invalidateAmbient() { ambientLayer.invalidate() }
        private var configTime = 0L
        private val recordScene: (Any) -> Unit = { scope -> recordScene(scope, scene) }

        private fun recordScene(scope: Any, target: RenderNode) {
            val context = api.context(scope)
            val original = api.canvas(context)
            val canvas = api.unwrapCanvas(original)
            val size = api.size(context)
            val width = Float.fromBits((size shr 32).toInt()).roundToInt()
            val height = Float.fromBits(size.toInt()).roundToInt()
            if (!canvas.isHardwareAccelerated || width <= 0 || height <= 0) {
                api.drawContent(scope)
            } else {
                // Record ONLY the list branch once, before its sibling input is drawn.
                // No window capture, recursive View.draw(), or self-sampling feedback.
                target.setPosition(0, 0, width, height)
                val recording = target.beginRecording(width, height)
                try {
                    api.setCanvas(context, api.wrapCanvas(recording))
                    api.drawContent(scope)
                } finally {
                    api.setCanvas(context, original)
                    target.endRecording()
                }
                canvas.drawRenderNode(target)
                publishScene()
            }
        }
        private val sceneRevision = api.newState()
        var sceneVersion = 0L
            private set
        private var awaitingScene = false
        private fun publishScene() {
            val source = view.get() ?: return
            sceneVersion++
            text.refresh(source, scene)
            emoji.refresh(source, scene)
            // Only a control drawn before the first valid list needs Compose
            // to replace its placeholder. Scrolling updates retained nodes directly.
            if (awaitingScene && !sceneBounds.isEmpty) {
                awaitingScene = false
                XposedHelpers.callMethod(sceneRevision, "setValue", sceneVersion)
            }
        }

        private var sceneCoordinates: WeakReference<Any>? = null
        private val scenePositionFrame = RectF()

        private fun refreshScenePosition() {
            val coordinates = sceneCoordinates?.get() ?: return
            // Compose can move a graphics layer during overscroll without dispatching
            // onGloballyPositioned. Read the actual layer origin on native frames.
            runCatching { api.updateBounds(coordinates, view, scenePositionFrame) }.getOrElse { return }
            if (scenePositionFrame.left.isFinite() && scenePositionFrame.top.isFinite() &&
                !scenePositionFrame.isEmpty && scenePositionFrame != sceneBounds) {
                sceneBounds.set(scenePositionFrame)
                publishScene()
            }
        }
        private val scenePosition: (Any) -> Unit = { coordinates ->
            sceneCoordinates = WeakReference(coordinates)
            if (scene.hasDisplayList()) refreshScenePosition()
            else api.updateBounds(coordinates, this.view, sceneBounds)
        }
        fun decorateScene(modifier: Any, listKey: Any? = null): Any {
            if (!separateLists) {
                return api.decorate(modifier, recordScene, scenePosition)
            }
            if (listKey == null) return modifier
            // Primary and replies can occupy the same AndroidComposeView
            // during a native transition. A recorded draw references the node,
            // so a node overwritten by replies also changes the primary draw.
            storyScenes.removeAll { it.key.get() == null }
            val list = storyScenes.firstOrNull { it.key.get() === listKey }
                ?: StoryCommentScene(listKey).also { storyScenes.add(it) }
            return api.decorate(modifier, list.draw, list.position)
        }

        private inner class StoryCommentScene(listKey: Any) {
            val key = WeakReference(listKey)
            private val node = RenderNode("BilibiliStoryCommentList")
            private val bounds = RectF()
            private var coordinates: WeakReference<Any>? = null
            val position: (Any) -> Unit = {
                api.updateBounds(it, view, bounds)
                coordinates = WeakReference(it)
                if (scene === node) sceneCoordinates = coordinates
            }
            val draw: (Any) -> Unit = { scope ->
                if (scene !== node) sceneBounds.set(bounds)
                scene = node
                sceneCoordinates = coordinates
                recordScene(scope, node)
            }
        }

        fun capture(): RenderNode? {
            val source = view.get() ?: return null
            if (SystemClock.uptimeMillis() - configTime > 1000) {
                config = HookConfigReader.read(source.context, source.context.packageName)
                configTime = SystemClock.uptimeMillis()
            }
            if (scene.hasDisplayList() && !sceneBounds.isEmpty) return scene
            awaitingScene = true
            XposedHelpers.callMethod(sceneRevision, "getValue")
            return null
        }
        fun touch(event: MotionEvent) { text.touch(event); emoji.touch(event) }
    }

    private class Button(private val owner: Owner, private val circular: Boolean) {
        private val bounds = RectF()
        private val node = RenderNode("BilibiliCommentButton")
        private val ambientNode = RenderNode("BilibiliCommentButtonAmbient")
        private val ambientPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val lens = io.github.offlineglass.rendering.PostureGlass.shader(KYANT_LENS_SHADER)
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val path = Path()
        private val exterior = Path()
        private val transform = Matrix()
        private val origin = IntArray(2)
        private val shadowBounds = RectF()
        private var smoothing = Float.NaN
        private val glassEdge = io.github.offlineglass.rendering.NativeGlassEdge()
        private val shape = RectF()
        private var down = false
        private var press = 0f
        private var glow = 0f
        private var glowSpread = 0f
        private var touchX = .5f
        private var touchY = .5f
        private val control = io.github.offlineglass.hook.glasmio.GlasmioControls()
        private val material = RenderNode("BilibiliCommentOptics").apply { setClipToBounds(false) }
        private var embedded = false
        private var legacy = false
        private var recording = false
        private var lastInput: RenderNode? = null
        private var lastX = Float.NaN
        private var lastY = Float.NaN
        private val drawState = owner.api.newState()
        private var drawVersion = 0L
        private var animator: ValueAnimator? = null
        private var effectWidth = 0f
        private var effectHeight = 0f
        private var effectDensity = 0f
        private var effectPad = 0
        private var effectBlur = 0f
        private var effectLiquid = false
        private var effectRefraction = 0f
        private var ambientDensity = Float.NaN
        private var ambientDark = false
        private var diagnosticWritten = false
        private val drawCallback: (Any) -> Unit = { scope ->
                runCatching { draw(scope) }.onFailure {
                    if (!diagnosticWritten) {
                        diagnosticWritten = true
                        owner.view.get()?.context?.getExternalFilesDir(null)?.resolve("liquidtab-comment-glass-error.txt")?.writeText(it.stackTraceToString())
                    }
                    owner.api.drawContent(scope)
                }
        }
        private val positionCallback: (Any) -> Unit = { coordinates ->
            val first = bounds.isEmpty
            owner.api.updateBounds(coordinates, owner.view, bounds)
            if (first && !bounds.isEmpty && !embedded && !legacy && !owner.config.solidBarEnabled)
                XposedHelpers.callMethod(drawState, "setValue", ++drawVersion)
            owner.invalidateAmbient()
        }
        fun release() {
            embedded = false
            legacy = false
            lastInput = null
            material.discardDisplayList()
            node.discardDisplayList()
            control.release()
        }

        fun prepareFrame(source: View, scene: RenderNode) {
            if (!embedded && !legacy) return
            val dirty = embedded && control.prepareEmbeddedFrame(source)
            if (dirty || scene !== lastInput || lastX != owner.sceneBounds.left - bounds.left ||
                lastY != owner.sceneBounds.top - bounds.top) refresh(source, scene)
        }

        fun refresh(source: View, scene: RenderNode) {
            if (recording || (!embedded && !legacy) || bounds.isEmpty || owner.sceneBounds.isEmpty) return
            recording = true
            try {
                lastInput = scene
                lastX = owner.sceneBounds.left - bounds.left
                lastY = owner.sceneBounds.top - bounds.top
                if (embedded) {
                    control.refreshEmbeddedOutput(source, material, scene, lastX, lastY, owner.sceneVersion)
                } else {
                    val canvas = node.beginRecording()
                    try {
                        canvas.drawColor(sceneBaseColor)
                        canvas.translate(lastX - node.left, lastY - node.top)
                        canvas.drawRenderNode(scene)
                    } finally { node.endRecording() }
                }
            } catch (failure: Exception) {
                if (!diagnosticWritten) {
                    diagnosticWritten = true
                    XposedBridge.log("[LiquidTab/BilibiliCommentGlass] retained material: $failure")
                }
                XposedHelpers.callMethod(drawState, "setValue", ++drawVersion)
            } finally { recording = false }
        }

        private fun drawEmbedded(source: View, canvas: Canvas, scene: RenderNode, dark: Boolean,
                                 width: Int, height: Int): Boolean {
            if (!owner.config.glassmioEnabled || !owner.config.liquidGlassEnabled ||
                !canvas.isHardwareAccelerated || width <= 0 || height <= 0) return false
            lastInput = scene
            lastX = owner.sceneBounds.left - bounds.left
            lastY = owner.sceneBounds.top - bounds.top
            material.setPosition(0, 0, width, height)
            val output = material.beginRecording()
            embedded = try {
                control.draw(source, output, owner.config, dark, scene, lastX, lastY,
                    width, height, signature = owner.sceneVersion)
            } finally { material.endRecording() }
            if (embedded) canvas.drawRenderNode(material)
            return embedded
        }
        fun decorate(modifier: Any?): Any = owner.api.decorate(modifier, drawCallback, positionCallback)

        fun touch(event: MotionEvent) {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> if (bounds.contains(event.rawX, event.rawY) && owner.view.get()?.isShown == true) {
                    touchX = ((event.rawX - bounds.left) / bounds.width()).coerceIn(0f, 1f)
                    touchY = ((event.rawY - bounds.top) / bounds.height()).coerceIn(0f, 1f)
                    down = true; animate(1f, false)
                }
                MotionEvent.ACTION_MOVE -> if (down && !bounds.contains(event.rawX, event.rawY)) { down = false; animate(0f, false) }
                MotionEvent.ACTION_UP -> if (down) { down = false; animate(0f, true) }
                MotionEvent.ACTION_CANCEL -> if (down) { down = false; animate(0f, false) }
            }
        }
        private fun animate(target: Float, click: Boolean) {
            animator?.cancel()
            val from = press
            if (click) glow = 1f
            animator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = if (target == 1f) 130L else 420L
                interpolator = if (target == 1f) DecelerateInterpolator(1.5f) else LinearInterpolator()
                addUpdateListener {
                    val fraction = it.animatedValue as Float
                    press = if (target == 1f) from + (1f - from) * fraction
                        else if (fraction >= 1f) 0f else from * exp(-6f * fraction) * cos(12f * fraction)
                    if (click) { glow = (1f - fraction) * (1f - fraction); glowSpread = fraction }
                    else glow = 0f
                    // Read by the native draw observer below: invalidates the Compose layer itself,
                    // rather than just its View, so cached drawing cannot freeze the animation.
                    XposedHelpers.callMethod(drawState, "setValue", ++drawVersion)
                    owner.invalidateAmbient()
                }
                start()
            }
        }
        private fun ambientMatrix(parent: View): Matrix {
            parent.getLocationOnScreen(origin)
            val scale = 1f + press * if (circular) .075f else .035f
            return transform.apply {
                setScale(scale, scale, bounds.width() / 2f, bounds.height() / 2f)
                postTranslate(bounds.left - origin[0], bounds.top - origin[1])
            }
        }
        fun excludeInterior(canvas: Canvas, parent: View) {
            if (bounds.isEmpty || owner.view.get()?.isShown != true) return
            path.transform(ambientMatrix(parent), exterior)
            canvas.clipOutPath(exterior)
        }
        fun drawAmbient(canvas: Canvas, parent: View) {
            if (!canvas.isHardwareAccelerated || bounds.isEmpty || owner.view.get()?.isShown != true || !ambientNode.hasDisplayList()) return
            val saved = canvas.save()
            canvas.concat(ambientMatrix(parent))
            owner.view.get()?.let { poseView ->
                shadowBounds.set(0f, 0f, bounds.width(), bounds.height())
                io.github.offlineglass.rendering.PostureGlass.shadow(canvas, poseView, shadowBounds) {
                    canvas.drawRenderNode(ambientNode)
                }
            }
            canvas.restoreToCount(saved)
        }
        private fun draw(scope: Any) {
            XposedHelpers.callMethod(drawState, "getValue")
            val source = owner.view.get() ?: return
            val context = owner.api.context(scope)
            val canvas = owner.api.unwrapCanvas(owner.api.canvas(context))
            val size = owner.api.size(context)
            val width = Float.fromBits((size shr 32).toInt())
            val height = Float.fromBits(size.toInt())
            if (width <= 0f || height <= 0f) { owner.api.drawContent(scope); return }
            val density = source.resources.displayMetrics.density
            val radius = min(width, height) / 2f
            val dark = source.resources.configuration.uiMode and 0x30 == 0x20
            val saved = canvas.save()
            try {
                val scale = if (owner.config.liquidGlassEnabled && !owner.config.solidBarEnabled)
                    1f + press * if (circular) .075f else .035f else 1f
                canvas.scale(scale, scale, width / 2f, height / 2f)
                if (shape.right != width || shape.bottom != height || smoothing != owner.config.cornerSmoothing) {
                    shape.set(0f, 0f, width, height)
                    smoothing = owner.config.cornerSmoothing
                    if (circular) { path.reset(); path.addOval(shape, Path.Direction.CW) }
                    else path.setBottomBarSquircle(shape, radius, smoothing)
                    ambientDensity = Float.NaN
                }
                embedded = false
                legacy = false
                if (!owner.config.glassmioEnabled || !owner.config.liquidGlassEnabled || owner.config.solidBarEnabled)
                    control.release()
                if (owner.config.solidBarEnabled) {
                    if (node.hasDisplayList()) node.discardDisplayList()
                    if (ambientNode.hasDisplayList()) {
                        ambientNode.discardDisplayList()
                        owner.invalidateAmbient()
                    }
                    io.github.offlineglass.rendering.PostureGlass.track(source, false)
                    io.github.offlineglass.rendering.FlatGlassSurface.draw(canvas, path, paint,
                        if (dark) Color.rgb(33, 31, 38) else Color.WHITE, dark, density, owner.config.outlineEnabled)
                    owner.api.drawContent(scope)
                    return
                }
                val scene = owner.capture()
                if (scene != null && !bounds.isEmpty && drawEmbedded(source, canvas, scene, dark,
                        width.roundToInt(), height.roundToInt())) {
                    if (ambientNode.hasDisplayList()) {
                        ambientNode.discardDisplayList()
                        owner.invalidateAmbient()
                    }
                    owner.api.drawContent(scope)
                    return
                }
                val ambientPad = (24f * density).roundToInt()
                if (ambientDensity != density || ambientDark != dark || !ambientNode.hasDisplayList()) {
                    val w = width.roundToInt(); val h = height.roundToInt()
                    ambientNode.setPosition(-ambientPad, -ambientPad, w + ambientPad, h + ambientPad)
                    val recording = ambientNode.beginRecording(w + ambientPad * 2, h + ambientPad * 2)
                    recording.translate(ambientPad.toFloat(), ambientPad.toFloat())
                    ambientPaint.strokeWidth = (if (dark) 2.5f else 3f) * density
                    ambientPaint.color = if (dark) 0x38FFFFFF else 0x28000000
                    recording.drawPath(path, ambientPaint)
                    ambientNode.endRecording()
                    val blur = (if (dark) 6f else 7f) * density
                    ambientNode.setRenderEffect(RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP))
                    ambientDensity = density
                    ambientDark = dark
                    owner.invalidateAmbient()
                }
                if (scene != null && canvas.isHardwareAccelerated && !bounds.isEmpty) {
                    val blurRadius = owner.config.blurRadius * .8f * density
                    val pad = NativeBackdropBlur.padding(blurRadius, 26f * density).roundToInt()
                    val w = width.roundToInt(); val h = height.roundToInt()
                    node.setPosition(-pad, -pad, w + pad, h + pad)
                    legacy = true
                    refresh(source, scene)
                    val postureView = owner.view.get()
                    postureView?.let { io.github.offlineglass.rendering.PostureGlass.sync(
                        lens, it, owner.config.postureEffectsEnabled && owner.config.liquidGlassEnabled && !owner.config.solidBarEnabled,
                        owner.config.liquidViscosity,
                        owner.config.flowHorizontalStrength, owner.config.flowVerticalStrength,
                    ) }
                    val postureChanged = io.github.offlineglass.rendering.PostureGlass.effectChanged(lens)
                    if (postureChanged || effectWidth != width || effectHeight != height || effectDensity != density ||
                        effectPad != pad || effectBlur != blurRadius || effectLiquid != owner.config.liquidGlassEnabled ||
                        effectRefraction != owner.config.refractionStrength) {
                        lens.setFloatUniform("size", width, height)
                        lens.setFloatUniform("offset", -pad.toFloat(), -pad.toFloat())
                        lens.setFloatUniform("cornerRadii", radius, radius, radius, radius)
                        lens.setFloatUniform("refractionHeight", min(height / 2f, 24f * density))
                        lens.setFloatUniform("refractionAmount", -24f * density * owner.config.refractionScale)
                        lens.setFloatUniform("depthEffect", 0f)
                        val blur = NativeBackdropBlur.effect(blurRadius)
                        node.setRenderEffect(if (owner.config.liquidGlassEnabled)
                            RenderEffect.createChainEffect(RenderEffect.createRuntimeShaderEffect(lens, "content"), blur) else blur)
                        effectWidth = width
                        effectHeight = height
                        effectDensity = density
                        effectPad = pad
                        effectBlur = blurRadius
                        effectLiquid = owner.config.liquidGlassEnabled
                        effectRefraction = owner.config.refractionStrength
                    }
                    val clip = canvas.save(); canvas.clipPath(path); canvas.clipRect(shape)
                    canvas.drawRenderNode(node); canvas.restoreToCount(clip)
                }
                paint.style = Paint.Style.FILL
                paint.shader = null
                paint.color = if (dark) Color.argb((owner.config.darkAlpha * 255f).toInt(), 33, 31, 38)
                    else Color.argb((owner.config.lightAlpha * 255f).toInt(), 255, 255, 255)
                canvas.drawPath(path, paint)
                if (owner.config.outlineEnabled) glassEdge.draw(canvas, path, density, dark, (if (dark) .42f else .6f) * 2f * owner.config.darkBarHighlightStrength)
                if (owner.config.liquidGlassEnabled && (press > 0f || glow > 0f)) {
                    val highlight = ((max(press, 0f) * .20f + glow * .38f) * 255).toInt().coerceIn(0, 255)
                    paint.color = Color.WHITE
                    paint.shader = RadialGradient(width * touchX, height * touchY,
                        max(height, width * (.22f + glowSpread * .55f)),
                        intArrayOf(Color.argb(highlight, 255, 255, 255), 0x00FFFFFF), null, Shader.TileMode.CLAMP)
                    canvas.drawPath(path, paint)
                    paint.shader = null
                }
                owner.api.drawContent(scope)
            } finally { canvas.restoreToCount(saved) }
        }
    }

}
