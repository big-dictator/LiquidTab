package io.github.offlineglass.hook.adapters.apple_classical

import android.content.Context
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.FrameLayout
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.hook.GlassHostLayout
import io.github.offlineglass.hook.adapters.AdapterNavigationFrame
import io.github.offlineglass.hook.adapters.AppNavigationState
import io.github.offlineglass.hook.adapters.TargetAdapter
import io.github.offlineglass.hook.glassHostBottomMarginPx
import kotlin.math.roundToInt

/** Replaces the main toolbar's draw branch; the real Cast view and overflow still handle touch. */
internal class ClassicalTopBar(private val bottom: GlassHostLayout) {
    private var parentBinding: ClassicalNavigationDraw.Binding? = null
    private var masked: ClassicalNavigationDraw.Binding? = null
    private var wantedLayer = -1
    private var attempts = 0
    private var attemptAt = 0L
    private var panel: GlassHostLayout? = null
    private var scene: View? = null
    private var geometry: ClassicalNavigationSemantics.Toolbar? = null
    private var material: GlassConfig? = null
    private var baseConfig: GlassConfig? = null
    private val cast by lazy { icon("ic_cast") }
    private val more by lazy { icon("ic_more") }
    private val origin = IntArray(2)
    private var visible = false

    fun update(
        binding: ClassicalNavigationDraw.Binding?, row: ClassicalNavigationSemantics.Row?,
        navHeight: Int, playerHeight: Int,
    ) {
        val parent = bottom.parent as? FrameLayout
        val toolbar = row?.toolbar
        if (binding == null || row == null || parent == null || row.detailToolbar) {
            clear()
            return
        }
        val density = bottom.resources.displayMetrics.density
        val status = row.owner.rootWindowInsets?.getInsets(WindowInsets.Type.statusBars())?.top ?: 0
        val safeBottom = (glassHostBottomMarginPx(bottom, bottom.config) + navHeight + playerHeight) / density +
            if (playerHeight > 0) 16f else 8f
        // A transient accessibility miss while switching between main tabs leaves the last
        // verified panel in place until the next verified native toolbar arrives.
        scene = row.owner
        if (toolbar == null) {
            if (visible || row.mainScaffold) {
                ClassicalMainInsets.publish(row.owner, if (visible) status / density else Float.POSITIVE_INFINITY, safeBottom)
            }
            return
        }
        if (binding !== parentBinding || toolbar.layer != wantedLayer) {
            attempts = 0
            attemptAt = 0L
            parentBinding = binding
            wantedLayer = toolbar.layer
        }
        val now = android.os.SystemClock.uptimeMillis()
        if (attempts < 3 && now >= attemptAt) {
            attempts++
            attemptAt = now + 150L
            val current = binding.bindToolbar(toolbar)
            if (current != null && cast != null && more != null && current.setMasked(true)) {
                masked?.setMasked(false)
                masked = current
                attempts = 3
            }
        }
        if (masked == null) {
            ClassicalMainInsets.publish(row.owner, Float.POSITIVE_INFINITY, safeBottom)
            return
        }
        geometry = toolbar
        parent.getLocationOnScreen(origin)
        val face = Rect(toolbar.cast).apply { union(toolbar.overflow) }
        val inset = (5f * density).roundToInt()
        face.inset(inset, inset)
        if (face.isEmpty) return
        val newHeight = face.height() / density
        val changed = baseConfig != bottom.config || material?.barHeight != newHeight
        if (changed) {
            baseConfig = bottom.config
            material = bottom.config.copy(barHeight = newHeight, cornerRadiusPercent = 50f,
                hiddenMask = 0, detachedPublish = false, selectedAccent = false, iconOnly = true)
        }
        val glass = panel ?: create(parent, checkNotNull(material))
        val x = face.left - origin[0]
        val y = face.top - origin[1]
        val params = glass.layoutParams as FrameLayout.LayoutParams
        if (params.width != face.width() || params.height != face.height() ||
            params.leftMargin != x || params.topMargin != y) {
            params.width = face.width()
            params.height = face.height()
            params.leftMargin = x
            params.topMargin = y
            glass.layoutParams = params
        }
        visible = true
        glass.visibility = View.VISIBLE
        if (changed) glass.refreshAdapterDerivedConfig()
        if (ClassicalMainInsets.publish(row.owner, status / density, safeBottom)) {
            masked?.requestScaffoldMeasure()
        }
    }

    private fun create(parent: FrameLayout, config: GlassConfig): GlassHostLayout {
        val state = object : AppNavigationState {
            override fun retainNavigationWithoutNativeSource(selectedIndex: Int) = visible
            override fun hostPageAllowsNavigation(host: GlassHostLayout, root: View?) = visible
            override fun allowsHostTouch() = false
            override fun pauseBackdropWork(host: View) = !visible
            override fun resolveAutoDarkMode(host: View) = bottom.isDarkGlass()
            override fun resolveBackdropScene(host: View) = scene
            override val allowsSoftwareBackdropCapture = false
            override fun draw(canvas: Canvas, frame: AdapterNavigationFrame) {
                val current = geometry ?: return
                val leftX = (current.cast.centerX() - current.cast.left - 5f * frame.density)
                val rightX = (current.overflow.centerX() - current.cast.left - 5f * frame.density)
                val color = if (frame.darkGlass) android.graphics.Color.WHITE else android.graphics.Color.BLACK
                drawIcon(canvas, cast, leftX, frame.height / 2f, 24f * frame.density, color)
                drawIcon(canvas, more, rightX, frame.height / 2f, 24f * frame.density, color)
            }
        }
        val adapter = object : TargetAdapter {
            override val key = "apple_classical_top_actions"
            override val ownsHostLayout = true
            override val ownsNavigationDrawing = true
            override val skipNavigationSnapshot = true
            override val skipBackdropStableDelay = true
            override val panelShadowAlphaScale = .65f
            override fun normalizeConfig(config: GlassConfig) = material ?: config
            override fun pushedConfig() = material
            override fun createNavigationState(context: Context) = state
        }
        return GlassHostLayout(parent.context, config, 1, navigationSource = null,
            sliderEnabled = false, adapterOverride = adapter).also {
            it.isClickable = false
            it.isFocusable = false
            it.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            parent.addView(it, parent.indexOfChild(bottom).coerceAtLeast(0), FrameLayout.LayoutParams(1, 1))
            panel = it
        }
    }

    private fun icon(name: String): Drawable? = runCatching {
        val id = bottom.resources.getIdentifier(name, "drawable", targetSpec.packageName)
        if (id == 0) null else bottom.context.getDrawable(id)?.mutate()
    }.getOrNull()

    private fun drawIcon(canvas: Canvas, icon: Drawable?, x: Float, y: Float, size: Float, color: Int) {
        val half = size / 2f
        icon?.setTint(color)
        icon?.setBounds((x - half).roundToInt(), (y - half).roundToInt(),
            (x + half).roundToInt(), (y + half).roundToInt())
        icon?.draw(canvas)
    }

    fun clear() {
        masked?.setMasked(false)
        masked = null
        scene?.let(ClassicalMainInsets::clear)
        scene = null
        visible = false
        geometry = null
        attempts = 0
        attemptAt = 0L
        parentBinding = null
        panel?.let { (it.parent as? ViewGroup)?.removeView(it) }
        panel = null
    }
}



