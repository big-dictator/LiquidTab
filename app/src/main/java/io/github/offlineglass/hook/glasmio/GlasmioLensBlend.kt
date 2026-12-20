package io.github.offlineglass.hook.glasmio

import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent

// The tab lens uses a sampled color matrix at rest. LiquidTab's own resting
// tint instead belongs below the artwork. Only blend their coverage, leaving
// the original spring (including overshoot) in charge of geometry and optics.
internal fun glasmioLensWeight(lift: Float): Float {
    val t = lift.coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

// Keep the source coordinates and shader caches mounted between gestures.
// Do not record the hidden artwork or run the optical passes at zero coverage.
internal fun liftedGlasmioLayer(lift: State<Float>): Modifier {
    val visible = derivedStateOf { lift.value > 0f }
    return Modifier.drawWithContent { if (visible.value) drawContent() }
}
