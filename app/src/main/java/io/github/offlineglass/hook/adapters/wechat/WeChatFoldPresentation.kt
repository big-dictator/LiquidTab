package io.github.offlineglass.hook.adapters.wechat

import android.view.View
import android.view.ViewGroup
import android.widget.AbsListView
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import io.github.offlineglass.hook.compat.XposedHelpers
import java.util.WeakHashMap

/** Suppress only WeChat's separate floating copy, never a conversation-list row. */
internal object WeChatFoldPresentation {
    private val roots = WeakHashMap<View, Boolean>()
    private val banners = WeakHashMap<View, Boolean>()
    private val owners = WeakHashMap<View, java.lang.ref.WeakReference<View>>()
    private val actions = WeakHashMap<View, WeChatNativeFoldAction>()
    private var installed = false

    fun manage(root: View) {
        roots[root] = true
    }

    fun install(loader: ClassLoader) {
        if (installed) return
        installed = true
        val list = XposedHelpers.findClass("com.tencent.mm.ui.conversation.ConversationListView", loader)
        check(AbsListView::class.java.isAssignableFrom(list))
        installOwner(list)
        val recycler = runCatching { Class.forName("com.tencent.mm.ui.conversation.recycler.ConversationRecyclerView", false, loader) }.getOrNull()
        if (recycler != null && ViewGroup::class.java.isAssignableFrom(recycler)) installOwner(recycler)
        val hook = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                val view = param.thisObject as? View ?: return
                if (banners[view] != true || roots[view.rootView] != true || !isFloating(view)) return
                if (param.args.size == 3) {
                    view.invalidate()
                    return
                }
                param.result = null
            }
        }
        XposedBridge.hookAllMethods(View::class.java, "draw", hook)
        XposedBridge.hookAllMethods(ViewGroup::class.java, "dispatchDraw", hook)
    }

    private fun installOwner(list: Class<*>) {
        val helperSetter = list.declaredMethods.singleOrNull {
            it.name == "setFoldHelper" && it.returnType == Void.TYPE &&
                it.parameterTypes.singleOrNull()?.isInterface == true
        }
        if (helperSetter != null) XposedBridge.hookMethod(helperSetter, object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                val owner = param.thisObject as? View ?: return
                val helper = param.args.singleOrNull()
                if (helper == null) actions.remove(owner)
                else actions[owner] = WeChatNativeFoldAction(owner, helper)
            }
        })
        val writer = list.getDeclaredMethod("setFoldBanner", View::class.java)
        check(writer.returnType == Void.TYPE)
        XposedBridge.hookMethod(writer, object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                val owner = param.thisObject as? View ?: return
                val banner = param.args.firstOrNull() as? View
                if (banner == null) {
                    owners.remove(owner)?.get()?.let { banners.remove(it); it.invalidate() }
                    return
                }
                owners.put(owner, java.lang.ref.WeakReference(banner))?.get()?.let { previous ->
                    if (previous !== banner) banners.remove(previous)
                }
                banners[banner] = true
                banner.invalidate()
            }
        })
    }

    fun release(root: View) { roots.remove(root); root.invalidate() }

    fun nativeBanner(root: View): ViewGroup? {
        var banner: View? = null
        for ((owner, reference) in owners) {
            val candidate = reference.get() ?: continue
            if (owner.rootView !== root || candidate.rootView !== root || !candidate.isAttachedToWindow) continue
            if (banner != null && banner !== candidate) return null
            banner = candidate
        }
        return banner as? ViewGroup
    }

    fun nativeAction(root: View): WeChatNativeFoldAction? {
        var result: WeChatNativeFoldAction? = null
        for ((owner, action) in actions) {
            if (!owner.isAttachedToWindow || owner.rootView !== root || !owner.isShown) continue
            if (result != null) return null
            result = action
        }
        return result
    }

    fun nativeFeed(root: View): View? {
        var feed: View? = null
        for (owner in actions.keys) {
            if (!owner.isAttachedToWindow || owner.rootView !== root || !owner.isShown) continue
            if (feed != null) return null
            feed = owner
        }
        for (owner in owners.keys) {
            if (owner === feed || !owner.isAttachedToWindow || owner.rootView !== root || !owner.isShown) continue
            if (feed != null) return null
            feed = owner
        }
        return feed
    }

    fun isFloating(view: View): Boolean {
        var current: View? = view
        var wrapper = false
        while (current != null) {
            if (current is AbsListView || owners.containsKey(current) ||
                current.javaClass.name == "com.tencent.mm.ui.conversation.ConversationFolderItemView") return false
            if (banners[current] == true) wrapper = true
            current = current.parent as? View
        }
        return wrapper
    }
}
