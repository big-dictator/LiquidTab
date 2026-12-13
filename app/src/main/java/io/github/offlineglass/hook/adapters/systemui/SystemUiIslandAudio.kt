package io.github.offlineglass.hook.adapters.systemui

import android.Manifest
import android.content.ComponentCallbacks
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Shader
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Icon as ArtworkIcon
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.Choreographer
import android.view.View
import android.widget.ImageView
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import java.lang.reflect.Method
import java.util.IdentityHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.exp

/** Owns only the native media island's right icon. All view state is confined to the main thread. */
internal object SystemUiIslandAudio {
    private val main = Handler(Looper.getMainLooper())
    private val plugins = IdentityHashMap<ClassLoader, List<XC_MethodHook.Unhook>>()
    private val icons = IdentityHashMap<Any, Icon>()
    private val streams = LinkedHashMap<Media, Stream>()
    private val silence = FloatArray(IslandPcmBands.COUNT)
    private var enabled = false
    private var installed = false
    private var themeObserved = false
    private val coverWorker by lazy {
        java.util.concurrent.Executors.newSingleThreadExecutor { task ->
            Thread(task, "LiquidTab-IslandCover").apply { isDaemon = true }
        }
    }
    private const val MIN_FRAME_INTERVAL_NS = 33_333_333L
    private var lastFrame = 0L
    private var lastDraw = 0L
    private var framePending = false
    private val reconcilePresentation = Runnable { reconcile() }

    fun presentationChanged() {
        if (!enabled || icons.isEmpty() || main.hasCallbacks(reconcilePresentation)) return
        main.post(reconcilePresentation)
    }

    private val endStartupGap = Runnable { reconcile() }
    private val frame = Choreographer.FrameCallback { nanos ->
        framePending = false
        val elapsed = if (lastFrame == 0L) 16f else ((nanos - lastFrame) / 1_000_000f).coerceIn(1f, 50f)
        lastFrame = nanos
        lastDraw = nanos
        var moving = false
        for (icon in icons.values) if (icon.owned) {
            val target = if (icon.playing) streams[icon.media]?.targets ?: silence else silence
            moving = icon.bars.step(target, elapsed) || moving
        }
        if (moving) scheduleFrame() else lastFrame = 0L
    }

    fun install(loader: ClassLoader) {
        if (installed) return
        val owner = Class.forName("com.android.systemui.statusbar.notification.DynamicIslandPluginController", false, loader)
        val plugin = Class.forName("com.android.systemui.plugins.Plugin", false, loader)
        val lifecycle = Class.forName("com.android.systemui.plugins.PluginLifecycleManager", false, loader)
        val load = method(owner, "onPluginLoaded", Void.TYPE, plugin, Context::class.java, lifecycle)
        val unload = method(owner, "onPluginUnloaded", Void.TYPE, plugin, lifecycle)
        val handles = mutableListOf<XC_MethodHook.Unhook>()
        try {
            handles += XposedBridge.hookMethod(load, object : XC_MethodHook() {
                override fun beforeHookedMethod(p: MethodHookParam) {
                    val context = p.args[1] as? Context ?: return
                    if (context.packageName != "miui.systemui.plugin") return
                    val actual = p.args[0]?.javaClass?.classLoader ?: return
                    onMain { installPlugin(actual) }
                }
            })
            handles += XposedBridge.hookMethod(unload, object : XC_MethodHook() {
                override fun beforeHookedMethod(p: MethodHookParam) {
                    val actual = p.args[0]?.javaClass?.classLoader ?: return
                    onMain {
                        icons.keys.filter { it.javaClass.classLoader === actual }.forEach { removeIcon(it, false) }
                        plugins.remove(actual)?.forEach { it.unhook() }
                        reconcile()
                    }
                }
            })
            installed = true
        } catch (error: Exception) {
            handles.forEach { it.unhook() }
            throw error
        }
    }

    fun configure(active: Boolean) = onMain {
        if (enabled != active) {
            enabled = active
            streams.values.forEach { it.resetFailure() }
            reconcile()
        }
    }

    fun wakeChanged() = onMain {
        if (SystemUiWake.ready) {
            streams.values.forEach { it.resetFailure() }
        }
        reconcile()
    }

