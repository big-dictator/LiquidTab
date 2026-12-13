package io.github.offlineglass.hook.adapters.wechat

import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Outline
import android.graphics.Path
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.graphics.drawable.NinePatchDrawable
import android.graphics.drawable.StateListDrawable
import android.util.SparseBooleanArray
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.RelativeLayout
import android.widget.TextView
import io.github.offlineglass.hook.HookConfigReader
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import kotlin.math.abs
import kotlin.math.sqrt
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/** Keep WeChat's themed nine-patch, including the original tail and pressed state. */
internal object WeChatMessageBubbleCorners : View.OnAttachStateChangeListener {
    private const val MESSAGE_LIST = "com.tencent.mm.ui.chatting.view.MMChattingListView"
    private const val RADIUS_DP = 16f
    private const val MAX_TAIL_INSET_DP = 12f
    // The voice and attachment assets have a 5 dp tail, including file patches
    // with symmetric padding and the outgoing voice sending artwork.
    private const val MESSAGE_TAIL_DP = 5f
    private val voiceBubbles = WeakHashMap<View, List<WeakReference<View>>>()

    fun install(loader: ClassLoader) {
        observeConstructions(loader, "com.tencent.mm.ui.widget.MMNeat7extView", View::class.java, this)
    }

    private fun observeConstructions(
        loader: ClassLoader, name: String, base: Class<out View>, listener: View.OnAttachStateChangeListener,
    ) {
        val type = Class.forName(name, false, loader).asSubclass(base)
        XposedBridge.hookAllConstructors(type, object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                val view = param.thisObject as View
                view.removeOnAttachStateChangeListener(listener)
                view.addOnAttachStateChangeListener(listener)
            }
        })
    }

    override fun onViewAttachedToWindow(v: View) {
        if (v.background is StateListDrawable && v.background.current is NinePatchDrawable && inMessageList(v)) {
            applyOutline(v)
        }
    }

    private fun inMessageList(v: View): Boolean {
        var ancestor = v.parent as? View
        repeat(24) {
            val owner = ancestor ?: return false
            if (owner.javaClass.name == MESSAGE_LIST) return true
            ancestor = owner.parent as? View
        }
        return false
    }

    override fun onViewDetachedFromWindow(v: View) = restoreOutline(v)

    private fun applyOutline(view: View, kind: Kind = Kind.TEXT, tailSide: Int = Gravity.NO_GRAVITY): Boolean {
        if (view.outlineProvider !== ViewOutlineProvider.BACKGROUND || view.clipToOutline) return false
        view.outlineProvider = BubbleOutline(kind, tailSide)
        view.clipToOutline = true
        return true
    }

    private fun restoreOutline(v: View) {
        if (v.outlineProvider is BubbleOutline) {
            v.clipToOutline = false
            v.outlineProvider = ViewOutlineProvider.BACKGROUND
        }
    }

    fun installVoice(loader: ClassLoader) {
        // Despite the name, the native playback view draws its waveform as a
        // TextView compound drawable. The holder changes its background separately.
        observeConstructions(loader, "com.tencent.mm.ui.base.AnimImageView", TextView::class.java, voiceLifecycle)
    }

    private val voiceLifecycle = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) {
            val inner = v.parent as? FrameLayout ?: return
            val bubble = inner.parent as? FrameLayout ?: return
            val row = bubble.parent as? RelativeLayout ?: return
            if (!inMessageList(v)) return
            val siblings = children(inner)
            if (siblings.none { it is ProgressBar }) return
            val idle = siblings.filterIsInstance<TextView>().singleOrNull {
                it !== v && activePatch(it.background) != null
            } ?: return
            val outerParams = bubble.layoutParams as? RelativeLayout.LayoutParams ?: return
            val alignLeft = outerParams.getRule(RelativeLayout.ALIGN_LEFT)
            val alignRight = outerParams.getRule(RelativeLayout.ALIGN_RIGHT)
            val alternate = children(row).filterIsInstance<TextView>().singleOrNull {
                val params = it.layoutParams as? RelativeLayout.LayoutParams ?: return@singleOrNull false
                activePatch(it.background) != null && (
                    (alignLeft > 0 && params.getRule(RelativeLayout.ALIGN_LEFT) == alignLeft) ||
                        (alignRight > 0 && params.getRule(RelativeLayout.ALIGN_RIGHT) == alignRight)
                    )
            }
            val sending = if (alternate != null && alignRight > 0) {
                children(row).filterIsInstance<FrameLayout>().singleOrNull { candidate ->
                    val params = candidate.layoutParams as? RelativeLayout.LayoutParams ?: return@singleOrNull false
                    params.getRule(RelativeLayout.BELOW) == alternate.id &&
                        params.getRule(RelativeLayout.ALIGN_RIGHT) == alignRight && candidate.childCount == 2 &&
                        children(candidate).all { it is ImageView && activePatch(it.background) != null }
                }
            } else null
            val surfaces = listOfNotNull(v, idle, alternate) + (sending?.let(::children) ?: emptyList())
            voiceBubbles[v] = surfaces.filter { applyOutline(it, Kind.VOICE) }.map(::WeakReference)
        }

        override fun onViewDetachedFromWindow(v: View) {
            voiceBubbles.remove(v)?.forEach { it.get()?.let(::restoreOutline) }
        }
    }

    fun installFile(loader: ClassLoader, preview: Boolean) {
        val name = if (preview) "ChattingNewFileMvvmView" else "ChattingFileMvvmView"
        observeConstructions(loader, "com.tencent.mm.ui.chatting.viewitems.mvvmview.$name", ViewGroup::class.java,
            fileLifecycle)
    }

    fun installRecord(loader: ClassLoader) {
        observeConstructions(loader, "com.tencent.mm.ui.chatting.viewitems.mvvmview.ChattingRecordMvvmView",
            ViewGroup::class.java, recordLifecycle)
    }

    fun installMiniProgram() = WeChatMiniProgramBubbleCorners.install(RADIUS_DP, ::inMessageList)

    fun installTailed(loader: ClassLoader) = WeChatTailedMessageBubbles.install(loader, RADIUS_DP)

    fun installPayments(loader: ClassLoader) {
        val label = Class.forName("com.tencent.mm.ui.widget.MMTextView", false, loader).asSubclass(TextView::class.java)
        val checkedLayouts = WeakHashMap<Resources, PaymentLayoutCache>()
        val inflate = LayoutInflater::class.java.getMethod("inflate", Int::class.javaPrimitiveType,
            ViewGroup::class.java, Boolean::class.javaPrimitiveType)
        XposedBridge.hookMethod(inflate, object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                // Native message containers inflate a detached horizontal row.
                if (param.args[1] != null) return
                val row = param.result as? LinearLayout ?: return
                if (row.orientation != LinearLayout.HORIZONTAL || row.childCount !in 2..5) return
                val resources = row.resources
                val resource = param.args[0] as Int
                val cache = synchronized(checkedLayouts) {
                    val current = checkedLayouts[resources]
                    if (current?.configuration == resources.configuration) current else {
                        PaymentLayoutCache(Configuration(resources.configuration)).also { checkedLayouts[resources] = it }
                    }
                }
                if (synchronized(cache) { cache.rejected[resource] }) return
                val bubble = findPaymentBubble(row, label)
                if (bubble == null) {
                    synchronized(cache) {
                        if (cache.rejected.size() >= 512) cache.rejected.clear()
                        cache.rejected.put(resource, true)
                    }
                    return
                }
                val rowSide = if (row.gravity and Gravity.HORIZONTAL_GRAVITY_MASK == Gravity.RIGHT) {
                    Gravity.RIGHT
                } else Gravity.LEFT
                val padding = Rect()
                val side = if (activePatch(bubble.background)?.getPadding(padding) == true && padding.left != padding.right) {
                    if (padding.left > padding.right) Gravity.LEFT else Gravity.RIGHT
                } else rowSide
                bubble.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                    override fun onViewAttachedToWindow(view: View) {
                        if (inMessageList(view)) applyOutline(view, Kind.PAYMENT, side)
                    }

                    override fun onViewDetachedFromWindow(view: View) = restoreOutline(view)
                })
            }
        })
    }

    private class PaymentLayoutCache(val configuration: Configuration) {
        val rejected = SparseBooleanArray()
    }

    private fun findPaymentBubble(row: LinearLayout, label: Class<out TextView>): ViewGroup? {
        // Transfers have a native two-label footer. Red packets layer the
        // envelope artwork under a separate column with the same title/status pair.
        fun matches(body: ViewGroup, hasTransferFooter: Boolean): Boolean {
            if (body.childCount != 2) return false
            val heading = body.getChildAt(0) as? LinearLayout ?: return false
            if (heading.childCount != 2 || heading.getChildAt(0) !is ImageView) return false
            val labelHost = heading.getChildAt(1)
            val labels = (if (hasTransferFooter) (labelHost as? RelativeLayout)?.getChildAt(0) else labelHost)
                as? LinearLayout ?: return false
            if (labels.orientation != LinearLayout.VERTICAL || labels.childCount != 2 ||
                !label.isInstance(labels.getChildAt(0)) || !label.isInstance(labels.getChildAt(1))) return false
            val footer = body.getChildAt(1) as? RelativeLayout ?: return false
            return footer.getChildAt(0) is TextView && if (hasTransferFooter) {
                footer.childCount == 2 && footer.getChildAt(1) is TextView
            } else true
        }

        val queue = ArrayDeque<Pair<ViewGroup, Int>>()
        queue.add(row to 0)
        var result: ViewGroup? = null
        var visited = 0
        while (queue.isNotEmpty() && visited++ < 32) {
            val (view, depth) = queue.removeFirst()
            val payment = activePatch(view.background) != null && when (view) {
                is LinearLayout -> view.orientation == LinearLayout.VERTICAL && matches(view, hasTransferFooter = true)
                is FrameLayout -> view.childCount == 2 && view.getChildAt(0) is FrameLayout &&
                    (view.getChildAt(1) as? LinearLayout)?.let { matches(it, hasTransferFooter = false) } == true
                else -> false
            }
            if (payment) {
                if (result != null) return null
                result = view
            } else if (depth < 3) {
                for (i in 0 until view.childCount) (view.getChildAt(i) as? ViewGroup)?.let { queue.add(it to depth + 1) }
            }
        }
        return result.takeIf { queue.isEmpty() }
    }

    private val fileLifecycle = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) {
            if (!inMessageList(v)) return
            // File selectors have equal content padding on both sides. Find
            // the physical side from the aligned message row instead.
            val side = generateSequence(v.parent as? View) { it.parent as? View }.take(8)
                .filterIsInstance<LinearLayout>().filter { it.orientation == LinearLayout.HORIZONTAL }
                .map { it.gravity and Gravity.RELATIVE_HORIZONTAL_GRAVITY_MASK }
                .firstOrNull { it == Gravity.LEFT || it == Gravity.RIGHT } ?: return
            applyOutline(v, Kind.ATTACHMENT, side)
        }

        override fun onViewDetachedFromWindow(v: View) = restoreOutline(v)
    }

    private val recordLifecycle = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) {
            if (!inMessageList(v) || activePatch(v.background) == null) return
            // The sent and received layouts put the native 5 dp padding on
            // the tail side of the record host, outside its summary content.
            val side = when {
                v.paddingLeft > v.paddingRight -> Gravity.LEFT
                v.paddingRight > v.paddingLeft -> Gravity.RIGHT
                else -> return
            }
            applyOutline(v, Kind.ATTACHMENT, side)
        }

        override fun onViewDetachedFromWindow(v: View) = restoreOutline(v)
    }

    private fun children(group: ViewGroup): List<View> = (0 until group.childCount).map(group::getChildAt)

    private fun activePatch(background: Drawable?): NinePatchDrawable? = when (background) {
        is NinePatchDrawable -> background
        is StateListDrawable -> background.current as? NinePatchDrawable
        else -> null
    }

    private enum class Kind { TEXT, VOICE, ATTACHMENT, PAYMENT }

    private class BubbleOutline(private val kind: Kind, private val tailSide: Int) : ViewOutlineProvider() {
        private val padding = Rect()
        private val nativeBounds = Rect()
        private val shape = Path()

        override fun getOutline(view: View, outline: Outline) {
            val w = view.width.toFloat()
            val h = view.height.toFloat()
            outline.setRect(0, 0, view.width, view.height)
            if (HookConfigReader.cachedSnapshot("com.tencent.mm")?.enabled != true) return
            // The packet binder may replace the local selector with custom
            // artwork. Its container retains the same outer clip.
            val patch = activePatch(view.background)
            if (kind != Kind.PAYMENT && patch?.getPadding(padding) != true) return
            val density = view.resources.displayMetrics.density
            // The alternate playback selectors have no tail. Their assets
            // reserve a transparent margin below the inset bubble body.
            if (kind == Kind.VOICE && padding.bottom - padding.top >= 3f * density) {
                patch?.getOutline(outline)
                if (outline.getRect(nativeBounds) && !nativeBounds.isEmpty) {
                    outline.setRoundRect(nativeBounds, minOf(RADIUS_DP * density,
                        nativeBounds.width() / 2f, nativeBounds.height() / 2f))
                } else {
                    outline.setRect(0, 0, view.width, view.height)
                }
                return
            }
            val tail = when (kind) {
                Kind.TEXT -> {
                    val difference = abs(padding.left - padding.right)
                    if (padding.top != padding.bottom || difference >= minOf(padding.left, padding.right)) return
                    difference.toFloat()
                }
                Kind.VOICE -> if (padding.left == padding.right) return else MESSAGE_TAIL_DP * density
                Kind.ATTACHMENT, Kind.PAYMENT -> MESSAGE_TAIL_DP * density
            }
            val radius = minOf(RADIUS_DP * density, (w - tail) / 2f, h / 2f)
            if (radius <= 0f || tail <= 0f) return
            val leftTail = if (tailSide != Gravity.NO_GRAVITY) tailSide == Gravity.LEFT else padding.left > padding.right
            val left = if (leftTail) tail else 0f
            val right = if (left == 0f) w - tail else w
            shape.rewind()
            shape.addRoundRect(left, 0f, right, h, radius, radius, Path.Direction.CW)
            // Keep the tail's native vertical span even as the body radius grows.
            // At the start of that span, overlap the corner arc by one pixel.
            val tailInset = minOf(radius, MAX_TAIL_INSET_DP * density)
            val rise = radius - tailInset
            val overlap = radius - sqrt(radius * radius - rise * rise) + 1f
            if (left > 0f) shape.addRect(0f, tailInset, left + overlap, h - tailInset, Path.Direction.CW)
            else shape.addRect(right - overlap, tailInset, w, h - tailInset, Path.Direction.CW)
            outline.setPath(shape)
        }
    }
}
