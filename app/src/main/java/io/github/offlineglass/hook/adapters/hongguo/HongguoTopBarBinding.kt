package io.github.offlineglass.hook.adapters.hongguo

import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import java.lang.reflect.Method

internal class HongguoTopBarBinding(
    val row: ViewGroup,
    val slider: ViewGroup,
    val left: View,
    val search: View,
    private val access: Access,
) {
    data class Channel(val title: String, val cell: View)
    internal data class Access(val row: Method, val titles: Method, val selection: Method)

    fun channels(clickable: (View) -> Boolean): List<Channel>? = runCatching {
        val container = access.row.invoke(slider) as? LinearLayout ?: return null
        if (container.parent !== slider) return null
        val titles = access.titles.invoke(slider) as? List<*> ?: return null
        if (titles.size !in 2..16 || titles.size != container.childCount) return null
        titles.mapIndexed { index, item ->
            val title = (item as? String)?.trim()?.takeIf(String::isNotEmpty) ?: return null
            val cell = container.getChildAt(index)
            if (!clickable(cell)) return null
            Channel(title, cell)
        }.takeIf { channels -> channels.map(Channel::title).distinct().size == channels.size }
    }.getOrNull()

    fun selectedIndex(): Int? = runCatching { access.selection.invoke(slider) as? Int }.getOrNull()

    internal companion object {
        private const val CHANNEL_SLIDER = "com.dragon.read.widget.tab.SlidingTabLayout"
        private const val ACTION_ICON = "com.dragon.read.base.basescale.ScaleImageView"
        private const val SEARCH_ACTION = "com.dragon.read.base.basescale.ScaleLayout"
        private const val DRAWER = "com.dragon.read.pages.main.MainPageDrawerLayout"
        private const val DRAWER_CONTENT = "com.dragon.read.widget.ActiveFrameLayout"
        private val accessors = mutableMapOf<Class<*>, Access?>()

        fun drawer(root: ViewGroup): Pair<ViewGroup, View>? {
            val drawer = (0 until root.childCount).asSequence().map(root::getChildAt)
                .filterIsInstance<ViewGroup>().filter { it.javaClass.name == DRAWER }.toList()
                .singleOrNull() ?: return null
            val content = (0 until drawer.childCount).asSequence().map(drawer::getChildAt)
                .filter { it.javaClass.name == DRAWER_CONTENT && it.width == drawer.width }
                .toList().singleOrNull() ?: return null
            return drawer to content
        }

        fun find(content: View, clickable: (View) -> Boolean): HongguoTopBarBinding? {
            val queue = ArrayDeque<Pair<View, Int>>()
            queue.add(content to 0)
            var remaining = 280
            var match: HongguoTopBarBinding? = null
            val position = IntArray(2)
            val origin = IntArray(2).also(content::getLocationInWindow)
            while (queue.isNotEmpty() && remaining-- > 0) {
                val (node, depth) = queue.removeFirst()
                if (node !is ViewGroup || !node.isShown || node.width <= 0 || node.height <= 0) continue
                node.getLocationInWindow(position)
                if (position[1] - origin[1] > content.height / 4) continue
                if (node.javaClass.name == CHANNEL_SLIDER) {
                    val bound = bind(node, clickable) ?: continue
                    if (match != null) return null
                    match = bound
                } else if (depth < 7) {
                    for (i in 0 until node.childCount) {
                        val child = node.getChildAt(i)
                        // The home header is shallow. Don't enter feed RecyclerViews or WebViews.
                        val owner = child.javaClass.name
                        if (!owner.startsWith("androidx.recyclerview.") && child !is android.webkit.WebView) {
                            queue.add(child to depth + 1)
                        }
                    }
                }
            }
            return match.takeIf { queue.isEmpty() }
        }

        private fun bind(slider: ViewGroup, clickable: (View) -> Boolean): HongguoTopBarBinding? {
            val row = slider.parent as? ViewGroup ?: return null
            if (row.width <= 0 || row.height <= 0 || slider.width < row.width / 2) return null
            val children = (0 until row.childCount).map(row::getChildAt)
            // The native title XML places a directly clickable scaled icon to the
            // left and a dedicated clickable scaled FrameLayout in the right anchor.
            val left = children.filter {
                it is ImageView && it.javaClass.name == ACTION_ICON && it.right <= slider.left &&
                    it.isShown && it.width > 0 && clickable(it)
            }.singleOrNull() ?: return null
            val search = children.filterIsInstance<FrameLayout>().filter {
                it.left >= slider.right && it.isShown && it.width > 0
            }.flatMap { anchor ->
                (0 until anchor.childCount).map(anchor::getChildAt).filter {
                    it is FrameLayout && it.javaClass.name == SEARCH_ACTION &&
                        it.isShown && it.width > 0 && clickable(it)
                }
            }.singleOrNull() ?: return null
            val type = slider.javaClass
            if (!accessors.containsKey(type)) accessors[type] = runCatching {
                val container = type.getMethod("getTabContainer")
                val titles = type.getMethod("getTitles")
                val selection = type.getMethod("getCurrentTab")
                if (!LinearLayout::class.java.isAssignableFrom(container.returnType) ||
                    !List::class.java.isAssignableFrom(titles.returnType) ||
                    selection.returnType != Int::class.javaPrimitiveType
                ) null else Access(container, titles, selection)
            }.getOrNull()
            val access = accessors[type] ?: return null
            return HongguoTopBarBinding(row, slider, left, search, access)
                .takeIf { it.channels(clickable) != null }
        }
    }
}
