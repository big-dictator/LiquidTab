package io.github.offlineglass.hook.adapters.fanqie

import android.view.View
import android.view.ViewGroup

/** Bind only fixed siblings of the feed, never its scrolling items. */
internal class FanqieFloatingControls {
    private class Offset(var original: Float, var applied: Float)
    private val offsets = mutableMapOf<View, Offset>()
    private val seen = mutableSetOf<View>()
    private val position = IntArray(2)
    private var limit = 0

    fun begin(pages: ViewGroup, clearance: Int) {
        seen.clear()
        pages.getLocationInWindow(position)
        limit = position[1] + pages.height - clearance
    }

    fun inspect(parent: ViewGroup) {
        when (parent.javaClass.name) {
            "com.dragon.read.editor.InfiniteFloatingContainer",
            "com.dragon.read.widget.CommonLayout" -> {
                // The editor's action wrapper has no stable name. Verify its nested click
                // owner and publish content, also on the bookstore's refresh overlay.
                val control = parent.groups().singleOrNull { wrapper ->
                    wrapper.width in 1..parent.width / 2 && wrapper.height in 1..parent.height / 3 &&
                        wrapper.groups().any { layout ->
                            layout.groups().any { action ->
                                action.isClickable && action.children().any {
                                    it.javaClass.name == "com.dragon.read.editor.CollapsingPublishLayout"
                                }
                            }
                        }
                }
                control?.let(::lift)
            }
            "com.lynx.tasm.LynxView" -> {
                // Rewards: the floating chest and the full-screen feed are separate
                // Lynx scroll roots. Only their fixed siblings participate in stacking.
                val scrolls = parent.groups().filter {
                    it.javaClass.name == "com.lynx.tasm.behavior.ui.scroll.AndroidScrollView"
                }
                if (scrolls.singleOrNull { it.width == parent.width && it.height == parent.height } == null) return
                val chest = scrolls.singleOrNull {
                    it.width in 1..parent.width / 2 && it.height in 1..parent.height / 3 &&
                        it.right == parent.width && it.bottom > parent.height * .8f &&
                        it.groups().any { outer -> outer.groups().any { inner ->
                            inner.groups().any { content -> content.children().any { animation ->
                                animation.javaClass.name == "com.bytedance.ies.xelement.bytedlottie.LynxBytedLottieAnimationView"
                            } }
                        } }
                } ?: return
                lift(chest)
                chest.getLocationInWindow(position)
                val chestTop = position[1]
                val pendant = scrolls.singleOrNull {
                    it !== chest && it.width in 1..parent.width / 2 && it.height in 1..parent.height / 3 &&
                        it.left >= chest.left && it.right <= chest.right && it.top < chest.top &&
                        it.childCount == 1 && it.getChildAt(0) is ViewGroup &&
                        it.getChildAt(0).width == it.width && it.getChildAt(0).height == it.height
                } ?: return
                val gap = (chest.top - pendant.bottom).coerceIn(1, chest.height / 8 + 1)
                lift(pendant, chestTop - gap)
            }
        }
    }

    private fun ViewGroup.children() = if (childCount > 24) emptySequence()
        else (0 until childCount).asSequence().map(::getChildAt)

    private fun ViewGroup.groups() = children().filterIsInstance<ViewGroup>().filter { it.visibility == View.VISIBLE }

    private fun lift(view: View, bottomLimit: Int = limit) {
        seen.add(view)
        val translation = view.translationY
        val offset = offsets.getOrPut(view) { Offset(translation, translation) }
        if (translation != offset.applied) offset.original = translation
        view.getLocationInWindow(position)
        val allowed = translation + (bottomLimit - position[1] - view.height)
        offset.applied = minOf(offset.original, allowed)
        if (translation != offset.applied) view.translationY = offset.applied
    }

    fun finish() {
        offsets.entries.removeAll { (view, offset) ->
            if (view in seen) return@removeAll false
            if (view.translationY == offset.applied) view.translationY = offset.original
            true
        }
        seen.clear()
    }
}
