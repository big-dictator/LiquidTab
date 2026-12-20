package io.github.offlineglass.hook.adapters.weread

import io.github.offlineglass.targets.AdapterSource
import io.github.offlineglass.targets.TargetSpec

internal val targetSpec = TargetSpec(
    key = "weread",
    packageName = "com.tencent.weread",
    displayName = "微信读书",
    source = AdapterSource.DEDICATED,
    preferredSlots = 2..4,
    defaultAccentColor = 0xff1b88ee.toInt(),
    glassAccentColor = 0xff1b88ee.toInt(),
    drawsNavigationInOptics = true,
    sceneVisibilityAnimation = true,
)
