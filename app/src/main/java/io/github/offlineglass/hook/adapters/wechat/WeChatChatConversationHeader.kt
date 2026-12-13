package io.github.offlineglass.hook.adapters.wechat

import android.app.Activity
import android.content.res.Configuration
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.RelativeLayout
import android.widget.TextView
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.hook.adapters.AdapterOwnedOverlay
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import kotlin.math.roundToInt

/** Keep the conversation toolbar's controls and let its own message viewport supply the glass. */
internal class WeChatChatConversationHeader(private val scene: View) {
    private var chrome: Chrome? = null
    private var nextProbe = 0L
    private val viewportOnScreen = IntArray(2)
    private val windowOnScreen = IntArray(2)

    fun update(settings: GlassConfig, width: Int, nativeSceneTop: Int): Int {
        val now = SystemClock.uptimeMillis()
        val bound = chrome?.takeIf(Chrome::isAttached) ?: run {
            chrome?.let { release() }
            if (now < nextProbe) return 0
            nextProbe = now + 300L
            bind()?.also { chrome = it } ?: return 0
        }
        if (!bound.update(settings, width)) return 0

        val viewportParent = scene.parent as? View ?: return 0
        val root = scene.rootView
        viewportParent.getLocationInWindow(viewportOnScreen)
        root.getLocationInWindow(windowOnScreen)
        val extension = viewportOnScreen[1] - windowOnScreen[1] + nativeSceneTop
        return extension.takeIf { it in 1..(bound.header.height * 3) } ?: 0
    }

    fun release() {
        chrome?.release()
        chrome = null
        nextProbe = 0L
    }

    private fun bind(): Chrome? {
        val ancestors = generateSequence(scene.parent as? ViewGroup) { it.parent as? ViewGroup }
            .take(12).toList()
        val chat = ancestors.firstOrNull { it.javaClass.name == CHAT_LAYOUT } ?: return null
        val owners = ancestors.dropWhile { it !== chat }.takeWhile { it.javaClass.name != EDGE_WRAPPER }
        val backId = scene.resources.getIdentifier("actionbar_up_indicator", "id", scene.context.packageName)
        if (backId == 0) return null
        for (owner in owners) {
            val header = children(owner).filterIsInstance<FrameLayout>()
                .singleOrNull { it.javaClass.name == ACTION_BAR_CONTAINER } ?: continue
            val toolbar = children(header).filterIsInstance<ViewGroup>()
                .singleOrNull { it.javaClass.name == TOOLBAR } ?: continue
            val layout = children(toolbar).filterIsInstance<RelativeLayout>().singleOrNull() ?: continue
            val branches = children(layout)
            val back = layout.findViewById<ViewGroup>(backId)?.takeIf { it.hasOnClickListeners() } ?: continue
            val backBranch = branches.singleOrNull { isInside(back, it) } ?: continue
            val title = branches.filterIsInstance<ViewGroup>().singleOrNull {
                it !== backBranch && isCentered(it) && descendants(it).any { child -> child is TextView }
            } ?: continue
            val labels = descendants(title).filterIsInstance<TextView>()
                .filter { it.isShown && !it.text.isNullOrBlank() }.toList()
            val titleSize = labels.maxOfOrNull(TextView::getTextSize) ?: continue
            val titleLabel = labels.singleOrNull { it.textSize == titleSize } ?: continue
            val end = branches.filterIsInstance<ViewGroup>().singleOrNull { isEndAligned(it) } ?: continue
            if (end === backBranch || end === title) continue
            // The launcher has multiple visible actions. Conversation chrome
            // has one native icon action alongside its back control and title.
            val menu = descendants(end).filterIsInstance<ImageView>()
                .singleOrNull { it.visibility == View.VISIBLE && it.isShown && it.hasOnClickListeners() }
                ?: continue
            return Chrome(scene, owner, header, toolbar, layout, backBranch, back, title, titleLabel, end, menu, ancestors)
        }
        return null
    }

