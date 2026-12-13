package io.github.offlineglass.hook.adapters.tiktok

import android.graphics.Rect
import android.view.View
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import android.animation.Animator
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import io.github.offlineglass.hook.compat.XposedHelpers

/** Visibility of the semantically verified feed viewport, never a screen-wide heuristic. */
internal object TikTokFeedVisibility {
    private val panels = WeakHashMap<Any, WeakReference<View>>()
    private val speeding = WeakHashMap<View, WeakReference<View>>()

    // EdgeSpeedupAssem delegates the clean transition to IFeedCleanAbility.
    // Resolve its single implementation by contract, never by the DEX method name.
    fun installSpeedup(loader: ClassLoader) {
        val pkg = "com.ss.android.ugc.feed.platform.panel.clean."
        val component = XposedHelpers.findClass(pkg + "FeedCleanComponent", loader)
        val ability = XposedHelpers.findClass(pkg + "IFeedCleanAbility", loader)
        check(ability.isAssignableFrom(component))
        val bool = java.lang.Boolean.TYPE
        val signature = arrayOf(Animator::class.java, String::class.java, bool, bool, bool, bool)
        val api = ability.methods.single { it.returnType == Void.TYPE && it.parameterTypes.contentEquals(signature) }
        val toggle = component.getDeclaredMethod(api.name, *signature)
        val created = component.getDeclaredMethod("onViewCreated", View::class.java)
        XposedBridge.hookMethod(created, object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                val panel = param.args.firstOrNull() as? View ?: return
                panels[param.thisObject] = WeakReference(panel)
            }
        })
        XposedBridge.hookMethod(toggle, object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (param.args[1] != "edge_speedup") return
                val panel = panels[param.thisObject]?.get() ?: return
                val root = panel.rootView
                if (param.args[2] == true) {
                    if (!panel.isAttachedToWindow) return
                    speeding[root] = WeakReference(panel)
                    param.args[3] = true
                } else if (speeding[root]?.get() === panel) speeding.remove(root)
                root.postInvalidateOnAnimation()
            }
        })
    }

    fun fastForward(root: View?): Boolean {
        root ?: return false
        val reference = speeding[root] ?: return false
        val panel = reference.get()
        if (panel != null && panel.isAttachedToWindow && panel.rootView === root && root.hasWindowFocus()) return true
        speeding.remove(root)
        return false
    }
    private val feeds = WeakHashMap<View, WeakReference<View>>()
    private val location = IntArray(2)
    private val windowLocation = IntArray(2)
    private val visible = Rect()
    fun viewport(window: View): View? = feeds[window]?.get()?.takeIf {
        it.isAttachedToWindow && it.rootView === window
    }
    fun bind(window: View, feed: View) {
        var parent: View? = feed
        while (parent != null && parent !== window) {
            if (parent.javaClass.simpleName == "VideoSeekBarMaskView") {
                feeds[window] = WeakReference(parent)
                return
            }
            parent = parent.parent as? View
        }
        // A channel pager moving alone does not imply leaving the home page.
        feeds.remove(window)
    }
    fun isVisible(window: View?): Boolean? {
        window ?: return null
        val feed = feeds[window]?.get() ?: return null
        if (!feed.isAttachedToWindow || feed.rootView !== window) { feeds.remove(window); return null }
        if (!feed.isShown || !feed.getGlobalVisibleRect(visible)) return false
        var ancestor: View? = feed
        while (ancestor != null) {
            if (ancestor.alpha <= .01f) return false
            ancestor = ancestor.parent as? View
        }
        feed.getLocationInWindow(location)
        window.getLocationInWindow(windowLocation)
        // Vertical feed swipes move cells, not this viewport. Horizontal home
        // paging moves the viewport itself, including author-page transitions.
        return kotlin.math.abs(location[0]-windowLocation[0]) <= 1 && visible.width() >= feed.width-2
    }
}
