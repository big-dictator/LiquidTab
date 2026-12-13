package io.github.offlineglass.hook.adapters.douyin

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewConfiguration
import android.view.ViewTreeObserver
import android.view.WindowInsets
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.hook.GlassHostLayout
import io.github.offlineglass.hook.adapters.AppNavigationState
import io.github.offlineglass.hook.adapters.TargetAdapter
import io.github.offlineglass.hook.globalGlassBottomGapPx
import io.github.offlineglass.rendering.GlassButtonPressFeedback
import kotlin.math.roundToInt

/** Owns the presentation of a verified IM footer. The native views own its actions. */
internal class DouyinChatComposerGlass private constructor(
    private val root: View,
    private val column: LinearLayout,
    private val feed: View,
    private val list: ViewGroup,
    private val footer: View,
    private val shell: View,
    private val frame: FrameLayout,
    private val row: LinearLayout,
    private val singleLineHeightPx: Int,
) : AppNavigationState, ViewTreeObserver.OnScrollChangedListener {
    private val position = IntArray(2)
    private val sources = listOf(list)
    private class InvisibleBackground(val original: Drawable) : Drawable() {
        override fun draw(canvas: Canvas) = Unit
        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(colorFilter: ColorFilter?) = Unit
        @Deprecated("Deprecated in Java")
        override fun getOpacity() = PixelFormat.TRANSPARENT
        override fun getMinimumWidth() = original.minimumWidth
        override fun getMinimumHeight() = original.minimumHeight
        override fun getIntrinsicWidth() = original.intrinsicWidth
        override fun getIntrinsicHeight() = original.intrinsicHeight
        override fun getPadding(padding: Rect) = original.getPadding(padding)
    }

    private val backgrounds = LinkedHashMap<View, InvisibleBackground>()
    private val companionBackings = ArrayList<FrameLayout>(4)
    private var companionLayoutChanged = true
    private var header: DouyinChatHeader? = null
    private var headerLayoutChanged = true
    private data class Clip(val children: Boolean, val padding: Boolean, val outline: Boolean)
    private val clipping = LinkedHashMap<ViewGroup, Clip>()
    private val sceneColor = generateSequence<View>(column) { it.parent as? View }
        .take(9).firstNotNullOfOrNull(::opaqueColor)
    private val observer = root.viewTreeObserver
    private var panel: GlassHostLayout? = null
    private var composerPress: GlassButtonPressFeedback? = null
    private var activePress: GlassButtonPressFeedback? = null
    private val touchSlop = ViewConfiguration.get(root.context).scaledTouchSlop
    private var pressedX = 0f
    private var pressedY = 0f
    private var nativeShell: FrameLayout.LayoutParams? = null
    private var appliedShell: FrameLayout.LayoutParams? = null
    private var nativeFeed: LinearLayout.LayoutParams? = null
    private var appliedFeed: LinearLayout.LayoutParams? = null
    private var nativeFeedClearance = 0
    private var paddingBottom = list.paddingBottom
    private var appliedPadding = paddingBottom
    private var nativeClipToPadding = list.clipToPadding
    private var nativeFooterZ = footer.translationZ
    private var appliedFooterZ = nativeFooterZ
    private var nativeFooterY = footer.translationY
    private var appliedFooterY = nativeFooterY
    private var restingGap = 0
    private var expectedShellBottom = 0
    private var revision = 0
    private var recorded = -1

    val isMounted get() = panel != null
    fun visibleRow(): View? = shell.takeIf { isValid() }
    fun initialGeometryReady(edge: Boolean, hasGlassHeader: Boolean): Boolean {
        val material = panel ?: return false
        if (shell.width != root.width - restingGap * 2 || material.width != shell.width ||
            material.height != shell.height || shell.height <= 0) return false
        if (hasGlassHeader && header?.isReady() != true) return false
        if (!edge) return true
        shell.getLocationOnScreen(position)
        if (kotlin.math.abs(position[1] + shell.height - expectedShellBottom) > 1) return false
        root.getLocationOnScreen(position)
        val bottom = position[1] + root.height
        list.getLocationOnScreen(position)
        return position[1] + list.height >= bottom - 1
    }
    fun isLight() = sceneColor?.let { Color.luminance(it) > .179f } ?: !isDarkTheme()

    fun keyboardClearance(insets: WindowInsets, appliedClearance: Int): Int {
        val imeBottom = insets.getInsets(WindowInsets.Type.ime()).bottom
        val windowHeight = insets.frame.height
        if (imeBottom <= 0 || imeBottom >= windowHeight) return 0
        frame.getLocationInWindow(position)
        // The native row frame includes the space below the input capsule.
        // Compare its unadjusted edge with the IME in the same window coordinates.
        val nativeBottom = position[1] + frame.height + appliedClearance
        return (nativeBottom - (windowHeight - imeBottom)).coerceAtLeast(0)
    }

    fun isValid(): Boolean = root.isAttachedToWindow && footer.parent === column && feed.parent === column &&
        shell.parent === frame && contains(row, shell) && contains(frame, footer) && contains(list, feed) &&
        shell.isShown && list.isShown

    fun update(config: GlassConfig, insets: WindowInsets, ime: Boolean): Boolean {
        if (shell.width <= 0 || shell.height <= 0 || frame.width <= 0) return false
        if (config.douyinTopBar) {
            val geometryChanged = headerLayoutChanged
            if (headerLayoutChanged) {
                headerLayoutChanged = false
                if (header?.isValid() != true) {
                    header?.close()
                    header = DouyinChatHeader.bind(column, list, sceneColor, isLight())
                }
            }
            header?.update(config, geometryChanged)
        } else {
            header?.let { top ->
                top.close()
                if (appliedFeed == null) list.clipToPadding = nativeClipToPadding
            }
            header = null
            headerLayoutChanged = true
        }
        if (!ime || restingGap == 0) restingGap = globalGlassBottomGapPx(root)
        val gap = restingGap
        updateWidth(root.width - gap * 2)
        shell.getLocationOnScreen(position)
        if (footer.translationY != appliedFooterY) nativeFooterY = footer.translationY
        val offset = (footer.translationY - nativeFooterY).roundToInt()
        val nativeShellBottom = position[1] + shell.height - offset
        footer.getLocationOnScreen(position)
        val belowShell = position[1] + footer.height - offset - nativeShellBottom
        // The normal footer has a small native margin below the row. Expanded
        // accessory panels occupy a separate, taller area below it.
        val resting = !ime && belowShell <= shell.height / 2
        if (resting) {
            root.getLocationOnScreen(position)
            val buttons = insets.getInsets(WindowInsets.Type.tappableElement()).bottom
            val bottomGap = maxOf(gap * if (config.classicNavigation) 2 else 1, buttons)
            expectedShellBottom = position[1] + root.height - bottomGap
            val shift = expectedShellBottom - nativeShellBottom
            setFooterTranslation(nativeFooterY + shift.coerceIn(-shell.height, shell.height))
            extendFeed()
        } else {
            restoreFeed()
            setFooterTranslation(nativeFooterY)
        }
        if (header != null) list.clipToPadding = false

        val material = panel ?: mount(config)
        val params = material.layoutParams as FrameLayout.LayoutParams
        if (params.width != shell.width || params.height != shell.height ||
            params.leftMargin != shell.left || params.topMargin != shell.top) {
            params.width = shell.width
            params.height = shell.height
            params.leftMargin = shell.left
            params.topMargin = shell.top
            material.layoutParams = params
            refresh()
        }
        if (material.measuredWidth != shell.width || material.measuredHeight != shell.height) {
            material.measure(View.MeasureSpec.makeMeasureSpec(shell.width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(shell.height, View.MeasureSpec.EXACTLY))
        }
        if (material.left != shell.left || material.top != shell.top ||
            material.width != shell.width || material.height != shell.height) {
            material.layout(shell.left, shell.top, shell.right, shell.bottom)
        }
        var node: View = row
        while (true) {
            maskBackground(node)
            if (node === footer) break
            node = node.parent as? View ?: break
        }
        if (companionLayoutChanged) {
            companionLayoutChanged = false
            val previous = companionBackings.toList()
            companionBackings.clear()
            bindCompanionBand()
            for (backing in previous) {
                if (backing !in companionBackings) {
                    val hidden = backgrounds.remove(backing) ?: continue
                    if (backing.background === hidden) setBackground(backing, hidden.original)
                }
            }
        }
        for (backing in companionBackings) maskBackground(backing, solidOnly = true)
        return resting
    }

    fun onNativeLayout() {
        companionLayoutChanged = true
        headerLayoutChanged = true
    }

    private fun maskBackground(view: View, solidOnly: Boolean = false) {
        val background = view.background ?: return
        if (background === backgrounds[view] || (solidOnly && opaqueColor(view) == null)) return
        val hidden = InvisibleBackground(background)
        backgrounds[view] = hidden
        setBackground(view, hidden)
    }

    private fun bindCompanionBand() {
        var branch: View = frame
        repeat(8) {
            val owner = branch.parent as? ViewGroup ?: return
            if (owner === footer) return
            if (owner is LinearLayout && owner.orientation == LinearLayout.VERTICAL && branch.width == owner.width) {
                var band: FrameLayout? = null
                val index = owner.indexOfChild(branch)
                if (index > 16) return
                for (i in 0 until index) {
                    val sibling = owner.getChildAt(i) as? FrameLayout ?: continue
                    if (!sibling.isShown || sibling.width != owner.width || sibling.height <= 0 ||
                        sibling.bottom > branch.top) continue
                    if (band != null) return
                    band = sibling
                }
                if (band != null) {
                    bindBandBackings(band)
                    return
                }
            }
            branch = owner
        }
    }

    private fun bindBandBackings(first: FrameLayout) {
        var frame = first
        repeat(4) {
            companionBackings.add(frame)
            // Follow only full-size backing frames. Action chips and preview
            // items are drawn inside their own, smaller child views.
            var next: FrameLayout? = null
            if (frame.childCount > 24) return
            for (i in 0 until frame.childCount) {
                val child = frame.getChildAt(i) as? FrameLayout ?: continue
                if (!child.isShown || child.left != 0 || child.top != 0 ||
                    child.width != frame.width || child.height != frame.height) continue
                if (next != null) return
                next = child
            }
            frame = next ?: return
        }
    }

    private fun mount(config: GlassConfig): GlassHostLayout {
        var node: ViewGroup? = frame
        while (node != null) {
            clipping[node] = Clip(node.clipChildren, node.clipToPadding, node.clipToOutline)
            node.clipChildren = false
            node.clipToPadding = false
            if (node !== column) node.clipToOutline = false
            if (node === column) break
            node = node.parent as? ViewGroup
        }
        val material = GlassHostLayout(frame.context, config, 1, nativeSelectionReliable = false,
            navigationSource = row, sliderEnabled = false, adapterOverride = ComposerAdapter(this),
            managesWindowNavigationInsets = false)
        material.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        material.isClickable = false
        material.isFocusable = false
        panel = material
        composerPress = GlassButtonPressFeedback(material)
        frame.addView(material, frame.indexOfChild(shell), FrameLayout.LayoutParams(shell.width, shell.height,
            Gravity.TOP or Gravity.LEFT).apply { leftMargin = shell.left; topMargin = shell.top })
        if (observer.isAlive) observer.addOnScrollChangedListener(this)
        return material
    }

    private fun updateWidth(width: Int) {
        val current = shell.layoutParams as? FrameLayout.LayoutParams ?: return
        if (width <= 0 || (current === appliedShell && current.width == width)) return
        if (current !== appliedShell) nativeShell = current
        val baseline = nativeShell ?: return
        val vertical = if (baseline.gravity < 0) Gravity.TOP else baseline.gravity and Gravity.VERTICAL_GRAVITY_MASK
        val next = FrameLayout.LayoutParams(baseline).apply {
            this.width = width
            gravity = vertical or Gravity.CENTER_HORIZONTAL
            leftMargin = 0
            rightMargin = 0
            marginStart = 0
            marginEnd = 0
        }
        appliedShell = next
        shell.layoutParams = next
    }

    private fun extendFeed() {
        val current = feed.layoutParams as? LinearLayout.LayoutParams ?: return
        if (current !== appliedFeed) {
            if (feed.isLayoutRequested || footer.isLayoutRequested) return
            nativeFeed = current
            nativeFeedClearance = (column.height - feed.bottom).coerceAtLeast(0) - footer.height
            paddingBottom = list.paddingBottom
            nativeClipToPadding = list.clipToPadding
            nativeFooterZ = footer.translationZ
        }
        val original = nativeFeed ?: return
        val height = column.height - feed.top
        val covered = (footer.height + nativeFeedClearance).coerceAtLeast(0)
        if (height <= covered) return
        val margin = original.bottomMargin - covered
        if (current !== appliedFeed || current.height != height || current.bottomMargin != margin) {
            // Keep the native feed weight so LinearLayout measures the wrap-content footer
            // without limiting it to the space left by the previous pass. Async panels can
            // then grow, and the next layout updates the overlap using their full height.
            val next = LinearLayout.LayoutParams(original).apply {
                this.height = height
                bottomMargin = margin
            }
            appliedFeed = next
            feed.layoutParams = next
            refresh()
        }
        if (list.paddingBottom != appliedPadding && current === appliedFeed) paddingBottom = list.paddingBottom
        val bottom = (column.height - footer.y).roundToInt().coerceIn(0, height)
        appliedPadding = paddingBottom + bottom
        if (list.paddingBottom != appliedPadding) setPadding(list, appliedPadding)
        list.clipToPadding = false
        appliedFooterZ = maxOf(nativeFooterZ, feed.z + 1f - footer.elevation)
        if (footer.translationZ != appliedFooterZ) footer.translationZ = appliedFooterZ
    }

    private fun restoreFeed() {
        if (appliedFeed == null) return
        if (feed.layoutParams === appliedFeed) nativeFeed?.let { feed.layoutParams = it }
        appliedFeed = null
        nativeFeed = null
        if (list.paddingBottom == appliedPadding) setPadding(list, paddingBottom)
        list.clipToPadding = if (header != null) false else nativeClipToPadding
        if (footer.translationZ == appliedFooterZ) footer.translationZ = nativeFooterZ
        refresh()
    }

    fun close() {
        activePress = null
        composerPress?.reset()
        composerPress = null
        header?.close()
        header = null
        restoreFeed()
        if (footer.translationY == appliedFooterY) setFooterTranslation(nativeFooterY)
        if (shell.layoutParams === appliedShell) nativeShell?.let { shell.layoutParams = it }
        if (observer.isAlive) observer.removeOnScrollChangedListener(this)
        panel?.let(frame::removeView)
        panel = null
        for ((view, background) in backgrounds) {
            if (view.background === background) setBackground(view, background.original)
        }
        backgrounds.clear()
        for ((view, clip) in clipping) {
            if (!view.clipChildren) view.clipChildren = clip.children
            if (!view.clipToPadding) view.clipToPadding = clip.padding
            if (!view.clipToOutline) view.clipToOutline = clip.outline
        }
        clipping.clear()
    }

    private fun setFooterTranslation(value: Float) {
        appliedFooterY = value
        if (footer.translationY != value) {
            footer.translationY = value
            refresh()
        }
    }

    private fun refresh() { revision++; panel?.postInvalidateOnAnimation() }
    override fun onScrollChanged() {
        refresh()
        header?.invalidate()
    }

    fun observeTouch(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                activePress?.release(false)
                pressedX = event.rawX
                pressedY = event.rawY
                activePress = header?.pressAtScreen(pressedX, pressedY)
                    ?: composerPress?.takeIf { it.pressAtScreen(pressedX, pressedY) }
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.rawX - pressedX
                val dy = event.rawY - pressedY
                if (dx * dx + dy * dy > touchSlop * touchSlop) {
                    activePress?.release(false)
                    activePress = null
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> {
                activePress?.release(event.actionMasked == MotionEvent.ACTION_UP)
                activePress = null
            }
        }
    }

    override fun drawPanelEdgeGlow(canvas: Canvas, path: Path, density: Float) {
        composerPress?.drawLight(canvas, path)
    }
    override val backdropSceneViewsAreDescendants = true
    override val allowsSoftwareBackdropCapture = false
    override fun resolveBackdropScene(host: View): View = column
    override fun backdropSceneViews(content: ViewGroup, hostIndex: Int): List<View> = sources
    override fun backdropSceneBaseColor(scene: View, fallback: Int): Int = sceneColor ?: (fallback or (0xff shl 24))
    override fun forceDarkMode(selectedIndex: Int): Boolean = !isLight()
    override fun drawsNavigationContent() = false
    override fun panelCornerReferenceExtentPx() = singleLineHeightPx.toFloat()
    override fun suppressRedrawnSource() = false
    override fun allowsHostTouch() = false
    override fun hostPageAllowsNavigation(host: GlassHostLayout, root: View?) = isMounted && shell.isShown
    override fun pauseBackdropWork(host: View) = !shell.isShown
    override fun outerBackdropNeedsRecord(backdrop: android.graphics.Bitmap?, width: Int, height: Int,
                                         hasDisplayList: Boolean) = !hasDisplayList || recorded != revision
    override fun onOuterBackdropRecorded(backdrop: android.graphics.Bitmap?, width: Int, height: Int) {
        recorded = revision
    }

    private fun isDarkTheme(): Boolean = root.resources.configuration.uiMode and
        android.content.res.Configuration.UI_MODE_NIGHT_MASK == android.content.res.Configuration.UI_MODE_NIGHT_YES

    private class ComposerAdapter(private val state: DouyinChatComposerGlass) : TargetAdapter {
        override val key = "douyin-im-composer"
        override val ownsNavigationDrawing = true
        override val ownsHostLayout = true
        override val contentAncestorMaxDepth = 0
        override val skipNavigationSnapshot = true
        override val keepNavigationSourceVisible = true
        override val preserveNativeSourceMetrics = true
        override val managesNativeTabVisibility = true
        override val skipBackdropStableDelay = true
        override val allowRenderNodeRefresh = true
        override val panelHighlightFollowsAllThemes = true
        override fun normalizeConfig(config: GlassConfig) = config.copy(detachedPublish = false, hiddenMask = 0)
        override fun createNavigationState(context: android.content.Context): AppNavigationState = state
    }

    companion object {
        fun singleLineHeight(input: EditText): Int {
            val metrics = input.paint.fontMetricsInt
            val textHeight = if (input.includeFontPadding) metrics.bottom - metrics.top
                else metrics.descent - metrics.ascent
            return maxOf(1, input.minimumHeight, input.minHeight,
                textHeight + input.compoundPaddingTop + input.compoundPaddingBottom)
        }

        fun bind(root: View, column: LinearLayout, feed: View, footer: View, row: LinearLayout,
                 center: FrameLayout, singleLineHeight: Int): DouyinChatComposerGlass? {
            if (feed.layoutParams !is LinearLayout.LayoutParams) return null
            val actions = (0 until row.childCount).count {
                val child = row.getChildAt(it)
                child !== center && child.isShown && child.width > 0 && child.height > 0 &&
                    child.top < center.bottom && child.bottom > center.top
            }
            if (actions < 2) return null
            var shell: View = row
            var owner: View? = shell.parent as? View
            while (owner != null && owner !== footer) {
                if (owner is FrameLayout && owner.width == column.width && shell.layoutParams is FrameLayout.LayoutParams &&
                    shell.width == row.width && shell.height == row.height && shell.left == owner.width - shell.right) {
                    val list = findList(feed) ?: return null
                    return DouyinChatComposerGlass(root, column, feed, list, footer, shell, owner, row,
                        singleLineHeight)
                }
                shell = owner
                owner = owner.parent as? View
            }
            return null
        }

        private fun findList(feed: View): ViewGroup? {
            var visits = 0
            fun collect(view: View, depth: Int, matches: MutableList<ViewGroup>) {
                if (++visits > 64) return
                if (view !is ViewGroup || !view.isShown || view.width != feed.width || view.height != feed.height) return
                if (generateSequence<Class<*>>(view.javaClass) { it.superclass }
                        .any { it.name == "androidx.recyclerview.widget.RecyclerView" }) {
                    matches += view
                } else if (depth < 4 && view.childCount <= 12) {
                    for (index in 0 until view.childCount) collect(view.getChildAt(index), depth + 1, matches)
                }
            }
            val matches = ArrayList<ViewGroup>(1)
            collect(feed, 0, matches)
            return matches.singleOrNull().takeIf { visits <= 64 }
        }

        private fun contains(view: View, owner: View): Boolean =
            generateSequence(view) { it.parent as? View }.take(16).any { it === owner }

        private fun opaqueColor(view: View): Int? = when (val background = view.background) {
            is ColorDrawable -> background.color
            is GradientDrawable -> background.color?.getColorForState(view.drawableState, Color.TRANSPARENT)
            else -> null
        }?.takeIf { Color.alpha(it) == 255 }

        private fun setPadding(view: View, bottom: Int) =
            view.setPaddingRelative(view.paddingStart, view.paddingTop, view.paddingEnd, bottom)

        private fun setBackground(view: View, drawable: Drawable?) {
            val start = view.paddingStart
            val top = view.paddingTop
            val end = view.paddingEnd
            val bottom = view.paddingBottom
            view.background = drawable
            view.setPaddingRelative(start, top, end, bottom)
        }
    }
}
