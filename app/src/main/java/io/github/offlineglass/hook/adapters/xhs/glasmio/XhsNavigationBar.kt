// Copyright 2026 NEORUAA and Glasmio contributors
// SPDX-License-Identifier: Apache-2.0
// Based on the published Glasmio 0.1.6 sources. XHS supplies tab artwork and suppresses labels.
@file:Suppress("INVISIBLE_REFERENCE", "INVISIBLE_MEMBER")

package io.github.offlineglass.hook.adapters.xhs.glasmio

import io.github.offlineglass.hook.glasmio.FoldTabGeometry
import io.github.offlineglass.hook.glasmio.trailingContactProgress
import io.github.offlineglass.hook.glasmio.trailingContactReach
import io.github.neoruaa.glasmio.ui.*


import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.glass.*
import io.github.neoruaa.glasmio.icons.*

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.fastCoerceIn
import androidx.compose.ui.util.fastRoundToInt
import androidx.compose.ui.util.lerp
import io.github.neoruaa.glasmio.glass.render.Backdrop
import io.github.neoruaa.glasmio.glass.render.ProvideGlassMaterialContext
import io.github.neoruaa.glasmio.glass.render.rememberGlassMaterialContext
import io.github.neoruaa.glasmio.glass.render.backdrops.emptyBackdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.layerBackdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberCombinedBackdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberLayerBackdrop
import io.github.neoruaa.glasmio.glass.render.drawPlainBackdrop
import io.github.neoruaa.glasmio.glass.render.isRuntimeShaderSupported
import io.github.offlineglass.hook.glasmio.ExternalGlassMotion
import io.github.offlineglass.hook.glasmio.ExternalGlassScene
import io.github.offlineglass.hook.glasmio.glasmioLensWeight
import io.github.offlineglass.hook.glasmio.liftedGlasmioLayer
import com.kyant.shapes.Capsule
import io.github.neoruaa.glasmio.glass.InteractiveHighlight
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign

@androidx.compose.runtime.Immutable
private data class StableGlassTabItems<T>(
    val values: List<GlasmioTabItem<T>>,
)

// When the adapter already animates a bar, its measured rectangle owns the
// surface bounds. Composition still uses the same fold progress for artwork.
internal val LocalFoldedBarSurface = androidx.compose.runtime.staticCompositionLocalOf<State<Rect?>?> { null }

private data class NavigationSurfaceGeometry(
    val layoutSize: Size,
    val visualSize: Size,
    val compactInset: Float,
)

private fun interface IndicatorPosition {
    fun offset(): Offset
}

private inline fun <R> NavigationTabMotion.withIndicatorTransform(
    panelScale: Float, flex: Float, isLtr: Boolean,
    result: (Float, Float, Float) -> R,
): R = result(
    panelScale * lerp(1f, scaleX, flex),
    panelScale * lerp(1f, scaleY, flex),
    flexOffsetPx * (if (isLtr) flex else -flex),
)


/** Shared compact icon endpoint for the bottom navigation and its adjacent search control. */
val CompactBottomControlIconSize = 28.dp

/** Compact touch surface shared by the navigation material and the search control. */
val CompactBottomControlSize = 44.dp

/** Resting height of the navigation material, excluding system insets. */

private val ExpandedNavigationIconSize = 28.dp
private val ExpandedNavigationItemMinWidth = 75.dp
private val NavigationItemIconClearance = 4.dp

private data class NavigationTabGeometry(val widthPx: Float, val stepPx: Float) {
    fun center(index: Float): Float = widthPx / 2f + index * stepPx

    fun labelMaxWidth(itemCount: Int, density: Density): Dp = with(density) {
        // Glass slots may overlap; captions must fit between neighboring centers.
        val available = if (itemCount > 1) minOf(widthPx, stepPx) else widthPx
        (available.toDp() - 4.dp).coerceAtLeast(1.dp)
    }
}

/** UIKit's vertical phone allocation when every intrinsic item width is at most 42 pt. */
internal fun nativeShortTabWidth(platterWidth: Float, itemCount: Int): Float {
    require(itemCount in 4..5)
    val inset = if (itemCount == 4) 24f else 15f
    val available = platterWidth - 2f * inset
    val gapCount = itemCount - 1
    if ((available - itemCount * 54f) / gapCount < 14f) {
        // The crowded allocation changes the content inset to 14, then outsets buttons
        // by 14 - 4. Keep this native branch instead of interpolating across its threshold.
        return (platterWidth - 28f) / itemCount + 20f
    }
    val contentOutset = inset - 4f
    val allocation = maxOf(
        minOf(54f, (available - 2f * gapCount) / itemCount),
        available / itemCount - contentOutset,
    )
    return allocation + 2f * contentOutset
}

internal fun nativeFourShortTabWidth(platterWidth: Float): Float = nativeShortTabWidth(platterWidth, 4)

private fun navigationTabGeometry(
    contentWidthPx: Float,
    itemCount: Int,
    minimumWidthPx: Float,
    protectedIconRadiusPx: Float,
    nativeShortItemWidthPx: Float? = null,
): NavigationTabGeometry {
    val availableWidth = contentWidthPx.coerceAtLeast(1f)
    // The fallback keeps width / 2 + protectedIconRadius inside the center-to-center step.
    val maximumWidth = if (itemCount > 1) {
        (2f * (availableWidth - (itemCount - 1) * protectedIconRadiusPx) / (itemCount + 1))
            .coerceIn(1f, availableWidth)
    } else availableWidth
    val width = if (nativeShortItemWidthPx != null) {
        nativeShortItemWidthPx.coerceIn(1f, availableWidth)
    } else {
        (availableWidth / itemCount)
            .coerceAtLeast(minimumWidthPx)
            .coerceAtMost(maximumWidth)
    }
    // Keep the outer edges inside the capsule; narrow bars overlap adjacent items.
    val step = if (itemCount > 1) (availableWidth - width) / (itemCount - 1) else 0f
    return NavigationTabGeometry(width, step)
}

private val NavigationLabelStyle: TextStyle
    @Composable
    @ReadOnlyComposable
    get() = IosTypography.caption.copy(
        fontSize = 10.sp,
        lineHeight = 12.sp,
    )

@Composable
private fun <T> hasNativeShortTabs(items: List<GlasmioTabItem<T>>): Boolean {
    val symbolTypeface = LocalGlasmioSymbolTypeface.current
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val labelStyle = NavigationLabelStyle.copy(fontWeight = FontWeight.Medium)
    return remember(items, symbolTypeface, density, textMeasurer, labelStyle) {
        if (items.size !in 4..5 || symbolTypeface == null) return@remember false
        val maximumIntrinsicWidth = with(density) { 42.dp.toPx() }
        val symbolPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            typeface = android.graphics.Typeface.create(symbolTypeface, FontWeight.Medium.weight, false)
            textSize = with(density) { 16.sp.toPx() }
            fontFeatureSettings = "'ss16' 1"
        }
        items.all { item ->
            val titleWidth = textMeasurer.measure(
                text = AnnotatedString(item.label),
                style = labelStyle,
                softWrap = false,
                maxLines = 1,
            ).multiParagraph.intrinsics.maxIntrinsicWidth
            val glyph = String(Character.toChars(item.symbol.codePoint))
            // The advance retains the symbol's side bearings, unlike its visible ink bounds.
            maxOf(titleWidth, symbolPaint.measureText(glyph)) <= maximumIntrinsicWidth
        }
    }
}

private fun Modifier.navigationContentPadding(vertical: () -> Dp): Modifier = layout { measurable, constraints ->
    val inset = vertical().roundToPx().coerceIn(0, constraints.maxHeight / 2)
    val placeable = measurable.measure(constraints.offset(vertical = -2 * inset))
    layout(placeable.width, constraints.maxHeight) { placeable.placeRelative(0, inset) }
}

private fun compactIndicatorVisibility(compactProgress: Float): Float {
    return (1f - compactProgress).coerceIn(0f, 1f)
}

internal fun navigationPlatterPressScale(
    expandedWidth: Float,
    expandedHeight: Float,
    compactSize: Float,
    compactProgress: Float,
    pressProgress: Float,
): Float {
    fun liftPoints(shortDimension: Float, longDimension: Float): Float =
        if (longDimension < 120f) 16f else 16f - 12f * ((shortDimension - 44f) / 116f).coerceIn(0f, 1f)

    val expandedLength = maxOf(expandedWidth, expandedHeight)
    val expandedLift = liftPoints(minOf(expandedWidth, expandedHeight), expandedLength)
    val compactLift = liftPoints(compactSize, compactSize)
    val progress = compactProgress.coerceIn(0f, 1f)
    val liftProgress = progress * progress * (3f - 2f * progress)
    // Normalize against the moving contour, including its overshoot, so the press
    // displacement follows the same geometry on both sides of the endpoint.
    val length = lerp(expandedLength, compactSize, compactProgress)
    return navigationPressScale(length, lerp(expandedLift, compactLift, liftProgress), pressProgress)
}

internal fun compactIconLateProgress(compactProgress: Float): Float {
    return compactProgress.coerceIn(0f, 1f)
}

/** An opaque parent accent tint already supplies the selected source's RGB. */
internal fun navigationLensSourceColorFilter(
    colors: GlassColors,
    selectedFilter: State<ColorFilter>,
): State<ColorFilter>? =
    if (colors.accent.alpha == 1f && colors.content.alpha == 1f) null else selectedFilter

