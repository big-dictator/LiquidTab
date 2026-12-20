package io.github.offlineglass.hook.adapters.wechat

import android.graphics.Canvas
import android.graphics.Path
import android.graphics.RectF
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.TextView
import io.github.offlineglass.hook.HookConfigReader
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.setBottomBarSquircle
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import kotlin.math.roundToInt
import top.yukonga.miuix.kmp.basic.CardDefaults

/** Draw continuous corners around the native address book sections. */
internal object WeChatContactsCards {
    private val lists = WeakHashMap<ViewGroup, Cards>()
    private var recyclerType: Class<*>? = null
    private var searchType: Class<*>? = null
    private var indexType: Class<*>? = null

    fun update(list: ViewGroup) {
        if (recyclerType?.isInstance(list) != true) return
        val cards = lists.getOrPut(list, ::Cards)
        if (HookConfigReader.cachedSnapshot("com.tencent.mm")?.enabled != true) {
            if (cards.clearMask()) list.invalidate()
            cards.restoreIndex()
            return
        }
        // The baked clip is owned by the recycler's display list. Android can
        // reposition the native children without recording that parent again.
        if (cards.refreshMask(list, searchType)) list.invalidate()
        indexType?.let { cards.updateIndex(list, it) }
    }

    fun restoreIndex(list: ViewGroup) {
        lists[list]?.restoreIndex()
    }

    fun install(loader: ClassLoader) {
        val recycler = WeChatUiHooks.findClass("com.tencent.mm.view.recyclerview.WxRecyclerView", loader)
        val search = runCatching { WeChatUiHooks.findClass("com.tencent.mm.ui.SearchEntranceBarView", loader) }.getOrNull()
        val draw = generateSequence(recycler as Class<*>) { it.superclass }
            .firstNotNullOf { type ->
                runCatching { type.getDeclaredMethod("dispatchDraw", Canvas::class.java) }.getOrNull()
            }
        WeChatUiHooks.hookMethod(draw, object : XC_MethodHook() {
            private val saves = WeakHashMap<MethodHookParam, Int>()

            override fun beforeHookedMethod(param: MethodHookParam) {
                val list = param.thisObject as? ViewGroup ?: return
                val cards = lists[list] ?: return
                if (HookConfigReader.cachedSnapshot("com.tencent.mm")?.enabled != true) return
                val canvas = param.args[0] as? Canvas ?: return
                if (!cards.maskReady) return
                saves[param] = canvas.save()
                canvas.clipPath(cards.mask)
            }

            override fun afterHookedMethod(param: MethodHookParam) {
                val save = saves.remove(param) ?: return
                (param.args[0] as Canvas).restoreToCount(save)
            }
        })
        recyclerType = recycler
        searchType = search
        indexType = runCatching { WeChatUiHooks.findClass("com.tencent.mm.ui.base.AlphabetScrollBar", loader) }.getOrNull()
    }

    private class MaskSegments {
        private var values = FloatArray(48)
        private var size = 0

        fun clear() { size = 0 }

        fun add(top: Float, bottom: Float, rounded: Boolean) {
            if (size + 3 > values.size) values = values.copyOf(values.size * 2)
            values[size++] = top
            values[size++] = bottom
            values[size++] = if (rounded) 1f else 0f
        }

        fun matches(other: MaskSegments): Boolean =
            size == other.size && (0 until size).all { values[it] == other.values[it] }

        fun writeTo(mask: Path, contour: Path, rect: RectF, width: Int, left: Int, right: Int, radius: Float) {
            mask.rewind()
            var i = 0
            while (i < size) {
                val top = values[i++]
                val bottom = values[i++]
                if (values[i++] == 1f) {
                    rect.set(left.toFloat(), top, (width - right).toFloat(), bottom)
                    contour.setBottomBarSquircle(rect, radius)
                    mask.addPath(contour)
                } else {
                    mask.addRect(0f, top, width.toFloat(), bottom, Path.Direction.CW)
                }
            }
        }
    }

    private class Cards {
        val mask = Path()
        var maskReady = false
            private set
        private val contour = Path()
        private val rect = RectF()
        private var nextSegments = MaskSegments()
        private var maskSegments = MaskSegments()
        private var maskWidth = 0
        private var maskLeft = 0
        private var maskRight = 0
        private var maskRadius = 0f
        private var width = 0
        private var density = 0f
        private var leftInset = 0
        private var rightInset = 0
        private var cardTop = Float.NaN
        private var cardBottom = 0f
        private var hasCard = false
        private var index: WeakReference<View>? = null
        private var nextIndexDiscovery = 0L
        private var nativeIndexMargin = 0
        private var appliedIndexMargin: Int? = null

