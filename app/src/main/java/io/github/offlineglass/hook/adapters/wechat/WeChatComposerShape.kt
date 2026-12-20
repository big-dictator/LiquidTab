package io.github.offlineglass.hook.adapters.wechat

import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.unit.Density
import androidx.compose.animation.core.FloatSpringSpec
import android.view.Choreographer
import com.kyant.capsule.ContinuousRoundedRectangle
import io.github.offlineglass.hook.GlassHostLayout
import io.github.offlineglass.hook.glasmio.GlasmioContactRow


internal class WeChatComposerShape(private val host: GlassHostLayout) : Choreographer.FrameCallback {
    private var width = 0
    private var height = 0
    private var progress = 0f
    private val contact = GlasmioContactRow()
    // Demo Glass Fusion -> GlasmioToolbarActionGroup, ToolbarActionSeparation.
    // Spring(duration: .416, bounce: .25), with Compose's settling threshold.
    private val spring = FloatSpringSpec(.75f, 228.125102f, .0005f)
    private val clock = Choreographer.getInstance()
    private var start = -1L
    private var duration = 0L
    private var from = 0f
    private var animating = false
    private var target = -1f
    private var fixedRadius = -1f
    private var pathActive = false
    private var openingFrom = -1f
    val separation get() = 1f - progress

    fun stop() {
        if (animating) clock.removeFrameCallback(this)
        animating = false
        start = -1L
    }

    fun update(w: Int, h: Int, r: Float, fusion: Boolean, joined: Boolean, hold: Boolean, opening: Float) {
        if (opening < 0f) openingFrom = -1f
        if (hold) stop()
        if (fusion && hold && opening < 0f && target >= 0f && w == width && h == height && fixedRadius < 0f) return
        if (w <= 0 || h <= 0) return
        if (!fusion || h > 2f * r + 1f || w < 3.5f * h) {
            if (fixedRadius == r && width == w && height == h && pathActive == !fusion) return
            stop()
            width = w
            height = h
            fixedRadius = r
            target = 1f
            progress = 1f
            val density = Density(host.resources.displayMetrics.density)
            val curve = ContinuousRoundedRectangle(with(density) { r.toDp() })
            if (fusion) {
                contact.fixed(curve)
                host.setAccessoryShape(contact)
                if (pathActive) host.setPanelContour(null, null, 1f)
                host.invalidate()
            } else {
                val outline = curve.createOutline(androidx.compose.ui.geometry.Size(w.toFloat(), h.toFloat()),
                    androidx.compose.ui.unit.LayoutDirection.Ltr, density)
                val path = androidx.compose.ui.graphics.Path().apply { addOutline(outline) }
                host.setPanelContour(path.asAndroidPath(), null, 1f)
            }
            pathActive = !fusion
            return
        }
        if (pathActive) {
            host.setPanelContour(null, null, 1f)
            pathActive = false
        }
        val changed = fixedRadius >= 0f || width != w || height != h
        width = w
        height = h
        fixedRadius = -1f
        if (opening >= 0f) {
            // Use the IME traversal itself as the only frame clock. A new
            // opening may interrupt a still-running separation spring.
            stop()
            if (openingFrom < 0f) openingFrom = progress
            target = 1f
            val value = openingFrom + (1f - openingFrom) * opening
            if (changed || value != progress) {
                progress = value
                render()
                if (changed) host.setAccessoryShape(contact)
            }
            return
        }
        val next = if (joined && !hold) 1f else 0f
        if (target < 0f) {
            target = next
            progress = next
        }
        if (changed) {
            render()
            host.setAccessoryShape(contact)
        }
        if (hold || (target == next && (animating || progress == next))) return
        stop()
        target = next
        if (progress == next) return
        from = progress
        duration = spring.getDurationNanos(from, target, 0f)
        animating = true
        clock.postFrameCallback(this)
    }

    private fun render() = contact.update(width, height, host.resources.displayMetrics.density, progress)

    override fun doFrame(frameTimeNanos: Long) {
        if (!animating) return
        if (start < 0L) start = frameTimeNanos
        val elapsed = frameTimeNanos - start
        val next = if (elapsed >= duration) target else
            spring.getValueFromNanos(elapsed, from, target, 0f).coerceIn(0f, 1f)
        if (progress != next) {
            progress = next
            if (render()) host.invalidate()
        }
        if (elapsed >= duration) stop() else clock.postFrameCallback(this)
    }
}
