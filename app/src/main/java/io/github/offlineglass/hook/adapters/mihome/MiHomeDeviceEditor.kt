package io.github.offlineglass.hook.adapters.mihome

import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.TextView

/** Native device selection overlay above the home content. */
internal class MiHomeDeviceEditor private constructor(
    private val content: ViewGroup,
    private val overlay: ViewGroup,
    private val toolbar: ViewGroup,
    private val done: ImageButton,
    private val panel: ViewGroup,
    private val actions: ViewGroup,
) {
    fun isVisible(): Boolean =
        overlay.parent === content && toolbar.parent === overlay && panel.parent === overlay &&
            actions.parent === panel && done.parent === toolbar && done.isShown

    companion object {
        private const val RECYCLER_VIEW = "androidx.recyclerview.widget.RecyclerView"
        private val doneLabels = setOf("完成", "Done")

        fun find(root: View): MiHomeDeviceEditor? {
            val content = root.findViewById<ViewGroup>(android.R.id.content) ?: return null
            return content.groups().mapNotNull { bind(content, it) }.singleOrNull()
        }

        private fun bind(content: ViewGroup, overlay: ViewGroup): MiHomeDeviceEditor? {
            if (!overlay.isShown || overlay.childCount !in 2..6) return null
            val groups = overlay.groups()
            val done = groups.flatMap { toolbar ->
                toolbar.children().filterIsInstance<ImageButton>().filter { button ->
                    button.isShown && button.isClickable &&
                        button.contentDescription?.toString()?.trim() in doneLabels &&
                        toolbar.children().any { it is TextView && it.isShown && !it.text.isNullOrBlank() }
                }
            }.singleOrNull() ?: return null
            val toolbar = done.parent as ViewGroup
            val actionLists = groups.filter { it !== toolbar }.flatMap { panel ->
                // The list and empty-state text remain mounted when no devices are selected.
                if (panel.children().none { it is TextView }) return@flatMap emptyList()
                panel.groups().filter { list ->
                    generateSequence<Class<*>>(list.javaClass) { it.superclass }
                        .any { it.name == RECYCLER_VIEW }
                }
            }
            val actions = actionLists.singleOrNull() ?: return null
            val panel = actions.parent as ViewGroup
            if (toolbar.top >= panel.top || toolbar.width < overlay.width / 2 ||
                panel.width < overlay.width / 2) return null
            return MiHomeDeviceEditor(content, overlay, toolbar, done, panel, actions)
        }

        private fun ViewGroup.children(): List<View> =
            (0 until childCount).map(::getChildAt)

        private fun ViewGroup.groups(): List<ViewGroup> = children().filterIsInstance<ViewGroup>()
    }
}
