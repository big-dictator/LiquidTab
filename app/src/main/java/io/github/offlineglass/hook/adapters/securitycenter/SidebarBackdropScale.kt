package io.github.offlineglass.hook.adapters.securitycenter

import android.graphics.Rect
import android.os.Looper
import android.view.View
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import java.util.WeakHashMap

/** The PassBlur buffer belongs to ViewRootImpl. Each animated glass surface
 * defines its own capture bounds on the same RenderNode that consumes them. */
internal class SidebarBackdropScale {
    private val view = View::class.java
    private val int = Integer.TYPE
    private val mode = view.getMethod("getMiBackgroundBlurMode")
    private val setMode = view.getMethod("setMiBackgroundBlurMode", int)
    private val elementMode = view.getMethod("getMiViewBlurMode")
    private val setElementMode = view.getMethod("setMiViewBlurMode", int)
    private val pass = view.getMethod("getPassWindowBlurEnabled")
    private val setPass = view.getMethod("setPassWindowBlurEnabled", java.lang.Boolean.TYPE)
    private val blurType = view.getMethod("getMiBackgroundBlurType")
    private val setBlurType = view.getMethod("setMiBackgroundBlurType", int)
    private val source = view.getMethod("getBackGroundBlurContainer")
    private val choose = view.getMethod("chooseBackgroundBlurContainer", view)
    private val rootImpl = view.getMethod("getViewRootImpl")
    private val getRequest = view.getMethod("getReqSfScale")
    private val textureScale = view.getMethod("getPassTextureScale")
    private val setTextureScale = view.getMethod("setPassTextureScale", java.lang.Float.TYPE)
    private val fullResolutionProfile = runCatching {
        Class.forName("android.os.SystemProperties", false, null)
            .getMethod("getInt", String::class.java, int)
            .invoke(null, "persist.sys.background_blur_no_scale_hwui", 100) == 100
    }.getOrDefault(false)
    private class Host(val source: View?, var nativeMode: Int, var nativeElement: Int,
                       var nativeType: Int, var nativePass: Boolean, var shown: Boolean,
                       var transparent: Boolean, val nativeTextureScale: Float) {
        var sharedPlate = false
        val drawsMaterial: Boolean get() = shown && !transparent && !sharedPlate
    }
    private val hosts = WeakHashMap<View, Host>()
    private var writing = false

    init {
        intercept(setMode) { state, value ->
            state.nativeMode = value as Int
            if (state.drawsMaterial) 1 else 0
        }
        intercept(setElementMode) { state, value ->
            state.nativeElement = value as Int
            if (state.drawsMaterial) 1 else 0
        }
        intercept(setBlurType) { state, value -> state.nativeType = value as Int; NO_DOWNSAMPLE }
        intercept(setPass) { state, value -> state.nativePass = value as Boolean; state.shown }
        XposedBridge.hookMethod(view.getMethod("onVisibilityAggregated", java.lang.Boolean.TYPE), object : XC_MethodHook() {
            override fun afterHookedMethod(p: MethodHookParam) {
                if (writing || Looper.myLooper() !== Looper.getMainLooper()) return
                val state = hosts[p.thisObject] ?: return
                val visible = p.args[0] == true
                if (state.shown == visible) return
                state.shown = visible
                write { configurePass(p.thisObject as View, state) }
            }
        })
        XposedBridge.hookMethod(view.getMethod("setAlpha", java.lang.Float.TYPE), object : XC_MethodHook() {
            override fun afterHookedMethod(p: MethodHookParam) {
                if (p.hasThrowable() || Looper.myLooper() !== Looper.getMainLooper()) return
                val state = hosts[p.thisObject] ?: return
                val transparent = (p.args[0] as Float) <= 0f
                if (state.transparent == transparent) return
                state.transparent = transparent
                if (state.shown) write { configureMaterial(p.thisObject as View, state.drawsMaterial) }
            }
        })
    }

    private fun intercept(method: java.lang.reflect.Method, replace: (Host, Any?) -> Any) {
        XposedBridge.hookMethod(method, object : XC_MethodHook() {
            override fun beforeHookedMethod(p: MethodHookParam) {
                if (writing || Looper.myLooper() !== Looper.getMainLooper()) return
                val state = hosts[p.thisObject] ?: return
                p.args[0] = replace(state, p.args[0])
            }
        })
    }

