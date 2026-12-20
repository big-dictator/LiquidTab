package io.github.offlineglass.hook.adapters.douyin

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.WindowInsets
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.hook.GlassHostLayout
import io.github.offlineglass.hook.HookConfigReader
import io.github.offlineglass.hook.adapters.AppNavigationState
import io.github.offlineglass.hook.adapters.TargetAdapter
import java.util.WeakHashMap

/** Homepage comment sheet: the native list draws under the native composer. */
internal object DouyinHomeCommentGlass {
    private val sessions = WeakHashMap<View, Session>()
    private data class Retry(val generation: Int, val after: Long, val attempts: Int, val nativeFit: Boolean)
    private val failedLayouts = WeakHashMap<View, Retry>()

    fun edgeToEdge(root: View, sheet: ViewGroup): Boolean {
        val packageName = sheet.context.packageName
        val config = HookConfigReader.cachedSnapshot(packageName) ?: HookConfigReader.startupSnapshot(packageName)
        if (config?.enabled != true || !config.liquidGlassEnabled) return false
        val insets = root.rootWindowInsets ?: return false
        if (insets.isVisible(WindowInsets.Type.ime())) return false
        return failedLayouts[sheet]?.nativeFit != true
    }

    fun update(activity: Activity, root: View, sheet: ViewGroup?, config: GlassConfig) {
        val existing = sessions[root]
        if (existing != null && (existing.sheet !== sheet || !existing.binding.isValid(sheet))) {
            existing.close()
            sessions.remove(root)
        }
        if (sheet == null || !config.enabled || !config.liquidGlassEnabled ||
            DouyinDetailCommentGlass.isDetailContext(activity)) {
            sessions.remove(root)?.close()
            return
        }

        val layout = DouyinCommentLayoutHooks.layoutGeneration(sheet)
        val session = sessions[root] ?: run {
            val now = SystemClock.uptimeMillis()
            val failure = failedLayouts[sheet]
            if (failure != null && (now < failure.after ||
                    failure.generation == layout && failure.attempts >= 4)) return
            val binding = bind(sheet)
            if (binding == null) {
                val attempts = if (failure?.generation == layout) failure.attempts + 1 else 1
                failedLayouts[sheet] = Retry(layout, now + 300L, attempts,
                    nativeFit = failure?.nativeFit == true || attempts >= 4)
                if (attempts < 4) sheet.postInvalidateDelayed(310L)
                if (attempts == 1) report("pending: list and composer contract")
                return
            }
            failedLayouts.remove(sheet)
            Session(activity, root, sheet, binding, config).also { sessions[root] = it }
        }
        session.update()
    }

    private fun report(state: String) {
        if (io.github.offlineglass.BuildConfig.DEBUG) Log.d("LiquidTab.DouyinComment", state)
    }

    private data class Binding(
        val column: LinearLayout,
        val listBranch: View,
        val list: ViewGroup,
        val footer: FrameLayout,
        val input: ViewGroup,
        val frame: FrameLayout,
        val divider: View?,
    ) {
        fun isValid(sheet: ViewGroup?): Boolean = sheet != null && column.isAttachedToWindow &&
            listBranch.parent === column && footer.parent === column && input.isShown && list.isShown &&
            list.isUnder(listBranch) && input.isUnder(frame) && frame.isUnder(footer) && column.isUnder(sheet)
    }

    private fun View.isUnder(ancestor: View): Boolean {
        var node: View? = this
        repeat(16) {
            if (node === ancestor) return true
            node = node?.parent as? View ?: return false
        }
        return false
    }

    private fun directChild(view: View, ancestor: ViewGroup): View? {
        var node = view
        repeat(16) {
            val parent = node.parent as? View ?: return null
            if (parent === ancestor) return node
            node = parent
        }
        return null
    }

