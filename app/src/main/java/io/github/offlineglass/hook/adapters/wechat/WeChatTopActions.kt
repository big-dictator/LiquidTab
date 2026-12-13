package io.github.offlineglass.hook.adapters.wechat

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Matrix
import android.view.View
import android.view.ViewGroup
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RelativeLayout
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.hook.GlassHostLayout
import io.github.offlineglass.hook.adapters.AdapterOwnedOverlay
import io.github.offlineglass.hook.adapters.AppNavigationState
import io.github.offlineglass.hook.adapters.TargetAdapter
import io.github.offlineglass.hook.topbar.TopBarMaterialPolicy
import io.github.offlineglass.hook.topbar.TopBarRole
import java.lang.ref.WeakReference
import kotlin.math.abs
import kotlin.math.roundToInt

/** One material under the original launcher actions. Native icons, badges and hit targets remain in place. */
internal class WeChatTopActions(container: FrameLayout, toolbar: ViewGroup, pager: View) {
    private val container = WeakReference(container)
    private val toolbar = WeakReference(toolbar)
    private val pager = WeakReference(pager)
    private val headerToGlobal = Matrix()
    private val globalToHeader = Matrix()
    private val iconToGlobal = Matrix()
    private val iconCenter = FloatArray(2)
    private var binding: Binding? = null
    private var layer = WeakReference<ActionLayer>(null)
    private var nextDiscovery = 0L
    private var returningFromProfile = false

