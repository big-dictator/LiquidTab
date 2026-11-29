package io.github.offlineglass.hook.navigation

import android.graphics.Paint
import android.graphics.Typeface

/** Typography and compact bounds for a navigation row made of text labels. */
internal object TextNavigationStyle {
    private const val LABEL_SIZE_SP = 18f
    private const val COMPACT_LABEL_SCALE = 1.12f * 0.70f

    fun labelPaint() = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    fun expandedTextSize(scaledDensity: Float) = LABEL_SIZE_SP * scaledDensity

    fun compactTextSize(scaledDensity: Float) = LABEL_SIZE_SP * COMPACT_LABEL_SCALE * scaledDensity

    fun labelScale(expandedScale: Float, progress: Float) =
        expandedScale + (COMPACT_LABEL_SCALE - expandedScale) * progress

    fun compactCapsuleWidth(labelWidth: Float, hostHeight: Int, expandedHeight: Float, density: Float) =
        maxOf(hostHeight * .9f, labelWidth + 28f * density,
            EdgeNavigationCollapse.compactHeight(expandedHeight, density) + 1f)
}
