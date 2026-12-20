package io.github.offlineglass.ui

import android.database.ContentObserver
import android.graphics.Path
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateIntOffsetAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.snap
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import io.github.offlineglass.config.ControlCenterArrangement
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.zIndex
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import io.github.offlineglass.ui.ManagerMaterialText as Text
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.offlineglass.config.ControlCenterBlueprint
import io.github.offlineglass.config.ControlCenterLayout
import io.github.offlineglass.config.ControlCenterStack
import io.github.offlineglass.config.ControlCenterMediaCardMetrics
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.config.ManagerSettings
import io.github.offlineglass.hook.adapters.systemui.SystemUiGlassCurve
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.drawBackdrop
import io.github.offlineglass.rendering.GlassEdgeHighlight
import io.github.offlineglass.rendering.NativeBackdropBlur

internal data class OutlineToolbar(val hint: String?, val end: androidx.compose.ui.unit.Dp)
internal val LocalOutlineToolbar = staticCompositionLocalOf<MutableState<OutlineToolbar?>?> { null }

internal val LocalControlCenterStackPage = staticCompositionLocalOf<MutableState<String?>?> { null }

@Composable
internal fun ShadeMaterialAction(onClick: () -> Unit) {
    if (LocalDemoScene.current != null) return SystemToolbarButton("材质", Icons.Rounded.Tune, onClick)
    Row(Modifier.heightIn(min = 48.dp).clickable(role = Role.Button, onClick = onClick)
        .padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        top.yukonga.miuix.kmp.basic.Icon(Icons.Rounded.Tune, contentDescription = null, modifier = Modifier.size(22.dp))
        top.yukonga.miuix.kmp.basic.Text(managerText("材质"))
    }
}

private data class OutlineDrag(
    val key: String,
    val originX: Int,
    val originY: Int,
    val pointerY: Float,
    val scrollStart: Int,
    val grabX: Float,
    val delta: Offset = Offset.Zero,
    val started: Boolean = false,
    val stack: String? = null,
    val chip: ControlCenterStack.ChipBounds? = null,
)

private data class StackDissolve(val group: ControlCenterLayout.Control, val survivor: ControlCenterLayout.Control,
    val member: Int, val groupRadius: Float, val survivorRadius: Float)

