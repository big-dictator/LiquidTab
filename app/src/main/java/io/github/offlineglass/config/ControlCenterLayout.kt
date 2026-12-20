package io.github.offlineglass.config

import android.content.ComponentName
import org.json.JSONArray

internal object ControlCenterLayout {
    const val EXPANDED_CARD_RADIUS_GROUP = "radius:4x2"

    fun canonicalControlKey(key: String): String {
        if (!key.startsWith("tile:") && !key.startsWith("card:")) return key
        val spec = key.substringAfter(':')
        if (!spec.startsWith("custom(") || !spec.endsWith(')')) return key
        val component = ComponentName.unflattenFromString(spec.substring(7, spec.length - 1)) ?: return key
        val short = component.flattenToShortString()
        // The native PluginTileMigration maps these service tiles to built-in tile specs.
        val resolved = when (short) {
            "com.miui.screenrecorder/.service.QuickService" -> "screenrecordertile"
            "com.milink.service/com.milink.ui.service.MiLinkTileService" -> "milinkcast"
            "com.miui.mishare.connectivity/.tile.MiShareTileService" -> "misharetile"
            else -> "custom($short)"
        }
        return key.substringBefore(':') + ":" + resolved
    }

    fun usesSliderCurve(key: String): Boolean =
        key == "brightness" || key == "volume" || key == "media" || key.startsWith(ControlCenterStack.PREFIX) ||
            usesSliderCardCurve(key)

    fun usesSliderCardCurve(key: String): Boolean =
        key == "fusion" || isNetworkCard(key) || ControlCenterStack.isDetailCornerGroup(key)

    fun isNetworkCard(key: String) = key == "card:wifi" || key == "card:cell"

    // Use the native grid spans, which stay stable when spacing, alignment or
    // display density changes. The Edit button sits outside the grid.
    fun radiusGroup(key: String): String = when {
        key.startsWith("tile:") -> "radius:1x1"
        key == "brightness" || key == "volume" -> "radius:1x2"
        key.startsWith("card:") -> "radius:2x1"
        key == "media" -> "radius:2x2"
        key.startsWith(ControlCenterStack.PREFIX) -> "radius:2x2"
        key == "fusion" -> "radius:4x1"
        else -> key
    }

    fun cornerOverride(overrides: Map<String, Float>, key: String, wideTile: Boolean = false,
        compactFusion: Boolean = false, wideMedia: Boolean = false, expandedFusion: Boolean = false): Float? {
        val group = when {
            wideMedia || expandedFusion -> EXPANDED_CARD_RADIUS_GROUP
            wideTile || compactFusion -> "radius:2x1"
            else -> radiusGroup(key)
        }
        return overrides[group] ?: when (group) {
            "radius:2x1" -> overrides["card:wifi"] ?: overrides["card:cell"]
            "radius:2x2" -> overrides["media"]
            EXPANDED_CARD_RADIUS_GROUP -> null
            else -> overrides[key]
        }
    }

    data class FusionSize(val columns: Int, val fullWidth: Int, val fullHeight: Int, val fullRadius: Float)
    data class NetworkCardSize(val width: Int, val height: Int, val radius: Float)

    fun <T> fusionDevices(devices: List<T>, columns: Int, nearby: (T) -> Boolean): List<T> {
        val limit = columns - 1 // The native producer appends the More shortcut.
        if (devices.size <= limit) return devices
        val (preferred, others) = devices.partition(nearby)
        return (preferred + others).take(limit)
    }

    fun fusionCenters(width: Int, height: Int, radius: Float, halfDiameters: List<Float>): List<Float> {
        if (halfDiameters.size == 1) return listOf(width * .5f)
        if (halfDiameters.isEmpty()) return emptyList()
        val inset = maxOf(radius.coerceIn(0f, minOf(width, height) * .5f), halfDiameters.max())
            .coerceAtMost(width * .5f)
        val step = (width - 2f * inset) / (halfDiameters.size - 1)
        return List(halfDiameters.size) { inset + step * it }
    }

