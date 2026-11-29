package io.github.offlineglass.hook.adapters.reddit

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.HardwareRenderer
import android.graphics.Rect
import android.graphics.RenderNode
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.FrameLayout
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.hook.GlassHostLayout
import io.github.offlineglass.hook.adapters.AdapterNavigationFrame
import io.github.offlineglass.hook.adapters.AppNavigationState
import io.github.offlineglass.hook.adapters.TargetAdapter
import io.github.offlineglass.hook.topbar.TopBarMaterialPolicy
import io.github.offlineglass.hook.topbar.TopBarRole
import java.lang.reflect.Method

/** Glass lives in the original DrawerLayout content layer. Native Compose owns input. */
internal class RedditTopChrome {
    private var overlay: FrameLayout? = null
    private var controls = emptyList<Control>()
    private var owner: View? = null
    private var config: GlassConfig? = null
    private var rejected = emptyList<Any>()
    private val ownerPosition = IntArray(2)
    private val overlayPosition = IntArray(2)
    var status = "waiting for home controls"; private set
    val ownsVisuals get() = controls.size == 2

    fun bind(
        native: List<RedditSemantics.TopControl>, renderer: RedditSemantics.Binding?,
        drawer: RedditDrawer?, config: GlassConfig,
    ) {
        if (this.config != config) {
            this.config = config
            controls.forEach { it.host.refreshAdapterDerivedConfig() }
        }
        if (native.size != 2 || renderer == null || drawer == null || drawer.showing) return
        val layouts = native.map { it.entry.layout }
        if (controls.map { it.layout } == layouts) {
            controls.zip(native).forEach { (control, item) ->
                if (control.revision != item.revision && control.host.visibility == View.VISIBLE) {
                    runCatching { control.capture(renderer, item.revision) }
                }
            }
            return
        }
        if (layouts == rejected) return
        val bounds = native.map { it.bounds ?: return }
        if (bounds.any { it.width() < it.height() - 2 || it.top < 0 }) return
        val next = mutableListOf<Control>()
        runCatching {
            val scene = renderer.owner
            val manager = scene.javaClass.getMethod("getRectManager").invoke(scene)
            val position = RedditReflection.method(manager.javaClass) {
                it.returnType == Long::class.javaPrimitiveType &&
                    it.parameterTypes.contentEquals(arrayOf(renderer.root.javaClass))
            } ?: error("home control placement contract unavailable")
            scene.getLocationOnScreen(ownerPosition)
            native.forEachIndexed { index, item ->
                val rect = bounds[index]
                val packed = position.invoke(manager, item.entry.layout) as Long
                val dx = rect.left - x(packed) - ownerPosition[0]
                val dy = rect.top - y(packed) - ownerPosition[1]
                val tolerance = (12 * scene.resources.displayMetrics.density).toInt()
                check(packed != UNPLACED && kotlin.math.abs(dx) <= tolerance && kotlin.math.abs(dy) <= tolerance) {
                    "home control placement ${x(packed)},${y(packed)} differs from ${rect.toShortString()}"
                }
                val control = Control(item.entry.layout, rect, scene, manager, position, dx, dy, index == 0)
                next += control
                control.capture(renderer, item.revision)
            }
            val container = overlay ?: object : FrameLayout(drawer.content.context) {
                override fun dispatchTouchEvent(event: android.view.MotionEvent): Boolean = false
            }.apply {
                clipChildren = false
                clipToPadding = false
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                drawer.content.addView(this, FrameLayout.LayoutParams(-1, -1))
                this@RedditTopChrome.overlay = this
            }
            next.forEach { control ->
                check(RedditNativeLayer.bind(control.layout, renderer.root.javaClass, renderer.draw.parameterTypes)) {
                    "home control layer contract unavailable"
                }
                container.addView(control.host, FrameLayout.LayoutParams(control.width, control.height))
            }
            controls.forEach { old ->
                if (old.layout !in layouts) RedditNativeLayer.retire(old.layout)
                old.close()
            }
            controls = next
            owner = scene
            status = "glass search and drawer button bound"
            renderer.invalidateLayers.invoke(null, renderer.root)
            renderer.owner.invalidate()
        }.onFailure { error ->
            next.forEach {
                if (controls.none { old -> old.layout === it.layout }) RedditNativeLayer.clear(it.layout)
                it.close()
            }
            rejected = layouts
            status = "top controls unavailable: ${error.cause ?: error}"
        }
    }

    fun frame(drawer: RedditDrawer?, homeVisible: Boolean) {
        val container = overlay ?: return
        val scene = owner ?: return
        val drawerAlpha = drawer?.chromeFraction ?: 1f
        val top = scene.rootWindowInsets?.getInsets(WindowInsets.Type.statusBars())?.top ?: 0
        val visible = homeVisible && scene.isAttachedToWindow && scene.isShown && drawerAlpha > 0f
        if (visible) {
            scene.getLocationOnScreen(ownerPosition)
            container.getLocationOnScreen(overlayPosition)
        }
        val rowTop = top - overlayPosition[1]
        val search = controls.lastOrNull()
        val searchPosition = if (visible && search != null) search.position() else UNPLACED
        val scrollAlpha = if (search == null || searchPosition == UNPLACED) 0f else {
            val y = y(searchPosition) + ownerPosition[1] - overlayPosition[1] + search.offsetY
            search.restingTop = maxOf(search.restingTop, y)
            val travel = (search.restingTop + search.height - rowTop).coerceAtLeast(1)
            (1f - (search.restingTop - y).coerceAtLeast(0).toFloat() / travel).coerceIn(0f, 1f)
        }
        val alpha = scrollAlpha * drawerAlpha
        controls.forEach { control ->
            val packed = if (alpha <= 0f) UNPLACED else if (control === search) searchPosition else control.position()
            val left = x(packed) + ownerPosition[0] - overlayPosition[0] + control.offsetX + control.centerInset
            val base = y(packed) + ownerPosition[1] - overlayPosition[1] + control.offsetY
            val shifted = (base - (control.height * .18f) * (1f - drawerAlpha)).coerceAtLeast(rowTop.toFloat())
            val show = packed != UNPLACED
            val host = control.host
            if (host.visibility != if (show) View.VISIBLE else View.INVISIBLE) {
                host.visibility = if (show) View.VISIBLE else View.INVISIBLE
            }
            if (!show) return@forEach
            if (host.translationX != left.toFloat()) host.translationX = left.toFloat()
            if (host.translationY != shifted) host.translationY = shifted
            if (host.alpha != alpha) host.alpha = alpha
        }
    }

