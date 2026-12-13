package io.github.offlineglass.hook.adapters.personalassistant

import android.view.View
import android.view.ViewTreeObserver
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/** One passive listener per overlay window. Membership only changes at material bind/unbind. */
internal class AssistantWidgetFrames(private val once: Boolean = false, private val includeHidden: Boolean = false,
    private val update: (View) -> Unit) {
    private val groups = WeakHashMap<ViewTreeObserver, Group>()
    private val observed = WeakHashMap<View, Group>()

    private inner class Group(observer: ViewTreeObserver) : ViewTreeObserver.OnPreDrawListener {
        val tree = WeakReference(observer)
        var members = emptyArray<WeakReference<View>>()

        override fun onPreDraw(): Boolean {
            val batch = members
            if (once) {
                unregister(this)
                for (ref in batch) ref.get()?.let { if (observed[it] === this) observed.remove(it) }
            }
            for (ref in batch) {
                val view = ref.get() ?: continue
                if (!view.isAttachedToWindow || view.viewTreeObserver !== tree.get()) continue
                if (once || view.windowVisibility == View.VISIBLE && (includeHidden || view.isShown)) update(view)
            }
            return true
        }
    }

    fun add(view: View): Boolean {
        val observer = view.viewTreeObserver
        if (!observer.isAlive || observed[view]?.tree?.get() === observer) return false
        remove(view)
        val group = groups.getOrPut(observer) { Group(observer).also(observer::addOnPreDrawListener) }
        group.members += WeakReference(view)
        observed[view] = group
        return true
    }

    fun remove(view: View) {
        val group = observed.remove(view) ?: return
        group.members = group.members.filter { it.get()?.let { member -> member !== view } == true }.toTypedArray()
        if (group.members.isEmpty()) unregister(group)
    }

    private fun unregister(group: Group) {
        group.tree.get()?.let { tree ->
            if (tree.isAlive) tree.removeOnPreDrawListener(group)
            if (groups[tree] === group) groups.remove(tree)
        }
    }
}