    data class Control(val key: String, val x: Int, val y: Int, val width: Int, val height: Int,
        val radius: Float, val circular: Boolean, val slider: Boolean, val fusionSize: FusionSize? = null,
        val mediaCompactWidth: Int? = null, val fusionSingleRowHeight: Int? = null,
        val fusionSingleRowLocked: Boolean = false, val networkCardSize: NetworkCardSize? = null) {
        val wideTile get() = key.startsWith("tile:") && !circular
        val compactNetwork get() = circular && isNetworkCard(key)
        val wideMedia get() = mediaCompactWidth != null
        val expandedFusion get() = fusionSingleRowHeight != null
        val fixedFusionColumns get() = fusionSize?.columns ?: 4.takeIf { fusionSingleRowLocked }
        val cornerGroup get() = when {
            compactNetwork -> "radius:1x1"
            wideMedia || expandedFusion -> EXPANDED_CARD_RADIUS_GROUP
            wideTile || fusionSize != null -> "radius:2x1"
            else -> radiusGroup(key)
        }
        fun cornerOverride(overrides: Map<String, Float>) =
            if (compactNetwork) overrides[cornerGroup]
            else ControlCenterLayout.cornerOverride(overrides, key, wideTile, fusionSize != null, wideMedia, expandedFusion)
        val limit get() = minOf(width, height) / 2f
        val nativeRadius get() = radius.coerceIn(0f, limit)
        val maxPercent get() = maxPercent(limit)
        fun maxPercent(radiusLimit: Float) = if (nativeRadius > 0f) radiusLimit * 100f / nativeRadius else 100f
        fun radiusAt(percent: Float, radiusLimit: Float = limit) = (nativeRadius * percent / 100f).coerceIn(0f, radiusLimit)
    }

    data class Snapshot(val width: Int, val height: Int, val controls: List<Control>) {
        fun encode() = JSONArray().put(width).put(height).put(JSONArray().apply {
            controls.forEach {
                put(JSONArray().put(it.key).put(it.x).put(it.y).put(it.width).put(it.height)
                    .put(it.radius.toDouble()).put(it.circular).put(it.slider).apply {
                        it.fusionSize?.let { size -> put(JSONArray().put(size.columns).put(size.fullWidth)
                            .put(size.fullHeight).put(size.fullRadius.toDouble())) }
                        it.mediaCompactWidth?.let { width -> put(9, width) }
                        if (it.fusionSingleRowLocked) put(10, true)
                        it.networkCardSize?.let { size ->
                            put(11, JSONArray().put(size.width).put(size.height).put(size.radius.toDouble()))
                        }
                    })
            }
        }).toString()
    }

    fun decode(raw: String?): Snapshot? = runCatching {
        if (raw.isNullOrEmpty() || raw.length > 48_000) return null
        val array = JSONArray(raw)
        val width = array.getInt(0)
        val height = array.getInt(1)
        val entries = array.getJSONArray(2)
        require(width in 1..16_384 && height in 1..16_384 && entries.length() in 1..160)
        val controls = List(entries.length()) { index ->
            val row = entries.getJSONArray(index)
            Control(row.getString(0), row.getInt(1), row.getInt(2), row.getInt(3), row.getInt(4),
                row.getDouble(5).toFloat(), row.getBoolean(6), row.getBoolean(7), row.optJSONArray(8)?.let {
                    FusionSize(it.getInt(0), it.getInt(1), it.getInt(2), it.getDouble(3).toFloat())
                }, if (row.isNull(9)) null else row.getInt(9), fusionSingleRowLocked = row.optBoolean(10),
                networkCardSize = row.optJSONArray(11)?.let {
                    NetworkCardSize(it.getInt(0), it.getInt(1), it.getDouble(2).toFloat())
                }).also {
                require(validKey(it.key) && it.width in 1..width && it.height in 1..height &&
                    it.x in -width..width && it.y in -height..height && it.radius.isFinite() && it.radius >= 0f)
                it.fusionSize?.let { size ->
                    require(it.key == "fusion" && !it.circular && !it.slider && size.columns in 2..3 &&
                        size.fullWidth in (it.width + 1)..width && size.fullHeight in 1..height &&
                        size.fullRadius.isFinite() && size.fullRadius >= 0f)
                }
                it.mediaCompactWidth?.let { compactWidth ->
                    require(it.key == "media" && !it.circular && !it.slider && compactWidth in 1 until it.width)
                }
                require(!it.fusionSingleRowLocked || it.key == "fusion" && it.fusionSize == null && !it.circular && !it.slider)
                it.networkCardSize?.let { size ->
                    require(it.compactNetwork && !it.slider && size.width in (it.width + 1)..width &&
                        size.height in 1..height && size.radius.isFinite() && size.radius >= 0f)
                }
            }
        }
        require(controls.distinctBy(Control::key).size == controls.size)
        Snapshot(width, height, controls)
    }.getOrNull()

    private fun validKey(key: String) = key.length in 1..200 && key.none { it == ';' || it == '=' || it.isISOControl() }

