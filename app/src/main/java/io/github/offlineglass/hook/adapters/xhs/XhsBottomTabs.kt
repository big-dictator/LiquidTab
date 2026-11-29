package io.github.offlineglass.hook.adapters.xhs

import android.os.SystemClock
import android.view.View
import android.view.ViewGroup

/** The native bar retains its business state even when some cells are invisible. */
internal class XhsBottomTabs {
    private var source: ViewGroup? = null
    private var ids = IntArray(0)
    private var binding: Binding? = null
    private var retryAfter = 0L

    fun bind(candidate: ViewGroup?): Binding? {
        if (candidate == null || !candidate.isAttachedToWindow) return null
        if (source !== candidate) {
            source = candidate
            ids = entries.map { candidate.resources.getIdentifier(it, "id", candidate.context.packageName) }.toIntArray()
            binding = null
            retryAfter = 0L
        }
        binding?.let { if (it.isValid()) return it }
        val now = SystemClock.uptimeMillis()
        if (now < retryAfter) return null
        retryAfter = now + 250L
        binding = findBinding(candidate)
        return binding
    }

    fun clear() {
        source = null
        binding = null
    }

    private fun findBinding(root: ViewGroup): Binding? {
        val queue = ArrayDeque<ViewGroup>()
        queue.add(root)
        var result: Binding? = null
        repeat(48) {
            val bar = queue.removeFirstOrNull() ?: return result
            val candidate = match(bar)
            if (candidate != null) {
                if (result != null) return null
                result = candidate
            } else {
                for (index in 0 until bar.childCount) {
                    val child = bar.getChildAt(index)
                    if (child is ViewGroup && !XhsTopBinding.isRecycler(child)) queue.add(child)
                }
            }
        }
        return null
    }

    private fun match(bar: ViewGroup): Binding? {
        val cells = arrayOfNulls<View>(entries.size)
        for (index in 0 until bar.childCount) {
            val child = bar.getChildAt(index)
            if (child.id <= 0) continue
            val slot = ids.indexOf(child.id)
            if (slot < 0) continue
            if (cells[slot] != null) return null
            cells[slot] = child
        }
        if (cells[0] == null || cells[3] == null || cells[4] == null) {
            if (bar.javaClass.name != HOME_TAB_BAR) return null
            for (index in cells.indices) {
                val method = runCatching { bar.javaClass.getMethod(getters[index]) }.getOrNull() ?: continue
                if (!View::class.java.isAssignableFrom(method.returnType)) continue
                val cell = runCatching { method.invoke(bar) as? View }.getOrNull() ?: continue
                if (cell.parent !== bar || (cells[index] != null && cells[index] !== cell)) return null
                cells[index] = cell
            }
            if (cells[0] == null || cells[3] == null || cells[4] == null) {
                // This native row has four page cells and a separate publish
                // container. The surviving Store resource anchors the order.
                val pages = (0 until bar.childCount).map(bar::getChildAt)
                    .filter { it.javaClass.name == HOME_TAB_CELL && it.hasOnClickListeners() }
                    .sortedBy(View::getLeft)
                if (pages.size != 4 || cells[STORE] !== pages[1] ||
                    pages.zipWithNext().any { (left, right) -> left.right > right.left }) return null
                for ((index, cell) in listOf(0, STORE, 3, 4).zip(pages)) {
                    if (cells[index] != null && cells[index] !== cell) return null
                    cells[index] = cell
                }
                if (cells[PUBLISH] == null) {
                    cells[PUBLISH] = (0 until bar.childCount).map(bar::getChildAt).singleOrNull {
                        it is android.widget.RelativeLayout && it.hasOnClickListeners() &&
                            it.left >= pages[1].right && it.right <= pages[2].left
                    }
                }
            }
        }
        if (cells.filterNotNull().distinct().size != cells.count { it != null }) return null
        return Binding(bar, cells)
    }

    internal class Binding(val bar: ViewGroup, private val cells: Array<View?>) {
        private val childCount = bar.childCount

        fun isValid(): Boolean = bar.isAttachedToWindow && bar.childCount == childCount &&
            cells.all { it == null || it.parent === bar }

        fun entry(index: Int): View? = cells.getOrNull(index)

        fun selectedPage(): Int? {
            var selected = -1
            for (index in cells.indices) {
                if (index == PUBLISH || cells[index]?.isSelected != true) continue
                if (selected >= 0) return null
                selected = index
            }
            return selected.takeIf { it >= 0 }
        }
    }

    companion object {
        const val STORE = 1
        private const val PUBLISH = 2
        private const val HOME_TAB_BAR = "com.xingin.xhs.homepage.tabbar.TabBarView"
        private const val HOME_TAB_CELL = "com.xingin.xhs.homepage.tabbar.TabView"
        private val getters = arrayOf("getIndexHome", "getIndexStore", "getIndexPost", "getIndexMessage", "getIndexMe")
        private val entries = arrayOf("index_home", "index_store", "index_post", "index_message", "index_me")
    }
}
