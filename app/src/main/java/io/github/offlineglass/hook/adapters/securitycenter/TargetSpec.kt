package io.github.offlineglass.hook.adapters.securitycenter

import io.github.offlineglass.targets.AdapterSource
import io.github.offlineglass.targets.TargetSpec

internal const val SECURITY_PACKAGE = "com.miui.securitycenter"
internal const val SECURITY_KEY = "mi_securitycenter"
internal const val SIDEBAR_TITLE = "小窗侧边栏液态玻璃"
internal const val SIDEBAR_SUMMARY = "适用于小窗侧边栏和视频工具箱。小窗侧边栏底色跟随负一屏小组件。"

internal val targetSpec = TargetSpec(
    key = SECURITY_KEY,
    packageName = SECURITY_PACKAGE,
    displayName = "手机管家",
    source = AdapterSource.DEDICATED,
    uiProcessSuffixes = setOf("ui"),
    ownsFloatingWindowHooks = true,
)
