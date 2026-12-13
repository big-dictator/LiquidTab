package io.github.offlineglass.hook.adapters.wechat

import android.os.SystemClock
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsAnimation

/** Observe only the module-owned panel. Never consume or replace ChatFooter insets. */
internal class WeChatComposerIme(private val panel: View) :
    WindowInsetsAnimation.Callback(DISPATCH_MODE_CONTINUE_ON_SUBTREE) {
    private val ime = WindowInsets.Type.ime()
    private var running: WindowInsetsAnimation? = null
    private var opening = false
    private var low = 0
    private var high = 0
    private var fraction = 0f
    var openingProgress = -1f
        private set
    private var ended = false
    private var settled: Boolean? = null
    private var lastInset = -1
    private var lastY = Int.MIN_VALUE
    private val location = IntArray(2)
    private var stableSince = 0L

    init { panel.setWindowInsetsAnimationCallback(this) }

    override fun onPrepare(animation: WindowInsetsAnimation) {
        if (animation.typeMask and ime == 0) return
        running = animation
        opening = settled == false
        low = 0
        high = 0
        fraction = 0f
        ended = false
    }

    override fun onStart(animation: WindowInsetsAnimation, bounds: WindowInsetsAnimation.Bounds): WindowInsetsAnimation.Bounds {
        if (animation === running) {
            low = bounds.lowerBound.bottom
            high = bounds.upperBound.bottom
        }
        return bounds
    }

    override fun onProgress(insets: WindowInsets, runningAnimations: MutableList<WindowInsetsAnimation>): WindowInsets {
        val animation = runningAnimations.lastOrNull { it.typeMask and ime != 0 } ?: return insets
        if (running == null) onPrepare(animation)
        if (animation === running && opening) {
            val bottom = insets.getInsets(ime).bottom
            fraction = if (high > low && bottom in (low + 1) until high)
                (bottom - low).toFloat() / (high - low)
            else animation.interpolatedFraction.coerceIn(0f, 1f)
        }
        return insets
    }

    override fun onEnd(animation: WindowInsetsAnimation) {
        if (animation !== running) return
        running = null
        ended = true
        panel.postInvalidateOnAnimation()
    }

    fun moving(visible: Boolean, inset: Int): Boolean {
        openingProgress = -1f
        if (running != null) {
            if (opening) openingProgress = fraction
            return true
        }
        if (ended && opening && visible) openingProgress = 1f
        // Without animation callbacks start the normal spring immediately on
        // show. Only dismissal waits for a stable footer.
        if (ended || settled == null || visible || visible == settled) {
            ended = false
            settled = visible
            lastInset = -1
            return false
        }
        // Some parents consume animated insets. Check both the IME and the
        // moving footer, since rootWindowInsets can report the final value early.
        panel.getLocationOnScreen(location)
        val now = SystemClock.uptimeMillis()
        if (lastInset != inset || lastY != location[1]) {
            lastInset = inset
            lastY = location[1]
            stableSince = now
        }
        if (now - stableSince < 48L) {
            panel.postInvalidateOnAnimation()
            return true
        }
        settled = visible
        lastInset = -1
        return false
    }

    fun dispose() {
        running = null
        panel.setWindowInsetsAnimationCallback(null)
    }
}
