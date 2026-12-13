package io.github.offlineglass.hook.adapters.systemui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.RenderNode
import android.graphics.drawable.Animatable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import io.github.offlineglass.config.ControlCenterStack
import io.github.offlineglass.config.ControlCenterExpandedCardMetrics
import io.github.offlineglass.hook.compat.XC_MethodHook
import java.lang.ref.WeakReference
import java.lang.reflect.Proxy
import java.util.WeakHashMap
import kotlin.math.roundToInt

/** Supplies real tile actions and callbacks to the two presentations of a stack. */
internal object SystemUiControlStacks {
    data class Member(val record: Any, val tile: Any, val openFusion: (() -> Unit)? = null)
    interface Subscription {
        fun bind(button: TileButton)
        fun performClick(view: View)
        fun close()
    }
    data class Group(val model: ControlCenterStack, val radius: Float, val maxRadius: Float, val tiles: List<Member>)
    internal data class State(val raw: Any, val token: SystemUiStackArtwork.Token,
        val name: CharSequence, val detail: CharSequence, val value: Int)
    private val main = Handler(Looper.getMainLooper())

    class Api(private val loader: ClassLoader, private val record: Class<*>, private val palettes: Lazy<SystemUiPanelPalette.Palettes>) {
        private val window = loader.loadClass("miui.systemui.controlcenter.windowview.ControlCenterWindowViewImpl")
        private val tile = loader.loadClass("com.android.systemui.plugins.qs.QSTile")
        private val callback = loader.loadClass("com.android.systemui.plugins.qs.QSTile\$Callback")
        private val state = loader.loadClass("com.android.systemui.plugins.qs.QSTile\$State")
        private val icon = loader.loadClass("com.android.systemui.plugins.qs.QSTile\$Icon")
        private val getTile = SystemUiMemberContract.unique(record, "getTile", tile)
        private val getState = SystemUiMemberContract.unique(tile, "getState", state)
        private val copyState = SystemUiMemberContract.unique(state, "copy", state)
        private val artwork = SystemUiStackArtwork(loader, state, icon)
        private val click = SystemUiMemberContract.unique(tile, "click", Void.TYPE)
        private val listen = SystemUiMemberContract.unique(tile, "setListening", Void.TYPE, Any::class.java, Boolean::class.javaPrimitiveType)
        private val addCallback = SystemUiMemberContract.unique(tile, "addCallback", Void.TYPE, callback)
        private val removeCallback = SystemUiMemberContract.unique(tile, "removeCallback", Void.TYPE, callback)
        private val onState = SystemUiMemberContract.unique(callback, "onStateChanged", Void.TYPE, state)
        private val label = state.getField("label").also { require(it.type == CharSequence::class.java) }
        private val secondaryLabel = state.getField("secondaryLabel").also { require(it.type == CharSequence::class.java) }
        private val value = state.getField("state").also { require(it.type == Int::class.javaPrimitiveType) }

        val route = runCatching { SystemUiStackRoute(loader, window) }
            .onFailure { SystemUiGlass.diagnostic("stack secondary route: ${it.message}") }.getOrNull()
        val motion = runCatching { SystemUiStackMotion(loader) }
            .onFailure { SystemUiGlass.diagnostic("stack animation binding: ${it.message}") }.getOrNull()
        var tileDetails: SystemUiStackTileRoute? = null
            private set

        fun installTileDetails(loader: ClassLoader, hooks: MutableList<XC_MethodHook.Unhook>) {
            val panels = route ?: return
            val installed = mutableListOf<XC_MethodHook.Unhook>()
            runCatching {
                tileDetails = SystemUiStackTileRoute(loader, panels, record, tile).also { it.install(installed) }
                hooks.addAll(installed)
            }.onFailure {
                installed.forEach { handle -> handle.unhook() }
                SystemUiGlass.diagnostic("stack tile details: ${it.message}")
            }
        }

        init {
            require(FrameLayout::class.java.isAssignableFrom(window) && tile.isInterface && callback.isInterface)
        }

        fun parent(recycler: View): FrameLayout? {
            val container = recycler.parent as? View ?: return null
            val id = recycler.resources.getIdentifier("main_panel_container", "id", "miui.systemui.plugin")
            return (container.parent as? FrameLayout)?.takeIf { id != 0 && container.id == id && window.isInstance(it) }
        }

        fun isTileHolder(view: View): Boolean {
            if (view.id == View.NO_ID || view.resources.getResourcePackageName(view.id) != "miui.systemui.plugin") return false
            val name = view.resources.getResourceEntryName(view.id)
            return name == "qs_tile" || name == "big_tile"
        }

        fun model(record: Any) = getTile.invoke(record)?.takeIf(tile::isInstance)
        fun colors() = palettes.value.current()
        private val cardIcon by lazy(LazyThreadSafetyMode.NONE) {
            runCatching {
                val card = loader.loadClass("miui.systemui.controlcenter.qs.tileview.QSCardItemView")
                val iconView = loader.loadClass("miui.systemui.controlcenter.qs.tileview.QSCardItemIconView")
                require(ViewGroup::class.java.isAssignableFrom(iconView))
                SystemUiMemberContract.unique(card, "getIcon", iconView)
            }.onFailure { SystemUiGlass.diagnostic("stack icon context: ${it.message}") }.getOrNull()
        }
        fun artwork(holder: View): SystemUiStackArtwork.Presenter {
            val view = SystemUiControlGeometry.tileImage(holder) ?: cardIcon?.takeIf {
                it.declaringClass.isInstance(holder)
            }?.let { runCatching { it.invoke(holder) as? View }.getOrNull() }
            val context = holder.context
            return artwork.Presenter(context, view?.context ?: context.applicationContext ?: context)
        }

        private fun snapshot(raw: Any): State {
            val status = value.getInt(raw)
            val subtitle = secondaryLabel.get(raw) as? CharSequence
            return State(raw, artwork.token(raw, status), label.get(raw) as? CharSequence ?: "",
                subtitle?.takeIf { it.isNotBlank() } ?: when (status) { 2 -> "已开启"; 1 -> "已关闭"; else -> "不可用" }, status)
        }

        internal inner class Connection(private val tile: Any, onUpdate: () -> Unit) : Subscription {
            private var attached = true
            private val observer: Any = Proxy.newProxyInstance(callback.classLoader, arrayOf(callback)) { self, method, args ->
                when {
                    method == onState -> {
                        val stateCopy = args?.firstOrNull()?.let { runCatching { copyState.invoke(it) }.getOrNull() }
                        if (stateCopy != null) main.post {
                            if (attached) {
                                val next = runCatching { snapshot(stateCopy) }.getOrNull()
                                if (next != null) {
                                    current = next
                                    onUpdate()
                                }
                            }
                        }
                        null
                    }
                    method.name == "equals" -> self === args?.firstOrNull()
                    method.name == "hashCode" -> System.identityHashCode(self)
                    method.name == "toString" -> "LiquidTab tile state listener"
                    method.returnType == Int::class.javaPrimitiveType -> 0
                    method.returnType == Boolean::class.javaPrimitiveType -> false
                    else -> null
                }
            }
            private var current = runCatching { getState.invoke(tile)?.let { copyState.invoke(it) }?.let(::snapshot) }.getOrNull()
            init {
                try {
                    addCallback.invoke(tile, observer)
                    listen.invoke(tile, observer, true)
                } catch (failure: Exception) {
                    close()
                    throw failure
                }
            }

            override fun bind(button: TileButton) { button.update(current) }
            override fun performClick(view: View) {
                if (!attached || current?.value == 0) return
                view.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                runCatching { click.invoke(tile) }.onFailure { SystemUiGlass.diagnostic("stack tile action: ${it.message}") }
            }

            override fun close() {
                if (!attached) return
                attached = false
                runCatching { removeCallback.invoke(tile, observer) }
                runCatching { listen.invoke(tile, observer, false) }
            }
        }
    }