        fun updateIndex(list: ViewGroup, type: Class<*>) {
            val host = list.parent as? ViewGroup ?: return
            val bar = index?.get()?.takeIf { it.parent === host || (it.parent as? View)?.parent === host } ?: run {
                val now = SystemClock.uptimeMillis()
                if (now < nextIndexDiscovery) return
                restoreIndex()
                nextIndexDiscovery = now + 300L
                (0 until host.childCount).mapNotNull { i ->
                    val child = host.getChildAt(i)
                    val candidate = if (child is RelativeLayout && child.childCount == 1) child.getChildAt(0) else child
                    candidate.takeIf(type::isInstance)?.takeIf { rightAlignedParams(it) != null }
                }.singleOrNull()?.also { index = WeakReference(it) } ?: return
            }
            val params = rightAlignedParams(bar) ?: return
            if (params.rightMargin != appliedIndexMargin) nativeIndexMargin = params.rightMargin
            // Lay out the original view at its new position so its drawing,
            // touch region and accessibility bounds all use the same geometry.
            val target = nativeIndexMargin + rightInset.coerceAtLeast((SEARCH_INSET_DP * density).roundToInt())
            if (params.rightMargin != target) {
                params.rightMargin = target
                bar.layoutParams = params
            }
            appliedIndexMargin = target
        }

        fun restoreIndex() {
            val bar = index?.get()
            val params = bar?.let(::rightAlignedParams)
            if (params != null && params.rightMargin == appliedIndexMargin && params.rightMargin != nativeIndexMargin) {
                params.rightMargin = nativeIndexMargin
                bar.layoutParams = params
            }
            appliedIndexMargin = null
        }

        private fun rightAlignedParams(bar: View): RelativeLayout.LayoutParams? =
            (bar.layoutParams as? RelativeLayout.LayoutParams)?.takeIf {
                !it.isMarginRelative && it.getRule(RelativeLayout.ALIGN_PARENT_RIGHT) != 0
            }

        private fun updateInsets(list: ViewGroup, searchType: Class<*>?) {
            val currentDensity = list.resources.displayMetrics.density
            if (width != list.width || density != currentDensity) {
                width = list.width
                density = currentDensity
                leftInset = 0
                rightInset = 0
            }

            val first = list.getChildAt(0) as? LinearLayout
            val search = first?.let { searchBar(it, searchType) } as? ViewGroup
            if (leftInset == 0 && width > 0) {
                // The address fragment conditionally omits the search row.
                // Its native search layouts all reserve 8 dp on either side.
                leftInset = (SEARCH_INSET_DP * density).roundToInt()
                rightInset = leftInset
            }
            if (first != null && search != null && search.visibility == View.VISIBLE) {
                // SearchEntranceBarView inflates one frame around the actual
                // search surface. The surface margins can vary with UI scale.
                val frame = search.getChildAt(0) as? FrameLayout
                val surface = frame?.getChildAt(0)
                if (frame?.childCount == 1 && surface?.background != null && first.width == width) {
                    val left = first.left + search.left + frame.left + surface.left
                    val right = width - left - surface.width
                    if (left in 1 until width / 4 && right in 1 until width / 4) {
                        leftInset = left
                        rightInset = right
                    }
                }
            }
        }

        fun clearMask(): Boolean {
            if (!maskReady) return false
            maskReady = false
            return true
        }

