package io.github.offlineglass.config

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Paint
import android.os.Binder
import android.os.Bundle
import android.provider.Settings
import android.util.AtomicFile
import java.io.File
import kotlin.math.roundToInt

/** Builds the preview from installed resources and user settings in the manager process. */
internal object ControlCenterBlueprint {
    private const val PLUGIN = "miui.systemui.plugin"
    const val TILES = "sysui_qs_tiles"
    const val DEVICE_CONTROL = "smart_device_control"
    const val WORDLESS = "wordless_mode"
    const val REPORT = "control_center_order_report"
    const val CARD_LABEL_REPORT = "control_center_card_label_report"
    const val TILE_ICON_REPORT = "control_center_tile_icon_report"
    const val FUSION_MODE_REPORT = "control_center_fusion_mode_report"
    private const val ORDER_FILE = "control-center-order.txt"
    private const val MEASURED_FILE = "control-center-measured.json"
    val orderUri get() = ConfigContract.URI.buildUpon().appendPath("control-center-order").build()
    val cardLabelUri get() = ConfigContract.URI.buildUpon().appendPath("control-center-card-label").build()

    data class Preview(val snapshot: ControlCenterLayout.Snapshot, val currentTileOrder: Boolean, val stockTiles: List<String>, val fusionEnabled: Boolean)
    data class CardLabel(val title: String, val subtitle: String, val active: Boolean)
    data class TileIcon(
        val label: String,
        val resource: String?,
        val bitmap: Bitmap?,
        val fullSize: Boolean,
        val bitmapSize: Boolean,
        val stackRatio: Float? = null,
    )
    private val cardLabels = java.util.concurrent.ConcurrentHashMap<String, CardLabel>()
    private val fusionHeights = java.util.concurrent.ConcurrentHashMap<Int, Int>()
    private val tileIcons = android.util.LruCache<String, TileIcon>(160)
    fun cardLabel(key: String): CardLabel? = cardLabels[key]
    fun tileIcon(key: String): TileIcon? = tileIcons.get(key)
    fun stackIcon(key: String): TileIcon? = tileIcons.get("stack:$key")
    fun fusionHeight(orientation: Int): Int? = fusionHeights[orientation]?.takeIf { it > 0 }

    private fun fromSystemUi(context: Context): Boolean {
        val owner = runCatching { context.packageManager.getApplicationInfo("com.android.systemui", 0) }.getOrNull()
            ?: return false
        return owner.uid == Binder.getCallingUid() && owner.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM != 0
    }

    fun receiveCardLabel(context: Context, extras: Bundle?): Bundle {
        if (!fromSystemUi(context) || extras == null) return Bundle.EMPTY
        val key = extras.getString("key") ?: return Bundle.EMPTY
        val title = extras.getString("title") ?: return Bundle.EMPTY
        val subtitle = extras.getString("subtitle") ?: return Bundle.EMPTY
        if (key != "card:wifi" && key != "card:cell" || title.isBlank() ||
            title.length > 200 || subtitle.length > 200) return Bundle.EMPTY
        val label = CardLabel(title, subtitle, extras.getBoolean("active"))
        if (cardLabels.put(key, label) != label) context.contentResolver.notifyChange(cardLabelUri, null)
        return Bundle().apply { putBoolean("accepted", true) }
    }

    fun receiveFusionMode(context: Context, extras: Bundle?): Bundle {
        if (!fromSystemUi(context) || extras == null) return Bundle.EMPTY
        val orientation = extras.getInt("orientation")
        val height = extras.getInt("height", -1)
        if (orientation !in 1..2 || height !in 0..8192) return Bundle.EMPTY
        if (fusionHeights.put(orientation, height) != height) context.contentResolver.notifyChange(orderUri, null)
        return Bundle().apply { putBoolean("accepted", true) }
    }

