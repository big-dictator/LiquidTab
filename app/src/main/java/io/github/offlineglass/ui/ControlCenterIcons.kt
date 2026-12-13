package io.github.offlineglass.ui

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Resources
import android.graphics.drawable.AnimatedVectorDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import io.github.offlineglass.config.ControlCenterBlueprint
import io.github.offlineglass.config.ControlCenterCardMetrics
import io.github.offlineglass.config.ControlCenterMediaCardMetrics
import io.github.offlineglass.rendering.StaticTileGlyph

/** Resolve glyphs by tile spec and the installed SystemUI resource names. */
internal class ControlCenterIcons(private val context: Context) {
    private val packages = context.packageManager
    private val plugin = resources(PLUGIN)
    private val systemUi = resources(SYSTEM_UI)
    private val pluginTheme = plugin?.let { res ->
        val style = res.getIdentifier("ControlCenter", "style", PLUGIN)
        if (style == 0) null else res.newTheme().apply { applyStyle(style, true) }
    }
    val sliderIconSize = dimension("toggle_slider_icon_size")
    val sliderIconBottomMargin = dimension("toggle_slider_icon_bottom_margin")
    private val tileDiameter = dimension("qs_tile_item_icon_size")
    private val vectorTileSize = dimension("qs_tile_item_icon_inner_size")
    private val bitmapTileSize = dimension("qs_tile_item_icon_bitmap_size")
    private val icons = mutableMapOf<String, Icon?>()
    private val paintedShares = java.util.WeakHashMap<Drawable, Float>()

    data class Icon(
        val drawable: Drawable,
        val label: String? = null,
        val fullSize: Boolean = drawable is AnimatedVectorDrawable,
        val bitmapSize: Boolean = drawable is BitmapDrawable,
        val stackRatio: Float? = null,
    ) {
        val ink by lazy(LazyThreadSafetyMode.NONE) {
            runCatching { StaticTileGlyph.measureBounds(drawable) }.getOrNull()
        }
    }
    val cardMetrics = ControlCenterCardMetrics.read(plugin)
    val mediaCardMetrics = ControlCenterMediaCardMetrics.read(plugin)
    val expandedCardMetrics = io.github.offlineglass.config.ControlCenterExpandedCardMetrics.read(plugin)
    val fusionButtonDiameter = io.github.offlineglass.config.ControlCenterExpandedCardMetrics.buttonDiameter(plugin)
    val mediaCoverExample by lazy { pluginDrawable("miplay_cover_default")?.drawable }
    val wideMediaCoverExample by lazy { context.getDrawable(io.github.offlineglass.R.drawable.cc_media_cover_note)?.mutate() }
    val mediaDeviceExample by lazy { pluginDrawable("ic_media_device_default")?.drawable }
    val mediaPlaybackExamples by lazy {
        listOf("ic_media_prev", "ic_media_play", "ic_media_next").map { pluginDrawable(it)?.drawable }
    }

    fun cardIcon(key: String, active: Boolean, settleAnimation: Boolean = true): Icon? {
        val kind = if (key == "card:wifi") "wifi" else "cellular"
        val state = if (active) "on" else "off"
        return drawable(systemUi, SYSTEM_UI, "ic_cc_qs_${kind}_$state", settleAnimation = settleAnimation)
    }

    fun cardTitle(key: String): String? {
        val res = systemUi ?: return null
        val name = if (key == "card:wifi") "quick_settings_wifi_label" else "quick_settings_cellular_detail_title"
        return res.getIdentifier(name, "string", SYSTEM_UI).takeIf { it != 0 }?.let(res::getString)
    }

    fun nativeTile(art: ControlCenterBlueprint.TileIcon): Icon? {
        val resource = art.resource
        val image = if (resource != null) {
            val name = resource.substringAfter('/')
            when (resource.substringBefore(':')) {
                PLUGIN -> pluginDrawable(name)
                SYSTEM_UI -> drawable(systemUi, SYSTEM_UI, name)
                else -> null
            }
        } else art.bitmap?.let { Icon(BitmapDrawable(context.resources, it)) }
        return image?.copy(label = art.label.takeIf { it.isNotBlank() }, fullSize = art.fullSize,
            bitmapSize = art.bitmapSize, stackRatio = art.stackRatio)
    }

    fun sizeFor(icon: Icon, slider: Boolean, available: Float): Float {
        val nativeSize = when {
            slider -> sliderIconSize
            icon.fullSize -> available
            icon.bitmapSize -> bitmapTileSize
            else -> vectorTileSize
        }
        return (nativeSize?.toFloat() ?: available / 2f).coerceAtMost(available)
    }

    fun stackGlyphRatio(icon: Icon): Float {
        icon.stackRatio?.let { return it }
        val diameter = tileDiameter?.toFloat() ?: return if (icon.fullSize) 1f else .5f
        return sizeFor(icon, slider = false, available = diameter) / diameter
    }

    fun wideGlyphExtent(icon: Icon, viewport: Int): Int {
        val share = (icon.drawable as? AnimatedVectorDrawable)?.let { glyph ->
            paintedShares.getOrPut(glyph) { runCatching { StaticTileGlyph.paintedShare(glyph) }.getOrDefault(1f) }
        } ?: 1f
        return cardMetrics.wideIconExtent(viewport, share)
    }

    fun forControl(key: String): Icon? {
        if (icons.containsKey(key)) return icons[key]
        return load(key).also { icons[key] = it }
    }