    private fun Context.dp(value: Int) = (resources.displayMetrics.density * value).roundToInt()
    private fun shape(radius: Float, color: Int) =
        GradientDrawable().apply { cornerRadius = radius; setColor(color) }

    private fun placeDetailContent(chip: View, labels: View, geometry: ControlCenterStack.Companion.DetailInsets,
        direction: Int) {
        (chip.layoutParams as FrameLayout.LayoutParams).setMargins(geometry.chip, geometry.chip, geometry.chip, 0)
        val rtl = direction == View.LAYOUT_DIRECTION_RTL
        val left = if (rtl) geometry.labelEnd else geometry.labelStart
        val right = if (rtl) geometry.labelStart else geometry.labelEnd
        (labels.layoutParams as FrameLayout.LayoutParams).setMargins(left, 0, right, geometry.labelBottom)
    }

    internal fun verifyDetailPlacement(context: Context): Int {
        var cases = 0
        for (direction in listOf(View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL)) {
            for (wide in listOf(false, true)) {
                val card = FrameLayout(context).apply { layoutDirection = direction }
                val chip = View(context)
                val labels = TextView(context).apply { text = "省电模式" }
                card.addView(chip, FrameLayout.LayoutParams(174, 174, Gravity.TOP or Gravity.START))
                card.addView(labels, FrameLayout.LayoutParams(-1, -2, if (wide) Gravity.CENTER_VERTICAL else Gravity.BOTTOM))
                val width = if (wide) 1069 else 515
                for (height in if (wide) listOf(239, 251) else listOf(515)) {
                    val geometry = ControlCenterStack.detailInsets(wide, height, 174, 43, 37)
                    placeDetailContent(chip, labels, geometry, direction)
                    card.forceLayout()
                    card.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
                    card.layout(0, 0, width, height)
                    val rtl = direction == View.LAYOUT_DIRECTION_RTL
                    check(chip.top == geometry.chip && (if (rtl) width - chip.right else chip.left) == geometry.chip)
                    check((if (rtl) width - labels.right else labels.left) == geometry.labelStart)
                    check((if (rtl) labels.left else width - labels.right) == geometry.labelEnd)
                    if (wide) check(if (rtl) labels.right < chip.left else labels.left > chip.right)
                    else check(height - labels.bottom == geometry.labelBottom)
                    cases++
                }
            }
        }
        return cases
    }

