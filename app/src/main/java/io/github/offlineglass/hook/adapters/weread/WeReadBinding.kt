package io.github.offlineglass.hook.adapters.weread

import android.content.res.Resources
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

internal fun View.entry(): String? = if (id <= 0) null else try {
    resources.getResourceEntryName(id)
} catch (_: Resources.NotFoundException) { null }

internal inline fun <reified T : View> ViewGroup.uniqueChild(matches: (T) -> Boolean): T? {
    var found: T? = null
    for (i in 0 until childCount) {
        val child = getChildAt(i) as? T ?: continue
        if (!matches(child)) continue
        if (found != null) return null
        found = child
    }
    return found
}

internal class WeReadTab(
    val role: String, val view: ViewGroup, val icon: ImageView, val title: TextView,
    val dot: View?, val count: TextView?,
) {
    val id = view.id
    val iconId = icon.id
    val tag = view.tag
    val children = view.childCount
    fun valid(row: LinearLayout, index: Int) =
        row.getChildAt(index) === view && view.id == id && view.tag === tag &&
            view.childCount == children && icon.parent === view && icon.id == iconId &&
            title.parent === view && (dot == null || dot.parent === view) &&
            (count == null || count.parent === view)
}

internal class WeReadBinding private constructor(
    val bar: ViewGroup, val row: LinearLayout, val pager: ViewGroup, val tabs: List<WeReadTab>,
    private val home: ViewGroup, private val page: View, private val stack: ViewGroup,
) {
    private val barId = bar.id
    private val pagerId = pager.id
    fun valid() = bar.isAttachedToWindow && bar.id == barId && pager.id == pagerId &&
        bar.parent === home && pager.parent === home && home.parent === page && page.parent === stack &&
        row.parent === bar && bar.childCount == 1 && row.childCount == tabs.size &&
        tabs.indices.all { tabs[it].valid(row, it) }

    fun active(): Boolean {
        if (!valid() || !bar.isShown || !pager.isShown || page.alpha <= 0f || bar.width <= 0) return false
        // A detail fragment can cover the home fragment in the same Activity.
        for (i in stack.childCount - 1 downTo 0) {
            val sibling = stack.getChildAt(i)
            if (sibling === page) return true
            if (sibling.visibility == View.VISIBLE && sibling.alpha > 0f) return false
        }
        return false
    }

    fun selected() = tabs.indices.singleOrNull {
        tabs[it].view.visibility == View.VISIBLE && tabs[it].view.isSelected
    }

    companion object {
        // Traverse only the window shell. Never descend into RN lists, books or the shelf pager.
        fun discover(root: View): WeReadBinding? {
            val queue = ArrayDeque<ViewGroup>()
            queue.add(root as? ViewGroup ?: return null)
            var budget = 128
            var result: WeReadBinding? = null
            while (queue.isNotEmpty()) {
                val parent = queue.removeFirst()
                for (i in 0 until parent.childCount) {
                    if (--budget < 0) return null
                    val child = parent.getChildAt(i) as? ViewGroup ?: continue
                    if (child.visibility != View.VISIBLE) continue
                    when (child.entry()) {
                        "home_view_pager" -> continue
                        "home_tab_bar" -> {
                            val match = bind(child)?.takeIf { it.active() && it.selected() != null } ?: continue
                            if (result != null) return null
                            result = match
                        }
                        else -> if (child.id != android.R.id.navigationBarBackground) queue.add(child)
                    }
                }
            }
            return result
        }

        fun bind(bar: ViewGroup): WeReadBinding? {
            if (bar.entry() != "home_tab_bar" || bar.childCount != 1) return null
            val home = bar.parent as? ViewGroup ?: return null
            val page = home.parent as? View ?: return null
            val stack = page.parent as? ViewGroup ?: return null
            if (stack.entry() != "fragment_id") return null
            val pager = home.uniqueChild<ViewGroup> { it.entry() == "home_view_pager" } ?: return null
            val row = bar.getChildAt(0) as? LinearLayout ?: return null
            if (row.orientation != LinearLayout.HORIZONTAL || row.childCount !in 2..4) return null
            val tabs = ArrayList<WeReadTab>()
            val roles = mutableSetOf<String>()
            for (i in 0 until row.childCount) {
                val tab = row.getChildAt(i) as? ViewGroup ?: return null
                val role = tab.entry()?.removePrefix("home_tab_") ?: return null
                if (tab.entry() != "home_tab_$role" || !roles.add(role)) return null
                when (role) {
                    "shelf" -> if (!tab.isFocusable && !tab.hasOnClickListeners()) return null
                    "discover", "personal", "timeline" -> if (!tab.hasOnClickListeners()) return null
                    else -> return null
                }
                val tag = tab.tag as? Enum<*> ?: return null
                if (tabs.any { it.tag === tag || it.tag?.javaClass != tag.javaClass }) return null
                val icon = tab.uniqueChild<ImageView> { it.entry() == "home_tab_icon_$role" } ?: return null
                val countName = "home_tab_${role}_unread_count"
                val title = tab.uniqueChild<TextView> { it.entry() != countName } ?: return null
                val dot = tab.uniqueChild<View> { it.entry() == "home_tab_${role}_unread_point" }
                val count = tab.uniqueChild<TextView> { it.entry() == countName }
                tabs += WeReadTab(role, tab, icon, title, dot, count)
            }
            if (!roles.containsAll(listOf("discover", "shelf")) ||
                tabs.count { it.view.visibility == View.VISIBLE } < 2) return null
            return WeReadBinding(bar, row, pager, tabs, home, page, stack)
        }
    }
}
