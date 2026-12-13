package io.github.offlineglass.hook.adapters.personalassistant

import io.github.offlineglass.targets.AdapterSource
import io.github.offlineglass.targets.TargetSpec

internal const val ASSISTANT_TARGET_KEY = "personalassistant"
internal const val ASSISTANT_TARGET_SUMMARY = "负一屏小组件跟随桌面材质"

internal val targetSpec = TargetSpec(
    key = ASSISTANT_TARGET_KEY,
    packageName = AssistantGlass.PACKAGE,
    displayName = "智能助理",
    source = AdapterSource.DEDICATED,
    processHookInstaller = { context, loader ->
        AssistantWidgetTransitions.install(context, loader)
        AssistantGlass.install(context, loader)
    },
    ownsFloatingWindowHooks = true,
)
