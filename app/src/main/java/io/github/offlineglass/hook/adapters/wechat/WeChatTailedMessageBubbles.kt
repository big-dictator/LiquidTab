package io.github.offlineglass.hook.adapters.wechat

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/** Recognize tailed artwork in a native chat row independently of its message type. */
internal object WeChatTailedMessageBubbles {
    private const val MESSAGE_LIST = "com.tencent.mm.ui.chatting.view.MMChattingListView"
    private const val RECYCLER = "com.tencent.mm.pluginsdk.ui.tools.ScrollControlRecyclerView"
    private const val AVATAR = "com.tencent.mm.ui.chatting.view.ChattingAvatarImageView"
    private val recyclers = WeakHashMap<ViewGroup, Unit>()
    private val rows = WeakHashMap<View, Row>()

    fun install(loader: ClassLoader, radiusDp: Float) {
        val listType = Class.forName(MESSAGE_LIST, false, loader).asSubclass(ViewGroup::class.java)
        val recyclerType = Class.forName(RECYCLER, false, loader).asSubclass(ViewGroup::class.java)
        val getList = listType.getMethod("getListView")
        val added = ViewGroup::class.java.getDeclaredMethod("dispatchViewAdded", View::class.java)
        val removed = ViewGroup::class.java.getDeclaredMethod("dispatchViewRemoved", View::class.java)
        val attachment = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                val recycler = v as ViewGroup
                val owner = generateSequence(recycler.parent as? View) { it.parent as? View }
                    .take(8).firstOrNull(listType::isInstance) ?: return
                if (getList.invoke(owner) !== recycler) return
                recyclers[recycler] = Unit
                for (index in 0 until recycler.childCount) observeRow(recycler.getChildAt(index), radiusDp)
            }

            override fun onViewDetachedFromWindow(v: View) {
                val recycler = v as ViewGroup
                if (recyclers.remove(recycler) == null) return
                for (index in 0 until recycler.childCount) releaseRow(recycler.getChildAt(index))
            }
        }
        XposedBridge.hookAllConstructors(recyclerType, object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                val recycler = param.thisObject as ViewGroup
                recycler.removeOnAttachStateChangeListener(attachment)
                recycler.addOnAttachStateChangeListener(attachment)
            }
        })
        XposedBridge.hookMethod(added, object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                if (recyclerType.isInstance(param.thisObject) && recyclers.containsKey(param.thisObject)) {
                    observeRow(param.args[0] as View, radiusDp)
                }
            }
        })
        XposedBridge.hookMethod(removed, object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                if (recyclerType.isInstance(param.thisObject) && recyclers.containsKey(param.thisObject)) {
                    releaseRow(param.args[0] as View)
                }
            }
        })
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