    private fun observeTheme(context: Context) {
        if (themeObserved) return
        val application = context.applicationContext ?: return
        runCatching {
            application.registerComponentCallbacks(object : ComponentCallbacks {
                override fun onConfigurationChanged(newConfig: Configuration) = onMain {
                    icons.values.filter { it.owned }.forEach { it.refreshColor() }
                }
                override fun onLowMemory() = Unit
            })
            themeObserved = true
        }.onFailure { SystemUiGlass.diagnostic("island audio theme callback: ${it.javaClass.simpleName}") }
    }

    private fun installPlugin(loader: ClassLoader) {
        if (plugins.containsKey(loader)) return
        val handles = mutableListOf<XC_MethodHook.Unhook>()
        try {
            val binding = Binding(loader)
            handles += after(binding.bind) { p ->
                val holder = p.thisObject ?: return@after
                val candidate = binding.find(holder, p.args[0], p.args[1])
                if (candidate == null) {
                    removeIcon(holder, false)
                } else {
                    bindIcon(holder, candidate, binding)
                }
                reconcile()
            }
            handles += after(binding.show) { p ->
                val holder = p.thisObject ?: return@after
                val icon = icons[holder] ?: binding.findShown(holder)?.let { bindIcon(holder, it, binding) }
                    ?: return@after
                if (!icon.shown) streams[icon.media]?.resetFailure()
                icon.shown = true
                if (icon.owned) icon.refreshColor()
                // The native parent may become visible immediately after the holder's onShow.
                icon.view.post { if (icons[holder] === icon) reconcile() }
            }
            handles += after(binding.hide) { p ->
                val icon = icons[p.thisObject] ?: return@after
                icon.shown = false
                reconcile()
            }
            handles += after(binding.detach) { p ->
                removeIcon(p.thisObject, false)
                reconcile()
            }
            // The original composition loads asynchronously and may request playback after takeover.
            handles += after(binding.play) { p -> pauseOwned(p.thisObject) }
            handles += after(binding.resume) { p -> pauseOwned(p.thisObject) }
            SystemUiGlass.diagnostic("island audio: native right icon contract installed")
        } catch (error: Exception) {
            handles.forEach { it.unhook() }
            handles.clear()
            SystemUiGlass.diagnostic("island audio contract: ${error.javaClass.simpleName}: ${error.message}")
        }
        plugins[loader] = handles
    }

    private fun after(target: Method, block: (XC_MethodHook.MethodHookParam) -> Unit) =
        XposedBridge.hookMethod(target, object : XC_MethodHook() {
            override fun afterHookedMethod(p: MethodHookParam) {
                if (p.hasThrowable() || Looper.myLooper() != Looper.getMainLooper()) return
                runCatching { block(p) }.onFailure { SystemUiGlass.diagnostic("island audio binding callback ${it.javaClass.simpleName}") }
            }
        })

