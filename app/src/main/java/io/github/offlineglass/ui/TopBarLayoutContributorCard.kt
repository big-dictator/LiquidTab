package io.github.offlineglass.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import io.github.offlineglass.R

@Composable
internal fun TopBarLayoutContributorCard(miuix: Boolean = false) = ProfileInfoCard(
    "小郑大王", "感谢提供顶栏布局创意。", R.drawable.topbar_layout_contributor,
    "https://www.coolapk.com/u/2242350", miuix,
)

@Composable
internal fun BilibiliSearchContributorCard(miuix: Boolean = false) = ProfileInfoCard(
    "天才猫猫", "感谢提供哔哩哔哩搜索页创意。", R.drawable.bilibili_search_contributor,
    "https://www.coolapk.com/u/5819994", miuix,
)

@Composable
internal fun GlasmioContributorCard(miuix: Boolean = false) = ProfileInfoCard(
    "喵鲨", "感谢开发并开源 Glasmio。", R.drawable.glasmio_contributor,
    "https://www.coolapk.com/u/27290696", miuix,
)

@Composable
internal fun ProfileInfoCard(title: String, summary: String, avatar: Int, url: String, miuix: Boolean = false) {
    val uriHandler = LocalUriHandler.current
    val demo = LocalDemoScene.current != null
    val inset = 8.dp
    val avatarShape = if (demo) com.kyant.capsule.ContinuousRoundedRectangle(26.dp - inset)
        else BottomBarSquircleShape(CornerSize(10.dp), LocalIosSmoothing.current)
    val localizedSummary = managerText(summary) + " " + managerText("点击查看酷安主页。")
    val image: @Composable () -> Unit = {
        Image(
            painter = painterResource(avatar),
            contentDescription = managerText("$title 的头像"),
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(72.dp).clip(avatarShape),
        )
    }
    val open = { uriHandler.openUri(url) }
    if (demo) {
        ManagerStyleCard(Modifier.fillMaxWidth()) {
            io.github.neoruaa.glasmio.ui.GlasmioListRow(
                title = managerText(title), subtitle = localizedSummary,
                showTopSeparator = false, showDisclosure = true, onClick = open,
                leading = {
                    // The grouped row supplies 16 dp horizontally and centres its leading slot.
                    Box(Modifier.padding(vertical = inset).offset(x = inset - 16.dp)) { image() }
                },
            )
        }
    } else {
        InfoLinkCard(miuix, title, localizedSummary, open, image)
    }
}
