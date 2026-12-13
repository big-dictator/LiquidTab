package io.github.offlineglass.hook.adapters.douyin

import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.hook.GlassHostLayout
import io.github.offlineglass.hook.adapters.AppNavigationState
import io.github.offlineglass.hook.adapters.TargetAdapter
import io.github.offlineglass.rendering.GlassButtonPressFeedback
import kotlin.math.roundToInt

/** Glass surfaces behind the existing IM toolbar controls. */
internal class DouyinChatHeader private constructor(
    private val viewport: ViewGroup,
    private val owner: LinearLayout,
    private val header: LinearLayout,
    private val toolbar: LinearLayout,
    private val back: View,
    private val profile: ViewGroup,
    private val list: ViewGroup,
    private val sceneColor: Int?,
    private val light: Boolean,
) {
    private class HeaderLayer(context: Context) : FrameLayout(context)

    private val headerLayer = HeaderLayer(header.context).apply {
        clipChildren = false
        clipToPadding = false
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    }
    private var leftPanel: GlassHostLayout? = null
    private var rightPanel: GlassHostLayout? = null
    private val pressFeedback = ArrayList<GlassButtonPressFeedback>(2)
    private val profileBounds = Rect()
    private val actionBounds = Rect()
    private val leafBounds = Rect()
    private val titleClip = Rect()
    private val nativeTitleClip = profile.clipBounds
    private var appliedTitleClip: Rect? = null
    private class Offset(private val view: View) {
        private var native = view.translationX
        private var applied = native
        fun nativeTranslation(): Float {
            if (view.translationX != applied) native = view.translationX
            return native
        }
        fun set(amount: Int) {
            nativeTranslation()
            applied = native + amount
            if (view.translationX != applied) view.translationX = applied
        }
        fun restore() { if (view.translationX == applied) view.translationX = native }
    }
    private class ActionSlot(val owner: View, val controls: List<View>, val offset: Offset) {
        var visible = false

        fun updateVisibility(toolbar: ViewGroup) {
            visible = owner.parent === toolbar && owner.isShown && owner.alpha > .01f &&
                owner.width > 0 && owner.height > 0 &&
                controls.any { it.isShown && it.alpha > .01f && it.width > 0 && it.height > 0 }
        }
    }
    private val leftOffsets = listOf(Offset(back), Offset(profile))
    private var actionSlots = emptyList<ActionSlot>()
    private var nativeLayout = viewport.layoutParams as LinearLayout.LayoutParams
    private var appliedLayout: LinearLayout.LayoutParams? = null
    private var nativeTop = viewport.top
    private var originalPadding = list.paddingTop
    private var appliedPadding = originalPadding
    private val nativeZ = header.translationZ
    private var appliedZ = nativeZ
    private data class Clip(val children: Boolean, val padding: Boolean, val outline: Boolean)
    private val clips = LinkedHashMap<ViewGroup, Clip>()
    private class TransparentSurface(val original: Drawable) : Drawable() {
        override fun draw(canvas: Canvas) = Unit
        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(colorFilter: ColorFilter?) = Unit
        @Deprecated("Deprecated in Java")
        override fun getOpacity() = PixelFormat.TRANSPARENT
        override fun getMinimumWidth() = original.minimumWidth
        override fun getMinimumHeight() = original.minimumHeight
        override fun getPadding(padding: Rect) = original.getPadding(padding)
    }
    private val surfaces = LinkedHashMap<View, TransparentSurface>()
    private val sources = listOf(list)

    fun isValid(): Boolean = owner.isAttachedToWindow && viewport.parent === owner && header.parent === owner &&
        toolbar.parent === header && back.parent === toolbar && profile.parent === toolbar

    fun isReady() = (leftPanel?.width ?: 0) > 0 && (actionBounds.isEmpty || (rightPanel?.width ?: 0) > 0) &&
        headerLayer.top == 0 && headerLayer.height == header.height && viewport.top == 0

    fun update(config: GlassConfig, geometryChanged: Boolean) {
        if (!header.isShown || toolbar.width <= 0 || toolbar.height <= 0) return
        val density = toolbar.resources.displayMetrics.density
        val inset = (12f * density).roundToInt()
        val padding = (7f * density).roundToInt()
        if (geometryChanged || leftPanel == null) rebindActions()
        updateActionBounds(inset)
        val leftLimit = (if (actionBounds.isEmpty) toolbar.width - inset else actionBounds.left) - padding
        if (leftLimit <= back.right + inset) return

        if (geometryChanged || profileBounds.isEmpty) {
            profileBounds.setEmpty()
            for (child in descendants(profile)) {
                if (child !is ImageView && (child !is TextView || child.text.isNullOrBlank())) continue
                leafBounds.set(0, 0, child.width, child.height)
                profile.offsetDescendantRectToMyCoords(child, leafBounds)
                profileBounds.union(leafBounds)
            }
        }
        if (profileBounds.isEmpty) return
        val leftEnd = (profile.left + inset + profileBounds.right + padding).coerceIn(back.right + inset, leftLimit)

        if (leftPanel == null) mount(config)
        leftOffsets.forEach { it.set(inset) }
        titleClip.set(0, 0, (leftLimit - profile.left - inset - padding).coerceIn(0, profile.width), profile.height)
        if (profile.clipBounds != titleClip) {
            profile.clipBounds = titleClip
            appliedTitleClip = Rect(titleClip)
        }
        for (i in 0 until header.childCount) {
            val child = header.getChildAt(i)
            // Native status spacer and hairline are inert full-width leaf views.
            if (child.javaClass == View::class.java && !child.isClickable && child.width == header.width &&
                (child.bottom <= toolbar.top || (child.top >= toolbar.bottom && child.height <= density))) {
                mask(child)
            }
        }
        mask(header)
        mask(toolbar)
        extendViewport()

        val overlay = headerLayer.layoutParams as LinearLayout.LayoutParams
        if (overlay.width != ViewGroup.LayoutParams.MATCH_PARENT || overlay.height != header.height ||
            overlay.topMargin != -header.height) {
            overlay.width = ViewGroup.LayoutParams.MATCH_PARENT
            overlay.height = header.height
            overlay.topMargin = -header.height
            headerLayer.layoutParams = overlay
        }
        place(checkNotNull(leftPanel), inset, toolbar.top, leftEnd - inset, toolbar.height)
        val right = checkNotNull(rightPanel)
        if (actionBounds.isEmpty) {
            if (right.visibility == View.VISIBLE) pressFeedback.getOrNull(1)?.reset()
            right.visibility = View.GONE
        } else {
            val x = (toolbar.x - headerLayer.x).roundToInt() + actionBounds.left
            val y = (toolbar.y - headerLayer.y).roundToInt() + actionBounds.top
            place(right, x, y, actionBounds.width(), actionBounds.height())
            right.visibility = View.VISIBLE
        }
    }

    private fun rebindActions() {
        val previous = actionSlots
        actionSlots = children(toolbar).drop(toolbar.indexOfChild(profile) + 1).mapNotNull { slot ->
            // The native title has separate function and trailing slots. Either can
            // contain an image, a text action or a clickable container.
            if (slot.left < profile.right || slot.right > toolbar.width) return@mapNotNull null
            val controls = descendants(slot).filter { it.isClickable }
            if (controls.isEmpty()) return@mapNotNull null
            ActionSlot(slot, controls, previous.firstOrNull { it.owner === slot }?.offset ?: Offset(slot))
        }
        for (old in previous) if (actionSlots.none { it.owner === old.owner }) old.offset.restore()
    }

    private fun updateActionBounds(inset: Int) {
        actionBounds.setEmpty()
        for (slot in actionSlots) {
            slot.updateVisibility(toolbar)
            if (!slot.visible) {
                slot.offset.restore()
                continue
            }
            val view = slot.owner
            val shift = slot.offset.nativeTranslation().roundToInt() - toolbar.scrollX
            actionBounds.union(view.left + shift, view.top - toolbar.scrollY,
                view.right + shift, view.bottom - toolbar.scrollY)
        }
        if (actionBounds.isEmpty) return
        val shift = minOf(0, toolbar.width - inset - actionBounds.right)
        for (slot in actionSlots) if (slot.visible) slot.offset.set(shift)
        actionBounds.offset(shift, 0)
    }

    private fun mount(config: GlassConfig) {
        var parent: ViewGroup? = header
        repeat(4) {
            val group = parent ?: return@repeat
            clips[group] = Clip(group.clipChildren, group.clipToPadding, group.clipToOutline)
            group.clipChildren = false
            group.clipToPadding = false
            if (group === header) group.clipToOutline = false
            parent = group.parent as? ViewGroup
        }
        headerLayer.translationZ = -1f
        // The negative margin places this last child over the native header and
        // cancels its measured height in the parent's vertical layout.
        header.addView(headerLayer, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, header.height)
            .apply { topMargin = -header.height })
        leftPanel = createPanel(config, trailing = false)
        rightPanel = createPanel(config, trailing = true)
    }

    private fun createPanel(config: GlassConfig, trailing: Boolean): GlassHostLayout {
        var feedback: GlassButtonPressFeedback? = null
        val state = object : AppNavigationState {
            override val backdropSceneViewsAreDescendants = true
            override val allowsSoftwareBackdropCapture = false
            override fun resolveBackdropScene(host: View): View = viewport
            override fun backdropSceneViews(content: ViewGroup, hostIndex: Int) = sources
            override fun backdropSceneBaseColor(scene: View, fallback: Int) = sceneColor ?: (fallback or (0xff shl 24))
            override fun forceDarkMode(selectedIndex: Int) = !light
            override fun allowsHostTouch() = false
            override fun drawsNavigationContent() = false
            override fun suppressRedrawnSource() = false
            override fun hostPageAllowsNavigation(host: GlassHostLayout, root: View?) =
                header.isShown && (!trailing || !actionBounds.isEmpty)
            override fun pauseBackdropWork(host: View) = !header.isShown || (trailing && actionBounds.isEmpty)
            override fun drawPanelEdgeGlow(canvas: Canvas, path: Path, density: Float) {
                feedback?.drawLight(canvas, path)
            }
        }
        val adapter = object : TargetAdapter {
            override val key = "douyin-im-header"
            override val ownsNavigationDrawing = true
            override val ownsHostLayout = true
            override val contentAncestorMaxDepth = 0
            override val skipNavigationSnapshot = true
            override val keepNavigationSourceVisible = true
            override val preserveNativeSourceMetrics = true
            override val managesNativeTabVisibility = true
            override val skipBackdropStableDelay = true
            override val panelHighlightFollowsAllThemes = true
            override fun normalizeConfig(config: GlassConfig) = config.copy(detachedPublish = false, hiddenMask = 0)
            override fun createNavigationState(context: android.content.Context) = state
        }
        return GlassHostLayout(header.context, config, 1, nativeSelectionReliable = false,
            navigationSource = toolbar, sliderEnabled = false, adapterOverride = adapter,
            managesWindowNavigationInsets = false).apply {
            isClickable = false
            isFocusable = false
            feedback = GlassButtonPressFeedback(this).also { pressFeedback.add(it) }
            headerLayer.addView(this, FrameLayout.LayoutParams(1, 1, Gravity.TOP or Gravity.LEFT))
        }
    }

    private fun place(panel: GlassHostLayout, x: Int, y: Int, w: Int, h: Int) {
        val params = panel.layoutParams as FrameLayout.LayoutParams
        params.width = w
        params.height = h
        params.leftMargin = x
        params.topMargin = y
        if (panel.measuredWidth != w || panel.measuredHeight != h) {
            panel.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        }
        if (panel.left != x || panel.top != y || panel.width != w || panel.height != h) {
            panel.layout(x, y, x + w, y + h)
        }
    }

    private fun extendViewport() {
        val params = viewport.layoutParams as? LinearLayout.LayoutParams ?: return
        if (params !== appliedLayout) {
            nativeLayout = params
            nativeTop = viewport.top
        }
        if (nativeTop <= 0 || nativeTop > header.height * 2) return
        val height = owner.height - owner.paddingBottom - nativeLayout.bottomMargin
        val margin = nativeLayout.topMargin - nativeTop
        if (height <= nativeTop) return
        if (params !== appliedLayout || params.height != height || params.topMargin != margin) {
            val next = LinearLayout.LayoutParams(nativeLayout).apply {
                this.height = height
                topMargin = margin
                weight = 0f
            }
            appliedLayout = next
            viewport.layoutParams = next
        }
        if (list.paddingTop != appliedPadding) originalPadding = list.paddingTop
        appliedPadding = originalPadding + nativeTop
        if (list.paddingTop != appliedPadding) setTopPadding(appliedPadding)
        appliedZ = maxOf(nativeZ, viewport.z + 1f - header.elevation)
        if (header.translationZ != appliedZ) header.translationZ = appliedZ
    }

    private fun mask(view: View) {
        val original = view.background ?: return
        if (original === surfaces[view]) return
        val transparent = TransparentSurface(original)
        surfaces[view] = transparent
        replaceBackground(view, transparent)
    }

    private fun replaceBackground(view: View, background: Drawable) {
        val start = view.paddingStart
        val top = view.paddingTop
        val end = view.paddingEnd
        val bottom = view.paddingBottom
        view.background = background
        view.setPaddingRelative(start, top, end, bottom)
    }

    private fun setTopPadding(top: Int) = list.setPaddingRelative(list.paddingStart, top, list.paddingEnd, list.paddingBottom)

    fun invalidate() {
        leftPanel?.postInvalidateOnAnimation()
        rightPanel?.postInvalidateOnAnimation()
    }

    fun pressAtScreen(x: Float, y: Float): GlassButtonPressFeedback? =
        pressFeedback.firstOrNull { it.pressAtScreen(x, y) }

    fun close() {
        pressFeedback.forEach(GlassButtonPressFeedback::reset)
        pressFeedback.clear()
        if (headerLayer.parent === header) header.removeView(headerLayer)
        leftPanel = null
        rightPanel = null
        leftOffsets.forEach(Offset::restore)
        actionSlots.forEach { it.offset.restore() }
        actionSlots = emptyList()
        if (profile.clipBounds == appliedTitleClip) profile.clipBounds = nativeTitleClip
        if (viewport.layoutParams === appliedLayout) viewport.layoutParams = nativeLayout
        if (list.paddingTop == appliedPadding) setTopPadding(originalPadding)
        if (header.translationZ == appliedZ) header.translationZ = nativeZ
        for ((view, surface) in surfaces) if (view.background === surface) replaceBackground(view, surface.original)
        surfaces.clear()
        for ((group, clip) in clips) {
            if (!group.clipChildren) group.clipChildren = clip.children
            if (!group.clipToPadding) group.clipToPadding = clip.padding
            if (!group.clipToOutline) group.clipToOutline = clip.outline
        }
        clips.clear()
    }

    companion object {
        fun bind(column: LinearLayout, list: ViewGroup, sceneColor: Int?, light: Boolean): DouyinChatHeader? {
            val viewport = column.parent as? FrameLayout ?: return null
            val owner = viewport.parent as? LinearLayout ?: return null
            if (owner.orientation != LinearLayout.VERTICAL || viewport.layoutParams !is LinearLayout.LayoutParams) return null
            val header = children(owner).filterIsInstance<LinearLayout>().singleOrNull {
                it.isShown && it.orientation == LinearLayout.VERTICAL && it.width == owner.width &&
                    it.height > 0 && it.bottom <= viewport.top && it.height < owner.height / 3
            } ?: return null
            val toolbar = children(header).filterIsInstance<LinearLayout>().singleOrNull {
                it.isShown && it.orientation == LinearLayout.HORIZONTAL && it.width == header.width && it.height > 0
            } ?: return null
            val slots = children(toolbar).filter { it.isShown && it.width > 0 && it.height > 0 }
            val back = slots.firstOrNull()?.takeIf { slot -> descendants(slot).any { it is ImageView && it.isClickable } }
                ?: return null
            val profile = slots.drop(1).filterIsInstance<FrameLayout>().singleOrNull { slot ->
                val content = descendants(slot)
                content.any { it is TextView && !it.text.isNullOrBlank() } && content.any { it is ImageView }
            } ?: return null
            return DouyinChatHeader(viewport, owner, header, toolbar, back, profile, list, sceneColor, light)
        }

        private fun children(group: ViewGroup): List<View> = (0 until group.childCount).map(group::getChildAt)

        private fun descendants(root: View): List<View> {
            val queue = ArrayDeque<View>()
            val result = ArrayList<View>()
            queue.add(root)
            while (queue.isNotEmpty() && result.size < 64) {
                val view = queue.removeFirst()
                if (!view.isShown || view.width <= 0 || view.height <= 0) continue
                result.add(view)
                if (view is ViewGroup && view.childCount <= 16) {
                    for (i in 0 until view.childCount) queue.add(view.getChildAt(i))
                }
            }
            return result.takeIf { queue.isEmpty() }.orEmpty()
        }
    }
}
