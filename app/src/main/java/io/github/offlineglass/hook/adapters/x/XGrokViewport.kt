package io.github.offlineglass.hook.adapters.x

import android.content.res.Configuration
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.webkit.WebView
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import java.lang.ref.WeakReference

/** Native chat and the older web chat have separate owners and never share an inset. */
internal object XGrokViewport {
    private const val CLEARANCE_DP = 16f
    private val editorGaps = java.util.WeakHashMap<View, Int>()

    fun onNativeChat(provider: View, gap: Int?) {
        val previous = if (gap == null) editorGaps.remove(provider) else editorGaps.put(provider, gap)
        if (previous != gap && provider.isAttachedToWindow) provider.postInvalidateOnAnimation()
    }

    /** Only the verified landing ComposeView owns this padding. Leave the outer window,
     * top edge, navigation host and native input hit targets in their original spaces. */
    class NativeInset {
        private var owner = WeakReference<View>(null)
        private var original = 0
        private var applied = 0

        fun update(host: View, compose: View?, clearance: Int): Boolean {
            val container = compose as? ViewGroup
            val child = container?.takeIf { it.parent === host.parent && it.isShown &&
                it.childCount == 1 && host.top > it.top && host.height > 0 }?.getChildAt(0)
            val gap = child?.let { editorGaps[it] }
            if (container == null || gap == null) {
                release()
                return false
            }
            if (owner.get() !== container || container.paddingBottom != applied) {
                release()
                owner = WeakReference(container)
                original = container.paddingBottom
            }
            // Both views are siblings. Ignore the bar's animated translation; resizing
            // on its animation frames would recompose the entire conversation.
            val needed = (container.bottom - host.top + clearance - gap).coerceAtLeast(original)
            applied = needed
            if (container.paddingBottom != needed) setBottom(container, needed)
            return true
        }

        fun release() {
            val view = owner.get() ?: return
            owner.clear()
            if (view.paddingBottom == applied && original != applied) setBottom(view, original)
        }

        private fun setBottom(view: View, bottom: Int) {
            if (view.isPaddingRelative) view.setPaddingRelative(view.paddingStart, view.paddingTop, view.paddingEnd, bottom)
            else view.setPadding(view.paddingLeft, view.paddingTop, view.paddingRight, bottom)
        }
    }

    private var webRef: WeakReference<WebView>? = null
    private var heightLimit = 0
    private val hostLocation = IntArray(2)
    private val webLocation = IntArray(2)
    private val candidates=java.util.Collections.newSetFromMap(java.util.WeakHashMap<WebView,Boolean>())
    private var scannedRoot=WeakReference<View>(null)
    private var wasActive=false

    private fun isGrok(web: WebView): Boolean = runCatching {
        val url=android.net.Uri.parse(web.url)
        url.host in setOf("x.com","twitter.com","grok.com") &&
            (url.host=="grok.com" || url.path.orEmpty().split('/').contains("grok"))
    }.getOrDefault(false)

    fun install() {
        XposedBridge.hookAllMethods(WebView::class.java,"onAttachedToWindow",object: XC_MethodHook() {
            override fun afterHookedMethod(p: MethodHookParam) { (p.thisObject as? WebView)?.let(candidates::add) }
        })
        XposedBridge.hookAllMethods(WebView::class.java,"onDetachedFromWindow",object: XC_MethodHook() {
            override fun afterHookedMethod(p: MethodHookParam) {
                candidates.remove(p.thisObject)
                if(p.thisObject===webRef?.get()) { webRef=null;heightLimit=0 }
            }
        })
        XposedBridge.hookAllMethods(WebView::class.java, "onMeasure", object : XC_MethodHook() {
            override fun beforeHookedMethod(p: MethodHookParam) {
                if (p.thisObject !== webRef?.get() || heightLimit <= 0) return
                val spec = p.args[1] as Int
                val size = View.MeasureSpec.getSize(spec)
                if (size > heightLimit) p.args[1] = View.MeasureSpec.makeMeasureSpec(
                    heightLimit, View.MeasureSpec.getMode(spec))
            }
        })
    }

    fun update(host: View, compose: View?, native: NativeInset, enabled: Boolean) {
        val active = enabled && XBottomBarHooks.selectedIndex == XRenderer.GROK_INDEX &&
            host.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT &&
            host.rootWindowInsets?.isVisible(WindowInsets.Type.ime()) != true
        val clearance = (CLEARANCE_DP * host.resources.displayMetrics.density).toInt()
        val nativeChat = native.update(host, if (active) compose else null, clearance)
        if (!active || nativeChat) {
            wasActive=false
            if (heightLimit != 0) {
                heightLimit = 0
                webRef?.get()?.requestLayout()
            }
            return
        }
        // One bounded discovery on page entry/root replacement. Failed lookup
        // is cached too; normal frames inspect only observed WebView instances.
        if(!wasActive || scannedRoot.get()!==host.rootView) {
            scannedRoot=WeakReference(host.rootView)
            fun walk(view: View,depth: Int) {
                if(depth>24) return
                if(view is WebView) candidates.add(view)
                if(view is android.view.ViewGroup) for(i in 0 until view.childCount) walk(view.getChildAt(i),depth+1)
            }
            walk(host.rootView,0)
        }
        wasActive=true
        val valid=candidates.filter { it.isAttachedToWindow && it.isShown && it.rootView===host.rootView && isGrok(it) }
        val web=valid.singleOrNull() ?: run {
            if(heightLimit!=0) { heightLimit=0;webRef?.get()?.requestLayout() };webRef=null
            return
        }
        webRef=WeakReference(web)
        host.getLocationInWindow(hostLocation)
        web.getLocationInWindow(webLocation)
        val limit = hostLocation[1] - webLocation[1] - clearance
        if (limit > 0 && heightLimit != limit) {
            heightLimit = limit
            web.requestLayout()
        }
    }
}
