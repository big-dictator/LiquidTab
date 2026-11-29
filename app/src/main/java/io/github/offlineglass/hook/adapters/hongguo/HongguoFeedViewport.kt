package io.github.offlineglass.hook.adapters.hongguo

import android.graphics.drawable.LayerDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout

/** Owns the native feed's bottom reservation and its separate background strip. */
internal class HongguoFeedViewport {
    private class Binding(val container: View, val strip: View, val reservedHeight: Int) {
        var originalMargin: Int? = null
        var originalAlpha: Float? = null
    }

    private val feeds = mutableMapOf<View, Binding>()
    private val mediaHeights = mutableMapOf<View, Int>()
    private val screenPosition = IntArray(2)
    private val otherPosition = IntArray(2)

    fun bind(root: ViewGroup, pages: List<Pair<FrameLayout, View>>) {
        val containers = mutableSetOf<View>()
        val media = mutableSetOf<View>()
        for ((player, pager) in pages) {
            val container = pager.parent as? FrameLayout ?: continue
            if (container.javaClass.name != PAGER_CONTAINER || container.width != pager.width) continue
            if (feeds[container]?.strip?.isAttachedToWindow == false) restoreFeed(container)
            val binding = feeds[container] ?: findBinding(root, container) ?: continue
            feeds[container] = binding
            containers.add(container)
            val slot = (0 until player.childCount).asSequence().map(player::getChildAt)
                .filter { it.javaClass.name == MEDIA_SLOT && it.width == player.width }
                .toList().singleOrNull() ?: continue
            val params = slot.layoutParams as? FrameLayout.LayoutParams ?: continue
            if (slot !in mediaHeights && params.height > 0 &&
                params.height == binding.reservedHeight
            ) {
                // On this path the native media wrapper retained the old page height.
                // Let it follow its parent and leave video scaling to the renderer.
                mediaHeights[slot] = params.height
                params.height = ViewGroup.LayoutParams.MATCH_PARENT
                slot.layoutParams = params
            }
            media.add(slot)
        }
        feeds.keys.filterNot(containers::contains).forEach(::restoreFeed)
        mediaHeights.keys.filterNot(media::contains).forEach(::restoreMedia)
    }

    fun apply() {
        for (binding in feeds.values) {
            val container = binding.container
            if (!container.isAttachedToWindow || !binding.strip.isAttachedToWindow) continue
            val params = container.layoutParams as? FrameLayout.LayoutParams ?: continue
            val margin = params.bottomMargin
            if (params.height == ViewGroup.LayoutParams.MATCH_PARENT &&
                margin > 0 && margin == binding.strip.height
            ) {
                binding.originalMargin = margin
                params.bottomMargin = 0
                container.layoutParams = params
            }
            if (binding.originalMargin != null && params.bottomMargin == 0 && binding.strip.alpha != 0f) {
                binding.originalAlpha = binding.strip.alpha
                binding.strip.alpha = 0f
            }
        }
    }

    private fun findBinding(root: ViewGroup, container: FrameLayout): Binding? {
        val params = container.layoutParams as? FrameLayout.LayoutParams ?: return null
        val margin = params.bottomMargin
        if (params.height != ViewGroup.LayoutParams.MATCH_PARENT ||
            margin !in 1..(root.height / 5) || container.width < root.width * .85f
        ) return null
        val touch = container.parent as? FrameLayout ?: return null
        if (touch.javaClass.name != TOUCH_CONTAINER ||
            container.bottom + margin != touch.height
        ) return null
        val owner = generateSequence(touch.parent as? View) { it.parent as? View }.take(10)
            .filterIsInstance<FrameLayout>().firstOrNull { it.javaClass.name == FEED_EDGE } ?: return null
        if (owner.height != touch.height || owner.width != touch.width) return null
        container.getLocationOnScreen(screenPosition)
        val containerBottom = screenPosition[1] + container.height
        val strip = (0 until owner.childCount).asSequence().map(owner::getChildAt).filter {
            if (it.javaClass != View::class.java || it.isClickable || it.isFocusable ||
                it.visibility != View.VISIBLE || it.background !is LayerDrawable ||
                it.width != owner.width || it.height != margin
            ) return@filter false
            val stripParams = it.layoutParams as? FrameLayout.LayoutParams ?: return@filter false
            it.getLocationOnScreen(otherPosition)
            stripParams.gravity and Gravity.VERTICAL_GRAVITY_MASK == Gravity.BOTTOM &&
                otherPosition[1] == containerBottom && it.bottom == owner.height
        }.toList().singleOrNull() ?: return null
        return Binding(container, strip, container.height)
    }

    private fun restoreFeed(view: View) {
        val binding = feeds.remove(view) ?: return
        val margin = binding.originalMargin
        val params = view.layoutParams as? FrameLayout.LayoutParams
        if (margin != null && params?.bottomMargin == 0) {
            params.bottomMargin = margin
            view.layoutParams = params
        }
        binding.originalAlpha?.let {
            if (binding.strip.alpha == 0f) binding.strip.alpha = it
        }
    }

    private fun restoreMedia(view: View) {
        val height = mediaHeights.remove(view) ?: return
        val params = view.layoutParams as? FrameLayout.LayoutParams ?: return
        if (params.height == ViewGroup.LayoutParams.MATCH_PARENT) {
            params.height = height
            view.layoutParams = params
        }
    }

    fun clear() {
        feeds.keys.toList().forEach(::restoreFeed)
        mediaHeights.keys.toList().forEach(::restoreMedia)
    }

    private companion object {
        const val PAGER_CONTAINER = "com.dragon.read.component.shortvideo.impl.v2.SingleViewPager2Container"
        const val TOUCH_CONTAINER = "com.dragon.read.component.shortvideo.impl.view.ContainerTouchListenView"
        const val FEED_EDGE = "com.dragon.read.component.biz.impl.bookmall.widge.PageEdgeOverTouchLayout"
        const val MEDIA_SLOT = "com.dragon.read.component.shortvideo.impl.v2.view.holder.RoundFrameLayout"
    }
}
