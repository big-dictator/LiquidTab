package io.github.offlineglass.hook.adapters.systemui

import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import kotlin.math.roundToInt

/** Optical insets within Xiaomi's native title and output button. */
internal class SystemUiMediaHeaderEdges private constructor(
    val root: ViewGroup,
    private val title: TextView,
    private val artist: View,
    private val button: ViewGroup,
    val icon: ImageView,
    private val album: View,
    private val actions: List<ImageButton>,
    private val surface: View,
    private val seek: View,
    private val elapsed: TextView,
    private val duration: TextView,
) {
    val footerVisible get() = seek.visibility == View.VISIBLE
    private val ink = Rect()
    private val outputInk = MediaIconBounds(icon)
    private val actionInk = actions.map(::MediaIconBounds)
    private var footerInset: Int? = null
    private var queued = false
    private val alignNextFrame = Runnable {
        queued = false
        alignActions()
    }
    private val onLayout = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
        alignFooter()
        alignTitle()
        alignButton()
        alignActions()
    }

    fun alignTitle() {
        val line = title.layout ?: return
        if (line.lineCount == 0) return
        val text = line.text
        val end = if (line.getEllipsisCount(0) > 0) line.getEllipsisStart(0) else line.getLineVisibleEnd(0)
        ink.setEmpty()
        if (end > 0) title.paint.getTextBounds(text, 0, end, ink)
        // The line box includes space above the actual glyphs. Keep the
        // original title/artist spacing and all native baselines within it.
        val inset = footerInset ?: return
        val glyphTop = if (ink.isEmpty) 0 else title.baseline + ink.top
        title.translationY = (surface.top + inset - title.top - glyphTop).toFloat()
        artist.translationY = title.translationY
    }

    fun alignButton() {
        val rect = outputInk.read()
        if (rect == null) {
            button.translationX = 0f
            button.translationY = 0f
            return
        }
        if (surface.width == 0 || surface.height == 0) return
        val rtl = root.layoutDirection == View.LAYOUT_DIRECTION_RTL
        val inset = footerInset ?: return
        val end = if (rtl) surface.left + inset - rect.left else surface.right - inset - rect.right
        button.translationX = (end - button.left - icon.left).roundToInt().toFloat()
        button.translationY = (surface.top + inset - button.top - icon.top - rect.top).roundToInt().toFloat()
    }

    fun restoreWrapHeight() {
        val params = surface.layoutParams
        if (footerVisible && params.height != 0) {
            params.height = 0
            surface.layoutParams = params
        }
    }

    private fun alignFooter() {
        if (!footerVisible || seek.height == 0 || elapsed.width == 0 || duration.width == 0) return
        var sideSpace = 0f
        var inkBottom = seek.bottom - seek.paddingBottom
        for (label in arrayOf(elapsed, duration)) {
            // Use a stable digit for the current time format so ticking seconds
            // cannot resize the card. The ROM centers each time in its side slot.
            val sample = when (label.text.length) {
                4 -> "0:00"
                7 -> "0:00:00"
                8 -> "00:00:00"
                else -> "00:00"
            }
            label.paint.getTextBounds(sample, 0, sample.length, ink)
            val origin = label.left + (label.width - label.paint.measureText(sample)) / 2f
            sideSpace += if (label === elapsed) origin + ink.left - surface.left else surface.right - origin - ink.right
            inkBottom = maxOf(inkBottom, label.top + label.baseline + ink.bottom)
        }
        val inset = (sideSpace / 2).roundToInt().coerceAtLeast(0)
        footerInset = inset
        val outer = if (root.layoutDirection == View.LAYOUT_DIRECTION_RTL) actions.first() else actions.last()
        // Reserve space in both native chains so text, button hit boxes and artwork agree.
        for (view in listOf(button, outer)) {
            val lp = view.layoutParams as ViewGroup.MarginLayoutParams
            if (lp.marginEnd != inset) {
                lp.marginEnd = inset
                view.layoutParams = lp
            }
        }
        val margin = (inset - (seek.bottom - inkBottom)).coerceAtLeast(0)
        val params = seek.layoutParams as ViewGroup.MarginLayoutParams
        if (params.bottomMargin != margin) {
            params.bottomMargin = margin
            seek.layoutParams = params
        }
    }

    fun alignActions() {
        var lowest = Int.MIN_VALUE
        var totalWidth = 0f
        var count = 0
        for (measure in actionInk) {
            measure.view.translationX = 0f
            val box = measure.read() ?: continue
            lowest = maxOf(lowest, measure.view.top + box.bottom.roundToInt())
            totalWidth += box.width()
            count++
        }
        if (count == 0) {
            actions.forEach { it.scrollTo(0, 0) }
            return
        }
        // Xiaomi's five action slots form a physical left-to-right chain in both locales.
        val first = actionInk.first { it.visible }.view
        val last = actionInk.last { it.visible }.view
        val rtl = root.layoutDirection == View.LAYOUT_DIRECTION_RTL
        val outer = if (rtl) actions.first() else actions.last()
        val trailing = if (rtl) first else last
        // Some players omit the outer action. Exchange its empty slot with the
        // last available action, including its click and accessibility target.
        if (trailing !== outer && outer.drawable == null && !outer.isEnabled) {
            trailing.translationX = (if (rtl) outer.left - trailing.left else outer.right - trailing.right).toFloat()
            outer.translationX = (if (rtl) trailing.right - outer.right else trailing.left - outer.left).toFloat()
        }
        val spacing = if (count > 1) (last.x + last.width - first.x - totalWidth) / (count - 1) else 0f
        var nextLeft = first.x
        for (measure in actionInk) {
            val view = measure.view
            if (!measure.visible) {
                view.scrollTo(0, 0)
                continue
            }
            val box = measure.box
            val dx = if (count == 1 && !rtl) view.width - box.right else nextLeft - view.x - box.left
            val dy = (album.bottom - lowest).toFloat()
            // Scroll the artwork within its native touch and accessibility bounds.
            val moveX = dx.coerceIn(-box.left, view.width - box.right)
            val moveY = dy.coerceIn(-box.top, view.height - box.bottom)
            view.scrollTo(-moveX.roundToInt(), -moveY.roundToInt())
            nextLeft += box.width() + spacing
        }
    }

    fun detach() {
        root.removeOnLayoutChangeListener(onLayout)
        root.removeCallbacks(alignNextFrame)
        queued = false
        for (action in actions) {
            owners.remove(action)
            action.scrollTo(0, 0)
            action.translationX = 0f
        }
        title.translationY = 0f
        artist.translationY = 0f
        button.translationX = 0f
        button.translationY = 0f
    }

    companion object {
        private val owners = WeakHashMap<ImageButton, WeakReference<SystemUiMediaHeaderEdges>>()

        fun drawableChanged(action: ImageButton) {
            val owner = owners[action]?.get() ?: return
            if (owner.queued) return
            owner.queued = true
            owner.root.postOnAnimation(owner.alignNextFrame)
        }

        fun attach(root: ViewGroup): SystemUiMediaHeaderEdges? {
            fun view(name: String): View? = root.findViewById(root.resources.getIdentifier(name, "id", root.context.packageName))
            val title = view("header_title") as? TextView ?: return null
            val artist = view("header_artist") ?: return null
            val button = view("media_seamless") as? ViewGroup ?: return null
            val icon = view("media_seamless_image") as? ImageView ?: return null
            if (title.parent !== root || artist.parent !== root || button.parent !== root || icon.parent !== button) return null
            val album = view("album_art") ?: return null
            val actions = (0..4).map { view("action$it") as? ImageButton ?: return null }
            val surface = view("media_bg") ?: return null
            val seek = view("media_progress_bar") ?: return null
            val elapsed = view("media_elapsed_time") as? TextView ?: return null
            val duration = view("media_total_time") as? TextView ?: return null
            if (listOf(album, surface, seek, elapsed, duration).any { it.parent !== root } || actions.any { it.parent !== root }) return null
            return SystemUiMediaHeaderEdges(root, title, artist, button, icon, album, actions, surface, seek, elapsed, duration).also {
                val owner = WeakReference(it)
                for (action in actions) owners[action] = owner
                root.addOnLayoutChangeListener(it.onLayout)
            }
        }
    }
}