    fun overrides(raw: String) = raw.splitToSequence(';').take(160).mapNotNull {
        val key = canonicalControlKey(it.substringBefore('='))
        val value = it.substringAfter('=', "").toFloatOrNull()
        if (validKey(key) && value != null && value.isFinite() && value in 0f..100_000f) key to value else null
    }.toMap()

    fun withOverride(raw: String, key: String, percent: Float): String {
        require(validKey(key) && percent.isFinite() && percent in 0f..100_000f)
        return (overrides(raw) - key + (key to percent)).entries.toList().takeLast(160)
            .joinToString(";") { "${it.key}=${it.value}" }
    }

    fun verify(): Int {
        val card = Control("media", 21, 80, 140, 60, 20f, false, false)
        val circle = Control("tile:bt", 181, 80, 40, 40, 20f, true, false)
        val snapshot = Snapshot(240, 420, listOf(card, circle))
        check(decode(snapshot.encode()) == snapshot)
        check(decode(snapshot.copy(controls = listOf(card, card)).encode()) == null)
        check(card.maxPercent == 150f && circle.maxPercent == 100f)
        check(card.radiusAt(0f) == 0f && card.radiusAt(100f) == 20f && card.radiusAt(200f) == 30f)
        val overrides = withOverride(withOverride("", card.key, 150f), circle.key, 40f)
        val restored = GlassConfig.fromBundle(GlassConfig(systemUiControlRadii = overrides).toBundle("com.android.systemui"))
        check(overrides(restored.systemUiControlRadii) == mapOf(card.key to 150f, circle.key to 40f))
        check(overrides(withOverride(overrides, card.key, 100f)) == mapOf(card.key to 100f, circle.key to 40f))
        val first = Control("tile:bt", 106, 1487, 211, 211, 105.5f, true, false)
        val other = first.copy(key = "tile:mute", x = 371)
        val slider = Control("brightness", 632, 676, 222, 488, 74.5f, false, true)
        val wide = Control("fusion", 101, 1208, 1018, 235, 74.5f, false, false)
        val original = ControlCenterArrangement(Snapshot(1220, 2696, listOf(first, other, slider, wide)))
        val packed = checkNotNull(original.compact())
        val rowTile = packed.visible.single { it.key == first.key }
        val neighbor = packed.visible.single { it.key == other.key }
        val swapped = checkNotNull(packed.move(first.key, neighbor.x, neighbor.y + 12))
        check(swapped.visible.single { it.key == first.key }.x == neighbor.x)
        check(swapped.visible.single { it.key == other.key }.x == rowTile.x)
        check(swapped.visible.single { it.key == first.key }.y == neighbor.y)
        val movedWide = checkNotNull(packed.move(wide.key, 101, packed.top))
        check(movedWide.visible.single { it.key == wide.key }.y == packed.top)
        check(movedWide.visible.filterNot { it.key == wide.key }.all { it.y >= packed.top + wide.height })
        check(decode(movedWide.board.encode()) == movedWide.board && ControlCenterArrangement.decode(movedWide.encode()) == movedWide)
        val removed = swapped.remove(other.key)
        check(removed.visible.none { it.key == other.key } && removed.add(other).visible.any { it.key == other.key })
        val stock = removed.addStock("flashlight")
        check(stock.stock == setOf("flashlight") && stock.visible.any { it.key == "tile:flashlight" })
        check(ControlCenterArrangement.decode(stock.encode()) == stock)
        val overlap = original.copy(board = original.board.copy(controls = listOf(first, other.copy(x = first.x), slider, wide)))
        check(ControlCenterArrangement.decode(overlap.encode()) == null)
        val savedLayout = GlassConfig.fromBundle(GlassConfig(systemUiControlArrangement = stock.encode())
            .toBundle("com.android.systemui"))
        check(ControlCenterArrangement.decode(savedLayout.systemUiControlArrangement) == stock)
        check(canonicalControlKey("tile:custom(com.miui.mishare.connectivity/.tile.MiShareTileService)") == "tile:misharetile")
        check(canonicalControlKey("tile:custom(com.miui.screenrecorder/com.miui.screenrecorder.service.QuickService)") == "tile:screenrecordertile")
        check(canonicalControlKey("tile:custom(com.milink.service/com.milink.ui.service.MiLinkTileService)") == "tile:milinkcast")
        val upperTile = first.copy(y = 675, x = 902)
        val lowerTile = upperTile.copy(key = other.key, y = 941)
        val media = Control("media", 101, 675, 488, 488, 74.5f, false, false)
        val brightness = slider.copy(y = upperTile.y)
        val volume = slider.copy(key = "volume", y = 1206)
        val edit = Control("edit", 527, 1737, 167, 91, 32f, false, false)
        val alignedBoard = ControlCenterArrangement(
            Snapshot(1220, 2696, listOf(upperTile, lowerTile, media, brightness, volume, wide.copy(y = 410), edit)),
        )
        val aligned = alignedBoard.alignedControls().associateBy { it.key }
        check(listOf(media, brightness).all {
            val height = lowerTile.y + lowerTile.height - upperTile.y
            aligned[it.key] == it.copy(height = height)
        })
        check(aligned[volume.key] == volume.copy(height = 476))
        check(aligned[upperTile.key] == upperTile && aligned[lowerTile.key] == lowerTile && aligned[edit.key] == edit)
        check(alignedBoard.visible.containsAll(listOf(media, brightness, volume)))
        check(radiusGroup(first.key) == "radius:1x1" && radiusGroup(other.key) == radiusGroup(first.key))
        check(radiusGroup(brightness.key) == "radius:1x2" && radiusGroup(volume.key) == radiusGroup(brightness.key))
        check(radiusGroup("card:wifi") == "radius:2x1" && radiusGroup("card:cell") == radiusGroup("card:wifi"))
        check(radiusGroup(media.key) == "radius:2x2" && radiusGroup(wide.key) == "radius:4x1" && radiusGroup(edit.key) == "edit")
        val legacy = withOverride(withOverride("", first.key, 40f), other.key, 70f)
        check(cornerOverride(overrides(legacy), first.key) == 40f && cornerOverride(overrides(legacy), other.key) == 70f)
        val grouped = withOverride(withOverride(withOverride(legacy, radiusGroup(first.key), 55f),
            radiusGroup(brightness.key), 132f), radiusGroup("card:wifi"), 124f)
        val groupedConfig = GlassConfig.fromBundle(GlassConfig(systemUiControlRadii = grouped).toBundle("com.android.systemui"))
        val groupedValues = overrides(groupedConfig.systemUiControlRadii)
        check(listOf(first.key, other.key, "tile:new").all { cornerOverride(groupedValues, it) == 55f })
        check(listOf(brightness.key, volume.key).all { cornerOverride(groupedValues, it) == 132f })
        check(listOf("card:wifi", "card:cell").all { cornerOverride(groupedValues, it) == 124f })
        check(listOf(media.key, wide.key, edit.key).all { cornerOverride(groupedValues, it) == null })
        val resized = checkNotNull(packed.resizeTile(first.key, true))
        check(resized.visible.single { it.key == first.key }.let { !it.circular && it.width == 487 && it.height == 222 })
        check(ControlCenterArrangement.decode(resized.encode()) == resized)
        check(checkNotNull(resized.resizeTile(first.key, false)).visible.single { it.key == first.key }.circular)
        check(cornerOverride(groupedValues, first.key, wideTile = true) == 124f)
        val expanded = resized.visible.single { it.key == first.key }
        val nativeCard = expanded.copy(key = "card:wifi")
        check(expanded.cornerGroup == nativeCard.cornerGroup && expanded.maxPercent == nativeCard.maxPercent)
        check(expanded.cornerOverride(groupedValues) == nativeCard.cornerOverride(groupedValues))
        check(original.touchesGridEdge(first, fromLeft = true) && !original.touchesGridEdge(first, fromLeft = false))
        check(!original.touchesGridEdge(other, fromLeft = true) && !original.touchesGridEdge(other, fromLeft = false))
        val leftGrip = checkNotNull(original.resizeFromHandle(first.key, 2, fromLeft = true))
        check(leftGrip == original.resizeFromHandle(first.key, 2, fromLeft = false))
        val rightEdge = original.copy(board = original.board.copy(controls = original.board.controls.map {
            if (it.key == first.key) it.copy(x = 902) else it
        }))
        val rightGrip = checkNotNull(rightEdge.resizeFromHandle(first.key, 2, fromLeft = false))
        check(rightGrip == rightEdge.resizeFromHandle(first.key, 2, fromLeft = true))
        val left = checkNotNull(original.resizeTile(other.key, true, fromLeft = true))
        val right = checkNotNull(original.resizeTile(other.key, true))
        val leftCard = left.visible.single { it.key == other.key }
        val rightCard = right.visible.single { it.key == other.key }
        check(leftCard.x == 101 && rightCard.x == 366 && leftCard.y == rightCard.y)
        check(ControlCenterArrangement.decode(left.encode())?.visible?.single { it.key == other.key } == leftCard)
        val folded = checkNotNull(left.resizeTile(other.key, false, fromLeft = true))
        check(folded.visible.single { it.key == other.key }.x == 371)
        val fusionBoard = original.copy(board = original.board.copy(controls = original.board.controls +
            nativeCard.copy(x = 632, y = 675)))
        val compact = checkNotNull(fusionBoard.resizeFusion(3, fromLeft = true))
        val three = compact.visible.single { it.key == "fusion" }
        check(three.width == 753 && three.x + three.width == wide.x + wide.width)
        val twoBoard = checkNotNull(compact.resizeFusion(2, fromLeft = false))
        val two = twoBoard.visible.single { it.key == "fusion" }
        check(two.width == nativeCard.width && two.height == nativeCard.height && two.x == three.x)
        check(listOf(three, two).all { it.cornerGroup == nativeCard.cornerGroup &&
            it.radiusAt(it.cornerOverride(groupedValues) ?: 100f) == nativeCard.radiusAt(124f) })
        check(ControlCenterArrangement.decode(twoBoard.encode()) == twoBoard)
        check(compact.resizeFusion(4, fromLeft = false) == null)
        val full = checkNotNull(twoBoard.resizeFusion(4, fromLeft = true)).visible.single { it.key == "fusion" }
        check(full.x == wide.x && full.width == wide.width && full.height == wide.height && full.radius == wide.radius &&
            full.cornerGroup == wide.cornerGroup)
        val devices = listOf("mijia", "nearby:first", "nearby:second", "health")
        check(fusionDevices(devices, 3) { it.startsWith("nearby:") } == listOf("nearby:first", "nearby:second"))
        check(fusionDevices(devices, 2) { it.startsWith("nearby:") } == listOf("nearby:first"))
        check(fusionDevices(listOf("mijia", "health"), 2) { false } == listOf("mijia"))
        check(fusionCenters(1018, 235, 117.5f, listOf(87f, 87f, 87f)) == listOf(117.5f, 509f, 900.5f))
        check(fusionCenters(487, 222, 50f, listOf(87f, 87f)) == listOf(87f, 400f))
        val mediaMetrics = ControlCenterMediaCardMetrics(46, 130, 93)
        val mediaLimit = mediaMetrics.maxRadius(media.width.toFloat(), aligned.getValue(media.key).height.toFloat())
        check(mediaLimit == 111f && media.radiusAt(200f, mediaLimit) == mediaLimit)
        check(media.maxPercent(mediaLimit) < media.maxPercent && media.radiusAt(100f, mediaLimit) == media.nativeRadius)
        check(mediaMetrics.coverRadius(0f) == 0f && mediaMetrics.coverRadius(mediaLimit) == 65f)
        check(mediaMetrics.coverInset + mediaMetrics.coverRadius(80f) == 80f)
        check(mediaMetrics.deviceCenterInset(0f) == 46.5f && mediaMetrics.deviceCenterInset(80f) == 80f)
        check(mediaMetrics.maxRadius(130f, 126f) == 63f)
        val expandedMedia = checkNotNull(alignedBoard.resizeMedia(wide = true, fromLeft = false))
        val wideMedia = expandedMedia.visible.single { it.key == "media" }
        check(wideMedia.width == wide.width && wideMedia.height == media.height && wideMedia.cornerGroup == "radius:4x2")
        check(expandedMedia.alignedControls().single { it.key == "media" }.height < wideMedia.height)
        check(ControlCenterArrangement.decode(expandedMedia.encode()) == expandedMedia)
        check(wideMedia.cornerOverride(mapOf("radius:2x2" to 140f, "radius:4x2" to 110f)) == 110f)
        check(checkNotNull(expandedMedia.resizeMedia(wide = false, fromLeft = true)).visible.single { it.key == "media" }
            .let { it.x > wideMedia.x && it.width == media.width && it.cornerGroup == "radius:2x2" })
        val wideLimit = mediaMetrics.maxRadius(1018f, 476f, wide = true)
        check(wideLimit == 92.5f && wideLimit < mediaLimit && mediaMetrics.deviceCenterInset(wideLimit) - 46.5f == 46f)
        check(mediaMetrics.wideLayout(1018, 476)?.let { it.cover == 384 && it.start > it.inset + it.cover &&
            it.controlsTop + it.controlsHeight <= it.progressTop && it.progressTop + it.progressHeight == 476 - it.inset } == true)
        val expandedMetrics = ControlCenterExpandedCardMetrics(218, 9, 174, 74.5f)
        val twoRows = checkNotNull(expandedMedia.previewFusionTwoRows(expandedMetrics.fusionHeight))
        val expandedFusion = twoRows.visible.single { it.key == "fusion" }
        check(expandedFusion.height == 454 && !wide.expandedFusion && expandedFusion.cornerGroup == wideMedia.cornerGroup)
        check(expandedFusion.cornerOverride(mapOf(EXPANDED_CARD_RADIUS_GROUP to 110f, "radius:4x1" to 85f)) == 110f)
        val sharedLimit = expandedMetrics.maxRadius(1018f, expandedFusion.height.toFloat())
        check(sharedLimit == 118f && sharedLimit == expandedMetrics.maxRadius(1018f, 476f))
        val center = expandedMetrics.fusionButtonCenter
        check(center == sharedLimit && center - expandedMetrics.buttonSize * .5f == 31f &&
            expandedFusion.height - 2 * center == expandedMetrics.rowHeight.toFloat())
        check(mediaMetrics.deviceCenterInset(sharedLimit) == sharedLimit &&
            mediaMetrics.coverInset + mediaMetrics.coverRadius(sharedLimit, 384) == sharedLimit)
        check(twoRows.withoutFusionTwoRows().board.controls == expandedMedia.board.controls)
        val movedFusion = checkNotNull(twoRows.move("fusion", expandedFusion.x, twoRows.top))
        val storedMove = checkNotNull(ControlCenterArrangement.decode(movedFusion.withoutFusionTwoRows().encode()))
        check(storedMove.previewFusionTwoRows(expandedMetrics.fusionHeight)?.visible == movedFusion.visible)
        val narrowed = checkNotNull(twoRows.resizeFusion(3, fromLeft = false))
        check(narrowed.visible.single { it.key == "fusion" }.let {
            !it.expandedFusion && it.fusionSize?.fullHeight == wide.height
        })
        val locked = checkNotNull(twoRows.lockFusionSingleRow(true))
        val restoredLock = checkNotNull(ControlCenterArrangement.decode(locked.encode()))
        check(restoredLock.visible.single { it.key == "fusion" }.let {
            it.fusionSingleRowLocked && it.fixedFusionColumns == 4 && it.cornerGroup == "radius:4x1"
        })
        check(restoredLock.previewFusionTwoRows(expandedMetrics.fusionHeight)?.visible == restoredLock.visible)
        val unlocked = checkNotNull(restoredLock.lockFusionSingleRow(false))
        check(unlocked.previewFusionTwoRows(expandedMetrics.fusionHeight)?.visible == twoRows.visible)
        check(checkNotNull(restoredLock.resizeFusion(3, fromLeft = false)).visible.single { it.key == "fusion" }.let {
            !it.fusionSingleRowLocked && it.fixedFusionColumns == 3
        })
        val spacingBoard = ControlCenterArrangement(Snapshot(1220, 2696, listOf(
            Control("card:wifi", 101, 410, 488, 222, 74.5f, false, false),
            media, brightness, wide, first, other.copy(y = first.y + 266),
        )))
        val spaced = checkNotNull(spacingBoard.previewFusionTwoRows(452))
        val stockDisplay = spaced.displayLayout(alignTallControls = false)
        val stockFrames = stockDisplay.controls.associateBy { it.key }
        val stockFusion = stockFrames.getValue("fusion")
        check(stockFusion.height == 452 && stockFrames.getValue(first.key).y - (stockFusion.y + stockFusion.height) == 45)
        val editedDisplay = spaced.displayLayout()
        val editedFrames = editedDisplay.controls.associateBy { it.key }
        val gapAbove = stockFusion.y - editedFrames.getValue(media.key).let { it.y + it.height }
        check(editedFrames.getValue(first.key).y - (stockFusion.y + stockFusion.height) == gapAbove)
        val editedFirst = editedFrames.getValue(first.key)
        check(editedDisplay.gridY(editedFirst.y) == spaced.visible.single { it.key == first.key }.y &&
            editedFrames.getValue(other.key).y - editedFirst.y == 266)
        check(spacingBoard.displayLayout(alignTallControls = false).controls == spacingBoard.visible)
        val wifi = spacingBoard.visible.first { it.key == "card:wifi" }
        val networkLayout = spacingBoard.copy(board = spacingBoard.board.copy(controls =
            spacingBoard.board.controls + wifi.copy(key = "card:cell", x = 632)))
        val compactWifi = checkNotNull(networkLayout.resizeFromHandle("card:wifi", 1, fromLeft = false))
        val compactBoth = checkNotNull(compactWifi.resizeFromHandle("card:cell", 1, fromLeft = true))
        val networkSettings = mapOf("radius:1x1" to 40f, "radius:2x1" to 120f)
        check(compactBoth.visible.filter { isNetworkCard(it.key) }.all {
            it.compactNetwork && it.width == first.width && it.height == first.height &&
                it.cornerOverride(networkSettings) == 40f
        })
        check(ControlCenterArrangement.decode(compactBoth.encode()) == compactBoth)
        verifyStackAfterTileSync(compactBoth)
        val restoredWifi = checkNotNull(compactBoth.resizeFromHandle("card:wifi", 2, fromLeft = false))
        val restoredBoth = checkNotNull(restoredWifi.resizeFromHandle("card:cell", 2, fromLeft = true))
        check(restoredBoth.visible.filter { isNetworkCard(it.key) }.all {
            !it.compactNetwork && it.width == wifi.width && it.height == wifi.height &&
                it.cornerOverride(networkSettings) == 120f
        })
        val fusionMetrics = ControlCenterExpandedCardMetrics(174, 52, 174, 74.5f)
        val differentDiameters = listOf(174f, 174f, 174f, 156f)
        val centers = fusionMetrics.buttonCenters(1018, differentDiameters)
        check(centers.first() - 87f == 52f && 1018 - centers.last() - 78f == 52f)
        check(fusionMetrics.buttonCenters(1018, listOf(156f), singleAtEnd = true).single() == 888f)
        check(ControlCenterStack.detailInsets(true, 239, 174, 43, 37) ==
            ControlCenterStack.Companion.DetailInsets(32, 243, 43, 0))
        check(ControlCenterStack.detailInsets(false, 515, 174, 43, 37).labelBottom == 65)
        check(ControlCenterStack.detailRadius(515, 515, 75f, 158f, 112f) == 112f)
        val originalRows = packed.spreadRows(1)
        val movedRows = movedWide.spreadRows(1)
        check(movedRows.getValue("fusion") == 1 && originalRows.getValue("fusion") > 1)
        check(movedRows.getValue(first.key) == movedRows.getValue(other.key))
        check(movedRows.all { (key, row) -> movedWide.spreadRows(0).getValue(key) == row - 1 })
        var staging = packed
        repeat(6) { staging = staging.add(first.copy(key = "tile:stack_test_$it")) }
        check(listOf("media", "brightness", "volume", "edit").none(ControlCenterStack::accepts))
        val deviceStack = checkNotNull(staging.stackWith(first.key, "fusion"))
        val devicesKey = deviceStack.stacks.single().key
        check(deviceStack.stackedKeys == setOf("fusion", first.key))
        check(ControlCenterArrangement.decode(deviceStack.encode()) == deviceStack)
        for (source in listOf(staging, deviceStack)) {
            val off = checkNotNull(source.withoutDeviceCenter())
            check(off.visible.none { it.key == "fusion" } && "fusion" !in off.stackedKeys)
            check(off.visible.any { it.key == first.key })
            check(off.withoutDeviceCenter() == off)
            val restored = checkNotNull(off.forStorage())
            check(restored.visible.any { it.key == "fusion" })
            check(ControlCenterArrangement.decode(restored.encode()) == restored)
        }
        val twoGroups = checkNotNull(deviceStack.stackWith(other.key, "tile:stack_test_0"))
        val targetKey = twoGroups.stacks.single { it.key != devicesKey }.key
        val combined = checkNotNull(twoGroups.stackWith(devicesKey, targetKey))
        check(combined.stacks.single().members.size == 4 && combined.stackedKeys == twoGroups.stackedKeys)
        check(ControlCenterArrangement.decode(combined.encode()) == combined)
        val transferred = checkNotNull(twoGroups.stackWith("fusion", targetKey))
        check(transferred.stack(devicesKey) == null && transferred.visible.any { it.key == first.key })
        check(transferred.stack(targetKey)?.members?.last()?.key == "fusion")
        check(ControlCenterArrangement.decode(transferred.encode()) == transferred)
        var stacked = checkNotNull(staging.stackWith(other.key, first.key))
        val stackKey = stacked.stacks.single().key
        check(stacked.stacks.single().members.map { it.key } == listOf(first.key, other.key))
        check(stacked.visible.none { it.key == first.key || it.key == other.key })
        repeat(5) { stacked = checkNotNull(stacked.stackWith("tile:stack_test_$it", stackKey)) }
        check(stacked.stacks.single().members.size == 7 && stacked.stackWith("tile:stack_test_5", stackKey) == null)
        val fullStack = stacked.stacks.single()
        val stackBounds = stacked.visible.single { it.key == stackKey }
        check(stacked.dropStackMember(stackKey, fullStack.members[3].key, 901, stackBounds.y) == null)
        val extracted = checkNotNull(stacked.dropStackMember(stackKey, other.key, 901, stackBounds.y))
        check(extracted.stack(stackKey)?.members == fullStack.members.filterNot { it.key == other.key })
        check(extracted.visible.single { it.key == stackKey } == stackBounds && extracted.visible.any { it.key == other.key })
        check(ControlCenterArrangement.decode(extracted.encode()) == extracted)
        val pair = checkNotNull(staging.stackWith(other.key, first.key))
        val pairBounds = pair.visible.single { it.key == stackKey }
        val dissolved = checkNotNull(pair.dropStackMember(stackKey, other.key, 901, pairBounds.y))
        val survivor = dissolved.visible.single { it.key == first.key }
        check(dissolved.stacks.isEmpty() && survivor.y == pairBounds.y && survivor.x in pairBounds.x until pairBounds.x + pairBounds.width)
        check(dissolved.visible.map { it.key }.toSet() == staging.visible.map { it.key }.toSet() &&
            ControlCenterArrangement.decode(dissolved.encode()) == dissolved)
        val arranged = fullStack.copy(members = fullStack.members.mapIndexed { i, member -> member.copy(wide = i == 1 || i == 2) })
        stacked = stacked.updateStack(arranged)
        check(ControlCenterArrangement.decode(stacked.encode()) == stacked)
        check(arranged.secondaryCells().take(4) == listOf(
            ControlCenterStack.Cell(0, 0, 2, 2), ControlCenterStack.Cell(0, 2, 4, 1),
            ControlCenterStack.Cell(0, 3, 4, 1), ControlCenterStack.Cell(0, 4, 2, 2)))
        check(ControlCenterStack.primaryCells[2] == ControlCenterStack.Cell(0, 2, 2, 2) &&
            ControlCenterStack.primaryCells[6] == ControlCenterStack.Cell(3, 3, 1, 1))
        check(ControlCenterArrangement.decode(stacked.updateStack(fullStack.copy(members =
            fullStack.members + fullStack.members.first())).encode()) == null)
        check(ControlCenterArrangement.decode(stacked.updateStack(fullStack.copy(members =
            fullStack.members.dropLast(1) + fullStack.members.first())).encode()) == null)
        val released = stacked.withoutStacks(setOf(stackKey))
        check(released.stacks.isEmpty() && released.visible.map { it.key }.toSet() == staging.visible.map { it.key }.toSet())
        check(ControlCenterArrangement.decode(released.encode()) == released)
        check(stacked.removeStackMember(stackKey, first.key).visible.any { it.key == first.key })
        check(stacked.visible.single { it.key == stackKey }.cornerGroup == "radius:2x2")
        return 120
    }