/**
 * iOS split-search tab bar with a separate native selected-content portal.
 *
 * The outer glass keeps the capsule-to-circle navigation morph. The indicator samples the
 * actual material separately from the raw selected row, preserving each symbol's native metrics.
 * [onItemBoundsChanged] reports each visible item's interactive bounds in window coordinates.
 */
@Composable
internal fun <T> XhsNavigationBar(
    items: List<GlasmioTabItem<T>>,
    selectedKey: T,
    onSelected: (T) -> Unit,
    onExpand: () -> Unit,
    compactProgress: State<Float>,
    compactSize: Dp,
    modifier: Modifier = Modifier,
    backdrop: Backdrop = LocalGlassBackdrop.current,
    onItemBoundsChanged: ((T, Rect) -> Unit)? = null,
    compactItem: GlasmioTabItem<T>? = null,
    onItemIconBoundsChanged: ((T, Rect) -> Unit)? = null,
) = XhsNavigationBar(
    items, selectedKey, onSelected, onReselect = null, onExpand, compactProgress, compactSize,
    modifier, backdrop, onItemBoundsChanged, compactItem, onItemIconBoundsChanged,
)

// Injected bars already know their measured size. Do not subcompose the
// whole navigation tree during host drawing just to read the same constraints.
@Composable
private fun NavigationFrame(
    modifier: Modifier,
    frameSize: IntSize?,
    content: @Composable BoxScope.(IntSize) -> Unit,
) {
    if (frameSize != null) {
        Box(modifier, contentAlignment = Alignment.CenterStart) { content(frameSize) }
    } else {
        BoxWithConstraints(modifier, contentAlignment = Alignment.CenterStart) {
            content(IntSize(constraints.maxWidth, constraints.maxHeight))
        }
    }
}

