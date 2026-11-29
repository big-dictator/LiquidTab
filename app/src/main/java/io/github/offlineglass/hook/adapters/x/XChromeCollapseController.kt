package io.github.offlineglass.hook.adapters.x

import android.animation.ValueAnimator
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.accessibility.AccessibilityNodeInfo
import io.github.offlineglass.hook.GlassHostLayout
import io.github.offlineglass.hook.adapters.AdapterBarLayout
import io.github.offlineglass.hook.navigation.EdgeNavigationCollapse
import java.lang.ref.WeakReference
import kotlin.math.abs

/** Per-host, event-driven morph. No tree/DEX scans and no transform of finished glass pixels. */
internal class XChromeCollapseController(host: GlassHostLayout) {
    private val hostRef = WeakReference(host)
    private val policy = XChromeCollapsePolicy()
    private val density = host.resources.displayMetrics.density
    private val slop = ViewConfiguration.get(host.context).scaledTouchSlop
    private var animation: ValueAnimator? = null
    private var target = false
    private var motionProgress = 0f
        private set
    val progress: Float get() = motionProgress.coerceIn(0f, 1f)
    val expanding: Boolean get() = !target
    val morphing: Boolean get() = animation?.isRunning == true || motionProgress != 0f
    val collapsedPanelSize: Int get() = collapsedSize()
    val fullWidth get() = hostRef.get()?.width ?: 0
    val fullHeight get() = hostRef.get()?.height ?: 0
    private var layout: AdapterBarLayout? = null
    private var layoutWidth = -1
    private var layoutHeight = -1
    private var gesture = false
    private var moved = false
    private var downX = 0f
    private var downY = 0f
    private var disposed = false
    private val refreshTask = Runnable { refresh() }

    init {
        host.accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(view: View, info: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(view, info)
                if (progress > 0.001f) {
                    info.className = "android.widget.Button"
                    info.contentDescription = "展开导航栏"
                    info.isClickable = true
                    info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK)
                }
            }
            override fun performAccessibilityAction(view: View, action: Int, arguments: Bundle?): Boolean {
                if (action == AccessibilityNodeInfo.ACTION_CLICK && progress > 0.001f) {
                    expand(); return true
                }
                return super.performAccessibilityAction(view, action, arguments)
            }
        }
    }

    fun requestRefresh() {
        hostRef.get()?.let { host ->
            host.removeCallbacks(refreshTask)
            host.post(refreshTask)
        }
    }

    fun panelLayout(): AdapterBarLayout? = layout
    val panelHeight get() = layout?.mainHeight?.toInt() ?: fullHeight
    private val slots = (0..4).toList()
    private fun collapsedSize(): Int = EdgeNavigationCollapse.compactHeight(
        fullHeight.coerceAtLeast(1).toFloat(), density,
    ).toInt()

    fun refresh() {
        if (disposed) return
        val host = hostRef.get() ?: return
        val eligible = XAdapter.collapseEligible && !host.config.classicNavigation && host.config.enabled &&
            host.rootWindowInsets?.isVisible(WindowInsets.Type.ime()) != true
        val collapse = policy.update(host.config.feedScrollCollapse, eligible,
            XAdapter.nativeChromeVisible, XBottomBarHooks.selectedIndex)
        if (!eligible || !host.hasWindowFocus() || !host.isShown) {
            animation?.cancel(); animation = null
            target = collapse
            motionProgress = if (collapse) 1f else 0f
        } else if (collapse != target) {
            target = collapse
            animation?.cancel()
            animation = EdgeNavigationCollapse.animate(motionProgress, if (collapse) 1f else 0f) {
                motionProgress = it
                applyGeometry()
            }.also { it.start() }
        }
        applyGeometry()
    }

    private fun applyGeometry() {
        val host = hostRef.get() ?: return
        val w = fullWidth
        val h = fullHeight
        if (w <= 0 || h <= 0) return
        if (layoutWidth == w && layoutHeight == h && appliedProgress == motionProgress) return
        layoutWidth = w
        layoutHeight = h
        appliedProgress = motionProgress
        layout = if (motionProgress == 0f) null else
            EdgeNavigationCollapse.anchoredSpringLayout(w, h, collapsedSize(), motionProgress, slots)
        XAdapter.updateFloatingCollapse(host, motionProgress, w, panelHeight)
        host.refreshAnimatedBarGeometry()
        host.invalidateOutline()
    }
    private var appliedProgress = -1f

    private fun expand() {
        policy.expand()
        refresh()
        hostRef.get()?.announceForAccessibility("导航栏已展开")
    }

    fun intercept(event: MotionEvent): Boolean? {
        if (!gesture && progress <= 0.001f && !target) return null
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val bounds = panelLayout()
                if (bounds != null && (event.x !in 0f..bounds.mainWidth ||
                        event.y < fullHeight - panelHeight)) return false
                gesture = true; moved = false; downX = event.rawX; downY = event.rawY
            }
            MotionEvent.ACTION_MOVE -> if (abs(event.rawX-downX) > slop || abs(event.rawY-downY) > slop) moved = true
            MotionEvent.ACTION_UP -> {
                val host = hostRef.get()
                val click = gesture && !moved && host != null &&
                    event.x in 0f..(layout?.mainWidth ?: host.width.toFloat()) &&
                    event.y in (fullHeight - panelHeight).toFloat()..host.height.toFloat()
                gesture = false
                if (click) expand()
            }
            MotionEvent.ACTION_CANCEL -> gesture = false
        }
        return true
    }

    fun dispose() {
        disposed = true
        animation?.cancel(); animation = null
        hostRef.get()?.let { it.removeCallbacks(refreshTask); it.accessibilityDelegate = null }
        hostRef.clear()
    }
}