    fun update(config: GlassConfig?, launcherPage: Int?, showBackground: Boolean) {
        if (config == null || !config.enabled) {
            dispose()
            return
        }
        val header = container.get() ?: return
        val toolbar = toolbar.get() ?: return
        val pager = pager.get() ?: return
        if (launcherPage == 3) returningFromProfile = true
        if (!toolbar.isShown || launcherPage !in 0..2) {
            layer.get()?.hide(immediately = launcherPage == 3)
            return
        }

        val actions = binding?.takeIf { it.valid(toolbar) } ?: run {
            val now = android.os.SystemClock.uptimeMillis()
            if (now < nextDiscovery) return
            nextDiscovery = now + 200L
            findActions(toolbar).also { binding = it }
        }
        if (actions == null) {
            layer.get()?.hide()
            return
        }

        var firstX = Int.MAX_VALUE
        var lastX = Int.MIN_VALUE
        var centerY = 0
        var pressed = false
        var visibleCount = 0
        var nativeAlpha = 0f
        headerToGlobal.reset()
        header.transformMatrixToGlobal(headerToGlobal)
        if (!headerToGlobal.invert(globalToHeader)) return
        for (action in actions.items) {
            val target = action.target.get() ?: continue
            val icon = action.icon.get() ?: continue
            if (!target.isShown || target.alpha <= .01f || !icon.isShown || icon.alpha <= .01f || icon.width == 0) continue
            iconToGlobal.reset()
            icon.transformMatrixToGlobal(iconToGlobal)
            iconCenter[0] = icon.width / 2f
            iconCenter[1] = icon.height / 2f
            iconToGlobal.mapPoints(iconCenter)
            globalToHeader.mapPoints(iconCenter)
            val x = iconCenter[0].roundToInt()
            firstX = minOf(firstX, x)
            lastX = maxOf(lastX, x)
            centerY = iconCenter[1].roundToInt()
            nativeAlpha = maxOf(nativeAlpha, actionOpacity(icon, header))
            visibleCount++
            pressed = pressed || target.isPressed
        }
        if (lastX < firstX || header.width <= 0 || header.height <= 0) {
            layer.get()?.hide()
            return
        }

        val side = (MATERIAL.heightDp * header.resources.displayMetrics.density).roundToInt()
            .coerceAtMost(header.height)
        val box = Box(firstX - side / 2, centerY - side / 2, lastX - firstX + side, side, nativeAlpha)
        val showTint = showBackground && launcherPage != 2
        val current = layer.get()?.takeIf { it.parent === header } ?: ActionLayer(header, pager, config, showBackground, showTint).also {
            layer = WeakReference(it)
            header.addView(it, 0, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        current.update(config, box, visibleCount, pressed, showBackground, showTint, immediately = returningFromProfile)
        returningFromProfile = false
    }

    private fun actionOpacity(icon: View, header: View): Float {
        var node: View? = icon
        var alpha = 1f
        while (node != null && node !== header) {
            alpha *= node.alpha
            node = node.parent as? View
        }
        return alpha
    }

    fun dispose() {
        val old = layer.get() ?: return
        old.dispose()
        layer.clear()
    }

    private class Action(target: ViewGroup, icon: ImageView) {
        val target = WeakReference(target)
        val icon = WeakReference(icon)
    }

    private class Binding(custom: RelativeLayout, outer: LinearLayout, row: LinearLayout, val items: List<Action>) {
        private val custom = WeakReference(custom)
        private val outer = WeakReference(outer)
        private val row = WeakReference(row)

        fun valid(toolbar: ViewGroup): Boolean {
            val custom = custom.get() ?: return false
            val outer = outer.get() ?: return false
            val row = row.get() ?: return false
            return custom.parent === toolbar && outer.parent === custom && row.parent === outer &&
                row.childCount == items.size && items.all { action ->
                    val target = action.target.get()
                    target?.parent === row && action.icon.get()?.parent === target
                }
        }
    }

    private fun findActions(toolbar: ViewGroup): Binding? {
        // HomeUI installs a custom RelativeLayout containing the centered
        // android title and a right-aligned horizontal row of native actions.
        val title = toolbar.findViewById<View>(android.R.id.text1) ?: return null
        return (0 until toolbar.childCount).asSequence().mapNotNull { index ->
            val custom = toolbar.getChildAt(index) as? RelativeLayout ?: return@mapNotNull null
            if (custom.findViewById<View>(android.R.id.text1) !== title) return@mapNotNull null
            val outer = (0 until custom.childCount).asSequence().mapNotNull { custom.getChildAt(it) as? LinearLayout }
                .filter { child ->
                    val params = child.layoutParams as? RelativeLayout.LayoutParams ?: return@filter false
                    params.getRule(RelativeLayout.ALIGN_PARENT_RIGHT) != 0 || params.getRule(RelativeLayout.ALIGN_PARENT_END) != 0
                }.toList().singleOrNull() ?: return@mapNotNull null
            if (outer.orientation != LinearLayout.HORIZONTAL || outer.childCount != 1) return@mapNotNull null
            val row = outer.getChildAt(0) as? LinearLayout ?: return@mapNotNull null
            if (row.orientation != LinearLayout.HORIZONTAL || row.childCount !in 1..2) return@mapNotNull null
            val items = (0 until row.childCount).map { actionIndex ->
                val target = row.getChildAt(actionIndex) as? ViewGroup ?: return@mapNotNull null
                if (!target.hasOnClickListeners()) return@mapNotNull null
                val icon = (0 until target.childCount).asSequence().mapNotNull { target.getChildAt(it) as? ImageView }
                    .filter { it.javaClass.name == "com.tencent.mm.ui.widget.imageview.WeImageView" }
                    .toList().singleOrNull() ?: return@mapNotNull null
                Action(target, icon)
            }
            Binding(custom, outer, row, items)
        }.toList().singleOrNull()
    }

    private data class Box(val x: Int, val y: Int, val width: Int, val height: Int, val alpha: Float) {
        fun interpolate(to: Box, phase: Float): Box {
            fun mix(from: Int, end: Int) = (from + (end - from) * phase).roundToInt()
            return Box(mix(x, to.x), mix(y, to.y), mix(width, to.width), mix(height, to.height),
                alpha + (to.alpha - alpha) * phase)
        }
    }

    private class ActionLayer(
        private val header: FrameLayout, pager: View, initialConfig: GlassConfig, showBackground: Boolean, showTint: Boolean,
    ) : FrameLayout(header.context), AdapterOwnedOverlay {
        private val scene = WeakReference(pager)
        private val sceneResume = WeChatGlassSceneResume()
        private val originalClip = header.clipChildren
        private val originalClipToPadding = header.clipToPadding
        private var config = initialConfig
        private var current: Box? = null
        private var target: Box? = null
        private var origin: Box? = null
        private var actionCount = 0
        private var animator: ValueAnimator? = null
        private var pressed = false
        private var backgroundOpacity = if (showBackground) 1f else 0f
        private var backgroundTarget = backgroundOpacity
        private var backgroundStart = backgroundOpacity
        private var tintFraction = if (showTint) 1f else 0f
        private var tintTarget = tintFraction
        private var tintStart = tintFraction
        private var panelOpacity = 0
        private val state = object : AppNavigationState {
            override val allowsSoftwareBackdropCapture = false
            override fun resolveBackdropScene(host: View): View? = scene.get()
            override fun allowsHostTouch() = false
            override fun hostPageAllowsNavigation(host: GlassHostLayout, root: View?) = true
            override fun retainNavigationWithoutNativeSource(selectedIndex: Int) = true
            override fun pauseBackdropWork(host: View) = !host.isShown || !host.hasWindowFocus()
            override fun surfaceTintFraction() = tintFraction
        }
        private val adapter = object : TargetAdapter {
            override val key = "wechat-launcher-actions"
            override val ownsHostLayout = true
            override val ownsNavigationDrawing = true
            override val managesHostSiblingOrder = true
            override val skipNavigationSnapshot = true
            override val retainsExistingBackdropRenderNode = true
            override val allowsSystemBackgroundBlur = false
            override val contentAncestorMaxDepth = 1
            private val global = Matrix()
            override fun createNavigationState(context: Context) = state
            override fun normalizeConfig(config: GlassConfig) = panelConfig()
            override fun liveBackdropTransform(parent: View, host: View, out: Matrix): Boolean {
                out.reset()
                global.reset()
                parent.transformMatrixToGlobal(out)
                host.transformMatrixToGlobal(global)
                if (!global.invert(global)) return false
                out.setConcat(global, out)
                return true
            }
        }
        private val panel = GlassHostLayout(context, panelConfig(), 1,
            navigationSource = null, sliderEnabled = false, adapterOverride = adapter,
            managesWindowNavigationInsets = false).apply {
            isClickable = false
            visibility = View.INVISIBLE
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }
        private val appearanceAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            interpolator = PathInterpolator(.2f, 0f, 0f, 1f)
            addUpdateListener { animation ->
                val phase = animation.animatedFraction
                backgroundOpacity = backgroundStart + (backgroundTarget - backgroundStart) * phase
                tintFraction = tintStart + (tintTarget - tintStart) * phase
                applyPanelOpacity()
                panel.invalidate()
            }
        }

        init {
            clipChildren = false
            clipToPadding = false
            header.clipChildren = false
            header.clipToPadding = false
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            addView(panel, LayoutParams(0, 0))
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            current?.let(::place)
        }

        override fun dispatchDraw(canvas: Canvas) {
            if (panelOpacity == 0) return
            if (panelOpacity == 255) {
                super.dispatchDraw(canvas)
                return
            }
            // A partially transparent View can be composited in a layer the
            // size of the lens. Include the normal shadow mask's full extent.
            val inset = GlassHostLayout.PANEL_SHADOW_BLUR_DP * 3.5f * resources.displayMetrics.density
            val left = panel.x + panel.pivotX * (1f - panel.scaleX)
            val top = panel.y + panel.pivotY * (1f - panel.scaleY)
            val save = canvas.saveLayerAlpha(
                left - inset * panel.scaleX, top - inset * panel.scaleY,
                left + (panel.width + inset) * panel.scaleX, top + (panel.height + inset) * panel.scaleY,
                panelOpacity,
            )
            super.dispatchDraw(canvas)
            canvas.restoreToCount(save)
        }

        override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
            super.onWindowFocusChanged(hasWindowFocus)
            if (hasWindowFocus) sceneResume.wake(panel) else sceneResume.suspend()
        }

        override fun onVisibilityAggregated(isVisible: Boolean) {
            super.onVisibilityAggregated(isVisible)
            if (isVisible) sceneResume.wake(panel) else sceneResume.suspend()
        }

        private fun panelConfig() = MATERIAL.apply(config).let {
            if (it.solidBarEnabled) it.copy(solidBarEnabled = false) else it
        }

        fun update(
            config: GlassConfig, box: Box, count: Int, pressed: Boolean, showBackground: Boolean, showTint: Boolean,
            immediately: Boolean,
        ) {
            if (this.config != config) {
                this.config = config
                panel.refreshAdapterDerivedConfig()
            }
            if (this.pressed != pressed) {
                this.pressed = pressed
                val scale = if (pressed) 1f + 4f / 48f else 1f
                animateScale(scale, if (pressed) 100L else 180L)
            }
            val background = if (showBackground) 1f else 0f
            val tint = if (showTint) 1f else 0f
            if (immediately) {
                animator?.cancel()
                animator = null
                origin = null
                target = box
                actionCount = count
                appearanceAnimator.cancel()
                backgroundTarget = background
                backgroundOpacity = background
                tintTarget = tint
                tintFraction = tint
                place(box)
                panel.invalidate()
            } else {
                transition(box, count)
                animateAppearance(background, tint)
            }
            sceneResume.update(panel, source = scene.get())
        }

        private fun animateAppearance(background: Float, tint: Float) {
            if (background == backgroundTarget && tint == tintTarget) return
            appearanceAnimator.cancel()
            backgroundStart = backgroundOpacity
            tintStart = tintFraction
            backgroundTarget = background
            tintTarget = tint
            val distance = maxOf(abs(background - backgroundStart), abs(tint - tintStart))
            appearanceAnimator.duration = (180f * distance).toLong().coerceAtLeast(1L)
            appearanceAnimator.start()
        }

        private fun applyPanelOpacity() {
            val opacity = ((current?.alpha ?: 0f) * backgroundOpacity * 255f).roundToInt()
            if (panelOpacity != opacity) {
                panelOpacity = opacity
                invalidate()
            }
            val visibility = if (panelOpacity > 0) View.VISIBLE else View.INVISIBLE
            if (panel.visibility == visibility) return
            panel.visibility = visibility
            if (visibility == View.INVISIBLE) sceneResume.suspend()
            else sceneResume.update(panel, source = scene.get())
        }

        private fun animateScale(scale: Float, duration: Long) {
            panel.animate().scaleX(scale).scaleY(scale).setDuration(duration).setUpdateListener {
                if (panelOpacity in 1..254) invalidate()
            }.start()
        }

        fun hide(immediately: Boolean = false) {
            sceneResume.suspend()
            if (immediately) {
                if (current == null && target == null && panel.visibility == View.INVISIBLE) return
                animator?.cancel()
                animator = null
                appearanceAnimator.cancel()
                backgroundTarget = backgroundOpacity
                tintTarget = tintFraction
                panel.animate().cancel()
                panel.scaleX = 1f
                panel.scaleY = 1f
                pressed = false
                target = null
                current = null
                origin = null
                actionCount = 0
                applyPanelOpacity()
                return
            }
            val box = target ?: return
            if (pressed) {
                pressed = false
                animateScale(1f, 180L)
            }
            transition(box.copy(alpha = 0f), 0)
        }

        private fun transition(next: Box, count: Int) {
            val previous = target
            if (next == previous && count == actionCount) return
            target = next
            if (previous != null && count == actionCount) {
                // Native position changes during the pull. Move the running
                // morph with the icons instead of restarting it at every frame.
                val motion = animator
                if (motion?.isRunning == true) {
                    origin = origin?.let { from ->
                        from.copy(x = from.x + next.x - previous.x, y = from.y + next.y - previous.y)
                    }
                    drawTransition(motion.animatedFraction)
                } else place(next)
                return
            }
            actionCount = count
            origin = current ?: next.copy(alpha = 0f)
            animator?.cancel()
            animator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 240L
                interpolator = PathInterpolator(.2f, 0f, 0f, 1f)
                addUpdateListener { animation -> drawTransition(animation.animatedFraction) }
                start()
            }
        }