/** [onReselect] handles taps and accessibility clicks on the already selected item. */
@Composable
internal fun <T> XhsNavigationBar(
    items: List<GlasmioTabItem<T>>,
    selectedKey: T,
    onSelected: (T) -> Unit,
    onReselect: ((T) -> Unit)?,
    onExpand: () -> Unit,
    compactProgress: State<Float>,
    compactSize: Dp,
    modifier: Modifier = Modifier,
    backdrop: Backdrop = LocalGlassBackdrop.current,
    onItemBoundsChanged: ((T, Rect) -> Unit)? = null,
    compactItem: GlasmioTabItem<T>? = null,
    onItemIconBoundsChanged: ((T, Rect) -> Unit)? = null,
    trailingPress: androidx.compose.runtime.MutableState<State<Float>?>? = null,
    trailingGapPx: Float = 0f,
    frameSize: IntSize? = null,
    verticalShift: State<Float>? = null,
) {
    require(items.isNotEmpty())
    val surfaceHeight = LocalXhsBarHeight.current
    val expandedItemHeight = surfaceHeight - 8.dp
    val compactState = remember(compactProgress) {
        derivedStateOf { compactProgress.value.coerceIn(0f, 1f) }
    }
    val compactMode by remember(compactState) {
        derivedStateOf { compactState.value > 0f }
    }
    val onSelectedState = rememberUpdatedState(onSelected)
    val onReselectState = rememberUpdatedState(onReselect)
    val currentSelectedKey = rememberUpdatedState(selectedKey)
    val stableOnSelected: (T) -> Unit = remember {
        { key -> onSelectedState.value(key) }
    }
    val stableItems = remember(items) { StableGlassTabItems(items) }
    val tabItems = stableItems.values
    val nativeShortItems = hasNativeShortTabs(tabItems)
    val selectedItemIndex = tabItems.indexOfFirst { it.key == selectedKey }
    val hasSelection = selectedItemIndex >= 0
    val selectedIndex = selectedItemIndex.coerceAtLeast(0)
    val selectedItem = tabItems[selectedIndex]
    val materialContext = rememberGlassMaterialContext()
    val colors = materialContext.colors
    val appearance = LocalGlassAppearance.current
    val isLight = !materialContext.isDark
    val navigationInnerShadows = rememberNavigationInnerShadows(appearance.usesBackdrop, renderScale = 0.5f)
    val palette = io.github.offlineglass.hook.glasmio.LocalNavigationPalette.current
    val tintAlpha = if (palette == null) 0f else
        (1f - io.github.offlineglass.hook.adapters.xhs.XhsGlassFace.transparency / 100f).coerceIn(0f, 1f)
    val containerColor = colors.container
    val tabsBackdrop = rememberLayerBackdrop()
    val ownBarBackdrop = rememberLayerBackdrop()
    val bottomContact = LocalBottomControlContact.current
    val sourceBackdrop = if (bottomContact == null) rememberCombinedBackdrop(backdrop, ownBarBackdrop)
    else rememberCombinedBackdrop(
        backdrop,
        bottomContact.materialBackdrop,
    )
    // Background and selected-content portals retain separate, unfiltered source planes.
    val isLtr = LocalLayoutDirection.current == LayoutDirection.Ltr
    val viewConfiguration = LocalViewConfiguration.current
    val navigationViewConfiguration = remember(viewConfiguration) {
        object : ViewConfiguration by viewConfiguration {
            // Horizontal auto-expansion would defeat the neighbor icon clearance.
            override val minimumTouchTargetSize = DpSize(
                0.dp,
                viewConfiguration.minimumTouchTargetSize.height,
            )
        }
    }
    val animationScope = rememberCoroutineScope()
    val onExpandState = rememberUpdatedState(onExpand)
    val selectedIndexState = rememberUpdatedState(selectedIndex)
    val selectedItemIndexState = rememberUpdatedState(selectedItemIndex)
    val tabItemsState = rememberUpdatedState(tabItems)

    val dragCoordinateSpace = remember { mutableStateOf<LayoutCoordinates?>(null) }
    ProvideGlassMaterialContext(materialContext) {
    NavigationFrame(
        modifier.height(surfaceHeight).onGloballyPositioned { dragCoordinateSpace.value = it },
        frameSize,
    ) { expandedSize ->
        val density = LocalDensity.current
        val fullWidthPx = expandedSize.width.toFloat()
        val compactWidthPx = with(density) { compactSize.toPx() }
        val compactInsetPx = with(density) { (surfaceHeight - compactSize).toPx() / 2f }
        val expandedHeightPx = with(density) { surfaceHeight.toPx() }
        val foldedSurface = LocalFoldedBarSurface.current
        val surfaceGeometry = remember(
            compactProgress, fullWidthPx, compactWidthPx, expandedHeightPx, compactInsetPx,
            density, compactSize, foldedSurface, isLtr,
        ) {
            derivedStateOf {
                foldedSurface?.value?.let { bounds ->
                    val size = Size(bounds.width.coerceAtLeast(1f), bounds.height.coerceAtLeast(1f))
                    val leading = if (isLtr) bounds.left else fullWidthPx - bounds.right
                    return@derivedStateOf NavigationSurfaceGeometry(size, size, leading)
                }
                val progress = compactProgress.value
                val layoutProgress = progress.coerceIn(0f, 1f)
                NavigationSurfaceGeometry(
                    layoutSize = Size(
                        lerp(fullWidthPx, compactWidthPx, layoutProgress),
                        with(density) {
                            androidx.compose.ui.unit.lerp(surfaceHeight, compactSize, layoutProgress).toPx()
                        },
                    ),
                    visualSize = Size(
                        lerp(fullWidthPx, compactWidthPx, progress).coerceAtLeast(1f),
                        lerp(expandedHeightPx, compactWidthPx, progress).coerceAtLeast(1f),
                    ),
                    compactInset = compactInsetPx * progress,
                )
            }
        }
        val indicatorSettled by remember(compactState) {
            derivedStateOf { compactState.value >= 1f }
        }
        // Geometry changes belong to measurement. Do not rebuild the tab/source/effect
        // compositions on every spring frame just to update their width and height.
        val pixels = remember(surfaceGeometry) {
            derivedStateOf(structuralEqualityPolicy()) {
                val size = surfaceGeometry.value.layoutSize
                IntSize(size.width.roundToInt(), size.height.roundToInt())
            }
        }
        val surfaceSizeModifier = remember(pixels) {
            Modifier.layout { measurable, constraints ->
                val size = pixels.value
                val width = constraints.constrainWidth(size.width)
                val height = constraints.constrainHeight(size.height)
                val placeable = measurable.measure(androidx.compose.ui.unit.Constraints.fixed(width, height))
                layout(width, height) { placeable.placeRelative(0, 0) }
            }
        }
        val paddingPx = with(density) { 4.dp.toPx() }
        val expandedTabs = remember(fullWidthPx, paddingPx, density, tabItems.size, nativeShortItems) {
            navigationTabGeometry(
                contentWidthPx = fullWidthPx - paddingPx * 2f,
                itemCount = tabItems.size,
                minimumWidthPx = with(density) { ExpandedNavigationItemMinWidth.toPx() },
                protectedIconRadiusPx = with(density) {
                    ExpandedNavigationIconSize.toPx() / 2f + NavigationItemIconClearance.toPx()
                },
                nativeShortItemWidthPx = if (nativeShortItems) {
                    nativeShortTabWidth(fullWidthPx / density.density, tabItems.size) * density.density
                } else null,
            )
        }
        val expandedTabWidthPx = expandedTabs.widthPx
        val labelMaxWidth = expandedTabs.labelMaxWidth(tabItems.size, density)
        val compactInnerWidthPx = (compactWidthPx - paddingPx * 2f).coerceAtLeast(1f)
        // Only the optical surface is remeasured while folding. Its label and
        // icon planes keep expanded constraints, even when the press lens is live.
        val inset = with(density) { 4.dp.roundToPx() } * 2
        val tabCount = tabItems.size
        val compactTabWidth = compactInnerWidthPx / tabCount
        val expandedRow = remember(expandedSize, inset, expandedTabWidthPx, tabCount) {
            FoldTabGeometry((expandedSize.width - inset).coerceAtLeast(0),
                (expandedSize.height - inset).coerceAtLeast(0),
                expandedTabWidthPx.roundToInt().coerceAtLeast(1), tabCount)
        }
        val movingRow = remember(expandedRow, pixels, compactState, compactTabWidth, expandedTabWidthPx) {
            derivedStateOf {
                val size = pixels.value
                val progress = compactState.value
                if (progress == 0f && size == expandedSize) expandedRow
                else FoldTabGeometry(
                    (minOf(size.width, expandedSize.width) - inset).coerceAtLeast(0),
                    (minOf(size.height, expandedSize.height) - inset).coerceAtLeast(0),
                    lerp(expandedTabWidthPx, compactTabWidth, progress).roundToInt().coerceAtLeast(1), tabCount,
                )
            }
        }
        // Keep the entire foreground subtree, including the selected label, at
        // its expanded size. Only the viewport outside it follows the spring.
        val fixedArtwork = remember(expandedRow) {
            val fixed = androidx.compose.ui.unit.Constraints.fixed(expandedRow.width, expandedRow.height)
            Modifier.layout { measurable, constraints ->
                val child = measurable.measure(fixed)
                layout(constraints.maxWidth, constraints.maxHeight) {
                    child.place((constraints.maxWidth - child.width) / 2, (constraints.maxHeight - child.height) / 2)
                }
            }
        }
        val indicatorHeightPx = with(density) { expandedItemHeight.toPx() }
        val currentExpandedTabs = rememberUpdatedState(expandedTabs)
        val currentFullWidthPx = rememberUpdatedState(fullWidthPx)
        val currentPaddingPx = rememberUpdatedState(paddingPx)
        val platterOffset = remember { mutableFloatStateOf(0f) }
        val offsetReturn = remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
        val selectionPressOrigin = remember { mutableStateOf(true) }

        fun logicalTouchX(position: Offset): Float =
            (if (isLtr) position.x else currentFullWidthPx.value - position.x) - currentPaddingPx.value

        fun touchedIndex(logicalX: Float): Int {
            val geometry = currentExpandedTabs.value
            return ((logicalX - geometry.widthPx / 2f) / geometry.stepPx.coerceAtLeast(1f))
                .fastRoundToInt().fastCoerceIn(0, tabItemsState.value.lastIndex)
        }

        fun isAction(index: Int): Boolean {
            val key = tabItemsState.value.getOrNull(index)?.key
            return if (key is io.github.offlineglass.hook.glasmio.GlasmioSlot) key.action else key == 2
        }

        val tabGesture = remember(animationScope, tabItems.size, isLtr, density.density, indicatorHeightPx) {
            var touchAnchor = 0f
            var pressedIndex = -1
            fun settlePlatter() {
                val from = platterOffset.floatValue
                if (from == 0f || offsetReturn.value?.isActive == true) return
                offsetReturn.value = animationScope.launch {
                    animate(from, 0f, animationSpec = spring(1f, 300f, 0.5f)) { value, _ ->
                        platterOffset.floatValue = value
                    }
                }
            }
            GlasmioTabGesture(
                animationScope = animationScope,
                density = density.density,
                initialCenterPx = expandedTabs.center(selectedIndex.toFloat()),
                initialWidthPx = expandedTabWidthPx,
                heightPx = indicatorHeightPx,
                dragCoordinateSpace = { dragCoordinateSpace.value },
                onDragStarted = { position ->
                    selectionPressOrigin.value = compactState.value < 0.05f
                    val geometry = currentExpandedTabs.value
                    val logicalX = logicalTouchX(position)
                    pressedIndex = touchedIndex(logicalX)
                    val start = if (isAction(pressedIndex)) selectedIndexState.value else pressedIndex
                    val center = geometry.center(start.toFloat())
                    touchAnchor = ((logicalX - center) / geometry.widthPx).coerceIn(-0.5f, 0.5f)
                    moveTo(center, geometry.widthPx)
                },
                onDragStopped = { position, isTap ->
                    val compact = compactState.value >= 0.74f
                    val geometry = currentExpandedTabs.value
                    val hit = touchedIndex(logicalTouchX(position) -
                        if (isTap) 0f else touchAnchor * geometry.widthPx)
                    val action = !compact && isAction(hit)
                    val target = if (compact || action) selectedIndexState.value else hit
                    moveTo(geometry.center(target.toFloat()), geometry.widthPx)
                    if (compact) {
                        onExpandState.value()
                    } else if (action) {
                        if (isTap && pressedIndex == hit) stableOnSelected(tabItemsState.value[hit].key)
                    } else if (target != selectedItemIndexState.value) {
                        stableOnSelected(tabItemsState.value[target].key)
                    } else if (isTap && pressedIndex == target) {
                        onReselectState.value?.invoke(tabItemsState.value[target].key)
                    }
                    settlePlatter()
                },
                onDragCancelled = {
                    val geometry = currentExpandedTabs.value
                    moveTo(geometry.center(selectedIndexState.value.toFloat()), geometry.widthPx)
                    settlePlatter()
                },
                onDrag = { position, displacement ->
                    if (compactState.value < 0.74f) {
                        val geometry = currentExpandedTabs.value
                        val center = (logicalTouchX(position) - touchAnchor * geometry.widthPx)
                            .coerceIn(geometry.center(0f), geometry.center(tabItemsState.value.lastIndex.toFloat()))
                        moveTo(center, geometry.widthPx, tracking = true)
                        // Input runs on the UI thread. Only the release needs an animation job.
                        offsetReturn.value?.let { it.cancel(); offsetReturn.value = null }
                        platterOffset.floatValue = displacement.x
                    }
                },
            )
        }
        val selectionMotion = tabGesture.motion
        val onUserSelected: (T) -> Unit = remember(selectionMotion, compactState, stableOnSelected) {
            { key ->
                if (key != 2) {
                    selectionPressOrigin.value = compactState.value < 0.05f
                    selectionMotion.press()
                }
                val reselect = onReselectState.value
                if (key == currentSelectedKey.value && reselect != null) reselect(key)
                else stableOnSelected(key)
                if (key != 2) selectionMotion.release()
            }
        }
        val previousExpandedTabs = remember(selectionMotion) { mutableStateOf(expandedTabs) }
        LaunchedEffect(selectedIndex, expandedTabs, selectionMotion) {
            val center = expandedTabs.center(selectedIndex.toFloat())
            // Route and preference updates only move the indicator. Navigation callbacks
            // belong to user input, including while the bar is fading out on a detail page.
            val geometryChanged = previousExpandedTabs.value != expandedTabs
            previousExpandedTabs.value = expandedTabs
            if (geometryChanged && !tabGesture.isDragging) {
                // A resized row must not retain lift, flex or translation from
                // the selection animation in the previous coordinate space.
                offsetReturn.value?.cancel()
                offsetReturn.value = null
                platterOffset.floatValue = 0f
                selectionMotion.cancelPress()
                selectionMotion.snapTo(center, expandedTabWidthPx)
            } else if (!tabGesture.isDragging) {
                selectionMotion.moveTo(center, expandedTabWidthPx)
            }
        }
        val innerGlassVisibilityState = remember(compactState) {
            derivedStateOf { compactIndicatorVisibility(compactState.value) }
        }
        val indicatorPixels = remember(compactState, selectionMotion, compactInnerWidthPx, compactWidthPx,
            compactSize, expandedItemHeight, density, expandedSize) {
            derivedStateOf(structuralEqualityPolicy()) {
                val progress = compactState.value
                val width = if (progress >= 1f) compactWidthPx else
                    lerp(selectionMotion.widthPx, compactInnerWidthPx, progress)
                val height = if (progress >= 1f) compactSize else
                    androidx.compose.ui.unit.lerp(expandedItemHeight, compactSize - 8.dp, progress)
                IntSize(width.roundToInt().coerceIn(0, expandedSize.width),
                    with(density) { height.roundToPx() }.coerceIn(0, expandedSize.height))
            }
        }
        val indicatorSizeModifier = remember(indicatorPixels) {
            Modifier.layout { measurable, constraints ->
                val size = indicatorPixels.value
                val width = constraints.constrainWidth(size.width)
                val height = constraints.constrainHeight(size.height)
                val placeable = measurable.measure(androidx.compose.ui.unit.Constraints.fixed(width, height))
                layout(width, height) { placeable.placeRelative(0, 0) }
            }
        }
        // An in-flight press can overlap a fold. Attenuate lift and flex with the
        // visible selection instead of dropping both at the first compact frame.
        val selectionFeedback = remember(innerGlassVisibilityState, selectionPressOrigin) {
            derivedStateOf { if (selectionPressOrigin.value) innerGlassVisibilityState.value else 0f }
        }
        val selectionPressProgressState = remember(selectionMotion, selectionFeedback) {
            derivedStateOf { selectionMotion.pressProgress * selectionFeedback.value }
        }
        if (trailingPress != null) {
            // Track the live lens even before the drag commits a destination.
            val end = expandedTabs.center(tabItems.lastIndex.toFloat())
            DisposableEffect(trailingPress, selectionMotion, selectionPressProgressState, end, expandedTabWidthPx) {
                val amount = derivedStateOf {
                    trailingContactProgress(selectionPressProgressState.value, selectionMotion.centerPx,
                        end, expandedTabWidthPx)
                }
                trailingPress.value = amount
                onDispose { if (trailingPress.value === amount) trailingPress.value = null }
            }
        }
        val currentCompactWidthPx = rememberUpdatedState(compactWidthPx)
        val interactiveHighlight = remember(animationScope, isLtr, selectionMotion) {
            InteractiveHighlight(
                animationScope = animationScope,
                position = { size, _ ->
                    val progress = compactState.value
                    val expandedTabCenter = selectionMotion.centerPx
                    val width = currentFullWidthPx.value
                    val inset = currentPaddingPx.value
                    val tabCenter = if (isLtr) inset + expandedTabCenter else width - inset - expandedTabCenter
                    val morphCenter = lerp(tabCenter, currentCompactWidthPx.value / 2f, progress)
                    val fraction = (platterOffset.floatValue / width).fastCoerceIn(-1f, 1f)
                    val currentPanelOffset = inset * fraction.sign * EaseOut.transform(abs(fraction))
                    Offset(
                        x = morphCenter + currentPanelOffset,
                        y = size.height / 2f,
                    )
                },
            )
        }
        fun surfaceTransform(fixedContent: Boolean) = Modifier.graphicsLayer {
            val geometry = surfaceGeometry.value
            val fraction = (platterOffset.floatValue / fullWidthPx).fastCoerceIn(-1f, 1f)
            translationY = verticalShift?.value ?: 0f
            translationX = geometry.compactInset * if (isLtr) 1f else -1f
            translationX += paddingPx * fraction.sign * EaseOut.transform(abs(fraction))
            if (fixedContent) {
                // Center the full-size foreground at the moving platter center.
                // Scale only by subpixel rounding, never squash a glyph or badge.
                val w = minOf(pixels.value.width.toFloat(), size.width).coerceAtLeast(1f)
                val h = minOf(pixels.value.height.toFloat(), size.height).coerceAtLeast(1f)
                scaleX = geometry.visualSize.width / w
                scaleY = geometry.visualSize.height / h
                translationX += (w - size.width) * scaleX * (if (isLtr) .5f else -.5f)
            } else {
                scaleX = geometry.visualSize.width / size.width.coerceAtLeast(1f)
                scaleY = geometry.visualSize.height / size.height.coerceAtLeast(1f)
            }
            transformOrigin = androidx.compose.ui.graphics.TransformOrigin(
                if (isLtr) 0f else 1f,
                0.5f,
            )
        }
        val commonTransform = remember(surfaceGeometry, fullWidthPx, isLtr, verticalShift) { surfaceTransform(false) }
        val artworkTransform = remember(surfaceGeometry, fullWidthPx, isLtr, verticalShift) { surfaceTransform(true) }
        val viewport = remember(movingRow, expandedRow, isLtr, density) {
            val full = Capsule()
            Modifier.graphicsLayer {
                val current = movingRow.value
                shape = if (current.width == expandedRow.width && current.height == expandedRow.height) full
                    else CenteredTabMask(size.width, size.height, current.width, current.height,
                        if (isLtr) LayoutDirection.Ltr else LayoutDirection.Rtl, density)
                clip = true
            }
        }
        val tabContentAlpha = remember {
            { (1f - compactState.value).coerceIn(0f, 1f) }
        }
        val pressProgressState = selectionMotion.pressProgressState
        val expandedWidth = fullWidthPx / density.density
        val platterLength = if (compactMode) compactSize.value else maxOf(expandedWidth, surfaceHeight.value)
        val flexSpringProgress = if (platterLength < 120f) 0f else ((platterLength - 44f) / 116f).coerceIn(0f, 1f)
        val puffPressSpring = remember(flexSpringProgress) {
            val response = .262 + (.314 - .262) * flexSpringProgress
            spring<Float>(.625f, (4.0 * PI * PI / (response * response)).toFloat(), .001f)
        }
        val puffReleaseSpring = remember(flexSpringProgress) {
            val response = .4 + (.36 - .4) * flexSpringProgress
            spring<Float>(lerp(.375f, .6f, flexSpringProgress),
                (4.0 * PI * PI / (response * response)).toFloat(), .001f)
        }
        // Keep the in-flight spring running when only the platter's layout changes.
        val pressed = interactiveHighlight.isPressed
        val platterPuff = animateFloatAsState(
            targetValue = if (pressed) 1f else 0f,
            animationSpec = if (pressed) puffPressSpring else puffReleaseSpring,
            visibilityThreshold = .001f,
            label = "Navigation platter press",
        )
        val selectedIconColorFilterState: State<ColorFilter> = remember(
            compactState,
            selectionPressProgressState,
            colors.content,
        ) {
            derivedStateOf {
                val compactTint = XhsSelectedIconColor
                ColorFilter.tint(
                    androidx.compose.ui.graphics.lerp(
                        compactTint,
                        colors.content,
                        selectionPressProgressState.value * (1f - compactState.value),
                    ),
                )
            }
        }
        val hiddenSelectedIconColorFilterState = navigationLensSourceColorFilter(
            colors, selectedIconColorFilterState,
        )
        val visibleTabContentScale = remember {
            { 1f }
        }
        val lensSourceTabContentScale = remember(selectionPressProgressState, compactState) {
            {
                lerp(1f, 1.16f, selectionPressProgressState.value)
            }
        }
        val selectedContentLateScaleProvider: () -> Float = remember {
            { 1f }
        }
        val panelPressScale = remember(platterPuff, compactProgress, expandedWidth, compactSize, surfaceHeight) {
            derivedStateOf {
                navigationPlatterPressScale(
                    expandedWidth = expandedWidth,
                    expandedHeight = surfaceHeight.value,
                    compactSize = compactSize.value,
                    compactProgress = compactProgress.value,
                    pressProgress = platterPuff.value,
                )
            }
        }
        val pressLayerBlock: GraphicsLayerScope.() -> Unit = remember(panelPressScale) {
            {
                scaleX = panelPressScale.value
                scaleY = panelPressScale.value
            }
        }
        val navigationVisualBounds: (Size) -> Rect = remember(
            panelPressScale, surfaceGeometry, fullWidthPx, isLtr, platterOffset, paddingPx,
            trailingPress, trailingGapPx, density, verticalShift,
        ) {
            { size ->
                val scale = panelPressScale.value
                val geometry = surfaceGeometry.value
                val physicalWidth = geometry.visualSize.width
                val physicalHeight = geometry.visualSize.height
                val fraction = (platterOffset.floatValue / fullWidthPx).fastCoerceIn(-1f, 1f)
                val inset = geometry.compactInset
                val left = if (isLtr) inset else size.width - physicalWidth - inset
                val offset = paddingPx * fraction.sign * EaseOut.transform(abs(fraction))
                val centerX = left + physicalWidth / 2f + offset
                val shiftY = verticalShift?.value ?: 0f
                val reach = if (trailingGapPx > 0f) trailingContactReach(
                    trailingGapPx, density.density, trailingPress?.value?.value ?: 0f,
                ) else 0f
                Rect(
                    centerX - physicalWidth * scale / 2f - if (isLtr) 0f else reach,
                    (size.height - physicalHeight * scale) / 2f + shiftY,
                    centerX + physicalWidth * scale / 2f + if (isLtr) reach else 0f,
                    (size.height + physicalHeight * scale) / 2f + shiftY,
                )
            }
        }
        val contactMember = rememberBottomControlContactMember(
            materialPressProgress = { pressProgressState.value },
            visualBounds = navigationVisualBounds,
            sourceSize = { surfaceGeometry.value.visualSize },
            highlight = {
                val size = surfaceGeometry.value.visualSize
                val position = interactiveHighlight.highlightPosition(size)
                GlassPressHighlight(
                    interactiveHighlight.pressProgress,
                    Offset(position.x / size.width.coerceAtLeast(1f), position.y / size.height.coerceAtLeast(1f)),
                )
            },
        )
        val sharesContactSurface = contactMember?.sharesSurface == true
        val indicatorPanelScale = panelPressScale
        val selectedTabPanelScale: () -> Float = remember(panelPressScale) {
            { panelPressScale.value }
        }
        // Keep the live Glasmio surface and its source observer through both
        // endpoints. A fold only changes the size and transform of this capsule.
        val navigationGlassModifier = if (sharesContactSurface) Modifier.graphicsLayer(pressLayerBlock)
        else remember(
            backdrop,
            containerColor,
            isLight,
            navigationInnerShadows,
            pressProgressState,
            pressLayerBlock,
            appearance,
            materialContext,
        ) {
            Modifier.navigationGlassBackground(
                backdrop = backdrop,
                shape = { Capsule() },
                containerColor = containerColor,
                navigationMaterial = appearance.usesBackdrop,
                innerShadows = navigationInnerShadows,
                isDark = materialContext.isDark,
                materialContext = materialContext,
                pressProgressState = pressProgressState,
                layerBlock = pressLayerBlock,
                appearance = appearance,
            )
        }
        val restingTint = (selectedKey as? io.github.offlineglass.hook.glasmio.GlasmioSlot)?.restingTint
        val hasRestingTint = restingTint != null
        val lensGate = remember(selectionPressProgressState, hasRestingTint) {
            if (hasRestingTint) liftedGlasmioLayer(selectionPressProgressState) else Modifier
        }
        val hiddenLayerBackdropModifier = remember(tabsBackdrop, lensGate) {
            lensGate.layerBackdrop(tabsBackdrop).drawWithContent {
                // LayerBackdrop draws once normally and once into its recording. This
                // hidden source only needs the latter, with the same content and optics.
                if (drawContext.graphicsLayer === tabsBackdrop.graphicsLayer) drawContent()
            }
        }
        // drawWithContent alone still measures a second copy of every tab and
        // label as the platter shrinks. Keep the optics composed, but leave the
        // invisible source and lens unplaced until the first visible frame.
        // The visible resting tint and its own hit surface remain independent.
        val lensLayout = remember(compactState, hasRestingTint, selectionPressProgressState) {
            if (!hasRestingTint) Modifier else {
                val dormant = derivedStateOf(structuralEqualityPolicy()) {
                    compactState.value > 0f && selectionPressProgressState.value <= 0f
                }
                Modifier.layout { measurable, constraints ->
                    if (dormant.value) layout(constraints.minWidth, constraints.minHeight) {}
                    else {
                        val child = measurable.measure(constraints)
                        layout(child.width, child.height) { child.place(0, 0) }
                    }
                }
            }
        }
        val keepLens = hasSelection && (hasRestingTint || !indicatorSettled)
        val indicatorPosition = remember(
            compactState,
            platterOffset,
            selectionMotion,
            indicatorPanelScale,
            isLtr,
            fullWidthPx,
            compactWidthPx,
            paddingPx,
            compactInnerWidthPx,
            surfaceGeometry, verticalShift,
        ) {
            IndicatorPosition {
                // Follow the current tab center while the capsule shrinks, then converge to
                // the compact center. This keeps the first, middle and last tabs symmetric.
                val progress = compactState.value
                val geometry = surfaceGeometry.value
                val currentWidth = geometry.visualSize.width
                val expandedTabCenter = selectionMotion.centerPx
                val tabCenter = if (isLtr) {
                    paddingPx + expandedTabCenter
                } else {
                    fullWidthPx - paddingPx - expandedTabCenter
                }
                val indicatorWidth = if (progress >= 1f) {
                    compactWidthPx
                } else {
                    lerp(selectionMotion.widthPx, compactInnerWidthPx, progress)
                }
                var x: Float
                if (progress >= 1f) {
                    // The transparent compact interaction target follows the material center.
                    val compactOffset = (currentWidth - compactWidthPx).coerceAtLeast(0f) / 2f
                    x = compactOffset * if (isLtr) 1f else -1f
                } else {
                    val targetIndicatorLeft = lerp(
                        tabCenter - indicatorWidth / 2f,
                        compactWidthPx / 2f - indicatorWidth / 2f,
                        progress,
                    )
                    val indicatorLeft = if (progress == 0f) {
                        targetIndicatorLeft
                    } else {
                        targetIndicatorLeft.coerceIn(
                            paddingPx,
                            (currentWidth - paddingPx - indicatorWidth).coerceAtLeast(paddingPx),
                        )
                    }
                    val surfaceBaseLeft = if (isLtr) 0f else fullWidthPx - currentWidth
                    val directionalBase = if (isLtr) 0f else fullWidthPx - indicatorWidth
                    val fraction = (platterOffset.floatValue / fullWidthPx).fastCoerceIn(-1f, 1f)
                    x = surfaceBaseLeft + indicatorLeft - directionalBase +
                        paddingPx * fraction.sign * EaseOut.transform(abs(fraction))
                    x += navigationPanelCenterOffset(
                        indicatorLeft + indicatorWidth / 2f, currentWidth / 2f, indicatorPanelScale.value,
                    )
                }
                x += geometry.compactInset * if (isLtr) 1f else -1f
                Offset(x, verticalShift?.value ?: 0f)
            }
        }
        val indicatorPositionLayerBlock: GraphicsLayerScope.() -> Unit = remember(indicatorPosition) {
            {
                val offset = indicatorPosition.offset()
                translationX = offset.x
                translationY = offset.y
            }
        }
        val indicatorTransform: GraphicsLayerScope.() -> Unit = remember(
            selectionMotion,
            innerGlassVisibilityState,
            selectionFeedback,
            panelPressScale,
            isLtr,
        ) {
            {
                selectionMotion.withIndicatorTransform(panelPressScale.value, selectionFeedback.value, isLtr) { sx, sy, dx ->
                    scaleX = sx
                    scaleY = sy
                    translationX = dx
                }
                alpha = innerGlassVisibilityState.value
                compositingStrategy = CompositingStrategy.ModulateAlpha
            }
        }
        val indicatorBackdropModifier = if (keepLens &&
            (!hasRestingTint || appearance.usesRefraction)) {
            remember(
                sourceBackdrop,
                tabsBackdrop,
                compactState,
                palette,
                containerColor,
                isLight,
                indicatorTransform,
                lensGate,
                hasRestingTint,
                selectionPressProgressState,
                appearance,
                isLtr,
                tabItems.size,
            ) {
                // Both sources read the real layer coordinates. Keeping the transform
                // outside drawPlainBackdrop also lets Glasmio stage the lens planes
                // and skip the unused resting blur while the tab is fully lifted.
                Modifier.graphicsLayer {
                    indicatorTransform()
                    // The external shader outputs only the displaced glyph
                    // and its optical finish. Its uniforms already fade the
                    // effects. Fading the entire layer would cross-fade two
                    // different glyph sizes over a transparent background.
                    if (hasRestingTint && !ExternalGlassScene.external) {
                        alpha *= glasmioLensWeight(selectionPressProgressState.value)
                    }
                }
                    .then(lensGate)
                    .drawPlainBackdrop(
                        backdrop = if (appearance.usesRefraction) sourceBackdrop else emptyBackdrop(),
                        shape = { Capsule() },
                        effects = {
                            if (appearance.usesRefraction) {
                                nativeControlLens(
                                    style = NativeControlLensStyle.TabBarIndicator,
                                    liftProgress = selectionPressProgressState.value,
                                    isDark = !isLight,
                                    liftedContent = tabsBackdrop,
                                )
                            }
                        },
                        onDrawSurface = {
                            if (palette == null && !appearance.usesRefraction) {
                                val indicatorBaseColor = if (isLight) {
                                    Color.Black.copy(alpha = 0.10f)
                                } else {
                                    Color.White.copy(alpha = 0.10f)
                                }
                                drawRect(
                                    androidx.compose.ui.graphics.lerp(
                                        indicatorBaseColor, containerColor, compactState.value,
                                    ),
                                    alpha = 1f - compactState.value,
                                )
                            }
                        },
                    )
            }
        } else {
            Modifier
        }

        // Use identical press geometry, spring flex and visibility for the tint and lens.
        // Keep the tint below the original glyphs so badges retain their native colors.
        val lensGeometry = Modifier.fillMaxSize().nativeControlLensGeometry(
            NativeControlLensStyle.TabBarIndicator,
            horizontalProgress = {
                if (appearance.usesRefraction) selectionPressProgressState.value else 0f
            },
        )

        // The platter's outermost-layer puff carries both ordinary content and the lens.
        // The lifted source retains its additional per-item 1.16 transform.
        CompositionLocalProvider(
            LocalLiquidTabScale provides visibleTabContentScale,
            LocalViewConfiguration provides navigationViewConfiguration,
        ) {
            // The contact surface already consumes the live optical size and
            // offset. Register a fixed anchor so measuring an invisible placeholder
            // cannot publish the previous frame's bounds back into contact layout.
            if (sharesContactSurface && palette == null) {
                Spacer(Modifier.fillMaxSize().onGloballyPositioned { contactMember?.updateCoordinates(it) })
            } else {
                // Glass and unselected tabs follow the panel; the selected item has its own center.
                Box(
                    modifier = Modifier
                        .then(surfaceSizeModifier)
                        .onGloballyPositioned {
                            contactMember?.updateCoordinates(it)
                        },
                ) {
                    // Keep registration outside both transforms so contact geometry cannot feed
                    // its own press magnification back into layout bounds.
                    Box(Modifier.matchParentSize()
                        .then(commonTransform)
                        .then(if (appearance.usesBackdrop && !sharesContactSurface) Modifier.layerBackdrop(ownBarBackdrop, reuseContent = true) else Modifier)
                        .then(navigationGlassModifier)
                        .then(if (palette == null) Modifier else Modifier.drawWithContent {
                            drawContent()
                            drawRoundRect(Color(palette.panel).copy(alpha = tintAlpha),
                                cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.minDimension / 2f))
                        })
                        .then(if (sharesContactSurface) Modifier else interactiveHighlight.modifier))
                }
            }
            // In Gallery the destination is the transparent child window.
            // Remove the stationary platter finish where it will be replayed
            // through the lifted lens. This precedes the resting tint and
            // artwork, and cannot clear pixels in the parent's photo surface.
            val externalPortal = ExternalGlassScene.external && keepLens &&
                appearance.usesRefraction && isRuntimeShaderSupported()
            if (externalPortal) {
                Spacer(lensLayout.graphicsLayer(indicatorPositionLayerBlock)
                    .then(indicatorSizeModifier).then(lensGeometry)
                    .graphicsLayer {
                        indicatorTransform()
                        alpha *= glasmioLensWeight(selectionPressProgressState.value)
                    }
                    .then(lensGate)
                    .drawWithCache {
                        val outline = Capsule().createOutline(size, layoutDirection, this)
                        onDrawBehind { drawOutline(outline, Color.Black, blendMode = BlendMode.DstOut) }
                    })
            }
            if ((palette != null || hasRestingTint) && hasSelection && !indicatorSettled) {
                val fill = if (palette != null) Color(palette.indicator).copy(alpha = tintAlpha)
                    else restingTint ?: Color.Transparent
                // The tint is just a fill, not another optical lens. Keep its
                // layout fixed and apply Glasmio's tab lens expansion at draw time.
                Spacer(Modifier.fillMaxSize().graphicsLayer {
                    indicatorPositionLayerBlock()
                    translationX += (size.width - indicatorPixels.value.width) * (if (isLtr) -.5f else .5f)
                }.graphicsLayer {
                    indicatorTransform()
                    if (palette == null && appearance.usesRefraction) {
                        alpha *= 1f - glasmioLensWeight(selectionPressProgressState.value)
                    }
                }.drawWithCache {
                    val base = indicatorPixels.value
                    val grow = if (appearance.usesRefraction) 16.dp.toPx() * selectionPressProgressState.value else 0f
                    val clip = CenteredTabMask(size.width, size.height,
                        (base.width + grow).roundToInt(), (base.height + grow).roundToInt(), layoutDirection, this)
                    val outline = clip.createOutline(size, layoutDirection, this)
                    onDrawBehind { drawOutline(outline, fill) }
                })
            }
            // Gallery's photos live in a separate surface. Its transparent lens
            // cannot cover the ordinary glyphs behind the magnified artwork.
            // Mirror the actual lens layout (including rounded pixel placement)
            // and keep this cutout away from the platter, tint and source row.
            val artworkCutout = if (externalPortal) {
                lensLayout.graphicsLayer(indicatorPositionLayerBlock)
                    .then(indicatorSizeModifier)
                    .then(lensGeometry)
                    .graphicsLayer {
                        indicatorTransform()
                        // Exactly the mask of the visible portal, including
                        // during release. lensGate removes both at zero lift.
                    }
                    .then(lensGate)
                    .drawWithCache {
                        val outline = Capsule().createOutline(size, layoutDirection, this)
                        onDrawBehind { drawOutline(outline, Color.Black, blendMode = BlendMode.DstOut) }
                    }
            } else null
            VisibleTabArtwork(artworkCutout) {
                // GlasmioSlot replays pre-coloured icons and bypasses the
                // selectedIconColorFilter. While lifted, only the lens owns
                // the accent. Keep the other slot in its normal artwork.
                val plainSelection = artworkCutout != null && remember(selectionPressProgressState) {
                    derivedStateOf { selectionPressProgressState.value > 0f }
                }.value
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .then(artworkTransform)
                        .then(if (compactMode) Modifier.clearAndSetSemantics {} else Modifier)
                        .padding(4.dp)
                        .then(viewport),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    ) {
                        Box(Modifier.fillMaxSize().graphicsLayer(pressLayerBlock)) {
                            FullTabContent(
                                items = stableItems,
                                selectedKey = selectedKey,
                                onSelected = onUserSelected,
                                enabled = !compactMode,
                                alpha = tabContentAlpha,
                                selectedColorFilter = selectedIconColorFilterState,
                                hideSelectedItem = true,
                                expandedRow = expandedRow,
                                movingRow = movingRow,
                                labelMaxWidth = labelMaxWidth,
                                onItemBoundsChanged = onItemBoundsChanged,
                                onItemIconBoundsChanged = onItemIconBoundsChanged,
                            )
                        }
                        if (hasSelection || compactMode) MorphingSelectedNavigationItem(
                            item = selectedItem,
                            compactProgress = compactState,
                            fullWidthPx = fullWidthPx,
                            compactWidthPx = compactWidthPx,
                            surfaceWidthPx = { surfaceGeometry.value.visualSize.width },
                            itemCount = tabItems.size,
                            selectedIndex = selectedIndex,
                            isLtr = isLtr,
                            horizontalInsetPx = paddingPx,
                            expandedTabWidthPx = expandedTabWidthPx,
                            selectedContentLateScale = selectedContentLateScaleProvider,
                            labelAlpha = tabContentAlpha,
                            selectedIconColorFilter = selectedIconColorFilterState,
                            contentColor = colors.content,
                            plainArtwork = plainSelection,
                            panelScale = selectedTabPanelScale,
                            iconAlpha = if (compactItem != null) tabContentAlpha else null,
                            onIconBoundsChanged = onItemIconBoundsChanged?.let { callback ->
                                { bounds -> callback(selectedItem.key, bounds) }
                            },
                        )
                        if (compactItem != null) MorphingSelectedNavigationItem(
                            item = compactItem,
                            compactProgress = compactState,
                            fullWidthPx = fullWidthPx,
                            compactWidthPx = compactWidthPx,
                            surfaceWidthPx = { surfaceGeometry.value.visualSize.width },
                            itemCount = tabItems.size,
                            selectedIndex = 0,
                            isLtr = isLtr,
                            horizontalInsetPx = paddingPx,
                            expandedTabWidthPx = expandedTabWidthPx,
                            selectedContentLateScale = selectedContentLateScaleProvider,
                            labelAlpha = { 0f },
                            iconAlpha = { compactState.value },
                            selectedIconColorFilter = null,
                            contentColor = colors.content,
                            panelScale = selectedTabPanelScale,
                        )
                    }
                }
            }
        }

        if (keepLens && appearance.usesRefraction) {
            CompositionLocalProvider(
                LocalLiquidTabScale provides lensSourceTabContentScale,
                LocalViewConfiguration provides navigationViewConfiguration,
            ) {
                Row(
                    modifier = Modifier
                        .clearAndSetSemantics {}
                        .then(lensLayout)
                        .alpha(0f)
                        .then(hiddenLayerBackdropModifier)
                        .then(surfaceSizeModifier)
                        .then(commonTransform)
                        .graphicsLayer(pressLayerBlock)
                        .padding(horizontal = 4.dp)
                        .navigationContentPadding { 4.dp }
                        .then(fixedArtwork),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    ) {
                        FullTabContent(
                            items = stableItems,
                            selectedKey = selectedKey,
                            onSelected = onUserSelected,
                            enabled = false,
                            alpha = tabContentAlpha,
                            selectedColorFilter = selectedIconColorFilterState,
                            hideSelectedItem = true,
                            expandedRow = expandedRow,
                            movingRow = movingRow,
                            labelMaxWidth = labelMaxWidth,
                            selectedContentSource = true,
                        )
                        MorphingSelectedNavigationItem(
                            item = selectedItem,
                            compactProgress = compactState,
                            fullWidthPx = fullWidthPx,
                            compactWidthPx = compactWidthPx,
                            surfaceWidthPx = { surfaceGeometry.value.visualSize.width },
                            itemCount = tabItems.size,
                            selectedIndex = selectedIndex,
                            isLtr = isLtr,
                            horizontalInsetPx = paddingPx,
                            expandedTabWidthPx = expandedTabWidthPx,
                            selectedContentLateScale = selectedContentLateScaleProvider,
                            labelAlpha = tabContentAlpha,
                            selectedIconColorFilter = hiddenSelectedIconColorFilterState,
                            contentColor = colors.content,
                            selectedContentSource = true,
                        )
                    }
                }
            }
        }

        val coldPage = LocalXhsColdRequest.current
        var coldFrameReady by remember(coldPage, selectedIndex, selectionMotion) { mutableStateOf(false) }
        LaunchedEffect(coldPage, selectedIndex, selectionMotion) {
            val currentPage = (selectedKey as? io.github.offlineglass.hook.glasmio.GlasmioSlot)?.index ?: selectedKey
            if (coldPage == null || currentPage != coldPage.index) return@LaunchedEffect
            // RenderNode property updates can move the lens without executing its draw block.
            // Wait on the motion clock, then invalidate the settled frame once for the commit gate.
            val center = expandedTabs.center(selectedIndex.toFloat())
            do {
                withFrameNanos { }
            } while (tabGesture.isDragging || selectionMotion.isMoving ||
                abs(selectionMotion.centerPx - center) >= .5f || selectionMotion.pressProgress >= .01f)
            coldFrameReady = true
        }
        // Read the child measured by nativeControlLensGeometry. This includes
        // its exact pixel rounding and any overshoot of the lift spring.
        val externalSize = if (ExternalGlassScene.external) remember { mutableStateOf(IntSize.Zero) } else null
        if (hasSelection || compactMode) CompositionLocalProvider(LocalViewConfiguration provides navigationViewConfiguration) {
            Box(
                modifier = Modifier
                    .then(if (coldPage == null) lensLayout else Modifier)
                    .graphicsLayer(indicatorPositionLayerBlock)
                    .then(indicatorSizeModifier)
                    .drawWithContent {
                        drawContent()
                        if (coldFrameReady) coldPage?.settled?.invoke()
                    },
            ) {
                val measured = if (externalSize == null) lensGeometry
                    else lensGeometry.onSizeChanged { externalSize.value = it }
                Box(measured.then(indicatorBackdropModifier))
            }
        }
        if (externalSize != null) {
            // A property-only animation does not redraw the lens contents.
            // Observe its inputs on an independent, empty node. Compose batches
            // their invalidations into a draw, including the final zero-lift
            // frame when the hidden source and lens have stopped recording.
            Spacer(Modifier.matchParentSize().graphicsLayer { }.drawWithContent {
                val panel = navigationVisualBounds(Size(fullWidthPx, expandedHeightPx))
                val lens = externalSize.value
                // The bridge to the search button depends on proximity to the
                // last tab. A fully lifted first tab still has zero contact.
                val contact = trailingPress?.value?.value ?: 0f
                val press = if (keepLens && appearance.usesRefraction && isRuntimeShaderSupported() &&
                    lens.width > 0 && lens.height > 0) {
                    selectionPressProgressState.value
                } else 0f
                val weight = innerGlassVisibilityState.value * glasmioLensWeight(press)
                // The material follows the raw spring and the measured capsule.
                // The transformed rectangle already contains the flex scaling.
                val measuredHeight = if (press != 0f) lens.height.toFloat() else 0f
                if (weight <= 0f) {
                    ExternalGlassMotion.publish(panel, Rect.Zero, 0f, 0f, press, measuredHeight)
                } else {
                    val base = indicatorPixels.value
                    val origin = Alignment.CenterStart.align(base, expandedSize, layoutDirection)
                    val offset = indicatorPosition.offset()
                    // The expanded child is placed in its resting layout with
                    // integer division, then scaled around its own center.
                    val x = origin.x + (base.width - lens.width) / 2 + lens.width * .5f + offset.x
                    val y = origin.y + (base.height - lens.height) / 2 + lens.height * .5f + offset.y
                    selectionMotion.withIndicatorTransform(panelPressScale.value, selectionFeedback.value, isLtr) { sx, sy, dx ->
                        val halfW = lens.width * sx * .5f
                        val halfH = lens.height * sy * .5f
                        ExternalGlassMotion.publish(panel,
                            Rect(x + dx - halfW, y - halfH, x + dx + halfW, y + halfH),
                            weight, contact, press, measuredHeight)
                    }
                }
            })
        }
        if (!compactMode) CompositionLocalProvider(LocalViewConfiguration provides navigationViewConfiguration) {
            // Keep input stationary and full-width while the lens moves to the pressed tab.
            // Per-item click semantics and keyboard activation remain in the content row.
            Box(
                Modifier.then(surfaceSizeModifier)
                    .then(commonTransform)
                    .then(tabGesture.modifier(interactiveHighlight)),
            )
        }
        if (compactMode) CompositionLocalProvider(LocalViewConfiguration provides navigationViewConfiguration) {
            // Once compacting, the entire main platter expands navigation. Keeping this
            // target on the selected indicator would overlap the emerging auxiliary.
            Box(
                Modifier.fillMaxSize()
                    .then(commonTransform)
                    .then(interactiveHighlight.gestureModifier)
                    .clickable(
                        interactionSource = null,
                        indication = null,
                        role = Role.Tab,
                        onClick = { onExpandState.value() },
                    )
                    .semantics(mergeDescendants = true) {
                        contentDescription = (compactItem ?: selectedItem).contentDescription
                        selected = hasSelection && compactItem == null
                    },
            )
        }
        if (hasSelection && appearance.usesRefraction && isRuntimeShaderSupported())
            WarmNavigationLens(!isLight)

    }
    }
}