    private fun load(key: String): Icon? {
        val spec = key.removePrefix("tile:")
        return when {
            key == "fusion" -> pluginDrawable("ic_device_center_detail_item", "融合设备中心")
            key == "brightness" -> pluginDrawable("ic_brightness_slider")
            key == "volume" -> pluginDrawable("ic_volume_slider_media_enabled")
            spec == "screenrecordertile" -> pluginDrawable("ic_qs_screenrecorder", "屏幕录制")
            spec == "misharetile" || spec == "custom(com.miui.mishare.connectivity/.tile.MiShareTileService)" ->
                pluginDrawable("ic_qs_mishare", "小米互传") ?: serviceDrawable(spec)
            spec.startsWith("custom(") -> serviceDrawable(spec)
            else -> pluginTileDrawables[spec]?.let { pluginDrawable(it) }
                ?: systemTileDrawables[spec]?.let { drawable(systemUi, SYSTEM_UI, it) }
        }
    }

    private fun serviceDrawable(spec: String): Icon? = runCatching {
        if (!spec.endsWith(')')) return null
        val component = ComponentName.unflattenFromString(spec.removePrefix("custom(").dropLast(1)) ?: return null
        val service = packages.getServiceInfo(component, PackageManager.MATCH_DISABLED_COMPONENTS)
        if (service.permission != "android.permission.BIND_QUICK_SETTINGS_TILE") return null
        val resourceId = service.icon.takeIf { it != 0 } ?: service.applicationInfo.icon
        if (resourceId == 0) return null
        val art = packages.getResourcesForApplication(service.applicationInfo).getDrawable(resourceId, null)
        Icon(settled(art), service.loadLabel(packages).toString())
    }.getOrNull()

    private fun pluginDrawable(name: String, label: String? = null) =
        drawable(plugin, PLUGIN, name, pluginTheme)?.copy(label = label)

    private fun resources(packageName: String): Resources? =
        runCatching { packages.getResourcesForApplication(packageName) }.getOrNull()

    private fun dimension(name: String): Int? = runCatching {
        val id = plugin?.getIdentifier(name, "dimen", PLUGIN) ?: return null
        plugin.getDimensionPixelSize(id)
    }.getOrNull()

    private fun drawable(res: Resources?, packageName: String, name: String, theme: Resources.Theme? = null,
        settleAnimation: Boolean = true): Icon? = runCatching {
        val id = res?.getIdentifier(name, "drawable", packageName) ?: return null
        val art = res.getDrawable(id, theme)
        Icon(if (settleAnimation) settled(art) else art.mutate())
    }.getOrNull()

    private fun settled(drawable: Drawable): Drawable {
        val art = drawable.mutate()
        if (art is AnimatedVectorDrawable) runCatching { StaticTileGlyph.finish(art) }
        return art
    }

    private companion object {
        const val PLUGIN = "miui.systemui.plugin"
        const val SYSTEM_UI = "com.android.systemui"

        val pluginTileDrawables = mapOf(
            "aitranslate" to "ic_qs_aitranslate",
            "aisubtitles" to "ic_qs_aisubtitles",
            "camerahandle" to "ic_camera_handle_charge",
            "carsickness" to "ic_qs_carsickness",
            "dolbyatomssound" to "ic_qs_dolby_atoms_enable",
            "freeformhang" to "ic_qs_hang",
            "hearingassisttile" to "ic_qs_hearing_assist_enable",
            "milinkcast" to "ic_qs_cast_rect",
            "scanner" to "ic_qs_scanner",
            "uwb_shp" to "ic_qs_uwb_smarthome",
            "voicetrans" to "ic_qs_char_voice_trans_new",
            "wirelesspower" to "ic_qs_wireless_chg_enabled",
        )

        val systemTileDrawables = mapOf(
            "airplane" to "ic_cc_qs_airplane_on",
            "autobrightness" to "ic_cc_qs_auto_brightness_on",
            "batterysaver" to "ic_cc_qs_power_save_on",
            "bt" to "ic_cc_qs_bluetooth_on",
            "cell" to "ic_cc_qs_cellular_on",
            "dnd" to "ic_cc_qs_quiet_on",
            "drivemode" to "ic_cc_qs_drive_mode_on",
            "flashlight" to "ic_cc_qs_flashlight_on",
            "gps" to "ic_cc_qs_gps_on",
            "hotspot" to "ic_cc_qs_hotspot_on",
            "location" to "ic_cc_qs_location_on",
            "mute" to "ic_cc_qs_mute_on",
            "nfc" to "ic_cc_qs_nfc_on",
            "night" to "ic_cc_qs_night_mode_on",
            "paper" to "ic_cc_qs_paper_mode_on",
            "papermode" to "ic_cc_qs_paper_mode_on",
            "quietmode" to "ic_cc_qs_quiet_on",
            "rotation" to "ic_cc_qs_rotation_lock_on",
            "screenlock" to "ic_cc_qs_screen_lock_off",
            "screenrecord" to "qs_screen_record_icon_off",
            "screenshot" to "ic_cc_qs_screen_shot_off",
            "sync" to "ic_cc_qs_sync_on",
            "vibrate" to "ic_cc_qs_vibrate_on",
            "vowifi1" to "ic_qs_vowifi_sim1_on",
            "vowifi2" to "ic_qs_vowifi_sim2_on",
            "wifi" to "ic_cc_qs_wifi_on",
        )
    }
}