        private fun drawTransition(phase: Float) {
            val from = origin ?: return
            val to = target ?: return
            place(from.interpolate(to, phase))
        }

        private fun place(box: Box) {
            current = box
            val sizeChanged = panel.measuredWidth != box.width || panel.measuredHeight != box.height
            if (sizeChanged) panel.measure(
                MeasureSpec.makeMeasureSpec(box.width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(box.height, MeasureSpec.EXACTLY),
            )
            val moved = panel.left != box.x || panel.top != box.y || panel.width != box.width || panel.height != box.height
            if (moved) panel.layout(box.x, box.y, box.x + box.width, box.y + box.height)
            applyPanelOpacity()
            if (moved) {
                panel.invalidateProjectionCache()
                if (panelOpacity in 1..254) invalidate()
            }
        }

        fun dispose() {
            appearanceAnimator.cancel()
            animator?.cancel()
            panel.animate().cancel()
            if (parent === header) header.removeView(this)
            if (!header.clipChildren) header.clipChildren = originalClip
            if (!header.clipToPadding) header.clipToPadding = originalClipToPadding
        }

        override fun onDetachedFromWindow() {
            appearanceAnimator.cancel()
            backgroundTarget = backgroundOpacity
            tintTarget = tintFraction
            animator?.cancel()
            animator = null
            target = null
            panel.animate().cancel()
            super.onDetachedFromWindow()
        }
    }

    private companion object {
        val MATERIAL = TopBarMaterialPolicy(TopBarRole.ACTION, heightDp = 44f, iconOnly = true, selectedAccent = false)
    }
}
