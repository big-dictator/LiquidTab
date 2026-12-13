package io.github.offlineglass.hook.adapters.wechat

import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/** Native list mask setter and its page-level companion share one paint owner. */
internal object WeChatStatusMaskBinding {
    private class Mask(var nativeAlpha: Float)
    private val masks = WeakHashMap<View, Mask>()
    private class Binding {
        var nativeMask = WeakReference<View>(null)
        var primary = WeakReference<View>(null)
        var companionStrip = WeakReference<View>(null)
    }
    private val observed = WeakHashMap<View, Binding>()
    private var writing = false

    fun install(loader: ClassLoader) {
        for (listType in WeChatLauncherPages.conversationListTypes(loader)) {
            val setter = runCatching { listType.getDeclaredMethod("setStatusBarMaskView", View::class.java) }
                .getOrNull()?.takeIf { it.returnType == Void.TYPE } ?: continue
            XposedBridge.hookMethod(setter, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val list = param.thisObject as? View ?: return
                    bind(list)
                    observed[list]?.nativeMask = WeakReference(param.args[0] as? View)
                }
            })
        }
        XposedBridge.hookAllMethods(View::class.java, "setAlpha", object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (writing) return
                val state = masks[param.thisObject] ?: return
                state.nativeAlpha = param.args[0] as Float
                param.args[0] = 0f
            }
        })
    }

    fun bind(list: View) {
        if (list in observed || !WeChatLauncherPages.isConversationList(list)) return
        val binding = Binding()
        observed[list] = binding
        observe(list, binding)
    }

    private fun observe(list: View, binding: Binding) {
        val listener = object : ViewTreeObserver.OnPreDrawListener, View.OnAttachStateChangeListener {
            private var observer: ViewTreeObserver? = null

            override fun onPreDraw(): Boolean {
                update(list, binding)
                return true
            }

            override fun onViewAttachedToWindow(view: View) {
                if (observer === view.viewTreeObserver) return
                observer = view.viewTreeObserver.also { it.addOnPreDrawListener(this) }
            }

            override fun onViewDetachedFromWindow(view: View) {
                observer?.takeIf { it.isAlive }?.removeOnPreDrawListener(this)
                observer = null
                applyMasks(binding, null, null)
            }
        }
        list.addOnAttachStateChangeListener(listener)
        if (list.isAttachedToWindow) listener.onViewAttachedToWindow(list)
    }

    private fun update(list: View, binding: Binding) {
        var branch = list
        var depth = 0
        while (depth++ < 16) {
            val parent = branch.parent as? ViewGroup ?: break
            if (WeChatLauncherPages.owns(parent)) {
                val pager = parent.parent as? View ?: break
                val header = WeChatChatToolbarGradient.visibleHeaderForPager(pager) ?: break
                val status = WeChatStatusGradientSurface.statusHeight(list.rootView)
                if (status <= 0) break
                val content = list.parent as? ViewGroup ?: break
                val primary = binding.nativeMask.get()?.takeIf { it.parent === content }
                    ?: statusStrip(content, list, status, status)
                // The companion covers the status bar plus part of the toolbar on
                // some layouts. Only match a sibling above this list's own branch.
                val companion = if (branch !== list)
                    statusStrip(parent, branch, status, status + header.height) else null
                applyMasks(binding, primary, companion)
                return
            }
            branch = parent
        }
        applyMasks(binding, null, null)
    }

    private fun statusStrip(parent: ViewGroup, content: View, minHeight: Int, maxHeight: Int): View? {
        val index = parent.indexOfChild(content)
        if (index < 0 || parent.width <= 0 || content.width != parent.width || content.left != 0) return null
        var candidate: View? = null
        for (i in index + 1 until parent.childCount) {
            val child = parent.getChildAt(i)
            if (child.javaClass != View::class.java || child.isClickable || child.isFocusable ||
                child.left != 0 || child.top != 0 || child.height !in minHeight..maxHeight ||
                child.width != parent.width) continue
            if (candidate != null) return null
            candidate = child
        }
        return candidate
    }

    private fun applyMasks(binding: Binding, primary: View?, companion: View?) {
        val oldPrimary = binding.primary.get()
        val oldCompanion = binding.companionStrip.get()
        writing = true
        try {
            if (oldPrimary !== primary) {
                restore(oldPrimary)
                binding.primary = WeakReference(primary)
            }
            if (oldCompanion !== companion) {
                restore(oldCompanion)
                binding.companionStrip = WeakReference(companion)
            }
            suppress(primary)
            suppress(companion)
        } finally { writing = false }
    }

    private fun suppress(view: View?) {
        if (view == null) return
        masks.getOrPut(view) { Mask(view.alpha) }
        if (view.alpha != 0f) view.alpha = 0f
    }

    private fun restore(view: View?) {
        if (view == null) return
        val state = masks.remove(view) ?: return
        if (view.alpha != state.nativeAlpha) view.alpha = state.nativeAlpha
    }
}