    private fun verifyStackAfterTileSync(compact: ControlCenterArrangement) {
        val pair = checkNotNull(compact.stackWith("card:wifi", "tile:bt"))
        val target = pair.stacks.single().key
        val three = checkNotNull(pair.stackWith("card:cell", target))
        check(three.board.controls.first { it.circular }.compactNetwork)
        val additions = listOf("tile:airplane", "tile:gps", "tile:flashlight", "tile:hotspot")
        var synced = three.includeNativeTiles(additions)
        check(ControlCenterArrangement.decode(synced.encode()) == synced)
        val restore = three.board.controls.filter { it.compactNetwork }
        for (key in additions.reversed()) {
            val live = checkNotNull(synced.previewFusionTwoRows(452))
            val merged = checkNotNull(live.stackWith(key, target)).withoutFusionTwoRows()
            synced = checkNotNull(ControlCenterArrangement.decode(merged.encode()))
            check(synced == merged && synced.stack(target)?.members?.last()?.key == key &&
                synced.board.controls.filter { it.compactNetwork } == restore)
        }
        check(synced.stack(target)?.members?.size == 7 && synced.stackWith("tile:mute", target) == null)
        val onlyNetwork = compact.copy(board = compact.board.copy(controls =
            compact.board.controls.filterNot { it.key.startsWith("tile:") }))
        val stock = onlyNetwork.addStock("airplane")
        check("airplane" in stock.stock && ControlCenterArrangement.decode(stock.encode()) == stock)
    }

}