    fun receiveTileIcon(context: Context, extras: Bundle?): Bundle {
        if (!fromSystemUi(context) || extras == null) return Bundle.EMPTY
        val key = extras.getString("key") ?: return Bundle.EMPTY
        val label = extras.getString("label").orEmpty()
        val ratio = extras.getFloat("stackRatio").takeIf { it > 0f && it <= 1f }
        if ((!key.startsWith("tile:") && !(ratio != null && ControlCenterLayout.isNetworkCard(key))) ||
            key.length !in 6..200 || label.length > 200) return Bundle.EMPTY
        val resource = extras.getString("resource")
        val bitmap = extras.getParcelable("bitmap", Bitmap::class.java)
        if ((resource == null) == (bitmap == null) || resource != null && resource.length !in 1..160 ||
            bitmap != null && (bitmap.width != 64 || bitmap.height != 64)) return Bundle.EMPTY
        val icon = TileIcon(label, resource, bitmap, extras.getBoolean("fullSize"), extras.getBoolean("bitmapSize"), ratio)
        val cacheKey = if (ratio == null) key else "stack:$key"
        if (tileIcons.put(cacheKey, icon) != icon) context.contentResolver.notifyChange(cardLabelUri, null)
        return Bundle().apply { putBoolean("accepted", true) }
    }

    fun receiveOrder(context: Context, extras: Bundle?): Bundle {
        if (!fromSystemUi(context) || extras == null) return Bundle.EMPTY
        val order = extras.getString(TILES)
        if (order.isNullOrBlank() || order.length > 12_000 || order.any { it.isISOControl() }) return Bundle.EMPTY
        val text = "${extras.getInt(WORDLESS, 1)}\n$order"
        val file = AtomicFile(File(context.filesDir, ORDER_FILE))
        if (runCatching { file.readFully().decodeToString() }.getOrNull() != text) {
            val output = file.startWrite()
            try {
                output.write(text.toByteArray())
                file.finishWrite(output)
                context.contentResolver.notifyChange(orderUri, null)
            } catch (error: java.io.IOException) {
                file.failWrite(output)
                return Bundle.EMPTY
            }
        }
        return Bundle().apply { putBoolean("accepted", true) }
    }

