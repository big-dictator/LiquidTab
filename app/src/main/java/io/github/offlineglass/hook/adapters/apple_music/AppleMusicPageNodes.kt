package io.github.offlineglass.hook.adapters.apple_music

import android.graphics.Rect
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo

internal object AppleMusicPageNodes {
    private val childId = runCatching {
        AccessibilityNodeInfo::class.java.getDeclaredMethod("getChildId", Int::class.javaPrimitiveType)
            .apply { isAccessible = true }
    }.getOrNull()
    data class Semantic(
        val id: Int, val parent: Int, val bounds: Rect, val label: String?,
        val clickable: Boolean, val longClickable: Boolean, val editable: Boolean,
    )
    fun semantics(compose: View): List<Semantic>? {
        val provider = compose.accessibilityNodeProvider ?: return null
        val readChild = childId ?: return null
        val pending = ArrayDeque<Pair<Int, Int>>()
        val visited = HashSet<Int>()
        val result = ArrayList<Semantic>()
        pending.add(View.NO_ID to View.NO_ID)
        while (pending.isNotEmpty() && visited.size < 240) {
            val (id, parent) = pending.removeFirst()
            if (!visited.add(id)) continue
            val node = provider.createAccessibilityNodeInfo(id) ?: continue
            try {
                val bounds = Rect()
                node.getBoundsInScreen(bounds)
                if (node.isVisibleToUser && !bounds.isEmpty) {
                    result += Semantic(id, parent, bounds, node.contentDescription?.toString()
                        ?: node.text?.toString(), node.isClickable, node.isLongClickable, node.isEditable || node.className == "android.widget.EditText")
                }
                for (i in 0 until minOf(node.childCount, 40)) {
                    val packed = readChild.invoke(node, i) as Long
                    val child = (packed ushr 32).toInt()
                    if (child != Int.MAX_VALUE) pending.add(child to id)
                }
            } finally {
                @Suppress("DEPRECATION")
                node.recycle()
            }
        }
        return result.takeIf { pending.isEmpty() }
    }
}
