package io.github.offlineglass.ui

import android.graphics.BitmapFactory
import java.util.zip.ZipFile
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.offlineglass.config.DESKTOP_WIDGET_SETTINGS_PACKAGE
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.config.ManagerSettings
import io.github.offlineglass.hook.adapters.mi_home.HomeNativeSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.*

private val materials = listOf("液态玻璃", "原生")

@Composable
internal fun HomeMaterialMenu(settings: ManagerSettings, config: GlassConfig, actions: UiActions,
    row: @Composable (String, () -> Unit) -> Unit) {
    val selected = if (config.homeLiquidGlassEnabled) 0 else 1
    ManagerAnchoredPopup(settings, materials, onSelect = {
        if (it != selected) actions.setAppConfig(DESKTOP_WIDGET_SETTINGS_PACKAGE,
            config.copy(homeLiquidGlassEnabled = it == 0))
    }, selectedIndex = selected) { row(materials[selected], it) }
}

@Composable
internal fun HomeNativeParameters(config: GlassConfig, actions: UiActions, miuix: Boolean) {
    @Composable fun parameter(label: String, value: Float, change: (Float) -> GlassConfig) {
        val save: (Float) -> Unit = { actions.setAppConfig(DESKTOP_WIDGET_SETTINGS_PACKAGE, change(it)) }
        if (miuix) MiuixEffectSlider(label, value, 0f..200f, hapticTriggerValue = 100f,
            valueSuffix = "%", onChange = save)
        else MaterialEffectSlider(label, value, 0f..200f, hapticTriggerValue = 100f,
            valueSuffix = "%", onChange = save)
    }
    parameter("Dock 模糊强度", config.homeNativeDockBlur) { config.copy(homeNativeDockBlur = it) }
    parameter("文件夹模糊强度", config.homeNativeFolderBlur) { config.copy(homeNativeFolderBlur = it) }
    parameter("小组件模糊强度", config.homeNativeWidgetBlur) { config.copy(homeNativeWidgetBlur = it) }
}

@Composable
internal fun RestoreShadeMaterialAction(pkg: String, settings: ManagerSettings, actions: UiActions) {
    val config = settings.appConfigs[pkg] ?: settings.glass
    val maximum = io.github.offlineglass.hook.adapters.systemui.rememberSystemUiNativeBlurMaximum()
    RestoreParametersButton {
        val limit = maximum.takeIf { it > 0 } ?: 130
        actions.setAppConfig(pkg, config.copy(
            systemUiBlurFraction = io.github.offlineglass.hook.adapters.systemui.systemUiBlurFractionAtRadius(30f, limit),
            systemUiShadeBackgroundScalePercent = 15,
            systemUiShadeBackgroundBlendPercent = 100,
            systemUiShadeGlassStrength = 3f,
            systemUiShadeRefractionRange = 1.7f,
        ))
    }
}

@Composable
internal fun RestoreParametersButton(restore: () -> Unit) {
    Row(Modifier.height(48.dp).clickable(onClick = restore), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.Restore, contentDescription = null, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(4.dp))
        ManagerMiuixText("恢复默认", fontSize = 14.sp, maxLines = 1)
    }
}

internal fun restoreSettingsSliders(settings: ManagerSettings, actions: UiActions) {
    val c = settings.glass
    val defaults = io.github.offlineglass.config.GlassConfig()
    val layout = c.copy(fullBarSideMarginPercent = 100f, bottomBarMarginPercent = 100f)
    val restored = if (c.glassmioEnabled) layout.copy(
        glasmioBarHeight = defaults.glasmioBarHeight, glasmioTransparency = defaults.glasmioTransparency,
    ) else layout.copy(
        barHeight = defaults.barHeight, liquidViscosity = defaults.liquidViscosity,
        flowHorizontalStrength = defaults.flowHorizontalStrength, flowVerticalStrength = defaults.flowVerticalStrength,
        lightAlpha = defaults.lightAlpha, darkAlpha = defaults.darkAlpha, blurRadius = defaults.blurRadius,
        highlightTransparency = defaults.highlightTransparency, refractionStrength = defaults.refractionStrength,
        darkBarHighlightStrength = defaults.darkBarHighlightStrength,
    )
    actions.previewGlassConfig(restored)
    actions.setGlassConfig(restored)
}

@Composable
internal fun RestoreDesktopParameters(pkg: String, menu: Boolean, settings: ManagerSettings, actions: UiActions) {
    val c = settings.appConfigs[pkg] ?: settings.glass
    RestoreParametersButton {
        actions.setAppConfig(pkg, if (menu) c.copy(
            homeShortcutGlassBlurRadius = 1.8f, homeShortcutBlurRadius = 10f,
            homeMenuTintOpacity = 50f, homeMenuDimAmount = 50f,
        ) else c.copy(
            homeGlassHighlightStrength = 50f, homeGlassTintOpacity = 10f,
            homeGlassBlurRadius = 0f, homeGlassRefractionPercent = 350f,
        ))
    }
}

