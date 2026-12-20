package io.github.offlineglass.hook.adapters.fanqie

import android.view.View
import android.view.ViewGroup
import android.widget.TextView

internal class FanqieBinding private constructor(
    val frame: ViewGroup, val inner: ViewGroup, val row: ViewGroup, val pages: ViewGroup,
    val tabs: List<Tab>,
) {
    class Tab(val cell: ViewGroup, val title: TextView, val badge: TextView?, val dot: View?) {
        private val owner = title.parent as ViewGroup
        private val count = owner.childCount
        private val wrapperCount = cell.childCount
        fun valid() = title.parent === owner && (owner === cell || owner.parent === cell) &&
            count == owner.childCount && wrapperCount == cell.childCount &&
            title.visibility == View.VISIBLE && cell.visibility == View.VISIBLE &&
            cell.isClickable && cell.hasOnClickListeners() && title.text.isNotBlank()
    }

    private val shell = frame.parent as ViewGroup
    private val root = shell.parent as ViewGroup
    private val holder = row.parent as ViewGroup
    fun valid() = frame.isAttachedToWindow && frame.parent === shell && shell.parent === root &&
        pages.parent === root && inner.parent === frame && holder.parent === inner && row.parent === holder &&
        row.childCount == tabs.size && tabs.indices.all {
            row.getChildAt(it) === tabs[it].cell && tabs[it].valid()
        }

    fun selected() = tabs.indices.singleOrNull { tabs[it].title.isSelected }
    fun active() = valid() && frame.isShown && pages.isShown && row.visibility == View.VISIBLE &&
        holder.visibility == View.VISIBLE && shell.translationY < frame.height && shell.alpha > 0f

    companion object {
        private const val FRAME = "com.dragon.read.widget.BottomTabFrameLayout"
        private const val ROW = "com.dragon.read.widget.BottomTabBarLayout"
        private const val TITLE = "com.dragon.read.base.basescale.ScaleTextView"

        fun discover(root: View): FanqieBinding? {
            val queue = ArrayDeque<View>()
            queue.add(root)
            var result: FanqieBinding? = null
            var budget = 512
            while (queue.isNotEmpty()) {
                val view = queue.removeFirst() as? ViewGroup ?: continue
                if (view.visibility != View.VISIBLE) continue
                if (view.javaClass.name == FRAME) {
                    val binding = bind(view) ?: return null
                    if (result != null || !binding.active() || binding.selected() == null) return null
                    result = binding
                    continue
                }
                // No fragment/list traversal under the main content branch.
                if (view.javaClass.name == "com.dragon.read.widget.ActiveFrameLayout") {
                    for (i in 0 until view.childCount) {
                        val shell = view.getChildAt(i) as? ViewGroup ?: continue
                        if (shell.visibility != View.VISIBLE || shell.height > view.height / 4) continue
                        for (j in 0 until shell.childCount) {
                            if (--budget < 0) return null
                            val child = shell.getChildAt(j)
                            if (child.javaClass.name == FRAME) queue.add(child)
                        }
                    }
                } else {
                    for (i in 0 until view.childCount) {
                        if (--budget < 0) return null
                        queue.add(view.getChildAt(i))
                    }
                }
            }
            return result
        }

        fun bind(frame: ViewGroup): FanqieBinding? {
            if (frame.javaClass.name != FRAME || !frame.isAttachedToWindow) return null
            val shell = frame.parent as? ViewGroup ?: return null
            val root = shell.parent as? ViewGroup ?: return null
            if (root.javaClass.name != "com.dragon.read.widget.ActiveFrameLayout" ||
                root.parent?.javaClass?.name != "com.dragon.read.pages.main.MainPageDrawerLayout" ||
                shell.height != frame.height || frame.height <= 0 || frame.width != root.width) return null
            // The native fragment container precedes the empty floating overlay and tab shell.
            val pages = root.getChildAt(0) as? ViewGroup ?: return null
            if (pages === shell || pages.width != root.width || pages.height != root.height ||
                pages.childCount == 0) return null
            val inner = frame.groups().singleOrNull {
                it.javaClass.name == "com.dragon.read.widget.BottomTabScaleLayout"
            } ?: return null
            val row = inner.groups().flatMap { it.groups() }.singleOrNull {
                it.javaClass.name == ROW
            } ?: return null
            if (row.childCount !in targetSpec.preferredSlots) return null
            // BottomTabBarLayout adds each native button's getView() in visual order.
            // Use those actual action owners, including wrapped reward/profile cells.
            val tabs = ArrayList<Tab>()
            for (i in 0 until row.childCount) {
                val cell = row.getChildAt(i) as? ViewGroup ?: return null
                if (cell.width <= 0 || cell.left < (tabs.lastOrNull()?.cell?.right ?: 0)) return null
                val title = (sequenceOf(cell) + cell.groups().filter { it.visibility == View.VISIBLE })
                    .flatMap { it.children() }.filterIsInstance<TextView>()
                    .singleOrNull { it.javaClass.name == TITLE } ?: return null
                val siblings = (title.parent as ViewGroup).children().filter { !it.isClickable }
                val badge = siblings.filterIsInstance<TextView>().singleOrNull { it !== title }
                val dot = siblings.singleOrNull { it.javaClass == View::class.java }
                tabs.add(Tab(cell, title, badge, dot))
            }
            return FanqieBinding(frame, inner, row, pages, tabs).takeIf { it.valid() }
        }

        private fun ViewGroup.children() = (0 until childCount).asSequence().map(::getChildAt)
        private fun ViewGroup.groups() = children().filterIsInstance<ViewGroup>()
    }
}
