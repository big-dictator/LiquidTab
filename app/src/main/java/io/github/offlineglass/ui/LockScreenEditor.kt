package io.github.offlineglass.ui

import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Resources
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberCanvasBackdrop
import io.github.neoruaa.glasmio.ui.GlasmioIconButton
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.config.LockShortcut
import io.github.offlineglass.config.LockScreenMaterial
import io.github.offlineglass.hook.adapters.systemui.formatSystemUiButtonBlurPx
import io.github.offlineglass.hook.adapters.systemui.rememberSystemUiNativeBlurMaximum
import io.github.offlineglass.hook.adapters.systemui.lockBlurLimit
import io.github.offlineglass.config.ManagerSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.blur.drawBackdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import kotlin.math.roundToInt

private data class ShortcutBounds(val width: Int, val height: Int, val margin: Int)

// Mirror the keyguard plug-in's bottom-gravity slots, including active SystemUI overlays.
private fun shortcutBounds(context: Context, wide: Boolean): ShortcutBounds {
    val pm = context.packageManager
    fun resources(pkg: String) = runCatching { pm.getResourcesForApplication(pkg) }.getOrNull()
    fun Resources?.pixels(pkg: String, name: String): Int? = runCatching {
        this ?: return null
        val id = getIdentifier(name, "dimen", pkg)
        if (id == 0) null else getDimensionPixelSize(id).takeIf { it > 0 }
    }.getOrNull()
    val system = "com.android.systemui"
    val plugin = "com.miui.aod"
    val sys = resources(system)
    val aod by lazy { resources(plugin) }
    val width = sys.pixels(system, "keyguard_affordance_fixed_width")
    val height = sys.pixels(system, "keyguard_affordance_fixed_height")
    val margin = if (wide && pm.hasSystemFeature(PackageManager.FEATURE_SENSOR_HINGE_ANGLE))
        aod.pixels(plugin, "keyguard_shortcut_container_margin_horizontal") ?: 0 else 0
    if (width != null && height != null) return ShortcutBounds(width, height, margin)
    val side = aod.pixels(plugin, "keyguard_shortcut_fixed_size")
        ?: (109 * context.resources.displayMetrics.density).roundToInt()
    return ShortcutBounds(side, side, margin)
}

// Read only artwork metadata. Shortcut intents and actions stay in SystemUI.
private fun shortcutIcon(context: Context, left: Boolean) = runCatching {
    val key = if (left) "keyguard_shortcut_left" else "keyguard_shortcut_right"
    val data = JSONObject(Settings.Secure.getString(context.contentResolver, key) ?: return@runCatching null)
    val res = context.packageManager.getResourcesForApplication(data.getString("packageName"))
    val id = data.getString("iconId").removePrefix("@").toInt()
    require(res.getResourceTypeName(id) in setOf("drawable", "mipmap"))
    res.getDrawable(id, null).toBitmap(128, 128).asImageBitmap()
}.getOrNull()

private val lockMaterials = linkedMapOf(
    LockScreenMaterial.GLASMIO to "液态玻璃（glasmio）",
    LockScreenMaterial.LEGACY to "液态玻璃（旧版）",
    LockScreenMaterial.NATIVE to "原生材质",
)

@Composable
private fun LockMaterialChoice(config: GlassConfig, miuix: Boolean, settings: ManagerSettings, save: (GlassConfig) -> Unit) {
    val ink = if (miuix) MiuixTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface
    val latest by rememberUpdatedState(config)
    ManagerMaterialSettingsRow(settings, ink, selectMaterial = { index ->
        val material = lockMaterials.keys.elementAt(index)
        save(latest.copy(lockMaterial = material))
    }, items = remember { lockMaterials.values.toList() },
        selected = lockMaterials.keys.indexOf(config.lockMaterial),
        summary = SystemUiSection.LOCK_MATERIAL.summary)
}

@Composable
internal fun LockMaterialPage(
    config: GlassConfig, padding: PaddingValues, miuix: Boolean, settings: ManagerSettings, save: (GlassConfig) -> Unit,
) {
    Box(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())
        .padding(horizontal = if (miuix) managerInset() else 16.dp, vertical = if (miuix) 4.dp else 12.dp)) {
        if (miuix) ManagerStyleCard(Modifier.fillMaxWidth(), allowTilt = false) {
            LockMaterialChoice(config, true, settings, save)
        } else ManagerMaterialCard(Modifier.fillMaxWidth(), shape = managerMaterialShape()) {
            LockMaterialChoice(config, false, settings, save)
        }
    }
}

