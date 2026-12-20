package io.github.offlineglass.hook.adapters.wechat

import android.app.Activity
import android.content.ContextWrapper
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import io.github.offlineglass.hook.glasmio.EdgeBlurBackdrop
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowInsets
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/** The window overlay can move to a different ancestor during a conversation slide. */
internal open class WeChatStatusGradient(colors: IntArray) :
    GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, colors) {
    private val blur = EdgeBlurBackdrop()
    private var target = WeakReference<View>(null)

    private var progressive = false
    fun update(host: View, page: View?, enabled: Boolean) {
        if (progressive != enabled) {
            progressive = enabled
            invalidateSelf()
        }
        if (target.get() !== host) target = WeakReference(host)
        if (blur.sync(host, page)) invalidateSelf()
    }

    fun release() {
        target.clear()
        blur.clear()
    }

    override fun draw(canvas: Canvas) {
        val host = target.get()
        if (!progressive) super.draw(canvas) else if (host != null) blur.draw(canvas, host, bounds)
    }
}

/** Share transparent status-bar ownership between the launcher and reconstructed conversations. */
internal object WeChatStatusGradientSurface {
    private class Surface(window: Window, val extendsIntoStatus: Boolean = true) {
        val window = WeakReference(window)
        val decor = WeakReference(window.decorView)
        var originalColor = window.statusBarColor
        var originalContrast = window.isStatusBarContrastEnforced
        var statusColor = Color.TRANSPARENT
        val originalFlags = window.decorView.systemUiVisibility
        val drawings = WeakHashMap<View, Drawing>()
        val nativePadding = WeakHashMap<View, Int>()
        val nativeClips = WeakHashMap<ViewGroup, Pair<Boolean, Boolean>>()
        var profilePainter: WeakReference<View>? = null
        var profileViewport: ProfileViewport? = null
        var profileBound = false
    }

    internal class ProfileViewport(branch: View) {
        private val content = WeakReference(branch)
        var inset = 0
            internal set

        // Padding can be changed before the wrapper consumes it in layout.
        fun toolbarOffset(): Int = content.get()?.let { (inset - it.top).coerceIn(0, inset) } ?: 0
    }
    private class Drawing(host: View, val drawable: Drawable) {
        val host = WeakReference(host)

        fun remove() {
            host.get()?.overlay?.remove(drawable)
            (drawable as? WeChatStatusGradient)?.release()
        }
    }
    private class ProfilePaint(val tint: ColorDrawable, var height: Int)
    private val windows = WeakHashMap<Window, Surface>()
    private val roots = WeakHashMap<View, Surface>()
    private val nativeStatusOwners = WeakHashMap<View, Surface>()
    private val conversationStatusOwners = WeakHashMap<View, Unit>()
    private val profileStatusOwners = WeakHashMap<View, ProfilePaint>()
    private var nativeStatusType: Class<out ViewGroup>? = null
    private val observedChatLayouts = WeakHashMap<View, Unit>()
    private val embeddedChats = WeakHashMap<Window, WeakHashMap<View, WeakReference<View>>>()
    private val chatBounds = Rect()
    private val windowBounds = Rect()
    private val decorPosition = IntArray(2)
    private val conversationPosition = IntArray(2)
    private val drawingPosition = IntArray(2)
    private var writing = false
    private val layoutFlags = View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_STABLE

