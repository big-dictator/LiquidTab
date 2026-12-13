package io.github.offlineglass.hook.adapters.wechat

import android.graphics.Typeface
import android.util.TypedValue
import android.widget.TextView

/** Native action title sizing with the shared glass title weight and size adjustment. */
internal class WeChatActionTitleTypography(private val title: TextView) {
    private var nativeTypeface: Typeface? = title.typeface
    private var boldTypeface: Typeface? = null
    private var nativeSize = title.textSize
    private var appliedSize: Float? = null

    fun apply() {
        val typeface = title.typeface
        if (boldTypeface == null || typeface !== boldTypeface) {
            nativeTypeface = typeface
            boldTypeface = Typeface.create(typeface, (typeface?.style ?: Typeface.NORMAL) or Typeface.BOLD)
            if (boldTypeface !== typeface) title.typeface = boldTypeface
        }
        if (title.textSize != appliedSize) nativeSize = title.textSize
        val next = nativeSize +
            TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 1f, title.resources.displayMetrics)
        if (title.textSize != next) title.setTextSize(TypedValue.COMPLEX_UNIT_PX, next)
        appliedSize = title.textSize
    }

    fun restore() {
        if (title.typeface === boldTypeface) title.typeface = nativeTypeface
        if (title.textSize == appliedSize) title.setTextSize(TypedValue.COMPLEX_UNIT_PX, nativeSize)
        boldTypeface = null
        appliedSize = null
    }
}