    fun clear() {
        controls.forEach {
            RedditNativeLayer.clear(it.layout)
            it.close()
        }
        controls = emptyList()
        overlay?.let { (it.parent as? ViewGroup)?.removeView(it) }
        overlay = null
        owner = null
        rejected = emptyList()
        status = "waiting for home controls"
    }

    private inner class Control(
        val layout: Any, bounds: Rect, scene: View, val manager: Any, val position: Method,
        val offsetX: Int, val offsetY: Int, menu: Boolean,
    ) {
        val height = bounds.height()
        val width = if (menu) height else bounds.width()
        val centerInset = (bounds.width() - width) / 2
        // The native search Box applies 8.dp of padding outside its children.
        // Direct child recording starts inside that padding.
        private val artworkInset = if (menu) 0f else
            kotlin.math.round(8f * scene.resources.displayMetrics.density)
        var restingTop = bounds.top
        fun position(): Long = runCatching { position.invoke(manager, layout) as Long }.getOrDefault(UNPLACED)
        var revision: Int? = null
        private var artwork: Bitmap? = null
        private val pending = RenderNode("reddit-top-control-pending")
        private val material = TopBarMaterialPolicy(
            if (menu) TopBarRole.MENU else TopBarRole.SEARCH,
            heightDp = height / scene.resources.displayMetrics.density,
            cornerRadiusPercent = 50f, iconOnly = menu, selectedAccent = false,
        )
        private val state = object : AppNavigationState {
            override fun draw(canvas: Canvas, frame: AdapterNavigationFrame) {
                if (!canvas.isHardwareAccelerated) return
                artwork?.let { canvas.drawBitmap(it, -centerInset.toFloat(), 0f, null) }
            }
            override fun resolveBackdropScene(host: View): View = scene
            override fun backdropSceneViews(content: ViewGroup, hostIndex: Int) = listOf(scene)
            override val allowsSoftwareBackdropCapture get() = false
            override fun pauseBackdropWork(host: View) = !host.isShown || !host.hasWindowFocus()
            override fun pageAllowsNavigation(root: View?) = true
        }
        private val adapter = object : TargetAdapter {
            override val key = if (menu) "reddit-menu" else "reddit-search"
            override val ownsHostLayout = true
            override val ownsNavigationDrawing = true
            override val skipNavigationSnapshot = true
            override val managesHostSiblingOrder = true
            override val allowsSystemBackgroundBlur = false
            override val retainsExistingBackdropRenderNode = true
            override fun createNavigationState(context: Context) = state
            override fun normalizeConfig(config: GlassConfig) = material.apply(config)
            override fun pushedConfig() = this@RedditTopChrome.config?.let(material::apply)
        }
        val host = GlassHostLayout(scene.context, config!!, 1, navigationSource = null,
            sliderEnabled = false, adapterOverride = adapter).apply {
            visibility = View.INVISIBLE
            clipChildren = false
            clipToPadding = false
        }

        fun capture(renderer: RedditSemantics.Binding, revision: Int) {
            // Drawing the direct children preserves the label, icon and badge while
            // excluding the native border, fill and ripple on the control itself.
            val children = RedditLayoutBranch.children(layout)
            check(children.isNotEmpty()) { "native control foreground is unavailable" }
            pending.setPosition(0, 0, width + 2 * centerInset, height)
            val wrapper = renderer.canvasType.getConstructor().newInstance()
            val canvas = pending.beginRecording(width + 2 * centerInset, height)
            try {
                canvas.translate(artworkInset, artworkInset)
                renderer.canvasField.set(wrapper, canvas)
                children.forEach { renderer.draw.invoke(it, wrapper, null) }
            } finally {
                renderer.canvasField.set(wrapper, Canvas())
                pending.endRecording()
            }
            // A retained child display list can be discarded by Compose when the
            // drawer takes focus. Keep immutable foreground pixels across that change.
            artwork = try {
                bitmapSnapshot.invoke(null, pending, width + 2 * centerInset, height) as Bitmap
            } finally {
                pending.discardDisplayList()
            }
            this.revision = revision
            host.invalidate()
        }

        fun close() {
            (host.parent as? ViewGroup)?.removeView(host)
            artwork = null
            pending.discardDisplayList()
        }
    }

    companion object {
        private const val UNPLACED = 9223372034707292159L
        private val bitmapSnapshot by lazy {
            HardwareRenderer::class.java.getDeclaredMethod(
                "createHardwareBitmap", RenderNode::class.java, Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
            ).apply { isAccessible = true }
        }
        private fun x(position: Long) = (position shr 32).toInt()
        private fun y(position: Long) = position.toInt()
    }
}
