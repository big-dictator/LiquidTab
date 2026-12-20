package io.github.offlineglass.ui

import android.graphics.Path
import android.graphics.drawable.Drawable
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateIntOffsetAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import io.github.offlineglass.ui.ManagerMaterialText as Text
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import io.github.offlineglass.config.ControlCenterLayout
import io.github.offlineglass.config.ControlCenterStack
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.hook.adapters.systemui.SystemUiGlassCurve
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import io.github.offlineglass.config.ManagerSettings
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween

internal fun DrawScope.drawStackPreview(artwork: List<ControlCenterIcons.Icon?>, icons: ControlCenterIcons, color: Color,
    selected: Int = -1, lifted: Int = -1) {
    ControlCenterStack.primaryCells.forEachIndexed { index, cell ->
        if (index >= artwork.size) return@forEachIndexed
        if (index == lifted) return@forEachIndexed
        val bounds = ControlCenterStack.primaryBounds(size.width, size.height, cell)
        val diameter = bounds.size
        val center = Offset(bounds.left + diameter / 2f, bounds.top + diameter / 2f)
        if (index == selected) drawCircle(color.copy(alpha = .15f), diameter / 2, center)
        drawCircle(color.copy(alpha = .45f), diameter / 2,
            center, style = Stroke(1.dp.toPx()))
        artwork.getOrNull(index)?.let {
            if (index < ControlCenterStack.DIRECT) {
                stackGlyph(it.drawable, color, center, diameter * icons.stackGlyphRatio(it))
            } else {
                val ink = it.ink
                val side = diameter * ControlCenterStack.MINI_GLYPH_FRACTION
                val extent = if (ink == null) side else side / maxOf(ink.width(), ink.height())
                val origin = if (ink == null) center else Offset(center.x + (.5f - ink.centerX()) * extent,
                    center.y + (.5f - ink.centerY()) * extent)
                drawContext.canvas.save()
                try {
                    drawContext.canvas.clipRect(center.x - side / 2, center.y - side / 2,
                        center.x + side / 2, center.y + side / 2)
                    stackGlyph(it.drawable, color, origin, extent)
                } finally { drawContext.canvas.restore() }
            }
        }
    }
}

internal fun DrawScope.stackGlyph(icon: Drawable, color: Color, center: Offset, size: Float) {
    val half = size / 2
    icon.setBounds((center.x - half).roundToInt(), (center.y - half).roundToInt(),
        (center.x + half).roundToInt(), (center.y + half).roundToInt())
    icon.setTint(color.toArgb())
    drawIntoCanvas { icon.draw(it.nativeCanvas) }
}

private data class StackCardDrag(
    val key: String,
    val origin: IntOffset,
    val grab: Offset,
    val scrollStart: Int,
    val viewportTop: Int,
    val delta: Offset = Offset.Zero,
    val started: Boolean = false,
) {
    fun offset(scroll: Int) = Offset(origin.x + delta.x, origin.y + delta.y + scroll - scrollStart)
}

private data class StackCardResize(val before: ControlCenterStack, val after: ControlCenterStack)

private fun dropStackCard(stack: ControlCenterStack, layout: ControlCenterStack.DetailLayout,
    width: Int, drag: StackCardDrag, scroll: Int): ControlCenterStack {
    val point = drag.offset(scroll) + drag.grab - Offset(0f, drag.viewportTop.toFloat())
    if (point.x !in 0f..width.toFloat() || point.y !in 0f..layout.height.toFloat()) return stack
    val index = layout.bounds.indices.minBy { index ->
        val box = layout.bounds[index]
        val dx = point.x.coerceIn(box.x.toFloat(), (box.x + box.width).toFloat()) - point.x
        val dy = point.y.coerceIn(box.y.toFloat(), (box.y + box.height).toFloat()) - point.y
        dx * dx + dy * dy
    }
    return stack.moveMember(drag.key, index)
}

private fun lerp(start: Float, end: Float, progress: Float) = start + (end - start) * progress

