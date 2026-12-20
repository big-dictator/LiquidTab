package io.github.offlineglass.hook.adapters.wechat

import android.app.Activity
import android.view.View
import android.view.ViewGroup
import android.widget.AbsListView
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/** Normal Android layout notifications on the chat slot beside the verified
 * main pager also cover chats opened without creating another Activity. */
internal object WeChatChatRecovery {
    private const val HOST = "com.tencent.mm.ui.tools.TestTimeForChatting"
    private const val CHAT = "com.tencent.mm.pluginsdk.ui.chat."
    private const val LIST = "com.tencent.mm.ui.chatting.view.MMChattingListView"
    private val slots = WeakHashMap<ViewGroup, Slot>()

    fun embedded(activity: Activity, tab: ViewGroup, pager: ViewGroup) {
        val layer = pager.parent as? ViewGroup ?: return
        val frame = layer.parent as? ViewGroup ?: return
        val host = child(frame, HOST) ?: return
        watch(activity, host, tab)
    }

    fun standalone(activity: Activity, window: View) {
        if (window is ViewGroup && WeChatChatInsets.hasType(activity, "com.tencent.mm.ui.chatting.ChattingUI"))
            watch(activity, window, null)
    }

    private fun watch(activity: Activity, host: ViewGroup, tab: ViewGroup?) {
        val slot = slots[host] ?: Slot(activity).also { state ->
            host.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
                if (v is ViewGroup) state.schedule(v)
            }
            slots[host] = state
        }
        slot.tab = tab?.let { WeakReference(it) }
        slot.schedule(host, force = true)
    }

    private class Slot(activity: Activity) {
        private val owner = WeakReference(activity)
        var tab: WeakReference<ViewGroup>? = null
        private var pending = false
        private var misses = 0
        private var count = -1
        private var first = WeakReference<View>(null)
        private var last = WeakReference<View>(null)
        private var page = WeakReference<View>(null)
        private var footer = WeakReference<View>(null)
        private var list = WeakReference<View>(null)

        fun schedule(host: ViewGroup, force: Boolean = false) {
            if (pending || !host.isAttachedToWindow || !host.isShown) return
            val n = host.childCount
            if (n == 0) {
                count = 0
                return
            }
            // Keyboard and animation layouts on an unchanged chat are O(1).
            if (n == count && first.get() === host.getChildAt(0) && last.get() === host.getChildAt(n - 1)) {
                if (page.get()?.isAttachedToWindow == true && footer.get()?.isAttachedToWindow == true &&
                    list.get()?.isAttachedToWindow == true) return
                if (!force && page.get() == null && misses >= 3) return
            } else misses = 0
            pending = true
            host.post { inspect(host, retry = misses == 0 || force) }
        }

        private fun inspect(host: ViewGroup, retry: Boolean) {
            pending = false
            val activity = owner.get() ?: return
            if (!host.isAttachedToWindow || !host.isShown || !WeChatUiStartup.active(activity, host.rootView)) return
            tab?.let {
                val source = it.get() ?: return
                val frame = host.parent as? ViewGroup ?: return
                if (!source.isAttachedToWindow || source.rootView !== host.rootView ||
                    WeChatLauncherPages.pagerFor(source) == null || (source.parent as? ViewGroup)?.parent !== frame ||
                    child(frame, HOST) !== host) return
            }
            if (host.childCount == 0) return
            count = host.childCount
            first = WeakReference(host.getChildAt(0))
            last = WeakReference(host.getChildAt(count - 1))
            WeChatUiStartup.attempt("chat slot") {
                val layout = unique(host, CHAT + "ChattingUILayout")
                val scroll = layout?.let { unique(it, CHAT + "ChattingScrollLayout") }
                val input = scroll?.let { child(it, CHAT + "ChatFooter") }
                val rows = scroll?.let { child(it, CHAT + "ChattingContent") }?.let { child(it, LIST) }
                if (layout == null || input == null || rows == null) {
                    misses++
                    page.clear()
                    // A fragment may still be inflating. Never loop on a missing
                    // contract or accept another panel's standalone footer.
                    if (retry) {
                        pending = true
                        host.postDelayed({ inspect(host, retry = false) }, 400L)
                    }
                    return@attempt
                }
                if (page.get() === layout && footer.get() === input && list.get() === rows) return@attempt
                misses = 0
                page = WeakReference(layout)
                footer = WeakReference(input)
                list = WeakReference(rows)
                WeChatUiStartup.attempt("chat status") { WeChatStatusGradientSurface.bindExisting(layout) }
                WeChatUiStartup.attempt("chat insets") { WeChatChatInsets.bindExisting(layout) }
                WeChatUiStartup.attempt("composer") { WeChatChatComposerGlass.bindExisting(input) }
                WeChatUiStartup.attempt("message rows") { WeChatTailedMessageBubbles.bindExisting(rows) }
            }
        }
    }

    private fun child(parent: ViewGroup, type: String): ViewGroup? {
        if (parent.childCount > 32) return null
        var found: ViewGroup? = null
        for (i in 0 until parent.childCount) {
            val view = parent.getChildAt(i)
            if (view !is ViewGroup || !WeChatChatInsets.hasType(view, type)) continue
            if (found != null) return null
            found = view
        }
        return found
    }

    // Stop at a matching container. Reject ambiguity and incomplete searches.
    private fun unique(root: ViewGroup, type: String): ViewGroup? {
        val queue = ArrayDeque<ViewGroup>()
        queue.add(root)
        var found: ViewGroup? = null
        var remaining = 256
        while (queue.isNotEmpty()) {
            val view = queue.removeFirst()
            if (WeChatChatInsets.hasType(view, type)) {
                if (found != null) return null
                found = view
                continue
            }
            if (view is AbsListView || view.javaClass.name.contains("RecyclerView")) continue
            remaining -= view.childCount
            if (remaining < 0) return null
            for (i in 0 until view.childCount) (view.getChildAt(i) as? ViewGroup)?.let(queue::add)
        }
        return found
    }
}
