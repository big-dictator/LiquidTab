package io.github.offlineglass.ui

import io.github.offlineglass.config.ManagerSettings

// 3.0.2 device version snapshot. Informational only.
private val supportedVersions = mapOf(
    "com.tencent.weread" to "10.3.1",
    "com.dragon.read" to "7.4.9.32",
    "com.autonavi.minimap" to "17.06.0.2020", // 高德地图
    "tv.danmaku.bili" to "9.24.0", // 哔哩哔哩
    "com.android.systemui" to "17.03.260226.r", // 系统界面
    "com.miui.home" to "RELEASE-8.01.03.343-261102-12071722-R", // 小米桌面
    "com.miui.personalassistant" to "25.41.91.00-11202016", // 智能助理
    "com.miui.securitycenter" to "13.8.6-261127.0.1", // 手机管家
    "com.bilibili.app.in" to "6.10.0", // 哔哩哔哩国际版
    "com.sankuai.meituan.takeoutnew" to "8.88.3", // 美团外卖
    "com.sankuai.meituan" to "12.71.402", // 美团
    "com.xiaomi.smarthome" to "11.11.501", // 米家
    "com.xiaomi.vipaccount" to "6.8.5", // 小米社区
    "com.mi.health" to "3.62.0", // 小米运动健康
    "com.xiaomi.market" to "4.133.s.00", // 小米应用商店
    "com.netease.cloudmusic" to "9.6.45", // 网易云音乐
    "com.tencent.qqmusic" to "21.0.7.8", // QQ 音乐
    "com.spotify.music" to "9.2.8.2987", // Spotify
    "com.apple.android.music" to "7.0.3", // Apple Music
    "com.apple.android.music.classical" to "4.1", // Apple Music Classical
    "com.xingin.xhs" to "9.59.3", // 小红书
    "com.xunmeng.pinduoduo" to "8.36.0", // 拼多多
    "com.taobao.taobao" to "10.70.10", // 淘宝
    "com.ss.android.ugc.aweme" to "41.6.0", // 抖音
    "com.phoenix.read" to "7.4.9.32", // 红果短剧
    "com.zhiliaoapp.musically" to "48.1.4", // TikTok
    "com.cainiao.wireless" to "8.11.1207", // 菜鸟
    "com.taobao.idlefish" to "7.29.60", // 闲鱼
    "com.jingdong.app.mall" to "16.2.85", // 京东
    "com.baidu.tieba" to "23.0.1.0", // 百度贴吧
    "com.google.android.youtube" to "21.49.127", // YouTube
    "com.sina.weibo" to "16.12.2", // 微博
    "com.tencent.mm" to "8.0.81", // 微信
    "com.supwisdom.xjtu" to "2.2.50", // 移动交通大学
    "com.zhihu.android" to "11.20.0", // 知乎
    "com.openai.chatgpt" to "1.2026.335", // ChatGPT
    "com.huawei.health" to "17.0.11.300", // 华为运动健康
    "com.twitter.android" to "12.51.0-prod.01", // X
    "com.instagram.android" to "458.0.0.58.163", // Instagram
    "com.facebook.katana" to "590.1.0.55.111", // Facebook
    "com.reddit.frontpage" to "2026.49.0", // Reddit
    "com.quora.android" to "3.2.47", // Quora
    "org.telegram.messenger" to "13.4.6", // Telegram
)

private val hyperOsVersions = listOf("4.0.6", "4.0.8")
private val hyperOsBuild = Regex("""^OS([0-9]+\.[0-9]+\.[0-9]+)(?:\.|$)""")
private val hyperOsVersion by lazy {
    hyperOsBuild.find(android.os.Build.VERSION.INCREMENTAL)?.groupValues?.get(1)
}

internal fun ManagerSettings.displayVersion(pkg: String): String? =
    if (pkg == HyperOsApps.route) hyperOsVersion else installedVersions[pkg]

internal fun ManagerSettings.mismatchedVersion(pkg: String): String? {
    val actual = displayVersion(pkg) ?: return null
    if (pkg == HyperOsApps.route) return if (actual in hyperOsVersions) null else hyperOsVersions.joinToString(" / ")
    return supportedVersions[pkg]?.takeIf { it != actual }
}

internal val VersionRed = androidx.compose.ui.graphics.Color(0xFFFF453A)
