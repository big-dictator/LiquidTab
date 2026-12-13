package io.github.offlineglass.hook.adapters.facebook

import io.github.offlineglass.targets.AdapterSource
import io.github.offlineglass.targets.TargetSpec

internal val targetSpec = TargetSpec(
    key = "facebook",
    packageName = "com.facebook.katana",
    displayName = "Facebook",
    source = AdapterSource.DEDICATED,
    activityHints = setOf("com.facebook.katana.activity.FbMainTabActivity"),
    preferredSlots = 6..6,
    defaultIconOnly = true,
    defaultAccentColor = 0xFF0866FF.toInt(),
    glassAccentColor = 0xFF0866FF.toInt(),
    entryLabels = listOf("首页", "Reels", "好友", "小组", "通知", "菜单"),
    sceneVisibilityAnimation = true,
)
