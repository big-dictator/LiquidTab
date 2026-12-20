package io.github.offlineglass.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.offlineglass.ui.ManagerMiuixText as Text

/** A compact title shared by both manager root pages. */
@Composable
internal fun ManagerCompactTopBar(
    title: String,
    stacked: Boolean = false,
    versionWarning: String? = null,
    onBack: (() -> Unit)? = null,
    hint: String? = null,
    endPadding: androidx.compose.ui.unit.Dp = 16.dp,
    trailingAction: @Composable () -> Unit = {},
) {
    androidx.compose.animation.Crossfade(hint, animationSpec = androidx.compose.animation.core.tween(120), label = "toolbarHint") { notice ->
    if (notice != null) {
        androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth().statusBarsPadding()
            .padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 4.dp).height(48.dp),
            contentAlignment = Alignment.Center) {
            Text(notice, textAlign = androidx.compose.ui.text.style.TextAlign.Center, fontSize = 16.sp)
        }
    } else if (stacked) {
        Column(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 8.dp)) {
            Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
                val scene = LocalDemoScene.current
                if (onBack != null) {
                    if (scene != null) DemoSurface {
                        io.github.neoruaa.glasmio.ui.GlasmioIconButton(onClick = onBack, backdrop = scene, size = 44.dp) {
                            io.github.neoruaa.glasmio.icons.SfIcon("chevron.left", managerText("返回上一页"))
                        }
                    } else IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = managerText("返回上一页"))
                    }
                }
                Spacer(Modifier.weight(1f))
                trailingAction()
            }
            Text(title, modifier = Modifier.padding(start = 4.dp, top = 12.dp),
                fontSize = 34.sp, fontWeight = FontWeight.Bold)
            if (versionWarning != null) {
                Column(Modifier.padding(start = 4.dp, top = 8.dp)) {
                    Text("版本与适配版本不一致，可能存在异常", color = VersionRed,
                        fontSize = 17.sp, fontWeight = FontWeight(590))
                    Text(managerText("适配版本：") + versionWarning, color = VersionRed,
                        fontSize = 17.sp, fontWeight = FontWeight(590))
                }
            }
        }
    } else if (LocalDemoScene.current != null) {
        DemoTitle(title, onBack, endPadding, trailingAction)
    } else Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(start = 16.dp, end = endPadding, top = 6.dp, bottom = 4.dp)
            .height(48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = managerText("返回上一页"))
            }
        }
        Text(
            text = title,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            fontSize = 32.sp,
            fontWeight = FontWeight.Normal,
        )
        trailingAction()
    }
    }
}
