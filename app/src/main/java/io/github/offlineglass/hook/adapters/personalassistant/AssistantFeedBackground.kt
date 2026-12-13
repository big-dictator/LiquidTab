package io.github.offlineglass.hook.adapters.personalassistant

import android.view.View
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import java.lang.ref.WeakReference
import java.lang.reflect.Modifier

/** Arm the launcher before a navigation gesture, using the exact overlay window. */
internal object AssistantFeedBackground {
    private var active: WeakReference<View>? = null
    private var enabled = false
    private var focused = false

    fun configure(value: Boolean) {
        enabled = value
        update()
    }

    private fun update(left: Boolean = false) {
        val view = active?.get()
        val now = enabled && !left && view != null && AssistantGlass.inOverlay(view) && view.hasWindowFocus()
        if (now == focused) return
        focused = now
        // Focus loss keeps a short hold for the covering panel. Horizontal departure
        // and configuration changes simply disarm the next navigation gesture.
        val covered = !now && enabled && !left && view?.isAttachedToWindow == true
        AssistantDesktopReturn.feedFocus(if (now) view?.windowToken else null, covered)
        if (covered && view != null) AssistantWallpaperHold.cover(view)
    }

    fun install(loader: ClassLoader) {
        val owner = Class.forName("${AssistantGlass.PACKAGE}.core.view.AssistContentView", false, loader)
            .asSubclass(View::class.java)
        val enter = owner.getDeclaredMethod("onEnter", Boolean::class.javaPrimitiveType)
        val focus = owner.getDeclaredMethod("onWindowFocusChanged", Boolean::class.javaPrimitiveType)
        val leave = owner.getDeclaredMethod("onLeave")
        val detach = owner.getDeclaredMethod("onDetachedFromWindow")
        val callbacks = listOf(enter, focus, leave, detach)
        require(callbacks.all { it.returnType == Void.TYPE && !Modifier.isStatic(it.modifiers) })
        callbacks.forEach { method ->
            XposedBridge.hookMethod(method, object : XC_MethodHook() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    if (p.hasThrowable() || !AssistantGlass.onMain()) return
                    val view = p.thisObject as View
                    when (method) {
                        enter, focus -> if (AssistantGlass.inOverlay(view)) {
                            active = WeakReference(view)
                            update()
                        }
                        else -> if (active?.get() === view) {
                            active = null
                            update(left = true)
                        }
                    }
                }
            })
        }
    }
}
