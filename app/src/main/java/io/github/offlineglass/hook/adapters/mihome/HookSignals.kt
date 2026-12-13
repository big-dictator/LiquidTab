package io.github.offlineglass.hook.adapters.mihome

import io.github.offlineglass.hook.adapters.TargetHookSignal

internal fun hookSignals(): List<TargetHookSignal> = listOf(
    TargetHookSignal(
        "miuix.bottomnavigation.BottomNavigator",
        listOf("onAttachedToWindow", "replaceNavigationItems", "setSelectedItem"),
    ),
)
