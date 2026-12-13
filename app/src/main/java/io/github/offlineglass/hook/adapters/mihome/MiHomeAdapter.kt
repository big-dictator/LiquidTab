package io.github.offlineglass.hook.adapters.mihome

import io.github.offlineglass.hook.adapters.TargetAdapter
import io.github.offlineglass.hook.adapters.AppNavigationState
import android.content.Context

/** Mi Home owns its navigation metadata and shared-veil enrollment here. */
internal object MiHomeAdapter : TargetAdapter {
    override val key = "mihome"
    override val glasmioTabLabels get() = targetSpec.entryLabels
    override val ownsNavigationDrawing = true
    override val ownsNavigationTap = true
    // Initializes native tab artwork and the host used by chrome/edit-mode handling.
    override val hasPerFrameScene = true
    override val usesContentDarkMode = true
    override fun createNavigationState(context: Context): AppNavigationState = MiHomeNavigationState()
    override fun hookSignals() = io.github.offlineglass.hook.adapters.mihome.hookSignals()
    override val ownsNavigationFinding = true
    override val recheckNavigationBindingOnLayout = true
    override fun findNavigation(root: android.view.View, spec: io.github.offlineglass.targets.TargetSpec) =
        MiHomeBar.find(root)?.let { io.github.offlineglass.hook.NavigationCandidate(it.source, it.tabs.size, 100) }

    override fun acceptsNavigationSource(navigation: android.view.ViewGroup) =
        MiHomeBar.bind(navigation) != null

    override fun estimateSlotCount(group: android.view.ViewGroup, spec: io.github.offlineglass.targets.TargetSpec) =
        MiHomeBar.bind(group)?.tabs?.size
}
