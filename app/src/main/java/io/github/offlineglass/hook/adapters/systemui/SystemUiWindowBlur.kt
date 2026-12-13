package io.github.offlineglass.hook.adapters.systemui

import android.os.Handler
import android.os.Looper
import android.view.View
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import java.util.WeakHashMap

/** Independent window ownership and native frame signals. */
internal object SystemUiWindowBlur {
    private val anchors = java.util.Collections.synchronizedMap(WeakHashMap<View, SystemUiScope.Mode>())
    private val main = Handler(Looper.getMainLooper())
    fun anchor(view: View, mode: SystemUiScope.Mode) {
        if (anchors.put(view, mode) != mode) {
            if (Looper.myLooper() == Looper.getMainLooper()) SystemUiScope.invalidateOwnership()
            else main.post { SystemUiScope.invalidateOwnership() }
        }
    }
    fun scope(view: View): SystemUiScope.Mode? {
        var node: View? = view
        repeat(32) {
            val current = node ?: return null
            anchors[current]?.let { return it }
            node = current.parent as? View
        }
        return null
    }
    fun usesPopupCapture(view: View) = scope(view) == SystemUiScope.Mode.POPUP
    // One pair of framework hooks for both window types. The modal must also
    // match the exact root registered by the notification show lifecycle.
    fun installRadii() {
        for (name in listOf("setMiBackgroundBlurRadius", "setMiGlassBlurRadius")) {
            val count = if (name == "setMiGlassBlurRadius") 2 else 1
            val method = View::class.java.getMethod(name, *Array(count) { Int::class.javaPrimitiveType!! })
            XposedBridge.hookMethod(method, object : XC_MethodHook() {
                override fun beforeHookedMethod(p: MethodHookParam) {
                    if (Looper.myLooper() !== Looper.getMainLooper()) return
                    val view = p.thisObject as View
                    val params = view.layoutParams as? android.view.WindowManager.LayoutParams ?: return
                    when (params.title?.toString()) {
                        "NotificationModalWindowManager" -> SystemUiBlur.modalRadius(view, method, p.args)
                        "VolumePanelDialogController" -> SystemUiVolumePopup.windowRadius(view, method, p.args)
                    }
                }
            })
        }
    }

    fun install() {
        for (semantic in listOf("setMiBackgroundBlurRadius", "setMiBackgroundBlurMode", "setMiGlassBlurRadius")) runCatching {
            val parameters = if (semantic == "setMiGlassBlurRadius") arrayOf(Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
                else arrayOf(Int::class.javaPrimitiveType)
            val method = View::class.java.getMethod(semantic, *parameters)
            XposedBridge.hookMethod(method, object : XC_MethodHook() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    val view = p.thisObject as? View ?: return
                    val apply = {
                        if (usesPopupCapture(view)) {
                            SystemUiGlass.nativeAnimationFrame()
                        }
                    }
                    if (Looper.myLooper() == Looper.getMainLooper()) apply() else main.post { apply() }
                }
            })
        }.onFailure { SystemUiGlass.diagnostic("native window blur $semantic: ${it.javaClass.simpleName}") }
    }
}