@Composable
internal fun ControlCenterOutlineEditor(
    config: GlassConfig,
    padding: PaddingValues,
    settings: ManagerSettings,
    save: (GlassConfig) -> Unit,
) {
    val dynamicColor = settings.dynamicColor
    val confirm = LocalManagerConfirmation.current
    val toolbar = LocalOutlineToolbar.current
    DisposableEffect(toolbar) { onDispose { toolbar?.value = null } }
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val resolver = context.contentResolver
    val icons = remember(context, configuration) { ControlCenterIcons(context) }
    var blueprint by remember(context, configuration) { mutableStateOf(ControlCenterBlueprint.read(context)) }
    var fusionHeight by remember(configuration) {
        mutableStateOf(ControlCenterBlueprint.fusionHeight(configuration.orientation))
    }
    fun readCardLabels() = listOf("card:wifi", "card:cell").mapNotNull { key ->
        ControlCenterBlueprint.cardLabel(key)?.let { key to it }
    }.toMap()
    var cardLabels by remember { mutableStateOf(readCardLabels()) }
    var artworkRevision by remember { mutableIntStateOf(0) }
    DisposableEffect(resolver, configuration) {
        fun read() {
            blueprint = ControlCenterBlueprint.read(context)
            fusionHeight = ControlCenterBlueprint.fusionHeight(configuration.orientation)
        }
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) = read()
        }
        val labelObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                cardLabels = readCardLabels()
                artworkRevision++
            }
        }
        runCatching {
            resolver.registerContentObserver(ControlCenterBlueprint.orderUri, false, observer)
            resolver.registerContentObserver(Settings.Secure.getUriFor(ControlCenterBlueprint.TILES), false, observer)
            resolver.registerContentObserver(Settings.Secure.getUriFor(ControlCenterBlueprint.WORDLESS), false, observer)
            resolver.registerContentObserver(Settings.Secure.getUriFor(ControlCenterBlueprint.DEVICE_CONTROL), false, observer)
            resolver.registerContentObserver(ControlCenterBlueprint.cardLabelUri, false, labelObserver)
        }
        cardLabels = readCardLabels()
        artworkRevision++
        onDispose {
            resolver.unregisterContentObserver(observer)
            resolver.unregisterContentObserver(labelObserver)
        }
    }
    var selectedKey by rememberSaveable { mutableStateOf<String?>(null) }
    var preview by remember(selectedKey) { mutableStateOf<Float?>(null) }
    val nativeLayout = blueprint?.snapshot
    if (nativeLayout == null) {
        Box(Modifier.fillMaxSize().padding(padding).padding(24.dp), contentAlignment = Alignment.Center) {
            Text("当前系统的控制中心资源不可用。", style = MaterialTheme.typography.bodyLarge)
        }
        return
    }
    val saved = remember(config.systemUiControlArrangement, nativeLayout.width) {
        ControlCenterArrangement.decode(config.systemUiControlArrangement)
            ?.takeIf { it.board.width == nativeLayout.width }
    }
    val fusionEnabled = blueprint?.fusionEnabled != false
    val base = remember(saved, nativeLayout, fusionEnabled) {
        val native = ControlCenterArrangement(nativeLayout, hidden = if (fusionEnabled) emptySet() else setOf("fusion"))
        val current = saved?.includeNativeTiles(nativeLayout.controls.map { it.key })
        if (fusionEnabled) current ?: native else current?.withoutDeviceCenter() ?: native
    }
    LaunchedEffect(fusionEnabled) {
        if (!fusionEnabled && selectedKey == "fusion") selectedKey = null
    }
    var draft by remember(fusionEnabled) { mutableStateOf<ControlCenterArrangement?>(null) }
    var drag by remember(fusionEnabled) { mutableStateOf<OutlineDrag?>(null) }
    var editSelection by remember { mutableStateOf<String?>(null) }
    var selectedStackMember by remember { mutableStateOf<String?>(null) }
    var dissolvingStack by remember { mutableStateOf<StackDissolve?>(null) }
    val dissolveProgress = remember(dissolvingStack) { Animatable(0f) }
    LaunchedEffect(dissolvingStack) {
        if (dissolvingStack != null) {
            dissolveProgress.animateTo(1f, controlCenterResizeSpring())
            dissolvingStack = null
        }
    }
    val stackPageState = LocalControlCenterStackPage.current ?: remember { mutableStateOf<String?>(null) }
    var stackPage by stackPageState
    DisposableEffect(stackPageState) { onDispose { stackPageState.value = null } }
    val scroll = remember { ScrollState(0) }
    var stackDropError by remember { mutableStateOf(false) }
    var layoutError by remember { mutableStateOf(false) }
    fun persistEdit(next: ControlCenterArrangement): ControlCenterArrangement? {
        val updated = next.withoutFusionTwoRows()
        val current = draft ?: base
        if (current == updated) return null
        val encoded = updated.forStorage()?.encode() ?: run { layoutError = true; return null }
        if (ControlCenterArrangement.decode(encoded) == null) {
            layoutError = true
            return null
        }
        layoutError = false
        stackDropError = false
        save(config.copy(systemUiControlArrangement = encoded))
        return updated
    }
    fun edit(next: ControlCenterArrangement) {
        persistEdit(next)?.let { draft = it }
    }
    fun endEdit() {
        drag = null
        draft = null
        editSelection = null
        selectedStackMember = null
        stackPage = null
        stackDropError = false
        layoutError = false
    }
    fun withLiveFusion(source: ControlCenterArrangement): ControlCenterArrangement =
        fusionHeight?.takeIf { source.visible.any { control -> control.key == "fusion" && control.fixedFusionColumns == null } }
            ?.let(source::previewFusionTwoRows) ?: source
    val storedArrangement = draft ?: base
    val arrangement = remember(storedArrangement, fusionHeight) { withLiveFusion(storedArrangement) }
    val customized = saved != null || (draft != null && draft != base)
    val display = remember(arrangement, customized) {
        arrangement.displayLayout(alignTallControls = customized)
    }
    val layout = remember(arrangement.board, display) {
        val height = maxOf(arrangement.board.height, display.controls.maxOfOrNull { it.y + it.height } ?: 0)
        arrangement.board.copy(height = height, controls = display.controls)
    }
    val editing = draft != null
    val editingLayout = editing && selectedKey == null
    val panelSurface = MiuixTheme.colorScheme.surface
    val panelButton = Color(0xFFE2E2E2)
    val liquidActions = settings.liquidGlassEnabled && !settings.solidBarEnabled
    val actionBackdrop = rememberLayerBackdrop {
        drawRect(panelSurface)
        drawContent()
    }
    val liveArrangement by rememberUpdatedState(arrangement)
    val liveDisplay by rememberUpdatedState(display)
    val liveBase by rememberUpdatedState(base)
    val liveEdit by rememberUpdatedState<(ControlCenterArrangement) -> Unit>(::edit)
    val livePersistEdit by rememberUpdatedState<(ControlCenterArrangement) -> ControlCenterArrangement?>(::persistEdit)
    LaunchedEffect(fusionHeight) { drag = null }
    BackHandler(enabled = editing) { if (stackPage != null) stackPage = null else endEdit() }
    fun stackArtwork(key: String): ControlCenterIcons.Icon? {
        ControlCenterBlueprint.stackIcon(key)?.let(icons::nativeTile)?.let { art ->
            val title = ControlCenterBlueprint.tileIcon(key)?.label?.takeIf { it.isNotBlank() }
            return art.copy(label = title ?: icons.forControl(key)?.label)
        }
        val active = cardLabels[key]?.active == true
        return if (key == "card:wifi" || key == "card:cell") icons.cardIcon(key, active)
        else ControlCenterBlueprint.tileIcon(key)?.let(icons::nativeTile) ?: icons.forControl(key)
    }
    val media = layout.controls.firstOrNull { it.key == "media" }
        ?: arrangement.board.controls.firstOrNull { it.key == "media" }
    val detailKey = draft?.stack(stackPage.orEmpty())?.key
    AnimatedContent(detailKey, modifier = Modifier.fillMaxSize(), transitionSpec = {
        val direction = if (targetState != null) 1 else -1
        (fadeIn(tween(210)) + slideInHorizontally(tween(230)) { direction * it / 5 }) togetherWith
            (fadeOut(tween(170)) + slideOutHorizontally(tween(210)) { -direction * it / 5 })
    }, label = "controlCenterPage") { pageKey ->
    if (pageKey != null) {
        val liveDetail = draft?.stack(pageKey)
        var retainedDetail by remember(pageKey) { mutableStateOf(liveDetail) }
        SideEffect { if (liveDetail != null) retainedDetail = liveDetail }
        val detailStack = liveDetail ?: retainedDetail ?: return@AnimatedContent
        val compactMedia = media ?: layout.controls.firstOrNull { it.key == detailStack.key } ?: return@AnimatedContent
        val mediaRadiusLimit = icons.mediaCardMetrics?.compactRadiusLimit(compactMedia) ?: compactMedia.limit
        ControlCenterStackEditor(detailStack, config, padding, settings, compactMedia.nativeRadius,
            mediaRadiusLimit, icons, artworkRevision, ::stackArtwork,
            label = { key -> cardLabels[key]?.title ?: if (key == "card:wifi" || key == "card:cell") {
                icons.cardTitle(key) ?: controlName(key)
            } else {
                stackArtwork(key)?.label ?: controlName(key)
            } },
            subtitle = { key -> cardLabels[key]?.subtitle.orEmpty() },
            onRadius = { group, value ->
                save(config.copy(systemUiControlRadii =
                    ControlCenterLayout.withOverride(config.systemUiControlRadii, group, value)))
            },
            onUpdate = { next -> draft?.updateStack(next)?.let(::edit) },
            onRemove = { key ->
                val updated = draft?.removeStackMember(detailStack.key, key)
                if (updated != null) {
                    edit(updated)
                    if (updated.stack(detailStack.key) == null) stackPage = null
                }
            })
        return@AnimatedContent
    }
    val overrides = remember(config.systemUiControlRadii) { ControlCenterLayout.overrides(config.systemUiControlRadii) }
    val selected = layout.controls.firstOrNull { it.key == selectedKey }
    val selectedGroup = selected?.cornerGroup
    val groupControls = remember(layout, selectedGroup) {
        layout.controls.filter { it.cornerGroup == selectedGroup }
    }
    fun expandedMetrics(control: ControlCenterLayout.Control) =
        icons.expandedCardMetrics.takeIf { control.cornerGroup == ControlCenterLayout.EXPANDED_CARD_RADIUS_GROUP }
    fun radiusLimit(control: ControlCenterLayout.Control): Float =
        expandedMetrics(control)?.maxRadius(control.width.toFloat(), control.height.toFloat())
            ?: when {
                control.key.startsWith(ControlCenterStack.PREFIX) ->
                    icons.mediaCardMetrics?.compactRadiusLimit(media ?: control) ?: media?.limit ?: control.limit
                control.key == "media" -> icons.mediaCardMetrics
                    ?.maxRadius(control.width.toFloat(), control.height.toFloat(), control.wideMedia) ?: control.limit
                else -> control.limit
            }
    fun nativeRadius(control: ControlCenterLayout.Control) = expandedMetrics(control)?.nativeRadius
        ?: media?.nativeRadius?.takeIf { control.key.startsWith(ControlCenterStack.PREFIX) } ?: control.nativeRadius
    fun maxPercent(control: ControlCenterLayout.Control) = nativeRadius(control).let {
        if (it > 0f) radiusLimit(control) * 100f / it else 100f
    }
    fun radiusAt(control: ControlCenterLayout.Control, value: Float) =
        (nativeRadius(control) * value / 100f).coerceIn(0f, radiusLimit(control))
    fun percent(control: ControlCenterLayout.Control) =
        (control.cornerOverride(overrides)
            ?: if (control.circular) 100f else config.systemUiShadeCornerPercent)
            .coerceIn(0f, maxPercent(control))
    fun commit(group: String, value: Float) {
        preview = null
        save(config.copy(systemUiControlRadii =
            ControlCenterLayout.withOverride(config.systemUiControlRadii, group, value)))
    }
    BackHandler(enabled = selected != null) { selectedKey = null }
    val density = LocalDensity.current
    fun OutlineDrag.dropTarget(scrollOffset: Int) = IntOffset(
        (originX + delta.x).roundToInt(),
        (originY + delta.y + scrollOffset - scrollStart).roundToInt(),
    )
    val layoutTopInset = with(density) { padding.calculateTopPadding().roundToPx() }
    fun extract(move: OutlineDrag): ControlCenterArrangement? {
        val group = move.stack ?: return null
        val source = liveDisplay.controls.firstOrNull { it.key == group } ?: return null
        val target = move.dropTarget(scroll.value)
        val x = target.x + move.grabX
        val y = move.pointerY + move.delta.y + scroll.value - (layoutTopInset - liveArrangement.top).coerceAtLeast(0)
        if (x >= source.x && x < source.x + source.width && y >= source.y && y < source.y + source.height) return null
        if (x !in 0f..liveArrangement.board.width.toFloat() || y < liveArrangement.top) return null
        return liveArrangement.dropStackMember(group, move.key, target.x, liveDisplay.gridY(target.y))
    }
    fun hoverAt(move: OutlineDrag): Pair<String, Boolean>? {
        if (!move.started) return null
        val single = ControlCenterStack.accepts(move.key)
        if (!single && liveArrangement.stack(move.key) == null) return null
        val x = move.originX + move.grabX + move.delta.x
        val y = move.pointerY + move.delta.y + scroll.value - (layoutTopInset - liveArrangement.top).coerceAtLeast(0)
        return liveDisplay.controls.firstOrNull { control ->
            control.key != move.key && control.key != move.stack &&
                ((single && move.stack == null && ControlCenterStack.accepts(control.key)) || liveArrangement.stack(control.key) != null) &&
                x > control.x + control.width * .06f && x < control.x + control.width * .94f &&
                y > control.y + control.height * .06f && y < control.y + control.height * .94f
        }?.let { control ->
            val central = x > control.x + control.width * .15f && x < control.x + control.width * .85f &&
                y > control.y + control.height * .16f && y < control.y + control.height * .84f
            control.key to (central || liveArrangement.stack(control.key) != null)
        }
    }
    val stackHover by remember(scroll, layoutTopInset) {
        derivedStateOf { drag?.let(::hoverAt) }
    }
    val hoverKey = stackHover?.first
    val groupTarget = hoverKey.takeIf { stackHover?.second == true }
    val liveHover by rememberUpdatedState(hoverKey)
    val proposed by remember(scroll, layoutTopInset) {
        derivedStateOf {
            drag?.takeIf { it.started }?.let { move ->
                if (liveHover != null) return@let null
                if (move.stack != null) return@let extract(move)
                val target = move.dropTarget(scroll.value)
                liveArrangement.move(move.key, target.x, liveDisplay.gridY(target.y))
            }
        }
    }
    val proposedPositions = remember(proposed) { proposed?.alignedControls()?.associateBy { it.key }.orEmpty() }
    val accent = controlCenterAccent(dynamicColor)
    var menuHeight by remember { mutableIntStateOf(0) }
    val insetTop = with(density) { padding.calculateTopPadding().roundToPx() }
    val systemBottom = WindowInsets.safeDrawing.getBottom(density)
    var editorHeight by remember { mutableIntStateOf(0) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val width = constraints.maxWidth.toFloat()
        val edge = with(density) { 48.dp.toPx() }
        LaunchedEffect(drag?.takeIf { it.started }?.key) {
            while (drag?.started == true) {
                withFrameNanos { }
                val activeDrag = drag ?: break
                val pointer = activeDrag.pointerY + activeDrag.delta.y
                val bottomEdge = constraints.maxHeight - systemBottom - editorHeight - edge
                when {
                    pointer > bottomEdge -> scroll.scrollBy(((pointer - bottomEdge) / 9f).coerceIn(0f, 26f))
                    pointer < insetTop + edge -> scroll.scrollBy(((pointer - insetTop - edge) / 9f).coerceIn(-26f, 0f))
                }
            }
        }
        val height = constraints.maxHeight.toFloat()
        val gap = with(density) { 18.dp.toPx() }
        val cardHeight = menuHeight.toFloat()
        // Keep native coordinates while allowing the outlines to scroll behind the shared top blur.
        val topOffset = (insetTop - arrangement.top).coerceAtLeast(0)
        val bottom = (height - systemBottom - cardHeight - gap).coerceAtLeast(gap)
        val menuTop = (insetTop + gap).coerceAtMost(bottom)
        val selectedTop = selected?.let { it.y + topOffset - scroll.value }
        val above = selectedTop?.minus(gap + cardHeight)
        val fitsBelow = selectedTop != null && selectedTop + selected.height + gap <= bottom
        val editTarget = layout.controls.firstOrNull { it.key == editSelection }
        val editCardHeight = if (selectedKey != null) {
            maxOf(editorHeight, menuHeight + systemBottom + with(density) { 12.dp.roundToPx() })
        } else editorHeight
        val editTargetTop = editTarget?.let { it.y + topOffset - scroll.value }
        val editCardTop = height - editCardHeight
        val editAbove = editTargetTop?.minus(gap + editCardHeight)
        val editFitsBelow = editTargetTop == null || editTargetTop + editTarget.height + gap <= editCardTop
        val editLift by animateIntOffsetAsState(IntOffset(0,
            if (!editFitsBelow && editAbove != null && editAbove >= insetTop) (editAbove - editCardTop).roundToInt() else 0),
            animationSpec = tween(180), label = "editorAvoidsSelection")
        val start = (width - layout.width) / 2f
        val right = nativeLayout.controls.filterNot { it.key == "edit" }.maxOf { it.x + it.width }
        val hint = when {
            layoutError -> "当前尺寸无法放入网格，请调整位置后重试"
            stackDropError -> "每组最多叠放 7 个按钮，叠放需要 2×2 网格"
            drag?.started == true && drag?.stack == null && ControlCenterStack.accepts(drag?.key.orEmpty()) ->
                "拖到另一按钮中央松手叠放，拖到边缘换位"
            else -> null
        }
        val end = with(density) { (width - start - right).coerceAtLeast(0f).toDp() }
        SideEffect { toolbar?.value = OutlineToolbar(hint, end) }
        val outline = MaterialTheme.colorScheme.outline
        LaunchedEffect(selected?.key, menuHeight, layout, bottom, editing) {
            if (editing) return@LaunchedEffect
            if (selected == null || menuHeight == 0 || fitsBelow || (above != null && above >= menuTop)) return@LaunchedEffect
            val to = selected.y + selected.height + topOffset - (bottom - gap).roundToInt()
            scroll.animateScrollTo(to.coerceIn(0, scroll.maxValue))
        }
        val menuClearance = when {
            editing -> editorHeight + gap.roundToInt()
            selected != null -> menuHeight + gap.roundToInt()
            else -> 0
        }
        Box(Modifier.fillMaxSize().then(if (liquidActions) Modifier.layerBackdrop(actionBackdrop) else Modifier)
            .verticalScroll(scroll).pointerInput(Unit) {
            detectTapGestures { selectedKey = null }
        }) {
            Box(Modifier.fillMaxWidth().height(with(density) {
                (maxOf(layout.height, proposed?.board?.height ?: 0) + topOffset + systemBottom + menuClearance)
                    .coerceAtLeast(1).toDp()
            })) {
            layout.controls.forEach { control ->
            key(control.key) {
                val activeDrag = drag?.takeIf { it.started && it.key == control.key }
                val position = proposedPositions[control.key] ?: control
                val restingOffset by animateIntOffsetAsState(
                    IntOffset((start + position.x).roundToInt(), position.y + topOffset),
                    animationSpec = if (editing && editSelection == control.key) snap() else spring(),
                    label = "control-center-reflow",
                )
                val inRadiusGroup = selectedGroup == control.cornerGroup
                val isSelected = inRadiusGroup || editSelection == control.key || groupTarget == control.key
                val stack = arrangement.stack(control.key)
                val previewStack = proposed?.stack(control.key) ?: stack
                val stackIcons = remember(previewStack, artworkRevision, cardLabels, icons) {
                    previewStack?.members?.map { stackArtwork(it.key) }.orEmpty()
                }
                val lifted = drag?.takeIf { it.started && it.stack == control.key }?.key
                val liftedIndex = previewStack?.members?.indexOfFirst { it.key == lifted } ?: -1
                fun directMemberAt(point: Offset): Int {
                    val count = minOf(stack?.members?.size ?: 0, ControlCenterStack.DIRECT)
                    return (0 until count).firstOrNull { index ->
                        val chip = ControlCenterStack.primaryBounds(control.width.toFloat(), control.height.toFloat(),
                            ControlCenterStack.primaryCells[index])
                        val half = chip.size * .5f
                        (point - Offset(chip.left + half, chip.top + half)).getDistanceSquared() <= half * half
                    } ?: -1
                }
                val hitMember by rememberUpdatedState<(Offset) -> Int>(::directMemberAt)
                val currentStack by rememberUpdatedState(stack)
                var pressedMember by remember(control.key) { mutableIntStateOf(-1) }
                val liveControl by rememberUpdatedState(control)
                var dragCoordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
                val currentTopOffset by rememberUpdatedState(topOffset)
                val interaction = remember { MutableInteractionSource() }
                val pressed = interaction.collectIsPressedAsState()
                val value = if (inRadiusGroup) preview ?: percent(control) else percent(control)
                val isNetworkCard = ControlCenterLayout.isNetworkCard(control.key)
                val cardLabel = cardLabels[control.key]
                val activeCard = cardLabel?.active ?: true
                val tileArt = remember(control.key, artworkRevision) { ControlCenterBlueprint.tileIcon(control.key) }
                val icon = remember(icons, control.key, activeCard, tileArt) {
                    if (control.key == "fusion") null
                    else if (isNetworkCard) icons.cardIcon(control.key, activeCard)
                    else tileArt?.let(icons::nativeTile) ?: icons.forControl(control.key)
                }
                val nativeTitle = remember(icons, control.key) { if (isNetworkCard) icons.cardTitle(control.key) else null }
                val name = cardLabel?.title ?: nativeTitle ?: icon?.label ?: controlName(control.key)
                val glyphColor = if (isSelected) accent else MaterialTheme.colorScheme.onSurfaceVariant
                val tile = control.key.startsWith("tile:")
                val resizableTile = tile || isNetworkCard
                val fusion = control.key == "fusion"
                val mediaCard = control.key == "media"
                val metrics = icons.cardMetrics
                var liveResize by remember(control.key) { mutableStateOf<Float?>(null) }
                var resizeSide by remember(control.key) { mutableIntStateOf(0) }
                var verticalResize by remember(control.key) { mutableStateOf(false) }
                val columns = if (fusion) control.fusionSize?.columns ?: 4 else if (control.wideMedia) 4 else if (control.circular) 1 else 2
                fun resize(source: ControlCenterArrangement, width: Int, side: Int): ControlCenterArrangement? {
                    val next = source.resizeFromHandle(control.key, width, fromLeft = side < 0) ?: return null
                    return if (fusion) withLiveFusion(next) else next
                }
                val resizeOptions = remember(arrangement, control, editingLayout, editSelection, fusionHeight) {
                    if (!editingLayout || !(resizableTile || fusion || mediaCard) || editSelection != control.key) emptyMap()
                    else listOf(-1, 1).associateWith { side ->
                        val widths = if (mediaCard) listOf(2, 4) else if (fusion) listOf(2, 3, 4) else listOf(1, 2)
                        widths.filter { it != columns }.mapNotNull { width ->
                            val next = resize(arrangement, width, side)
                            next?.visible?.firstOrNull { it.key == control.key }?.let { (width - columns) to it }
                        }.toMap()
                    }.filterValues { it.isNotEmpty() }
                }
                val heightOption = remember(arrangement, control, fusionHeight, editingLayout, editSelection) {
                    if (editingLayout && editSelection == control.key && fusion && columns == 4) {
                        arrangement.lockFusionSingleRow(!control.fusionSingleRowLocked)?.let(::withLiveFusion)
                            ?.visible?.firstOrNull { it.key == control.key }
                    } else null
                }
                val settle = remember { Animatable(0f) }
                var settling by remember { mutableStateOf(false) }
                var settleJob by remember { mutableStateOf<Job?>(null) }
                val resizeScope = rememberCoroutineScope()
                val progress = liveResize ?: if (settling) settle.value else 0f
                val options = if (verticalResize) heightOption?.let { mapOf(1 to it) }.orEmpty()
                    else resizeOptions[resizeSide].orEmpty()
                fun stage(index: Int) = options[index] ?: control
                val detents = options.keys + 0
                val lower = detents.filter { it <= progress }.maxOrNull() ?: 0
                val upper = detents.filter { it >= progress }.minOrNull() ?: 0
                val fraction = if (upper == lower) 0f else (progress - lower) / (upper - lower)
                val end = stage(upper)
                val startShape = stage(lower)
                fun interpolate(start: Float, end: Float) = start + (end - start) * fraction
                val resizeSpring = remember { controlCenterResizeSpring() }
                val w = interpolate(startShape.width.toFloat(), end.width.toFloat())
                val h = interpolate(startShape.height.toFloat(), end.height.toFloat())
                val radius = interpolate(radiusAt(startShape, if (startShape === control) value else percent(startShape)),
                    radiusAt(end, if (end === control) value else percent(end)))
                val mediaExpansion = interpolate(if (startShape.wideMedia) 1f else 0f, if (end.wideMedia) 1f else 0f)
                val resizeShift = interpolate(startShape.x.toFloat(), end.x.toFloat()) - control.x
                val handlesVisible = activeDrag == null && resizeOptions.isNotEmpty()
                val outset = if (handlesVisible) 14.dp else 0.dp
                val wideFraction = if (resizableTile) interpolate(
                    if (startShape.circular) 0f else 1f, if (end.circular) 0f else 1f) else 0f
                val curve = config.systemUiShadeContinuousCorners
                val expandedCurve = if (fraction < .5f) startShape.expandedFusion else end.expandedFusion
                val sliderCurve = (!expandedCurve && !isNetworkCard && ControlCenterLayout.usesSliderCurve(control.key)) ||
                    wideFraction > 0f
                val path = remember(w, h, radius, curve, value >= 100f, control.circular, sliderCurve, config.systemUiGlasmioCurve) {
                    when {
                        control.circular && w <= h + .5f && value >= 100f -> Path().apply {
                            addCircle(w / 2f, h / 2f, minOf(w, h) / 2f, Path.Direction.CW)
                        }
                        curve -> SystemUiGlassCurve.contour(w, h, radius, slider = sliderCurve, glasmio = config.systemUiGlasmioCurve)
                        else -> Path().apply { addRoundRect(0f, 0f, w, h, radius, radius, Path.Direction.CW) }
                    }.asComposePath()
                }
                Box(
                    Modifier.zIndex(if (activeDrag == null && liveResize == null && !settling) 0f else 1f)
                        .alpha(if (dissolvingStack?.survivor?.key == control.key) {
                            ((dissolveProgress.value - .76f) / .24f).coerceIn(0f, 1f)
                        } else 1f)
                        .absoluteOffset {
                            if (activeDrag == null) IntOffset(restingOffset.x + resizeShift.roundToInt() - outset.roundToPx(),
                                restingOffset.y - outset.roundToPx()) else {
                                val target = activeDrag.dropTarget(scroll.value)
                                IntOffset((start + target.x).roundToInt(), target.y + topOffset)
                            }
                        }
                        .requiredSize(with(density) { w.toDp() } + outset * 2, with(density) { h.toDp() } + outset * 2),
                    contentAlignment = Alignment.Center,
                ) {
                Box(Modifier.requiredSize(with(density) { w.toDp() }, with(density) { h.toDp() })
                        .semantics { contentDescription = listOfNotNull(name, cardLabel?.subtitle?.takeIf(String::isNotBlank)).joinToString("，") }
                        .clickable(interactionSource = interaction, indication = null, role = Role.Button) {
                            val member = stack?.members?.getOrNull(pressedMember)?.key
                            if (draft != null && selectedKey != null) {
                                if (!inRadiusGroup) endEdit()
                                selectedKey = control.key
                            } else if (member != null) {
                                if (draft == null) draft = base
                                selectedKey = null
                                editSelection = control.key
                                selectedStackMember = member
                            } else if (draft != null) {
                                editSelection = control.key
                                selectedStackMember = null
                            }
                            else selectedKey = control.key.takeUnless { inRadiusGroup }
                        }
                        .then(if (stack == null) Modifier else Modifier.pointerInput(control.key) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                                pressedMember = hitMember(down.position)
                            }
                        })
                        .then(if (control.key == "edit") Modifier else Modifier
                            .onGloballyPositioned { dragCoordinates = it }
                            .pointerInput(control.key) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                val press = awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
                                val local = press.position
                                val origin = dragCoordinates?.takeIf { it.isAttached }?.localToRoot(local)
                                    ?: return@awaitEachGesture
                                // Track the same pointer in root coordinates while the tile moves,
                                // resize handles appear and the board scrolls underneath it.
                                try {
                                    val item = liveControl
                                    selectedKey = null
                                    if (draft == null) draft = liveBase
                                    editSelection = item.key
                                    val index = hitMember(local)
                                    val member = currentStack?.members?.getOrNull(index)
                                    val chip = member?.let {
                                        ControlCenterStack.primaryBounds(item.width.toFloat(), item.height.toFloat(),
                                            ControlCenterStack.primaryCells[index])
                                    }
                                    selectedStackMember = member?.key
                                    drag = OutlineDrag(member?.key ?: item.key, item.x + (chip?.left ?: 0f).roundToInt(),
                                        item.y + (chip?.top ?: 0f).roundToInt(), item.y + currentTopOffset + local.y - scroll.value,
                                        scroll.value, local.x - (chip?.left ?: 0f), stack = item.key.takeIf { chip != null }, chip = chip)

                                    while (true) {
                                        val change = awaitPointerEvent(PointerEventPass.Initial).changes
                                            .firstOrNull { it.id == press.id } ?: return@awaitEachGesture
                                        val point = dragCoordinates?.takeIf { it.isAttached }?.localToRoot(change.position)
                                            ?: return@awaitEachGesture
                                        change.consume()
                                        val travel = point - origin
                                        drag = drag?.let {
                                            it.copy(delta = travel, started = it.started || travel.getDistance() >= viewConfiguration.touchSlop)
                                        }
                                        if (!change.pressed) break
                                    }
                                    val move = drag?.takeIf { it.started }
                                    // Use the final pointer position even if Compose has not
                                    // committed the hover highlight before ACTION_UP.
                                    val hit = move?.let(::hoverAt)
                                    val destination = hit?.first
                                    val existing = destination?.takeIf { liveArrangement.stack(it) != null }
                                    if (move != null && existing != null) {
                                        val merged = liveArrangement.stackWith(move.key, existing)
                                        if (merged == null) stackDropError = true else {
                                            liveEdit(merged)
                                            editSelection = existing
                                            selectedStackMember = null
                                        }
                                    } else if (move?.stack != null) {
                                        extract(move)?.let { next ->
                                            val group = liveArrangement.stack(move.stack)
                                            if (group?.members?.size == 2) {
                                                val index = group.members.indexOfFirst { it.key != move.key }
                                                val survivor = next.alignedControls().firstOrNull { it.key == group.members[index].key }
                                                val anchor = liveDisplay.controls.firstOrNull { it.key == group.key }
                                                if (anchor != null && survivor != null) {
                                                    dissolvingStack = StackDissolve(anchor, survivor, index,
                                                        radiusAt(anchor, percent(anchor)), radiusAt(survivor, percent(survivor)))
                                                }
                                            }
                                            liveEdit(next)
                                            editSelection = move.stack.takeIf { next.stack(it) != null } ?: move.key
                                            selectedStackMember = null
                                        }
                                    } else if (move != null) {
                                        val merge = hit?.takeIf { it.second }?.first
                                        if (merge != null) {
                                            val merged = liveArrangement.stackWith(move.key, merge)
                                            if (merged != null) {
                                                liveEdit(merged)
                                                editSelection = merged.stacks.firstOrNull { stack ->
                                                    stack.members.any { it.key == move.key }
                                                }?.key
                                            } else stackDropError = true
                                        } else {
                                            val target = move.dropTarget(scroll.value)
                                            liveArrangement.move(move.key, target.x, liveDisplay.gridY(target.y))
                                                ?.let(liveEdit)
                                        }
                                    }
                                } finally {
                                    drag = null
                                }
                            }
                        }),
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(Modifier.matchParentSize()) {
                        if (pressed.value || isSelected) {
                            drawPath(path, accent.copy(alpha = if (pressed.value) .20f else .12f))
                        }
                        drawPath(path, if (isSelected) accent else outline, style = Stroke(if (isSelected) 2.dp.toPx() else 1.dp.toPx()))
                        if (stack != null) drawStackPreview(stackIcons, icons, glyphColor,
                            selected = previewStack?.members?.indexOfFirst { it.key == selectedStackMember } ?: -1,
                            lifted = liftedIndex)
                        if (control.key == "media") icons.mediaCardMetrics?.let { media ->
                            val cover = if (mediaExpansion > 0f) icons.wideMediaCoverExample else icons.mediaCoverExample
                            drawMediaCorners(media, radius, glyphColor, cover, icons.mediaDeviceExample,
                                mediaExpansion, curve && mediaExpansion > 0f, config.systemUiGlasmioCurve)
                            if (mediaExpansion > 0f) media.wideLayout(size.width.roundToInt(), size.height.roundToInt())?.let {
                                drawWideMediaPreview(it, glyphColor.copy(alpha = mediaExpansion), icons.mediaPlaybackExamples)
                            }
                        }
                        if (icon != null) {
                            val available = minOf(size.width, size.height)
                            val viewport = metrics.iconSize.toFloat().coerceAtMost(available)
                            val nativeSize = if (isNetworkCard) viewport else icons.sizeFor(icon, control.slider, available)
                            val iconSize = if (tile && wideFraction > 0f) {
                                val cardSize = icons.wideGlyphExtent(icon, minOf(nativeSize, viewport).roundToInt())
                                nativeSize + (cardSize - nativeSize) * wideFraction
                            } else nativeSize
                            val centerX = (size.width - iconSize) / 2f
                            val cardX = metrics.iconStart + (metrics.iconSize - iconSize) / 2f
                            val x = (centerX + (cardX - centerX) * wideFraction).roundToInt()
                            val margin = icons.sliderIconBottomMargin?.toFloat() ?: available / 4f
                            val y = (if (control.slider) size.height - iconSize - margin else (size.height - iconSize) / 2f)
                                .coerceAtLeast(0f).roundToInt()
                            val extent = iconSize.roundToInt()
                            icon.drawable.setBounds(x, y, x + extent, y + extent)
                            icon.drawable.setTint(glyphColor.toArgb())
                            drawIntoCanvas { icon.drawable.draw(it.nativeCanvas) }
                        }
                    }
                    if (wideFraction > .45f) {
                        val leading = metrics.labelLeft(w.roundToInt())
                        Column(Modifier.fillMaxWidth().alpha(
                            ((wideFraction - .45f) / .55f).coerceIn(0f, 1f)).padding(
                            start = with(density) { leading.toDp() },
                            end = with(density) { metrics.labelEnd.toDp() },
                        )) {
                            Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodyMedium,
                                fontSize = with(density) { metrics.titleSize.toSp() },
                                fontWeight = FontWeight.Medium, color = glyphColor)
                            if (isNetworkCard) Text(cardLabel?.subtitle.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodySmall,
                                fontSize = with(density) { metrics.subtitleSize.toSp() },
                                color = glyphColor.copy(alpha = .70f))
                        }
                    } else if (stack == null && !resizableTile && icon == null && mediaExpansion < .65f &&
                        w >= with(density) { 42.dp.toPx() } && h >= with(density) { 24.dp.toPx() }) {
                        Text(name, Modifier.padding(horizontal = 6.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.labelSmall,
                            color = glyphColor)
                    }
                }
                if (handlesVisible) for ((side, sizes) in resizeOptions) {
                    var handleCoordinates by remember(side) { mutableStateOf<LayoutCoordinates?>(null) }
                    val nearest = sizes.keys.minBy { kotlin.math.abs(it) }
                    val travelLimit = with(density) {
                        val target = sizes.getValue(nearest)
                        (kotlin.math.abs(target.width - control.width) * .7f / kotlin.math.abs(nearest)).coerceAtLeast(48.dp.toPx())
                    }
                    val minStep = minOf(0, sizes.keys.min())
                    val maxStep = maxOf(0, sizes.keys.max())
                    val atEdge = arrangement.touchesGridEdge(control, fromLeft = side < 0)
                    Canvas(Modifier.align(if (side < 0) Alignment.BottomStart else Alignment.BottomEnd)
                        .zIndex(1f).size(46.dp)
                        .onGloballyPositioned { handleCoordinates = it }
                        .semantics { contentDescription = if (side < 0) "左侧尺寸把手" else "右侧尺寸把手" }
                        .pointerInput(control.key, columns, side, travelLimit, minStep, maxStep, heightOption, atEdge, width) {
                            awaitEachGesture {
                                val down = awaitFirstDown(pass = PointerEventPass.Initial)
                                if (liveResize != null || settling) return@awaitEachGesture
                                val startInRoot = handleCoordinates?.takeIf { it.isAttached }?.localToRoot(down.position)
                                    ?: return@awaitEachGesture
                                // A mixed-size card still shrinks inward, even at an edge.
                                // Use the remaining screen width for its outward expansion gesture.
                                val outwardLimit = if (atEdge && minStep < 0 && maxStep > 0) {
                                    val remaining = if (side < 0) startInRoot.x else width - startInRoot.x
                                    (remaining / maxStep).coerceIn(1f, travelLimit)
                                } else travelLimit
                                settleJob?.cancel()
                                settling = false
                                resizeSide = side
                                verticalResize = false
                                liveResize = 0f
                                down.consume()
                                var released = false
                                var axisChosen = false
                                try {
                                    while (true) {
                                        val change = awaitPointerEvent(PointerEventPass.Initial).changes
                                            .firstOrNull { it.id == down.id } ?: break
                                        val point = handleCoordinates?.takeIf { it.isAttached }?.localToRoot(change.position)
                                            ?: break
                                        val travel = point - startInRoot
                                        if (!axisChosen && travel.getDistance() >= viewConfiguration.touchSlop) {
                                            verticalResize = heightOption != null &&
                                                kotlin.math.abs(travel.y) > kotlin.math.abs(travel.x)
                                            axisChosen = true
                                        }
                                        val horizontal = travel.x * side
                                        val projected = if (atEdge && minStep == 0) kotlin.math.abs(horizontal) else horizontal
                                        val directed = projected + travel.y * .45f
                                        val step = if (heightOption != null && !axisChosen) 0f
                                            else if (verticalResize && heightOption != null) {
                                                val distance = kotlin.math.abs(heightOption.height - control.height)
                                                    .toFloat().coerceAtLeast(48.dp.toPx())
                                                val delta = if (control.fusionSingleRowLocked) travel.y else -travel.y
                                                (delta / distance).coerceIn(0f, 1f)
                                            } else (directed / if (directed > 0f) outwardLimit else travelLimit)
                                                .coerceIn(minStep.toFloat(), maxStep.toFloat())
                                        liveResize = dampedControlCenterResize(step)
                                        change.consume()
                                        if (!change.pressed) { released = true; break }
                                    }
                                } finally {
                                    val current = liveResize ?: 0f
                                    val steps = if (verticalResize) listOf(0, 1) else sizes.keys + 0
                                    val snapped = if (released) steps.minBy { kotlin.math.abs(it - current) } else 0
                                    val next = when {
                                        snapped == 0 -> null
                                        verticalResize -> liveArrangement.lockFusionSingleRow(!control.fusionSingleRowLocked)
                                        else -> resize(liveArrangement, columns + snapped, side)
                                    }
                                    val previous = draft
                                    val committed = next?.let(livePersistEdit)
                                    settleJob = resizeScope.launch {
                                        settle.snapTo(current)
                                        settling = true
                                        liveResize = null
                                        settle.animateTo(if (committed == null) 0f else snapped.toFloat(), resizeSpring)
                                        if (committed != null && draft === previous) draft = committed
                                        settling = false
                                        verticalResize = false
                                    }
                                }
                            }
                        }) {
                        val corner = radius.coerceIn(0f, minOf(w, h) * .5f)
                        drawControlCenterResizeHandle(accent, side, corner, outset.toPx())
                    }
                }
                }
            }
            }
            drag?.takeIf { it.started }?.let { move ->
                val chip = move.chip ?: return@let
                val position = move.dropTarget(scroll.value)
                val art = remember(move.key, artworkRevision, cardLabels) { stackArtwork(move.key) }
                val diameter = with(density) { chip.size.toDp() }
                Canvas(Modifier.zIndex(3f).absoluteOffset {
                    IntOffset((start + position.x).roundToInt(), position.y + topOffset)
                }.size(diameter)) {
                    drawCircle(accent.copy(alpha = .16f))
                    drawCircle(accent, style = Stroke(2.dp.toPx()))
                    art?.let { stackGlyph(it.drawable, accent, center, size.minDimension * icons.stackGlyphRatio(it)) }
                }
            }
            dissolvingStack?.let { transition ->
                val fraction = dissolveProgress.value
                val from = transition.group
                val to = transition.survivor
                fun blend(a: Float, b: Float) = a + (b - a) * fraction
                val w = blend(from.width.toFloat(), to.width.toFloat())
                val h = blend(from.height.toFloat(), to.height.toFloat())
                val art = remember(to.key, artworkRevision, cardLabels) { stackArtwork(to.key) }
                val member = ControlCenterStack.primaryBounds(from.width.toFloat(), from.height.toFloat(),
                    ControlCenterStack.primaryCells[transition.member])
                val ink = MaterialTheme.colorScheme.onSurfaceVariant
                Canvas(Modifier.zIndex(2f).absoluteOffset {
                    IntOffset((start + blend(from.x.toFloat(), to.x.toFloat())).roundToInt(),
                        blend(from.y.toFloat(), to.y.toFloat()).roundToInt() + topOffset)
                }.size(with(density) { w.toDp() }, with(density) { h.toDp() })
                    .alpha(((1f - fraction) / .24f).coerceIn(0f, 1f))) {
                    val r = blend(transition.groupRadius, transition.survivorRadius)
                    val path = SystemUiGlassCurve.contour(size.width, size.height, r, slider = true, glasmio = config.systemUiGlasmioCurve).asComposePath()
                    drawPath(path, outline, style = Stroke(1.dp.toPx()))
                    art?.let {
                        val ratio = icons.stackGlyphRatio(it)
                        val finalIcon = if (to.circular) minOf(to.width, to.height) * ratio else icons.cardMetrics.iconSize.toFloat()
                        val finalX = if (to.circular) to.width * .5f else icons.cardMetrics.iconStart + finalIcon * .5f
                        stackGlyph(it.drawable, ink, Offset(blend(member.left + member.size * .5f, finalX),
                            blend(member.top + member.size * .5f, to.height * .5f)), blend(member.size * ratio, finalIcon))
                    }
                }
            }
            }
        }
        val radiusCard: @Composable (String, Modifier) -> Unit = radiusCard@{ popupKey, placement ->
            val control = layout.controls.firstOrNull { it.key == popupKey } ?: return@radiusCard
            val group = control.cornerGroup
            val peers = layout.controls.filter { it.cornerGroup == group }
            val limit = peers.minOfOrNull(::maxPercent) ?: 100f
            val title = if (group.startsWith("radius:")) {
                group.removePrefix("radius:").replace("x", " × ") + " 控件"
            } else controlName(control.key)
            key(group) {
                ControlCenterRadiusPopup(title, control.nativeRadius > 0f, preview ?: percent(control).coerceAtMost(limit),
                    limit, dynamicColor, modifier = placement.onSizeChanged { menuHeight = it.height },
                    mixed = preview == null && peers.any { percent(it) != percent(control) },
                    onValueChange = { preview = it },
                    onValueChangeFinished = { preview?.let { commit(group, it) } })
            }
        }
        AnimatedContent(if (editing) selectedKey ?: "layout-actions" else null,
            modifier = Modifier.align(Alignment.BottomCenter).offset { editLift }, contentAlignment = Alignment.BottomCenter,
            transitionSpec = {
                if (initialState != null && targetState != null) {
                    (fadeIn(tween(190)) togetherWith fadeOut(tween(150))).using(
                        SizeTransform(clip = false) { _, _ -> tween(220) })
                } else {
                    (fadeIn(tween(180)) togetherWith fadeOut(tween(150))).using(null)
                }
            }, label = "editorCard") { card ->
            if (card == null) return@AnimatedContent
            if (card != "layout-actions") {
                radiusCard(card, Modifier.padding(bottom = 12.dp)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)))
                return@AnimatedContent
            }
            val editor = draft ?: arrangement
            val actionInset = 10.dp
            val actionHeight = 52.dp
            val shape = remember { BottomBarSquircleShape(CornerSize(actionHeight / 2 + actionInset), -1f) }
            val buttonShape = remember { BottomBarSquircleShape(CornerSize(50), -1f) }
            val backdrop = actionBackdrop.takeIf { liquidActions }
            Column(Modifier.fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 12.dp).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
                .onSizeChanged { editorHeight = it.height }
                .shadow(12.dp, shape, clip = false)
                .then(outlineActionSurface(backdrop, panelSurface, shape, settings.glass, blurRadius = 2f))
                .padding(actionInset)) {
                AnimatedContent(editor.stack(editSelection.orEmpty())?.key, transitionSpec = {
                    fadeIn(tween(150)) togetherWith fadeOut(tween(110))
                }, label = "stackActions") { groupKey ->
                    if (groupKey != null) Column {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(actionInset)) {
                            OutlineActionButton("编辑二级页面", Modifier.weight(1f).height(actionHeight),
                                backdrop, buttonShape, panelButton, Color(0xFF222222), settings.glass) { stackPage = groupKey }
                            OutlineActionButton("解散叠放组件", Modifier.weight(1f).height(actionHeight),
                                backdrop, buttonShape, panelButton, Color(0xFF222222), settings.glass) {
                                confirm(ManagerConfirmation("解散叠放组件", "将所有内部控件移回通控中心布局。") {
                                    val current = draft ?: return@ManagerConfirmation
                                    val updated = current.withoutStacks(setOf(groupKey))
                                    if (updated.stack(groupKey) == null) {
                                        edit(updated)
                                        editSelection = null
                                        selectedStackMember = null
                                    } else layoutError = true
                                })
                            }
                        }
                        Spacer(Modifier.height(actionInset))
                    }
                }
                val radiusControl = editor.visible.firstOrNull { it.key == editSelection }
                if (radiusControl != null) {
                    OutlineActionButton("编辑圆角", Modifier.fillMaxWidth().height(actionHeight),
                        backdrop, buttonShape, panelButton, Color(0xFF222222), settings.glass) {
                        selectedKey = radiusControl.key
                    }
                    Spacer(Modifier.height(actionInset))
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(actionInset)) {
                    OutlineActionButton("恢复默认布局", Modifier.weight(1f).height(actionHeight),
                        backdrop, buttonShape, panelButton, Color(0xFF222222), settings.glass) {
                        confirm(ManagerConfirmation("恢复默认布局", "将恢复系统默认的控件位置、尺寸和叠放布局。") {
                            save(config.copy(systemUiControlArrangement = ""))
                            endEdit()
                        })
                    }
                    OutlineActionButton("重启系统界面", Modifier.weight(1f).height(actionHeight),
                        backdrop, buttonShape, panelButton, Color(0xFF222222), settings.glass) {
                        confirm(ManagerConfirmation("重启系统界面", "米家和小米互联服务的卡片进程也会重载。系统界面会短暂隐藏。") {
                            endEdit()
                            requestSystemUiRestart(context)
                        })
                    }
                }
            }
        }
        AnimatedContent(selected?.key.takeUnless { editing }, transitionSpec = {
            (fadeIn(tween(180)) togetherWith fadeOut(tween(150))).using(null)
        }, label = "radiusPopup") { popupKey ->
            if (popupKey != null) {
                val y = if (fitsBelow) bottom else (above ?: bottom).coerceIn(menuTop, bottom)
                radiusCard(popupKey, Modifier.offset { IntOffset(0, y.roundToInt()) })
            }
        }
    }
    }
}

