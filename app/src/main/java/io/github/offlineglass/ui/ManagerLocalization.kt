package io.github.offlineglass.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import io.github.offlineglass.config.ManagerLanguage

internal val LocalManagerLanguage = staticCompositionLocalOf { ManagerLanguage.CHINESE }

@Composable
internal fun managerText(text: String): String =
    ManagerTranslations.translate(text, LocalManagerLanguage.current)

/** Localize at the display boundary, including dynamic labels and remembered messages. */
@Composable
internal fun ManagerMaterialText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontWeight: FontWeight? = null,
    textAlign: TextAlign? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    style: TextStyle = androidx.compose.material3.LocalTextStyle.current,
) {
    androidx.compose.material3.Text(managerText(text), modifier = modifier, color = color,
        fontSize = fontSize, fontWeight = fontWeight, textAlign = textAlign, lineHeight = lineHeight,
        overflow = overflow, softWrap = softWrap, maxLines = maxLines, style = style)
}

@Composable
internal fun ManagerMiuixText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontWeight: FontWeight? = null,
    textAlign: TextAlign? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    style: TextStyle = top.yukonga.miuix.kmp.theme.MiuixTheme.textStyles.body1,
) {
    top.yukonga.miuix.kmp.basic.Text(managerText(text), modifier = modifier, color = color,
        fontSize = fontSize, fontWeight = fontWeight, textAlign = textAlign, lineHeight = lineHeight,
        overflow = overflow, softWrap = softWrap, maxLines = maxLines, style = style)
}

@Composable
internal fun ManagerArrowPreference(
    title: String,
    summary: String? = null,
    startAction: (@Composable () -> Unit)? = null,
    endActions: (@Composable androidx.compose.foundation.layout.RowScope.() -> Unit)? = null,
    versionMismatch: Boolean = false,
    onClick: () -> Unit,
) {
    if (versionMismatch && summary != null) {
        val labels: @Composable () -> Unit = {
            androidx.compose.material3.Text(managerText(title), style = io.github.neoruaa.glasmio.core.IosTypography.body,
                color = if (LocalIosDark.current) Color.White else Color.Black)
            androidx.compose.material3.Text(summary, color = VersionRed,
                style = io.github.neoruaa.glasmio.core.IosTypography.subheadline)
        }
        if (LocalDemoScene.current != null) DemoSurface {
            io.github.neoruaa.glasmio.ui.GlasmioListRow(titleContent = labels, subtitleContent = {},
                leading = startAction, onClick = onClick, showDisclosure = true,
                trailing = endActions?.let { actions -> { Row(content = actions) } })
        } else Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(16.dp),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            startAction?.invoke()
            Column(Modifier.weight(1f)) { labels() }
            endActions?.invoke(this)
        }
        return
    }
    if (LocalDemoScene.current != null) {
        DemoSurface {
            io.github.neoruaa.glasmio.ui.GlasmioListRow(
                title = managerText(title), subtitle = summary?.let { managerText(it) },
                leading = startAction, onClick = onClick, showDisclosure = true,
                trailing = endActions?.let { actions -> { androidx.compose.foundation.layout.Row(content = actions) } },
            )
        }
        return
    }
    if (endActions == null) {
        top.yukonga.miuix.kmp.preference.ArrowPreference(title = managerText(title),
            summary = summary?.let { managerText(it) }, startAction = startAction, onClick = onClick)
    } else {
        top.yukonga.miuix.kmp.preference.ArrowPreference(title = managerText(title),
            summary = summary?.let { managerText(it) }, startAction = startAction,
            endActions = endActions, onClick = onClick)
    }
}