    fun read(context: Context): Preview? = runCatching {
        val res = context.packageManager.getResourcesForApplication(PLUGIN)
        val display = context.resources.displayMetrics
        fun dimension(key: String): Int {
            val identifier = res.getIdentifier(key, "dimen", PLUGIN)
            require(identifier != 0) { "Missing SystemUI dimension $key" }
            return res.getDimensionPixelSize(identifier)
        }
        val cell = dimension("control_center_universal_1_row_size")
        val span = dimension("control_center_universal_2_rows_size")
        val wide = dimension("control_center_universal_4_rows_size")
        val margin = dimension("control_center_universal_margin")
        val radius = dimension("control_center_universal_corner_radius")
        val pitch = dimension("control_center_universal_1_row_with_margin_size")
        val icon = dimension("qs_tile_item_icon_size")
        val header = (dimension("main_panel_header_height") - dimension("main_panel_static_top_padding") + margin)
            .coerceAtLeast(margin)
        val cached = runCatching { AtomicFile(File(context.filesDir, ORDER_FILE)).readFully().decodeToString() }
            .getOrNull()
        val wordless = runCatching { Settings.Secure.getString(context.contentResolver, WORDLESS) }
            .getOrNull()?.toIntOrNull() ?: cached?.substringBefore('\n')?.toIntOrNull() ?: 1
        val current = runCatching { Settings.Secure.getString(context.contentResolver, TILES) }.getOrNull()
            ?.takeIf { it.isNotBlank() } ?: cached?.substringAfter('\n', "")?.takeIf { it.isNotBlank() }
        val tiles = (current ?: "wifi,cell").split(',').map(String::trim)
            .map { ControlCenterLayout.canonicalControlKey("tile:$it").removePrefix("tile:") }
            .filter { it.isNotEmpty() && it != "edit" }.distinct().take(142)
        val controls = mutableListOf<ControlCenterLayout.Control>()
        fun add(key: String, x: Int, y: Int, w: Int, h: Int, r: Float = radius.toFloat(), round: Boolean = false,
            slider: Boolean = false) {
            controls += ControlCenterLayout.Control(key, x, y, w, h, r, round, slider)
        }
        val width = maxOf(display.widthPixels, wide + margin * 2)
        val start = (width - wide) / 2
        val network = tiles.filter { it in setOf("wifi", "cell") }
        network.forEachIndexed { index, spec -> add("card:$spec", start + index * (wide - span), header, span, cell) }
        var y = header + if (network.isEmpty()) 0 else pitch
        add("media", start, y, span, span)
        add("brightness", start + wide - span, y, cell, span, radius.toFloat(), slider = true)
        add("volume", start + wide - cell, y, cell, span, radius.toFloat(), slider = true)
        y += span + margin * 2
        val fusionHeight = dimension("device_center_empty_item_height")
        add("fusion", start, y, wide, fusionHeight)
        // Keep the full-width template for grid geometry and later reactivation.
        val enabled = runCatching { Settings.Secure.getInt(context.contentResolver, DEVICE_CONTROL, -1) }
            .getOrNull() != 0
        if (enabled) y += fusionHeight + margin * 2
        val grid = tiles.filterNot(network::contains)
        val gridPitch = if (wordless == 1) pitch else pitch + dimension("qs_tile_item_label_height")
        grid.forEachIndexed { index, spec ->
            val x = start + ((wide - cell) * (index % 4) / 3f).roundToInt() + (cell - icon) / 2
            add("tile:$spec", x, y + index / 4 * gridPitch, icon, icon, icon / 2f, round = true)
        }
        y += (grid.size + 3) / 4 * gridPitch
        val editLabel = res.getString(res.getIdentifier("qs_customize_entry_button_text", "string", PLUGIN))
        val editPaint = Paint().apply { textSize = dimension("qs_customize_entry_button_text_size").toFloat() }
        val editWidth = kotlin.math.ceil(editPaint.measureText(editLabel)).toInt() +
            dimension("qs_customize_button_padding_horizontal") * 2
        val font = editPaint.fontMetricsInt
        val editHeight = font.bottom - font.top + dimension("qs_customize_button_padding_vertical") * 2
        y += dimension("qs_customize_button_margin_top")
        add("edit", (width - editWidth) / 2, y, editWidth, editHeight, editHeight / 2f)
        val height = maxOf(display.heightPixels, y + editHeight + margin * 2)
        val planned = ControlCenterLayout.Snapshot(width, height, controls)
        val measured = runCatching {
            ControlCenterLayout.decode(AtomicFile(File(context.filesDir, MEASURED_FILE)).readFully().decodeToString())
        }.getOrNull()
        val stock = res.getIdentifier("quick_settings_tiles_stock", "string", PLUGIN)
            .takeIf { it != 0 }?.let(res::getString).orEmpty()
            .split(',').map(String::trim).filter(ControlCenterArrangement::stockSpec).distinct()
        val compatible = measured?.takeIf { snapshot ->
            snapshot.controls.any { it.key == "fusion" } == enabled
        }
        val live = compatible?.let { reconcile(planned, it) } ?: planned
        val board = if (live.controls.none { it.key == "fusion" })
            live.copy(controls = live.controls + controls.single { it.key == "fusion" }) else live
        Preview(board, current != null, stock, enabled)
    }.getOrNull()

    private fun reconcile(planned: ControlCenterLayout.Snapshot, measured: ControlCenterLayout.Snapshot): ControlCenterLayout.Snapshot {
        if (planned.width != measured.width) return planned
        val tiles = planned.controls.filter { it.key.startsWith("tile:") }
        val slots = measured.controls.filter { it.key.startsWith("tile:") }
        val plannedCards = planned.controls.filter { it.key.startsWith("card:") }
        val measuredCards = measured.controls.filter { it.key.startsWith("card:") }
        if (tiles.size != slots.size || plannedCards.size != measuredCards.size) return planned
        var tileIndex = 0
        var cardIndex = 0
        return measured.copy(controls = measured.controls.filterNot { it.key.startsWith("fusion/") }.map { control ->
            when {
                control.key.startsWith("tile:") -> control.copy(key = tiles[tileIndex++].key)
                control.key.startsWith("card:") -> control.copy(key = plannedCards[cardIndex++].key)
                else -> control
            }
        })
    }
}
