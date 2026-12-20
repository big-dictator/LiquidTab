package io.github.offlineglass.hook.adapters.systemui

import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import kotlin.math.roundToInt

/** SystemUI setting state only; each manager style supplies its existing controls. */
@Composable
internal fun rememberSystemUiNativeBlurMaximum(): Int {
    val context = LocalContext.current
    val status = remember(context) { SystemUiBlur.statusPreferences(context) }
    var maximum by remember(status) { mutableIntStateOf(SystemUiBlur.nativeMaximum(context)) }
    DisposableEffect(status) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            maximum = SystemUiBlur.nativeMaximum(context)
        }
        status.registerOnSharedPreferenceChangeListener(listener)
        maximum = SystemUiBlur.nativeMaximum(context)
        onDispose { status.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return maximum
}

internal fun systemUiBlurFractionAtRadius(radius: Float, maximum: Int): Float =
    if (maximum > 0 && radius.isFinite()) radius.roundToInt().coerceIn(0, maximum).toFloat() / maximum else 1f

// Keep the persisted dp value compatible with existing installations. The
// control and the shade filter both use a whole physical-pixel radius.
internal fun systemUiButtonBlurPx(radiusDp: Float, density: Float): Float =
    (radiusDp * density).roundToInt().toFloat()

internal fun formatSystemUiButtonBlurPx(radiusPx: Float): String = "${radiusPx.roundToInt()} px"

// The manager may open before the first SystemUI capability report.
internal fun lockBlurLimit(reported: Int): Int = reported.takeIf { it > 0 } ?: 130