@Composable
internal fun ControlCenterStackEditor(
    stack: ControlCenterStack,
    config: GlassConfig,
    padding: PaddingValues,
    settings: ManagerSettings,
    compactMediaRadius: Float,
    compactMediaRadiusLimit: Float,
    iconMetrics: ControlCenterIcons,
    artworkRevision: Int,
    artwork: (String) -> ControlCenterIcons.Icon?,
    label: (String) -> String,
    subtitle: (String) -> String,
    onRadius: (String, Float) -> Unit,
    onUpdate: (ControlCenterStack) -> Unit,
    onRemove: (String) -> Unit,
) {
    val density = LocalDensity.current
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val dynamicColor = settings.dynamicColor
    val accent = controlCenterAccent(dynamicColor)
    val ink = MaterialTheme.colorScheme.onSurfaceVariant
    val outline = MaterialTheme.colorScheme.outline
    val surface = MiuixTheme.colorScheme.surface
    val liquidActions = settings.liquidGlassEnabled && !settings.solidBarEnabled
    val actionBackdrop = rememberLayerBackdrop {
        drawRect(surface)
        drawContent()
    }
    val liveStack by rememberUpdatedState(stack)
    val liveUpdate by rememberUpdatedState(onUpdate)
    val overrides = remember(config.systemUiControlRadii) { ControlCenterLayout.overrides(config.systemUiControlRadii) }
    val icons = remember(stack.members, artworkRevision, iconMetrics) { stack.members.associate { it.key to artwork(it.key) } }

    var selectedKey by remember { mutableStateOf(stack.members.first().key) }
    var radiusKey by remember { mutableStateOf<String?>(null) }
    var previewRadius by remember(radiusKey) { mutableStateOf<Float?>(null) }
    val radiusMember = stack.members.firstOrNull { it.key == radiusKey }
    BackHandler(radiusMember != null) { radiusKey = null }
    var drag by remember { mutableStateOf<StackCardDrag?>(null) }
    var resize by remember { mutableStateOf<StackCardResize?>(null) }
    var heldProgress by remember { mutableStateOf<Float?>(null) }
    val settle = remember { Animatable(0f) }
    val spring = remember { controlCenterResizeSpring() }
    val displayStack = resize?.before ?: stack
    val selected = displayStack.members.firstOrNull { it.key == selectedKey } ?: displayStack.members.first()
    val isResizing = resize != null
    val morph = if (isResizing) heldProgress ?: settle.value else 0f

    fun prepareResize(key: String) {
        radiusKey = null
        heldProgress = 0f
        val before = liveStack
        resize = StackCardResize(before, before.toggleMemberSize(key))
    }

    fun finishResize(apply: Boolean) {
        val change = resize ?: return
        val progress = heldProgress ?: settle.value
        val commit = apply && liveStack == change.before
        if (commit) liveUpdate(change.after)
        scope.launch {
            settle.snapTo(progress)
            heldProgress = null
            settle.animateTo(if (commit) 1f else 0f, spring)
            if (resize === change) resize = null
        }
    }

    var menuHeight by remember { mutableIntStateOf(0) }
    var actionsHeight by remember { mutableIntStateOf(0) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val horizontal = with(density) { ControlCenterStack.DETAIL_HORIZONTAL_INSET_DP.dp.roundToPx() }
        val vertical = with(density) { ControlCenterStack.DETAIL_VERTICAL_INSET_DP.dp.roundToPx() }
        val gap = with(density) { ControlCenterStack.DETAIL_GAP_DP.dp.roundToPx() }
        val width = (constraints.maxWidth - horizontal * 2).coerceAtLeast(1)
        val height = constraints.maxHeight
        val header = with(density) { padding.calculateTopPadding().roundToPx() }
        val footer = WindowInsets.safeDrawing.getBottom(density)
        val layout = remember(displayStack, width, gap) { displayStack.detailLayout(width, gap) }
        val resizedLayout = remember(resize, width, gap) { resize?.after?.detailLayout(width, gap) }
        val startTop = ((height - layout.height) / 2).coerceAtLeast(maxOf(header, vertical))
        val targetTop = resizedLayout?.let { ((height - it.height) / 2).coerceAtLeast(maxOf(header, vertical)) } ?: startTop
        val top = drag?.viewportTop ?: lerp(startTop.toFloat(), targetTop.toFloat(), morph).roundToInt()
        val proposed = drag?.takeIf { it.started }?.let {
            dropStackCard(displayStack, layout, width, it, scroll.value)
        } ?: displayStack
        val latestDrop by rememberUpdatedState<(StackCardDrag) -> ControlCenterStack> { move ->
            dropStackCard(liveStack, liveStack.detailLayout(width, gap), width, move, scroll.value)
        }
        val proposedLayout = remember(proposed, width, gap) { proposed.detailLayout(width, gap) }

        val bottomGap = with(density) { 14.dp.roundToPx() }
        val bottom = (height - footer - bottomGap - menuHeight).coerceAtLeast(header)
        val radiusIndex = radiusMember?.let(stack.members::indexOf) ?: -1
        val radiusBounds = layout.bounds.getOrNull(radiusIndex)
        val chosenTop = radiusBounds?.let { top + it.y - scroll.value }
        val popupY = if (chosenTop != null && chosenTop + radiusBounds.height + bottomGap > bottom) {
            (chosenTop - menuHeight - bottomGap).coerceIn(header, bottom)
        } else bottom
        LaunchedEffect(radiusKey, menuHeight, width) {
            if (radiusBounds != null && menuHeight > 0 && chosenTop != null &&
                chosenTop + radiusBounds.height + bottomGap > bottom && chosenTop - menuHeight - bottomGap < header) {
                val targetScroll = top + radiusBounds.y + radiusBounds.height - bottom + bottomGap
                scroll.animateScrollTo(targetScroll.coerceIn(0, scroll.maxValue))
            }
        }
        LaunchedEffect(drag?.takeIf { it.started }?.key) {
            while (drag?.started == true) {
                withFrameNanos { }
                val active = drag ?: break
                val pointerY = active.offset(scroll.value).y + active.grab.y - scroll.value
                val edge = with(density) { 48.dp.toPx() }
                if (pointerY > height - footer - actionsHeight - edge) {
                    scroll.scrollBy(((pointerY - height + footer + actionsHeight + edge) / 9f).coerceIn(0f, 26f))
                } else if (pointerY < header + edge) {
                    scroll.scrollBy(((pointerY - header - edge) / 9f).coerceIn(-26f, 0f))
                }
            }
        }

        fun percent(wide: Boolean) =
            overrides[ControlCenterStack.detailCornerGroup(wide)] ?: config.systemUiShadeCornerPercent
        fun nativeRadius(wide: Boolean) = if (!wide && compactMediaRadius > 0f) compactMediaRadius
            else with(density) { ControlCenterStack.detailCornerDp(wide).dp.roundToPx().toFloat() }
        fun maxPercent(bounds: ControlCenterStack.DetailBounds, wide: Boolean): Float {
            val limit = ControlCenterStack.detailRadiusLimit(bounds.width, bounds.height,
                if (wide) Float.POSITIVE_INFINITY else compactMediaRadiusLimit)
            return limit * 100f / nativeRadius(wide)
        }
        fun radius(bounds: ControlCenterStack.DetailBounds, wide: Boolean): Float {
            val requested = if (radiusMember?.wide == wide) previewRadius ?: percent(wide) else percent(wide)
            return ControlCenterStack.detailRadius(bounds.width, bounds.height, nativeRadius(wide), requested,
                if (wide) Float.POSITIVE_INFINITY else compactMediaRadiusLimit)
        }

        val boardHeight = maxOf(layout.height, resizedLayout?.height ?: 0, proposedLayout.height)
        Box(Modifier.fillMaxSize().then(if (liquidActions) Modifier.layerBackdrop(actionBackdrop) else Modifier)
            .verticalScroll(scroll).pointerInput(Unit) {
            detectTapGestures { radiusKey = null }
        }) {
            Box(Modifier.fillMaxWidth().height(with(density) {
                (top + boardHeight + footer + actionsHeight + bottomGap * 2 +
                    if (radiusMember != null) menuHeight else 0).coerceAtLeast(1).toDp()
            })) {
                displayStack.members.forEachIndexed { index, member ->
                    key(member.key) {
                        val bounds = layout.bounds[index]
                        val target = resizedLayout?.bounds?.get(index) ?: bounds
                        val reflow = proposedLayout.bounds[proposed.members.indexOf(member)]
                        val moving = drag?.takeIf { it.started && it.key == member.key }
                        val nextWide = resize?.after?.members?.get(index)?.wide ?: member.wide
                        val wideProgress = lerp(if (member.wide) 1f else 0f, if (nextWide) 1f else 0f, morph)
                        val cardWidth = lerp(bounds.width.toFloat(), target.width.toFloat(), morph)
                        val cardHeight = lerp(bounds.height.toFloat(), target.height.toFloat(), morph)
                        val radiusPx = lerp(radius(bounds, member.wide), radius(target, nextWide), morph)
                        val resting = if (isResizing) {
                            Offset(lerp(bounds.x.toFloat(), target.x.toFloat(), morph),
                                top + lerp(bounds.y.toFloat(), target.y.toFloat(), morph))
                        } else Offset(reflow.x.toFloat(), (top + reflow.y).toFloat())
                        val anchor by animateIntOffsetAsState(IntOffset(resting.x.roundToInt(), resting.y.roundToInt()),
                            animationSpec = if (isResizing || moving != null) snap() else spring(),
                            label = "stack-reflow")
                        val drawnPosition = moving?.offset(scroll.value) ?:
                            if (isResizing) resting else Offset(anchor.x.toFloat(), anchor.y.toFloat())
                        val highlighted = selected.key == member.key || radiusMember?.wide == member.wide
                        val hasGrip = selected.key == member.key && drag == null
                        val outset = if (hasGrip) 14.dp else 0.dp
                        val modifier = Modifier.zIndex(if (moving != null || isResizing && hasGrip) 2f else 0f)
                            .absoluteOffset {
                                IntOffset(horizontal + drawnPosition.x.roundToInt() - outset.roundToPx(),
                                    drawnPosition.y.roundToInt() - outset.roundToPx())
                            }
                            .requiredSize(with(density) { cardWidth.toDp() } + outset * 2,
                                with(density) { cardHeight.toDp() } + outset * 2)
                        val name = label(member.key)
                        val detail = subtitle(member.key)
                        val interaction = remember { MutableInteractionSource() }
                        val pressed by interaction.collectIsPressedAsState()
                        val latestBounds by rememberUpdatedState(bounds)
                        val latestTop by rememberUpdatedState(top)
                        val resizeActive by rememberUpdatedState(isResizing)
                        val path = remember(cardWidth, cardHeight, radiusPx, config.systemUiShadeContinuousCorners, config.systemUiGlasmioCurve) {
                            if (config.systemUiShadeContinuousCorners) {
                                SystemUiGlassCurve.stackDetail(cardWidth, cardHeight, radiusPx, continuous = true, glasmio = config.systemUiGlasmioCurve).asComposePath()
                            } else Path().apply {
                                addRoundRect(0f, 0f, cardWidth, cardHeight, radiusPx, radiusPx, Path.Direction.CW)
                            }.asComposePath()
                        }
                        Box(modifier, contentAlignment = Alignment.Center) {
                            Box(Modifier.requiredSize(with(density) { cardWidth.toDp() }, with(density) { cardHeight.toDp() })
                                .semantics { contentDescription = listOf(name, detail).filter(String::isNotBlank).joinToString("，") }
                                .clickable(interactionSource = interaction, indication = null, enabled = !isResizing, role = Role.Button) {
                                    selectedKey = member.key
                                    radiusKey = member.key.takeUnless { radiusMember?.wide == member.wide }
                                }
                                .pointerInput(member.key) {
                                    detectDragGesturesAfterLongPress(
                                        onDragStart = { grab ->
                                            if (!resizeActive) {
                                                val item = latestBounds
                                                selectedKey = member.key
                                                radiusKey = null
                                                drag = StackCardDrag(member.key, IntOffset(item.x, latestTop + item.y),
                                                    grab, scroll.value, latestTop)
                                            }
                                        },
                                        onDrag = { event, delta ->
                                            drag?.let {
                                                event.consume()
                                                val travel = it.delta + delta
                                                drag = it.copy(delta = travel,
                                                    started = it.started || travel.getDistance() >= viewConfiguration.touchSlop)
                                            }
                                        },
                                        onDragEnd = {
                                            drag?.takeIf { it.started && it.key == member.key }?.let(latestDrop)
                                                ?.takeUnless { it == liveStack }?.let(liveUpdate)
                                            drag = null
                                        },
                                        onDragCancel = { drag = null },
                                    )
                                }) {
                                Canvas(Modifier.matchParentSize()) {
                                    if (pressed || highlighted) drawPath(path, accent.copy(alpha = if (pressed) .20f else .12f))
                                    drawPath(path, if (highlighted) accent else outline,
                                        style = Stroke(if (highlighted) 2.dp.toPx() else 1.dp.toPx()))
                                }
                                StackDetailCardContent(icons[member.key], name, detail,
                                    if (highlighted) accent else ink, cardHeight, wideProgress, iconMetrics)
                            }
                            if (hasGrip) for (side in listOf(-1, 1)) {
                                val resized = displayStack.toggleMemberSize(member.key).detailLayout(width, gap).bounds[index]
                                val travelLimit = with(density) { (abs(resized.width - bounds.width) * .7f).coerceAtLeast(48.dp.toPx()) }
                                var grip by remember(side) { mutableStateOf<LayoutCoordinates?>(null) }
                                Canvas(Modifier.align(if (side < 0) Alignment.BottomStart else Alignment.BottomEnd)
                                    .size(46.dp)
                                    .onGloballyPositioned { grip = it }
                                    .semantics { contentDescription = if (side < 0) "左侧尺寸把手" else "右侧尺寸把手" }
                                    .pointerInput(member.key, member.wide, side, travelLimit) {
                                        awaitEachGesture {
                                            val down = awaitFirstDown(pass = PointerEventPass.Initial)
                                            if (resizeActive) return@awaitEachGesture
                                            val origin = grip?.takeIf { it.isAttached }?.localToRoot(down.position)
                                                ?: return@awaitEachGesture
                                            prepareResize(member.key)
                                            down.consume()
                                            var released = false
                                            try {
                                                while (true) {
                                                    val change = awaitPointerEvent(PointerEventPass.Initial).changes
                                                        .firstOrNull { it.id == down.id } ?: break
                                                    val local = grip?.takeIf { it.isAttached }?.localToRoot(change.position)
                                                        ?: break
                                                    val travel = local - origin
                                                    val projected = if (member.wide) -travel.x * side - travel.y * .45f
                                                        else abs(travel.x) + travel.y * .45f
                                                    heldProgress = dampedControlCenterResize((projected / travelLimit).coerceIn(0f, 1f))
                                                    change.consume()
                                                    if (!change.pressed) {
                                                        released = true
                                                        break
                                                    }
                                                }
                                            } finally {
                                                finishResize(released && (heldProgress ?: 0f) >= .5f)
                                            }
                                        }
                                    }) {
                                    val corner = radiusPx.coerceIn(0f, minOf(cardWidth, cardHeight) * .5f)
                                    drawControlCenterResizeHandle(accent, side, corner, 14.dp.toPx())
                                }
                            }
                        }
                    }
                }
            }
        }

        val actionsShape = remember { BottomBarSquircleShape(CornerSize(36.dp), -1f) }
        val buttonShape = remember { BottomBarSquircleShape(CornerSize(50), -1f) }
        val backdrop = actionBackdrop.takeIf { liquidActions }
        val buttonTint = Color(0xFFE2E2E2)
        val buttonInk = Color(0xFF222222)
        AnimatedVisibility(radiusMember == null, modifier = Modifier.align(Alignment.BottomCenter),
            enter = fadeIn(tween(180)), exit = fadeOut(tween(150))) {
            Row(Modifier.padding(horizontal = 18.dp)
                .padding(bottom = with(density) { (footer + bottomGap).toDp() }).fillMaxWidth()
                .onSizeChanged { actionsHeight = it.height }
                .shadow(12.dp, actionsShape, clip = false)
                .then(outlineActionSurface(backdrop, surface, actionsShape, settings.glass, blurRadius = 2f))
                .padding(10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlineActionButton(if (selected.wide) "2×2 方框" else "1×4 横条", Modifier.weight(1f).height(52.dp),
                    backdrop, buttonShape, buttonTint, buttonInk, settings.glass, enabled = !isResizing && drag == null) {
                    prepareResize(selected.key)
                    finishResize(apply = true)
                }
                OutlineActionButton("移出叠放", Modifier.weight(1f).height(52.dp),
                    backdrop, buttonShape, buttonTint, buttonInk, settings.glass, enabled = !isResizing && drag == null) {
                    onRemove(selected.key)
                }
            }
        }
        AnimatedContent(radiusMember?.key, transitionSpec = {
            (fadeIn(tween(180)) togetherWith fadeOut(tween(150))).using(null)
        }, label = "stackRadiusPopup") { memberKey ->
            val index = stack.members.indexOfFirst { it.key == memberKey }
            val member = stack.members.getOrNull(index) ?: return@AnimatedContent
            val bounds = layout.bounds.getOrNull(index) ?: return@AnimatedContent
            val wide = member.wide
            val max = maxPercent(bounds, wide)
            key(wide) {
                ControlCenterRadiusPopup(
                    label = if (wide) "1 × 4 横条" else "2 × 2 方框",
                    hasRadius = true,
                    current = previewRadius ?: percent(wide),
                    maxPercent = max,
                    dynamicColor = dynamicColor,
                    modifier = Modifier.offset { IntOffset(0, popupY) }.onSizeChanged { menuHeight = it.height },
                    onValueChange = { previewRadius = it },
                    onValueChangeFinished = {
                        previewRadius?.let { onRadius(ControlCenterStack.detailCornerGroup(wide), it) }
                        previewRadius = null
                    },
                )
            }
        }
    }
}

@Composable
private fun StackDetailCardContent(icon: ControlCenterIcons.Icon?, title: String, subtitle: String, color: Color,
    height: Float, wideProgress: Float, iconMetrics: ControlCenterIcons) {
    val density = LocalDensity.current
    val inset = ControlCenterStack.DETAIL_CONTENT_INSET_DP.dp
    val chip = iconMetrics.fusionButtonDiameter?.let { with(density) { it.toDp() } } ?: ControlCenterStack.DETAIL_CHIP_FALLBACK_DP.dp
    val square = with(density) {
        ControlCenterStack.detailInsets(false, height.roundToInt(), chip.roundToPx(), inset.roundToPx(),
            ControlCenterStack.DETAIL_LABEL_GAP_DP.dp.roundToPx())
    }
    val wide = with(density) {
        ControlCenterStack.detailInsets(true, height.roundToInt(), chip.roundToPx(), inset.roundToPx(),
            ControlCenterStack.DETAIL_LABEL_GAP_DP.dp.roundToPx())
    }
    val chipInset = lerp(square.chip.toFloat(), wide.chip.toFloat(), wideProgress)
    var textHeight by remember { mutableIntStateOf(0) }
    Canvas(Modifier.absoluteOffset {
        IntOffset(chipInset.roundToInt(), chipInset.roundToInt())
    }.size(chip)) {
        drawCircle(color.copy(alpha = .15f))
        icon?.let { stackGlyph(it.drawable, color, center, size.minDimension * iconMetrics.stackGlyphRatio(it)) }
    }
    val labelX = lerp(square.labelStart.toFloat(), wide.labelStart.toFloat(), wideProgress)
    val end = with(density) { lerp(square.labelEnd.toFloat(), wide.labelEnd.toFloat(), wideProgress).toDp() }
    Column(Modifier.absoluteOffset {
        IntOffset(0, lerp(height - textHeight - square.labelBottom, (height - textHeight) * .5f, wideProgress).roundToInt())
    }.fillMaxWidth().padding(start = with(density) { labelX.toDp() }, end = end)
        .onSizeChanged { textHeight = it.height }, horizontalAlignment = BiasAlignment.Horizontal(1f - 2f * wideProgress)) {
        Text(title, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, color = color)
        if (subtitle.isNotBlank()) Text(subtitle, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = color.copy(alpha = .8f))
    }
}