@Composable
internal fun outlineActionSurface(backdrop: Backdrop?, tint: Color, shape: BottomBarSquircleShape,
    config: GlassConfig, blurRadius: Float = config.blurRadius, tintAlpha: Float? = null): Modifier {
    if (backdrop == null) return Modifier.background(tint.copy(alpha = tintAlpha ?: 1f), shape).clip(shape)
    val edge = remember { ManagerGlassEdge() }
    val dark = LocalIosDark.current
    val alpha = tintAlpha ?: if (dark) config.darkAlpha else config.lightAlpha
    val blur = with(LocalDensity.current) { blurRadius.dp.toPx() }
    val effect = remember(blur) { NativeBackdropBlur.effect(blur).asComposeRenderEffect() }
    return Modifier.drawBackdrop(
        backdrop = backdrop, shape = { shape },
        effects = {
            renderEffect = effect
            downscaleFactor = 1
            padding = NativeBackdropBlur.padding(blur, padding)
            managerLens(refractionHeight = 9.dp.toPx(), refractionAmount = 14.dp.toPx())
        },
        highlight = { iosIndicatorSpecular.copy(alpha = 0f) },
        onDrawSurface = {
            drawRect(tint.copy(alpha = alpha))
            if (config.outlineEnabled) {
                edge.draw(this, shape, dark, GlassEdgeHighlight.panelLightAlpha(dark, config.darkBarHighlightStrength))
            }
        },
    ).clip(shape)
}

