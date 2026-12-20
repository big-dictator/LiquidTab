package io.github.offlineglass.config

import org.json.JSONArray
import kotlin.math.ceil
import kotlin.math.roundToInt

/** Keeps native control sizes and stores positions independently of radius preferences. */
internal data class ControlCenterArrangement(
    val board: ControlCenterLayout.Snapshot,
    val hidden: Set<String> = emptySet(),
    val top: Int = board.controls.filterNot { it.key == "edit" }.minOf { it.y },
    val stock: Set<String> = emptySet(),
    val stacks: List<ControlCenterStack> = emptyList(),
) {
    val stackedKeys = stacks.flatMap { stack -> stack.members.map { it.key } }.toSet()
    val visible get() = board.controls.filterNot { it.key in hidden || it.key in stackedKeys }

    fun stack(key: String) = stacks.firstOrNull { it.key == key }

    fun stackWith(key: String, target: String): ControlCenterArrangement? {
        if (key == target) return null
        val group = stack(key)
        if (group != null) {
            val destination = stack(target) ?: return null
            if (group.members.size + destination.members.size > ControlCenterStack.MAX_MEMBERS) return null
            val anchor = visible.singleOrNull { it.key == target } ?: return null
            val grid = Grid(board, top)
            val next = copy(board = board.copy(controls = board.controls.filterNot { it.key == key }),
                stacks = stacks - group).updateStack(destination.copy(members = destination.members + group.members))
            return next.pack(grid, next.visible.filterNot { it.key == target || it.key == "edit" }.sortedBy(grid::index), anchor)
        }
        if (!ControlCenterStack.accepts(key)) return null
        // A live two-row device preview must never enter the serialized member list.
        if ((key == "fusion" || target == "fusion") && visible.any { it.expandedFusion })
            return withoutFusionTwoRows().stackWith(key, target)
        val source = stacks.firstOrNull { stack -> stack.members.any { it.key == key } }
        if (source != null) {
            if (source.key == target || stack(target) == null) return null
            val member = source.members.single { it.key == key }
            val released = removeStackMember(source.key, key)
            if (key in released.stackedKeys) return null
            val merged = released.stackWith(key, target) ?: return null
            val destination = merged.stack(target) ?: return null
            return merged.updateStack(destination.copy(members = destination.members.dropLast(1) + member))
        }
        if (visible.none { it.key == key }) return null
        val previous = stack(target)
        if (previous != null) {
            if (previous.members.size >= ControlCenterStack.MAX_MEMBERS) return null
            val anchor = visible.firstOrNull { it.key == target } ?: return null
            val grid = Grid(board, top)
            val next = updateStack(previous.copy(members = previous.members + ControlCenterStack.Member(key)))
            val order = next.visible.filterNot { it.key == target || it.key == "edit" }.sortedBy(grid::index)
            return next.pack(grid, order, anchor)
        }
        if (!ControlCenterStack.accepts(target) || board.controls.size >= 160) return null
        val anchor = visible.firstOrNull { it.key == target } ?: return null
        val used = stacks.mapTo(HashSet()) { it.key }
        val id = (1..80).map { "${ControlCenterStack.PREFIX}$it" }.firstOrNull { it !in used } ?: return null
        val grid = Grid(board, top)
        val side = grid.cell + grid.pitch.roundToInt()
        val radius = board.controls.firstOrNull { it.key == "media" }?.radius ?: grid.cell * .38f
        val card = ControlCenterLayout.Control(id, anchor.x, anchor.y, side, side, radius, false, false)
        val stack = ControlCenterStack(id, listOf(ControlCenterStack.Member(target), ControlCenterStack.Member(key)))
        val next = copy(board = board.copy(controls = board.controls + card), stacks = stacks + stack)
        val destination = grid.place(card, grid.row(anchor.y) * 4 + grid.column(card))
        return next.pack(grid, next.visible.filterNot { it.key == id || it.key == "edit" }.sortedBy(grid::index),
            destination)
    }

    fun updateStack(stack: ControlCenterStack): ControlCenterArrangement =
        copy(stacks = stacks.map { if (it.key == stack.key) stack else it })

    fun removeStackMember(groupKey: String, key: String): ControlCenterArrangement {
        val group = stack(groupKey) ?: return this
        val members = group.members.filterNot { it.key == key }
        return if (members.size < 2) withoutStacks(setOf(groupKey))
        else updateStack(group.copy(members = members)).compact() ?: this
    }

    fun dropStackMember(groupKey: String, key: String, x: Int, y: Int): ControlCenterArrangement? {
        val group = stack(groupKey) ?: return null
        if (group.members.take(ControlCenterStack.DIRECT).none { it.key == key }) return null
        val tile = board.controls.firstOrNull { it.key == key } ?: return null
        val anchor = visible.firstOrNull { it.key == groupKey } ?: return null
        val grid = Grid(board, top)
        val members = group.members.filterNot { it.key == key }
        val remaining = if (members.size == 1) board.controls.firstOrNull { it.key == members.single().key } ?: return null
            else anchor
        val retained = grid.place(remaining, grid.row(anchor.y) * 4 + grid.column(remaining, anchor.x))
        val next = if (members.size > 1) updateStack(group.copy(members = members)) else copy(
            board = board.copy(controls = board.controls.filterNot { it.key == groupKey }),
            stacks = stacks.filterNot { it.key == groupKey },
        )
        val row = grid.row(y)
        val column = grid.column(tile, x)
        val destination = (maxOf(0, row - 2)..row + 2).flatMap { r ->
            (0..4 - grid.columns(tile)).map { c -> r * 4 + c }
        }.sortedBy { kotlin.math.abs(it / 4 - row) + kotlin.math.abs(it % 4 - column) }
            .asSequence().map { grid.place(tile, it) }.firstOrNull { !intersects(it, retained) } ?: return null
        val order = next.visible.filterNot { it.key == key || it.key == retained.key || it.key == "edit" }.sortedBy(grid::index)
        return next.pack(grid, order, retained, destination)
    }

    fun withoutStacks(keys: Set<String>): ControlCenterArrangement {
        if (keys.isEmpty()) return this
        val next = copy(stacks = stacks.filterNot { it.key in keys },
            board = board.copy(controls = board.controls.filterNot { it.key in keys }))
        return next.compact() ?: this
    }

    fun spreadRows(headerRows: Int): Map<String, Int> {
        val grid = Grid(board, top)
        return visible.associate { it.key to headerRows + grid.row(it.y) }
    }

    data class DisplayLayout(
        val controls: List<ControlCenterLayout.Control>,
        private val shiftedFrom: Int = Int.MAX_VALUE,
        private val offsetY: Int = 0,
    ) {
        fun gridY(y: Int): Int = if (y >= shiftedFrom) y - offsetY else y
    }

    fun alignedControls() = displayLayout().controls

    fun displayLayout(alignTallControls: Boolean = true): DisplayLayout {
        val controls = visible
        val grid = Grid(board, top)
        val iconHeight = board.controls.firstOrNull { it.circular && it.key.startsWith("tile:") }?.height
        val aligned = if (!alignTallControls || iconHeight == null) controls else controls.map { control ->
            if ((control.slider || control.key == "media") && grid.rows(control) == 2) {
                val row = grid.row(control.y)
                val pitch = (grid.pitch * (row + 1)).roundToInt() - (grid.pitch * row).roundToInt()
                control.copy(height = (pitch + iconHeight).coerceAtMost(control.height))
            } else control
        }
        val fusion = aligned.firstOrNull { it.expandedFusion } ?: return DisplayLayout(aligned)
        val bottom = fusion.y + fusion.height
        val next = aligned.filter { it.key != "edit" && it.y >= bottom }.minOfOrNull { it.y }
            ?: return DisplayLayout(aligned)
        if (grid.row(next) != grid.row(fusion.y) + grid.rows(fusion)) return DisplayLayout(aligned)
        val previousBottom = aligned.filter { it.key != "edit" && it.y < fusion.y }
            .maxOfOrNull { it.y + it.height }
        val spacing = previousBottom?.let { fusion.y - it }
            ?.takeIf { it in 1..(grid.pitch * .5f).roundToInt() } ?: grid.gap
        val offset = bottom + spacing - next
        if (offset == 0) return DisplayLayout(aligned)
        // Keep the saved grid reversible while placing the following rows
        // against the visible card edge rather than the unused part of its slot.
        return DisplayLayout(aligned.map { control ->
            if (control.y >= next) control.copy(y = control.y + offset) else control
        }, bottom + spacing / 2, offset)
    }

    private class Grid(val board: ControlCenterLayout.Snapshot, val top: Int) {
        private val wide = board.controls.firstOrNull { it.key == "fusion" }
        private val slider = board.controls.firstOrNull { it.slider }
        val fullWidth = wide?.let { it.fusionSize?.fullWidth ?: it.width }
        val pitch = if (fullWidth != null && slider != null) (fullWidth - slider.width) / 3f
            else board.width * .218f
        val cell = slider?.width ?: (pitch - board.width * .035f).roundToInt()
        val left = fullWidth?.let { (board.width - it) / 2 }
            ?: board.controls.filter { it.key != "edit" }.minOf { it.x }
        val gap = (pitch - cell).roundToInt().coerceAtLeast(1)
        fun columns(item: ControlCenterLayout.Control) =
            if (item.wideMedia) 4 else item.fusionSize?.columns ?: ceil((item.width + gap - 2) / pitch).toInt().coerceIn(1, 4)
        fun rows(item: ControlCenterLayout.Control) =
            ceil(item.height / pitch).toInt().coerceAtLeast(1)
        fun inset(item: ControlCenterLayout.Control) = if (item.circular) (cell - item.width) / 2 else 0
        fun column(item: ControlCenterLayout.Control, x: Int = item.x) =
            ((x - left - inset(item)) / pitch).roundToInt().coerceIn(0, 4 - columns(item))
        fun row(y: Int) = ((y - top) / pitch).roundToInt().coerceAtLeast(0)
        fun index(item: ControlCenterLayout.Control) = row(item.y) * 4 + column(item)
        fun place(item: ControlCenterLayout.Control, index: Int) = item.copy(
            x = left + (pitch * (index % 4)).roundToInt() + inset(item),
            y = top + (pitch * (index / 4)).roundToInt(),
        )
    }

    // Temporary projection only. Never serialize a system-hidden card as a user-hidden tile.
    fun withoutDeviceCenter(): ControlCenterArrangement? {
        if ("fusion" in hidden || board.controls.none { it.key == "fusion" }) return this
        val group = stacks.firstOrNull { stack -> stack.members.any { it.key == "fusion" } }
        val flat = if (group == null) this else removeStackMember(group.key, "fusion")
        if ("fusion" in flat.stackedKeys) return null
        return flat.copy(hidden = flat.hidden + "fusion").compact()
    }

    fun forStorage(): ControlCenterArrangement? =
        if ("fusion" in hidden) copy(hidden = hidden - "fusion").compact() else this

    fun compact(): ControlCenterArrangement? {
        val grid = Grid(board, top)
        return pack(grid, visible.filterNot { it.key == "edit" }.sortedBy(grid::index))
    }

    fun touchesGridEdge(item: ControlCenterLayout.Control, fromLeft: Boolean): Boolean {
        val grid = Grid(board, top)
        val column = grid.column(item)
        return if (fromLeft) column == 0 else column + grid.columns(item) == 4
    }

    fun resizeFromHandle(key: String, columns: Int, fromLeft: Boolean): ControlCenterArrangement? {
        fun resize(anchorLeft: Boolean) = when {
            key == "fusion" && columns in 2..4 -> resizeFusion(columns, anchorLeft)
            key == "media" && (columns == 2 || columns == 4) -> resizeMedia(columns == 4, anchorLeft)
            (key.startsWith("tile:") || ControlCenterLayout.isNetworkCard(key)) && columns in 1..2 ->
                resizeTile(key, columns == 2, anchorLeft)
            else -> null
        }
        return resize(fromLeft) ?: resize(!fromLeft)
    }

    fun resizeTile(key: String, wide: Boolean, fromLeft: Boolean = false): ControlCenterArrangement? {
        val item = visible.firstOrNull { it.key == key && (key.startsWith("tile:") || ControlCenterLayout.isNetworkCard(key)) }
            ?: return null
        if (item.circular != wide) return this
        val grid = Grid(board, top)
        val circle = board.controls.firstOrNull { it.circular && it.key.startsWith("tile:") }
        val slider = board.controls.firstOrNull { it.slider } ?: return null
        val iconSize = circle?.width ?: (grid.cell * 0.95f).roundToInt()
        val card = item.networkCardSize ?: networkCardSize()
        val resized = if (wide) item.copy(width = card?.width ?: (grid.cell + grid.pitch).roundToInt(),
            height = card?.height ?: grid.cell, radius = card?.radius ?: slider.radius,
            circular = false, networkCardSize = null)
        else item.copy(width = iconSize, height = iconSize, radius = iconSize / 2f, circular = true,
            networkCardSize = if (ControlCenterLayout.isNetworkCard(key))
                ControlCenterLayout.NetworkCardSize(item.width, item.height, item.radius) else null)
        return resize(grid, item, resized, fromLeft)
    }

    private fun networkCardSize(): ControlCenterLayout.NetworkCardSize? {
        val cards = board.controls.filter { ControlCenterLayout.isNetworkCard(it.key) }
        return cards.firstOrNull { !it.circular }?.let {
            ControlCenterLayout.NetworkCardSize(it.width, it.height, it.nativeRadius)
        } ?: cards.firstNotNullOfOrNull { it.networkCardSize }
    }

    fun resizeFusion(columns: Int, fromLeft: Boolean): ControlCenterArrangement? {
        if (columns !in 2..4) return null
        val item = visible.firstOrNull { it.key == "fusion" } ?: return null
        val previous = item.fusionSize
        if (columns == (previous?.columns ?: 4)) return this
        val grid = Grid(board, top)
        val fullWidth = previous?.fullWidth ?: item.width
        val fullHeight = previous?.fullHeight ?: item.fusionSingleRowHeight ?: item.height
        val fullRadius = previous?.fullRadius ?: item.radius
        val card = networkCardSize()
        val slider = board.controls.firstOrNull { it.slider } ?: return null
        val resized = if (columns == 4) item.copy(width = fullWidth, height = fullHeight, radius = fullRadius,
            fusionSize = null)
        else item.copy(width = if (columns == 2 && card != null) card.width else (grid.cell + (columns - 1) * grid.pitch).roundToInt(),
            height = card?.height ?: grid.cell, radius = card?.radius ?: slider.radius,
            fusionSize = ControlCenterLayout.FusionSize(columns, fullWidth, fullHeight, fullRadius))
        val collapsed = withoutFusionTwoRows()
        val base = collapsed.visible.single { it.key == "fusion" }
        return collapsed.resize(Grid(collapsed.board, collapsed.top), base,
            resized.copy(fusionSingleRowHeight = null, fusionSingleRowLocked = false), fromLeft)
    }

    fun lockFusionSingleRow(locked: Boolean): ControlCenterArrangement? {
        val base = withoutFusionTwoRows()
        val fusion = base.visible.firstOrNull { it.key == "fusion" && it.fusionSize == null } ?: return null
        if (locked == fusion.fusionSingleRowLocked) return base
        return base.copy(board = base.board.copy(controls = base.board.controls.map {
            if (it === fusion) it.copy(fusionSingleRowLocked = locked) else it
        }))
    }

    fun resizeMedia(wide: Boolean, fromLeft: Boolean): ControlCenterArrangement? {
        val item = visible.firstOrNull { it.key == "media" } ?: return null
        if (wide == item.wideMedia) return this
        val grid = Grid(board, top)
        val resized = if (wide) {
            val width = grid.fullWidth ?: (grid.cell + grid.pitch * 3).roundToInt()
            if (width <= item.width) return null
            item.copy(width = width, mediaCompactWidth = item.width)
        } else item.copy(width = item.mediaCompactWidth ?: return null, mediaCompactWidth = null)
        return resize(grid, item, resized, fromLeft)
    }

    fun previewFusionTwoRows(height: Int): ControlCenterArrangement? {
        val collapsed = withoutFusionTwoRows()
        val full = collapsed.resizeFusion(4, fromLeft = false) ?: collapsed.resizeFusion(4, fromLeft = true) ?: return null
        val item = full.visible.single { it.key == "fusion" }
        if (item.fusionSingleRowLocked || height <= item.height) return full
        return full.replaceFusionHeight(item, item.copy(height = height, fusionSingleRowHeight = item.height))
    }

    fun withoutFusionTwoRows(): ControlCenterArrangement {
        val expanded = visible.firstOrNull { it.expandedFusion } ?: return this
        val height = checkNotNull(expanded.fusionSingleRowHeight)
        return checkNotNull(replaceFusionHeight(expanded, expanded.copy(height = height, fusionSingleRowHeight = null)))
    }

    private fun replaceFusionHeight(item: ControlCenterLayout.Control, replacement: ControlCenterLayout.Control):
        ControlCenterArrangement? {
        val grid = Grid(board, top)
        val row = grid.row(item.y)
        val oldEnd = row + grid.rows(item)
        val newEnd = row + grid.rows(replacement)
        val shift = (newEnd * grid.pitch).roundToInt() - (oldEnd * grid.pitch).roundToInt()
        val controls = board.controls.map { control ->
            when {
                control.key == item.key -> replacement
                control.key == "edit" || control.key !in hidden && grid.row(control.y) >= oldEnd ->
                    control.copy(y = control.y + shift)
                else -> control
            }
        }
        val height = maxOf(board.height, controls.maxOf { it.y + it.height })
        if (height > 16_384) return null
        return copy(board = board.copy(controls = controls, height = height))
    }

    private fun resize(grid: Grid, item: ControlCenterLayout.Control, resized: ControlCenterLayout.Control,
        fromLeft: Boolean): ControlCenterArrangement? {
        val key = item.key
        val next = copy(board = board.copy(controls = board.controls.map { if (it.key == key) resized else it }))
        val order = visible.filterNot { it.key == "edit" }.sortedBy(grid::index)
        val column = grid.column(item)
        val spans = grid.columns(resized)
        val previousSpans = grid.columns(item)
        // A two-column card in the middle must expand into both sides to fill the row.
        val resizedColumn = if (previousSpans == 2 && spans == 4 && column == 1) 0
            else column + if (fromLeft) previousSpans - spans else 0
        if (resizedColumn !in 0..(4 - grid.columns(resized))) return null
        return next.pack(grid, order.filterNot { it.key == key }, grid.place(resized, grid.row(item.y) * 4 + resizedColumn))
    }

    fun move(key: String, x: Int, y: Int): ControlCenterArrangement? {
        val item = visible.firstOrNull { it.key == key && it.key != "edit" } ?: return null
        if (x == item.x && y == item.y) return this
        val grid = Grid(board, top)
        val previous = grid.index(item)
        val target = grid.row(y) * 4 + grid.column(item, x)
        if (previous == target) return this
        val order = visible.filter { it.key != "edit" && it.key != key }.sortedBy(grid::index).toMutableList()
        val at = order.indexOfFirst { other ->
            val index = grid.index(other)
            val occupied = target / 4 in index / 4 until index / 4 + grid.rows(other) &&
                target % 4 in index % 4 until index % 4 + grid.columns(other)
            occupied || index > target
        }
        val insertion = if (at < 0) order.size else if (target > previous && grid.index(order[at]) <= target) at + 1 else at
        order.add(insertion, item)
        return pack(grid, order)
    }

    private fun pack(grid: Grid, order: List<ControlCenterLayout.Control>,
        reserved: ControlCenterLayout.Control? = null, second: ControlCenterLayout.Control? = null): ControlCenterArrangement? {
        if (order.isEmpty() && reserved == null || grid.pitch <= 0f || grid.cell <= 0 || grid.left < 0) return null
        val maxRows = ((16_384 - top) / grid.pitch).toInt().coerceIn(1, 320)
        val occupied = IntArray(maxRows)
        val slots = HashMap<String, ControlCenterLayout.Control>(order.size)
        for (item in listOfNotNull(reserved, second)) {
            val row = grid.row(item.y)
            val rows = grid.rows(item)
            if (row + rows > maxRows || item.x < 0 || item.x + item.width > board.width) return null
            val mask = ((1 shl grid.columns(item)) - 1) shl grid.column(item)
            if ((row until row + rows).any { occupied[it] and mask != 0 } || slots.values.any { intersects(it, item) }) return null
            for (part in row until row + rows) occupied[part] = occupied[part] or mask
            slots[item.key] = item
        }
        for (item in order) {
            val cols = grid.columns(item)
            val rows = grid.rows(item)
            var destination = -1
            for (row in 0..(maxRows - rows)) {
                for (col in 0..(4 - cols)) {
                    val mask = ((1 shl cols) - 1) shl col
                    if ((row until row + rows).any { occupied[it] and mask != 0 }) continue
                    for (part in row until row + rows) occupied[part] = occupied[part] or mask
                    destination = row * 4 + col
                    break
                }
                if (destination >= 0) break
            }
            if (destination < 0) return null
            val placed = grid.place(item, destination)
            if (placed.x < 0 || placed.x + placed.width > board.width) return null
            if (slots.values.any { intersects(it, placed) }) return null
            slots[item.key] = placed
        }
        val usedRows = occupied.indexOfLast { it != 0 } + 1
        val bottom = maxOf(top + (grid.pitch * usedRows).roundToInt(),
            slots.values.maxOf { it.y + it.height } + grid.gap)
        val items = board.controls.map {
            if (it.key == "edit") it.copy(y = bottom) else slots[it.key] ?: it
        }
        val height = maxOf(board.height, items.maxOf { it.y + it.height } + grid.gap)
        return if (height <= 16_384) copy(board = board.copy(height = height, controls = items)) else null
    }

    fun remove(key: String): ControlCenterArrangement =
        if (key.startsWith("tile:") && visible.any { it.key == key }) {
            copy(hidden = hidden + key).compact() ?: this
        } else this

    fun add(template: ControlCenterLayout.Control): ControlCenterArrangement {
        if (!template.key.startsWith("tile:") || visible.any { it.key == template.key } || board.controls.size >= 156) return this
        val order = visible.filterNot { it.key == "edit" }.sortedBy(Grid(board, top)::index)
        val next = copy(board = board.copy(controls = board.controls.filterNot { it.key == template.key } + template),
            hidden = hidden - template.key)
        return next.pack(Grid(next.board, top), order + template) ?: this
    }

    // A compact WLAN/data card can be the first (or only) circle. Only its
    // geometry is reusable. Its restore size is invalid on an ordinary tile.
    private fun tileTemplate(): ControlCenterLayout.Control? {
        return board.controls.firstOrNull { it.circular && it.key.startsWith("tile:") }
            ?: board.controls.firstOrNull { it.compactNetwork }?.copy(networkCardSize = null)
    }

    fun includeNativeTiles(keys: List<String>): ControlCenterArrangement {
        val template = tileTemplate() ?: return this
        var result = this
        val recorded = board.controls.mapTo(HashSet()) { it.key }
        keys.filter { it.startsWith("tile:") && it !in recorded }.distinct().forEach { key ->
            result = result.add(template.copy(key = key))
        }
        return result
    }

    fun addStock(spec: String): ControlCenterArrangement {
        if (!stockSpec(spec)) return this
        val template = tileTemplate() ?: return this
        val key = "tile:$spec"
        if (board.controls.any { it.key == key }) return this
        val next = add(template.copy(key = key))
        return if (next == this) this else next.copy(stock = next.stock + spec)
    }

    fun encode(): String = JSONArray().put(board.encode()).put(JSONArray(hidden.sorted())).put(top)
        .put(JSONArray(stock.sorted())).apply {
            if (stacks.isNotEmpty()) put(JSONArray().apply {
                stacks.forEach { stack ->
                    put(JSONArray().put(stack.key).put(JSONArray().apply {
                        stack.members.forEach { put(JSONArray().put(it.key).put(it.wide)) }
                    }))
                }
            })
        }.toString()

    companion object {
        fun stockSpec(spec: String): Boolean = spec.length in 1..64 &&
            spec.all { it in 'a'..'z' || it in '0'..'9' || it == '_' } &&
            spec !in setOf("wifi", "cell", "edit", "vowifi1", "vowifi2")
        private fun intersects(a: ControlCenterLayout.Control, b: ControlCenterLayout.Control) =
            a.x < b.x + b.width && b.x < a.x + a.width && a.y < b.y + b.height && b.y < a.y + a.height

        fun decode(raw: String): ControlCenterArrangement? = runCatching {
            if (raw.isEmpty() || raw.length > 55_000) return null
            val data = JSONArray(raw)
            val original = ControlCenterLayout.decode(data.getString(0)) ?: return null
            val canonicalControls = original.controls.map { it.copy(key = ControlCenterLayout.canonicalControlKey(it.key)) }
            val board = original.copy(controls = canonicalControls.distinctBy { it.key })
            val list = data.getJSONArray(1)
            require(list.length() <= 142)
            val hidden = List(list.length()) { ControlCenterLayout.canonicalControlKey(list.getString(it)) }.toSet()
            require(hidden.all { key -> key.startsWith("tile:") && board.controls.any { it.key == key } })
            val packedStacks = data.optJSONArray(4) ?: JSONArray()
            require(packedStacks.length() <= 80)
            val stackKeys = HashSet<String>()
            val stackedKeys = HashSet<String>()
            val byKey = board.controls.associateBy { it.key }
            val stacks = List(packedStacks.length()) { index ->
                val encoded = packedStacks.getJSONArray(index)
                val key = encoded.getString(0)
                val shell = byKey[key]
                require(key.startsWith(ControlCenterStack.PREFIX) && stackKeys.add(key) && shell != null &&
                    !shell.circular && !shell.slider && shell.width == shell.height)
                val members = encoded.getJSONArray(1)
                require(members.length() in 2..ControlCenterStack.MAX_MEMBERS)
                ControlCenterStack(key, List(members.length()) { member ->
                    val item = members.getJSONArray(member)
                    val id = ControlCenterLayout.canonicalControlKey(item.getString(0))
                    require(ControlCenterStack.accepts(id) && id in byKey && id !in hidden && stackedKeys.add(id))
                    ControlCenterStack.Member(id, item.getBoolean(1))
                })
            }
            require(board.controls.filter { it.key.startsWith(ControlCenterStack.PREFIX) }.all { it.key in stackKeys })
            val visible = board.controls.filter { it.key !in hidden && it.key !in stackedKeys && it.key != "edit" }
            require(visible.isNotEmpty())
            val top = data.optInt(2, visible.minOf { it.y })
            require(top in 0..visible.minOf { it.y })
            val stockList = data.optJSONArray(3) ?: JSONArray()
            require(stockList.length() <= 100)
            val stock = List(stockList.length()) { stockList.getString(it) }.toSet()
            require(stock.all { spec -> stockSpec(spec) && board.controls.any { it.key == "tile:$spec" } })
            require(visible.all { it.x >= 0 && it.y >= 0 && it.x + it.width <= board.width && it.y + it.height <= board.height })
            require(visible.withIndex().none { (i, item) -> visible.drop(i + 1).any { intersects(item, it) } })
            val grid = Grid(board, top)
            require(stacks.all { stack -> byKey.getValue(stack.key).let { grid.columns(it) == 2 && grid.rows(it) == 2 } })
            ControlCenterArrangement(board, hidden, top, stock, stacks)
        }.getOrNull()
    }
}
