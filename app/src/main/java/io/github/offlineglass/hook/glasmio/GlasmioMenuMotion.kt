package io.github.offlineglass.hook.glasmio

import android.animation.TimeInterpolator
import android.view.ViewPropertyAnimator
import androidx.compose.animation.core.FloatSpringSpec
import io.github.offlineglass.config.GlassConfig

/** Glasmio IosMenus.DropdownMorphSpring sampled on the host animator's clock.
 * Keep the original window, input routing, anchor and cancellation lifecycle. */
internal object GlasmioMenuMotion : TimeInterpolator {
    private val spring = FloatSpringSpec(0.8f, 438.64908f, 0.001f)
    private val nanos = spring.getDurationNanos(0f, 1f, 0f)
    val durationMs = (nanos + 999999L) / 1000000L

    fun enabled(config: GlassConfig) =
        config.glassmioEnabled && config.liquidGlassEnabled && !config.solidBarEnabled

    override fun getInterpolation(input: Float): Float = when {
        input <= 0f -> 0f
        input >= 1f -> 1f
        else -> spring.getValueFromNanos((input * nanos).toLong(), 0f, 1f, 0f)
    }

    fun applyTo(animator: ViewPropertyAnimator, config: GlassConfig): ViewPropertyAnimator =
        if (enabled(config)) animator.setDuration(durationMs).setInterpolator(this) else animator
}
