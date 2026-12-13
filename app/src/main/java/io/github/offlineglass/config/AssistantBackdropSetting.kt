package io.github.offlineglass.config

import android.content.SharedPreferences
import io.github.offlineglass.hook.adapters.personalassistant.AssistantGlass

internal const val ASSISTANT_BACKDROP_BLUR_PREFERENCE =
    "appcfg_${AssistantGlass.PACKAGE}_${ConfigContract.KEY_ASSISTANT_BACKDROP_BLUR_PERCENT}"

internal fun SharedPreferences.assistantBackdropBlurPercent(): Int =
    getInt(ASSISTANT_BACKDROP_BLUR_PREFERENCE, 100).coerceIn(0, 100)

internal const val ASSISTANT_WIDGET_TINT_PREFERENCE =
    "appcfg_${AssistantGlass.PACKAGE}_${ConfigContract.KEY_ASSISTANT_WIDGET_TINT_PERCENT}"

internal fun SharedPreferences.assistantWidgetTintPercent(): Int =
    getInt(ASSISTANT_WIDGET_TINT_PREFERENCE, 24).coerceIn(0, 100)

internal const val ASSISTANT_DESKTOP_SCALE_PREFERENCE =
    "appcfg_${AssistantGlass.PACKAGE}_${ConfigContract.KEY_ASSISTANT_DESKTOP_SCALE_PERCENT}"

internal fun SharedPreferences.assistantDesktopScalePercent(): Int =
    getInt(ASSISTANT_DESKTOP_SCALE_PREFERENCE, 100).coerceIn(0, 100)