    fun statusHeight(root: View): Int = root.rootWindowInsets
        ?.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars())?.top
        ?: root.resources.getIdentifier("status_bar_height", "dimen", "android").takeIf { it != 0 }
            ?.let(root.resources::getDimensionPixelSize) ?: 0

    fun setConversationStatusPaint(view: View, visible: Boolean) {
        if (visible) conversationStatusOwners.remove(view) else conversationStatusOwners[view] = Unit
        view.invalidate()
    }

    fun conversationColors(dark: Boolean): IntArray {
        val rgb = if (dark) 0x0018181B else 0x00FFFFFF
        return IntArray(17) { index ->
            val t = index / 16f
            val alpha = (160f * (1f - t * t * (3f - 2f * t))).toInt()
            (alpha shl 24) or rgb
        }
    }

    fun showConversation(owner: View, gradient: WeChatStatusGradient, page: View?, progressive: Boolean) {
        val window = windowOf(owner)?.takeIf { it.peekDecorView() === owner.rootView } ?: return
        val decor = window.decorView
        val height = statusHeight(decor)
        if (height <= 0 || owner.width <= 0) return
        decor.getLocationInWindow(decorPosition)
        owner.getLocationInWindow(conversationPosition)
        // The toolbar owner can start below an edge-to-edge wrapper's status
        // inset even while the message scene already draws into that region.
        // Mount on the nearest ancestor that contains the window's top band.
        var host: View = owner
        var top: Int
        var depth = 0
        while (true) {
            host.getLocationInWindow(drawingPosition)
            top = decorPosition[1] - drawingPosition[1]
            if (top >= 0 && top + height <= host.height) break
            if (host === decor || depth++ >= 24) return
            host = host.parent as? View ?: return
        }
        // Keep the overlay aligned to the moving chat rather than filling any
        // portion of the launcher that is still visible during a room slide.
        val left = conversationPosition[0] - drawingPosition[0]
        val surface = windows.getOrPut(window) { Surface(window) }
        roots[owner] = surface
        writing = true
        try { applyWindow(window) } finally { writing = false }
        draw(surface, owner, gradient, height, host, left, top)
        gradient.update(host, page, progressive)
    }

    fun showProfile(
        window: Window,
        header: View,
        color: Int,
        drawsUnderStatus: Boolean = false,
        scrollingContent: ViewGroup? = null,
    ): ProfileViewport? {
        val decor = window.decorView
        val height = statusHeight(decor)
        if (height <= 0 || decor.width <= 0) return null
        val surface = windows.getOrPut(window) { Surface(window, extendsIntoStatus = false) }
        if (surface.extendsIntoStatus) return null
        roots[decor] = surface
        if (!surface.profileBound) {
            surface.profileBound = true
            val type = nativeStatusType
            val chain = generateSequence(header.parent as? ViewGroup) { it.parent as? ViewGroup }
                .take(24).takeWhile { it !== decor }.toList()
            val painter = chain.firstOrNull { type?.isInstance(it) == true }
            if (painter != null) {
                val origin = IntArray(2)
                painter.getLocationInWindow(origin)
                if (origin[1] == 0) {
                    for (ancestor in chain) {
                        openProfileClipping(surface, ancestor)
                        if (ancestor === painter) break
                    }
                    surface.profilePainter = WeakReference(painter)
                    profileStatusOwners[painter] = ProfilePaint(ColorDrawable(color), height)
                    if (scrollingContent != null) {
                        openProfileViewport(surface, painter, header, scrollingContent, height)
                    }
                    painter.invalidate()
                }
            }
        }
        val painter = surface.profilePainter?.get()
        val paint = painter?.let(profileStatusOwners::get)
        surface.statusColor = if (paint != null || drawsUnderStatus) Color.TRANSPARENT else color
        writing = true
        try {
            if (painter != null && surface.profileViewport != null) {
                surface.profileViewport?.inset = surface.nativePadding[painter] ?: 0
                if (painter.paddingTop != 0) {
                    painter.setPadding(painter.paddingLeft, 0, painter.paddingRight, painter.paddingBottom)
                }
            }
            if (window.statusBarColor != surface.statusColor) window.statusBarColor = surface.statusColor
            if (window.isStatusBarContrastEnforced) window.isStatusBarContrastEnforced = false
        } finally { writing = false }
        if (paint != null) {
            if (paint.tint.color != color || paint.height != height) {
                paint.tint.color = color
                paint.height = height
                painter.invalidate()
            }
        } else if (!drawsUnderStatus) {
            val tint = surface.drawings[decor]?.drawable as? ColorDrawable ?: ColorDrawable(color)
            if (tint.color != color) tint.color = color
            draw(surface, decor, tint, height)
        }
        return surface.profileViewport
    }

    private fun openProfileViewport(surface: Surface, painter: ViewGroup, header: View, scrollingContent: ViewGroup, height: Int) {
        val padding = painter.paddingTop
        if (padding != height) return
        val path = generateSequence(scrollingContent) { it.parent as? ViewGroup }
            .take(24).takeWhile { it !== painter }.toList()
        val branch = path.lastOrNull()?.takeIf { it.parent === painter && it.top == padding } ?: return
        // The toolbar and list must be laid out in the same inset branch.
        if (generateSequence(header) { it.parent as? View }.take(24).none { it === branch }) return
        path.forEach { openProfileClipping(surface, it) }
        surface.nativePadding[painter] = padding
        nativeStatusOwners[painter] = surface
        surface.profileViewport = ProfileViewport(branch)
    }

    private fun openProfileClipping(surface: Surface, ancestor: ViewGroup) {
        surface.nativeClips.putIfAbsent(ancestor, ancestor.clipChildren to ancestor.clipToPadding)
        ancestor.clipChildren = false
        ancestor.clipToPadding = false
    }

    fun install(loader: ClassLoader) {
        installEmbeddedChatOwnership(loader)
        val type = WeChatUiHooks.findClass("com.android.internal.policy.PhoneWindow", loader)
        WeChatUiHooks.hookAllMethods(type, "setStatusBarColor", object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (writing) return
                val surface = windows[param.thisObject] ?: return
                surface.originalColor = param.args.firstOrNull() as? Int ?: return
                param.args[0] = surface.statusColor
            }
        })
        WeChatUiHooks.hookAllMethods(type, "setStatusBarContrastEnforced", object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (writing) return
                val surface = windows[param.thisObject] ?: return
                surface.originalContrast = param.args.firstOrNull() as? Boolean ?: return
                param.args[0] = false
            }
        })
        installNativeStatusPaint(loader)
    }

    private const val CHAT_LAYOUT = "com.tencent.mm.pluginsdk.ui.chat.ChattingUILayout"

    fun bindExisting(chat: View) {
        if (chat !is ViewGroup || !WeChatChatInsets.hasType(chat, CHAT_LAYOUT) ||
            observedChatLayouts.put(chat, Unit) != null) return
        val listener = object : View.OnAttachStateChangeListener {
            private var window: WeakReference<Window>? = null

            override fun onViewAttachedToWindow(view: View) {
                val chatContainer = WeChatChatInsets.embeddedHost(view) ?: return
                val owner = windowOf(view)?.takeIf { it.peekDecorView() === view.rootView } ?: return
                window = WeakReference(owner)
                embeddedChats.getOrPut(owner) { WeakHashMap() }[view] = WeakReference(chatContainer)
            }

            override fun onViewDetachedFromWindow(view: View) {
                window?.get()?.let { owner -> embeddedChats[owner]?.remove(view) }
                window = null
            }
        }
        chat.addOnAttachStateChangeListener(listener)
        if (chat.isAttachedToWindow) listener.onViewAttachedToWindow(chat)
    }

    private fun installEmbeddedChatOwnership(loader: ClassLoader) {
        val chatLayout = runCatching {
            WeChatUiHooks.findClass(CHAT_LAYOUT, loader).asSubclass(ViewGroup::class.java)
        }.getOrNull() ?: return
        WeChatUiHooks.hookAllConstructors(chatLayout, object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                bindExisting(param.thisObject as? View ?: return)
            }
        })
    }

    private fun installNativeStatusPaint(loader: ClassLoader) {
        val nativeStatus = runCatching {
            WeChatUiHooks.findClass("com.tencent.mm.ui.statusbar.DrawStatusBarFrameLayout", loader)
                .asSubclass(ViewGroup::class.java)
        }.getOrNull() ?: return
        val paint = runCatching { nativeStatus.getDeclaredMethod("dispatchDraw", android.graphics.Canvas::class.java) }
            .getOrNull() ?: return
        // Its dispatchDraw checks this public method around its two status paint
        // passes, while always calling super.dispatchDraw for content. The native
        // setWillNotDraw override is a no-op, so setting the flag cannot do this.
        WeChatUiHooks.hookAllMethods(nativeStatus, "willNotDraw", object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (nativeStatusOwners.containsKey(param.thisObject) ||
                    conversationStatusOwners.containsKey(param.thisObject) ||
                    profileStatusOwners.containsKey(param.thisObject)) param.result = true
            }
        })
        // The tiny final getter can be inlined into this verified paint caller.
        XposedBridge.framework().deoptimize(paint)
        WeChatUiHooks.hookMethod(paint, object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                val view = param.thisObject as View
                val profile = profileStatusOwners[view] ?: return
                // Paint behind descendants so the glass shadows can cross the
                // status inset without changing its native padding.
                profile.tint.setBounds(0, 0, view.width, profile.height)
                profile.tint.draw(param.args[0] as Canvas)
            }
        })
        nativeStatusType = nativeStatus
        WeChatUiHooks.hookAllMethods(View::class.java, "setPadding", object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (writing) return
                val view = param.thisObject as? View ?: return
                val surface = nativeStatusOwners[view] ?: return
                surface.nativePadding[view] = param.args[1] as Int
                param.args[1] = 0
            }
        })
    }

    private fun activityOf(view: View): Activity? {
        var context = view.context
        while (context is ContextWrapper && context !is Activity) {
            val base = context.baseContext
            if (base === context) return null
            context = base
        }
        return context as? Activity
    }

    private fun windowOf(view: View): Window? = activityOf(view)?.window

    private fun embeddedChatInWindow(window: Window): Boolean {
        val chats = embeddedChats[window] ?: return false
        if (chats.isEmpty() || !window.decorView.getGlobalVisibleRect(windowBounds)) return false
        // WeChat sets the host VISIBLE before translating it offscreen to stage
        // entry. Only a laid-out conversation with on-screen content owns status.
        return chats.any { (chat, host) ->
            val container = host.get() ?: return@any false
            chat.isShown && chat.alpha > .01f && container.alpha > .01f &&
                chat.getGlobalVisibleRect(chatBounds) && chatBounds.intersect(windowBounds) && chatBounds.width() > 1
        }
    }

    fun show(container: View, gradient: WeChatStatusGradient, host: View, page: View?, progressive: Boolean) {
        val window = windowOf(container) ?: return
        // The launcher can still be shown underneath the native chat during a
        // slide transition. Its window-wide policy must yield to that chat.
        if (embeddedChatInWindow(window)) {
            hide(host)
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
            applyWindow(window)
        } finally { writing = false }
        draw(surface, host, gradient, height)
        gradient.update(host, page, progressive)
    }

    private fun applyWindow(window: Window) {
        if (window.statusBarColor != Color.TRANSPARENT) window.statusBarColor = Color.TRANSPARENT
        if (window.isStatusBarContrastEnforced) window.isStatusBarContrastEnforced = false
        val decor = window.decorView
        val flags = decor.systemUiVisibility or layoutFlags
        if (decor.systemUiVisibility != flags) decor.systemUiVisibility = flags
    }

    private fun draw(
        surface: Surface, owner: View, gradient: Drawable, height: Int,
        host: View = owner, left: Int = 0, top: Int = 0,
    ) {
        val drawing = surface.drawings[owner]
        if (drawing == null || drawing.drawable !== gradient || drawing.host.get() !== host) {
            drawing?.remove()
            surface.drawings[owner] = Drawing(host, gradient)
            host.overlay.add(gradient)
        }
        val right = left + owner.width
        val bottom = top + height
        val bounds = gradient.bounds
        if (bounds.left != left || bounds.top != top || bounds.right != right || bounds.bottom != bottom)
            gradient.setBounds(left, top, right, bottom)
    }

    fun hide(root: View) {
        val surface = roots.remove(root) ?: return
        val window = surface.window.get()
        val decor = surface.decor.get()
        surface.drawings.remove(root)?.remove()
        surface.profilePainter?.get()?.let { view ->
            profileStatusOwners.remove(view)
            view.invalidate()
        }
        if (surface.drawings.isNotEmpty()) return
        if (window != null) {
            windows.remove(window)
            val activity = activityOf(root)
            val closing = activity?.let { it.isFinishing || it.isDestroyed } == true ||
                decor?.isAttachedToWindow != true
            writing = true
            try {
                surface.nativePadding.forEach { (view, top) ->
                    nativeStatusOwners.remove(view)
                    if (!closing) view.setPadding(view.paddingLeft, top, view.paddingRight, view.paddingBottom)
                }
                if (!closing) {
                    surface.nativeClips.forEach { (view, flags) ->
                        view.clipChildren = flags.first; view.clipToPadding = flags.second
                    }
                    // A status color write can add a system color view to
                    // DecorView. The closing window must finish its own teardown.
                    window.statusBarColor = surface.originalColor
                    window.isStatusBarContrastEnforced = surface.originalContrast
                    if (decor != null && surface.extendsIntoStatus) decor.systemUiVisibility = (decor.systemUiVisibility and layoutFlags.inv()) or
                        (surface.originalFlags and layoutFlags)
                }
            } finally { writing = false }
            if (!closing && surface.extendsIntoStatus) decor?.requestApplyInsets()
        }
    }
}