    private class DetailFill(private val owner: View, color: Int) : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
        private val baseAlpha = paint.alpha
        override fun draw(canvas: Canvas) {
            SystemUiGlass.stackDetailContour(owner)?.let { canvas.drawPath(it, paint) }
        }
        override fun setAlpha(alpha: Int) { paint.alpha = baseAlpha * alpha / 255; invalidateSelf() }
        override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter; invalidateSelf() }
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    internal class TileButton(context: Context, private val detail: Boolean, private val wide: Boolean,
        private var artwork: SystemUiStackArtwork.Presenter, private val controlKey: String, private val mini: Boolean = false,
        private val chipSide: Int = 0) : FrameLayout(context) {
        internal val chip = ImageView(context)
        private val name = if (detail) TextView(context) else null
        private val status = if (detail) TextView(context) else null
        private val labels = if (detail) LinearLayout(context) else null
        private var glyphToken: SystemUiStackArtwork.Token? = null
        private var glyph: SystemUiStackArtwork.Glyph? = null
        private val matrix = Matrix()
        private val inset = context.dp(ControlCenterStack.DETAIL_CONTENT_INSET_DP)
        private val labelGap = context.dp(ControlCenterStack.DETAIL_LABEL_GAP_DP)
        init {
            chip.scaleType = ImageView.ScaleType.FIT_CENTER
            chip.clipToOutline = mini
            addView(chip, if (detail) LayoutParams(chipSide, chipSide,
                Gravity.TOP or Gravity.START) else LayoutParams(-1, -1))
            if (detail) {
                val labels = checkNotNull(labels)
                val name = checkNotNull(name)
                val status = checkNotNull(status)
                labels.orientation = LinearLayout.VERTICAL
                name.setTextColor(Color.WHITE)
                name.textSize = 15f
                name.setTypeface(null, android.graphics.Typeface.BOLD)
                status.setTextColor(0xccffffff.toInt())
                status.textSize = 12f
                for (label in listOf(name, status)) {
                    label.includeFontPadding = false
                    label.maxLines = 1
                    label.ellipsize = TextUtils.TruncateAt.END
                    label.gravity = if (wide) Gravity.START else Gravity.END
                    labels.addView(label)
                }
                addView(labels, LayoutParams(-1, -2, if (wide) Gravity.CENTER_VERTICAL else Gravity.BOTTOM))
            }
            foreground = RippleDrawable(ColorStateList.valueOf(0x30ffffff), null,
                if (detail) DetailFill(this, Color.WHITE) else shape(context.dp(100).toFloat(), Color.WHITE))
        }
        private val circle = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(0x38ffffff)
            chip.background = this
        }
        fun showFusion() {
            val id = resources.getIdentifier("ic_device_center_detail_item", "drawable", "miui.systemui.plugin")
            if (id != 0) {
                val art = context.getDrawable(id)?.mutate() ?: return
                art.setTint(Color.WHITE)
                val bounds = if (mini) runCatching {
                    io.github.offlineglass.rendering.StaticTileGlyph.measureBounds(art)
                }.getOrNull() else null
                glyph = SystemUiStackArtwork.Glyph(art, .5f, bounds, false)
                chip.setImageDrawable(art)
                fitGlyph(if (detail) chipSide else minOf(width, height))
            }
            contentDescription = "融合设备中心"
            name?.text = contentDescription
            status?.visibility = View.GONE
        }
        private var paintedToken: SystemUiStackArtwork.Token? = null
        fun refreshArtwork(next: SystemUiStackArtwork.Presenter) {
            artwork = next
            glyphToken = null
            paintedToken = null
        }
        fun update(state: State?) {
            if (paintedToken != state?.token) {
                paintedToken = state?.token
                circle.setColor(if (state?.value == 2) {
                    runCatching { artwork.activeColor(controlKey, state.raw) }.getOrDefault(0xff3383f5.toInt())
                } else 0x38ffffff)
            }
            if (state != null && glyphToken != state.token) {
                val next = runCatching { artwork.glyph(controlKey, state.token, glyphToken, isShown && isAttachedToWindow) }
                    .onFailure { SystemUiGlass.diagnostic("stack glyph draw: ${it.javaClass.simpleName}") }.getOrNull()
                if (next != null) {
                    (glyph?.drawable as? Animatable)?.stop()
                    glyph = next
                    glyphToken = state.token
                    chip.setImageDrawable(next.drawable)
                    fitGlyph(if (detail) chipSide else minOf(width, height))
                    if (next.animate) (next.drawable as? Animatable)?.start()
                }
            }
            val value = state?.value ?: 0
            if (detail) {
                val title = state?.name ?: ""
                val subtitle = state?.detail ?: ""
                if (name?.text != title) name?.text = title
                if (status?.text != subtitle) status?.text = subtitle
            }
            contentDescription = state?.let { "${it.name}，${it.detail}" }
            isEnabled = value != 0
        }
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            if (detail) {
                val geometry = ControlCenterStack.detailInsets(wide, MeasureSpec.getSize(heightMeasureSpec),
                    chipSide, inset, labelGap)
                placeDetailContent(chip, checkNotNull(labels), geometry, layoutDirection)
            }
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        }
        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            if (!detail) fitGlyph(minOf(w, h))
        }

        private fun fitGlyph(diameter: Int) {
            val art = glyph ?: return
            val opaque = art.visibleBounds
            val width = art.drawable.intrinsicWidth
            val height = art.drawable.intrinsicHeight
            if (mini && opaque != null && width > 0 && height > 0) {
                fitMini(chip, matrix, diameter, opaque, width, height)
            } else {
                chip.scaleType = ImageView.ScaleType.FIT_CENTER
                val fraction = if (mini) ControlCenterStack.MINI_GLYPH_FRACTION else art.ratio
                val padding = (diameter * (1f - fraction) * .5f).roundToInt()
                chip.setPadding(padding, padding, padding, padding)
            }
        }

        override fun onDetachedFromWindow() {
            (glyph?.drawable as? Animatable)?.stop()
            super.onDetachedFromWindow()
        }
    }

    private fun fitMini(chip: ImageView, matrix: Matrix, diameter: Int, ink: RectF, width: Int, height: Int) {
        val scale = diameter * ControlCenterStack.MINI_GLYPH_FRACTION /
            maxOf(ink.width() * width, ink.height() * height)
        matrix.setScale(scale, scale)
        matrix.postTranslate(diameter * .5f - ink.centerX() * width * scale,
            diameter * .5f - ink.centerY() * height * scale)
        chip.setPadding(0, 0, 0, 0)
        chip.scaleType = ImageView.ScaleType.MATRIX
        chip.imageMatrix = matrix
    }

    internal class Grid(context: Context, private val compact: Boolean, private val motion: SystemUiStackMotion? = null,
        private val detailStack: ControlCenterStack? = null) :
        ViewGroup(context) {
        var visibilityChanged: ((Boolean) -> Unit)? = null
        var resourcesChanged: (() -> Unit)? = null
        override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
            super.onConfigurationChanged(newConfig)
            resourcesChanged?.invoke()
        }
        private var pressing = false

        override fun dispatchTouchEvent(event: MotionEvent): Boolean {
            if (compact) when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    val right = event.x > width / 2f
                    val bottom = event.y > height / 2f
                    pivotX = if (right) 0f else width.toFloat()
                    pivotY = if (bottom) 0f else height.toFloat()
                    pressing = true
                    runCatching { motion?.press(this, if (bottom) -5f else 5f, if (right) 5f else -5f) }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> releasePress()
            }
            return super.dispatchTouchEvent(event)
        }

        fun releasePress(opening: Boolean = false) {
            if (!pressing && !opening) return
            pressing = false
            runCatching { motion?.release(this, opening) }
        }

        override fun onVisibilityAggregated(visible: Boolean) {
            super.onVisibilityAggregated(visible)
            if (!visible && compact) releasePress()
            visibilityChanged?.invoke(visible)
        }
        private val cells = ArrayList<ControlCenterStack.Cell>()
        private val gap = context.dp(ControlCenterStack.DETAIL_GAP_DP)
        private var detailBounds = emptyList<ControlCenterStack.DetailBounds>()
        fun add(view: View, cell: ControlCenterStack.Cell) { cells += cell; addView(view) }

        override fun onMeasure(widthSpec: Int, heightSpec: Int) {
            val width = MeasureSpec.getSize(widthSpec)
            if (compact) {
                val height = MeasureSpec.getSize(heightSpec)
                for (i in cells.indices) {
                    val bounds = ControlCenterStack.primaryBounds(width.toFloat(), height.toFloat(), cells[i])
                    val spec = MeasureSpec.makeMeasureSpec(bounds.size.roundToInt(), MeasureSpec.EXACTLY)
                    getChildAt(i).measure(spec, spec)
                }
                setMeasuredDimension(width, height)
                return
            }
            val detail = checkNotNull(detailStack).detailLayout(width, gap)
            detailBounds = detail.bounds
            for ((i, bounds) in detailBounds.withIndex()) {
                getChildAt(i).measure(MeasureSpec.makeMeasureSpec(bounds.width, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(bounds.height, MeasureSpec.EXACTLY))
            }
            setMeasuredDimension(width, resolveSize(detail.height, heightSpec))
        }
        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            for (i in cells.indices) {
                val child = getChildAt(i)
                val cell = cells[i]
                val bounds = if (compact) ControlCenterStack.primaryBounds(width.toFloat(), height.toFloat(), cell) else null
                val left = bounds?.left?.roundToInt() ?: detailBounds[i].x
                val top = bounds?.top?.roundToInt() ?: detailBounds[i].y
                child.layout(left, top, left + child.measuredWidth, top + child.measuredHeight)
            }
        }
    }

    // ScrollView claims unhandled events inside its child. Make the grid gaps a real
    // tap target too, without intercepting any tile or treating the end of a drag as a tap.
    private class BlankTap(context: Context) : View.OnTouchListener {
        private val slop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
        private var x = 0f
        private var y = 0f
        private var tracking = false
        override fun onTouch(view: View, event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    x = event.x
                    y = event.y
                    tracking = true
                }
                MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> {
                    val dx = event.x - x
                    val dy = event.y - y
                    if (dx * dx + dy * dy > slop * slop) tracking = false
                    if (event.actionMasked == MotionEvent.ACTION_UP) {
                        if (tracking) view.performClick()
                        tracking = false
                    }
                }
                else -> tracking = false
            }
            return true
        }
    }

    private fun View.dismissOnBlankTap(close: () -> Unit) {
        setOnClickListener { close() }
        setOnTouchListener(BlankTap(context))
    }

    private fun View.bindMemberActions(key: String, mini: Boolean, toggle: () -> Unit,
        openStack: (() -> Unit)?, openDetail: () -> Boolean) {
        val supportsDetail = SystemUiStackTileRoute.supports(key)
        if (mini && !supportsDetail) {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            return
        }
        setOnClickListener { if (mini) openStack?.invoke() else toggle() }
        if (supportsDetail || openStack != null) setOnLongClickListener {
            if (!supportsDetail || !openDetail()) openStack?.invoke()
            // A rejected long press must never turn into a toggle on release.
            true
        }
    }

    internal fun verifyStackInput(context: Context): Int {
        val task = java.util.concurrent.FutureTask<Int> {
            var cases = verifyDetailLayers(context)
            for (key in listOf("card:wifi", "tile:bt", "card:cell", "tile:flashlight")) {
                for (mode in 0..2) {
                    val nested = mode == 2
                    val mini = mode == 1
                    val network = key != "tile:flashlight"
                    var action = ""
                    val view = View(context)
                    view.bindMemberActions(key, mini, { action = "toggle" },
                        if (nested) null else ({ action = "stack" })) { action = "detail"; true }
                    view.performClick()
                    check(action == if (!mini) "toggle" else if (network) "stack" else "")
                    action = ""
                    if (view.isLongClickable) view.performLongClick()
                    check(action == if (network) "detail" else if (!nested && !mini) "stack" else "")
                    cases += 2
                }
            }
            val target = Any()
            var valid = true
            var discarded = false
            val parent = SystemUiStackTileRoute.Parent(target, { valid }, { discarded = true })
            check(!parent.canReturn())
            parent.covered = true
            check(parent.canReturn())
            parent.onChildHidden(target)
            check(!discarded)
            valid = false
            check(!parent.canReturn())
            parent.onChildHidden(null)
            check(discarded)
            cases += 5

            var dismissed = 0
            var pressed = 0
            val stack = ControlCenterStack("stack:input", listOf(
                ControlCenterStack.Member("card:wifi"), ControlCenterStack.Member("tile:bt")))
            val grid = Grid(context, false, detailStack = stack).apply { dismissOnBlankTap { dismissed++ } }
            for (cell in stack.secondaryCells()) grid.add(View(context).apply {
                setOnTouchListener { _, event ->
                    if (event.actionMasked == MotionEvent.ACTION_UP) pressed++
                    true
                }
            }, cell)
            val scroll = ScrollView(context).apply { addView(grid) }
            val shade = FrameLayout(context).apply {
                dismissOnBlankTap { dismissed++ }
                addView(scroll, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
                measure(View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(1400, View.MeasureSpec.EXACTLY))
                layout(0, 0, 800, 1400)
            }
            fun gesture(x: Float, y: Float, endY: Float = y, cancel: Boolean = false) {
                val now = SystemClock.uptimeMillis()
                fun send(action: Int, at: Float) {
                    val e = MotionEvent.obtain(now, now + action, action, x, at, 0)
                    try { shade.dispatchTouchEvent(e) } finally { e.recycle() }
                }
                send(MotionEvent.ACTION_DOWN, y)
                if (y != endY) send(MotionEvent.ACTION_MOVE, endY)
                send(if (cancel) MotionEvent.ACTION_CANCEL else MotionEvent.ACTION_UP, endY)
                cases++
            }
            gesture(400f, 100f)
            gesture(400f, 700f)
            check(dismissed == 2)
            gesture(180f, 700f)
            gesture(630f, 700f)
            gesture(400f, 700f, 580f)
            gesture(400f, 100f, 230f)
            gesture(400f, 700f, cancel = true)
            check(dismissed == 2 && pressed == 2)
            cases
        }
        if (Looper.myLooper() == Looper.getMainLooper()) task.run() else main.post(task)
        return task.get(3, java.util.concurrent.TimeUnit.SECONDS)
    }

    private val mounted = WeakHashMap<View, WeakReference<Host.Card>>()

    private fun verifyDetailLayers(context: Context): Int {
        val root = FrameLayout(context)
        val panel = View(context)
        val host = FrameLayout(context)
        val shade = FrameLayout(context)
        val sibling = View(context)
        root.addView(panel)
        root.addView(host)
        root.addView(sibling)
        host.addView(shade)
        val deferred = ArrayList<Runnable>()
        panel.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            retirePage(host, shade) { deferred.add(it) }
            check(root.childCount == 3 && shade.parent === host && shade.visibility == View.INVISIBLE)
        }
        val spec = View.MeasureSpec.makeMeasureSpec(120, View.MeasureSpec.EXACTLY)
        root.measure(spec, spec)
        root.layout(0, 0, 120, 120)
        check(sibling.width == 120)
        val next = FrameLayout(context)
        host.addView(next)
        deferred.single().run()
        check(shade.parent == null && host.parent === root && next.parent === host)
        retirePage(host, next) { deferred.add(it) }
        deferred.last().run()
        check(host.parent == null && root.getChildAt(1) === sibling)

        val chip = ImageView(context).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.BLUE) }
            layout(0, 0, 48, 48)
        }
        val transition = SystemUiStackTileRoute.ChipTransition(chip)
        check(!SystemUiMotion.usesPanelMaterial(transition) && SystemUiMotion.usesPanelMaterial(next))
        val pixels = android.graphics.Bitmap.createBitmap(128, 160, android.graphics.Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(pixels)
            for (w in intArrayOf(48, 80, 128, 80, 48)) {
                val h = w + (w - 48) / 3
                pixels.eraseColor(Color.TRANSPARENT)
                transition.layout(0, 0, w, h)
                transition.draw(canvas)
                check(pixels.getPixel(w / 2, h / 2) == Color.BLUE)
                for (x in intArrayOf(0, w - 1)) for (y in intArrayOf(0, h - 1))
                    check(Color.alpha(pixels.getPixel(x, y)) == 0)
            }
        } finally { pixels.recycle() }
        return 10
    }

    fun hidesNativeChild(parent: Any?, child: View): Boolean {
        val holder = parent as? View ?: return false
        val card = mounted[holder]?.get() ?: return false
        return child !== card.grid
    }

    fun stackTouch(holder: Any?, event: MotionEvent): Boolean? {
        val view = holder as? View ?: return null
        val card = mounted[view]?.get() ?: return null
        return card.grid.dispatchTouchEvent(event)
    }

    fun fit(holder: View) {
        val grid = mounted[holder]?.get()?.grid ?: return
        val width = holder.width
        val height = holder.height
        if (grid.measuredWidth != width || grid.measuredHeight != height || grid.isLayoutRequested) {
            grid.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
        }
        grid.layout(0, 0, width, height)
    }

    fun unmount(holder: View) { mounted[holder]?.get()?.release() }

    // Edit mode releases stacks inside RecyclerView.onLayoutChildren, while
    // the window FrameLayout is iterating its original child count. Hide the
    // finished page now and unlink it only after this traversal has returned.
    private fun retirePage(host: FrameLayout, shade: View, enqueue: (Runnable) -> Unit) {
        if (shade.parent !== host) return
        val root = host.parent as? ViewGroup
        shade.visibility = View.INVISIBLE
        enqueue(Runnable {
            if (shade.parent !== host) return@Runnable
            host.removeView(shade)
            // Another page may have opened in this host before the posted work ran.
            if (root != null && host.parent === root && host.childCount == 0) root.removeView(host)
        })
    }

    class Host(private val api: Api, recycler: ViewGroup) : FrameLayout(recycler.context) {
        private val panel = WeakReference(recycler)
        private val detailChipDiameter = ControlCenterExpandedCardMetrics.buttonDiameter(recycler.resources)
            ?: recycler.context.dp(ControlCenterStack.DETAIL_CHIP_FALLBACK_DP)
        private val cards = LinkedHashMap<View, Card>()
        private var detail: Detail? = null
        private var disposed = false

        init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

        private fun plate(view: View, radius: Float, key: String? = null) {
            view.background = shape(radius, 0x4a283445)
            if (key != null) SystemUiControlGeometry.identify(view, key)
            SystemUiGlass.surface(view, radius = { radius }, secondary = true, controlColors = api.colors())
            SystemUiGlass.preferControllerRadius(view)
        }

        internal inner class Card(private val holder: ViewGroup, val group: Group) :
            View.OnAttachStateChangeListener, View.OnLayoutChangeListener {
            var artwork = api.artwork(holder)
                private set
            val grid = Grid(context, true, api.motion).apply { isClickable = true }
            private val buttons = ArrayList<TileButton>()
            fun sourceChip(index: Int) = buttons.getOrNull(index)?.chip
            fun chipBounds(): List<RectF> = buttons.map { windowBounds(it.chip) }
            val details = ArrayList<TileButton>()
            val connections = ArrayList<Subscription>()
            private val nativeChildren = List(holder.childCount) { index ->
                holder.getChildAt(index).let { it to it.importantForAccessibility }
            }
            private val accessibility = holder.importantForAccessibility
            private val nativeClip = holder.clipToOutline
            private val foreground = holder.foreground

            fun attach() {
                SystemUiControlGeometry.setStackRadiusLimit(grid, group.maxRadius)
                plate(grid, group.radius, group.model.key)
                grid.setOnClickListener { open(this) }
                grid.setOnLongClickListener { open(this) }
                // Place the shared open target underneath the miniatures, so their individual
                // long presses can reach the right record without changing the short tap.
                grid.add(View(context).apply {
                    contentDescription = "打开叠放控件"
                    isFocusable = true
                    setOnClickListener { open(this@Card) }
                    setOnLongClickListener { open(this@Card) }
                }, ControlCenterStack.openCell)
                group.tiles.indices.forEach { index ->
                    val view = TileButton(context, false, false, artwork, group.model.members[index].key,
                        mini = index >= ControlCenterStack.DIRECT)
                    buttons += view
                    view.bindMemberActions(group.model.members[index].key, index >= ControlCenterStack.DIRECT,
                        { connections.getOrNull(index)?.performClick(view) }, { open(this) }) {
                        grid.releasePress()
                        openMember(this, index, view, nested = false)
                    }
                    grid.add(view, ControlCenterStack.primaryCells[index])
                }

                val params = when (holder) {
                    is FrameLayout -> FrameLayout.LayoutParams(0, 0)
                    is LinearLayout -> LinearLayout.LayoutParams(0, 0)
                    else -> error("Unsupported stack holder layout")
                }
                SystemUiGlass.setSurfaceSuppressed(holder, true)
                holder.clipToOutline = false
                holder.foreground = null
                holder.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
                nativeChildren.forEach { (child, _) ->
                    child.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                }
                holder.addOnAttachStateChangeListener(this)
                holder.addOnLayoutChangeListener(this)
                // The holder's native measurement and animation still own its outer bounds.
                holder.addView(grid, params)
                fit(holder)
                grid.visibilityChanged = ::listen
                grid.resourcesChanged = {
                    artwork = api.artwork(holder)
                    buttons.forEach { it.refreshArtwork(artwork) }
                    details.forEach { it.refreshArtwork(artwork) }
                    connections.forEachIndexed { i, connection ->
                        connection.bind(buttons[i])
                        details.getOrNull(i)?.let(connection::bind)
                    }
                }
                if (grid.isShown && grid.windowVisibility == VISIBLE) listen(true)
            }

            fun listen(visible: Boolean) {
                if (!visible) {
                    if (detail?.card === this) return
                    connections.forEach(Subscription::close)
                    connections.clear()
                    return
                }
                if (connections.isNotEmpty()) return
                runCatching {
                    group.tiles.forEachIndexed { index, tile ->
                        val open = tile.openFusion
                        val connection = if (open != null) object : Subscription {
                            override fun bind(button: TileButton) = button.showFusion()
                            override fun performClick(view: View) {
                                view.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                                runCatching(open).onFailure { SystemUiGlass.diagnostic("stack fusion: ${it.message}") }
                            }
                            override fun close() = Unit
                        } else api.Connection(tile.tile) {
                            connections.getOrNull(index)?.let {
                                it.bind(buttons[index])
                                details.getOrNull(index)?.let(it::bind)
                            }
                        }
                        connections += connection
                        connection.bind(buttons[index])
                    }
                }.onFailure {
                    listen(false)
                    SystemUiGlass.diagnostic("stack tile listener: ${it.javaClass.simpleName}")
                }
            }

            override fun onViewAttachedToWindow(view: View) = Unit

            override fun onLayoutChange(view: View, left: Int, top: Int, right: Int, bottom: Int,
                oldLeft: Int, oldTop: Int, oldRight: Int, oldBottom: Int) = fit(view)

            override fun onViewDetachedFromWindow(view: View) {
                listen(false)
                // The RecyclerView may temporarily detach and then reuse this same holder.
                main.post { if (!holder.isAttachedToWindow) release() }
            }

            fun release() {
                if (mounted[holder]?.get() !== this) return
                mounted.remove(holder)
                cards.remove(holder)
                grid.visibilityChanged = null
                grid.resourcesChanged = null
                listen(false)
                runCatching { api.motion?.clean(grid) }
                holder.removeOnAttachStateChangeListener(this)
                holder.removeOnLayoutChangeListener(this)
                if (grid.parent === holder) holder.removeView(grid)
                holder.importantForAccessibility = accessibility
                nativeChildren.forEach { (child, previous) -> child.importantForAccessibility = previous }
                holder.clipToOutline = nativeClip
                holder.foreground = foreground
                SystemUiGlass.setSurfaceSuppressed(holder, false)
            }
        }

        fun mount(view: View, group: Group) {
            if (cards[view]?.group === group) return
            check(!disposed && (view is FrameLayout || view is LinearLayout) && api.isTileHolder(view)) {
                "Unsupported native stack holder"
            }
            val holder = view as ViewGroup
            unmount(holder)
            val card = Card(holder, group)
            cards[holder] = card
            mounted[holder] = WeakReference(card)
            try {
                card.attach()
            } catch (failure: Throwable) {
                card.release()
                throw failure
            }
        }

        private class Detail(val card: Card, val root: FrameLayout, val router: Any, val shade: FrameLayout,
            val content: View, val source: Rect, val sourceChips: List<RectF>) {
            var origin: SystemUiStackTileRoute.Parent? = null
            var animating = false
            var started = false
            var shown = false
            var watcher: Runnable? = null
            var chipMotion: ChipMotion? = null
        }

        // The compact button fits the visible ink; detail uses the plugin's
        // intrinsic size. Animate the glyph inside the moving circle so the two
        // endpoints match even when a theme supplies an asymmetric viewport.
        private class GlyphMotion(val node: RenderNode, private val from: RectF, private val to: RectF) {
            fun update(value: Float) {
                node.translationX = from.left + (to.left - from.left) * value
                node.translationY = from.top + (to.top - from.top) * value
                node.scaleX = (from.width() + (to.width() - from.width()) * value) / node.width
                node.scaleY = (from.height() + (to.height() - from.height()) * value) / node.height
            }

            companion object {
                private fun frame(view: ImageView, width: Int, height: Int): RectF? {
                    val bounds = RectF(view.drawable?.bounds ?: return null)
                    if (bounds.isEmpty || view.width <= 0 || view.height <= 0) return null
                    view.imageMatrix.mapRect(bounds)
                    bounds.offset(view.paddingLeft.toFloat(), view.paddingTop.toFloat())
                    Matrix().apply { setScale(width.toFloat() / view.width, height.toFloat() / view.height) }
                        .mapRect(bounds)
                    return bounds
                }

                fun record(source: ImageView, destination: ImageView): GlyphMotion? {
                    val art = destination.drawable ?: return null
                    val from = frame(source, destination.width, destination.height) ?: return null
                    val to = frame(destination, destination.width, destination.height) ?: return null
                    val node = RenderNode("LiquidTab-StackGlyph")
                    node.setPosition(0, 0, art.bounds.width(), art.bounds.height())
                    node.pivotX = 0f
                    node.pivotY = 0f
                    val canvas = node.beginRecording()
                    try {
                        canvas.translate(-art.bounds.left.toFloat(), -art.bounds.top.toFloat())
                        art.draw(canvas)
                    } finally { node.endRecording() }
                    return GlyphMotion(node, from, to)
                }
            }
        }

        // Record the small native glyph views once. The overlay keeps them above
        // the moving glass cards and outside the card and scroll-view clips.
        private class ChipMotion(private val chips: List<Chip>, private val content: View, private val grid: Grid,
            private val toShade: Matrix, private val collapsedScale: Float) : Drawable(), ViewTreeObserver.OnPreDrawListener {
            class Chip(val source: ImageView, val destination: ImageView, val node: RenderNode,
                val from: RectF, val to: RectF, val glyph: GlyphMotion? = null) {
                val sourceAlpha = source.alpha
                val destinationAlpha = destination.alpha
            }
            private val gridMatrix = Matrix()
            private var observer: ViewTreeObserver? = null

            fun attach(shade: FrameLayout, show: Boolean) {
                setBounds(0, 0, shade.width, shade.height)
                update(if (show) 0f else 1f)
                // MainPanelAnimController fades the whole main container back in before
                // collapse finishes. Only the flying node may own either endpoint.
                for (chip in chips) {
                    chip.source.alpha = 0f
                    chip.destination.alpha = 0f
                }
                shade.overlay.add(this)
                observer = shade.viewTreeObserver.also { it.addOnPreDrawListener(this) }
            }

            override fun onPreDraw(): Boolean {
                // Read Folme after its frame callbacks. The display list only references
                // the nodes; changing their properties does not re-record a full overlay.
                val value = if (kotlin.math.abs(1f - collapsedScale) > .05f)
                    (content.scaleX - collapsedScale) / (1f - collapsedScale) else content.alpha
                update(value.coerceIn(0f, 1f))
                return true
            }

            private fun update(value: Float) {
                // The stock panel also scales while fading in. Sample its current
                // transformation once per frame, not its hidden pose at back press.
                val followGrid = grid.isAttachedToWindow && grid.isLaidOut
                if (followGrid) {
                    gridMatrix.reset()
                    grid.transformMatrixToGlobal(gridMatrix)
                    gridMatrix.postConcat(toShade)
                }
                for (chip in chips) {
                    val from = chip.from
                    val tile = chip.source.parent as? TileButton
                    if (followGrid && tile?.parent === grid && tile.width > 0 && tile.height > 0) {
                        // Compact TileButton.chip fills the tile, including the mini slots.
                        from.set(tile.left.toFloat(), tile.top.toFloat(), tile.right.toFloat(), tile.bottom.toFloat())
                        gridMatrix.mapRect(from)
                    }
                    val to = chip.to
                    val node = chip.node
                    chip.glyph?.update(value)
                    node.translationX = from.left + (to.left - from.left) * value
                    node.translationY = from.top + (to.top - from.top) * value
                    node.scaleX = (from.width() + (to.width() - from.width()) * value) / node.width
                    node.scaleY = (from.height() + (to.height() - from.height()) * value) / node.height
                }
            }

            override fun draw(canvas: Canvas) {
                if (canvas.isHardwareAccelerated) for (chip in chips) canvas.drawRenderNode(chip.node)
            }

            fun remove(shade: FrameLayout) {
                observer?.takeIf { it.isAlive }?.removeOnPreDrawListener(this)
                observer = null
                shade.overlay.remove(this)
                for (chip in chips) {
                    chip.source.alpha = chip.sourceAlpha
                    chip.destination.alpha = chip.destinationAlpha
                    chip.node.discardDisplayList()
                    chip.glyph?.node?.discardDisplayList()
                }
            }

            override fun setAlpha(alpha: Int) = Unit
            override fun setColorFilter(colorFilter: ColorFilter?) = Unit
            override fun getOpacity() = PixelFormat.TRANSLUCENT
        }

        companion object {
            internal fun verifyChipMotion(context: Context): Int {
                val shade = FrameLayout(context).apply { layout(0, 0, 600, 900) }
                val content = View(context)
                val grid = Grid(context, true)
                val source = ImageView(context).apply { alpha = .8f }
                val destination = ImageView(context).apply { alpha = .7f }
                var count = 0
                for (show in listOf(true, false)) {
                    val node = RenderNode("LiquidTab-StackMotionCheck")
                    node.setPosition(0, 0, 100, 100)
                    node.beginRecording().drawColor(Color.WHITE)
                    node.endRecording()
                    val chip = ChipMotion.Chip(source, destination, node,
                        RectF(10f, 20f, 60f, 70f), RectF(110f, 220f, 210f, 320f))
                    val motion = ChipMotion(listOf(chip), content, grid, Matrix(), .5f)
                    val steps = if (show) floatArrayOf(0f, .5f, .25f, 1f) else floatArrayOf(1f, .5f, 0f, .25f)
                    try {
                        motion.attach(shade, show)
                        for (t in steps) {
                            content.scaleX = .5f + .5f * t
                            motion.onPreDraw()
                            check(source.alpha == 0f && destination.alpha == 0f)
                            check(node.translationX == 10f + 100f * t && node.translationY == 20f + 200f * t)
                            check(node.scaleX == content.scaleX && node.scaleY == content.scaleX)
                            count++
                        }
                    } finally { motion.remove(shade) }
                    check(source.alpha == .8f && destination.alpha == .7f && !node.hasDisplayList())
                    count++
                }
                return count + verifyMiniMotion(context)
            }

            private fun verifyMiniMotion(context: Context): Int {
                var checked = 0
                // Full bleed, padded, narrow and offset theme artwork.
                for (bounds in listOf(Rect(0, 0, 100, 100), Rect(22, 22, 78, 78),
                    Rect(32, 4, 68, 96), Rect(8, 15, 68, 60))) {
                    val pixels = android.graphics.Bitmap.createBitmap(100, 100, android.graphics.Bitmap.Config.ARGB_8888)
                    Canvas(pixels).drawRect(bounds, Paint().apply { color = Color.WHITE })
                    val ink = checkNotNull(io.github.offlineglass.rendering.StaticTileGlyph.visibleBounds(pixels))
                    val small = ImageView(context).apply {
                        setImageBitmap(pixels)
                        fitMini(this, Matrix(), 80, ink, drawable.intrinsicWidth, drawable.intrinsicHeight)
                        layout(0, 0, 80, 80)
                    }
                    val large = ImageView(context).apply {
                        scaleType = ImageView.ScaleType.FIT_CENTER
                        setPadding(50, 50, 50, 50)
                        setImageBitmap(pixels)
                        layout(0, 0, 200, 200)
                    }
                    val motion = checkNotNull(GlyphMotion.record(small, large))
                    val node = motion.node
                    try {
                        for (t in floatArrayOf(0f, .25f, .75f, 1f, .5f, 0f)) {
                            motion.update(t)
                            val w = node.width * node.scaleX
                            val h = node.height * node.scaleY
                            val size = maxOf(ink.width() * w, ink.height() * h)
                            val target = maxOf(bounds.width(), bounds.height()).toFloat()
                            check(kotlin.math.abs(size - (140f + (target - 140f) * t)) < .01f)
                            check(kotlin.math.abs(node.translationX + w * ink.centerX() -
                                (100f + (bounds.exactCenterX() - 50f) * t)) < .01f)
                            check(kotlin.math.abs(node.translationY + h * ink.centerY() -
                                (100f + (bounds.exactCenterY() - 50f) * t)) < .01f)
                            checked++
                        }
                    } finally { node.discardDisplayList() }
                }
                return checked
            }
        }

        private fun windowBounds(view: View): RectF {
            val matrix = Matrix()
            view.transformMatrixToGlobal(matrix)
            return RectF(0f, 0f, view.width.toFloat(), view.height.toFloat()).also { matrix.mapRect(it) }
        }

        private fun prepareChipMotion(page: Detail, show: Boolean, collapsedScale: Float) {
            if (!page.shade.isHardwareAccelerated || !page.content.isLaidOut) return
            val toShade = Matrix().also(page.shade::transformMatrixToLocal)
            val visible = Rect()
            val chips = page.card.details.mapIndexedNotNull { index, tile ->
                val chip = tile.chip
                val primary = page.card.sourceChip(index) ?: return@mapIndexedNotNull null
                val source = page.sourceChips.getOrNull(index)?.let(::RectF) ?: return@mapIndexedNotNull null
                if (source.isEmpty || chip.width <= 0 || chip.height <= 0 || !chip.getLocalVisibleRect(visible)) {
                    return@mapIndexedNotNull null
                }
                val destination = windowBounds(chip)
                toShade.mapRect(source)
                toShade.mapRect(destination)
                val node = RenderNode("LiquidTab-StackChip")
                node.setPosition(0, 0, chip.width, chip.height)
                node.pivotX = 0f
                node.pivotY = 0f
                val glyph = if (index >= ControlCenterStack.DIRECT) GlyphMotion.record(primary, chip) else null
                val canvas = node.beginRecording()
                try {
                    if (glyph == null) chip.draw(canvas) else {
                        val outline = android.graphics.Outline().apply { setOval(0, 0, chip.width, chip.height) }
                        node.setOutline(outline)
                        node.setClipToOutline(true)
                        val color = (chip.background as GradientDrawable).color?.defaultColor ?: Color.TRANSPARENT
                        canvas.drawColor(color)
                        canvas.drawRenderNode(glyph.node)
                    }
                } finally { node.endRecording() }
                ChipMotion.Chip(primary, chip, node, source, destination, glyph)
            }
            if (chips.isEmpty()) return
            val motion = ChipMotion(chips, page.content, page.card.grid, toShade, collapsedScale)
            try {
                motion.attach(page.shade, show)
                page.chipMotion = motion
            } catch (error: Throwable) {
                motion.remove(page.shade)
                throw error
            }
        }

        private class RoutedPage(host: Host, page: Detail) : SystemUiStackRoute.Page {
            private val hostRef = WeakReference(host)
            private val pageRef = WeakReference(page)

            override fun prepare(panel: Any): Boolean {
                val host = hostRef.get() ?: return false
                val page = pageRef.get() ?: return false
                return host.prepareDetail(page, panel)
            }

            override fun cancelPrepare() {
                val page = pageRef.get() ?: return
                if (!page.shown) hostRef.get()?.finishDetail(page)
                else if (page.shade.visibility == VISIBLE) page.origin?.covered = false
            }

            override fun animate(show: Boolean, complete: () -> Unit) {
                val host = hostRef.get()
                val page = pageRef.get()
                if (host == null || page == null || host.detail !== page) complete()
                else host.animateDetail(page, show, complete)
            }

            override fun finish(next: Any?) {
                val host = hostRef.get() ?: return
                val page = pageRef.get() ?: return
                if (page.origin?.covered == true && host.api.tileDetails?.isDetail(next) == true) {
                    page.shade.visibility = INVISIBLE
                    page.shade.clearFocus()
                } else host.finishDetail(page)
            }
            override fun shown() {
                pageRef.get()?.let {
                    it.origin?.covered = false
                    it.shown = true
                    it.shade.requestFocus()
                }
            }
            override fun isAnimating() = pageRef.get()?.animating == true
            override fun back(event: KeyEvent) = hostRef.get()?.handleBack(event)
        }

        private fun openMember(card: Card, index: Int, button: TileButton, nested: Boolean): Boolean {
            val action = api.tileDetails ?: return false
            if (disposed || !button.isShown || card.connections.getOrNull(index) == null) return false
            val page = detail
            if (nested) {
                if (page == null || page.card !== card || !page.shown || page.animating) return false
                return action.open(page.router, card.group, index, button, page.origin ?: return false)
            }
            if (page != null) return false
            val root = panel.get()?.let(api::parent) ?: return false
            val router = runCatching { api.route?.owner(root) }.getOrNull() ?: return false
            return action.open(router, card.group, index, button, null)
        }

        private fun open(card: Card): Boolean {
            if (disposed || detail != null) return false
            val owner = panel.get() ?: return false
            val root = api.parent(owner) ?: return false
            val route = api.route ?: return false
            return runCatching {
                val source = IntArray(2)
                card.grid.getLocationInWindow(source)
                val page = makeDetail(card, root, route.owner(root),
                    Rect(source[0], source[1], source[0] + card.grid.width, source[1] + card.grid.height),
                    card.chipBounds())
                detail = page
                route.enter(page.router, RoutedPage(this, page))
                detail === page
            }.onFailure {
                detail?.let(::finishDetail)
                card.details.clear()
                SystemUiGlass.diagnostic("stack detail page: ${it.cause?.javaClass?.simpleName ?: it.javaClass.simpleName}")
            }.getOrDefault(false)
        }

        private fun handleBack(event: KeyEvent): Boolean? {
            if (event.keyCode != KeyEvent.KEYCODE_BACK || detail == null || detail?.origin?.covered == true) return null
            if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) closeDetail()
            return true
        }

        private fun makeDetail(card: Card, root: FrameLayout, router: Any, source: Rect, chips: List<RectF>): Detail {
            val shade = FrameLayout(context).apply {
                val horizontal = context.dp(ControlCenterStack.DETAIL_HORIZONTAL_INSET_DP)
                val vertical = context.dp(ControlCenterStack.DETAIL_VERTICAL_INSET_DP)
                setPadding(horizontal, vertical, horizontal, vertical)
                isFocusableInTouchMode = true
                dismissOnBlankTap(::closeDetail)
                setOnKeyListener { _, _, event -> handleBack(event) == true }
            }
            val grid = Grid(context, false, detailStack = card.group.model).apply {
                dismissOnBlankTap(::closeDetail)
            }
            card.group.model.secondaryCells().forEachIndexed { index, cell ->
                val wide = cell.width == 4
                val tile = TileButton(context, true, wide, card.artwork, card.group.model.members[index].key,
                    chipSide = detailChipDiameter)
                val radius = if (!wide && card.group.radius > 0f) card.group.radius
                    else context.dp(ControlCenterStack.detailCornerDp(wide)).toFloat()
                SystemUiControlGeometry.setStackDetailRadius(tile, radius,
                    if (wide) Float.POSITIVE_INFINITY else card.group.maxRadius)
                plate(tile, radius, ControlCenterStack.detailCornerGroup(wide))
                tile.background = DetailFill(tile, 0x4a283445)
                card.details += tile
                card.connections.getOrNull(index)?.bind(tile)
                tile.bindMemberActions(card.group.model.members[index].key, false,
                    { card.connections.getOrNull(index)?.performClick(tile) }, null) {
                    openMember(card, index, tile, nested = true)
                }
                grid.add(tile, cell)
            }
            val content = ScrollView(context).apply {
                alpha = 0f
                addView(grid)
            }
            shade.addView(content, LayoutParams(-1, -2, Gravity.CENTER))
            return Detail(card, root, router, shade, content, source, chips)
        }

        private fun prepareDetail(page: Detail, target: Any): Boolean {
            if (disposed || detail !== page || !page.root.isAttachedToWindow) {
                finishDetail(page)
                return false
            }
            if (page.origin?.covered == true) {
                if (page.shade.parent !== this || page.origin?.target !== target) return false
                page.shade.requestLayout()
                return true
            }
            return runCatching {
                page.origin = SystemUiStackTileRoute.Parent(target,
                    valid = { !disposed && detail === page && page.shade.isAttachedToWindow },
                    discard = { finishDetail(page) })
                addView(page.shade, LayoutParams(-1, -1))
                if (parent == null) {
                    // Keep the native secondary container above the stack during a nested morph.
                    val header = resources.getIdentifier("main_panel_header", "id", "miui.systemui.plugin")
                    val index = if (header == 0) -1 else page.root.indexOfChild(page.root.findViewById(header))
                    page.root.addView(this, if (index < 0) -1 else index + 1, LayoutParams(-1, -1))
                }
                page.animating = true
                true
            }.getOrElse {
                finishDetail(page)
                SystemUiGlass.diagnostic("stack detail attachment: ${it.javaClass.simpleName}")
                false
            }
        }

        private fun collapsedPose(page: Detail): SystemUiStackMotion.Pose {
            val offset = IntArray(2)
            val content = page.content
            page.shade.getLocationInWindow(offset)
            val centerX = offset[0] + content.left + content.width * .5f
            val centerY = offset[1] + content.top + content.height * .5f
            return SystemUiStackMotion.Pose(page.source.exactCenterX() - centerX, page.source.exactCenterY() - centerY,
                page.source.width() / content.width.coerceAtLeast(1).toFloat(),
                page.source.height() / content.height.coerceAtLeast(1).toFloat(), 0f)
        }

        private fun animateDetail(page: Detail, show: Boolean, complete: () -> Unit) {
            if (page.origin?.covered == true) {
                // The native detail animator owns the moving button. Fade only the rest of
                // this page in place, retaining its scroll offset and all live state callbacks.
                page.shade.animate().cancel()
                page.animating = true
                page.shade.visibility = VISIBLE
                page.shade.animate().alpha(if (show) 1f else 0f).setDuration(160).withEndAction {
                    if (detail === page) {
                        page.animating = false
                        complete()
                    }
                }.start()
                return
            }
            page.watcher?.let(page.content::removeCallbacks)
            page.watcher = null
            val collapsed = collapsedPose(page)
            // A reversed native transition keeps using its original endpoints.
            if (page.chipMotion == null && (show || !page.animating)) {
                runCatching { prepareChipMotion(page, show, collapsed.sx) }.onFailure {
                    SystemUiGlass.diagnostic("stack chip transition: ${it.javaClass.simpleName}")
                }
            }
            page.animating = true
            val content = page.content
            val target = if (show) SystemUiStackMotion.Pose(0f, 0f, 1f, 1f, 1f) else collapsed
            if (show && !page.started) {
                page.started = true
                collapsed.apply(content)
                page.card.grid.releasePress(opening = true)
            }
            val motion = api.motion
            val animated = motion != null && content.isLaidOut &&
                runCatching { motion.detail(content, target, show) }.isSuccess
            val deadline = SystemClock.uptimeMillis() + 2000
            val watcher = object : Runnable {
                override fun run() {
                    if (detail !== page || page.watcher !== this) return
                    if (animated && !target.reached(content) && SystemClock.uptimeMillis() < deadline) {
                        content.postOnAnimation(this)
                        return
                    }
                    page.watcher = null
                    page.animating = false
                    runCatching { motion?.clean(content) }
                    target.apply(content)
                    page.chipMotion?.remove(page.shade)
                    page.chipMotion = null
                    if (show) page.shade.requestFocus()
                    runCatching(complete).onFailure {
                        SystemUiGlass.diagnostic("stack route completion: ${it.javaClass.simpleName}")
                        runCatching { api.route?.restore(page.router) }
                        finishDetail(page)
                    }
                }
            }
            page.watcher = watcher
            content.postOnAnimation(watcher)
        }

        private fun closeDetail() {
            val page = detail ?: return
            if (page.origin?.covered == true || page.animating) return
            runCatching { api.route?.back(page.router) }
                .onFailure { SystemUiGlass.diagnostic("stack detail return: ${it.javaClass.simpleName}") }
        }

        private fun finishDetail(page: Detail) {
            if (detail !== page) return
            detail = null
            page.shade.animate().cancel()
            page.origin = null
            page.animating = false
            page.watcher?.let(page.content::removeCallbacks)
            page.watcher = null
            page.chipMotion?.remove(page.shade)
            page.chipMotion = null
            runCatching { api.motion?.clean(page.content) }
            page.card.details.clear()
            if (!page.card.grid.isAttachedToWindow || !page.card.grid.isShown) page.card.listen(false)
            retirePage(this, page.shade) { main.post(it) }
        }

        override fun onDetachedFromWindow() {
            detail?.let(::finishDetail)
            super.onDetachedFromWindow()
        }

        fun release() {
            if (disposed) return
            disposed = true
            detail?.let { page ->
                if (page.root.isAttachedToWindow) runCatching { api.route?.restore(page.router) }
                    .onFailure { SystemUiGlass.diagnostic("stack detail restore: ${it.javaClass.simpleName}") }
                finishDetail(page)
            }
            cards.values.toList().forEach(Card::release)
        }
    }
}
