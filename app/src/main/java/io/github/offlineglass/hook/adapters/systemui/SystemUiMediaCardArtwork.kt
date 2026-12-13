package io.github.offlineglass.hook.adapters.systemui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Looper
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import java.lang.ref.WeakReference
import java.lang.reflect.Proxy
import java.util.WeakHashMap
import kotlin.math.roundToInt

/** Adapts the native notification artwork feed at the shared Control Center media metadata boundary. */
internal object SystemUiMediaCardArtwork {
    private val bridges = WeakHashMap<ClassLoader, Bridge>()

    fun install(loader: ClassLoader, hooks: MutableList<XC_MethodHook.Unhook>) {
        val installed = mutableListOf<XC_MethodHook.Unhook>()
        runCatching {
            val bridge = Bridge(loader)
            bridge.install(installed)
            hooks.addAll(installed)
            bridges[loader] = bridge
        }.onFailure {
            installed.forEach { hook -> hook.unhook() }
            SystemUiGlass.diagnostic("media artwork contract: ${it.javaClass.simpleName} ${it.message}")
        }
    }

    fun forget(loader: ClassLoader) {
        bridges.remove(loader)?.bind(null)
    }

    fun refresh() = bridges.values.forEach { it.refresh() }

    private class Bridge(private val loader: ClassLoader) {
        private val plugin = loader.loadClass("miui.systemui.miplay.MiPlayPluginImpl")
        private val controller = loader.loadClass("com.android.systemui.MiPlayController")
        private val controllerInstance = controller.getField("INSTANCE").get(null)
        private val model = loader.loadClass("com.android.systemui.MiPlayDetailViewModel")
        private val modelInstance = model.getField("INSTANCE").get(null)
        private val liveData = loader.loadClass("androidx.lifecycle.LiveData")
        private val getValue = liveData.getMethod("getValue")
        private val source = loader.loadClass("com.miui.miplay.audio.data.MediaMetaData")
        private val getArt = SystemUiMemberContract.unique(source, "getArt", Bitmap::class.java)
        private val getTitle = SystemUiMemberContract.unique(source, "getTitle", CharSequence::class.java)
        private val getId = SystemUiMemberContract.unique(source, "getMediaId", String::class.java)
        private val media = SystemUiMemberContract.unique(model, "getMMediaMetaData", liveData).invoke(modelInstance)
        private val casting = SystemUiMemberContract.unique(model, "getMIsCasting", liveData).invoke(modelInstance)
        private val sourcePackage = SystemUiMemberContract.unique(model, "getSourcePackage", String::class.java)
        private val nativeArt = SystemUiMemberContract.unique(model, "getMediaDataManagerArt", Drawable::class.java)
        private val publish = SystemUiMemberContract.unique(model, "onMediaDataLoaded", Void.TYPE,
            String::class.java, Drawable::class.java)
        private val managerType = loader.loadClass("com.android.systemui.plugins.MediaDataManagerInterface")
        private val listenerType = SystemUiMemberContract.artworkListener(managerType, Drawable::class.java)
        private val onArtLoaded = SystemUiMemberContract.unique(listenerType, "onMediaDataLoaded", Void.TYPE,
            String::class.java, Drawable::class.java)
        private val getManager = SystemUiMemberContract.unique(controller, "getMediaDataManager", managerType)
        private val setManager = SystemUiMemberContract.unique(controller, "setMediaDataManager", Void.TYPE, managerType)
        private val addListener = SystemUiMemberContract.unique(managerType, "addArtListener", Void.TYPE, listenerType)
        private val removeListener = SystemUiMemberContract.unique(managerType, "removeArtListener", Void.TYPE, listenerType)
        private val readArt = SystemUiMemberContract.unique(managerType, "getMediaArtDrawable", Drawable::class.java, String::class.java)
        private var manager: Any? = null
        private var destroyed = false
        private var listener: Any? = null
        private data class Track(val pkg: String, val id: String?, val title: String?)
        private var queried: Track? = null
        private var queriedArt: Drawable? = null
        private var lastDrawable = WeakReference<Drawable>(null)
        private var lastBitmap: Bitmap? = null

