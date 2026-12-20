package io.github.offlineglass.hook.adapters.mi_market

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.text.TextPaint
import android.text.TextUtils
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.TextView
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.hook.GlassHostLayout
import io.github.offlineglass.hook.adapters.AdapterNavigationFrame
import io.github.offlineglass.hook.adapters.AppNavigationState
import io.github.offlineglass.hook.adapters.TargetAdapter
import io.github.offlineglass.hook.adapters.home_glass.HomeEdgeColorGradient
import io.github.offlineglass.hook.glasmio.TopGradientView
import io.github.offlineglass.hook.glasmio.statusStripHeight
import io.github.offlineglass.hook.topbar.TopBarChannelHost
import io.github.offlineglass.hook.topbar.TopBarMaterialPolicy
import io.github.offlineglass.hook.topbar.TopBarRole
import kotlin.math.roundToInt

/** The native action bar remains the owner of navigation, search and download state. */
internal class MiMarketUpgradeHeader(
    private val activity: Activity,
    private val scene: () -> View?,
) {
    private data class Actions(
        val bar: ViewGroup, val back: View, val title: TextView,
        val search: View, val download: ViewGroup, val downloadIcon: View,
    ) {
        val visibility = bar.visibility
        fun attached() = bar.isAttachedToWindow && back.isAttachedToWindow && title.isAttachedToWindow &&
            search.isAttachedToWindow && download.isAttachedToWindow && downloadIcon.isAttachedToWindow
    }

    private val material = TopBarMaterialPolicy(TopBarRole.ACTION, iconOnly = true)
    private val metrics get() = activity.resources.displayMetrics
    private fun dp(value: Int) = (value * metrics.density).roundToInt()
    private val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val arrow = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private var actions: Actions? = null
    private val tint = HomeEdgeColorGradient(top = true)
    private val edge = TopGradientView(activity).apply {
        background = tint
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    private var left: GlassHostLayout? = null
    private var right: GlassHostLayout? = null
    private var retryAfter = 0L
    private var safeTop: Int? = null
    private var reported = false
    private val origin = IntArray(2)
    private val ids = HashMap<String, Int>()
    private fun id(name: String) = ids.getOrPut(name) {
        activity.resources.getIdentifier(name, "id", activity.packageName)
    }

    private fun bind(parent: ViewGroup): Actions? {
        val containerId = id("action_bar_container").takeIf { it != 0 } ?: return null
        val bar = (0 until parent.childCount).map { parent.getChildAt(it) }
            .singleOrNull { it.id == containerId } as? ViewGroup ?: return null
        val row = bar.findViewById<View>(id("action_bar")) as? ViewGroup ?: return null
        val descendants = ArrayDeque<View>()
        val controls = HashMap<Int, View>()
        val required = setOf(id("up"), id("action_bar_title"), id("actionbar_search"), id("actionbar_download_view"))
        if (0 in required || required.size != 4) return null
        descendants.add(row)
        var remaining = 128
        while (descendants.isNotEmpty()) {
            val view = descendants.removeLast()
            if (--remaining < 0) return null
            if (view.id in required && controls.put(view.id, view) != null) return null
            if (view is ViewGroup) {
                if (view.childCount > remaining - descendants.size) return null
                for (index in 0 until view.childCount) descendants.add(view.getChildAt(index))
            }
        }
        val back = controls[id("up")] ?: return null
        val title = controls[id("action_bar_title")] as? TextView ?: return null
        val search = controls[id("actionbar_search")] ?: return null
        val download = controls[id("actionbar_download_view")] as? ViewGroup ?: return null
        val icon = download.findViewById<View>(id("iv_download_main")) ?: return null
        if (search.parent !== download.parent || !back.isClickable || !search.isClickable ||
            !download.isClickable || title.text.isNullOrBlank()) return null
        return Actions(bar, back, title, search, download, icon)
    }

    fun clipOwner(root: ViewGroup): ViewGroup? =
        (actions?.bar?.parent as? ViewGroup)?.takeIf { it === root.parent }

    /** Returns the first safe window Y for native notices and list content. */
    fun update(root: ViewGroup, config: GlassConfig): Int? {
        val parent = root.parent as? FrameLayout ?: return null
        val host = parent.parent as? FrameLayout ?: return null
        if (actions?.attached() != true || actions?.bar?.parent !== parent) {
            val now = android.os.SystemClock.uptimeMillis()
            if (now < retryAfter) return safeTop
            val next = bind(parent)
            if (next == null) {
                if (!reported) {
                    Log.w("LiquidTabMarketBinding", "Missing or ambiguous upgrade action bar controls")
                    root.postInvalidateDelayed(250L)
                }
                reported = true
                retryAfter = now + 250L
                return safeTop
            }
            actions = next
            reported = false
            invalidate()
        }
        val native = actions ?: return null
        if (native.bar.visibility != View.INVISIBLE) native.bar.visibility = View.INVISIBLE
        if (edge.parent !== host) {
            (edge.parent as? ViewGroup)?.removeView(edge)
            host.addView(edge, host.indexOfChild(parent) + 1, FrameLayout.LayoutParams(1, 1))
        }
        val leading = left ?: createButton(host, config, true).also { left = it }
        val trailing = right ?: createButton(host, config, false).also { right = it }
        val insets = root.rootWindowInsets?.getInsets(WindowInsets.Type.statusBars() or WindowInsets.Type.displayCutout())
        host.getLocationInWindow(origin)
        val top = ((insets?.top ?: dp(28)) - origin[1]).coerceAtLeast(0) + dp(4)
        val height = dp(40)
        val start = dp(16) + (insets?.left ?: 0)
        val end = host.width - dp(16) - (insets?.right ?: 0)
        val rightWidth = minOf(dp(88), (end - start) / 3)
        titlePaint.textSize = 16f * metrics.scaledDensity
        titlePaint.typeface = native.title.typeface
        val title = native.title.text.toString()
        val width = minOf(dp(50) + titlePaint.measureText(title).roundToInt(), end - start - rightWidth - dp(8))
        if (leading.contentDescription != title) {
            leading.contentDescription = title
            leading.invalidate()
        }
        position(leading, start, top, width, height)
        position(trailing, end - rightWidth, top, rightWidth, height)
        tint.setDark(activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
            Configuration.UI_MODE_NIGHT_YES)
        val edgeHeight = if (config.topGradientBlurEnabled) statusStripHeight(host, origin[1])
            else top + height
        position(edge, 0, 0, host.width, edgeHeight)
        safeTop = origin[1] + top + height + dp(8)
        return safeTop
    }

    // Sync after viewport binding so a replaced list never supplies the previous page's scene.
    fun updateBlur(config: GlassConfig) {
        if (edge.isAttachedToWindow) edge.updateBlur(config.topGradientBlurEnabled, scene())
    }

    private fun position(view: View, x: Int, y: Int, width: Int, height: Int) {
        val params = view.layoutParams as FrameLayout.LayoutParams
        if (params.leftMargin == x && params.topMargin == y && params.width == width && params.height == height) return
        params.gravity = Gravity.TOP or Gravity.LEFT
        params.leftMargin = x
        params.topMargin = y
        params.width = width.coerceAtLeast(1)
        params.height = height
        view.layoutParams = params
    }

    private fun createButton(host: FrameLayout, config: GlassConfig, leading: Boolean): GlassHostLayout {
        val state = object : AppNavigationState {
            override val allowsSoftwareBackdropCapture = false
            override fun resolveBackdropScene(host: View) = scene()
            override fun backdropSceneViews(content: ViewGroup, hostIndex: Int) = listOfNotNull(scene())
            override fun skipLiveBackdrop(selectedIndex: Int) = scene() == null
            override fun retainNavigationWithoutNativeSource(selectedIndex: Int) = true
            override fun hostPageAllowsNavigation(host: GlassHostLayout, root: View?) = actions != null
            override fun suppressRedrawnSource() = false
            override fun resolveSelectedIndex(source: ViewGroup?, slotCount: Int) = 0
            override fun performTap(host: View, source: ViewGroup?, index: Int, slotCount: Int): Boolean {
                val native = actions?.takeIf { it.attached() } ?: return false
                val target = if (leading) native.back else if (index == 0) native.search else native.download
                return target.isEnabled && target.visibility == View.VISIBLE && target.performClick()
            }
            override fun draw(canvas: Canvas, frame: AdapterNavigationFrame) {
                val native = actions ?: return
                if (leading) drawTitle(canvas, frame, native.title.text.toString())
                else {
                    drawIcon(canvas, native.search, frame.width * .25f, frame.height * .5f)
                    val artwork = native.downloadIcon.parent as? View ?: native.downloadIcon
                    drawIcon(canvas, artwork, frame.width * .75f, frame.height * .5f)
                }
            }
        }
        val adapter = object : TargetAdapter {
            override val key = if (leading) "mi-market-upgrade-back" else "mi-market-upgrade-actions"
            override val ownsNavigationDrawing = true
            override val ownsNavigationTap = true
            override val actionOnlyIndices = if (leading) setOf(0) else setOf(0, 1)
            override val managesHostSiblingOrder = true
            override val ownsHostLayout = true
            override val skipNavigationSnapshot = true
            override val skipBackdropStableDelay = true
            override val allowsSystemBackgroundBlur = false
            override val outerPanelPressScale = 1.06f
            override fun normalizeConfig(config: GlassConfig) = material.apply(config)
            override fun createNavigationState(context: Context) = state
        }
        return TopBarChannelHost.createPanel(activity, material.apply(config), if (leading) 1 else 2,
            sliderEnabled = false, adapterOverride = adapter, isChannel = false).apply {
            forceHasOverlappingRendering(false)
            if (!leading) contentDescription = "搜索、下载管理"
            isClickable = true
            elevation = 0f
            host.addView(this, FrameLayout.LayoutParams(1, 1))
        }
    }

    private fun drawTitle(canvas: Canvas, frame: AdapterNavigationFrame, text: String) {
        val d = frame.density
        val cy = frame.height / 2f
        arrow.color = if (frame.darkGlass) Color.WHITE else 0xFF242424.toInt()
        arrow.strokeWidth = 2f * d
        canvas.drawLine(21*d, cy-7*d, 14*d, cy, arrow)
        canvas.drawLine(14*d, cy, 21*d, cy+7*d, arrow)
        titlePaint.color = arrow.color
        val label = TextUtils.ellipsize(text, titlePaint, (frame.width - 46*d).coerceAtLeast(0f), TextUtils.TruncateAt.END)
        canvas.drawText(label, 0, label.length, 32*d, cy - (titlePaint.ascent() + titlePaint.descent())/2f, titlePaint)
    }

    private fun drawIcon(canvas: Canvas, view: View, x: Float, y: Float) {
        if (view.width <= 0 || view.height <= 0) return
        val save = canvas.save()
        val scale = dp(23).toFloat() / view.height
        canvas.translate(x, y)
        canvas.scale(scale, scale)
        canvas.translate(-view.width / 2f, -view.height / 2f)
        view.draw(canvas)
        canvas.restoreToCount(save)
    }

    fun invalidate() {
        left?.postInvalidateOnAnimation()
        right?.postInvalidateOnAnimation()
    }

    fun restore() {
        (edge.parent as? ViewGroup)?.removeView(edge)
        actions?.let { it.bar.visibility = it.visibility }
        actions = null
        safeTop = null
        retryAfter = 0L
        reported = false
        left?.let { (it.parent as? ViewGroup)?.removeView(it) }
        right?.let { (it.parent as? ViewGroup)?.removeView(it) }
        left = null
        right = null
    }
}
