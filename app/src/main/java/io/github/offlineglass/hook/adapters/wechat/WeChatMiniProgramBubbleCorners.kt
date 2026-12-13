package io.github.offlineglass.hook.adapters.wechat

import android.content.res.Resources
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import java.util.WeakHashMap

/** Bind the native share badge and round the bubble body around its original artwork. */
internal object WeChatMiniProgramBubbleCorners {
    private const val PACKAGE = "com.tencent.mm"
    private const val ANDROID_NS = "http://schemas.android.com/apk/res/android"
    private const val SHARE_BADGE = "app_brand_we_app_logo_share"
    private val badgeResources = WeakHashMap<Resources, Int>()
    private val observedBadges = WeakHashMap<ImageView, Unit>()

    fun install(radiusDp: Float, inMessageList: (View) -> Boolean) {
        XposedBridge.hookAllConstructors(ImageView::class.java, object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                val attrs = param.args.getOrNull(1) as? AttributeSet ?: return
                val source = attrs.getAttributeResourceValue(ANDROID_NS, "src", 0)
                if (source == 0) return
                val badge = param.thisObject as ImageView
                val resources = badge.resources
                val badgeRes = synchronized(badgeResources) {
                    badgeResources.getOrPut(resources) { resources.getIdentifier(SHARE_BADGE, "raw", PACKAGE) }
                }
                if (source != badgeRes || synchronized(observedBadges) { observedBadges.put(badge, Unit) } != null) return
                badge.addOnAttachStateChangeListener(Binding(badge, radiusDp, inMessageList))
            }
        })
    }

    private class Binding(
        private val badge: ImageView,
        radiusDp: Float,
        private val inMessageList: (View) -> Boolean,
    ) : View.OnAttachStateChangeListener, View.OnLayoutChangeListener {
        private var host: ViewGroup? = null
        private val outline = WeChatBubbleArtworkOutline(radiusDp)

        override fun onViewAttachedToWindow(v: View) {
            val labels = badge.parent as? LinearLayout ?: return
            if (labels.orientation != LinearLayout.HORIZONTAL ||
                (0 until labels.childCount).none { labels.getChildAt(it) is TextView } ||
                !inMessageList(labels)) return
            if (!bindHost(labels)) {
                // A ViewStub may attach its descendants before the row sets up
                // the native click target.
                badge.post {
                    if (badge.isAttachedToWindow && badge.parent === labels && host == null) bindHost(labels)
                }
            }
        }

        private fun bindHost(labels: ViewGroup): Boolean {
            val target = generateSequence(labels.parent as? ViewGroup) { it.parent as? ViewGroup }
                .take(8).firstOrNull { it.background != null && it.hasOnClickListeners() } ?: return false
            if (!inMessageList(target)) return false
            host = target
            target.addOnLayoutChangeListener(this)
            update(target)
            return true
        }

        override fun onLayoutChange(v: View, l: Int, t: Int, r: Int, b: Int, ol: Int, ot: Int, or: Int, ob: Int) {
            update(v)
        }

        private fun update(view: View) {
            // Shared message rows can retain a hidden mini program footer.
            if (!badge.isShown) {
                restore(view)
            } else if (view.outlineProvider === ViewOutlineProvider.BACKGROUND && !view.clipToOutline) {
                view.outlineProvider = outline
                view.clipToOutline = true
            }
        }

        private fun restore(view: View) {
            if (view.outlineProvider !== outline) return
            view.clipToOutline = false
            view.outlineProvider = ViewOutlineProvider.BACKGROUND
        }

        override fun onViewDetachedFromWindow(v: View) {
            host?.let {
                it.removeOnLayoutChangeListener(this)
                restore(it)
            }
            host = null
        }
    }
}