// The graphics pipeline is process-wide. Do not build a sheet shader for a
// navigation bar, or warm the tab shader again on each window or re-entry.
private val navigationWarmupClaimed = java.util.concurrent.atomic.AtomicBoolean()

@Composable
private fun WarmNavigationLens(dark: Boolean) {
    var warming by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        val queue = android.os.Looper.myQueue()
        val idle = android.os.MessageQueue.IdleHandler {
            warming = navigationWarmupClaimed.compareAndSet(false, true)
            false
        }
        if (!navigationWarmupClaimed.get()) queue.addIdleHandler(idle)
        onDispose { queue.removeIdleHandler(idle) }
    }
    if (!warming) return
    LaunchedEffect(Unit) {
        withFrameNanos { }
        warming = false
    }
    Box(Modifier.size(8.dp).clearAndSetSemantics { }
        .graphicsLayer { alpha = 0.004f }
        .drawPlainBackdrop(
            backdrop = emptyBackdrop(),
            shape = { Capsule() },
            effects = {
                nativeControlLens(
                    style = NativeControlLensStyle.TabBarIndicator,
                    liftProgress = 0.5f,
                    isDark = dark,
                    liftedContent = emptyBackdrop(),
                )
            },
        ))
}

@Composable
private inline fun VisibleTabArtwork(cutout: Modifier?, content: @Composable () -> Unit) {
    if (cutout == null) {
        content()
        return
    }
    Box(
        Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen },
        contentAlignment = Alignment.CenterStart,
    ) {
        content()
        Spacer(cutout)
    }
}

