package io.github.offlineglass.hook.adapters.systemui

import io.github.offlineglass.targets.AdapterSource
import io.github.offlineglass.targets.TargetSpec

internal val targetSpec = TargetSpec(
    key = "systemui", packageName = "com.android.systemui", displayName = "系统界面",
    source = AdapterSource.DEDICATED, alwaysShowInManager = true,
    ownsFloatingWindowHooks = true,
)
