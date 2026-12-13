package io.github.offlineglass.hook.adapters.wechat

import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.ListView
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import io.github.offlineglass.hook.compat.XposedHelpers
import java.util.WeakHashMap

/** Bind the main-page lists and maintain the contacts/discovery viewport padding. */
internal object WeChatMainPageTopContent {
    private enum class Page { CONTACTS, DISCOVER, PROFILE }

    private class State(val page: Page, var nativeTop: Int) {
        val contacts: Boolean get() = page == Page.CONTACTS
        var list = java.lang.ref.WeakReference<View>(null)
        var listTop = 0
        var appliedListTop: Int? = null
        var nativeListBottom = 0
        var appliedListBottom: Int? = null
        var nextListDiscovery = 0L
        var active = false
        val clips = WeakHashMap<ViewGroup, Pair<Boolean, Boolean>>()
    }
    private val pages = WeakHashMap<View, State>()
    private val contactsEndPadding = WeakHashMap<View, Int>()
    private var writing = false

    // Other native-layout repairs must preserve the logical reservation rather
    // than feeding our temporary immersive zero back into the native writer.
    fun nativeTopPadding(page: View): Int = pages[page]?.nativeTop ?: page.paddingTop

    fun setContactsEndPadding(list: View, padding: Int) {
        if ((contactsEndPadding[list] ?: 0) == padding) return
        if (padding > 0) contactsEndPadding[list] = padding else contactsEndPadding.remove(list)
        list.postInvalidateOnAnimation()
    }

    fun viewport(pager: ViewGroup, contacts: Boolean): View? {
        val kind = if (contacts) Page.CONTACTS else Page.DISCOVER
        var viewport: View? = null
        for (index in 0 until pager.childCount) {
            val page = pager.getChildAt(index)
            val state = pages[page] ?: continue
            if (state.page != kind) continue
            val list = state.list.get()?.takeIf { it.isAttachedToWindow && descendant(it, page) } ?: continue
            if (viewport != null) return null
            viewport = list
        }
        return viewport
    }

