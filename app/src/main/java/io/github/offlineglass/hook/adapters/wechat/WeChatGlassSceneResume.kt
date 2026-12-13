package io.github.offlineglass.hook.adapters.wechat

import android.view.View
import io.github.offlineglass.hook.GlassHostLayout

/** Retire WeChat's retained GPU scene once, when a previously hidden host can draw again. */
internal class WeChatGlassSceneResume {
    private var pending = false

    fun suspend() {
        pending = true
    }

    fun wake(host: GlassHostLayout) {
        if (pending && host.isShown) host.postInvalidateOnAnimation()
    }

    fun update(host: GlassHostLayout, visible: Boolean = true, source: View? = null) {
        if (!visible || !host.isShown || !host.hasWindowFocus() || host.windowVisibility != View.VISIBLE) {
            suspend()
        } else if (pending && host.width > 0 && host.height > 0 && host.alpha > .001f) {
            pending = false
            source?.takeIf { it.isAttachedToWindow && it.isShown }?.invalidate()
            host.restoreOpticalSceneForAdapter()
        }
    }
}
