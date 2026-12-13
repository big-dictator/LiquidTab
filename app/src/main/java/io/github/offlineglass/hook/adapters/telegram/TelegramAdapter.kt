package io.github.offlineglass.hook.adapters.telegram

import android.content.Context
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import io.github.offlineglass.hook.GlassHostLayout
import io.github.offlineglass.hook.NavigationCandidate
import io.github.offlineglass.hook.adapters.TargetAdapter
import io.github.offlineglass.targets.TargetSpec
import java.lang.reflect.Method

internal object TelegramAdapter : TargetAdapter {
    override val key = "telegram"
    override val ownsNavigationFinding = true
    override val recheckNavigationBindingOnLayout = true
    override val managesNavigationSourceAppearance = true
    override val ownsNavigationDrawing = true
    // Keep the native composition in the lens. The default row-wide SRC_IN
    // filter would replace the avatar and the counter with the accent color.
    override val drawsNavigationInOptics = true
    override val usesNavigationOpticalMix = true
    override val foregroundNavigationOverSelection = true
    override val foregroundUsesRenderedSelectionOutline = true
    override val foregroundRequiresSubmittedIndicatorArtwork = true
    override val foregroundMaskInsetDp = 0f
    override val ownsNavigationTap = true
    override val skipNavigationSnapshot = true
    override val nativeSelectionReliable = true
    override val usesContentDarkMode = true
    override val keepsBackdropDuringTapTransition = true

    override fun createNavigationState(context: Context, host: GlassHostLayout) =
        TelegramNavigationState(host)

    override fun findNavigation(root: View, spec: TargetSpec): NavigationCandidate? {
        val content = root.findViewById<ViewGroup>(android.R.id.content) ?: return null
        val pending = ArrayDeque<ViewGroup>()
        pending.add(content)
        var remaining = 384
        var result: TelegramTabs? = null
        while (pending.isNotEmpty()) {
            val group = pending.removeFirst()
            if (group is FrameLayout && group.childCount == 1 && group.getChildAt(0) is LinearLayout) {
                val tabs = TelegramTabs.resolve(group)
                if (tabs != null) {
                    if (result != null) return failure("multiple main navigation containers")
                    result = tabs
                    continue
                }
            }
            for (index in 0 until group.childCount) {
                if (--remaining < 0) return failure("navigation search budget reached")
                val child = group.getChildAt(index) as? ViewGroup ?: continue
                if (child !is GlassHostLayout && child.visibility == View.VISIBLE &&
                    child.width >= content.width * .65f) pending.add(child)
            }
        }
        return result?.let { NavigationCandidate(it.shell, it.tabs.size, 1000) }
    }

    override fun acceptsNavigationSource(navigation: ViewGroup) = TelegramTabs.resolve(navigation) != null
    override fun estimateSlotCount(group: ViewGroup, spec: TargetSpec) = TelegramTabs.resolve(group)?.tabs?.size

    private var lastWarning = -30_000L
    internal fun failure(reason: String): Nothing? {
        val now = SystemClock.uptimeMillis()
        if (now - lastWarning >= 30_000L) {
            lastWarning = now
            Log.w("LiquidTabTelegram", reason)
        }
        return null
    }
}

internal class TelegramTab(val cell: FrameLayout, val label: TextView, val icon: View) {
    // A profile image replaces the first (animation) child, regardless of
    // which entries are enabled and where the profile ends up on screen.
    val animation = cell.getChildAt(0)
    val isAvatar = icon !== animation

    fun artworkCurrent(): Boolean = cell.getChildAt(0) === animation &&
        cell.getChildAt(1) === label && icon.visibility == View.VISIBLE &&
        if (isAvatar) animation.visibility != View.VISIBLE && cell.getChildAt(2) === icon
        else true
}

/** The main pager, bottom fade and clickable wrapper belong to one fragment.
 * The wrapper stays measurable while its single native row is visually suppressed. */