private class CenteredTabMask(
    fullWidth: Float, fullHeight: Float, width: Int, height: Int, direction: LayoutDirection, density: Density,
) : Shape {
    // The cells have identical dimensions. Build one immutable contour for
    // the whole row rather than copying a new path for each label.
    private val outline = Outline.Generic(Path().apply {
        if (width > 0 && height > 0) {
            val bounds = Size(width.toFloat(), height.toFloat())
            addOutline(Capsule().createOutline(bounds, direction, density))
            translate(Offset((fullWidth - width) * .5f, (fullHeight - height) * .5f))
        }
    })
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density) = outline
}

@Composable
private fun <T> FullTabContent(
    items: StableGlassTabItems<T>,
    selectedKey: T,
    onSelected: (T) -> Unit,
    enabled: Boolean,
    alpha: () -> Float,
    selectedColorFilter: State<ColorFilter>,
    expandedRow: FoldTabGeometry,
    movingRow: State<FoldTabGeometry>,
    labelMaxWidth: Dp,
    hideSelectedItem: Boolean = false,
    selectedContentSource: Boolean = false,
    onItemBoundsChanged: ((T, Rect) -> Unit)? = null,
    onItemIconBoundsChanged: ((T, Rect) -> Unit)? = null,
) {
    val scale = LocalLiquidTabScale.current
    val direction = LocalLayoutDirection.current
    val isLtr = direction == LayoutDirection.Ltr
    val density = LocalDensity.current
    val tabWidth = expandedRow.tabWidth
    val capsule = remember { Capsule() }
    // All tabs share the same clip at any given size. This is only an artwork
    // mask. The real Glasmio backdrop, reflection and outer shape stay live.
    val mask = remember(movingRow, expandedRow, direction, density) {
        derivedStateOf {
            val current = movingRow.value
            if (current.tabWidth == tabWidth && current.height == expandedRow.height) capsule
            else CenteredTabMask(tabWidth.toFloat(), expandedRow.height.toFloat(), current.tabWidth,
                current.height, direction, density)
        }
    }
    Layout(
        modifier = Modifier.fillMaxSize(),
        content = {
            items.values.forEachIndexed { index, item ->
                val selected = item.key == selectedKey
                Layout(
                    modifier = Modifier
                        .fillMaxHeight()
                        .then(
                            // A disabled clickable still participates in pointer hit testing.
                            // The invisible source plane must never cover the real tab targets.
                            if (selectedContentSource || !enabled) Modifier else Modifier
                                .clickable(
                                    interactionSource = null,
                                    indication = null,
                                    role = Role.Tab,
                                    onClick = { onSelected(item.key) },
                                )
                                .semantics { this.selected = selected },
                        )
                        .then(
                            if (onItemBoundsChanged != null) Modifier.onGloballyPositioned { coordinates ->
                                onItemBoundsChanged(item.key, coordinates.boundsInWindow())
                            } else Modifier,
                        ),
                    content = {
                        // A separate morphing item paints the selection in both optical planes.
                        // Keep the original hit slot and accessibility label, without measuring
                        // a second invisible glyph, label and capsule on every animation frame.
                        if (selected && hideSelectedItem) {
                            Spacer(Modifier.fillMaxSize().semantics {
                                item.contentDescription?.let { contentDescription = it }
                            })
                        } else Column(
                            modifier = Modifier
                                .fillMaxHeight()
                                .graphicsLayer {
                                    val shift = movingRow.value.shiftFrom(expandedRow, index)
                                    translationX = if (isLtr) shift else -shift
                                    shape = mask.value
                                    clip = true
                                }
                                .graphicsLayer {
                                    this.alpha = alpha()
                                    val contentScale = scale()
                                    scaleX = contentScale
                                    scaleY = contentScale
                                },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            NavigationTabContent(
                                item = item,
                                selected = selected,
                                labelMaxWidth = labelMaxWidth,
                                selectedColorFilter = selectedColorFilter,
                                lensAccent = if (selectedContentSource && item.key != 2) {
                                    XhsSelectedIconColor
                                } else null,
                                onIconBoundsChanged = if (!selectedContentSource) {
                                    onItemIconBoundsChanged?.let { callback -> { bounds -> callback(item.key, bounds) } }
                                } else null,
                            )
                        }
                    },
                ) { measurables, constraints ->
                    val visualWidth = tabWidth
                    val placeable = measurables.single().measure(
                        androidx.compose.ui.unit.Constraints.fixed(visualWidth, constraints.maxHeight),
                    )
                    layout(constraints.maxWidth, constraints.maxHeight) {
                        val offset = when (index) {
                            0 -> 0f
                            items.values.lastIndex -> (constraints.maxWidth - visualWidth).toFloat()
                            else -> (constraints.maxWidth - visualWidth) / 2f
                        }
                        val pixel = offset.roundToInt()
                        placeable.placeRelativeWithLayer(pixel, 0) {
                            translationX = (offset - pixel) * if (layoutDirection == LayoutDirection.Ltr) 1f else -1f
                        }
                    }
                }
            }
        },
    ) { measurables, constraints ->
        // Clickable midpoint slots only exist at rest. During a fold the
        // moving platter owns a single expand target, independent of these slots.
        val placeables = measurables.mapIndexed { index, measurable ->
            val width = (expandedRow.end(index) - expandedRow.start(index)).coerceAtLeast(0)
            measurable.measure(androidx.compose.ui.unit.Constraints.fixed(width, constraints.maxHeight))
        }
        layout(constraints.maxWidth, constraints.maxHeight) {
            placeables.forEachIndexed { index, placeable ->
                placeable.placeRelative(expandedRow.start(index), 0)
            }
        }
    }
}

