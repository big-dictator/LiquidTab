package io.github.offlineglass.hook.adapters.wechat

import android.app.Activity
import android.content.ContextWrapper
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowInsets
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import io.github.offlineglass.hook.compat.XposedHelpers
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/** The launcher status gradient owns window policy only while native chat is hidden. */
internal object WeChatStatusGradientSurface {
    private class Surface(window: Window) {
        val window = WeakReference(window)
        val decor = WeakReference(window.decorView)
        var originalColor = window.statusBarColor
        var originalContrast = window.isStatusBarContrastEnforced
        val originalFlags = window.decorView.systemUiVisibility
        val drawings = WeakHashMap<View, Drawable>()
        val nativePadding = WeakHashMap<View, Int>()
        val nativeClips = WeakHashMap<ViewGroup, Pair<Boolean, Boolean>>()
    }
    private val windows = WeakHashMap<Window, Surface>()
    private val roots = WeakHashMap<View, Surface>()
    private val nativeStatusOwners = WeakHashMap<View, Surface>()
    private val embeddedChats = WeakHashMap<Window, WeakHashMap<View, Unit>>()
    private var writing = false
    private val layoutFlags = View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_STABLE

    fun statusHeight(root: View): Int = root.rootWindowInsets
        ?.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars())?.top
        ?: root.resources.getIdentifier("status_bar_height", "dimen", "android").takeIf { it != 0 }
            ?.let(root.resources::getDimensionPixelSize) ?: 0

    fun install(loader: ClassLoader) {
        val chatHost = XposedHelpers.findClass("com.tencent.mm.ui.tools.TestTimeForChatting", loader)
        XposedBridge.hookAllConstructors(chatHost, object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                val chat = param.thisObject as? View ?: return
                chat.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                    private var window: WeakReference<Window>? = null

                    override fun onViewAttachedToWindow(view: View) {
                        val host = windowOf(view)?.takeIf { it.peekDecorView() === view.rootView } ?: return
                        window = WeakReference(host)
                        embeddedChats.getOrPut(host) { WeakHashMap() }[view] = Unit
                        releaseForNativeChat(host, view)
                    }

                    override fun onViewDetachedFromWindow(view: View) {
                        val host = window?.get() ?: return
                        embeddedChats[host]?.remove(view)
                        window = null
                    }
                })
            }
        })
        XposedBridge.hookAllMethods(View::class.java, "setVisibility", object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                if (!chatHost.isInstance(param.thisObject)) return
                val chat = param.thisObject as View
                if (!chat.isAttachedToWindow || chat.visibility != View.VISIBLE) return
                val host = windowOf(chat) ?: return
                if (embeddedChats[host]?.containsKey(chat) == true) releaseForNativeChat(host, chat)
            }
        })
        val type = XposedHelpers.findClass("com.android.internal.policy.PhoneWindow", loader)
        XposedBridge.hookAllMethods(type, "setStatusBarColor", object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (writing) return
                val surface = windows[param.thisObject] ?: return
                surface.originalColor = param.args.firstOrNull() as? Int ?: return
                param.args[0] = Color.TRANSPARENT
            }
        })
        XposedBridge.hookAllMethods(type, "setStatusBarContrastEnforced", object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (writing) return
                val surface = windows[param.thisObject] ?: return
                surface.originalContrast = param.args.firstOrNull() as? Boolean ?: return
                param.args[0] = false
            }
        })
        val nativeStatus = XposedHelpers.findClass("com.tencent.mm.ui.statusbar.DrawStatusBarFrameLayout", loader)
        // Its dispatchDraw checks this public method around its two status paint
        // passes, while always calling super.dispatchDraw for content. The native
        // setWillNotDraw override is a no-op, so setting the flag cannot do this.
        XposedBridge.hookAllMethods(nativeStatus, "willNotDraw", object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (nativeStatusOwners.containsKey(param.thisObject)) param.result = true
            }
        })
        // The tiny final getter can be inlined into this verified paint caller.
        XposedBridge.framework().deoptimize(nativeStatus.getDeclaredMethod("dispatchDraw", android.graphics.Canvas::class.java))
        XposedBridge.hookAllMethods(View::class.java, "setPadding", object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (writing) return
                val view = param.thisObject as? View ?: return
                val surface = nativeStatusOwners[view] ?: return
                surface.nativePadding[view] = param.args[1] as Int
                param.args[1] = 0
            }
        })
    }

    private fun windowOf(view: View): Window? {
        var context = view.context
        while (context is ContextWrapper && context !is Activity) {
            val base = context.baseContext
            if (base === context) return null
            context = base
        }
        return (context as? Activity)?.window
    }

    private fun releaseForNativeChat(window: Window, chat: View) {
        if (!chat.isShown) return
        val surface = windows[window] ?: return
        surface.drawings.keys.toList().forEach(::hide)
        // Dispatch the restored status insets before the embedded layout draws.
        window.decorView.requestApplyInsets()
    }

    fun show(container: View, gradient: Drawable, host: View) {
        val window = windowOf(container) ?: return
        // The launcher can still be shown underneath the native chat during a
        // slide transition. Its window-wide policy must yield to that chat.
        val chat = embeddedChats[window]?.keys?.firstOrNull { it.isShown }
        if (chat != null) {
            releaseForNativeChat(window, chat)
            return
        }
        val decor = window.decorView
        val height = statusHeight(decor)
        if (height <= 0) return
        val surface = windows.getOrPut(window) { Surface(window) }
        roots[host] = surface
        writing = true
        try {
            var ancestor: View? = container.parent as? View
            var depth = 0
            while (ancestor != null && ancestor !== decor && depth++ < 24) {
                var type: Class<*>? = ancestor.javaClass
                var drawsStatus = false
                while (type != null) {
                    if (type.name == "com.tencent.mm.ui.statusbar.DrawStatusBarFrameLayout") { drawsStatus = true; break }
                    type = type.superclass
                }
                if (drawsStatus) {
                    if (!surface.nativePadding.containsKey(ancestor)) surface.nativePadding[ancestor] = ancestor.paddingTop
                    nativeStatusOwners[ancestor] = surface
                    if (ancestor.paddingTop != 0) ancestor.setPadding(ancestor.paddingLeft, 0, ancestor.paddingRight, ancestor.paddingBottom)
                    if (ancestor is ViewGroup) {
                        surface.nativeClips.putIfAbsent(ancestor, ancestor.clipChildren to ancestor.clipToPadding)
                        if (ancestor.clipChildren) ancestor.clipChildren = false
                        if (ancestor.clipToPadding) ancestor.clipToPadding = false
                    }
                }
                ancestor = ancestor.parent as? View
            }
            if (window.statusBarColor != Color.TRANSPARENT) window.statusBarColor = Color.TRANSPARENT
            if (window.isStatusBarContrastEnforced) window.isStatusBarContrastEnforced = false
            val flags = decor.systemUiVisibility or layoutFlags
            if (decor.systemUiVisibility != flags) decor.systemUiVisibility = flags
        } finally { writing = false }
        if (surface.drawings[host] !== gradient) {
            surface.drawings[host]?.let(host.overlay::remove)
            surface.drawings[host] = gradient
            host.overlay.add(gradient)
        }
        val bounds = gradient.bounds
        if (bounds.left != 0 || bounds.top != 0 || bounds.right != host.width || bounds.bottom != height)
            gradient.setBounds(0, 0, host.width, height)
    }

    fun hide(root: View) {
        val surface = roots.remove(root) ?: return
        val window = surface.window.get()
        val decor = surface.decor.get()
        surface.drawings.remove(root)?.let(root.overlay::remove)
        if (surface.drawings.isNotEmpty()) return
        if (window != null) {
            windows.remove(window)
            writing = true
            try {
                surface.nativePadding.forEach { (view, top) ->
                    nativeStatusOwners.remove(view)
                    view.setPadding(view.paddingLeft, top, view.paddingRight, view.paddingBottom)
                }
                surface.nativeClips.forEach { (view, flags) ->
                    view.clipChildren = flags.first; view.clipToPadding = flags.second
                }
                window.statusBarColor = surface.originalColor
                window.isStatusBarContrastEnforced = surface.originalContrast
                if (decor != null) decor.systemUiVisibility = (decor.systemUiVisibility and layoutFlags.inv()) or
                    (surface.originalFlags and layoutFlags)
            } finally { writing = false }
        }
    }
}