    private class Chrome(
        private val scene: View,
        private val owner: ViewGroup,
        val header: FrameLayout,
        private val toolbar: ViewGroup,
        private val layout: RelativeLayout,
        private val backBranch: View,
        private val back: ViewGroup,
        private val title: ViewGroup,
        private val titleLabel: TextView,
        private val end: ViewGroup,
        private val menu: ImageView,
        ancestors: List<ViewGroup>,
    ) {
        // Android tests each ancestor's bounds before dispatching to the
        // native back button. Move its toolbar branch with the button.
        private val leftNative = HorizontalOffset(backBranch)
        private val titleNative = HorizontalOffset(title)
        private val rightNative = HorizontalOffset(end)
        private val rect = Rect()
        private val backBounds = Rect()
        private val titleBounds = Rect()
        private val titleWidth = TitleWidth(titleLabel)
        private val titleClip = Rect()
        private val nativeTitleClip = title.clipBounds
        private val touchPoint = FloatArray(2)
        private val touchTransform = Matrix()
        private val touchSlop = ViewConfiguration.get(header.context).scaledTouchSlop
        private var pressedGlass: WeChatConversationGlassPanel? = null
        private var touchRoot: View? = null
        private val clipStates = (ancestors + listOf(header, toolbar, layout) +
            generateSequence(back.parent as? ViewGroup) { it.parent as? ViewGroup }
                .takeWhile { it !== layout }.take(4)).distinct().map(::ClipState)
        private val surfaces = listOf(header, toolbar, layout)
        private val statusPainter = ancestors.firstOrNull { view ->
            generateSequence<Class<*>>(view.javaClass) { it.superclass }.any { it.name == NATIVE_STATUS }
        }
        private var leftGlass: WeChatConversationGlassPanel? = null
        private var rightGlass: WeChatConversationGlassPanel? = null
        private var backButton: View? = null
        private var statusGradient: GradientDrawable? = null
        private var darkGradient = false
        private var nativeOutline: ViewOutlineProvider? = null
        private val typography = WeChatActionTitleTypography(titleLabel)

        fun isAttached(): Boolean = header.parent === owner && toolbar.parent === header &&
            layout.parent === toolbar && title.parent === layout && end.parent === layout &&
            backBranch.parent === layout && isInside(back, backBranch) && back.hasOnClickListeners() &&
            isInside(titleLabel, title) && isInside(menu, end)

        fun update(settings: GlassConfig, availableWidth: Int): Boolean {
            if (!header.isShown || !toolbar.isShown || !layout.isShown || !back.isShown ||
                !title.isShown || !menu.isShown || menu.width == 0 || header.height == 0) {
                finishTouch(completeTap = false)
                leftGlass?.visibility = View.INVISIBLE
                rightGlass?.visibility = View.INVISIBLE
                backButton?.visibility = View.INVISIBLE
                WeChatStatusGradientSurface.hide(owner)
                return false
            }
            val density = header.resources.displayMetrics.density
            val side = buttonSidePx(density, header.height)
            val near = (header.width - availableWidth.coerceAtMost(header.width)) / 2
            val far = header.width - near
            val gap = (6f * density).roundToInt()
            val titleEndInset = (12f * density).roundToInt()
            if (!contentBounds(back, backBounds) || !contentBounds(title, titleBounds)) return false
            val leftShift = near - backBounds.left
            val titleStart = backBounds.right + leftShift + gap
            val rightStart = far - side
            val leftLimit = rightStart - gap
            if (leftLimit <= near) return false
            val titleSpace = (leftLimit - titleStart - titleEndInset).coerceAtLeast(0)
            val titleWidthOnScreen = minOf(titleBounds.width(), titleSpace)
            val leftEnd = (titleStart + titleWidthOnScreen + titleEndInset).coerceAtMost(leftLimit)
            val rightShift = rightStart + side / 2f - bounds(menu).exactCenterX()
            val y = (header.height - side) / 2

            if (leftGlass == null) {
                clipStates.forEach(ClipState::open)
                surfaces.forEach(WeChatChatComposerGlass::maskBackground)
                // The native toolbar outline still casts a full-width shadow
                // after its drawable stops painting. Keep the Z order and let
                // the glass controls supply their own shadows.
                nativeOutline = header.outlineProvider
                header.outlineProvider = null
                statusPainter?.let { WeChatStatusGradientSurface.setConversationStatusPaint(it, false) }
                activeOwners[owner] = Unit
                leftGlass = addGlass(settings, side / density)
                rightGlass = addGlass(settings, side / density)
                backButton = addBackButton()
                touchRoot = header.rootView.also { touchOwners[it] = WeakReference(this) }
            }
            leftNative.set(leftShift.toFloat())
            titleNative.set((titleStart - titleBounds.left).toFloat())
            rightNative.set(rightShift)
            typography.apply()
            val titleExtras = (titleBounds.width() - titleLabel.width).coerceAtLeast(0)
            // Keep the native single-line ellipsis and leave space for group badges.
            titleWidth.limit((titleSpace - titleExtras).coerceAtLeast(0), titleBounds.width() > titleSpace)
            updateTitleClip(titleWidthOnScreen)
            leftGlass?.apply {
                visibility = View.VISIBLE
                update(settings, near, y, leftEnd - near, side, 50f)
            }
            updateBackButton(near, y, leftEnd - near, side)
            rightGlass?.apply {
                visibility = View.VISIBLE
                update(settings, rightStart, y, side, side, 50f)
            }
            val dark = when (settings.themeMode) {
                GlassConfig.THEME_LIGHT -> false
                GlassConfig.THEME_DARK -> true
                else -> owner.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
            }
            val gradient = statusGradient ?: GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM, WeChatStatusGradientSurface.conversationColors(dark),
            )
                .also { statusGradient = it }
            if (darkGradient != dark) {
                darkGradient = dark
                gradient.colors = WeChatStatusGradientSurface.conversationColors(dark)
            }
            WeChatStatusGradientSurface.showConversation(owner, gradient)
            return true
        }