@Composable
private fun <T> NavigationTabContent(
    item: GlasmioTabItem<T>,
    selected: Boolean,
    labelMaxWidth: Dp,
    selectedColorFilter: State<ColorFilter>? = null,
    selectedIconTint: Color? = null,
    labelAlpha: (() -> Float)? = null,
    labelSize: Modifier = Modifier,
    rasterizeBeforeScale: Boolean = false,
    selectedContentSource: Boolean = false,
    lensAccent: Color? = null,
    iconAlpha: (() -> Float)? = null,
    onIconBoundsChanged: ((Rect) -> Unit)? = null,
) {
    val custom = item.key as? io.github.offlineglass.hook.glasmio.GlasmioCustomItem
    if (custom != null) {
        custom.Content(selected || selectedContentSource || lensAccent != null)
        return
    }
    val native = item.key as? io.github.offlineglass.hook.glasmio.GlasmioSlot
    val colors = LocalGlassColors.current
    val accented = selected || selectedContentSource || lensAccent != null
    if (native != null) {
        val withLabel = native.supportsLabel && !LocalXhsIconOnly.current && item.label.isNotEmpty()
        val iconHeight = ExpandedNavigationIconSize * (LocalXhsBarHeight.current.value / 58f)
        val iconModifier = if (withLabel) Modifier.fillMaxWidth().height(iconHeight) else Modifier.fillMaxSize()
        native.Artwork(accented, iconModifier, reportCenter = !selectedContentSource)
        if (!withLabel) return
    } else XhsNavigationIcon(
        item = item,
        tint = if (selected) selectedIconTint ?: XhsSelectedIconColor else colors.content,
        size = ExpandedNavigationIconSize * (LocalXhsBarHeight.current.value / 58f),
        modifier = Modifier
            .then(
                if (onIconBoundsChanged != null) Modifier.onGloballyPositioned {
                    onIconBoundsChanged(it.boundsInWindow())
                } else Modifier,
            )
            .then(
                if (iconAlpha != null) Modifier.graphicsLayer { alpha = iconAlpha() } else Modifier,
            )
            .then(
                if (item.key != 2 && (lensAccent != null ||
                        selected && (selectedColorFilter != null || rasterizeBeforeScale))) {
                    Modifier.graphicsLayer {
                        colorFilter = lensAccent?.let { ColorFilter.tint(it) } ?: selectedColorFilter?.value
                        if (rasterizeBeforeScale) compositingStrategy = CompositingStrategy.Offscreen
                    }
                } else {
                    Modifier
                },
            ),
    )
    if (!LocalXhsIconOnly.current && item.key != 2) {
        Text(
            text = item.label,
            color = if (native != null) {
                if (accented) native.accent else native.normal ?: colors.content
            } else lensAccent ?: colors.content,
            style = NavigationLabelStyle.copy(
                fontSize = NavigationLabelStyle.fontSize * (LocalXhsBarHeight.current.value / 58f),
            ),
            fontWeight = if (selectedContentSource) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .widthIn(max = labelMaxWidth)
                .then(labelSize)
                .padding(top = 1.dp)
                .then(
                    if (labelAlpha != null || (selected && selectedColorFilter != null) || rasterizeBeforeScale) {
                        Modifier.graphicsLayer {
                            if (labelAlpha != null) {
                                alpha = labelAlpha().coerceIn(0f, 1f)
                            }
                            if (selected && native == null) {
                                selectedColorFilter?.let { colorFilter = it.value }
                            }
                            if (rasterizeBeforeScale) compositingStrategy = CompositingStrategy.Offscreen
                        }
                    } else {
                        Modifier
                    },
                ),
        )
    }
}

