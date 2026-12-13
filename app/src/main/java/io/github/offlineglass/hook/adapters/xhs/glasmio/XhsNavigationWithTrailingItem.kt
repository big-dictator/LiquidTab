// Copyright 2026 NEORUAA and Glasmio contributors
// SPDX-License-Identifier: Apache-2.0
// Based on the published Glasmio 0.1.6 sources. XHS supplies tab artwork and suppresses labels.
@file:Suppress("INVISIBLE_REFERENCE", "INVISIBLE_MEMBER")

package io.github.offlineglass.hook.adapters.xhs.glasmio

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.zIndex
import io.github.neoruaa.glasmio.glass.render.Backdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.layerBackdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberCombinedBackdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberLayerBackdrop
import io.github.neoruaa.glasmio.core.LocalGlassAppearance
import io.github.neoruaa.glasmio.core.LocalGlassColors
import io.github.neoruaa.glasmio.glass.GlassSurfaceStyle
import io.github.neoruaa.glasmio.glass.BottomNavigationContact
import io.github.neoruaa.glasmio.glass.LocalBottomControlContact
import io.github.neoruaa.glasmio.glass.LocalBottomControlContactMemberActive
import io.github.neoruaa.glasmio.glass.LocalGlassBackdrop
import io.github.neoruaa.glasmio.glass.trackBackdropPosition
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.icons.SfSymbol
import io.github.neoruaa.glasmio.ui.CompactBottomControlIconSize
import io.github.neoruaa.glasmio.ui.CompactBottomControlSize
import io.github.neoruaa.glasmio.ui.GlasmioIconButton
import io.github.neoruaa.glasmio.ui.GlasmioNavigationBar
import io.github.neoruaa.glasmio.ui.GlasmioTabItem
import io.github.neoruaa.glasmio.ui.GlasmioSearchToolbar
import kotlin.math.roundToInt


@Composable
internal fun <T> XhsNavigationWithTrailingItem(
    items: List<GlasmioTabItem<T>>,
    trailingItem: GlasmioTabItem<T>,
    selectedKey: T,
    onSelected: (T) -> Unit,
    onReselect: ((T) -> Unit)?,
    onExpand: () -> Unit,
    compactProgress: State<Float>,
    modifier: Modifier = Modifier,
    detachTrailingItem: Boolean = true,
    compactSize: Dp = CompactBottomControlSize,
    backdrop: Backdrop = LocalGlassBackdrop.current,
    onItemBoundsChanged: ((T, Rect) -> Unit)? = null,
) {
    require(items.isNotEmpty()) { "At least one main navigation item is required." }
    val surfaceHeight = LocalXhsBarHeight.current
    require(items.none { it.key == trailingItem.key }) { "The trailing item key must be unique." }
    val mainItems = remember(items, trailingItem, detachTrailingItem) {
        if (detachTrailingItem) items else items + trailingItem
    }
    val auxiliaryActive = remember(compactProgress, detachTrailingItem) {
        derivedStateOf { detachTrailingItem || compactProgress.value > 0f }
    }
    val auxiliaryContactActive = remember(auxiliaryActive) { { auxiliaryActive.value } }
    val isLtr = LocalLayoutDirection.current == LayoutDirection.Ltr
    var hostOrigin by remember { mutableStateOf(Offset.Zero) }
    var sourceIconBounds by remember { mutableStateOf<Rect?>(null) }
    val sourceIconCenter = remember { derivedStateOf { sourceIconBounds?.center?.minus(hostOrigin) } }
    BottomNavigationContact(
        backdrop = backdrop,
        modifier = modifier,
        mergedProgress = if (detachTrailingItem) null else compactProgress,
    ) {
        // UIKit retains the auxiliary identity in both targets. The expanded merged
        // target contributes only its main-row item; its auxiliary is an unplaced dummy.
        Layout(
            modifier = Modifier.weight(1f).then(if (detachTrailingItem) Modifier else
                Modifier.onGloballyPositioned { hostOrigin = it.positionInWindow() }),
            content = {
                XhsNavigationBar(
                    items = mainItems,
                    selectedKey = selectedKey,
                    onSelected = onSelected,
                    onReselect = onReselect,
                    onExpand = onExpand,
                    compactProgress = compactProgress,
                    compactSize = compactSize,
                    backdrop = backdrop,
                    modifier = Modifier.zIndex(1f),
                    compactItem = if (!detachTrailingItem && selectedKey == trailingItem.key) items.first() else null,
                    onItemBoundsChanged = if (onItemBoundsChanged == null) null else { key, bounds ->
                        if (key != trailingItem.key || detachTrailingItem || compactProgress.value <= 0f) {
                            onItemBoundsChanged?.invoke(key, bounds)
                        }
                    },
                    onItemIconBoundsChanged = if (detachTrailingItem) null else { key, bounds ->
                        if (key == trailingItem.key && compactProgress.value <= 0f) sourceIconBounds = bounds
                    },
                )
                CompositionLocalProvider(LocalBottomControlContactMemberActive provides auxiliaryContactActive) {
                    FloatingNavigationControl(
                        compactProgress = compactProgress,
                        onClick = { onSelected(trailingItem.key) },
                        backdrop = backdrop,
                        compactSize = compactSize,
                        modifier = Modifier.zIndex(2f).graphicsLayer {
                            alpha = if (detachTrailingItem) 1f else compactProgress.value.coerceIn(0f, 1f)
                        },
                        itemSelected = trailingItem.key == selectedKey,
                        itemActive = auxiliaryActive.value,
                        itemContentDescription = trailingItem.contentDescription,
                        onBoundsChanged = onItemBoundsChanged?.let { report -> { bounds -> report(trailingItem.key, bounds) } },
                    ) {
                        if (trailingItem.key == 2) {
                            XhsNavigationIcon(trailingItem, LocalGlassColors.current.content,
                                CompactBottomControlIconSize, Modifier, detached = true)
                        } else SfIcon(
                            trailingItem.symbol,
                            contentDescription = trailingItem.contentDescription,
                            tint = LocalGlassColors.current.let { if (trailingItem.key == selectedKey) it.accent else it.content },
                            size = CompactBottomControlIconSize * (surfaceHeight.value / 58f),
                            fontSize = 16.sp,
                            weight = FontWeight.Medium,
                            fontFeatureSettings = "'ss16' 1",
                            fitGlyphToBounds = false,
                            modifier = Modifier.graphicsLayer {
                                if (!detachTrailingItem) {
                                    translationY = ((sourceIconCenter.value?.y ?: size.height / 2f) -
                                        surfaceHeight.toPx() / 2f) * (1f - compactProgress.value)
                                }
                            },
                        )
                    }
                }
            },
        ) { measurables, constraints ->
            val width = constraints.maxWidth
            val height = surfaceHeight.roundToPx()
            val auxiliaryWidth = height
            val gap = 8.dp.roundToPx()
            val mainWidth = if (detachTrailingItem) (width - auxiliaryWidth - gap).coerceAtLeast(1) else width
            val main = measurables[0].measure(Constraints.fixed(mainWidth, height))
            val auxiliary = measurables[1].measure(Constraints.fixed(auxiliaryWidth, height))
            layout(width, height) {
                main.place(if (isLtr) 0 else width - mainWidth, 0)
                // An alpha-zero selectable would still intercept input. Keep the node
                // alive, but do not place the merged expanded dummy in the hit tree.
                val targetX = if (isLtr) width - auxiliaryWidth else 0
                if (detachTrailingItem) {
                    auxiliary.place(targetX, 0)
                } else {
                    val progress = compactProgress.value.coerceIn(0f, 1f)
                    if (progress > 0f) {
                        val center = sourceIconCenter.value?.x ?: if (isLtr) {
                            width * (mainItems.lastIndex + .5f) / mainItems.size
                        } else width * .5f / mainItems.size
                        val sourceX = center - auxiliaryWidth / 2f
                        auxiliary.place((sourceX + (targetX - sourceX) * progress).roundToInt(), 0)
                    }
                }
            }
        }
    }
}