        private fun addGlass(settings: GlassConfig, heightDp: Float) =
            WeChatConversationGlassPanel(header.context, scene, settings, heightDp, 50f, interactive = true).also {
                header.addView(it, 0, FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT,
                ))
            }

        private fun addBackButton(): View = (object : View(header.context), AdapterOwnedOverlay {}).apply {
            // The native back view keeps its accessibility action. This
            // surface gives the entire visible capsule one touch target.
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            isSoundEffectsEnabled = false
            setOnClickListener {
                if (isAttached() && back.isShown && back.isEnabled && back.isClickable) back.performClick()
            }
            isFocusable = false
            header.addView(this, FrameLayout.LayoutParams(0, 0, Gravity.TOP or Gravity.LEFT))
        }

        private fun updateBackButton(left: Int, top: Int, width: Int, height: Int) {
            val button = backButton ?: return
            val params = button.layoutParams as FrameLayout.LayoutParams
            if (params.leftMargin != left || params.topMargin != top || params.width != width || params.height != height) {
                params.leftMargin = left
                params.topMargin = top
                params.width = width
                params.height = height
                button.layoutParams = params
            }
            button.visibility = if (back.isEnabled && back.isClickable) View.VISIBLE else View.INVISIBLE
        }

        fun observeTouch(root: View, event: MotionEvent) {
            when (event.actionMasked) {
                MotionEvent.ACTION_UP -> { finishTouch(completeTap = true); return }
                MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> { finishTouch(completeTap = false); return }
                MotionEvent.ACTION_MOVE -> if (pressedGlass == null) return
                MotionEvent.ACTION_DOWN -> finishTouch(completeTap = false)
                else -> return
            }
            if (!header.isShown || !header.hasWindowFocus()) return
            touchTransform.reset()
            root.transformMatrixToGlobal(touchTransform)
            header.transformMatrixToLocal(touchTransform)
            touchPoint[0] = event.x
            touchPoint[1] = event.y
            touchTransform.mapPoints(touchPoint)
            val x = touchPoint[0]
            val y = touchPoint[1]
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                pressedGlass = leftGlass?.takeIf { it.contains(x, y) } ?: rightGlass?.takeIf { it.contains(x, y) }
                pressedGlass?.press(x, y)
            } else if (pressedGlass?.contains(x, y, touchSlop) != true) {
                finishTouch(completeTap = false)
            }
        }

        private fun finishTouch(completeTap: Boolean) {
            pressedGlass?.releasePress(completeTap)
            pressedGlass = null
        }

        private fun bounds(view: View): Rect {
            rect.set(0, 0, view.width, view.height)
            header.offsetDescendantRectToMyCoords(view, rect)
            return rect
        }

        private fun contentBounds(group: ViewGroup, out: Rect): Boolean {
            out.setEmpty()
            for (i in 0 until group.childCount) {
                val child = group.getChildAt(i)
                if (child.visibility == View.VISIBLE && child.width > 0 && child.height > 0) out.union(bounds(child))
            }
            return !out.isEmpty
        }

        private fun updateTitleClip(width: Int) {
            if (width == titleBounds.width()) {
                if (title.clipBounds == titleClip) title.clipBounds = nativeTitleClip
                return
            }
            // Cover the frame before the native title finishes remeasuring.
            val left = titleBounds.left - bounds(title).left
            titleClip.set(left, 0, left + width, title.height)
            nativeTitleClip?.let { if (!titleClip.intersect(it)) titleClip.setEmpty() }
            if (title.clipBounds != titleClip) title.clipBounds = titleClip
        }

        fun release() {
            WeChatStatusGradientSurface.hide(owner)
            if (leftGlass == null) return
            finishTouch(completeTap = false)
            touchRoot?.let { if (touchOwners[it]?.get() === this) touchOwners.remove(it) }
            touchRoot = null
            activeOwners.remove(owner)
            statusPainter?.let { WeChatStatusGradientSurface.setConversationStatusPaint(it, true) }
            leftNative.restore()
            titleNative.restore()
            rightNative.restore()
            typography.restore()
            titleWidth.restore()
            if (title.clipBounds == titleClip) title.clipBounds = nativeTitleClip
            leftGlass?.let(header::removeView)
            rightGlass?.let(header::removeView)
            backButton?.let(header::removeView)
            leftGlass = null
            rightGlass = null
            backButton = null
            surfaces.forEach(WeChatChatComposerGlass::restoreBackground)
            if (header.outlineProvider == null) header.outlineProvider = nativeOutline
            clipStates.asReversed().forEach(ClipState::restore)
        }
    }

    private class TitleWidth(private val label: TextView) {
        private var nativeMaxWidth = label.maxWidth
        private var nativeMaxEms = label.maxEms
        private var applied: Int? = null

        fun limit(width: Int, overflowing: Boolean) {
            val current = label.maxWidth
            if (current != applied) {
                nativeMaxWidth = current
                nativeMaxEms = label.maxEms
                applied = null
                if (!overflowing) return
            }
            val next = if (nativeMaxWidth >= 0) minOf(nativeMaxWidth, width) else width
            if (current == next) return
            label.maxWidth = next
            applied = next
        }

        fun restore() {
            if (label.maxWidth != applied) return
            if (nativeMaxEms >= 0) label.maxEms = nativeMaxEms else label.maxWidth = nativeMaxWidth
            applied = null
        }
    }

    private class HorizontalOffset(private val view: View) {
        private var original = view.translationX
        private var applied = original

        fun set(offset: Float) {
            if (view.translationX != applied) original = view.translationX
            applied = offset
            if (view.translationX != applied) view.translationX = applied
        }

        fun restore() {
            if (view.translationX == applied) view.translationX = original
        }
    }

    private class ClipState(private val group: ViewGroup) {
        private var children = group.clipChildren
        private var padding = group.clipToPadding

        fun open() {
            children = group.clipChildren
            padding = group.clipToPadding
            group.clipChildren = false
            group.clipToPadding = false
        }

        fun restore() {
            if (!group.clipChildren) group.clipChildren = children
            if (!group.clipToPadding) group.clipToPadding = padding
        }
    }

    companion object {
        private const val CHAT_LAYOUT = "com.tencent.mm.pluginsdk.ui.chat.ChattingUILayout"
        private const val ACTION_BAR_CONTAINER = "androidx.appcompat.widget.ActionBarContainer"
        private const val TOOLBAR = "androidx.appcompat.widget.Toolbar"
        private const val EDGE_WRAPPER = "com.tencent.mm.ui.widget.EdgeToEdgeWrapperLayout"
        private const val NATIVE_STATUS = "com.tencent.mm.ui.statusbar.DrawStatusBarFrameLayout"
        private val activeOwners = WeakHashMap<ViewGroup, Unit>()
        private val touchOwners = WeakHashMap<View, WeakReference<Chrome>>()

        fun buttonSidePx(density: Float, availableHeight: Int): Int =
            (44f * density).roundToInt().coerceAtMost(availableHeight)

        fun installTouchObserver() {
            XposedBridge.hookAllMethods(Activity::class.java, "dispatchTouchEvent", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (touchOwners.isEmpty()) return
                    val root = (param.thisObject as? Activity)?.window?.peekDecorView() ?: return
                    val owner = touchOwners[root]?.get() ?: return
                    val event = param.args[0] as? MotionEvent ?: return
                    owner.observeTouch(root, event)
                }
            })
        }

        fun managesOverlay(root: ViewGroup): Boolean = activeOwners.containsKey(root)

        private fun children(group: ViewGroup) = (0 until group.childCount).map(group::getChildAt)

        private fun descendants(group: ViewGroup): Sequence<View> = sequence {
            val pending = ArrayDeque<View>()
            pending.addAll(children(group))
            repeat(64) {
                val view = pending.removeFirstOrNull() ?: return@sequence
                yield(view)
                if (view is ViewGroup && view.visibility == View.VISIBLE) pending.addAll(children(view))
            }
        }

        private fun isInside(view: View, parent: View): Boolean {
            var current = view
            repeat(12) {
                if (current === parent) return true
                current = current.parent as? View ?: return false
            }
            return false
        }

        private fun isCentered(view: View): Boolean {
            val lp = view.layoutParams as? RelativeLayout.LayoutParams ?: return false
            return lp.getRule(RelativeLayout.CENTER_IN_PARENT) != 0 ||
                lp.getRule(RelativeLayout.CENTER_HORIZONTAL) != 0
        }

        private fun isEndAligned(view: View): Boolean {
            val lp = view.layoutParams as? RelativeLayout.LayoutParams ?: return false
            return lp.getRule(RelativeLayout.ALIGN_PARENT_RIGHT) != 0 ||
                lp.getRule(RelativeLayout.ALIGN_PARENT_END) != 0
        }
    }
}