        fun install(hooks: MutableList<XC_MethodHook.Unhook>) {
            val onDestroyed = SystemUiMemberContract.unique(plugin, "onDestroyed", Void.TYPE)
            val onCreated = SystemUiMemberContract.unique(plugin, "onCreated", Void.TYPE)
            hooks += XposedBridge.hookMethod(setManager, object : XC_MethodHook() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    if (!p.hasThrowable() && SystemUiGlass.config?.enabled == true) bind(p.args[0])
                }
            })
            hooks += XposedBridge.hookMethod(onCreated, object : XC_MethodHook() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    if (p.hasThrowable()) return
                    destroyed = false
                    refresh()
                }
            })
            hooks += XposedBridge.hookMethod(onDestroyed, object : XC_MethodHook() {
                override fun beforeHookedMethod(p: MethodHookParam) {
                    destroyed = true
                    bind(null)
                }
            })
            // Both the main adapter and detail header read the source bitmap. Supplying
            // the getter keeps the original metadata and the two native animations intact.
            hooks += XposedBridge.hookMethod(getArt, object : XC_MethodHook() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    if (p.hasThrowable() || SystemUiGlass.config?.enabled != true ||
                        !Looper.getMainLooper().isCurrentThread || usable(p.result as? Bitmap)) return
                    runCatching { fallback(p.thisObject)?.let { p.result = it } }
                        .onFailure { SystemUiGlass.diagnostic("media artwork fallback: ${it.javaClass.simpleName}") }
                }
            })
            // AOT can inline the trivial getter in these infrequent metadata handlers.
            runCatching {
                val header = loader.loadClass("com.android.systemui.QSControlMiPlayDetailHeader")
                val companion = loader.loadClass("com.android.systemui.MiPlayMediaPlayerAdapter").getField("Companion").type
                val target = loader.loadClass("miui.systemui.controlcenter.media.MediaPlayerMetaData")
                listOf(SystemUiMemberContract.unique(companion, "convert", target, source, target),
                    SystemUiMemberContract.unique(header, "handleCoverUpdate", Void.TYPE, source),
                    SystemUiMemberContract.unique(header, "updateCover", Void.TYPE, source, Boolean::class.javaPrimitiveType))
                    .forEach { XposedBridge.framework().deoptimize(it) }
            }.onFailure { SystemUiGlass.diagnostic("media artwork callers: ${it.message}") }
            refresh()
        }

        fun refresh() {
            runCatching { bind(if (!destroyed && SystemUiGlass.config?.enabled == true) getManager.invoke(controllerInstance) else null) }
                .onFailure { SystemUiGlass.diagnostic("media artwork manager: ${it.javaClass.simpleName}") }
        }

        fun bind(next: Any?) {
            if (manager === next) return
            val previousManager = manager
            val previousListener = listener
            manager = null
            listener = null
            queried = null
            queriedArt = null
            lastDrawable.clear()
            lastBitmap = null
            runCatching {
                if (previousManager != null && previousListener != null) removeListener.invoke(previousManager, previousListener)
                if (next == null || !managerType.isInstance(next)) return
                val observer = Proxy.newProxyInstance(listenerType.classLoader, arrayOf(listenerType)) { proxy, method, args ->
                    when {
                        method == onArtLoaded -> {
                            if (proxy === listener && SystemUiGlass.config?.enabled == true) {
                                runCatching delivery@{
                                    val pkg = args?.get(0) as? String ?: return@delivery
                                    val drawable = args[1] as? Drawable
                                    if (queried?.pkg == pkg) queriedArt = drawable
                                    val prior = if (pkg == sourcePackage.invoke(modelInstance))
                                        nativeArt.invoke(modelInstance) as? Drawable else null
                                    if (drawable == null || !sameArt(prior, drawable))
                                        publish.invoke(modelInstance, pkg, drawable)
                                }.onFailure { SystemUiGlass.diagnostic("media artwork delivery: ${it.javaClass.simpleName}") }
                            }
                            null
                        }
                        method.name == "hashCode" -> System.identityHashCode(proxy)
                        method.name == "equals" -> proxy === args?.firstOrNull()
                        method.name == "toString" -> "LiquidTab media artwork listener"
                        else -> null
                    }
                }
                addListener.invoke(next, observer)
                manager = next
                listener = observer
                SystemUiGlass.diagnostic("notification artwork listener bound")
            }.onFailure { SystemUiGlass.diagnostic("media artwork listener: ${it.javaClass.simpleName}") }
        }

        private fun sameArt(prior: Drawable?, next: Drawable) = prior === next ||
            (prior is BitmapDrawable && next is BitmapDrawable && prior.bitmap === next.bitmap)

        private fun fallback(input: Any): Bitmap? {
            if (getValue.invoke(media) !== input || getValue.invoke(casting) == true) return null
            val pkg = (sourcePackage.invoke(modelInstance) as? String)?.takeIf(String::isNotBlank) ?: return null
            val current = Track(pkg, getId.invoke(input) as? String, getTitle.invoke(input)?.toString())
            if (current != queried) {
                val previous = queried
                queried = current
                // Only backfill when joining a session already in progress. Later tracks
                // arrive through the listener, without another synchronous Icon.loadDrawable.
                queriedArt = nativeArt.invoke(modelInstance) as? Drawable
                if (queriedArt == null && previous?.pkg != pkg && manager != null) {
                    // The system owns a mutable main-thread media map. Defer its one
                    // Icon.loadDrawable lookup until idle, outside the tap/flip path.
                    Looper.myQueue().addIdleHandler {
                        runCatching {
                            val owner = manager
                            if (owner != null && queried === current && queriedArt == null &&
                                sourcePackage.invoke(modelInstance) == pkg && getValue.invoke(casting) != true) {
                                val restored = readArt.invoke(owner, pkg) as? Drawable
                                if (restored != null) {
                                    queriedArt = restored
                                    publish.invoke(modelInstance, pkg, restored)
                                }
                            }
                        }.onFailure { SystemUiGlass.diagnostic("media artwork restore: ${it.javaClass.simpleName}") }
                        false
                    }
                }
            }
            return queriedArt?.let(::bitmap)
        }

        private fun bitmap(drawable: Drawable): Bitmap? {
            if (drawable is BitmapDrawable) return drawable.bitmap.takeIf(::usable)
            if (lastDrawable.get() === drawable && usable(lastBitmap)) return lastBitmap
            val width = drawable.intrinsicWidth
            val height = drawable.intrinsicHeight
            if (width <= 1 || height <= 1) return null
            val scale = minOf(1f, 384f / maxOf(width, height))
            val bitmap = Bitmap.createBitmap((width * scale).roundToInt().coerceAtLeast(1),
                (height * scale).roundToInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
            val bounds = Rect(drawable.bounds)
            try {
                drawable.setBounds(0, 0, bitmap.width, bitmap.height)
                drawable.draw(Canvas(bitmap))
            } finally {
                drawable.bounds = bounds
            }
            lastDrawable = WeakReference(drawable)
            lastBitmap = bitmap
            return bitmap
        }

        private fun usable(bitmap: Bitmap?) = bitmap != null && !bitmap.isRecycled && bitmap.width > 1 && bitmap.height > 1
    }
}