/** The navigation's adjacent search control, sharing the caller's compact progress. */
@Composable
private fun FloatingNavigationControl(
    compactProgress: State<Float>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    backdrop: Backdrop,
    compactSize: Dp = CompactBottomControlSize,
    itemSelected: Boolean? = null,
    itemActive: Boolean = true,
    itemContentDescription: String? = null,
    onBoundsChanged: ((Rect) -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val surfaceHeight = LocalXhsBarHeight.current
    val contact = LocalBottomControlContact.current
    Box(
        modifier.size(surfaceHeight)
            .then(contact?.takeIf { it.capturesLensSource.value }?.neighborRecordingModifier ?: Modifier)
            .then(if (!itemActive) Modifier.clearAndSetSemantics {} else if (itemSelected != null) Modifier.clearAndSetSemantics {
                role = Role.Tab
                selected = itemSelected
                itemContentDescription?.let { contentDescription = it }
                onClick { onClick(); true }
            } else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        GlasmioIconButton(
            onClick = onClick,
            enabled = itemActive,
            backdrop = backdrop,
            style = GlassSurfaceStyle.Navigation,
            nativeNavigationFlex = true,
            modifier = Modifier.layout { measurable, constraints ->
                val side = surfaceHeight - (surfaceHeight - compactSize) * compactProgress.value
                val pixels = if (side.isSpecified) side.roundToPx().coerceAtLeast(0) else Constraints.Infinity
                val childConstraints = if (pixels == Constraints.Infinity) constraints else Constraints.fixed(
                    constraints.constrainWidth(pixels), constraints.constrainHeight(pixels),
                )
                val child = measurable.measure(childConstraints)
                layout(child.width, child.height) { child.placeRelative(0, 0) }
            }
                .then(if (!itemActive || onBoundsChanged == null) Modifier else
                    Modifier.onGloballyPositioned { onBoundsChanged(it.boundsInWindow()) }),
            morphProgress = compactProgress,
            morphCaptureWidth = surfaceHeight,
        ) {
            content()
        }
    }
}