@Composable
internal fun LockScreenEditor(
    config: GlassConfig, padding: PaddingValues, miuix: Boolean, settings: ManagerSettings, save: (GlassConfig) -> Unit,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    val state = config.lockShortcut
    var preview by remember(open, state) { mutableStateOf<Int?>(null) }
    val diameter = (preview ?: state.diameterDp).dp
    val select = { open = !open }
    val dynamicColor = settings.dynamicColor
    BackHandler(open) { open = false }
    val dark = LocalIosDark.current
    val accent = controlCenterAccent(dynamicColor)
    val ink = if (open) accent else if (dark) Color.White else Color(0xff20262e)
    val surface = if (miuix) MiuixTheme.colorScheme.surface else MaterialTheme.colorScheme.surfaceContainer
    val native = config.lockMaterial == LockScreenMaterial.NATIVE
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val bounds by produceState<ShortcutBounds?>(null, context, configuration) {
        value = withContext(Dispatchers.IO) { shortcutBounds(context, configuration.smallestScreenWidthDp > 600) }
    }
    val slots = bounds ?: return
    val density = LocalDensity.current
    val width = with(density) { slots.width.toDp() }
    val height = with(density) { slots.height.toDp() }
    val margin = with(density) { slots.margin.toDp() }
    // The shortcut preview stays anchored to the full screen, independent of the cards.
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.matchParentSize().pointerInput(Unit) { detectTapGestures { open = false } })
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth().padding(top = padding.calculateTopPadding())
                .padding(horizontal = 16.dp), contentAlignment = Alignment.BottomCenter) {
                if (!open && !native) {
                    val limit = lockBlurLimit(rememberSystemUiNativeBlurMaximum())
                    val range = 0f..limit.toFloat()
                    val value = config.lockBlurPx.coerceIn(0, limit).toFloat()
                    val latest by rememberUpdatedState(config)
                    val commit = { px: Float -> save(latest.copy(lockBlurPx = px.roundToInt().coerceIn(0, limit))) }
                    val card = Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(top = 12.dp)
                    if (miuix) ManagerStyleCard(card, allowTilt = false) {
                        MiuixEffectSlider("模糊半径", value, range, inCard = true,
                            valueFormatter = ::formatSystemUiButtonBlurPx, onChange = commit)
                    } else ManagerMaterialCard(card) {
                        MaterialEffectSlider("模糊半径", value, range,
                            valueFormatter = ::formatSystemUiButtonBlurPx, onChange = commit)
                    }
                }
                androidx.compose.animation.AnimatedVisibility(open,
                    enter = slideInVertically { it / 4 } + fadeIn(),
                    exit = slideOutVertically { it / 4 } + fadeOut()) {
                    val title = "同时调整左右两个按钮"
                    fun change(next: LockShortcut) = save(config.copy(lockShortcut = next))
                    val toggle = { enabled: Boolean -> change(state.copy(glass = enabled)) }
                    val range = LockShortcut.MIN.toFloat()..LockShortcut.MAX.toFloat()
                    val format = { value: Float -> "${value.roundToInt()} dp" }
                    val drag = { value: Float -> preview = value.roundToInt() }
                    val commit = { value: Float -> change(state.copy(diameterDp = value.roundToInt())) }
                    val card = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                    val track = if (dynamicColor) accent else if (dark) Color(0xFF30D158) else Color(0xFF34C759)
                    val controls: @Composable () -> Unit = {
                        if (native) LockMaterialChoice(config, miuix, settings, save)
                        else LockShortcutSwitch(miuix, title, state.glass, track, toggle)
                    }
                    if (miuix) ManagerStyleCard(card, allowTilt = false) {
                        controls()
                        if (config.usesLockShortcutGlass) MiuixEffectSlider("按钮直径", state.diameterDp.toFloat(), range,
                            onPreview = drag, valueFormatter = format, inCard = true, onChange = commit)
                    } else ManagerMaterialCard(card) {
                        controls()
                        if (config.usesLockShortcutGlass) MaterialEffectSlider("按钮直径", state.diameterDp.toFloat(), range,
                            onPreview = drag, valueFormatter = format, onChange = commit)
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            Box(Modifier.fillMaxWidth().height(height).padding(horizontal = margin)) {
                for (left in listOf(true, false)) key(left) {
                    val art by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, context, left) {
                        value = withContext(Dispatchers.IO) { shortcutIcon(context, left) }
                    }
                    val label = managerText(if (left) "左侧按钮" else "右侧按钮")
                    val glyph: @Composable () -> Unit = {
                        val bitmap = art
                        if (bitmap != null) Image(bitmap, label, Modifier.size(26.dp), colorFilter = ColorFilter.tint(ink))
                        else Icon(if (left) Icons.Filled.FlashlightOn else Icons.Filled.PhotoCamera, label,
                            Modifier.size(26.dp), tint = ink)
                    }
                    Box(Modifier.align(if (left) AbsoluteAlignment.CenterLeft else AbsoluteAlignment.CenterRight)
                        .size(width, height)
                        .semantics(mergeDescendants = true) { selected = open }, contentAlignment = Alignment.Center) {
                        if (open) Spacer(Modifier.size((if (config.usesLockShortcutGlass) diameter else 52.dp) + 8.dp)
                            .background(accent.copy(alpha = .12f), CircleShape)
                            .border(2.dp, accent, CircleShape))
                        when {
                            !config.usesLockShortcutGlass -> Box(Modifier.size(52.dp).clickable(role = Role.Button, onClick = select),
                                contentAlignment = Alignment.Center) { glyph() }
                            config.lockMaterial == LockScreenMaterial.LEGACY -> {
                                val backdrop = rememberLayerBackdrop { drawRect(surface); drawContent() }
                                val edge = remember { ManagerGlassEdge() }
                                Spacer(Modifier.size(diameter).layerBackdrop(backdrop))
                                Box(Modifier.size(diameter).clip(CircleShape).drawBackdrop(
                                    backdrop = backdrop, shape = { CircleShape },
                                    effects = { managerLens(9.dp.toPx(), 14.dp.toPx()) },
                                    highlight = { iosIndicatorSpecular.copy(alpha = 0f) },
                                    onDrawSurface = {
                                        drawRect(if (dark) Color(0x40000000) else Color(0x66ffffff))
                                        edge.draw(this, CircleShape, dark, .7f)
                                    },
                                ).clickable(role = Role.Button, onClick = select),
                                    contentAlignment = Alignment.Center) { glyph() }
                            }
                            else -> GlasmioTheme(isDark = dark) {
                                GlasmioIconButton(onClick = select, backdrop = rememberCanvasBackdrop(surface),
                                    size = diameter) { glyph() }
                            }
                        }
                    }
                }
            }
        }
    }
}

