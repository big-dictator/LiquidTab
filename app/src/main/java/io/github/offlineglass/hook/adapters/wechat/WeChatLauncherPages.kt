package io.github.offlineglass.hook.adapters.wechat

import android.view.View
import android.view.ViewGroup

/** Identify LauncherUI's page owner by its native siblings, never APK resource numbers. */
internal object WeChatLauncherPages {
    private const val PAGER = "com.tencent.mm.ui.base.CustomViewPager"
    const val TAB = "com.tencent.mm.ui.LauncherUIBottomTabView"
    private const val FROST = "com.tencent.mm.ui.FrostedContentView"
    private const val CONVERSATION_LIST = "com.tencent.mm.ui.conversation.ConversationListView"
    private const val CONVERSATION_RECYCLER = "com.tencent.mm.ui.conversation.recycler.ConversationRecyclerView"
    private const val TASKBAR = "com.tencent.mm.plugin.taskbar.ui.TaskBarContainer"

    private val pagerStates = java.util.WeakHashMap<View, Int>()
    private var currentItem: java.lang.reflect.Method? = null
    private var livePagerClass: Class<*>? = null
    private var liveItem: java.lang.reflect.Method? = null

    fun installPagerTransition(loader: ClassLoader) {
        val pager = WeChatUiHooks.findClass(PAGER, loader)
        val getter = pager.getMethod("getCurrentItem")
        check(getter.returnType == Int::class.javaPrimitiveType)
        currentItem = getter
        // WxViewPager owns this private transition writer. Public-only lookup
        // on CustomViewPager misses it even though getCurrentItem is public.
        val setter = generateSequence<Class<*>>(pager) { it.superclass }.mapNotNull { type ->
            runCatching { type.getDeclaredMethod("setScrollState", Int::class.javaPrimitiveType) }.getOrNull()
        }.firstOrNull() ?: error("Missing native pager scroll-state writer")
        check(setter.returnType == Void.TYPE && setter.declaringClass.isAssignableFrom(pager))
        WeChatUiHooks.hookMethod(setter,
            object : io.github.offlineglass.hook.compat.XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val view = param.thisObject as? View ?: return
                    if (!isMainPager(view)) return
                    val next = param.args[0] as Int
                    val previous = pagerStates.put(view, next)
                    if (next == 0) {
                        view.rootView.postInvalidateOnAnimation()
                        if (previous != 0) WeChatUiStartup.onPagerSettled(view)
                    }
                }
            })
    }

    fun selectedPage(pager: View): Int? {
        var getter = currentItem
        if (getter == null || !getter.declaringClass.isInstance(pager)) {
            if (livePagerClass !== pager.javaClass) {
                if (!isMainPager(pager)) return null
                liveItem = runCatching { pager.javaClass.getMethod("getCurrentItem") }.getOrNull()
                    ?.takeIf { it.returnType == Int::class.javaPrimitiveType && !java.lang.reflect.Modifier.isStatic(it.modifiers) }
                livePagerClass = pager.javaClass
            }
            getter = liveItem ?: return null
        }
        return runCatching { getter.invoke(pager) as? Int }.getOrNull()
    }

    fun hasSettled(source: View?, selected: Int): Boolean {
        val pager = pagerFor(source ?: return true) ?: return true
        return (pagerStates[pager] ?: 0) == 0 &&
            (selectedPage(pager)?.let { it == selected } ?: true)
    }

    fun pagerFor(tab: View): ViewGroup? {
        if (tab.javaClass.name != TAB) return null
        val parent = tab.parent as? ViewGroup ?: return null
        if (parent.childCount > 32) return null
        var pager: ViewGroup? = null
        for (i in 0 until parent.childCount) {
            val child = parent.getChildAt(i)
            if (child.javaClass.name == TAB && child !== tab) return null
            if (child.javaClass.name != PAGER || child !is ViewGroup) continue
            if (pager != null) return null
            pager = child
        }
        return pager
    }

    fun settledItem(pager: ViewGroup): Int? =
        if ((pagerStates[pager] ?: 0) == 0) selectedPage(pager) else null

    fun isMainPager(view: View): Boolean {
        if (view.javaClass.name != PAGER || view !is ViewGroup) return false
        val parent = view.parent as? ViewGroup ?: return false
        if (parent.childCount > 32) return false
        var found = false
        for (index in 0 until parent.childCount) {
            val child = parent.getChildAt(index)
            if (child === view) continue
            when (child.javaClass.name) {
                PAGER -> return false
                TAB -> if (found) return false else found = true
            }
        }
        return found
    }

    fun owns(instance: Any?): Boolean {
        val page = instance as? View ?: return false
        if (page.javaClass.name != FROST) return false
        return (page.parent as? View)?.let(::isMainPager) == true
    }

    fun conversationListTypes(loader: ClassLoader): List<Class<out ViewGroup>> =
        listOf(CONVERSATION_LIST, CONVERSATION_RECYCLER).mapNotNull { name ->
            runCatching { WeChatUiHooks.findClass(name, loader).asSubclass(ViewGroup::class.java) }.getOrNull()
        }

    fun isConversationList(view: View): Boolean =
        view is ViewGroup && (view.javaClass.name == CONVERSATION_LIST || view.javaClass.name == CONVERSATION_RECYCLER)

    fun taskbarHeader(row: View): View? {
        if (row.javaClass.name == TASKBAR) return row
        if (row !is ViewGroup || row.childCount != 1) return null
        return row.getChildAt(0).takeIf { it.javaClass.name == TASKBAR }
    }
}