@Composable
internal fun RestoreDockAction(settings: ManagerSettings, actions: UiActions) {
    val config = settings.appConfigs[DESKTOP_WIDGET_SETTINGS_PACKAGE] ?: settings.glass
    Row(Modifier.height(48.dp).clickable {
        actions.setAppConfig(DESKTOP_WIDGET_SETTINGS_PACKAGE, config.copy(
            homeDockMarginPercent = 100f, homeDockHeightPercent = 100f,
            homeDockRadiusPercent = 100f, homeDockCurvePercent = 100f))
    }.padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.Restore, contentDescription = null, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(4.dp))
        ManagerMiuixText("恢复原生布局", fontSize = 14.sp, maxLines = 1)
    }
}

// Read just the active theme's mask, never application bitmaps or the screen.
// Sampling a normalized contour once keeps dragging free of bitmap work.
private fun dockIconMask(): FloatArray? = runCatching {
    ZipFile("/data/system/theme/icons").use { zip ->
        val mask = zip.entries().asSequence().filter {
            it.name.startsWith("res/drawable") && it.name.endsWith("/icon_mask.png") && it.size in 1..524288L
        }.maxByOrNull { it.size } ?: return null
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        zip.getInputStream(mask).use { BitmapFactory.decodeStream(it, null, options) }
        if (options.outWidth !in 16..1024 || options.outHeight != options.outWidth) return null
        val image = zip.getInputStream(mask).use { BitmapFactory.decodeStream(it) } ?: return null
        try {
            val size = image.width
            fun inside(x: Float, y: Float) = image.getPixel(
                (x * size).toInt().coerceIn(0, size - 1),
                (y * size).toInt().coerceIn(0, size - 1)
            ) ushr 24 >= 128
            if (!inside(.5f, .5f)) return null
            val result = FloatArray(256)
            for (j in 0 until 128) {
                val angle = j * (PI / 64)
                val dx = cos(angle).toFloat()
                val dy = sin(angle).toFloat()
                var lo = 0f
                var hi = .5f / max(abs(dx), abs(dy))
                repeat(10) {
                    val mid = (lo + hi) * .5f
                    if (inside(.5f + dx * mid, .5f + dy * mid)) lo = mid else hi = mid
                }
                result[2 * j] = dx * lo
                result[2 * j + 1] = dy * lo
            }
            result
        } finally { image.recycle() }
    }
}.getOrNull()

