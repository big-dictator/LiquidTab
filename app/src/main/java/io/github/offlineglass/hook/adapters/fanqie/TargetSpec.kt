package io.github.offlineglass.hook.adapters.fanqie

import io.github.offlineglass.targets.AdapterSource
import io.github.offlineglass.targets.TargetSpec

internal val targetSpec = TargetSpec(
    key = "fanqie",
    packageName = "com.dragon.read",
    displayName = "番茄免费小说",
    source = AdapterSource.DEDICATED,
    activityHints = setOf("com.dragon.read.pages.main.MainFragmentActivity"),
    preferredSlots = 3..7,
    defaultAccentColor = 0xffff5722.toInt(),
    glassAccentColor = 0xffff5722.toInt(),
    drawsNavigationInOptics = true,
    sceneVisibilityAnimation = true,
)
