package io.github.offlineglass.hook.adapters.qishui

import io.github.offlineglass.targets.AdapterSource
import io.github.offlineglass.targets.TargetSpec

internal val targetSpec = TargetSpec(
    "qishui", "com.luna.music", "汽水音乐", AdapterSource.DEDICATED,
    activityHints = setOf("com.luna.biz.main.main.MainActivity"),
    preferredSlots = 2..7,
)