@Composable
internal fun HomeDockEditor(config: GlassConfig, padding: PaddingValues, actions: UiActions, miuix: Boolean) {
    val configuration = LocalConfiguration.current
    val mask by produceState<FloatArray?>(null, configuration) {
        value = withContext(Dispatchers.IO) { dockIconMask() }
    }
    var geometry by remember(configuration) { mutableStateOf<FloatArray?>(null) }
    LaunchedEffect(configuration, config.homeDockHeightPercent, config.homeDockMarginPercent,
        config.homeDockRadiusPercent) {
        // Only request a layout snapshot on entry or commit. No desktop
        // invalidation, screenshot or cross-process calls on drag frames.
        repeat(5) {
            if (it > 0) delay(300)
            val sample = withContext(Dispatchers.IO) { HomeNativeSettings.dockPreview() }
            if (sample != null) {
                // The glass can settle before its child delegate. Retain any
                // valid icon positions through the brief layout handoff.
                if (sample.size > 41) {
                    geometry = sample
                    return@LaunchedEffect
                }
                if (geometry == null || it == 4) geometry = sample
            }
        }
    }
    val margin = remember(config.homeDockMarginPercent) { mutableFloatStateOf(config.homeDockMarginPercent) }
    val height = remember(config.homeDockHeightPercent) { mutableFloatStateOf(config.homeDockHeightPercent) }
    val radius = remember(config.homeDockRadiusPercent) { mutableFloatStateOf(config.homeDockRadiusPercent) }
    val curve = remember(config.homeDockCurvePercent) { mutableFloatStateOf(config.homeDockCurvePercent) }
    @Composable fun slider(label: String, value: Float, range: ClosedFloatingPointRange<Float>,
        preview: MutableFloatState, save: (Float) -> Unit) {
        key(value) {
            if (miuix) MiuixEffectSlider(label, value, range, valueSuffix = "%", inCard = true,
                hapticTriggerValue = 100f, onPreview = { preview.floatValue = it }, onChange = save)
            else MaterialEffectSlider(label, value, range, valueSuffix = "%", hapticTriggerValue = 100f,
                onPreview = { preview.floatValue = it }, onChange = save)
        }
    }
    @Composable fun controls() {
        slider("外边距", config.homeDockMarginPercent, 0f..100f, margin, actions.setHomeDockMargin)
        slider("高度", config.homeDockHeightPercent, 75f..130f, height, actions.setHomeDockHeight)
        slider("圆角大小", config.homeDockRadiusPercent, 0f..200f, radius) {
            actions.setAppConfig(DESKTOP_WIDGET_SETTINGS_PACKAGE, config.copy(homeDockRadiusPercent = it))
        }
        slider("连续曲线强度", config.homeDockCurvePercent, 0f..200f, curve) {
            actions.setAppConfig(DESKTOP_WIDGET_SETTINGS_PACKAGE, config.copy(homeDockCurvePercent = it))
        }
    }
    val ink = if (miuix) MiuixTheme.colorScheme.primary else MaterialTheme.colorScheme.primary
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val g = geometry
        val reserve = if (g == null) 0.dp else
            (maxHeight * ((g[3] * 1.3f + g[2]) / g[1]) + 16.dp).coerceAtMost(maxHeight * .5f)
        Column(Modifier.fillMaxWidth().padding(top = padding.calculateTopPadding(), bottom = reserve)
            .verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (miuix) ManagerStyleCard(Modifier.fillMaxWidth(), allowTilt = false) { controls() }
            else ManagerMaterialCard(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge) {
                Column(Modifier.padding(16.dp)) { controls() }
            }
            val info = HomeParameterSection.DOCK.description.orEmpty()
            if (miuix) ManagerCardDescription(managerText(info)) else ManagerMaterialText(info, style = MaterialTheme.typography.bodySmall)
            if (g == null) {
                val hint = "等待桌面提供 Dock 轮廓"
                if (miuix) ManagerCardDescription(managerText(hint)) else ManagerMaterialText(hint)
            }
        }
        if (g != null) {
            val path = remember { Path() }
            val iconPath = remember { Path() }
            Canvas(Modifier.fillMaxSize()) {
                val sx = size.width / g[0]
                val sy = size.height / g[1]
                val inset = g[2] * margin.floatValue.toInt() * .01f
                val h = max(g[3] * height.floatValue.toInt() * .01f, min(g[3], g[4]))
                val w = g[0] - 2 * inset
                val r = min(min(w, h) * .5f, g[5] * radius.floatValue.toInt() * .01f)
                val strength = curve.floatValue.toInt() * .01f
                path.reset()
                for (corner in 0..3) {
                    val right = corner == 1 || corner == 2
                    val bottom = corner >= 2
                    val cx = if (right) g[0] - inset - r else inset + r
                    val cy = g[1] - inset - if (bottom) r else h - r
                    for (j in 0..32) {
                        val step = if (corner % 2 == 0) j else 32 - j
                        val angle = step * (PI / 64)
                        val x = cos(angle).toFloat()
                        val y = sin(angle).toFloat()
                        val fourth = 1f / sqrt(sqrt(x*x*x*x + y*y*y*y))
                        val vendor = g.getOrNull(8 + step) ?: 1f
                        val k = if (strength <= 1f) 1f + strength * (vendor - 1f)
                            else vendor + (strength - 1f) * (fourth - vendor)
                        val px = (cx + (if (right) r else -r) * k * x) * sx
                        val py = (cy + (if (bottom) r else -r) * k * y) * sy
                        if (corner == 0 && j == 0) path.moveTo(px, py) else path.lineTo(px, py)
                    }
                }
                path.close()
                if (config.homeDockEnabled) drawPath(path, ink.copy(alpha = .09f))
                drawPath(path, ink.copy(alpha = if (config.homeDockEnabled) .9f else .4f), style = Stroke(1.5.dp.toPx()))
                // Same span and centre as the launcher's full/packed layouts.
                // Only the glass is switched off. Icons always remain visible.
                val iconStyle = Stroke(1.dp.toPx())
                val outline = mask
                val y = (g[1] - inset - h * .5f) * sy
                for (index in 41 until g.size) {
                    val x = (inset + h * .5f + (w - h) * g[index]) * sx
                    iconPath.reset()
                    if (outline != null) {
                        for (j in outline.indices step 2) {
                            val px = x + outline[j] * g[4] * sx
                            val py = y + outline[j + 1] * g[4] * sy
                            if (j == 0) iconPath.moveTo(px, py) else iconPath.lineTo(px, py)
                        }
                        iconPath.close()
                    } else {
                        val dx = g[4] * sx * .5f
                        val dy = g[4] * sy * .5f
                        iconPath.addRect(androidx.compose.ui.geometry.Rect(x-dx, y-dy, x+dx, y+dy))
                    }
                    drawPath(iconPath, ink.copy(alpha = .1f))
                    drawPath(iconPath, ink.copy(alpha = .85f), style = iconStyle)
                }
            }
        }
    }
}