@Composable
internal fun OutlineActionButton(label: String, modifier: Modifier, backdrop: Backdrop?, shape: BottomBarSquircleShape,
    tint: Color, ink: Color, config: GlassConfig, enabled: Boolean = true, onClick: () -> Unit) {
    Box(modifier.then(outlineActionSurface(backdrop, tint, shape, config, blurRadius = 2f, tintAlpha = .64f))
        .clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = 6.dp), contentAlignment = Alignment.Center) {
        top.yukonga.miuix.kmp.basic.Text(managerText(label), color = ink,
            style = MiuixTheme.textStyles.button, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun controlCenterAccent(dynamicColor: Boolean): Color {
    if (!dynamicColor) return LocalManagerControlPrimary.current ?: MaterialTheme.colorScheme.primary
    val dark = LocalIosDark.current
    return Color(LocalContext.current.getColor(if (dark) android.R.color.system_accent1_200 else android.R.color.system_accent1_600))
}

internal fun controlCenterResizeSpring() =
    spring<Float>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium)

internal fun dampedControlCenterResize(step: Float): Float {
    val absolute = kotlin.math.abs(step)
    val whole = kotlin.math.floor(absolute)
    val partial = absolute - whole
    return kotlin.math.sign(step) * (whole + partial / (1.18f - .18f * partial))
}

internal fun DrawScope.drawControlCenterResizeHandle(color: Color, side: Int, radius: Float, outset: Float) {
    val arcRadius = radius + 6.dp.toPx()
    val cx = if (side < 0) outset + radius else size.width - outset - radius
    val cy = size.height - outset - radius
    drawArc(color, if (side < 0) 118f else 28f, 34f, false,
        topLeft = Offset(cx - arcRadius, cy - arcRadius),
        size = Size(2 * arcRadius, 2 * arcRadius), style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
}

@Composable
internal fun ControlCenterRadiusPopup(
    label: String,
    hasRadius: Boolean,
    current: Float,
    maxPercent: Float,
    dynamicColor: Boolean,
    modifier: Modifier = Modifier,
    mixed: Boolean = false,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
) {
    val dark = LocalIosDark.current
    val shape = remember { BottomBarSquircleShape(CornerSize(24.dp), -1f) }
    val theme = remember(dark, dynamicColor) {
        val mode = if (dynamicColor) {
            if (dark) ColorSchemeMode.MonetDark else ColorSchemeMode.MonetLight
        } else if (dark) ColorSchemeMode.Dark else ColorSchemeMode.Light
        ThemeController(mode, isDark = dark)
    }
    MiuixTheme(controller = theme) {
        val surface = MiuixTheme.colorScheme.surface
        val ios = LocalIosStyle.current
        val capture = remember { IosCaptureState() }
        val backdrop = rememberLayerBackdrop {
            drawRect(surface)
            if (capture.activeOpticalConsumers > 0) {
                capture.recording = true
                try { drawContent() } finally { capture.recording = false }
            }
        }
        Box(modifier.fillMaxWidth().padding(horizontal = 22.dp)
            .shadow(16.dp, shape, clip = false).clip(shape).background(surface)) {
            CompositionLocalProvider(
                LocalIosCardBackdrop provides backdrop.takeIf { ios },
                LocalIosCaptureState provides capture.takeIf { ios },
            ) {
                Column(Modifier.then(if (ios) Modifier.layerBackdrop(backdrop) else Modifier)
                    .padding(horizontal = 16.dp, vertical = 14.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        ManagerMiuixText(label, Modifier.weight(1f), style = MiuixTheme.textStyles.title4)
                        ManagerCardDescription(if (hasRadius) "原生 100%" else "原生圆角 0 px")
                    }
                    if (hasRadius && maxPercent > 0f) {
                        Spacer(Modifier.height(10.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            ManagerCardDescription(if (mixed) "圆角大小 · 当前值不同" else "圆角大小")
                            ManagerMiuixText("${current.roundToInt()}%", color = MiuixTheme.colorScheme.primary)
                        }
                        ManagerStyleSlider(
                            value = current.coerceIn(0f, maxPercent),
                            onValueChange = onValueChange,
                            onValueChangeFinished = onValueChangeFinished,
                            valueRange = 0f..maxPercent,
                            trackAccent = controlCenterAccent(true).takeIf { dynamicColor },
                        )
                    }
                }
            }
        }
    }
}


private fun DrawScope.drawMediaCorners(metrics: ControlCenterMediaCardMetrics, radius: Float, color: Color,
    cover: Drawable?, device: Drawable?, expansion: Float, continuous: Boolean, glasmio: Boolean) {
    val rtl = layoutDirection == LayoutDirection.Rtl
    val inset = metrics.coverInset.toFloat()
    val coverSize = metrics.coverSize + (size.height - 2 * inset - metrics.coverSize) * expansion
    val coverStart = if (rtl) size.width - inset - coverSize else inset
    val coverRadius = metrics.coverRadius(radius, coverSize.roundToInt())
    val clip = if (continuous) SystemUiGlassCurve.contour(coverSize, coverSize, coverRadius, slider = true, glasmio = glasmio)
        else Path().apply { addRoundRect(0f, 0f, coverSize, coverSize, coverRadius, coverRadius, Path.Direction.CW) }
    translate(coverStart, inset) {
        val path = clip.asComposePath()
        drawPath(path, color.copy(alpha = .09f))
        drawPath(path, color.copy(alpha = .65f), style = Stroke(1.dp.toPx()))
    }
    clip.offset(coverStart, inset)

    val centerInset = metrics.deviceCenterInset(radius)
    val center = Offset(if (rtl) centerInset else size.width - centerInset, centerInset)
    val deviceRadius = metrics.deviceSize * .5f
    drawCircle(color.copy(alpha = .09f), deviceRadius, center)
    drawCircle(color.copy(alpha = .65f), deviceRadius - .5.dp.toPx(), center, style = Stroke(1.dp.toPx()))

    drawIntoCanvas { canvas ->
        cover?.let {
            val left = coverStart.roundToInt()
            val side = coverSize.roundToInt()
            it.setBounds(left, metrics.coverInset, left + side, metrics.coverInset + side)
            it.setTint(color.toArgb())
            val native = canvas.nativeCanvas
            val save = native.save()
            try {
                native.clipPath(clip)
                it.draw(native)
            } finally { native.restoreToCount(save) }
        }
        device?.let {
            val left = (center.x - deviceRadius).roundToInt()
            val top = (center.y - deviceRadius).roundToInt()
            it.setBounds(left, top, left + metrics.deviceSize, top + metrics.deviceSize)
            it.setTint(color.toArgb())
            it.draw(canvas.nativeCanvas)
        }
    }
}

private fun DrawScope.drawWideMediaPreview(g: ControlCenterMediaCardMetrics.WideLayout, color: Color,
    playback: List<Drawable?>) {
    val rtl = layoutDirection == LayoutDirection.Rtl
    val left = if (rtl) size.width - g.start - g.width else g.start.toFloat()
    val trackY = g.progressTop + g.progressHeight * .28f
    val inset = ControlCenterMediaCardMetrics.PROGRESS_INSET_DP.dp.toPx()
    val trackWidth = g.width - 2 * inset
    val trackStart = left + inset
    val thickness = ControlCenterMediaCardMetrics.PROGRESS_TRACK_DP.dp.toPx()
    val round = CornerRadius(thickness / 2)
    val top = trackY - thickness / 2
    drawRoundRect(color.copy(alpha = color.alpha * ControlCenterMediaCardMetrics.PROGRESS_REMAINING_ALPHA),
        Offset(trackStart, top), Size(trackWidth, thickness), round)
    drawRoundRect(color, Offset(trackStart + if (rtl) trackWidth * .37f else 0f, top),
        Size(trackWidth * .63f, thickness), round)
    drawIntoCanvas { canvas ->
        val native = canvas.nativeCanvas
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color.toArgb()
            textSize = 15.dp.toPx()
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            textAlign = if (rtl) android.graphics.Paint.Align.RIGHT else android.graphics.Paint.Align.LEFT
        }
        val textStart = if (rtl) left + g.width else left
        native.drawText("歌曲名称", textStart, g.inset + paint.textSize, paint)
        paint.textSize = 12.dp.toPx()
        paint.typeface = android.graphics.Typeface.DEFAULT
        paint.alpha = (color.alpha * 175).roundToInt()
        native.drawText("艺术家", textStart, g.inset + g.lineHeight + paint.textSize, paint)
        paint.textSize = 10.dp.toPx()
        paint.textAlign = android.graphics.Paint.Align.LEFT
        native.drawText("1:42", trackStart, (g.progressTop + g.progressHeight).toFloat(), paint)
        paint.textAlign = android.graphics.Paint.Align.RIGHT
        native.drawText("−0:58", trackStart + trackWidth, (g.progressTop + g.progressHeight).toFloat(), paint)
        val side = minOf(g.controlsHeight, 38.dp.toPx().roundToInt())
        playback.forEachIndexed { index, glyph ->
            val x = (left + g.width * (.18f + .32f * index) - side / 2f).roundToInt()
            val y = g.controlsTop + (g.controlsHeight - side) / 2
            glyph?.setBounds(x, y, x + side, y + side)
            glyph?.setTint(color.toArgb())
            glyph?.draw(native)
        }
    }
}

private fun controlName(key: String): String = when (key) {
    "brightness" -> "亮度"
    "volume" -> "音量"
    "media" -> "媒体"
    "fusion" -> "融合设备中心"
    "card:wifi", "tile:wifi" -> "无线网络"
    "card:cell", "tile:cell" -> "移动数据"
    "edit" -> "编辑"
    "tile:bt" -> "蓝牙"
    "tile:flashlight" -> "手电筒"
    "tile:location", "tile:gps" -> "位置"
    "tile:hotspot" -> "热点"
    "tile:autobrightness" -> "自动亮度"
    "tile:mute" -> "静音"
    "tile:paper", "tile:papermode" -> "护眼"
    "tile:night" -> "深色模式"
    "tile:vibrate" -> "振动"
    "tile:batterysaver" -> "省电模式"
    "tile:rotation" -> "自动旋转"
    else -> when {
        key.startsWith(ControlCenterStack.PREFIX) -> "叠放控件"
        key.endsWith("/text") || key.endsWith("edit_button") -> "编辑"
        else -> key.substringAfterLast('/').removePrefix("tile:").removePrefix("card:").replace('_', ' ')
    }
}
