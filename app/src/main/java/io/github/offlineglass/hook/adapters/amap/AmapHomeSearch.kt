package io.github.offlineglass.hook.adapters.amap

import android.graphics.drawable.Drawable
import android.os.Build
import android.util.Log
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import android.widget.TextView
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.hook.GlassHostLayout
import io.github.offlineglass.hook.HookConfigReader
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import io.github.offlineglass.hook.compat.XposedHelpers
import io.github.offlineglass.hook.compat.callbacks.XC_LoadPackage

/** The native header owns its size, animation, foreground and all input. */
internal object AmapHomeSearch {
    const val TAG = "LiquidTabAmapSearch"

    fun install(param: XC_LoadPackage.LoadPackageParam) {
        if (param.processName != param.packageName) return
        runCatching {
            val base = XposedHelpers.findClass(
                "com.autonavi.bundle.amaphome.components.searchbar.BaseSearchBar", param.classLoader)
            require(FrameLayout::class.java.isAssignableFrom(base))
            val attach = base.getDeclaredMethod("onAttachedToWindow")
            require(attach.returnType == Void.TYPE)
            XposedBridge.hookMethod(attach, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val header = param.thisObject as? FrameLayout ?: return
                    if (!param.hasThrowable()) Session(header).start()
                }
            })
        }.onFailure { Log.w(TAG, "Missing native home search attachment contract", it) }
    }

    private fun View.idFor(name: String) = resources.getIdentifier(name, "id", context.packageName)

    private inline fun ViewGroup.unique(matches: (View) -> Boolean): View? {
        if (childCount !in 1..64) return null
        var found: View? = null
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            if (matches(child)) {
                if (found != null) return null
                found = child
            }
        }
        return found
    }

    private fun ViewGroup.child(id: Int) = if (id > 0) unique { it.id == id } else null

    private fun View.parentWithId(id: Int): ViewGroup? {
        if (id <= 0) return null
        var node = this
        repeat(16) {
            node = node.parent as? ViewGroup ?: return null
            if (node.id == id) return node as ViewGroup
        }
        return null
    }

    // Resolve only the immediate family of the native header and its map sibling.
    // No traversal of AJX content, detached search pages or the window tree.
    private class Session(private val header: FrameLayout) : View.OnAttachStateChangeListener,
        ViewTreeObserver.OnPreDrawListener, ViewTreeObserver.OnGlobalLayoutListener,
        ViewTreeObserver.OnWindowFocusChangeListener {
        private val headerId = header.idFor("slidecontainer_header")
        private val serviceId = header.idFor("quickservice")
        private val containerId = header.idFor("maphome_searchbar_container")
        private val ownerId = header.idFor("maphome_searchbar_bg")
        private val contentId = header.idFor("layout_searchbar_content")
        private val wordId = header.idFor("txt_hotword")
        private val voiceId = header.idFor("btn_voice")
        private val fragmentId = header.idFor("fragment_container")
        private val mapId = header.idFor("map_container")
        private val surfaceParentId = header.idFor("atmapsView")
        private val observer = header.viewTreeObserver
        private var binding: Binding? = null
        private var dirty = true
        private var failure: String? = null
        private var children = -1

        fun start() {
            header.addOnAttachStateChangeListener(this)
            observer.addOnGlobalLayoutListener(this)
            observer.addOnPreDrawListener(this)
            observer.addOnWindowFocusChangeListener(this)
        }

        private fun reject(reason: String) {
            if (reason != failure) Log.w(TAG, reason)
            failure = reason
            binding?.restore()
            binding = null
        }

        private fun resolve() {
            dirty = false
            children = header.childCount
            if (headerId <= 0 || header.id != headerId || header.parentWithId(serviceId) == null)
                return reject("Missing home quickservice header")
            val container = header.child(containerId) as? ViewGroup
                ?: return reject("Missing or ambiguous search container")
            val owner = container.child(ownerId) as? ViewGroup
                ?: return reject("Missing or ambiguous search background")
            val text = owner.child(contentId) as? ViewGroup
            if (text?.child(wordId) !is TextView || owner.child(voiceId) !is ViewGroup ||
                !owner.isClickable || !owner.hasOnClickListeners())
                return reject("Invalid native search text, voice or action")

            // With the cloud glass style, this separate sibling paints the nearly
            // opaque fill as well as the shadow. It is inserted after attachment.
            val shadow = header.unique { it !== container }
            if (children != 1 && (children != 2 || shadow == null || shadow is ViewGroup ||
                    shadow.isClickable || header.getChildAt(0) !== shadow ||
                    shadow.javaClass.name != "com.autonavi.bundle.amaphome.components.searchbar.SearchBarGlassEffect\$SearchBarShadowView"))
                return reject("Unexpected home search decoration")
            val content = header.parentWithId(android.R.id.content)
            val host = content?.unique { it is GlassHostLayout } as? GlassHostLayout
            val scene = header.parentWithId(fragmentId)?.parent as? ViewGroup
            val map = scene?.child(mapId) as? ViewGroup
            val maps = map?.child(surfaceParentId) as? ViewGroup
            val surface = maps?.unique { it is SurfaceView } as? SurfaceView
            val old = binding
            if (old == null || old.owner !== owner || old.container !== container || old.shadow !== shadow) {
                old?.restore()
                binding = Binding(header, container, owner, shadow)
            }
            binding?.host = host
            binding?.surface = surface
            if (surface == null && failure != "map") Log.w(TAG, "No unique SurfaceView under map_container/atmapsView")
            failure = if (surface == null) "map" else null
        }

        override fun onPreDraw(): Boolean {
            try {
                if (dirty || children != header.childCount) resolve()
                val current = binding ?: return true
                val config = current.host?.config ?: HookConfigReader.cachedSnapshot(header.context.packageName)
                if (config == null || !config.enabled) current.restore()
                else current.update(config)
            } catch (error: Throwable) {
                Log.w(TAG, "Home search material unavailable", error)
                close()
            }
            return true
        }

        override fun onGlobalLayout() { dirty = true }
        override fun onWindowFocusChanged(hasFocus: Boolean) {
            if (!hasFocus) binding?.pause() else header.invalidate()
        }
        private fun close() {
            header.removeOnAttachStateChangeListener(this)
            if (observer.isAlive) {
                observer.removeOnPreDrawListener(this)
                observer.removeOnGlobalLayoutListener(this)
                observer.removeOnWindowFocusChangeListener(this)
            }
            binding?.restore()
            binding = null
        }
        override fun onViewAttachedToWindow(v: View) = Unit
        override fun onViewDetachedFromWindow(v: View) = close()
    }

    private class Binding(val header: ViewGroup, val container: ViewGroup, val owner: ViewGroup, val shadow: View?) {
        var host: GlassHostLayout? = null
        var surface: SurfaceView? = null
        private val glass = AmapHomeMaterial(owner)
        private val blur = if (Build.VERSION.SDK_INT >= 37) AmapMapBlur() else null
        private var original: Drawable? = null
        private var outer: Drawable? = null
        private var inner: Drawable? = null
        private var shadowAlpha = 1f
        private var active = false
        private var visible = false

        fun update(config: GlassConfig) {
            if (owner.width <= 0 || owner.height <= 0 || !owner.isShown || owner.windowVisibility != View.VISIBLE ||
                !owner.hasWindowFocus() ||
                header.alpha == 0f || container.alpha == 0f || owner.alpha == 0f) return pause()
            if (!active || owner.background != null) {
                original = owner.background
                if (original != null) owner.background = null
            }
            if (!active || header.background != null) {
                outer = header.background
                if (outer != null) header.background = null
            }
            if (!active || container.background !== glass) {
                inner = container.background
                container.background = glass
            }
            if (shadow != null && (!active || shadow.alpha != 0f)) {
                shadowAlpha = shadow.alpha
                shadow.alpha = 0f
            }
            active = true
            glass.configure(config, host, !visible)
            visible = true
            blur?.sync(owner, surface, glass.radius, glass.blurPx)
        }

        fun pause() {
            if (!visible) return
            visible = false
            blur?.clear()
            glass.pause()
        }

        fun restore() {
            pause()
            if (!active) return
            if (owner.background == null && original != null) owner.background = original
            if (container.background === glass) container.background = inner
            if (header.background == null && outer != null) header.background = outer
            if (shadow?.alpha == 0f) shadow.alpha = shadowAlpha
            glass.release()
            active = false
        }
    }
}
