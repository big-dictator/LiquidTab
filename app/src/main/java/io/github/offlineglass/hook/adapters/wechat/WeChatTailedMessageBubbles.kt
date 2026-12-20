package io.github.offlineglass.hook.adapters.wechat

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import io.github.offlineglass.hook.compat.XC_MethodHook
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/** Recognize tailed artwork in a native chat row independently of its message type. */
internal object WeChatTailedMessageBubbles {
    private const val MESSAGE_LIST = "com.tencent.mm.ui.chatting.view.MMChattingListView"
    private const val RECYCLER = "com.tencent.mm.pluginsdk.ui.tools.ScrollControlRecyclerView"
    private const val AVATAR = "com.tencent.mm.ui.chatting.view.ChattingAvatarImageView"
    private val recyclers = WeakHashMap<ViewGroup, Unit>()
    private val rows = WeakHashMap<View, Row>()
    private var radius: Float? = null
    private var listGetter: java.lang.reflect.Method? = null
    private var liveRecyclerType: Class<*>? = null
    private var rowsHooked = false

    private fun recyclerOf(list: View): ViewGroup? {
        if (list !is ViewGroup || !WeChatChatInsets.hasType(list, MESSAGE_LIST)) return null
        val getter = listGetter?.takeIf { it.declaringClass.isInstance(list) }
            ?: list.javaClass.getMethod("getListView").also { listGetter = it }
        val recycler = getter.invoke(list) as? ViewGroup ?: return null
        return recycler.takeIf { WeChatChatInsets.hasType(it, RECYCLER) }
    }

    fun bindExisting(list: View) {
        val recycler = recyclerOf(list) ?: return
        observe(recycler)
    }