    fun install(loader: ClassLoader) {
        for ((name, kind) in listOf(
            "com.tencent.mm.ui.contact.address.BaseAddressUIFragment" to Page.CONTACTS,
            "com.tencent.mm.ui.FindMoreFriendsUI" to Page.DISCOVER,
            "com.tencent.mm.ui.MoreTabUI" to Page.PROFILE,
        )) {
            val type = runCatching { XposedHelpers.findClass(name, loader) }.getOrNull() ?: continue
            val accessor = type.getMethod("getView")
            XposedBridge.hookMethod(accessor, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (!type.isInstance(param.thisObject)) return
                    val page = param.result as? ViewGroup ?: return
                    if (!WeChatLauncherPages.owns(page) || pages.containsKey(page)) return
                    val state = State(kind, page.paddingTop)
                    pages[page] = state
                    val listener = object : android.view.ViewTreeObserver.OnPreDrawListener, View.OnAttachStateChangeListener {
                        var observer: android.view.ViewTreeObserver? = null
                        fun bind() {
                            val next = page.viewTreeObserver
                            if (observer === next) return
                            observer?.takeIf { it.isAlive }?.removeOnPreDrawListener(this)
                            observer = next
                            next.addOnPreDrawListener(this)
                        }
                        override fun onPreDraw(): Boolean { update(page, state); return true }
                        override fun onViewAttachedToWindow(view: View) = bind()
                        override fun onViewDetachedFromWindow(view: View) {
                            observer?.takeIf { it.isAlive }?.removeOnPreDrawListener(this)
                            observer = null
                            state.nextListDiscovery = 0L
                            (state.list.get() as? ListView)?.let(WeChatPreferenceCards::restoreRowSpacing)
                            if (state.page == Page.PROFILE) {
                                (state.list.get() as? ListView)?.let(WeChatPreferenceCards::restoreProfileTop)
                            }
                            restoreContactsEnd(state)
                        }
                    }
                    page.addOnAttachStateChangeListener(listener)
                    listener.bind()
                }
            })
        }
        XposedBridge.hookAllMethods(View::class.java, "setPadding", object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (writing) return
                val state = pages[param.thisObject] ?: return
                state.nativeTop = param.args[1] as Int
                if (state.active) param.args[1] = 0
            }
        })
    }

    private fun update(page: ViewGroup, state: State) {
        if (!WeChatLauncherPages.owns(page)) return
        var list = state.list.get()
        if (list == null || !descendant(list, page)) {
            (list as? ListView)?.let(WeChatPreferenceCards::restoreRowSpacing)
            if (state.page == Page.PROFILE && list is ListView) WeChatPreferenceCards.restoreProfileTop(list)
            restoreContactsEnd(state)
            val now = SystemClock.uptimeMillis()
            if (now < state.nextListDiscovery) return
            state.nextListDiscovery = now + 300L
            val candidates = ArrayList<View>()
            val queue = ArrayDeque<Pair<View, Int>>()
            queue += page to 0
            var visited = 0
            while (queue.isNotEmpty() && visited++ < 128) {
                val (view, depth) = queue.removeFirst()
                val matches = if (state.contacts) view.javaClass.name == "com.tencent.mm.view.recyclerview.WxRecyclerView"
                    else view is android.widget.ListView && view.id == android.R.id.list
                if (matches) { candidates += view; continue }
                if (view is android.widget.AbsListView) continue
                if (view is ViewGroup && depth < 9) for (i in 0 until view.childCount) queue += view.getChildAt(i) to depth + 1
            }
            list = candidates.singleOrNull() ?: return
            state.list = java.lang.ref.WeakReference(list)
            state.nextListDiscovery = 0L
            if (list is ListView) WeChatPreferenceCards.bind(list, profile = state.page == Page.PROFILE)
            if (state.page != Page.PROFILE) {
                state.listTop = list.paddingTop
                state.appliedListTop = null
                var node: View? = list
                while (node != null) {
                    if (node is ViewGroup) state.clips.putIfAbsent(node, node.clipChildren to node.clipToPadding)
                    if (node === page) break
                    node = node.parent as? View
                }
            }
        }
        if (list is ListView && list.isShown) WeChatPreferenceCards.updateRowSpacing(list)
        if (state.page == Page.PROFILE) {
            if (list is ListView && list.isShown) WeChatPreferenceCards.updateProfileTop(list)
            return
        }
        if (state.appliedListTop == null || list.paddingTop != state.appliedListTop) state.listTop = list.paddingTop
        if (state.contacts && list.paddingBottom != state.appliedListBottom) state.nativeListBottom = list.paddingBottom
        val enabled = WeChatChatToolbarGradient.nativeMainHeaderVisible(page.rootView)
        writing = true
        try {
            state.active = enabled
            val pageTop = if (enabled) 0 else state.nativeTop
            val listTop = state.listTop + if (enabled) state.nativeTop else 0
            val listBottom = if (state.contacts) maxOf(state.nativeListBottom, contactsEndPadding[list] ?: 0)
                else list.paddingBottom
            if (page.paddingTop != pageTop) page.setPadding(page.paddingLeft, pageTop, page.paddingRight, page.paddingBottom)
            if (list.paddingTop != listTop || list.paddingBottom != listBottom) {
                list.setPadding(list.paddingLeft, listTop, list.paddingRight, listBottom)
            }
            state.appliedListTop = listTop
            if (state.contacts) state.appliedListBottom = listBottom
            state.clips.forEach { (group, flags) ->
                val children = if (enabled) false else flags.first
                val hasEndPadding = state.contacts && group === list && listBottom > state.nativeListBottom
                val padding = if (enabled || hasEndPadding) false else flags.second
                if (group.clipChildren != children) group.clipChildren = children
                if (group.clipToPadding != padding) group.clipToPadding = padding
            }
        } finally { writing = false }
        if (state.contacts && list is ViewGroup) WeChatContactsCards.update(list)
    }

    private fun restoreContactsEnd(state: State) {
        if (!state.contacts) return
        val list = state.list.get() ?: return
        contactsEndPadding.remove(list)
        if (list is ViewGroup) WeChatContactsCards.restoreIndex(list)
        if (list.paddingBottom == state.appliedListBottom && list.paddingBottom != state.nativeListBottom) {
            list.setPadding(list.paddingLeft, list.paddingTop, list.paddingRight, state.nativeListBottom)
        }
        if (!state.active && list is ViewGroup) {
            state.clips[list]?.let { (_, padding) -> list.clipToPadding = padding }
        }
        state.appliedListBottom = null
    }

    private fun descendant(view: View, root: View): Boolean {
        var node: View? = view
        repeat(16) { if (node === root) return true; node = node?.parent as? View }
        return false
    }
}
