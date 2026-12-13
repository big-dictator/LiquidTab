package io.github.offlineglass.hook.adapters.telegram

import io.github.offlineglass.targets.AdapterSource
import io.github.offlineglass.targets.TargetSpec

internal val targetSpec = TargetSpec(
    key = "telegram",
    packageName = "org.telegram.messenger",
    displayName = "Telegram",
    source = AdapterSource.DEDICATED,
    activityHints = setOf("org.telegram.ui.LaunchActivity"),
    preferredSlots = 4..4,
    defaultAccentColor = 0xFF2481CC.toInt(),
    glassAccentColor = 0xFF2481CC.toInt(),
    // Telegram can swap the first three roles. Replace these positional labels
    // with the four native tab titles once the main pager is bound.
    entryLabels = listOf("第 1 个入口", "第 2 个入口", "第 3 个入口", "个人主页"),
    sceneVisibilityAnimation = true,
)