    fun install(loader: ClassLoader, radiusDp: Float) {
        radius = radiusDp
        val recyclerType = WeChatUiHooks.findClass(RECYCLER, loader).asSubclass(ViewGroup::class.java)
        val added = ViewGroup::class.java.getDeclaredMethod("dispatchViewAdded", View::class.java)
        val removed = ViewGroup::class.java.getDeclaredMethod("dispatchViewRemoved", View::class.java)
        WeChatUiHooks.hookAllConstructors(recyclerType, object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                observe(param.thisObject as ViewGroup)
            }
        })
        WeChatUiHooks.hookMethod(added, object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                if (owns(param.thisObject, recyclerType)) {
                    observeRow(param.args[0] as View, radiusDp)
                }
            }
        })
        WeChatUiHooks.hookMethod(removed, object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                if (owns(param.thisObject, recyclerType)) {
                    releaseRow(param.args[0] as View)
                }
            }
        })
        rowsHooked = true
    }

    private fun owns(view: Any?, type: Class<*>): Boolean = view is ViewGroup &&
        (type.isInstance(view) || view.javaClass === liveRecyclerType) && recyclers.containsKey(view)

    private fun observe(recycler: ViewGroup) {
        if (recyclers.containsKey(recycler)) return
        recycler.removeOnAttachStateChangeListener(attachment)
        recycler.addOnAttachStateChangeListener(attachment)
        if (recycler.isAttachedToWindow) attachment.onViewAttachedToWindow(recycler)
    }

    private val attachment = object : View.OnAttachStateChangeListener, View.OnLayoutChangeListener {
        override fun onViewAttachedToWindow(v: View) {
            val recycler = v as ViewGroup
            val owner = generateSequence(recycler.parent as? View) { it.parent as? View }
                .take(8).firstOrNull { WeChatChatInsets.hasType(it, MESSAGE_LIST) } ?: return
            if (runCatching { recyclerOf(owner) }.getOrNull() !== recycler) return
            liveRecyclerType = recycler.javaClass
            recyclers[recycler] = Unit
            if (!rowsHooked) recycler.addOnLayoutChangeListener(this)
            bindRows(recycler)
        }

        override fun onViewDetachedFromWindow(v: View) {
            val recycler = v as ViewGroup
            if (recyclers.remove(recycler) == null) return
            recycler.removeOnLayoutChangeListener(this)
            for (index in 0 until recycler.childCount) releaseRow(recycler.getChildAt(index))
        }

        override fun onLayoutChange(v: View, l: Int, t: Int, r: Int, b: Int, ol: Int, ot: Int, or: Int, ob: Int) {
            bindRows(v as ViewGroup)
        }

        private fun bindRows(recycler: ViewGroup) {
            val radiusDp = radius ?: return
            for (index in 0 until recycler.childCount) observeRow(recycler.getChildAt(index), radiusDp)
        }
    }

    private fun observeRow(view: View, radiusDp: Float) {
        val row = view as? ViewGroup ?: return
        if (rows.containsKey(row)) return
        val binding = Row(radiusDp)
        rows[row] = binding
        // RecyclerView may attach a cached row before measuring its content.
        // Its next layout resolves the final avatar and bubble bounds.
        row.addOnLayoutChangeListener(binding)
        row.addOnAttachStateChangeListener(binding)
        if (row.width > 0 && !row.isLayoutRequested) binding.update(row)
    }

    private fun releaseRow(view: View) {
        val binding = rows.remove(view) ?: return
        view.removeOnLayoutChangeListener(binding)
        view.removeOnAttachStateChangeListener(binding)
        binding.restore()
    }

    private class Row(private val radiusDp: Float) : View.OnLayoutChangeListener, View.OnAttachStateChangeListener {
        private var artwork: WeakReference<View>? = null
        private var outline: WeChatBubbleArtworkOutline? = null

        override fun onViewAttachedToWindow(v: View) = Unit

        override fun onViewDetachedFromWindow(v: View) = releaseRow(v)

        override fun onLayoutChange(v: View, l: Int, t: Int, r: Int, b: Int, ol: Int, ot: Int, or: Int, ob: Int) {
            update(v as ViewGroup)
        }

        fun update(row: ViewGroup) {
            val current = artwork?.get()
            val next = current?.takeIf {
                locateInRow(it, row) != null && WeChatBubbleArtworkOutline.tailSide(it) != null
            } ?: run {
                restore()
                findBubble(row)?.also { artwork = WeakReference(it) } ?: return
            }
            if (next.outlineProvider !== ViewOutlineProvider.BACKGROUND || next.clipToOutline) return
            val provider = WeChatBubbleArtworkOutline(radiusDp, requireTail = true)
            outline = provider
            next.outlineProvider = provider
            next.clipToOutline = true
        }

        fun restore() {
            val provider = outline
            artwork?.get()?.let { view ->
                if (provider != null && view.outlineProvider === provider) {
                    view.clipToOutline = false
                    view.outlineProvider = ViewOutlineProvider.BACKGROUND
                }
            }
            artwork = null
            outline = null
        }
    }

    private fun findBubble(row: ViewGroup): View? {
        val pending = ArrayDeque<View>()
        for (i in 0 until row.childCount) pending.add(row.getChildAt(i))
        val density = row.resources.displayMetrics.density
        var avatar: View? = null
        var artwork: View? = null
        var side = Gravity.NO_GRAVITY
        var visited = 0
        while (pending.isNotEmpty() && visited++ < 96) {
            val node = pending.removeFirst()
            if (node.visibility != View.VISIBLE || node.width <= 0 || node.height <= 0) continue
            if (node.javaClass.name == AVATAR) {
                if (avatar != null) return null
                avatar = node
            } else {
                if (node.width < row.width && node.width >= 24f * density && node.height >= 24f * density) {
                    val tail = WeChatBubbleArtworkOutline.tailSide(node)
                    if (tail != null) {
                        if (artwork != null) return null
                        artwork = node
                        side = tail
                        // An outer painted bubble owns all of its content.
                        continue
                    }
                }
                if (node is ViewGroup) for (index in 0 until node.childCount) pending.add(node.getChildAt(index))
            }
        }
        if (pending.isNotEmpty()) return null
        val bubble = artwork ?: return null
        val sender = avatar ?: return null
        val left = locateInRow(bubble, row) ?: return null
        val avatarLeft = locateInRow(sender, row) ?: return null
        val gap = if (side == Gravity.LEFT) left - (avatarLeft + sender.width) else avatarLeft - (left + bubble.width)
        return bubble.takeIf { gap.toFloat() in (-8f * density)..(32f * density) }
    }

    private fun locateInRow(view: View, row: ViewGroup): Int? {
        var node = view
        var x = 0
        repeat(12) {
            if (node === row) return x
            if (node.visibility != View.VISIBLE) return null
            x += node.left
            node = node.parent as? View ?: return null
        }
        return null
    }
}
