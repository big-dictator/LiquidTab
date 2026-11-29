package io.github.offlineglass.config

import android.graphics.Color
import android.os.Bundle

/** Locally persisted appearance and behavior settings for the glass navigation bar. */
data class GlassConfig(
    val enabled: Boolean = true,
    val themeMode: Int = THEME_SYSTEM,
    val tabWidth: Float = 76f,
    val bottomPadding: Float = 12f,
    val blurRadius: Float = 0f,
    /** Desktop long-press scene blur only, in logical dp; independent of bar optics. */
    val homeShortcutBlurRadius: Float = 10.132158f,
    val homeShortcutGlassBlurRadius: Float = 1.8f,
    val homeMenuTintOpacity: Float = 49.614464f,
    val homeMenuDimAmount: Float = 49.975254f,
    val homeLiquidGlassEnabled: Boolean = true,
    val homeWidgetGlassEnabled: Boolean = true,
    val homeWidgetTintStrength: Float = 0f,
    val homeGlassHighlightStrength: Float = 49.10038f,
    val homeGlassTintOpacity: Float = 10.35244f,
    val homeGlassBlurRadius: Float = 0f,
    /** Dock outer margins only: 0 touches the screen edge, 100 preserves the native maximum. */
    val homeDockMarginPercent: Float = 50.51414f,
    /** Native Dock height; changes layout and input together. */
    val homeDockHeightPercent: Float = 115.953224f,
    val homeDockRadiusPercent: Float = 150.17126f,
    val homeDockCurvePercent: Float = 105.17617f,
    val homeLargeFolderRadiusPercent: Float = 125.55059f,
    val homeLargeFolderCurvePercent: Float = 100.44057f,
    /** Folder, Dock and menu refraction; 100 preserves the previous material, 300 triples its displacement. */
    val homeGlassRefractionPercent: Float = 352.14737f,
    /** Corner radius as a percentage of the current bar/indicator height. */
    val cornerRadiusPercent: Float = 50f,
    val cornerSmoothing: Float = -1f,
    val barHeight: Float = 56f,
    val lightAlpha: Float = 0.80f,
    val darkAlpha: Float = 0.80f,
    /** Multiplier for the outer bar bloom stroke in dark mode only. */
    val darkBarHighlightStrength: Float = 0.60010695f,
    val highlightTransparency: Float = 0.45689443f,
    val iconScale: Float = 1.0f,
    val textSize: Float = 11f,
    val iconOnly: Boolean = false,
    val hiddenMask: Int = 0,
    val detachedPublish: Boolean = false,
    val meituanDetachedXiaotuan: Boolean = true,
    /** Domestic Bilibili home-only low-power edge treatments. */
    val bilibiliTopBar: Boolean = true,
    val bilibiliEdgeToEdgeFeed: Boolean = false,
    val bilibiliInDetachedSearch: Boolean = false,
    val bilibiliDetachedSearch: Boolean = false,
    val bilibiliInVideoAmbient: Boolean = false,
    val bilibiliVideoAmbient: Boolean = false,
    val douyinTopBar: Boolean = true,
    val hongguoTopBar: Boolean = true,
    val hongguoDetachedSearch: Boolean = false,
    val hongguoAutoCollapse: Boolean = true,
    val hongguoCollapseSeconds: Int = 30,
    val douyinDetachedSearch: Boolean = false,
    val tiktokTopBar: Boolean = true,
    val xhsTopBar: Boolean = true,
    val xhsScrollCollapse: Boolean = false,
    val feedScrollCollapse: Boolean = true,
    val douyinAutoCollapse: Boolean = true,
    val douyinCollapseSeconds: Int = 30,
    val xhsDetachedSearch: Boolean = false,
    val xhsEdgeToEdgeFeed: Boolean = false,
    val weiboHomeTopBar: Boolean = true,
    /** Translate only adapter-painted bottom labels; native clicks/accessibility remain untouched. */
    val managerEnglishNavigationLabels: Boolean = false,
    val tiktokPinnedTabs: String = io.github.offlineglass.config.TikTokTopChannels.DEFAULT_PINS,
    val douyinPinnedTabs: String = DouyinTopChannels.DEFAULT_PINS,
    val tiktokTallVideoFill: Boolean = false,
    val showPostButton: Boolean = true,
    val customAccentEnabled: Boolean = false,
    val customAccentColor: Int = DEFAULT_ACCENT,
    val showChannel: Boolean = false,
    val backdropCapture: Boolean = true,
    val nativeBlur: Boolean = false,
    val selectedAccent: Boolean = false,
    /** Spotify-only song-colored mini-player progress surface. */
    val spotifyProgressFill: Boolean = true,
    val spotifyBarOpacity: Float = 1f,
    val shortVideoBarOpacity: Float = 1f,
    val wechatFoldPlanB: Boolean = false,
    val wechatTopBarReconstruction: Boolean = true,
    val appleMusicClassicAccent: Boolean = false,
    val wechatTopBlurGradient: Boolean = false,
    /** X-only：信息流滚动时是否自动隐藏底栏（帖子详情页始终隐藏）。 */
    val xAutoHideBar: Boolean = false,
    val miHealthSimplifyMine: Boolean = true,
    val miHealthIosIcons: Boolean = true,
    val spotifyThreeTabFullWidth: Boolean = true,
    val spotifyPremiumAvailable: Boolean = true,
    val spotifyCreateCommand: Boolean = false,
    /** Global optical-effect gate. Navigation, blur and touch routing stay active. */
    val liquidGlassEnabled: Boolean = true,
    /** Global gate for page-bottom progressive blur veils. */
    val bottomGradientBlurEnabled: Boolean = false,
    val solidBarEnabled: Boolean = false,
    val outlineEnabled: Boolean = true,
    val postureEffectsEnabled: Boolean = false,
    val indicatorInteractionLightEnabled: Boolean = true,
    val simplifyTabSwitch: Boolean = true,
    /** Shared liquid motion: low values rebound, high values resist flow. */
    val liquidViscosity: Float = 25f,
    val refractionStrength: Float = 100.937164f,
    val flowHorizontalStrength: Float = 100f,
    val flowVerticalStrength: Float = 100f,
    val classicNavigation: Boolean = false,
    val bottomBarIconOnly: Boolean = true,
    /** Live device dark state, stamped by the module-side provider. */
    val systemDark: Boolean = false,
) {
    /** One physical tint alpha in both themes; RGB may still follow the theme. */
    fun surfaceTintColor(dark: Boolean): Int {
        val a = ((if (lightAlpha.isFinite()) lightAlpha else 0.80f).coerceIn(0f, 0.8f) * 255f).toInt()
        return if (dark) Color.argb(a, 33, 31, 38) else Color.argb(a, 255, 255, 255)
    }

    fun withSurfaceOpacity(color: Int): Int = if (Color.alpha(color) == 0 || solidBarEnabled) color
        else (color and 0x00ffffff) or (Color.alpha(surfaceTintColor(false)) shl 24)

    val refractionScale: Float get() = refractionStrength / 100f
    val refractionPaddingScale: Float get() = refractionScale.coerceAtLeast(1f)

    @JvmOverloads
    fun isYouTubeCreateVisible(): Boolean =
        showPostButton && (hiddenMask and (1 shl 2)) == 0

    fun isTiebaPublishVisible(): Boolean =
        showPostButton && (hiddenMask and (1 shl 2)) == 0


    fun normalized(packageName: String = ""): GlassConfig = copy(
        douyinCollapseSeconds = douyinCollapseSeconds.coerceIn(15, 120),
        hongguoCollapseSeconds = hongguoCollapseSeconds.coerceIn(15, 120),
        douyinDetachedSearch = douyinTopBar && douyinDetachedSearch,
        xhsDetachedSearch = xhsTopBar && xhsDetachedSearch,
        bilibiliDetachedSearch = bilibiliDetachedSearch &&
            (packageName != "tv.danmaku.bili" || hiddenMask and 31 != 0),
        detachedPublish = detachedPublish &&
            (packageName != "com.baidu.tieba" || isTiebaPublishVisible()) &&
            (packageName != "com.google.android.youtube" || isYouTubeCreateVisible()) &&
            (packageName != "com.zhiliaoapp.musically" || hiddenMask and (1 shl 2) == 0) &&
            (packageName != "com.ss.android.ugc.aweme" || (hiddenMask and 4 == 0 && !(douyinTopBar && douyinDetachedSearch))) &&
            (packageName != "com.xingin.xhs" || hiddenMask and (1 shl 2) == 0) &&
            (packageName != "com.taobao.idlefish" || hiddenMask and (1 shl 2) == 0) &&
            (packageName != "tv.danmaku.bili" ||
                (hiddenMask and (1 shl 2) == 0 && !(bilibiliDetachedSearch && hiddenMask and 31 != 0))),
        tiktokPinnedTabs = io.github.offlineglass.config.TikTokTopChannels.pins(tiktokPinnedTabs).joinToString("\n"),
        douyinPinnedTabs = DouyinTopChannels.pins(douyinPinnedTabs).joinToString("\n"),
        themeMode = themeMode.coerceIn(THEME_SYSTEM, THEME_DARK),
        tabWidth = tabWidth.coerceIn(64f, 92f),
        bottomPadding = bottomPadding.coerceIn(4f, 28f),
        blurRadius = blurRadius.coerceIn(0f, 16f),
        homeShortcutGlassBlurRadius = if (homeShortcutGlassBlurRadius.isFinite()) homeShortcutGlassBlurRadius.coerceIn(0f, 100f) else 0f,
        homeDockHeightPercent = if (homeDockHeightPercent.isFinite()) homeDockHeightPercent.coerceIn(75f, 130f) else 100f,
        homeDockRadiusPercent = if (homeDockRadiusPercent.isFinite()) homeDockRadiusPercent.coerceIn(0f, 200f) else 100f,
        homeWidgetTintStrength = if (homeWidgetTintStrength.isFinite()) homeWidgetTintStrength.coerceIn(0f, 100f) else 100f,
        homeGlassHighlightStrength = if (homeGlassHighlightStrength.isFinite()) homeGlassHighlightStrength.coerceIn(0f, MAX_HOME_GLASS_HIGHLIGHT_PERCENT) else 100f,
            homeGlassTintOpacity = if (homeGlassTintOpacity.isFinite()) homeGlassTintOpacity.coerceIn(0f, 100f) else 8f,
            homeGlassBlurRadius = if (homeGlassBlurRadius.isFinite()) homeGlassBlurRadius.coerceIn(0f, 16f) else 0f,
        homeDockCurvePercent = if (homeDockCurvePercent.isFinite()) homeDockCurvePercent.coerceIn(0f, 200f) else 100f,
        homeLargeFolderRadiusPercent = if (homeLargeFolderRadiusPercent.isFinite()) homeLargeFolderRadiusPercent.coerceIn(0f, 200f) else 100f,
        homeLargeFolderCurvePercent = if (homeLargeFolderCurvePercent.isFinite()) homeLargeFolderCurvePercent.coerceIn(0f, 200f) else 100f,
        homeDockMarginPercent = if (homeDockMarginPercent.isFinite()) homeDockMarginPercent.coerceIn(0f, 100f) else 100f,
        homeMenuTintOpacity = if (homeMenuTintOpacity.isFinite()) homeMenuTintOpacity.coerceIn(0f, 100f) else 8f,
        homeMenuDimAmount = if (homeMenuDimAmount.isFinite()) homeMenuDimAmount.coerceIn(0f, 100f) else 0f,
        homeGlassRefractionPercent = if (homeGlassRefractionPercent.isFinite()) homeGlassRefractionPercent.coerceIn(0f, MAX_HOME_GLASS_REFRACTION_PERCENT) else 100f,
        homeShortcutBlurRadius = if (homeShortcutBlurRadius.isFinite()) homeShortcutBlurRadius.coerceIn(0f, 100f) else 0f,
        liquidViscosity = if (liquidViscosity.isFinite()) liquidViscosity.coerceIn(0f, 100f) else 25f,
        refractionStrength = if (refractionStrength.isFinite()) refractionStrength.coerceIn(0f, 200f) else 100.937164f,
        flowHorizontalStrength = if (flowHorizontalStrength.isFinite()) flowHorizontalStrength.coerceIn(0f, 100f) else 100f,
        flowVerticalStrength = if (flowVerticalStrength.isFinite()) flowVerticalStrength.coerceIn(0f, 100f) else 100f,
        spotifyBarOpacity = if (spotifyBarOpacity.isFinite()) spotifyBarOpacity.coerceIn(0f, 1f) else 1f,
        shortVideoBarOpacity = if (shortVideoBarOpacity.isFinite()) shortVideoBarOpacity.coerceIn(0f, 1f) else 1f,
        cornerRadiusPercent = 50f,
        cornerSmoothing = -1f,
        barHeight = barHeight.coerceIn(MIN_BAR_HEIGHT, MAX_BAR_HEIGHT),
        lightAlpha = if (lightAlpha.isFinite()) lightAlpha.coerceIn(0f, 0.80f) else 0.80f,
        darkAlpha = if (lightAlpha.isFinite()) lightAlpha.coerceIn(0f, 0.80f) else 0.80f,
        darkBarHighlightStrength = darkBarHighlightStrength.coerceIn(0f, 1.7f),
        highlightTransparency = highlightTransparency.coerceIn(0f, 1f),
        // Per-app adapters such as QQ need a wider range because their source
        // navigation row is projected into a much narrower floating panel.
        iconScale = iconScale.coerceIn(0.70f, 1.40f),
        textSize = textSize.coerceIn(9f, 14f),
        customAccentColor = customAccentColor or Color.BLACK,
        bottomGradientBlurEnabled = false,
    )

    fun toBundle(packageName: String): Bundle = Bundle().apply {
        val value = normalized(packageName)
        putString(ConfigContract.KEY_PACKAGE, packageName)
        putBoolean(ConfigContract.KEY_ENABLED, value.enabled)
        putInt(ConfigContract.KEY_THEME_MODE, value.themeMode)
        putFloat(ConfigContract.KEY_TAB_WIDTH, value.tabWidth)
        putFloat(ConfigContract.KEY_BOTTOM_PADDING, value.bottomPadding)
        putFloat(ConfigContract.KEY_BLUR_RADIUS, value.blurRadius)
        putFloat(ConfigContract.KEY_HOME_SHORTCUT_BLUR_RADIUS, value.homeShortcutBlurRadius)
        putFloat(ConfigContract.KEY_HOME_SHORTCUT_GLASS_BLUR_RADIUS, value.homeShortcutGlassBlurRadius)
        putFloat(ConfigContract.KEY_HOME_MENU_TINT_OPACITY, value.homeMenuTintOpacity)
        putFloat(ConfigContract.KEY_HOME_MENU_DIM_AMOUNT, value.homeMenuDimAmount)
        putBoolean(ConfigContract.KEY_HOME_LIQUID_GLASS_ENABLED, value.homeLiquidGlassEnabled)
        putBoolean(ConfigContract.KEY_HOME_WIDGET_GLASS_ENABLED, value.homeWidgetGlassEnabled)
        putFloat(ConfigContract.KEY_HOME_WIDGET_TINT_STRENGTH, value.homeWidgetTintStrength)
        putFloat(ConfigContract.KEY_HOME_GLASS_HIGHLIGHT_STRENGTH, value.homeGlassHighlightStrength)
        putFloat(ConfigContract.KEY_HOME_GLASS_TINT_OPACITY, value.homeGlassTintOpacity)
        putFloat(ConfigContract.KEY_HOME_GLASS_BLUR_RADIUS, value.homeGlassBlurRadius)
        putFloat(ConfigContract.KEY_HOME_DOCK_HEIGHT_PERCENT, value.homeDockHeightPercent)
        putFloat(ConfigContract.KEY_HOME_DOCK_RADIUS_PERCENT, value.homeDockRadiusPercent)
        putFloat(ConfigContract.KEY_HOME_DOCK_CURVE_PERCENT, value.homeDockCurvePercent)
        putFloat(ConfigContract.KEY_HOME_LARGE_FOLDER_RADIUS_PERCENT, value.homeLargeFolderRadiusPercent)
        putFloat(ConfigContract.KEY_HOME_LARGE_FOLDER_CURVE_PERCENT, value.homeLargeFolderCurvePercent)
        putFloat(ConfigContract.KEY_HOME_DOCK_MARGIN_PERCENT, value.homeDockMarginPercent)
        putFloat(ConfigContract.KEY_HOME_GLASS_REFRACTION_PERCENT, value.homeGlassRefractionPercent)
        putFloat(ConfigContract.KEY_CORNER_RADIUS_PERCENT, value.cornerRadiusPercent)
        putFloat(ConfigContract.KEY_CORNER_SMOOTHING, value.cornerSmoothing)
        putFloat(ConfigContract.KEY_BAR_HEIGHT, value.barHeight)
        putFloat(ConfigContract.KEY_LIGHT_ALPHA, value.lightAlpha)
        putFloat(ConfigContract.KEY_DARK_ALPHA, value.darkAlpha)
        putFloat(ConfigContract.KEY_DARK_BAR_HIGHLIGHT_STRENGTH, value.darkBarHighlightStrength)
        putFloat(ConfigContract.KEY_HIGHLIGHT_TRANSPARENCY, value.highlightTransparency)
        putFloat(ConfigContract.KEY_ICON_SCALE, value.iconScale)
        putFloat(ConfigContract.KEY_TEXT_SIZE, value.textSize)
        putBoolean(ConfigContract.KEY_ICON_ONLY, value.iconOnly)
        putInt(ConfigContract.KEY_HIDDEN_MASK, value.hiddenMask)
        putBoolean(ConfigContract.KEY_DETACHED_PUBLISH, value.detachedPublish)
        putBoolean(ConfigContract.KEY_MEITUAN_DETACHED_XIAOTUAN, value.meituanDetachedXiaotuan)
        putBoolean(ConfigContract.KEY_BILIBILI_TOP_BAR, value.bilibiliTopBar)
        putBoolean(ConfigContract.KEY_BILIBILI_EDGE_TO_EDGE_FEED, value.bilibiliEdgeToEdgeFeed)
        putBoolean(ConfigContract.KEY_BILIBILI_IN_DETACHED_SEARCH, value.bilibiliInDetachedSearch)
        putBoolean(ConfigContract.KEY_BILIBILI_DETACHED_SEARCH, value.bilibiliDetachedSearch)
        putBoolean(ConfigContract.KEY_BILIBILI_IN_VIDEO_AMBIENT, value.bilibiliInVideoAmbient)
        putBoolean(ConfigContract.KEY_BILIBILI_VIDEO_AMBIENT, value.bilibiliVideoAmbient)
        putBoolean(ConfigContract.KEY_DOUYIN_TOP_BAR, value.douyinTopBar)
        putBoolean(ConfigContract.KEY_HONGGUO_TOP_BAR, value.hongguoTopBar)
        putBoolean(ConfigContract.KEY_HONGGUO_DETACHED_SEARCH, value.hongguoDetachedSearch)
        putBoolean(ConfigContract.KEY_HONGGUO_AUTO_COLLAPSE, value.hongguoAutoCollapse)
        putInt(ConfigContract.KEY_HONGGUO_COLLAPSE_SECONDS, value.hongguoCollapseSeconds)
        putBoolean(ConfigContract.KEY_DOUYIN_DETACHED_SEARCH, value.douyinDetachedSearch)
        putBoolean(ConfigContract.KEY_TIKTOK_TOP_BAR, value.tiktokTopBar)
        putBoolean(ConfigContract.KEY_XHS_TOP_BAR, value.xhsTopBar)
        putBoolean(ConfigContract.KEY_XHS_SCROLL_COLLAPSE, value.xhsScrollCollapse)
        putBoolean(ConfigContract.KEY_FEED_SCROLL_COLLAPSE, value.feedScrollCollapse)
        putBoolean(ConfigContract.KEY_DOUYIN_AUTO_COLLAPSE, value.douyinAutoCollapse)
        putInt(ConfigContract.KEY_DOUYIN_COLLAPSE_SECONDS, value.douyinCollapseSeconds)
        putBoolean(ConfigContract.KEY_XHS_DETACHED_SEARCH, value.xhsDetachedSearch)
        putBoolean(ConfigContract.KEY_XHS_EDGE_TO_EDGE_FEED, value.xhsEdgeToEdgeFeed)
        putBoolean(ConfigContract.KEY_WEIBO_HOME_TOP_BAR, value.weiboHomeTopBar)
        putBoolean(ConfigContract.KEY_MANAGER_ENGLISH_LABELS, value.managerEnglishNavigationLabels)
        putString(ConfigContract.KEY_TIKTOK_PINNED_TABS, value.tiktokPinnedTabs)
        putString(ConfigContract.KEY_DOUYIN_PINNED_TABS, value.douyinPinnedTabs)
        putBoolean(ConfigContract.KEY_TIKTOK_TALL_VIDEO_FILL, value.tiktokTallVideoFill)
        putBoolean(ConfigContract.KEY_SHOW_POST, value.showPostButton)
        putBoolean(ConfigContract.KEY_CUSTOM_ACCENT_ENABLED, value.customAccentEnabled)
        putInt(ConfigContract.KEY_CUSTOM_ACCENT_COLOR, value.customAccentColor)
        putBoolean(ConfigContract.KEY_SHOW_CHANNEL, value.showChannel)
        putBoolean(ConfigContract.KEY_BACKDROP_CAPTURE, value.backdropCapture)
        putBoolean(ConfigContract.KEY_NATIVE_BLUR, value.nativeBlur)
        putBoolean(ConfigContract.KEY_SELECTED_ACCENT, value.selectedAccent)
        putFloat(ConfigContract.KEY_SPOTIFY_BAR_OPACITY, value.spotifyBarOpacity)
        putFloat(ConfigContract.KEY_SHORT_VIDEO_BAR_OPACITY, value.shortVideoBarOpacity)
        putBoolean(ConfigContract.KEY_SPOTIFY_PROGRESS_FILL, value.spotifyProgressFill)
        putBoolean(ConfigContract.KEY_WECHAT_FOLD_PLAN_B, value.wechatFoldPlanB)
        putBoolean(ConfigContract.KEY_WECHAT_TOP_BAR_RECONSTRUCTION, value.wechatTopBarReconstruction)
        putBoolean(ConfigContract.KEY_APPLE_MUSIC_CLASSIC_ACCENT, value.appleMusicClassicAccent)
        putBoolean(ConfigContract.KEY_WECHAT_TOP_BLUR_GRADIENT, value.wechatTopBlurGradient)
        putBoolean(ConfigContract.KEY_X_AUTO_HIDE_BAR, value.xAutoHideBar)
        putBoolean(ConfigContract.KEY_MI_HEALTH_SIMPLIFY_MINE, value.miHealthSimplifyMine)
        putBoolean(ConfigContract.KEY_MI_HEALTH_IOS_ICONS, value.miHealthIosIcons)
        putBoolean(ConfigContract.KEY_SPOTIFY_THREE_TAB_FULL_WIDTH, value.spotifyThreeTabFullWidth)
        putBoolean(ConfigContract.KEY_SPOTIFY_PREMIUM_AVAILABLE, value.spotifyPremiumAvailable)
        putBoolean(ConfigContract.KEY_SPOTIFY_CREATE_COMMAND, value.spotifyCreateCommand)
        putBoolean(ConfigContract.KEY_LIQUID_GLASS_ENABLED, value.liquidGlassEnabled)
        putBoolean(ConfigContract.KEY_BOTTOM_GRADIENT_BLUR_ENABLED, value.bottomGradientBlurEnabled)
        putBoolean(ConfigContract.KEY_SOLID_BAR_ENABLED, value.solidBarEnabled)
        putBoolean(ConfigContract.KEY_OUTLINE_ENABLED, value.outlineEnabled)
        putBoolean(ConfigContract.KEY_POSTURE_EFFECTS, value.postureEffectsEnabled)
        putBoolean(ConfigContract.KEY_INDICATOR_INTERACTION_LIGHT, value.indicatorInteractionLightEnabled)
        putBoolean(ConfigContract.KEY_SIMPLIFY_TAB_SWITCH, value.simplifyTabSwitch)
        putFloat(ConfigContract.KEY_LIQUID_VISCOSITY, value.liquidViscosity)
        putFloat(ConfigContract.KEY_REFRACTION_STRENGTH, value.refractionStrength)
        putFloat(ConfigContract.KEY_FLOW_HORIZONTAL, value.flowHorizontalStrength)
        putFloat(ConfigContract.KEY_FLOW_VERTICAL, value.flowVerticalStrength)
        putBoolean(ConfigContract.KEY_CLASSIC_NAVIGATION, value.classicNavigation)
        putBoolean(ConfigContract.KEY_BOTTOM_BAR_ICON_ONLY, value.bottomBarIconOnly)
    }

    companion object {
        const val MAX_HOME_GLASS_HIGHLIGHT_PERCENT = 200f
        const val MAX_HOME_GLASS_REFRACTION_PERCENT = 500f
        const val MIN_BAR_HEIGHT = 50f
        const val MAX_BAR_HEIGHT = 64f
        const val THEME_SYSTEM = 0
        const val THEME_LIGHT = 1
        const val THEME_DARK = 2
        const val DEFAULT_ACCENT: Int = -30208

        fun fromBundle(bundle: Bundle?): GlassConfig {
            if (bundle == null) return GlassConfig()
            val homeDefaults = GlassConfig()
            return GlassConfig(
                enabled = bundle.getBoolean(ConfigContract.KEY_ENABLED, true),
                themeMode = bundle.getInt(ConfigContract.KEY_THEME_MODE, THEME_SYSTEM),
                tabWidth = bundle.getFloat(ConfigContract.KEY_TAB_WIDTH, 76f),
                bottomPadding = bundle.getFloat(ConfigContract.KEY_BOTTOM_PADDING, 12f),
                blurRadius = bundle.getFloat(ConfigContract.KEY_BLUR_RADIUS, 0f),
                homeShortcutBlurRadius = bundle.getFloat(ConfigContract.KEY_HOME_SHORTCUT_BLUR_RADIUS, homeDefaults.homeShortcutBlurRadius),
                homeShortcutGlassBlurRadius = bundle.getFloat(ConfigContract.KEY_HOME_SHORTCUT_GLASS_BLUR_RADIUS, homeDefaults.homeShortcutGlassBlurRadius),
                homeMenuTintOpacity = bundle.getFloat(ConfigContract.KEY_HOME_MENU_TINT_OPACITY, homeDefaults.homeMenuTintOpacity),
                homeMenuDimAmount = bundle.getFloat(ConfigContract.KEY_HOME_MENU_DIM_AMOUNT, homeDefaults.homeMenuDimAmount),
                homeLiquidGlassEnabled = bundle.getBoolean(ConfigContract.KEY_HOME_LIQUID_GLASS_ENABLED, homeDefaults.homeLiquidGlassEnabled),
                homeWidgetGlassEnabled = bundle.getBoolean(ConfigContract.KEY_HOME_WIDGET_GLASS_ENABLED, homeDefaults.homeWidgetGlassEnabled),
                homeWidgetTintStrength = bundle.getFloat(ConfigContract.KEY_HOME_WIDGET_TINT_STRENGTH, homeDefaults.homeWidgetTintStrength),
                homeGlassHighlightStrength = bundle.getFloat(ConfigContract.KEY_HOME_GLASS_HIGHLIGHT_STRENGTH, homeDefaults.homeGlassHighlightStrength),
                homeGlassTintOpacity = bundle.getFloat(ConfigContract.KEY_HOME_GLASS_TINT_OPACITY, homeDefaults.homeGlassTintOpacity),
                homeGlassBlurRadius = bundle.getFloat(ConfigContract.KEY_HOME_GLASS_BLUR_RADIUS, homeDefaults.homeGlassBlurRadius),
                homeDockHeightPercent = bundle.getFloat(ConfigContract.KEY_HOME_DOCK_HEIGHT_PERCENT, homeDefaults.homeDockHeightPercent),
                homeDockRadiusPercent = bundle.getFloat(ConfigContract.KEY_HOME_DOCK_RADIUS_PERCENT, homeDefaults.homeDockRadiusPercent),
                homeDockCurvePercent = bundle.getFloat(ConfigContract.KEY_HOME_DOCK_CURVE_PERCENT, homeDefaults.homeDockCurvePercent),
                homeLargeFolderRadiusPercent = bundle.getFloat(ConfigContract.KEY_HOME_LARGE_FOLDER_RADIUS_PERCENT, homeDefaults.homeLargeFolderRadiusPercent),
                homeLargeFolderCurvePercent = bundle.getFloat(ConfigContract.KEY_HOME_LARGE_FOLDER_CURVE_PERCENT, homeDefaults.homeLargeFolderCurvePercent),
                homeDockMarginPercent = bundle.getFloat(ConfigContract.KEY_HOME_DOCK_MARGIN_PERCENT, homeDefaults.homeDockMarginPercent),
                homeGlassRefractionPercent = bundle.getFloat(ConfigContract.KEY_HOME_GLASS_REFRACTION_PERCENT, bundle.getFloat(ConfigContract.KEY_HOME_FOLDER_REFRACTION_PERCENT, homeDefaults.homeGlassRefractionPercent)),
                cornerRadiusPercent = bundle.getFloat(ConfigContract.KEY_CORNER_RADIUS_PERCENT, 50f),
                cornerSmoothing = bundle.getFloat(ConfigContract.KEY_CORNER_SMOOTHING, -1f),
                barHeight = bundle.getFloat(ConfigContract.KEY_BAR_HEIGHT, 56f),
                lightAlpha = bundle.getFloat(ConfigContract.KEY_LIGHT_ALPHA, 0.80f),
                darkAlpha = bundle.getFloat(ConfigContract.KEY_DARK_ALPHA, 0.80f),
                darkBarHighlightStrength = bundle.getFloat(ConfigContract.KEY_DARK_BAR_HIGHLIGHT_STRENGTH, 0.60010695f),
                highlightTransparency = bundle.getFloat(ConfigContract.KEY_HIGHLIGHT_TRANSPARENCY, 0.45689443f),
                iconScale = bundle.getFloat(ConfigContract.KEY_ICON_SCALE, 1f),
                textSize = bundle.getFloat(ConfigContract.KEY_TEXT_SIZE, 11f),
                iconOnly = bundle.getBoolean(ConfigContract.KEY_ICON_ONLY, false),
                hiddenMask = bundle.getInt(ConfigContract.KEY_HIDDEN_MASK, 0),
                detachedPublish = bundle.getBoolean(ConfigContract.KEY_DETACHED_PUBLISH, false),
                meituanDetachedXiaotuan = bundle.getBoolean(ConfigContract.KEY_MEITUAN_DETACHED_XIAOTUAN, true),
                bilibiliTopBar = bundle.getBoolean(ConfigContract.KEY_BILIBILI_TOP_BAR, true),
                bilibiliEdgeToEdgeFeed = bundle.getBoolean(ConfigContract.KEY_BILIBILI_EDGE_TO_EDGE_FEED, false),
                bilibiliInDetachedSearch = bundle.getBoolean(ConfigContract.KEY_BILIBILI_IN_DETACHED_SEARCH, false),
                bilibiliDetachedSearch = bundle.getBoolean(ConfigContract.KEY_BILIBILI_DETACHED_SEARCH, false),
                bilibiliInVideoAmbient = bundle.getBoolean(ConfigContract.KEY_BILIBILI_IN_VIDEO_AMBIENT, false),
                bilibiliVideoAmbient = bundle.getBoolean(ConfigContract.KEY_BILIBILI_VIDEO_AMBIENT, false),
                douyinTopBar = bundle.getBoolean(ConfigContract.KEY_DOUYIN_TOP_BAR, true),
                hongguoTopBar = bundle.getBoolean(ConfigContract.KEY_HONGGUO_TOP_BAR, true),
                hongguoDetachedSearch = bundle.getBoolean(ConfigContract.KEY_HONGGUO_DETACHED_SEARCH),
                hongguoAutoCollapse = bundle.getBoolean(ConfigContract.KEY_HONGGUO_AUTO_COLLAPSE, true),
                hongguoCollapseSeconds = bundle.getInt(ConfigContract.KEY_HONGGUO_COLLAPSE_SECONDS, 30),
                douyinDetachedSearch = bundle.getBoolean(ConfigContract.KEY_DOUYIN_DETACHED_SEARCH),
                tiktokTopBar = bundle.getBoolean(ConfigContract.KEY_TIKTOK_TOP_BAR, true),
                xhsTopBar = bundle.getBoolean(ConfigContract.KEY_XHS_TOP_BAR, true),
                xhsScrollCollapse = bundle.getBoolean(ConfigContract.KEY_XHS_SCROLL_COLLAPSE),
                feedScrollCollapse = bundle.getBoolean(ConfigContract.KEY_FEED_SCROLL_COLLAPSE, true),
                douyinAutoCollapse = bundle.getBoolean(ConfigContract.KEY_DOUYIN_AUTO_COLLAPSE, true),
                douyinCollapseSeconds = bundle.getInt(ConfigContract.KEY_DOUYIN_COLLAPSE_SECONDS, 30),
                xhsDetachedSearch = bundle.getBoolean(ConfigContract.KEY_XHS_DETACHED_SEARCH),
                xhsEdgeToEdgeFeed = bundle.getBoolean(ConfigContract.KEY_XHS_EDGE_TO_EDGE_FEED, false),
                weiboHomeTopBar = bundle.getBoolean(ConfigContract.KEY_WEIBO_HOME_TOP_BAR, true),
                managerEnglishNavigationLabels = bundle.getBoolean(ConfigContract.KEY_MANAGER_ENGLISH_LABELS, false),
                tiktokPinnedTabs = bundle.getString(ConfigContract.KEY_TIKTOK_PINNED_TABS,
                    io.github.offlineglass.config.TikTokTopChannels.DEFAULT_PINS).orEmpty(),
                douyinPinnedTabs = bundle.getString(ConfigContract.KEY_DOUYIN_PINNED_TABS, DouyinTopChannels.DEFAULT_PINS).orEmpty(),
                tiktokTallVideoFill = bundle.getBoolean(ConfigContract.KEY_TIKTOK_TALL_VIDEO_FILL, false),
                showPostButton = bundle.getBoolean(ConfigContract.KEY_SHOW_POST, true),
                customAccentEnabled = bundle.getBoolean(ConfigContract.KEY_CUSTOM_ACCENT_ENABLED, false),
                customAccentColor = bundle.getInt(ConfigContract.KEY_CUSTOM_ACCENT_COLOR, DEFAULT_ACCENT),
                showChannel = bundle.getBoolean(ConfigContract.KEY_SHOW_CHANNEL, false),
                backdropCapture = bundle.getBoolean(ConfigContract.KEY_BACKDROP_CAPTURE, true),
                nativeBlur = bundle.getBoolean(ConfigContract.KEY_NATIVE_BLUR, false),
                selectedAccent = bundle.getBoolean(ConfigContract.KEY_SELECTED_ACCENT, false),
                spotifyBarOpacity = bundle.getFloat(ConfigContract.KEY_SPOTIFY_BAR_OPACITY, 1f),
                shortVideoBarOpacity = bundle.getFloat(ConfigContract.KEY_SHORT_VIDEO_BAR_OPACITY, 1f),
                spotifyProgressFill = bundle.getBoolean(ConfigContract.KEY_SPOTIFY_PROGRESS_FILL, true),
                wechatFoldPlanB = bundle.getBoolean(ConfigContract.KEY_WECHAT_FOLD_PLAN_B, false),
                wechatTopBarReconstruction = bundle.getBoolean(ConfigContract.KEY_WECHAT_TOP_BAR_RECONSTRUCTION, true),
                appleMusicClassicAccent = bundle.getBoolean(ConfigContract.KEY_APPLE_MUSIC_CLASSIC_ACCENT),
                wechatTopBlurGradient = bundle.getBoolean(ConfigContract.KEY_WECHAT_TOP_BLUR_GRADIENT, false),
                xAutoHideBar = bundle.getBoolean(ConfigContract.KEY_X_AUTO_HIDE_BAR, false),
                miHealthSimplifyMine = bundle.getBoolean(ConfigContract.KEY_MI_HEALTH_SIMPLIFY_MINE, true),
                miHealthIosIcons = bundle.getBoolean(ConfigContract.KEY_MI_HEALTH_IOS_ICONS, true),
                spotifyThreeTabFullWidth = bundle.getBoolean(ConfigContract.KEY_SPOTIFY_THREE_TAB_FULL_WIDTH, true),
                spotifyPremiumAvailable = bundle.getBoolean(ConfigContract.KEY_SPOTIFY_PREMIUM_AVAILABLE, true),
                spotifyCreateCommand = bundle.getBoolean(ConfigContract.KEY_SPOTIFY_CREATE_COMMAND, false),
                liquidGlassEnabled = bundle.getBoolean(ConfigContract.KEY_LIQUID_GLASS_ENABLED, true),
                bottomGradientBlurEnabled = false,
                solidBarEnabled = bundle.getBoolean(ConfigContract.KEY_SOLID_BAR_ENABLED, false),
                outlineEnabled = bundle.getBoolean(ConfigContract.KEY_OUTLINE_ENABLED, true),
                postureEffectsEnabled = bundle.getBoolean(ConfigContract.KEY_POSTURE_EFFECTS, false),
                indicatorInteractionLightEnabled = bundle.getBoolean(ConfigContract.KEY_INDICATOR_INTERACTION_LIGHT, true),
                simplifyTabSwitch = bundle.getBoolean(ConfigContract.KEY_SIMPLIFY_TAB_SWITCH, true),
                liquidViscosity = bundle.getFloat(ConfigContract.KEY_LIQUID_VISCOSITY, 25f),
                refractionStrength = bundle.getFloat(ConfigContract.KEY_REFRACTION_STRENGTH, 100.937164f),
                flowHorizontalStrength = bundle.getFloat(ConfigContract.KEY_FLOW_HORIZONTAL, 100f),
                flowVerticalStrength = bundle.getFloat(ConfigContract.KEY_FLOW_VERTICAL, 100f),
                classicNavigation = bundle.getBoolean(ConfigContract.KEY_CLASSIC_NAVIGATION, false),
                bottomBarIconOnly = bundle.getBoolean(ConfigContract.KEY_BOTTOM_BAR_ICON_ONLY, true),
                systemDark = bundle.getBoolean(ConfigContract.KEY_SYSTEM_DARK, false),
            ).normalized(bundle.getString(ConfigContract.KEY_PACKAGE).orEmpty())
        }
    }
}

