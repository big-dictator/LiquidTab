package io.github.offlineglass.hook.adapters.hongguo

import io.github.offlineglass.targets.AdapterSource
import io.github.offlineglass.targets.TargetSpec

internal const val HONGGUO_BRAND_ACCENT = 0xFFFA6725.toInt()

internal val targetSpec = TargetSpec(
    "hongguo", "com.phoenix.read", "红果免费短剧", AdapterSource.DEDICATED,
    activityHints = setOf("com.dragon.read.pages.main.MainFragmentActivity"),
    preferredSlots = 3..7,
    defaultAccentColor = HONGGUO_BRAND_ACCENT,
    glassAccentColor = HONGGUO_BRAND_ACCENT,
)
