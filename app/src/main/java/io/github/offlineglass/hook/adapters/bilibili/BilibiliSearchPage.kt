package io.github.offlineglass.hook.adapters.bilibili

import android.app.Activity
import android.graphics.*
import android.graphics.drawable.Drawable
import android.util.Log
import android.util.TypedValue
import android.view.*
import android.widget.*
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.hook.HookConfigReader
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import io.github.offlineglass.hook.glasmio.GlasmioControls
import io.github.offlineglass.hook.glasmio.GlasmioLiveSource
import io.github.offlineglass.hook.glasmio.SurfaceSafeScene
import io.github.offlineglass.hook.glasmio.edgeGradientEffect
import io.github.offlineglass.hook.glasmio.statusStripHeight
import java.util.WeakHashMap
import kotlin.math.roundToInt

/** Domestic main search only. The app retains both text modes, IME, pager and tab strip. */
internal object BilibiliSearchPage {
    private const val PKG = "tv.danmaku.bili"
    private const val TAG = "LiquidTabSearch"
    private val sessions = WeakHashMap<Activity, Session>()

    fun install() {
        for (name in listOf("onPostResume", "onStop", "onDestroy")) {
            XposedBridge.hookAllMethods(Activity::class.java, name, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val activity = param.thisObject as? Activity ?: return
                    if (activity.packageName != PKG || !activity.javaClass.name.startsWith("com.bilibili.search")) return
                    when (name) {
                        "onDestroy" -> sessions.remove(activity)?.dispose()
                        "onStop" -> sessions[activity]?.stop()
                        else -> {
                            val session = sessions.getOrPut(activity) { Session(activity) }
                            session.start(HookConfigReader.cachedSnapshot(PKG) ?: HookConfigReader.startupSnapshot(PKG))
                            HookConfigReader.readFreshAsync(activity, PKG) {
                                if (it != null && sessions[activity] === session) session.configure(it)
                            }
                        }
                    }
                }
            })
        }
        XposedBridge.hookAllMethods(Activity::class.java, "dispatchTouchEvent", object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                val session = sessions[param.thisObject as? Activity] ?: return
                session.contact(param.args.firstOrNull() as? MotionEvent ?: return)
            }
        })
    }

    fun configChanged(config: GlassConfig) {
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            sessions.values.toList().forEach { it.configure(config) }
        }
    }

    private class Session(val activity: Activity) : ViewTreeObserver.OnGlobalLayoutListener, ViewTreeObserver.OnPreDrawListener {
        val host = activity.findViewById<ViewGroup>(android.R.id.content)
        private val ids = HashMap<String, Int>()
        val density = host.resources.displayMetrics.density
        fun dp(n: Int) = (n * density).roundToInt()
        private var active = false
        private var input: Input? = null
        private var category: Categories? = null
        var feed: Feed? = null
        private var menu: BilibiliSearchMenu? = null
        private var pressed: Plate? = null
        private var downX = 0f
        private var downY = 0f
        private val slop = ViewConfiguration.get(activity).scaledTouchSlop
        fun contact(e: MotionEvent) {
            if (!active || !::config.isInitialized || !config.enabled) return
            val action = e.actionMasked
            if (action == MotionEvent.ACTION_DOWN) {
                downX = e.x
                downY = e.y
                pressed = input?.plate?.takeIf { it.hit(e) } ?: category?.contactAt(e)
            }
            val sink = pressed ?: return
            val cancel = action == MotionEvent.ACTION_POINTER_DOWN || action == MotionEvent.ACTION_CANCEL ||
                (action == MotionEvent.ACTION_MOVE &&
                    (kotlin.math.abs(e.x - downX) > slop || kotlin.math.abs(e.y - downY) > slop))
            sink.contact(e, cancel)
            if (cancel || action == MotionEvent.ACTION_UP) pressed = null
        }
        lateinit var config: GlassConfig
        var dark = false
        private var failure = ""
        fun child(parent: ViewGroup, name: String): View? {
            val id = ids.getOrPut(name) { host.resources.getIdentifier(name, "id", PKG) }
            if (id == 0 || parent.childCount > 32) return null
            var match: View? = null
            for (i in 0 until parent.childCount) {
                val v = parent.getChildAt(i)
                if (v.id != id) continue
                if (match != null) return null
                match = v
            }
            return match
        }
        fun start(initial: GlassConfig?) {
            if (!active) {
                active = true
                host.viewTreeObserver.addOnGlobalLayoutListener(this)
                host.viewTreeObserver.addOnPreDrawListener(this)
            }
            initial?.let { configure(it) }
        }
        fun configure(next: GlassConfig) {
            config = if (next.glassmioEnabled) next else next.copy(glassmioEnabled = true)
            if (!next.enabled) clear() else if (active) {
                onGlobalLayout()
                input?.redraw()
                category?.redraw()
            }
        }
        fun stop() {
            pressed?.cancelContact()
            pressed = null
            if (active && host.viewTreeObserver.isAlive) {
                host.viewTreeObserver.removeOnGlobalLayoutListener(this)
                host.viewTreeObserver.removeOnPreDrawListener(this)
            }
            active = false
            close()
        }
        fun dispose() { stop(); clear() }
        fun close() { menu?.dispose(); menu = null }
        private fun clear() {
            pressed?.cancelContact()
            pressed = null
            close()
            feed?.restore()
            feed = null
            category?.restore()
            category = null
            input?.restore()
            input = null
        }
        private fun missing(reason: String) {
            if (failure != reason) Log.w(TAG, reason)
            failure = reason
        }

        override fun onPreDraw(): Boolean {
            feed?.let {
                if (it.prepare()) {
                    input?.redraw()
                    category?.redraw()
                }
            }
            return true
        }

        override fun onGlobalLayout() {
            if (!active || !::config.isInitialized || !config.enabled) return
            runCatching {
                val page = child(host, "ogv_layout") as? ViewGroup ?: return
                val row = child(page, "search_input_layout") as? LinearLayout ?: return
                val container = child(page, "content_container") as? ViewGroup ?: return
                if (input?.row !== row) {
                    val back = child(row, "iv_back_arrow") as? ImageView
                    val bar = child(row, "search_bar_input") as? LinearLayout
                    val action = child(row, "action_search") as? TextView
                    val query = bar?.let { child(it, "search_bar") } as? ViewGroup
                    val icon = bar?.let { child(it, "search_icon") } as? ImageView
                    if (bar == null || back == null || action == null || query == null || icon == null ||
                        !back.isClickable || !action.isClickable) return missing("Incomplete search input actions")
                    clear()
                    input = Input(this, row, back, bar, query, icon, action)
                    Log.i(TAG, "Input bound")
                }
                val header = input ?: return
                dark = header.darkMode()
                header.update()
                val result = child(container, "search_result_layout") as? ViewGroup
                if (result == null) {
                    if (category?.row?.isAttachedToWindow == false) {
                        close()
                        feed?.restore()
                        feed = null
                        category?.restore()
                        category = null
                    }
                    return
                }
                val layout = child(result, "pager_layout") as? ViewGroup ?: return
                val top = child(layout, "top_appbar") as? ViewGroup ?: return
                val strip = child(top, "container_strip") as? FrameLayout ?: return
                val titles = child(strip, "tabs_container") as? ViewGroup ?: return
                val tabs = child(titles, "tabs") as? HorizontalScrollView
                val button = child(strip, "filter_icon_container") as? FrameLayout
                val image = button?.let { child(it, "filter_icon") } as? ImageView
                val pager = child(layout, "pager") as? ViewGroup
                if (tabs == null || button == null || image == null || !button.isClickable ||
                    pager == null) return missing("Incomplete result strip or pager")
                val previous = category
                if (previous == null || previous.tabs !== tabs || previous.image !== image ||
                    previous.row !== strip || previous.button !== button || previous.titles !== titles ||
                    previous.trigger.parent !== button) {
                    close()
                    category?.restore()
                    category = Categories(this, strip, titles, tabs, button, image)
                    Log.i(TAG, "Categories bound")
                }
                category?.update()
                if (feed?.pager !== pager || feed?.top !== top) {
                    close()
                    feed?.restore()
                    feed = Feed(this, header.row, container, result, layout, top, pager)
                }
                feed?.update()
            }.onFailure { missing("Search layout: " + it) }
        }

        fun open(source: Categories, retry: Boolean = true) {
            if (source !== category || menu != null || !active || !source.trigger.isShown ||
                !source.trigger.isAttachedToWindow || !source.button.isEnabled) return
            val page = input?.row?.parent as? View ?: return
            val current = feed?.takeIf { it.top === source.row.parent && it.pager.parent === it.layout }
            val groups = runCatching { current?.let { source.filters.items(it.pager) } }
                .onFailure { Log.w(TAG, "Filter contract unavailable", it) }.getOrNull()
            if (groups == null && retry) {
                // The native fragment and its controller can be published in separate layout passes.
                source.retryOpen()
                return
            }
            if (groups != null && page.parent === host) {
                val shown = runCatching {
                    val popup = BilibiliSearchMenu(host, source.trigger)
                    menu = popup
                    val pager = current?.takeIf { it.ready }?.pager
                    popup.show(page, pager, source.programs, dark, groups) { if (menu === popup) close() }
                }
                if (shown.isSuccess) return
                close()
                Log.w(TAG, "Cannot attach menu", shown.exceptionOrNull())
            } else missing("No unique native filter owner or option structure")
            source.button.performClick()
        }
    }

    /** Save only properties modified by this page. Native text, selection, visibility
     * and scroll position are always read from the live controls. */
    private abstract class Skin(val s: Session, val row: ViewGroup) {
        private val undo = ArrayList<() -> Unit>()
        val plate = Plate(s, row)
        init { background(row, plate) }
        fun restore() {
            undo.asReversed().forEach { it() }
            undo.clear()
            plate.release()
        }
        fun save(block: () -> Unit) { undo += block }
        fun background(v: View, value: Drawable?) {
            val before = v.background
            save { if (v.background === value) v.background = before }
            v.background = value
        }
        fun dimensions(v: View, width: Int? = null, height: Int? = null, left: Int? = null, right: Int? = null) {
            val lp = v.layoutParams as ViewGroup.MarginLayoutParams
            val w = lp.width; val h = lp.height; val l = lp.leftMargin; val r = lp.rightMargin
            save {
                lp.width = w; lp.height = h; lp.leftMargin = l; lp.rightMargin = r
                v.requestLayout()
            }
            width?.let { lp.width = it }
            height?.let { lp.height = it }
            left?.let { lp.leftMargin = it }
            right?.let { lp.rightMargin = it }
            v.requestLayout()
        }
        fun padding(v: View, l: Int, t: Int, r: Int, b: Int) {
            val a = v.paddingLeft; val y = v.paddingTop; val z = v.paddingRight; val d = v.paddingBottom
            save { v.setPadding(a, y, z, d) }
            v.setPadding(l, t, r, b)
        }
        fun font(v: TextView, size: Int) {
            val old = v.textSize
            save { v.setTextSize(TypedValue.COMPLEX_UNIT_PX, old) }
            v.setTextSize(TypedValue.COMPLEX_UNIT_SP, size.toFloat())
        }
        open fun redraw() { plate.invalidateSelf() }
        fun ensurePlate() {
            if (row.background !== plate) row.background = plate
            plate.theme()
        }
    }

    private class Input(s: Session, row: LinearLayout, val back: ImageView, val bar: LinearLayout,
                        query: ViewGroup, val icon: ImageView, val action: TextView) : Skin(s, row) {
        private fun text(root: View, name: String): TextView? =
            root.findViewById<View>(root.resources.getIdentifier(name, "id", row.context.packageName)) as? TextView
        private val fake = text(query, "search_fake_text")
        private val editor = text(query, "search_src_text")
        private val side = s.dp(13)
        private val size = s.dp(44)
        private var night: Boolean? = null
        init {
            val darkBack = back.colorFilter
            val color = icon.colorFilter
            val actionColor = action.textColors
            save { back.colorFilter = darkBack; icon.colorFilter = color; action.setTextColor(actionColor) }
            plate.artwork(back, bar, action)
            background(bar, null)
            dimensions(back, size, size, left = side, right = s.dp(11))
            padding(back, s.dp(11), s.dp(11), s.dp(11), s.dp(11))
            dimensions(bar, height = size)
            dimensions(icon, s.dp(18), s.dp(18), left = s.dp(11), right = s.dp(4))
            dimensions(action, height = size, right = side)
            padding(action, s.dp(10), 0, s.dp(11), 0)
            font(action, 16)
            fake?.let { font(it, 16) }
            editor?.let { font(it, 16) }
        }
        fun darkMode(): Boolean {
            val color = (fake?.takeIf { it.visibility == View.VISIBLE } ?: editor)?.currentTextColor
            return if (color == null) (row.resources.configuration.uiMode and 0x30) == 0x20
                else Color.luminance(color) > .36f
        }
        fun update() {
            ensurePlate()
            if (bar.background != null) bar.background = null
            if (night != s.dark) {
                night = s.dark
                back.setColorFilter(if (s.dark) 0xffabaeb4.toInt() else 0xff454650.toInt())
                icon.setColorFilter(if (s.dark) Color.WHITE else 0xff42434a.toInt())
                action.setTextColor(if (s.dark) 0xfffb7299.toInt() else 0xffed5581.toInt())
            }
            plate.position(back.left, back.top, back.right, back.bottom,
                bar.left, back.top, action.right, back.bottom)
        }
    }

    private class Categories(s: Session, row: FrameLayout, val titles: ViewGroup,
                             val tabs: HorizontalScrollView, val button: FrameLayout,
                             val image: ImageView) : Skin(s, row) {
        private val side = s.dp(13)
        private val gap = s.dp(9)
        private val size = s.dp(38)
        val trigger = View(row.context)
        val filters by lazy(LazyThreadSafetyMode.NONE) { BilibiliSearchFilters(image, tabs) }
        private val reopen = Runnable { if (trigger.hasWindowFocus()) s.open(this, retry = false) }
        fun retryOpen() {
            trigger.removeCallbacks(reopen)
            trigger.postOnAnimation(reopen)
        }
        private val triggerPlate = Plate(s, trigger)
        val programs = BilibiliMenuPrograms()
        private val warm = Runnable { if (trigger.isShown) programs.prepare() }
        private var visibleLastLayout = false
        fun contactAt(e: MotionEvent): Plate? {
            if ((row.parent as? View)?.alpha == 0f) return null
            return triggerPlate.takeIf { it.hit(e) } ?: plate.takeIf { it.hit(e) }
        }
        init {
            background(titles, null)
            background(tabs, null)
            background(button, null)
            plate.artwork(titles)
            val parents = listOf(button, row, row.parent as ViewGroup)
            val clips = parents.map { it.clipChildren }
            parents.forEach { it.clipChildren = false }
            save { parents.forEachIndexed { i, v -> v.clipChildren = clips[i] } }
            val original = image.alpha
            val clip = titles.clipToOutline
            val outline = titles.outlineProvider
            val accessibility = button.importantForAccessibility
            save {
                trigger.removeCallbacks(warm)
                trigger.removeCallbacks(reopen)
                button.removeView(trigger)
                triggerPlate.release()
                image.alpha = original
                titles.outlineProvider = outline
                titles.clipToOutline = clip
                button.importantForAccessibility = accessibility
            }
            dimensions(button, size, size, right = side)
            dimensions(image, size, size)
            dimensions(titles, height = size, left = side, right = side + gap + size)
            dimensions(tabs, height = size, right = 0)
            image.alpha = 0f
            titles.outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, out: Outline) {
                    out.setRoundRect(0, 0, view.width, view.height, view.height * .5f)
                }
            }
            titles.clipToOutline = true
            button.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            trigger.contentDescription = button.contentDescription ?: image.contentDescription ?: "筛选"
            trigger.background = triggerPlate
            trigger.setOnClickListener { s.open(this) }
            button.addView(trigger, FrameLayout.LayoutParams(-1, -1))
        }
        override fun redraw() { super.redraw(); triggerPlate.invalidateSelf() }
        fun update() {
            ensurePlate()
            if (titles.background != null) titles.background = null
            if (tabs.background != null) tabs.background = null
            triggerPlate.theme()
            val visible = button.visibility == View.VISIBLE && image.visibility == View.VISIBLE
            trigger.visibility = if (visible) View.VISIBLE else View.GONE
            // Let the first glass draw initialize the native renderer before prewarming.
            if (visible && !visibleLastLayout) trigger.post(warm)
            visibleLastLayout = visible
            val end = side + if (visible) gap + size else 0
            val lp = titles.layoutParams as ViewGroup.MarginLayoutParams
            if (lp.rightMargin != end) { lp.rightMargin = end; titles.requestLayout() }
            val tp = tabs.layoutParams as ViewGroup.MarginLayoutParams
            if (tp.rightMargin != 0 || tp.width != -1) {
                tp.width = -1
                tp.rightMargin = 0
                tabs.requestLayout()
            }
            plate.position(titles.left, titles.top, titles.right, titles.bottom)
            triggerPlate.position(0, 0, trigger.width, trigger.height)
        }
    }

    /** Extend the result coordinator above its original start. AppBarLayout still
     * owns collapse and ViewPager still owns horizontal gestures. Only scrolling
     * content gets the top inset, never the viewport or the header artwork. */
    private class Feed(val s: Session, val header: ViewGroup, val container: ViewGroup,
                       val result: ViewGroup, val layout: ViewGroup, val top: ViewGroup, val pager: ViewGroup) {
        // Resolve the visible band once on HWUI. Its content is a reference to
        // the live pager node, never a second traversal of result cards.
        val scene = RenderNode("Bilibili search results").apply { setUseCompositingLayer(true, null) }
        val source = GlasmioLiveSource(pager)
        val gradient = RenderNode("Bilibili search top fade")
        var frame = 0L
        var ready = false
        private val clipping = listOf(container.parent as ViewGroup, container, result).associateWith { it.clipChildren }
        private val headerZ = header.translationZ
        private val topZ = top.translationZ
        private val topOffset = top.translationY
        private val topAlpha = top.alpha
        private val topOutline = top.outlineProvider
        private val headerOutline = header.outlineProvider
        private val topBg = top.background
        private val line = s.child(top, "line")
        private val lineAlpha = line?.alpha
        private val params = layout.layoutParams as ViewGroup.MarginLayoutParams
        private val margin = params.topMargin
        private val pos = IntArray(2)
        private var extent = 0
        private var status = 0
        private var lastTop = Int.MIN_VALUE
        private var changed = true
        private var lastRevision = -1L
        private var lastDark: Boolean? = null
        private var lastBlur: Boolean? = null
        private val fade = Paint()
        private val listId = s.host.resources.getIdentifier("recycler_view", "id", s.activity.packageName)
        private val pads = WeakHashMap<ViewGroup, Inset>()
        private class Inset(val top: Int, val clip: Boolean) {
            var applied = 0
            fun apply(v: ViewGroup, amount: Int) {
                if (amount == applied && v.paddingTop == top + amount && !v.clipToPadding) return
                val delta = amount - applied
                val atStart = applied == 0 && v.childCount > 0 && !v.canScrollVertically(-1)
                applied = amount
                v.clipToPadding = false
                v.setPadding(v.paddingLeft, top + amount, v.paddingRight, v.paddingBottom)
                // A populated RecyclerView preserves its anchor when padding changes.
                // Offset only the initial, unscrolled list, never a restored position.
                if (atStart && delta > 0) v.scrollBy(0, -delta)
            }
            fun restore(v: ViewGroup) {
                if (v.paddingTop == top + applied) v.setPadding(v.paddingLeft, top, v.paddingRight, v.paddingBottom)
                v.clipToPadding = clip
            }
        }
        private fun bindList(page: ViewGroup) {
            // Stop at the outer list. Embedded horizontal rails and card lists
            // never receive the search header inset.
            var budget = 48
            fun visit(parent: ViewGroup, depth: Int) {
                if (depth > 6 || budget-- <= 0 || parent.visibility == View.GONE) return
                if (parent.id == listId && listId != 0) {
                    pads.getOrPut(parent) {
                        source.observeList(parent)
                        Inset(parent.paddingTop, parent.clipToPadding)
                    }.apply(parent, extent)
                    return
                }
                if (parent is HorizontalScrollView || parent.childCount > 20) return
                for (i in 0 until parent.childCount) {
                    val child = parent.getChildAt(i) as? ViewGroup ?: continue
                    if (child.height > 0 && child.height < pager.height / 2) continue
                    visit(child, depth + 1)
                }
            }
            visit(page, 0)
        }
        fun update() {
            if (!result.isShown || top.height <= 0 || container.height <= 0) return
            container.getLocationInWindow(pos)
            val height = pos[1]
            if (height <= 0 || height > s.host.height / 2) return
            val next = height + top.height
            if (extent != next || params.topMargin != margin - next) {
                extent = next
                params.topMargin = margin - next
                clipping.keys.forEach { it.clipChildren = false }
                header.translationZ = headerZ + s.dp(2)
                header.outlineProvider = null
                top.outlineProvider = null
                top.translationZ = topZ + s.dp(1)
                layout.requestLayout()
                changed = true
            }
            val inset = statusStripHeight(s.host, 0).coerceAtMost(height)
            if (status != inset) { status = inset; changed = true }
            if (top.background != null) top.background = null
            line?.alpha = 0f
            for (n in 0 until pager.childCount.coerceAtMost(16)) {
                val page = pager.getChildAt(n) as? ViewGroup ?: continue
                if (page.right >= pager.scrollX && page.left <= pager.scrollX + pager.width) bindList(page)
            }
        }
        fun prepare(): Boolean {
            if (!result.isShown || !pager.isShown || extent == 0 || !pager.isAttachedToWindow) {
                val previous = ready
                ready = false
                changed = true
                return previous
            }
            if (top.top != lastTop || changed) {
                // Cancel native vertical travel until the entire row has faded.
                // A fully transparent strip must not intercept feed gestures.
                val travel = (-top.top).coerceIn(0, top.height)
                val fraction = (travel.toFloat() / (top.height - 1).coerceAtLeast(1)).coerceIn(0f, 1f)
                top.alpha = topAlpha * (1f - fraction * fraction * (3f - 2f * fraction))
                top.translationY = topOffset + if (fraction == 1f) 0 else extent + travel
                lastTop = top.top
            }
            val revision = SurfaceSafeScene.revision()
            val w = s.host.width
            val h = extent + s.dp(24)
            val blur = s.config.topGradientBlurEnabled
            val rebuild = changed || lastRevision != revision || scene.width != w || scene.height != h ||
                s.dark != lastDark || blur != lastBlur
            if (w == 0) return false
            // GlasmioLiveSource refreshes optics on motion without rebuilding this band.
            if (!rebuild && ready && scene.hasDisplayList()) return false
            val input = SurfaceSafeScene.retained(pager) ?: return false
            layout.getLocationInWindow(pos)
            if (params.topMargin != layout.top) return false
            run {
                scene.setPosition(0, 0, w, h)
                val canvas = scene.beginRecording()
                try {
                    canvas.drawColor(if (s.dark) 0xff17181a.toInt() else Color.WHITE)
                    canvas.translate(pos[0].toFloat(), pos[1].toFloat())
                    SurfaceSafeScene.draw(canvas, pager, input, SurfaceSafeScene.paths(pager))
                } finally { scene.endRecording() }
                val bottom = status.coerceAtLeast(1)
                gradient.setPosition(0, 0, w, bottom)
                gradient.setClipToBounds(true)
                gradient.setRenderEffect(if (blur && status > 0) s.host.edgeGradientEffect(w, bottom) else null)
                val color = if (s.dark) 0xff17181a.toInt() else Color.WHITE
                fade.shader = LinearGradient(0f, 0f, 0f, bottom.toFloat(),
                    intArrayOf((color and 0xffffff) or 0x99000000.toInt(), color and 0xffffff), null, Shader.TileMode.CLAMP)
                val layer = gradient.beginRecording()
                try {
                    if (status > 0) {
                        layer.clipRect(0, 0, w, bottom)
                        if (blur) layer.drawRenderNode(scene)
                        layer.drawRect(0f, 0f, w.toFloat(), bottom.toFloat(), fade)
                    }
                } finally { gradient.endRecording() }
                lastRevision = revision
                lastDark = s.dark
                lastBlur = blur
                changed = false
            }
            ready = true
            frame++
            return true
        }
        fun restore() {
            ready = false
            params.topMargin = margin
            layout.requestLayout()
            clipping.forEach { (v, value) -> v.clipChildren = value }
            header.translationZ = headerZ
            top.translationY = topOffset
            top.translationZ = topZ
            top.alpha = topAlpha
            top.outlineProvider = topOutline
            header.outlineProvider = headerOutline
            top.background = topBg
            if (lineAlpha != null) line?.alpha = lineAlpha
            pads.forEach { (v, inset) -> inset.restore(v) }
            pads.clear()
            source.release()
            gradient.discardDisplayList()
            scene.discardDisplayList()
        }
    }

    /** One attached Glasmio renderer per row, with an independent filter source
     * so only that circle fades during the popup's native anchor transfer. */
    private class Plate(val s: Session, val target: View) : Drawable() {
        private val glass = GlasmioControls()
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val first = RectF()
        private val second = RectF()
        private val single = arrayOf(first)
        private val pair = arrayOf(first, second)
        private var night: Boolean? = null
        private val filter = target !is ViewGroup
        private val xy = IntArray(2)
        private val header = target is LinearLayout
        private val lightPath = Path()
        private val pressedRow = RenderNode("Bilibili search press")
        private var area = first
        private var scale = 1f
        private var artwork = emptyList<View>()
        fun artwork(vararg views: View) { artwork = views.toList() }
        private val feedback = BilibiliSearchFeedback(onProgress = { p ->
            scale = 1f + p.coerceIn(-.12f, 1f) * if (area.width() <= area.height() * 1.1f) .08f else .028f
            if (filter) {
                target.scaleX = scale
                target.scaleY = scale
            } else for (v in artwork) {
                if (!area.contains((v.left + v.right) * .5f, (v.top + v.bottom) * .5f)) continue
                // Bar and search action share one pivot, so their gap also scales.
                v.scaleX = scale
                v.scaleY = scale
                v.translationX = ((v.left + v.right) * .5f - area.centerX()) * (scale - 1f)
            }
            invalidateSelf()
        })
        fun hit(event: MotionEvent): Boolean {
            if (!target.isShown || !target.isAttachedToWindow) return false
            target.getLocationInWindow(xy)
            val x = event.x - xy[0]
            val y = event.y - xy[1]
            return first.contains(x, y) || second.contains(x, y)
        }
        fun contact(event: MotionEvent, cancel: Boolean) {
            val copy = MotionEvent.obtainNoHistory(event)
            try {
                if (cancel) copy.action = MotionEvent.ACTION_CANCEL
                copy.offsetLocation(-xy[0].toFloat(), -xy[1].toFloat())
                if (copy.actionMasked == MotionEvent.ACTION_DOWN) {
                    feedback.reset()
                    area = if (second.contains(copy.x, copy.y)) second else first
                    lightPath.rewind()
                    lightPath.addRoundRect(area, area.height() / 2, area.height() / 2, Path.Direction.CW)
                }
                feedback.touch(target, copy, localBounds = area)
            } finally { copy.recycle() }
        }
        fun cancelContact() = feedback.reset()
        fun theme() {
            if (night != s.dark) { night = s.dark; invalidateSelf() }
        }
        fun position(l: Int, t: Int, r: Int, b: Int, x: Int = 0, y: Int = 0, end: Int = 0, bottom: Int = 0) {
            if (first.left == l.toFloat() && first.top == t.toFloat() && first.right == r.toFloat() &&
                first.bottom == b.toFloat() && second.left == x.toFloat() && second.top == y.toFloat() &&
                second.right == end.toFloat() && second.bottom == bottom.toFloat()) return
            first.set(l.toFloat(), t.toFloat(), r.toFloat(), b.toFloat())
            second.set(x.toFloat(), y.toFloat(), end.toFloat(), bottom.toFloat())
            invalidateSelf()
        }
        override fun draw(canvas: Canvas) {
            if (first.isEmpty) return
            val shapes = if (second.isEmpty) single else pair
            val feed = s.feed?.takeIf { it.ready }
            target.getLocationInWindow(xy)
            val dx = -xy[0].toFloat()
            val dy = -xy[1].toFloat()
            if (header && feed != null && canvas.isHardwareAccelerated) {
                canvas.save()
                canvas.translate(dx, dy)
                canvas.drawRenderNode(feed.gradient)
                canvas.restore()
            }
            if (scale == 1f || filter) {
                if (pressedRow.hasDisplayList()) pressedRow.discardDisplayList()
                drawSurface(canvas, feed, shapes, dx, dy)
            } else if (second.isEmpty || !canvas.isHardwareAccelerated) {
                val save = canvas.save()
                canvas.scale(scale, scale, area.centerX(), area.centerY())
                drawSurface(canvas, feed, shapes, dx, dy)
                canvas.restoreToCount(save)
            } else {
                // Replay the contact half of the shared row with the same transform
                // as its foreground. The other half and status strip stay still.
                pressedRow.setPosition(0, 0, bounds.width(), bounds.height())
                val layer = pressedRow.beginRecording()
                try { drawSurface(layer, feed, shapes, dx, dy) }
                finally { pressedRow.endRecording() }
                val split = (first.right + second.left) * .5f
                for (slot in shapes) {
                    val save = canvas.save()
                    if (slot === first) canvas.clipRect(0f, 0f, split, bounds.height().toFloat())
                    else canvas.clipRect(split, 0f, bounds.width().toFloat(), bounds.height().toFloat())
                    if (slot === area) canvas.scale(scale, scale, slot.centerX(), slot.centerY())
                    canvas.drawRenderNode(pressedRow)
                    canvas.restoreToCount(save)
                }
            }
        }
        private fun drawSurface(canvas: Canvas, feed: Feed?, shapes: Array<RectF>, dx: Float, dy: Float) {
            val rendered = glass.draw(target, canvas, s.config, s.dark, feed?.scene,
                dx, dy, bounds.width(), bounds.height(), shapes, signature = feed?.frame ?: 0L,
                liveSource = feed?.source)
            if (!rendered || s.dark) {
                paint.style = Paint.Style.FILL
                paint.color = if (rendered) 0x22edeafc else if (s.dark) 0xff343338.toInt() else 0xfff0f0f5.toInt()
                for (r in shapes) canvas.drawRoundRect(r, r.height() / 2, r.height() / 2, paint)
            }
            feedback.drawLight(canvas, lightPath)
            if (filter) {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 1.7f * s.density
                paint.strokeCap = Paint.Cap.ROUND
                paint.color = if (s.dark) 0xffe7e7ec.toInt() else 0xff292930.toInt()
                for (i in -1..1) {
                    val w = (5f - i * 2.8f) * s.density
                    val y = first.centerY() + i * 4.4f * s.density
                    canvas.drawLine(first.centerX() - w, y, first.centerX() + w, y, paint)
                }
            }
        }
        fun release() {
            feedback.reset()
            pressedRow.discardDisplayList()
            glass.release()
        }
        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(colorFilter: ColorFilter?) = Unit
        @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
    }
}