    private fun bind(sheet: ViewGroup): Binding? {
        val queue = ArrayDeque<View>()
        queue.add(sheet)
        val lists = ArrayList<ViewGroup>()
        val inputs = ArrayList<EditText>()
        val location = IntArray(2)
        sheet.getLocationInWindow(location)
        val sheetLeft = location[0]
        val sheetRight = sheetLeft + sheet.width
        // The composer can still be below the screen during the sheet's entrance.
        // Check horizontal ownership so a neighboring pager page stays excluded.
        fun belongsToVisiblePage(view: View): Boolean {
            view.getLocationInWindow(location)
            val left = location[0]
            return minOf(left + view.width, sheetRight) - maxOf(left, sheetLeft) > view.width / 2
        }
        var visits = 0
        while (queue.isNotEmpty() && visits++ < 220) {
            val view = queue.removeFirst()
            if (!view.isShown || view.width <= 0 || view.height <= 0 || view is GlassHostLayout) continue
            when {
                view is ViewGroup && view.isCommentList() -> {
                    if (belongsToVisiblePage(view)) lists.add(view)
                }
                view is EditText && belongsToVisiblePage(view) &&
                    (view.hasNativeType("CommentMentionEditText") || hasComposerActions(view)) -> inputs.add(view)
                view is ViewGroup -> for (index in 0 until view.childCount) queue.add(view.getChildAt(index))
            }
        }
        if (queue.isNotEmpty()) return null
        val matches = ArrayList<Binding>()
        for (edit in inputs) {
            val input = edit.parent as? ViewGroup ?: continue
            var node = input.parent as? View
            var frame: FrameLayout? = null
            while (node != null && node !== sheet) {
                if (frame == null && node is FrameLayout) frame = node
                val column = node.parent as? LinearLayout
                if (node is FrameLayout && column?.orientation == LinearLayout.VERTICAL && frame != null) {
                    val footer = node
                    for (list in lists) {
                        val branch = directChild(list, column) ?: continue
                        if (branch.layoutParams !is LinearLayout.LayoutParams) continue
                        if (branch === footer || branch.width != column.width || branch.height <= 0 ||
                            list.width != branch.width || list.height <= footer.height || footer.width != column.width ||
                            column.indexOfChild(branch) >= column.indexOfChild(footer)) continue
                        val divider = column.getChildAt(column.indexOfChild(footer) - 1)?.takeIf {
                            it.javaClass == View::class.java && it.width == footer.width &&
                                it.height in 1..(3f * it.resources.displayMetrics.density).toInt()
                        }
                        matches.add(Binding(column, branch, list, footer, input, frame, divider))
                    }
                }
                node = node.parent as? View
            }
        }
        return matches.singleOrNull()
    }

    private fun hasComposerActions(editor: EditText): Boolean {
        val row = editor.parent as? ViewGroup ?: return false
        var actions = 0
        for (index in 0 until row.childCount) {
            val child = row.getChildAt(index)
            if (child is ImageView && child.isShown && child.width > 0 && child.height > 0 &&
                child.left >= editor.right
            ) actions++
        }
        return actions >= 2
    }

    private fun View.isCommentList(): Boolean =
        hasType("androidx.recyclerview.widget.RecyclerView") || hasNativeType("CommentRecyclerView")

    private fun View.hasNativeType(simpleName: String): Boolean {
        return hasType("com.ss.android.ugc.aweme.comment.widget.$simpleName")
    }

    private fun View.hasType(name: String): Boolean {
        var type: Class<*>? = javaClass
        while (type != null && type != View::class.java) {
            if (type.name == name) return true
            type = type.superclass
        }
        return false
    }

