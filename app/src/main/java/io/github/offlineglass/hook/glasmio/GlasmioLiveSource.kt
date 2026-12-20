package io.github.offlineglass.hook.glasmio

import android.view.ViewGroup
import android.view.ViewTreeObserver
import io.github.offlineglass.hook.adapters.xhs.XhsSceneDamage
import java.util.WeakHashMap

/**
 * A RenderNode is a mutable display list, not a content revision. Observe the
 * producer once, before any of its consumers can clear descendant damage.
 * Independent from the adapter's geometry, scene recording and selection.
 */
internal class GlasmioLiveSource(private val root: ViewGroup) : ViewTreeObserver.OnPreDrawListener {
    private val clients = LinkedHashSet<GlasmioControls>()
    private val lists = WeakHashMap<ViewGroup, Anchor>()
    private var observer: ViewTreeObserver? = null
    private val viewport = Anchor()
    private var revision = 0L

    // RecyclerView moves children without necessarily changing its scrollY.
    private class Anchor {
        var key = Long.MIN_VALUE
        fun changed(group: ViewGroup): Boolean {
            val first = group.getChildAt(0)
            var next = 31L * group.scrollX + group.scrollY
            next = next * 31 + group.top
            next = next * 31 + group.left
            next = next * 31 + group.childCount
            if (first != null) {
                next = next * 31 + System.identityHashCode(first)
                next = next * 31 + first.x.toRawBits()
                next = next * 31 + first.y.toRawBits()
            }
            val moved = next != key
            key = next
            return moved || XhsSceneDamage.dirty(group) || (first != null && XhsSceneDamage.dirty(first))
        }
    }

    fun observeList(view: ViewGroup) { lists.getOrPut(view) { Anchor() } }
    fun subscribe(control: GlasmioControls) {
        clients.add(control)
        if (observer?.isAlive != true) {
            observer = root.viewTreeObserver.also { it.addOnPreDrawListener(this) }
        }
    }
    fun unsubscribe(control: GlasmioControls) {
        clients.remove(control)
        if (clients.isEmpty()) stop()
    }
    private fun stop() {
        observer?.takeIf { it.isAlive }?.removeOnPreDrawListener(this)
        observer = null
    }
    fun release() { stop(); clients.clear(); lists.clear() }

    override fun onPreDraw(): Boolean {
        if (!root.isShown || !root.hasWindowFocus() || root.windowVisibility != 0) return true
        var refresh = viewport.changed(root)
        for (entry in lists.entries) {
            val list = entry.key
            if (list.isShown && entry.value.changed(list)) refresh = true
        }
        if (refresh) {
            revision++
            for (control in clients) control.contentChanged(revision)
        }
        return true
    }
}
