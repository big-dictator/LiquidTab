package io.github.offlineglass.hook.adapters.apple_music

import android.view.View

/** Update an adapter-owned child immediately and keep the next parent layout consistent. */
internal fun View.resizeAppleMusicOverlay(width: Int, height: Int) {
    layoutParams.width = width
    layoutParams.height = height
    layoutAppleMusicChild(left, top, width, height)
}

internal fun View.layoutAppleMusicChild(left: Int, top: Int, width: Int, height: Int) {
    measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
    layout(left, top, left + width, top + height)
}