    private class Session(
        private val activity: Activity,
        private val root: View,
        val sheet: ViewGroup,
        val binding: Binding,
        config: GlassConfig,
    ) : AppNavigationState, View.OnAttachStateChangeListener, ViewTreeObserver.OnScrollChangedListener {
        private val location = IntArray(2)
        private val origin = IntArray(2)
        private val backgrounds = LinkedHashMap<View, Drawable>()
        private data class Clipping(val children: Boolean, val padding: Boolean, val outline: Boolean)
        private val composerClipping = LinkedHashMap<ViewGroup, Clipping>()
        private var originalHeight = 0
        private var originalMargin = 0
        private var originalWeight = 0f
        private var nativeListHeight = 0
        private var nativeColumnHeight = 0
        private var appliedHeight = 0
        private var appliedMargin = 0
        private var extension = 0
        private var listHeight: Int? = null
        var edgeRequested = false
            private set
        private var originalPadding = binding.list.paddingBottom
        private var appliedPadding = originalPadding
        private val originalClipPadding = binding.list.clipToPadding
        private var originalFooterY = binding.footer.translationY
        private var appliedFooterY = originalFooterY
        private var lastInsets: WindowInsets? = null
        private var navigationTop: Int? = null
        private val originalFooterZ = binding.footer.translationZ
        private val originalDividerAlpha = binding.divider?.alpha
        private var appliedFooterZ = originalFooterZ
        private var revision = 0
        private var recordedRevision = -1
        private var closed = false
        private var viewportActive = false
        var active = false
            private set
        private val observer = sheet.viewTreeObserver
        private val panel = GlassHostLayout(activity, config, 1, nativeSelectionReliable = false,
            navigationSource = binding.input, sliderEnabled = false, adapterOverride = ComposerAdapter(this),
            managesWindowNavigationInsets = false).apply {
            isClickable = false
            isFocusable = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            visibility = View.INVISIBLE
        }

        init {
            val branch = requireNotNull(directChild(binding.input, binding.frame))
            binding.frame.addView(panel, binding.frame.indexOfChild(branch),
                FrameLayout.LayoutParams(1, 1, Gravity.TOP or Gravity.LEFT))
            sheet.addOnAttachStateChangeListener(this)
            observer.addOnScrollChangedListener(this)
        }

        fun update() {
            val insets = root.rootWindowInsets
            val focus = root.findFocus()
            val imeVisible = insets?.isVisible(WindowInsets.Type.ime()) == true
            val separateKeyboard = imeVisible && focus is EditText && !focus.isUnder(sheet) &&
                focus.hasNativeType("CommentMentionEditText")
            edgeRequested = edgeToEdge(root, sheet)
            if (separateKeyboard) {
                restore()
                return
            }
            if (insets != null) {
                if (edgeRequested) updateViewport(insets) else restoreViewport()
            }
            updateMaterial()
        }

        private fun updateViewport(insets: WindowInsets) {
            val (column, branch, list, footer, _, _, divider) = binding
            val params = branch.layoutParams as? LinearLayout.LayoutParams ?: return
            if (branch.isLayoutRequested || footer.isLayoutRequested) return
            if (extension == 0 || params.height != appliedHeight ||
                params.bottomMargin != appliedMargin || params.weight != 0f) {
                originalHeight = params.height
                originalMargin = params.bottomMargin
                originalWeight = params.weight
                nativeListHeight = branch.height
                nativeColumnHeight = column.height
                extension = 0
            }

            // Give the list its full height before applying the equal negative
            // margin. A weighted child can discard that margin in its first
            // measure pass and pull the composer upward without growing the list.
            val nativeHeight = if (originalWeight > 0f) {
                nativeListHeight + column.height - nativeColumnHeight
            } else nativeListHeight
            val nativeBottom = branch.top + nativeHeight
            val extra = (column.height - nativeBottom).coerceAtLeast(0)
            if (extra > footer.height * 3) return
            viewportActive = true
            val extendedHeight = nativeHeight + extra
            if (extra > 0 && (extendedHeight != appliedHeight || extra != extension)) {
                appliedHeight = extendedHeight
                appliedMargin = originalMargin - extra
                extension = extra
                params.height = extendedHeight
                params.bottomMargin = appliedMargin
                params.weight = 0f
                branch.layoutParams = params
                refreshScene()
            }

            if (list.parent === branch && list.layoutParams.height != ViewGroup.LayoutParams.MATCH_PARENT) {
                listHeight = list.layoutParams.height
                list.layoutParams = list.layoutParams.apply { height = ViewGroup.LayoutParams.MATCH_PARENT }
            }

            if (list.paddingBottom != appliedPadding) originalPadding = list.paddingBottom
            val padding = originalPadding + extra
            if (list.paddingBottom != padding) {
                appliedPadding = padding
                list.setPaddingRelative(list.paddingStart, list.paddingTop, list.paddingEnd, padding)
            }
            if (list.clipToPadding) list.clipToPadding = false

            updateComposerClearance(footer, insets)
            appliedFooterZ = maxOf(originalFooterZ, branch.z + 1f - footer.elevation)
            if (footer.translationZ != appliedFooterZ) footer.translationZ = appliedFooterZ
            if (divider != null && divider.alpha != 0f) divider.alpha = 0f

            // Inert trailing spacer views may have their own opaque fill.
            for (index in column.indexOfChild(footer) + 1 until column.childCount) {
                val spacer = column.getChildAt(index)
                if (spacer.javaClass == View::class.java && !spacer.isClickable && !spacer.isFocusable) {
                    clearBackground(spacer)
                }
            }
        }

        private fun updateMaterial() {
            val (_, _, _, footer, input, frame) = binding
            if (input.width <= 0 || input.height <= 0) return
            input.getLocationInWindow(location)
            frame.getLocationInWindow(origin)
            val x = location[0] - origin[0]
            val y = location[1] - origin[1]
            val lp = panel.layoutParams as FrameLayout.LayoutParams
            if (lp.width != input.width || lp.height != input.height || lp.leftMargin != x || lp.topMargin != y) {
                lp.width = input.width
                lp.height = input.height
                lp.leftMargin = x
                lp.topMargin = y
                panel.layoutParams = lp
                refreshScene()
            }
            // This is pre-draw: a newly attached panel would otherwise wait for
            // the next traversal to acquire bounds and draw its glass.
            if (panel.measuredWidth != lp.width || panel.measuredHeight != lp.height) {
                panel.measure(View.MeasureSpec.makeMeasureSpec(lp.width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(lp.height, View.MeasureSpec.EXACTLY))
            }
            if (panel.left != x || panel.top != y || panel.width != lp.width || panel.height != lp.height) {
                panel.layout(x, y, x + lp.width, y + lp.height)
            }
            releaseComposerClipping()
            var node: View = input
            while (true) {
                clearBackground(node)
                if (node === footer) break
                node = node.parent as? View ?: break
            }
            if (!active) report("active: composer=${input.width}x${input.height} panel=${panel.width}x${panel.height} edge=$edgeRequested")
            active = true
            panel.visibility = View.VISIBLE
        }

        private fun releaseComposerClipping() {
            // The shadow is drawn outside the composer bounds by GlassHostLayout.
            // Release only the verified host-to-column chain, inside the sheet.
            var parent: ViewGroup? = binding.frame
            while (parent != null) {
                if (parent.clipChildren || parent.clipToPadding ||
                    (parent !== binding.column && parent.clipToOutline)) {
                    composerClipping.putIfAbsent(
                        parent, Clipping(parent.clipChildren, parent.clipToPadding, parent.clipToOutline),
                    )
                    parent.clipChildren = false
                    parent.clipToPadding = false
                    if (parent !== binding.column) parent.clipToOutline = false
                }
                if (parent === binding.column) break
                parent = parent.parent as? ViewGroup
            }
        }

        private fun updateComposerClearance(footer: FrameLayout, insets: WindowInsets) {
            if (lastInsets != insets) {
                lastInsets = insets
                val metrics = activity.windowManager.currentWindowMetrics
                val bars = WindowInsets.Type.navigationBars()
                val windowInsets = metrics.windowInsets
                val bottomInset = maxOf(
                    insets.getInsets(bars).bottom,
                    windowInsets.getInsets(bars).bottom,
                )
                navigationTop = if (bottomInset > 0) metrics.bounds.height() - bottomInset else null
            }
            val currentY = footer.translationY
            if (currentY != appliedFooterY) originalFooterY = currentY
            // The sheet's entrance translation moves the whole panel. Inset
            // clearance is based on its laid-out edge and stays constant during it.
            root.getLocationInWindow(origin)
            var nativeBottom = origin[1] + footer.height
            var node: View = footer
            while (node !== root) {
                val parent = node.parent as? View ?: return
                nativeBottom += node.top - parent.scrollY
                node = parent
            }
            val overlap = navigationTop?.let { (nativeBottom - it).coerceAtLeast(0).toFloat() } ?: 0f
            appliedFooterY = originalFooterY - overlap
            if (currentY != appliedFooterY) footer.translationY = appliedFooterY
        }

        private fun clearBackground(view: View) {
            val background = view.background ?: return
            backgrounds[view] = background
            setBackgroundKeepingPadding(view, null)
        }

        private fun setBackgroundKeepingPadding(view: View, background: Drawable?) {
            val start = view.paddingStart
            val top = view.paddingTop
            val end = view.paddingEnd
            val bottom = view.paddingBottom
            view.background = background
            view.setPaddingRelative(start, top, end, bottom)
        }

        private fun restore() {
            if (!active && extension == 0) return
            active = false
            panel.visibility = View.INVISIBLE
            restoreViewport()
            backgrounds.forEach { (view, drawable) -> if (view.background == null) setBackgroundKeepingPadding(view, drawable) }
            backgrounds.clear()
            composerClipping.forEach { (group, clipping) ->
                if (!group.clipChildren) group.clipChildren = clipping.children
                if (!group.clipToPadding) group.clipToPadding = clipping.padding
                if (!group.clipToOutline) group.clipToOutline = clipping.outline
            }
            composerClipping.clear()
            refreshScene()
        }

        private fun restoreViewport() {
            if (!viewportActive) return
            viewportActive = false
            val (column, branch, list, footer, _, _, divider) = binding
            val params = branch.layoutParams as? LinearLayout.LayoutParams
            if (extension > 0 && params != null && params.height == appliedHeight &&
                params.bottomMargin == appliedMargin && params.weight == 0f) {
                params.height = originalHeight
                params.bottomMargin = originalMargin
                params.weight = originalWeight
                branch.layoutParams = params
            }
            extension = 0
            listHeight?.let { nativeHeight ->
                if (list.layoutParams.height == ViewGroup.LayoutParams.MATCH_PARENT) {
                    list.layoutParams = list.layoutParams.apply { height = nativeHeight }
                }
            }
            listHeight = null
            if (list.paddingBottom == appliedPadding) {
                list.setPaddingRelative(list.paddingStart, list.paddingTop, list.paddingEnd, originalPadding)
            }
            appliedPadding = list.paddingBottom
            list.clipToPadding = originalClipPadding
            if (footer.translationY == appliedFooterY) footer.translationY = originalFooterY
            appliedFooterY = footer.translationY
            lastInsets = null
            if (footer.translationZ == appliedFooterZ) footer.translationZ = originalFooterZ
            if (divider != null && divider.alpha == 0f && originalDividerAlpha != null) divider.alpha = originalDividerAlpha
            for (index in column.indexOfChild(footer) + 1 until column.childCount) {
                val spacer = column.getChildAt(index)
                val original = backgrounds.remove(spacer) ?: continue
                if (spacer.background == null) setBackgroundKeepingPadding(spacer, original)
            }
            refreshScene()
        }

        fun close() {
            if (closed) return
            closed = true
            edgeRequested = false
            restore()
            sheet.removeOnAttachStateChangeListener(this)
            if (observer.isAlive) observer.removeOnScrollChangedListener(this)
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                (panel.parent as? ViewGroup)?.removeView(panel)
            }
        }

        override fun onViewAttachedToWindow(view: View) = Unit
        override fun onViewDetachedFromWindow(view: View) {
            if (sessions[root] === this) sessions.remove(root)
            close()
        }

        private fun refreshScene() {
            revision++
            panel.postInvalidateOnAnimation()
        }

        override fun onScrollChanged() { if (active) refreshScene() }
        override val backdropSceneViewsAreDescendants = true
        override val allowsSoftwareBackdropCapture = false
        override fun resolveBackdropScene(host: View): View = binding.column
        private val sceneViews = listOf(binding.listBranch)
        override fun backdropSceneViews(content: ViewGroup, hostIndex: Int): List<View> = sceneViews
        // The list's RenderNode omits the sheet background. Restore it inside
        // the sampled scene so filtered text cannot blend with its sharp copy.
        override fun backdropSceneBaseColor(scene: View, fallback: Int): Int =
            DouyinCommentLayoutHooks.panelColor(sheet) ?: (fallback or (0xff shl 24))
        override fun suppressRedrawnSource() = false
        override fun drawsNavigationContent() = false
        override fun allowsHostTouch() = false
        override fun hostPageAllowsNavigation(host: GlassHostLayout, root: View?) = active
        override fun pauseBackdropWork(host: View) = !active
        override fun forceDarkMode(selectedIndex: Int): Boolean? = DouyinCommentLayoutHooks.panelColor(sheet)
            ?.let { Color.luminance(it) <= 0.179f }
        override fun outerBackdropNeedsRecord(backdrop: android.graphics.Bitmap?, width: Int, height: Int,
                                             hasDisplayList: Boolean): Boolean =
            !hasDisplayList || recordedRevision != revision
        override fun onOuterBackdropRecorded(backdrop: android.graphics.Bitmap?, width: Int, height: Int) {
            recordedRevision = revision
        }
    }

    private class ComposerAdapter(private val state: Session) : TargetAdapter {
        override val key = "douyin-home-comment"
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
}