@Composable
internal fun <T> BoxScope.MorphingSelectedNavigationItem(
    item: GlasmioTabItem<T>,
    compactProgress: State<Float>,
    fullWidthPx: Float,
    compactWidthPx: Float,
    surfaceWidthPx: () -> Float,
    itemCount: Int,
    selectedIndex: Int,
    isLtr: Boolean,
    horizontalInsetPx: Float,
    expandedTabWidthPx: Float,
    selectedContentLateScale: () -> Float,
    labelAlpha: () -> Float,
    selectedIconColorFilter: State<ColorFilter>?,
    contentColor: Color,
    panelScale: () -> Float = { 1f },
    selectedContentSource: Boolean = false,
    plainArtwork: Boolean = false,
    iconAlpha: (() -> Float)? = null,
    onIconBoundsChanged: ((Rect) -> Unit)? = null,
) {
    val sharedTabScale = LocalLiquidTabScale.current
    val density = LocalDensity.current
    val expandedTabs = remember(fullWidthPx, horizontalInsetPx, expandedTabWidthPx, itemCount) {
        val contentWidth = fullWidthPx - 2f * horizontalInsetPx
        NavigationTabGeometry(
            widthPx = expandedTabWidthPx,
            stepPx = if (itemCount > 1) (contentWidth - expandedTabWidthPx) / (itemCount - 1) else 0f,
        )
    }
    // With a centered column, shrinking its label by h moves both glyph
    // and label down by h/2. Apply that offset on the existing graphics layer.
    val labelHeight = remember(item, LocalXhsIconOnly.current) { mutableFloatStateOf(0f) }
    val labelSize = remember(labelHeight) { Modifier.onSizeChanged { labelHeight.floatValue = it.height.toFloat() } }
    val selectedTabWidthModifier = Modifier.layout { measurable, constraints ->
        // Keep the icon/text recording at its expanded width during the morph.
        // Only the parent moves it to the compact center.
        val width = expandedTabs.widthPx.roundToInt().coerceAtLeast(1)
        val child = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
        val measured = constraints.constrainWidth(width)
        layout(measured, child.height) {
            val offset = (measured - child.width) / 2f
            val pixel = offset.roundToInt()
            child.placeWithLayer(pixel, 0) { translationX = offset - pixel }
        }
    }
    Box(
        modifier = Modifier
            // The actual interactive row (or compact hit surface) owns accessibility.
            .clearAndSetSemantics {}
            .align(Alignment.Center)
            .fillMaxSize()
            .graphicsLayer {
                val progress = compactProgress.value.coerceIn(0f, 1f)
                val expandedContentWidth = fullWidthPx - 2f * horizontalInsetPx
                val compactContentWidth = compactWidthPx - 2f * horizontalInsetPx
                val currentSurfaceWidth = surfaceWidthPx()
                val currentContentWidth = currentSurfaceWidth - 2f * horizontalInsetPx
                val expandedTabCenter = expandedTabs.center(selectedIndex.toFloat())
                val expandedCenter = if (isLtr) {
                    expandedTabCenter
                } else {
                    expandedContentWidth - expandedTabCenter
                }
                val compactCenter = compactContentWidth / 2f
                val targetCenter = lerp(expandedCenter, compactCenter, progress)
                val tabScale = panelScale()
                translationX = targetCenter - currentContentWidth / 2f +
                    navigationPanelCenterOffset(targetCenter, currentContentWidth / 2f, tabScale)
                // The icon keeps its native metrics while its center and title move to the
                // compact target. Only the platter and active lens supply press scaling.
                val scale = sharedTabScale() * selectedContentLateScale() * tabScale
                translationY = labelHeight.floatValue * (1f - labelAlpha().coerceIn(0f, 1f)) * .5f * scale
                scaleX = scale
                scaleY = scale
            },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .then(selectedTabWidthModifier)
                .fillMaxHeight(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            NavigationTabContent(
                item = item,
                selected = !plainArtwork,
                labelMaxWidth = expandedTabs.labelMaxWidth(itemCount, density),
                selectedColorFilter = selectedIconColorFilter,
                selectedIconTint = contentColor,
                labelAlpha = labelAlpha,
                labelSize = labelSize,
                // Match the filtered path's individual raster bounds before the tab
                // scales, even when the opaque parent makes both inner tints redundant.
                rasterizeBeforeScale = true,
                selectedContentSource = selectedContentSource,
                lensAccent = XhsSelectedIconColor.takeIf { selectedContentSource && item.key != 2 },
                iconAlpha = iconAlpha,
                onIconBoundsChanged = onIconBoundsChanged,
            )
        }
    }
}