    private fun onMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post { block() }
    }

    private fun pauseOwned(view: Any?) {
        icons.values.firstOrNull { it.owned && it.view === view }?.pause()
    }

    private fun bindIcon(holder: Any, candidate: Pair<ImageView, Media>, binding: Binding): Icon {
        val (view, media) = candidate
        val previous = icons[holder]
        if (previous?.view === view && previous.media == media) {
            previous.playing = !binding.paused(holder)
            previous.refreshCover()
            if (previous.owned) {
                previous.view.imageAlpha = 0
                previous.pause()
            }
            return previous
        }
        removeIcon(holder, false)
        return Icon(holder, view, media, binding).also {
            it.playing = !binding.paused(holder)
            icons[holder] = it
        }
    }

    private fun removeIcon(holder: Any?, resume: Boolean) {
        val icon = icons.remove(holder) ?: return
        try {
            icon.restore(resume)
            icon.releaseCover()
        } finally {
            icon.view.removeOnAttachStateChangeListener(icon)
            icon.view.removeOnLayoutChangeListener(icon)
        }
    }

    private fun reconcile() {
        runCatching { reconcileVisibility() }.onFailure {
            SystemUiGlass.diagnostic("island audio view update ${it.javaClass.simpleName}")
        }
    }

    private fun reconcileVisibility() {
        main.removeCallbacks(endStartupGap)
        if (!enabled || !SystemUiWake.ready) {
            if (framePending) Choreographer.getInstance().removeFrameCallback(frame)
            framePending = false
            lastFrame = 0L
            lastDraw = 0L
            streams.values.forEach { it.stop() }
            streams.entries.removeAll { it.value.closed() }
            icons.values.forEach { icon ->
                icon.restore(icon.visible())
                if (!enabled) icon.releaseCover()
            }
            return
        }
        icons.values.forEach { it.updatePresentation() }
        val visible = icons.values.filter { it.eligible() }
        for (icon in visible) streams.getOrPut(icon.media) { Stream(icon.media) }
        val now = SystemClock.uptimeMillis()
        var nextCheck = Long.MAX_VALUE
        for ((media, stream) in streams.toMap()) {
            val playing = visible.firstOrNull { it.media == media && it.playing }
            stream.capture?.analyzing = playing != null
            if (playing != null) {
                stream.hiddenDeadline = 0L
                stream.start(playing.view.context.applicationContext ?: playing.view.context)
            } else if (visible.any { it.media == media }) {
                // A paused island keeps its six bars, with no loopback or periodic polling.
                stream.stop()
                stream.resetFailure()
            } else {
                if (stream.hiddenDeadline == 0L) stream.hiddenDeadline = now + 350L
                val deadline = maxOf(stream.hiddenDeadline, stream.capture?.startupDeadline ?: 0L)
                if (deadline > now) nextCheck = minOf(nextCheck, deadline)
                else {
                    stream.stop()
                    if (stream.closed()) streams.remove(media)
                }
            }
        }
        for (icon in icons.values) {
            if (icon.eligible()) {
                icon.takeOver()
                val target = if (icon.playing) streams[icon.media]?.targets ?: silence else silence
                if (icon.owned && icon.bars.needsFrame(target)) scheduleFrame()
            } else icon.restore(false)
        }
        if (nextCheck != Long.MAX_VALUE) main.postDelayed(endStartupGap, (nextCheck - now).coerceAtLeast(1L))
    }

    private fun scheduleFrame() {
        if (framePending) return
        framePending = true
        val remaining = if (lastDraw == 0L) 0L else lastDraw + MIN_FRAME_INTERVAL_NS - System.nanoTime()
        val delay = ((remaining + 999_999L) / 1_000_000L).coerceAtLeast(0L)
        Choreographer.getInstance().postFrameCallbackDelayed(frame, delay)
    }

    private data class Media(val packageName: String, val userId: Int)

    /** Each island owns its app-filtered loopback, retries and frequency targets. */
    private class Stream(val media: Media) {
        val targets = FloatArray(IslandPcmBands.COUNT)
        var capture: Capture? = null
            private set
        private var closing: Capture? = null
        var hiddenDeadline = 0L
        private var hasSignal = false
        private var retried = false
        private var failed = false
        private val watchdog = object : Runnable {
            override fun run() {
                val source = capture ?: return
                val lastRead = source.lastPcmRead
                if (lastRead != 0L && SystemClock.uptimeMillis() - lastRead < 2400L) {
                    main.postDelayed(this, 1200L)
                } else if (!retried && icons.values.any { it.eligible() && it.playing && it.media == media }) {
                    retried = true
                    android.util.Log.i("LiquidTab-IslandAudio", "${media.packageName}: reopening stalled loopback once")
                    stop()
                    reconcile()
                } else fail(source, "media PCM stopped")
            }
        }

        fun resetFailure() {
            failed = false
            retried = false
        }

        fun closed() = capture == null && closing == null

        fun start(context: Context) {
            if (capture != null || closing != null || failed) return
            val source = Capture(context, this)
            capture = source
            source.start()
            main.postDelayed(watchdog, 4000L)
        }

        fun packet(source: Capture, values: FloatArray) {
            if (capture !== source) return
            if (!hasSignal && values.any { it > 0f }) {
                hasSignal = true
                android.util.Log.i("LiquidTab-IslandAudio", "${media.packageName}: nonzero media PCM received")
            }
            values.copyInto(targets)
            if (icons.values.any { it.owned && it.playing && it.media == media && it.bars.needsFrame(targets) }) scheduleFrame()
        }

        fun fail(source: Capture, reason: String) {
            if (capture !== source) return
            failed = true
            SystemUiGlass.diagnostic("island audio ${media.packageName}: ${reason.take(120)}")
            // Preserve our resting bars when one source fails; other apps remain independent.
            stop()
            reconcile()
        }

        fun stop() {
            val old = capture
            capture = null
            main.removeCallbacks(watchdog)
            hasSignal = false
            targets.fill(0f)
            if (old != null) {
                closing = old
                old.stop {
                    if (closing === old) closing = null
                    reconcile()
                }
            }
        }
    }

    private class Capture(private val context: Context, private val stream: Stream) {
        private val media get() = stream.media
        val startupDeadline = SystemClock.uptimeMillis() + 2400L
        private val thread = HandlerThread("LiquidTab-IslandAudio").apply { start() }
        private val worker = Handler(thread.looper)
        private var input: IslandMediaAudioInput? = null
        private var audio: AudioManager? = null
        private val latest = AtomicReference<FloatArray?>()
        private val deliveryPending = AtomicBoolean()
        private val deliver = Runnable {
            deliveryPending.set(false)
            latest.getAndSet(null)?.let { stream.packet(this, it) }
        }
        private val modeListener = AudioManager.OnModeChangedListener { mode ->
            if (!stopped && mode != AudioManager.MODE_NORMAL) {
                release()
                errorOnMain("audio mode changed")
            }
        }
        @Volatile private var stopped = false
        @Volatile var analyzing = true
        @Volatile var lastPcmRead = 0L
            private set
        private var previousLevels: FloatArray? = null
        private val read = object : Runnable {
            override fun run() {
                val source = input ?: return
                if (stopped) return
                try {
                    if (!analyzing) {
                        if (source.discard()) lastPcmRead = SystemClock.uptimeMillis()
                    } else source.read()?.let { levels ->
                        lastPcmRead = SystemClock.uptimeMillis()
                        val previous = previousLevels
                        if (previous == null || !levels.contentEquals(previous)) {
                            previousLevels = levels
                            latest.set(levels)
                            if (deliveryPending.compareAndSet(false, true)) main.post(deliver)
                        }
                    }
                    worker.postDelayed(this, 25)
                } catch (error: Exception) {
                    release()
                    errorOnMain("media PCM read failed: ${error.message.orEmpty()}")
                }
            }
        }

        fun start() {
            worker.post {
                if (stopped) return@post
                try {
                    check(context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                        "SystemUI RECORD_AUDIO unavailable"
                    }
                    val manager = checkNotNull(context.getSystemService(AudioManager::class.java))
                    check(manager.mode == AudioManager.MODE_NORMAL) { "audio mode is not media playback" }
                    check(checkNotNull(context.getSystemService(PowerManager::class.java)).isInteractive) { "display asleep" }
                    manager.addOnModeChangedListener({ worker.post(it) }, modeListener)
                    audio = manager
                    check(manager.mode == AudioManager.MODE_NORMAL) { "audio mode changed before capture" }
                    if (stopped) return@post
                    input = IslandMediaAudioInput.open(context, manager, media.packageName, media.userId)
                    android.util.Log.i("LiquidTab-IslandAudio", "${media.packageName}: media loopback opened")
                    if (!stopped) worker.post(read)
                } catch (error: Exception) {
                    release()
                    val cause = (error as? java.lang.reflect.InvocationTargetException)?.cause ?: error
                    errorOnMain("capture unavailable (${cause.javaClass.simpleName}): ${cause.message.orEmpty()}")
                }
            }
        }

        private fun errorOnMain(reason: String) {
            main.post { stream.fail(this, reason) }
        }

        fun stop(onClosed: () -> Unit) {
            stopped = true
            main.removeCallbacks(deliver)
            latest.set(null)
            worker.post {
                release()
                thread.quitSafely()
                main.post(onClosed)
            }
        }

        private fun release() {
            worker.removeCallbacks(read)
            val source = input
            input = null
            if (source != null) runCatching { source.close() }
                .onSuccess { android.util.Log.i("LiquidTab-IslandAudio", "${media.packageName}: media loopback closed") }
                .onFailure { android.util.Log.w("LiquidTab-IslandAudio", "Audio policy cleanup failed", it) }
            runCatching { audio?.removeOnModeChangedListener(modeListener) }
            audio = null
        }
    }

    private class Icon(val holder: Any, val view: ImageView, val media: Media, val binding: Binding) :
        View.OnAttachStateChangeListener, View.OnLayoutChangeListener {
        val bars = Bars()
        var playing = true
        var shown = true
        var owned = false
            private set
        private var parent = java.lang.ref.WeakReference(view.parent)
        private var contentOwner = java.lang.ref.WeakReference<View>(null)
        private var settled = false
        private var nativeAlpha = 255
        private var cover: ArtworkIcon? = null
        private var coverColor: IntArray? = null
        private var coverTask: java.util.concurrent.Future<*>? = null

        fun refreshCover() {
            if (!owned) return
            val value = runCatching { binding.cover(holder) }.getOrNull()
            if (value === cover) return
            coverTask?.cancel(false)
            cover = value
            coverColor = null
            refreshColor()
            val context = view.context
            val palette = binding.palette ?: return
            if (value == null) return
            coverTask = coverWorker.submit {
                val result = runCatching { palette.color(value, context) }.getOrNull()
                main.post {
                    if (icons[holder] === this && cover === value) {
                        coverColor = result
                        if (owned) refreshColor()
                    }
                }
            }
        }

        init {
            view.addOnAttachStateChangeListener(this)
            view.addOnLayoutChangeListener(this)
        }

        fun visible() = shown && view.isAttachedToWindow && view.isShown && view.windowVisibility == View.VISIBLE

        fun updatePresentation() {
            if (!visible()) {
                settled = false
                return
            }
            if (parent.get() !== view.parent || contentOwner.get() == null) {
                parent = java.lang.ref.WeakReference(view.parent)
                contentOwner = java.lang.ref.WeakReference(SystemUiIslandShape.contentOwner(view))
            }
            settled = contentOwner.get()?.let(SystemUiIslandShape::isSettledCollapsed) == true
        }

        fun eligible() = settled && visible()

        fun takeOver() {
            if (owned || view.width <= 0 || view.height <= 0 || view.drawable == null) return
            nativeAlpha = view.imageAlpha
            owned = true
            bars.setBounds(0, 0, view.width, view.height)
            try {
                refreshColor()
                refreshCover()
                observeTheme(view.context)
                view.overlay.add(bars)
                view.imageAlpha = 0
                pause()
                android.util.Log.i("LiquidTab-IslandAudio", "${media.packageName}: live bars took over native right icon (playing=$playing)")
            } catch (error: Exception) {
                restore(true)
                throw error
            }
        }

        fun pause() {
            if (binding.animating.invoke(view) == true) binding.pause.invoke(view)
        }

        fun refreshColor() {
            coverColor?.let { bars.tint(it[0], it[1]); return }
            val accent = runCatching { view.context.getColor(android.R.color.system_accent1_200) }.getOrNull()
            val lightAccent = if (accent != null && Color.luminance(accent) >= 0.22f) accent else {
                runCatching { view.context.getColor(android.R.color.system_accent1_100) }
                    .getOrNull()?.takeIf { Color.luminance(it) >= 0.22f }
            }
            bars.tint(lightAccent ?: 0xfff3f5fa.toInt())
        }

        fun restore(resume: Boolean) {
            if (!owned) return
            owned = false
            view.overlay.remove(bars)
            if (view.imageAlpha == 0) view.imageAlpha = nativeAlpha
            bars.reset()
            if (resume) runCatching { binding.resume.invoke(view) }
            view.invalidate()
        }

        fun releaseCover() {
            coverTask?.cancel(false)
            coverTask = null
            cover = null
            coverColor = null
        }

        override fun onViewAttachedToWindow(v: View) = reconcile()
        override fun onViewDetachedFromWindow(v: View) {
            removeIcon(holder, false)
            reconcile()
        }
        override fun onLayoutChange(v: View, l: Int, t: Int, r: Int, b: Int, oldL: Int, oldT: Int, oldR: Int, oldB: Int) {
            bars.setBounds(0, 0, r - l, b - t)
            reconcile()
        }
    }

    private class Bars : Drawable() {
        private val heights = FloatArray(IslandPcmBands.COUNT)
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xfff3f5fa.toInt() }

        private var topColor = paint.color
        private var bottomColor = paint.color

        fun tint(top: Int, bottom: Int = top) {
            if (topColor == top && bottomColor == bottom) return
            topColor = top
            bottomColor = bottom
            updateGradient()
            invalidateSelf()
        }

        override fun onBoundsChange(bounds: android.graphics.Rect) = updateGradient()

        private fun updateGradient() {
            paint.color = if (topColor == bottomColor) topColor else Color.WHITE
            paint.shader = if (topColor == bottomColor || bounds.height() <= 0) null else
                LinearGradient(0f, bounds.top.toFloat(), 0f, bounds.bottom.toFloat(),
                    topColor, bottomColor, Shader.TileMode.CLAMP)
        }

        fun needsFrame(target: FloatArray) = heights.indices.any { abs(heights[it] - target[it]) > 0.004f }

        fun step(target: FloatArray, elapsed: Float): Boolean {
            if (!needsFrame(target)) return false
            for (i in heights.indices) {
                val delta = target[i] - heights[i]
                val outerBand = i == 0 || i == heights.lastIndex
                val time = if (outerBand) {
                    if (delta > 0) 28f else 105f
                } else {
                    if (delta > 0) 36f else 145f
                }
                heights[i] = if (abs(delta) <= 0.004f) target[i] else heights[i] + delta * (1f - exp(-elapsed / time))
            }
            invalidateSelf()
            return needsFrame(target)
        }

        fun reset() = heights.fill(0f)

        override fun draw(canvas: Canvas) {
            val unit = minOf(bounds.width(), bounds.height()).toFloat()
            val width = unit * 0.086f
            val stride = unit * 0.178f
            val center = bounds.exactCenterY()
            val middle = heights.lastIndex / 2f
            var mean = 0f
            for (height in heights) mean += height
            mean /= heights.size
            for (i in heights.indices) {
                val x = bounds.exactCenterX() + (i - middle) * stride
                val contrast = (heights[i] + 0.95f * (heights[i] - mean)).coerceIn(0f, 1f)
                val half = unit * (0.048f + 0.422f * contrast)
                canvas.drawRoundRect(x - width / 2, center - half, x + width / 2, center + half,
                    width / 2, width / 2, paint)
            }
        }
        override fun setAlpha(alpha: Int) { paint.alpha = alpha }
        override fun setColorFilter(filter: ColorFilter?) { paint.colorFilter = filter }
        @Deprecated("Drawable opacity") override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    private class CoverPalette(loader: ClassLoader) {
        private val type = Class.forName("miui.systemui.dynamicisland.module.utils.MiPaletteUtils", false, loader)
        private val palette = type.getField("INSTANCE").also { require(it.type == type) }.get(null)
        private val int = Int::class.javaPrimitiveType!!
        private val seed = method(type, "getMainColorHCTSafely", int, Bitmap::class.java)
        private val shade = method(type, "getPaletteColorSafe", int, int, String::class.java, int)

        fun color(cover: ArtworkIcon, context: Context): IntArray? {
            val bitmap = (cover.loadDrawable(context) as? BitmapDrawable)?.bitmap ?: return null
            val main = seed.invoke(palette, bitmap) as Int
            // Native Gradient Fill 1 uses tertiary tone 14 and primary tone 12 at 60% alpha.
            fun tone(name: String, index: Int) =
                ((shade.invoke(palette, main, name, index) as Int) and 0x00ffffff) or (153 shl 24)
            return intArrayOf(tone("tertiary", 14), tone("primary", 12))
        }
    }

    private class Binding(loader: ClassLoader) {
        val palette = runCatching { CoverPalette(loader) }.onFailure {
            SystemUiGlass.diagnostic("island audio cover palette: ${it.javaClass.simpleName}")
        }.getOrNull()
        private val holder = Class.forName("miui.systemui.dynamicisland.module.IslandIconViewHolder", false, loader)
        private val parent = holder.superclass.also {
            check(it.name == "miui.systemui.dynamicisland.module.BaseIslandModuleViewHolder")
        }
        private val model = "miui.systemui.dynamicisland.model."
        private val template = Class.forName(model + "IslandTemplate", false, loader)
        private val area = Class.forName(model + "BigIslandArea", false, loader)
        private val imageText = Class.forName(model + "ImageTextInfo", false, loader)
        private val pic = Class.forName(model + "PicInfo", false, loader)
        private val data = Class.forName("com.android.systemui.plugins.miui.dynamicisland.DynamicIslandData", false, loader)
        private val lottie = Class.forName("com.airbnb.lottie.LottieAnimationView", false, loader)
        val bind = method(holder, "bind", Void.TYPE, template, data)
        val show = method(holder, "onShow", Void.TYPE)
        val hide = method(holder, "onHidden", Void.TYPE)
        val detach = method(holder, "onDetach", Void.TYPE)
        val pause = method(lottie, "pauseAnimation", Void.TYPE)
        val resume = method(lottie, "resumeAnimation", Void.TYPE)
        val play = method(lottie, "playAnimation", Void.TYPE)
        val animating = method(lottie, "isAnimating", Boolean::class.javaPrimitiveType!!)
        private val module = method(parent, "getModule", String::class.java)
        private val moduleView = method(parent, "getView", View::class.java)
        private val holderData = method(parent, "getDynamicIslandData", data)
        private val holderPic = method(holder, "getPicInfo", pic)
        private val bigArea = method(template, "getBigIslandArea", area)
        private val rightImage = method(area, "getImageTextInfoRight", imageText)
        private val rightPic = method(imageText, "getPicInfo", pic)
        private val picName = method(pic, "getPic", String::class.java)
        private val autoplay = method(pic, "getAutoplay", Boolean::class.javaObjectType)
        private val extras = method(data, "getExtras", Bundle::class.java)
        private val key = method(data, "getKey", String::class.java)
        private val mediaView = method(data, "getView", View::class.java)

        fun cover(owner: Any): ArtworkIcon? {
            val payload = holderData.invoke(owner) ?: return null
            val bundle = extras.invoke(payload) as? Bundle ?: return null
            return bundle.getBundle("miui.focus.pics")
                ?.getParcelable("miui_media_album_icon", ArtworkIcon::class.java)
        }

        fun paused(owner: Any): Boolean =
            holderPic.invoke(owner)?.let { picName.invoke(it) == "musicPause" } == true

        fun findShown(owner: Any): Pair<ImageView, Media>? {
            if (module.invoke(owner) != "moduleImageText_2") return null
            val payload = runCatching { holderData.invoke(owner) }.getOrNull() ?: return null
            val picture = holderPic.invoke(owner) ?: return null
            return findRightIcon(owner, picture, payload)
        }

        fun find(owner: Any, item: Any?, payload: Any?): Pair<ImageView, Media>? {
            if (item == null || payload == null || module.invoke(owner) != "moduleImageText_2") return null
            val area = bigArea.invoke(item) ?: return null
            val right = rightImage.invoke(area) ?: return null
            val picture = rightPic.invoke(right) ?: return null
            if (holderPic.invoke(owner) !== picture) return null
            return findRightIcon(owner, picture, payload)
        }

        private fun findRightIcon(owner: Any, picture: Any, payload: Any): Pair<ImageView, Media>? {
            val name = picName.invoke(picture)
            if (name != "musicPause" && (name != "musicWave" || autoplay.invoke(picture) != true)) return null
            val bundle = extras.invoke(payload) as? Bundle ?: return null
            if (bundle.getBundle("miui.focus.pics")?.containsKey("miui_media_album_icon") != true) return null
            val media = mediaView.invoke(payload) as? View ?: return null
            if (media.id == View.NO_ID || media.javaClass.classLoader === holder.classLoader ||
                media.resources.getResourceEntryName(media.id) != "mi_media_controls" ||
                media.javaClass.name != "com.android.systemui.statusbar.notification.mediaisland.PlayerIslandConstraintLayout") return null
            val mediaKey = (key.invoke(payload) as? String)?.takeIf { it.isNotBlank() } ?: return null
            val pkg = bundle.getString("miui.pkg.name")?.takeIf { it.isNotBlank() } ?: return null
            val userId = bundle.getInt("miui.user.id", -1)
            if (userId < 0 || !mediaKey.startsWith("$userId|$pkg|")) return null
            val root = moduleView.invoke(owner) as? View ?: return null
            val id = root.resources.getIdentifier("island_lottie", "id", "miui.systemui.plugin")
            if (id == 0) return null
            val view = root.findViewById<View>(id) as? ImageView ?: return null
            if (!lottie.isInstance(view)) return null
            return view to Media(pkg, userId)
        }
    }

    private fun method(owner: Class<*>, name: String, result: Class<*>, vararg args: Class<*>): Method =
        owner.declaredMethods.singleOrNull {
            it.name == name && !it.isBridge && !it.isSynthetic && it.parameterTypes.contentEquals(args)
        }?.takeIf { it.returnType == result }?.apply { isAccessible = true }
            ?: error("Missing or ambiguous ${owner.simpleName}.$name contract")
}
