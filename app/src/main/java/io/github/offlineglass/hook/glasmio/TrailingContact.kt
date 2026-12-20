package io.github.offlineglass.hook.glasmio

import kotlin.math.abs

// Use expanded bounds. A tab detached only by a fold still starts inside the bar.
internal fun trailingContactGap(gap: Float, centerDelta: Float, height: Float): Float? =
    gap.takeIf { height > 0f && it in 0f..(height * .5f) && abs(centerDelta) <= height * .25f }

internal fun trailingContactProgress(press: Float, center: Float, end: Float, tabWidth: Float): Float {
    val distance = (end - center).coerceAtLeast(0f)
    val proximity = (1f - distance / (tabWidth * .5f).coerceAtLeast(1f)).coerceIn(0f, 1f)
    return press.coerceIn(0f, 1f) * proximity
}

// Glasmio 0.1.6 rejects zero smoothness and rasterizes a new F16 distance grid
// for every distinct silhouette. Its union smoothness is 6 dp * progress. A
// positive floor gives <0.003 dp of bridge range at rest, far inside the gap.
// Apply only to the shader, never to hit testing, press state or physical reach.
internal fun opticalContactProgress(press: Float): Float = press.coerceIn(1f / 1024f, 1f)

// Glasmio's trailing-item layout has an 8 dp gap. Compensate the extra space
// only on the moving glass contour. Keep tab centers, artwork and hit boxes fixed.
internal fun trailingContactReach(gap: Float, density: Float, progress: Float): Float =
    (gap - 8f * density).coerceAtLeast(0f) * progress
