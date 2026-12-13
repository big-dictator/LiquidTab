package io.github.offlineglass.hook.adapters.xhs

import android.os.Handler
import android.os.Looper
import android.view.View
import java.util.IdentityHashMap

/** A top control can refresh a descendant display list before the next control
 * inspects it. Share its damage with later readers of that subtree for this frame only. */
internal object XhsSceneDamage {
    private val changed = IdentityHashMap<View, Boolean>()
    private val main = Handler(Looper.getMainLooper())
    private val clear = Runnable { changed.clear() }

    // A wrapper can keep its display list while the scroll or Compose child
    // replaces its own. Inspect only shallow wrappers, never walk a feed.
    fun sourceDirty(view: View): Boolean {
        if (dirty(view)) return true
        var current = view
        repeat(4) {
            val group = current as? android.view.ViewGroup ?: return false
            if (group.childCount !in 1..8) return false
            var next: View? = null
            var count = 0
            for (i in 0 until group.childCount) {
                val child = group.getChildAt(i) ?: continue
                if (child.visibility != View.VISIBLE || child is io.github.offlineglass.hook.adapters.AdapterOwnedOverlay ||
                    child is io.github.offlineglass.hook.GlassHostLayout) continue
                if (dirty(child)) return true
                if (child is android.view.ViewGroup) { next = child; count++ }
            }
            if (count != 1) return false
            current = next ?: return false
        }
        return false
    }

    fun dirty(view: View): Boolean {
        val dirty = view.isDirty
        if (dirty) {
            // Clear after traversal, without requesting another vsync.
            if (changed.isEmpty()) main.post(clear)
            var current: View? = view
            while (current != null && !changed.containsKey(current)) {
                changed[current] = true
                current = current.parent as? View
            }
        }
        return dirty || changed.containsKey(view)
    }
}
