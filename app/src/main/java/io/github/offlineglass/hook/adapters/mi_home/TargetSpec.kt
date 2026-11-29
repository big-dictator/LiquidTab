package io.github.offlineglass.hook.adapters.mi_home

import io.github.offlineglass.targets.AdapterSource
import io.github.offlineglass.targets.TargetSpec

/** The native Flutter launcher uses its own bounded native bridge, not a generic tab bar. */
internal val targetSpec = TargetSpec(
    key = "mi_home",
    packageName = "com.miui.home",
    displayName = "桌面",
    source = AdapterSource.DEDICATED,
    ownsFloatingWindowHooks = true,
)