    private inline fun write(block: () -> Unit) {
        val previous = writing
        writing = true
        try { block() } finally { writing = previous }
    }

    fun owns(host: View) = hosts.containsKey(host)

    fun attach(host: View, panel: View, plate: Boolean = false) {
        if (owns(host)) return
        val outer = panel.parent as? View ?: return
        if (plate) {
            if (host.parent !== outer) return
        } else if (host.parent !== panel && (host.parent as? View)?.parent !== panel) return
        val originalSource = source.invoke(host) as? View
        if (originalSource != null && originalSource !== host && originalSource !== panel && originalSource !== outer) return
        val originalMode = mode.invoke(host) as Int
        val originalElement = elementMode.invoke(host) as Int
        if (originalMode !in 0..1 || originalElement !in 0..1) return
        val state = Host(originalSource, originalMode, originalElement, blurType.invoke(host) as Int,
            pass.invoke(host) as Boolean, host.isShown && host.windowVisibility == View.VISIBLE,
            host.alpha <= 0f, textureScale.invoke(host) as Float)
        hosts[host] = state
        try {
            write {
                // With both modes enabled the native node is its own blur container.
                // A selected external container gives the material that container's crop.
                if (originalSource != null) choose.invoke(host, null)
                setBlurType.invoke(host, NO_DOWNSAMPLE)
                check(blurType.invoke(host) == NO_DOWNSAMPLE)
                // Register a new consumer at the HWUI profile's resolution so
                // the first animation does not resize a quarter-scale buffer.
                if (!state.nativePass && fullResolutionProfile) setTextureScale.invoke(host, 1f)
                configurePass(host, state)
                check(elementMode.invoke(host) == if (state.drawsMaterial) 1 else 0)
            }
        } catch (e: Exception) {
            detach(host)
            throw e
        }
    }

    fun useSharedPlate(host: View, shared: Boolean) {
        val state = hosts[host] ?: return
        if (state.sharedPlate == shared) return
        state.sharedPlate = shared
        write { configureMaterial(host, state.drawsMaterial) }
    }

    private fun configurePass(host: View, state: Host) {
        if (state.shown) setPass.invoke(host, true)
        configureMaterial(host, state.drawsMaterial)
        if (!state.shown) setPass.invoke(host, false)
    }

    private fun configureMaterial(host: View, draw: Boolean) {
        val wanted = if (draw) 1 else 0
        if (elementMode.invoke(host) != wanted) setElementMode.invoke(host, wanted)
        if (mode.invoke(host) != wanted) setMode.invoke(host, wanted)
    }

    fun detach(host: View) {
        val state = hosts.remove(host) ?: return
        write {
            if (textureScale.invoke(host) != state.nativeTextureScale) setTextureScale.invoke(host, state.nativeTextureScale)
            if (state.nativePass) setPass.invoke(host, true)
            if (state.source != null) choose.invoke(host, state.source)
            setBlurType.invoke(host, state.nativeType)
            setElementMode.invoke(host, state.nativeElement)
            setMode.invoke(host, state.nativeMode)
            if (!state.nativePass) setPass.invoke(host, false)
        }
    }

    fun describe(host: View): String = runCatching {
        val impl = rootImpl.invoke(host)
        val type = rootImpl.returnType
        val size = type.getDeclaredField("mDispRect").apply { isAccessible = true }.get(impl) as Rect
        val submitted = type.getDeclaredField("mLastSfScale").apply { isAccessible = true }.getFloat(impl)
        val local = owns(host) && source.invoke(host) == null && mode.invoke(host) == 1 && elementMode.invoke(host) == 1
        "localSource=$local visible=${host.isShown} pass=${pass.invoke(host)} " +
            "providerType=${blurType.invoke(host)} renderer=${getRequest.invoke(host.rootView)} " +
            "submitted=$submitted input=${size.width()}x${size.height()}"
    }.getOrDefault("sampling state unavailable")

    companion object {
        // MiBackgroundBlurType 2 selects HWUI's background_blur_no_scale_hwui profile.
        private const val NO_DOWNSAMPLE = 2
    }
}