// The switch's green on-state is independent of the two icons' selection tint.
@Composable
private fun LockShortcutSwitch(
    miuix: Boolean, summary: String, checked: Boolean, track: Color, toggle: (Boolean) -> Unit,
) {
    val title = "显示液态玻璃背景"
    when {
        LocalDemoScene.current != null || (miuix && LocalIosStyle.current) ->
            CompositionLocalProvider(LocalIosAccentColor provides track) {
                ManagerStyleSwitchPreference(title, summary, checked, toggle)
            }
        miuix -> {
            ExcludeControlCardTilt()
            val view = androidx.compose.ui.platform.LocalView.current
            top.yukonga.miuix.kmp.preference.SwitchPreference(
                title = managerText(title), summary = managerText(summary), checked = checked,
                switchColors = top.yukonga.miuix.kmp.basic.SwitchDefaults.switchColors(checkedTrackColor = track),
                onCheckedChange = {
                    if (it != checked) {
                        view.performHapticFeedback(android.view.HapticFeedbackConstants.CONFIRM)
                        toggle(it)
                    }
                },
            )
        }
        else -> androidx.compose.material3.ListItem(
            headlineContent = { androidx.compose.material3.Text(managerText(title)) },
            supportingContent = { androidx.compose.material3.Text(managerText(summary)) },
            trailingContent = {
                androidx.compose.material3.Switch(checked, toggle,
                    colors = androidx.compose.material3.SwitchDefaults.colors(checkedTrackColor = track))
            },
        )
    }
}