internal class TelegramTabs private constructor(
    val shell: FrameLayout,
    val row: LinearLayout,
    val tabs: List<TelegramTab>,
    private val stage: FrameLayout,
    private val pager: FrameLayout,
    private val position: Method,
    val skipSelector: Method,
    val fade: View?,
) {
    private val childCount = row.childCount
    private val stageCount = stage.childCount
    private val point = IntArray(2)

    fun current(source: ViewGroup?): Boolean {
        if (source !== shell || !shell.isAttachedToWindow || shell.parent !== stage ||
            stage.childCount != stageCount || pager.parent !== stage || shell.childCount != 1 ||
            shell.getChildAt(0) !== row || row.childCount != childCount ||
            (fade != null && fade.parent !== stage)) return false
        var visual = 0
        for (i in 0 until childCount) {
            val child = row.getChildAt(i)
            if (child.visibility != View.VISIBLE) continue
            val tab = tabs.getOrNull(visual++) ?: return false
            if (child !== tab.cell || !tab.artworkCurrent() ||
                !child.hasOnClickListeners() || child.width <= 0 || child.height <= 0) return false
        }
        return visual == tabs.size
    }

    fun visible(): Boolean {
        if (!shell.isShown || !pager.isShown || row.visibility == View.GONE || row.alpha <= .01f ||
            shell.alpha <= .01f || stage.alpha <= .01f || pager.alpha <= .01f) return false
        shell.getLocationInWindow(point)
        return point[1] < shell.rootView.height && point[1] + shell.height > shell.rootView.height / 2 &&
            point[0] < shell.rootView.width / 2 && point[0] + shell.width > shell.rootView.width / 2
    }

    fun selected(): Int? = runCatching { position.invoke(pager) as Int }.getOrNull()
        ?.takeIf { it in tabs.indices }

    companion object {
        private fun View.atBottom(): Boolean {
            val params = layoutParams as? FrameLayout.LayoutParams ?: return false
            return params.width == ViewGroup.LayoutParams.MATCH_PARENT &&
                params.gravity and Gravity.VERTICAL_GRAVITY_MASK == Gravity.BOTTOM
        }

        fun resolve(source: ViewGroup): TelegramTabs? {
            val shell = source as? FrameLayout ?: return null
            if (shell.childCount != 1 || !shell.isShown || !shell.atBottom() ||
                !shell.hasOnClickListeners() || shell.width <= 0 || shell.height <= 0) return null
            val row = shell.getChildAt(0) as? LinearLayout ?: return null
            if (row.orientation != LinearLayout.HORIZONTAL || row.childCount !in 4..6 ||
                row.width <= 0 || row.height <= 0 || row.visibility == View.GONE) return null
            val stage = shell.parent as? FrameLayout ?: return null
            if (stage.height <= 0 || shell.top < stage.height / 2 || shell.width < stage.width * .85f) return null

            // Telegram keeps alternate entries GONE. Child indices are not page indices.
            val tabs = ArrayList<TelegramTab>(4)
            val cellType = row.getChildAt(0).javaClass
            for (i in 0 until row.childCount) {
                val cell = row.getChildAt(i) as? FrameLayout ?: return null
                if (cell.javaClass != cellType || !cell.hasOnClickListeners()) return null
                if (cell.visibility != View.VISIBLE) continue
                if (cell.width <= 0 || cell.height <= 0 || cell.childCount !in 2..3) return null
                val image = cell.getChildAt(0) as? ImageView ?: return null
                val label = cell.getChildAt(1) as? TextView ?: return null
                if (label.text.isNullOrBlank()) return null
                // The profile uses a separate avatar in place of its animation view.
                val icon = if (image.visibility == View.VISIBLE) image
                    else cell.getChildAt(2)?.takeIf { it.visibility == View.VISIBLE } ?: return null
                tabs.add(TelegramTab(cell, label, icon))
            }
            if (tabs.size != 4) return null
            val skip = runCatching { cellType.getMethod("setSkipDrawSelector", Boolean::class.javaPrimitiveType) }
                .getOrNull()?.takeIf { it.returnType == Void.TYPE }
                ?: return TelegramAdapter.failure("native tab selector control unavailable")
            var pager: FrameLayout? = null
            var position: Method? = null
            for (i in 0 until stage.childCount) {
                val candidate = stage.getChildAt(i) as? FrameLayout ?: continue
                if (candidate === shell || candidate.width < stage.width * .8f ||
                    candidate.height < stage.height * .55f) continue
                val type = candidate.javaClass
                val getter = runCatching {
                    if (type.getMethod("getCurrentView").returnType != View::class.java ||
                        type.getMethod("getPositionAnimated").returnType != Float::class.javaPrimitiveType) null
                    else type.getMethod("getCurrentPosition")
                }.getOrNull()?.takeIf { it.returnType == Int::class.javaPrimitiveType } ?: continue
                if (pager != null) return TelegramAdapter.failure("ambiguous main pager")
                pager = candidate
                position = getter
            }
            if (pager == null || position == null) return TelegramAdapter.failure("missing sibling pager contract")
            val fade = stage.getChildAt(stage.indexOfChild(shell) - 1)?.takeIf {
                it !is ViewGroup && !it.isClickable && it.atBottom() && it.background != null
            }
            return TelegramTabs(shell, row, tabs, stage, pager, position, skip, fade)
                .takeIf { it.selected() != null }
        }
    }
}