        fun refreshMask(list: ViewGroup, searchType: Class<*>?): Boolean {
            updateInsets(list, searchType)
            val count = list.childCount
            if (count == 0 || leftInset == 0 || rightInset == 0) return clearMask()
            nextSegments.clear()
            hasCard = false
            cardTop = Float.NaN
            for (index in 0 until count) {
                val row = list.getChildAt(index)
                if (row.visibility != View.VISIBLE || row.height <= 0) continue
                val top = row.y
                val bottom = top + row.height
                val cell = row as? LinearLayout
                val search = if (index == 0 && cell != null) searchBar(cell, searchType) else null
                if (index == 0 && cell != null && (search != null || isShortcutHeader(cell))) {
                    header(cell, search, top)
                    continue
                }
                val heading = cell?.getChildAt(0) as? ViewGroup
                val title = heading?.getChildAt(0) as? TextView
                val body = cell?.getChildAt(1) as? LinearLayout
                // The native binder shows or hides this heading inside each
                // contact cell. Its visibility marks the real section break.
                if (cell?.childCount != 2 || heading?.childCount != 1 || title == null ||
                    body == null || body.width != width || body.height <= 0 || body.bottom != cell.height
                ) {
                    flushCard()
                    nativeStrip(top, bottom)
                    continue
                }
                if (heading.visibility == View.VISIBLE && heading.height > 0) {
                    flushCard()
                    nativeStrip(top, top + body.top - SEPARATOR_PX)
                }
                val continuesFromAbove = index == 0 && heading.visibility != View.VISIBLE
                addBody(top + body.top, bottom, continuesFromAbove)
            }
            // The next section boundary can be outside the attached children.
            // Extend only when content continues past the visible viewport.
            val continuesBelow = !cardTop.isNaN() && cardBottom >= list.height && list.canScrollVertically(1)
            flushCard(continuesBelow)
            if (!hasCard) return clearMask()
            val radius = CardDefaults.CornerRadius.value * density
            if (maskReady && maskWidth == width && maskLeft == leftInset && maskRight == rightInset &&
                maskRadius == radius && maskSegments.matches(nextSegments)
            ) return false

            val previous = maskSegments
            maskSegments = nextSegments
            nextSegments = previous
            maskSegments.writeTo(mask, contour, rect, width, leftInset, rightInset, radius)
            maskWidth = width
            maskLeft = leftInset
            maskRight = rightInset
            maskRadius = radius
            maskReady = true
            return true
        }

        private fun searchBar(header: LinearLayout, searchType: Class<*>?): View? =
            header.getChildAt(0)?.takeIf { searchType?.isInstance(it) == true }

        private fun isShortcutHeader(row: LinearLayout): Boolean =
            row.orientation == LinearLayout.VERTICAL && row.width == width && row.childCount >= 3 &&
                (0 until row.childCount).count {
                    val entry = row.getChildAt(it)
                    entry is ViewGroup && entry.visibility == View.VISIBLE && entry.width == width && entry.height > 0
                } >= 2

        private fun header(header: LinearLayout, search: View?, top: Float) {
            if (search != null) nativeStrip(top, top + search.bottom)
            for (index in (if (search == null) 0 else 1) until header.childCount) {
                val entry = header.getChildAt(index)
                if (entry.visibility != View.VISIBLE || entry.height <= 0) continue
                val entryTop = top + entry.y
                val entryBottom = entryTop + entry.height
                // The enterprise section wraps a native label and its entries
                // in their own vertical container inside the leading header.
                val wrapper = entry as? ViewGroup
                val group = wrapper?.getChildAt(0) as? LinearLayout
                val title = group?.getChildAt(0) as? TextView
                val body = group?.getChildAt(1) as? LinearLayout
                if (wrapper?.childCount == 1 && group?.childCount == 2 &&
                    title?.visibility == View.VISIBLE && title.height > 0 &&
                    title.width == width && body?.width == width && body.top == title.bottom
                ) {
                    flushCard()
                    nativeStrip(entryTop, entryTop + group.y + body.y - SEPARATOR_PX)
                    addBody(entryTop + group.y + body.y, entryBottom)
                    flushCard()
                } else {
                    addBody(entryTop, entryBottom)
                }
            }
            flushCard()
        }

        private val cornerOutset: Float get() = CardDefaults.CornerRadius.value * density * 2f

        private fun addBody(top: Float, bottom: Float, continuesFromAbove: Boolean = false) {
            if (bottom <= top) return
            if (!cardTop.isNaN() && top > cardBottom + 1f) flushCard()
            if (cardTop.isNaN()) cardTop = top - if (continuesFromAbove) cornerOutset else 0f
            cardBottom = bottom
        }

        private fun flushCard(continuesBelow: Boolean = false) {
            if (cardTop.isNaN()) return
            // Native hairlines are one physical pixel. Trim only a group edge;
            // every row boundary inside the same card is still drawn by WeChat.
            val bottom = cardBottom + if (continuesBelow) cornerOutset else -SEPARATOR_PX
            if (bottom > cardTop) {
                nextSegments.add(cardTop, bottom, rounded = true)
                hasCard = true
            }
            cardTop = Float.NaN
        }

        private fun nativeStrip(top: Float, bottom: Float) {
            if (bottom > top) nextSegments.add(top, bottom, rounded = false)
        }
    }

    private const val SEPARATOR_PX = 1f
    private const val SEARCH_INSET_DP = 8f
}
