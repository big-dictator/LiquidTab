package io.github.offlineglass.hook.adapters.wechat

import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.ListView
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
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

    private class FragmentRole(val kind: Page, val view: java.lang.reflect.Method)
    private val roles = LinkedHashMap<Class<*>, FragmentRole>()
    private var fragments: ((android.app.Activity) -> List<*>)? = null
    private val pendingAttach = WeakHashMap<View, Unit>()

    fun install(loader: ClassLoader) {
        roles.clear()
        fragments = null
        for ((name, kind) in listOf(
            "com.tencent.mm.ui.contact.address.BaseAddressUIFragment" to Page.CONTACTS,
            "com.tencent.mm.ui.FindMoreFriendsUI" to Page.DISCOVER,
            "com.tencent.mm.ui.MoreTabUI" to Page.PROFILE,
        )) {
            runCatching {
                val type = WeChatUiHooks.findClass(name, loader)
                val accessor = type.getMethod("getView")
                check(View::class.java.isAssignableFrom(accessor.returnType))
                roles[type] = FragmentRole(kind, accessor)
            }.onFailure { XposedBridge.log("[LiquidTab][WeChat] missing $kind fragment view: $it") }
        }
        // MainTabUI gives its own support FragmentManager to the native pager.
        // Read its current snapshot only. No getItem(), fragment creation or tab selection.
        runCatching {
            val host = WeChatUiHooks.findClass("androidx.fragment.app.FragmentActivity", loader)
            val manager = host.getMethod("getSupportFragmentManager")
            val snapshot = manager.returnType.getMethod("getFragments")
            check(List::class.java.isAssignableFrom(snapshot.returnType))
            fragments = { activity ->
                if (host.isInstance(activity)) snapshot.invoke(manager.invoke(activity)) as List<*> else emptyList<Any>()
            }
        }.onFailure { XposedBridge.log("[LiquidTab][WeChat] existing tab snapshot unavailable: $it") }

        // All three roles can inherit the same accessor.
        for (accessor in roles.values.map { it.view }.distinct()) {
            runCatching {
                WeChatUiHooks.hookMethod(accessor, object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        val page = param.result as? ViewGroup ?: return
                        if (pages.containsKey(page) || pendingAttach.containsKey(page)) return
                        val role = roleOf(param.thisObject) ?: return
                        observe(page, role.kind)
                    }
                })
            }.onFailure { XposedBridge.log("[LiquidTab][WeChat] tab view observer unavailable: $it") }
        }
        WeChatUiHooks.hookAllMethods(View::class.java, "setPadding", object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (writing) return
                val state = pages[param.thisObject] ?: return
                state.nativeTop = param.args[1] as Int
                if (state.active) param.args[1] = 0
            }
        })
    }

    private fun roleOf(fragment: Any?): FragmentRole? =
        roles.entries.singleOrNull { it.key.isInstance(fragment) }?.value

    fun bindExisting(activity: android.app.Activity) {
        val current = fragments?.invoke(activity) ?: return
        for (i in 0 until minOf(24, current.size)) {
            val fragment = current[i] ?: continue
            val role = roleOf(fragment) ?: continue
            runCatching {
                val page = role.view.invoke(fragment) as? ViewGroup ?: return@runCatching
                if (page.rootView === activity.window.peekDecorView()) observe(page, role.kind)
            }.onFailure { XposedBridge.log("[LiquidTab][WeChat] existing ${role.kind} binding failed: $it") }
        }
    }

    // MainTabUI creates contacts/discovery/profile in slots 1/2/3. Do not infer
    // a role from child order: WxViewPager keeps off-screen siblings attached.
    fun bindSelected(pager: ViewGroup) {
        if (!WeChatLauncherPages.isMainPager(pager) || pager.width <= 0 || pager.childCount > 8) return
        val kind = when (WeChatLauncherPages.settledItem(pager)) {
            1 -> Page.CONTACTS
            2 -> Page.DISCOVER
            3 -> Page.PROFILE
            else -> return
        }
        var visible: ViewGroup? = null
        for (index in 0 until pager.childCount) {
            val child = pager.getChildAt(index) as? ViewGroup ?: continue
            if (!child.isShown || !WeChatLauncherPages.owns(child) || child.width != pager.width ||
                child.left != pager.scrollX || child.translationX != 0f) continue
            if (visible != null) return
            visible = child
        }
        val page = visible ?: return
        val existing = pages[page]
        if (existing != null && existing.page != kind) return
        val list = existing?.list?.get()?.takeIf { it.isAttachedToWindow && descendant(it, page) }
            ?: uniqueList(page, kind) ?: return
        if (kind == Page.CONTACTS) WeChatUiStartup.recoverOwner(list.javaClass, list.context.classLoader)
        if (kind != Page.CONTACTS && (list !is ListView ||
            !WeChatPreferenceCards.matchesPage(list, kind == Page.PROFILE))) return
        if (existing == null) observe(page, kind)
    }

    private fun uniqueList(page: ViewGroup, kind: Page): View? {
        val queue = ArrayDeque<Pair<View, Int>>()
        queue += page to 0
        var match: View? = null
        var remaining = 128
        while (queue.isNotEmpty()) {
            val (view, depth) = queue.removeFirst()
            remaining--
            val matches = if (kind == Page.CONTACTS) view.javaClass.name == "com.tencent.mm.view.recyclerview.WxRecyclerView"
                else view is ListView && view.id == android.R.id.list
            if (matches) {
                if (match != null) return null
                match = view
                continue
            }
            if (view !is ViewGroup || view is android.widget.AbsListView || depth >= 9 ||
                view.javaClass.name.contains("RecyclerView")) continue
            if (view.childCount > remaining - queue.size) return null
            for (i in 0 until view.childCount) queue += view.getChildAt(i) to depth + 1
        }
        return match
    }

    private fun observe(page: ViewGroup, kind: Page) {
        if (pages.containsKey(page)) return
        if (!page.isAttachedToWindow) {
            // Fragment.getView can run before the pager has inserted the native root.
            if (pendingAttach.put(page, Unit) != null) return
            page.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(view: View) {
                    view.removeOnAttachStateChangeListener(this)
                    pendingAttach.remove(view)
                    if (WeChatLauncherPages.owns(view)) observe(page, kind)
                }
                override fun onViewDetachedFromWindow(view: View) = Unit
            })
            return
        }
        if (!WeChatLauncherPages.owns(page)) return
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
        if (kind == Page.CONTACTS) WeChatContactsLayoutRepair.bind(page)
        page.postInvalidateOnAnimation()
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
            list = uniqueList(page, state.page) ?: return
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
