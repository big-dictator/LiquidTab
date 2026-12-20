package io.github.offlineglass.hook.adapters.wechat

import android.view.ViewGroup
import java.util.WeakHashMap

/** Both the glass header and the conversation may need to draw outside the
 * same parent. Restore the native flags only after the last user releases it. */
internal class WeChatChatClip(private val group: ViewGroup) {
    private class Flags(val children: Boolean, val padding: Boolean, var users: Int = 0)
    private var opened = false

    fun open() {
        if (opened) return
        val flags = shared.getOrPut(group) { Flags(group.clipChildren, group.clipToPadding) }
        flags.users++
        opened = true
        if (group.clipChildren) group.clipChildren = false
        if (group.clipToPadding) group.clipToPadding = false
    }

    fun restore() {
        if (!opened) return
        opened = false
        val flags = shared[group] ?: return
        if (--flags.users != 0) return
        shared.remove(group)
        if (!group.clipChildren && flags.children) group.clipChildren = true
        if (!group.clipToPadding && flags.padding) group.clipToPadding = true
    }

    private companion object {
        val shared = WeakHashMap<ViewGroup, Flags>()
    }
}

/** Extend drawing only. The native scroll viewport, padding, message positions
 * and system gesture clearance continue to belong to WeChat. */
internal class WeChatChatDrawEdge(private val scene: ViewGroup, private val viewport: ViewGroup) {
    private val position = IntArray(2)
    private val parents = generateSequence(scene.parent as? ViewGroup) { it.parent as? ViewGroup }
        .take(20).map(::WeChatChatClip).toList()
    private var open = false
    var messages = 0
        private set
    var wallpaper = 0
        private set

    fun update(nativeExtension: Int, reachBottom: Boolean) {
        messages = nativeExtension
        wallpaper = nativeExtension
        val bottom = if (reachBottom) scene.rootView.height else 0
        if (bottom > 0) {
            // Coordinates are local to this window, including split screen.
            // A translated last row must not change the wallpaper's crop.
            wallpaper = maxOf(nativeExtension, distance(scene, bottom))
            messages = maxOf(nativeExtension, distance(viewport, bottom))
        }
        val needed = wallpaper > nativeExtension || messages > nativeExtension
        if (needed == open) return
        open = needed
        if (needed) parents.forEach(WeChatChatClip::open)
        else for (i in parents.indices.reversed()) parents[i].restore()
    }

    private fun distance(view: ViewGroup, bottom: Int): Int {
        if (view.height <= 0) return 0
        view.getLocationInWindow(position)
        val edge = position[1] + view.height
        return if (edge in 1 until bottom) bottom - edge else 0
    }
}
