package io.github.offlineglass.config

import android.content.SharedPreferences

/** Decode the same SystemUI settings from manager storage and the LSPosed startup mirror. */
internal fun GlassConfig.withStoredSystemUiSettings(
    p: SharedPreferences,
    prefix: String,
    defaults: GlassConfig,
): GlassConfig = copy(
    systemUiBlurFraction = p.getFloat(prefix + ConfigContract.KEY_SYSTEM_UI_BLUR_FRACTION, defaults.systemUiBlurFraction),
    systemUiGlassStrength = p.getFloat(prefix + ConfigContract.KEY_SYSTEM_UI_GLASS_STRENGTH, defaults.systemUiGlassStrength),
    systemUiShadeGlassStrength = p.getFloat(prefix + ConfigContract.KEY_SYSTEM_UI_SHADE_GLASS_STRENGTH,
        p.getFloat(prefix + ConfigContract.KEY_SYSTEM_UI_GLASS_STRENGTH, defaults.systemUiShadeGlassStrength)),
    systemUiShadeRefractionRange = p.getFloat(prefix + ConfigContract.KEY_SYSTEM_UI_SHADE_REFRACTION_RANGE, defaults.systemUiShadeRefractionRange),
    systemUiShadeBackgroundScalePercent = p.getInt(prefix + ConfigContract.KEY_SYSTEM_UI_SHADE_BACKGROUND_SCALE, defaults.systemUiShadeBackgroundScalePercent),
    systemUiShadeBackgroundBlendPercent = p.getInt(prefix + ConfigContract.KEY_SYSTEM_UI_SHADE_BACKGROUND_BLEND, defaults.systemUiShadeBackgroundBlendPercent),
    systemUiGlassEnabled = p.getBoolean(prefix + ConfigContract.KEY_SYSTEM_UI_GLASS_ENABLED, defaults.systemUiGlassEnabled),
    systemUiShadeSoftGlass = p.getBoolean(prefix + ConfigContract.KEY_SYSTEM_UI_SHADE_SOFT_GLASS, false),
    systemUiGlasmioCurve = p.getBoolean(prefix + ConfigContract.KEY_SYSTEM_UI_GLASMIO_CURVE, defaults.systemUiGlasmioCurve),
    systemUiControlRadii = p.getString(prefix + ConfigContract.KEY_SYSTEM_UI_CONTROL_RADII, null).orEmpty(),
    systemUiControlArrangement = p.getString(prefix + ConfigContract.KEY_SYSTEM_UI_CONTROL_ARRANGEMENT, null).orEmpty(),
    systemUiFusionPreviewCount = p.getInt(prefix + ConfigContract.KEY_SYSTEM_UI_FUSION_PREVIEW_COUNT, GlassConfig.DEFAULT_FUSION_PREVIEW_COUNT),
    systemUiShadeCornerPercent = p.getFloat(prefix + ConfigContract.KEY_SYSTEM_UI_SHADE_CORNER_PERCENT, 100f),
    systemUiNotificationCornerPercent = p.getFloat(prefix + ConfigContract.KEY_SYSTEM_UI_NOTIFICATION_CORNER_PERCENT, 120f),
    systemUiShadeEnabled = p.getBoolean(prefix + ConfigContract.KEY_SYSTEM_UI_SHADE_ENABLED,
        p.getBoolean(prefix + ConfigContract.KEY_SYSTEM_UI_GLASS_ENABLED, defaults.systemUiShadeEnabled)),
    systemUiShadeButtonBlur = p.getFloat(prefix + ConfigContract.KEY_SYSTEM_UI_SHADE_BUTTON_BLUR,
        defaults.systemUiShadeButtonBlur),
    systemUiIslandEnabled = p.getBoolean(prefix + ConfigContract.KEY_SYSTEM_UI_ISLAND_ENABLED, defaults.systemUiIslandEnabled),
    systemUiIslandAudio = p.getBoolean(prefix + ConfigContract.KEY_SYSTEM_UI_ISLAND_AUDIO, false),
    systemUiIslandContinuousCorners = p.getBoolean(prefix + ConfigContract.KEY_SYSTEM_UI_ISLAND_CONTINUOUS_CORNERS, false),
    systemUiIslandAlwaysStroke = p.getBoolean(prefix + ConfigContract.KEY_SYSTEM_UI_ISLAND_ALWAYS_STROKE, false),
    gestureHint = p.getBoolean(prefix + ConfigContract.KEY_GESTURE_HINT, false),
    gestureHintAutoHide = p.getBoolean(prefix + ConfigContract.KEY_GESTURE_HINT_AUTO_HIDE, false),
    gestureHintFollowWindow = p.getBoolean(prefix + ConfigContract.KEY_GESTURE_HINT_FOLLOW_WINDOW, true),
    lockShortcut = LockShortcut.shared(p.getBoolean(prefix + ConfigContract.KEY_LOCK_LEFT_GLASS, false),
        p.getInt(prefix + ConfigContract.KEY_LOCK_LEFT_DP, defaults.lockShortcut.diameterDp),
        p.getBoolean(prefix + ConfigContract.KEY_LOCK_RIGHT_GLASS, false),
        p.getInt(prefix + ConfigContract.KEY_LOCK_RIGHT_DP, defaults.lockShortcut.diameterDp)),
    lockMaterial = LockScreenMaterial.decode(p.getString(prefix + ConfigContract.KEY_LOCK_MATERIAL, null)),
    lockEnabled = p.getBoolean(prefix + ConfigContract.KEY_LOCK_ENABLED, true),
    lockBlurPx = p.getInt(prefix + ConfigContract.KEY_LOCK_BLUR_PX, 0),
    // Inherit the effective legacy blur value when a dedicated value is absent.
    systemUiExtraBlurRadius = p.getFloat(prefix + ConfigContract.KEY_SYSTEM_UI_EXTRA_BLUR_RADIUS,
        defaults.systemUiExtraBlurRadius),
)
