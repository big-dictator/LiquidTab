package io.github.offlineglass.config

import kotlin.math.roundToInt

internal data class ControlCenterStack(val key: String, val members: List<Member>) {
    data class Member(val key: String, val wide: Boolean = false)
    data class Cell(val column: Int, val row: Int, val width: Int, val height: Int)
    data class ChipBounds(val left: Float, val top: Float, val size: Float)
    data class DetailBounds(val x: Int, val y: Int, val width: Int, val height: Int)
    data class DetailLayout(val height: Int, val bounds: List<DetailBounds>)

    /** All coordinates are in a four-column grid and preserve list order. */
    fun secondaryCells(): List<Cell> {
        var column = 0
        var row = 0
        return members.map { member ->
            if (member.wide && column != 0) {
                row += 2
                column = 0
            }
            if (member.wide) {
                Cell(0, row, 4, 1).also { row++ }
            } else {
                Cell(column, row, 2, 2).also {
                    column += 2
                    if (column == 4) {
                        column = 0
                        row += 2
                    }
                }
            }
        }
    }

    fun detailLayout(width: Int, gap: Int): DetailLayout {
        val unit = (width - gap * 3).coerceAtLeast(4) / 4f
        val pitch = unit + gap
        fun extent(span: Int) = (span * pitch - gap).roundToInt()
        val cells = secondaryCells()
        return DetailLayout(extent(cells.maxOfOrNull { it.row + it.height } ?: 1),
            cells.map { DetailBounds((it.column * pitch).roundToInt(), (it.row * pitch).roundToInt(),
                extent(it.width), extent(it.height)) })
    }

    fun moveMember(key: String, to: Int): ControlCenterStack {
        val from = members.indexOfFirst { it.key == key }
        if (from < 0 || to !in members.indices || from == to) return this
        return copy(members = members.toMutableList().apply { add(to, removeAt(from)) })
    }

    fun toggleMemberSize(key: String) = copy(members = members.map { if (it.key == key) it.copy(wide = !it.wide) else it })

    companion object {
        val primaryCells = listOf(Cell(0, 0, 2, 2), Cell(2, 0, 2, 2), Cell(0, 2, 2, 2),
            Cell(2, 2, 1, 1), Cell(3, 2, 1, 1), Cell(2, 3, 1, 1), Cell(3, 3, 1, 1))
        val openCell = Cell(2, 2, 2, 2)
        const val DIRECT = 3
        const val MAX_MEMBERS = 7
        const val PREFIX = "stack:"
        const val DETAIL_GAP_DP = 12
        const val DETAIL_HORIZONTAL_INSET_DP = 24
        const val DETAIL_VERTICAL_INSET_DP = 28
        const val DETAIL_CHIP_FALLBACK_DP = 56
        const val DETAIL_CONTENT_INSET_DP = 14
        const val DETAIL_LABEL_GAP_DP = 12
        const val MINI_GLYPH_FRACTION = .70f

        fun detailCornerGroup(wide: Boolean) = if (wide) "stack-detail:4x1" else "stack-detail:2x2"
        fun isDetailCornerGroup(key: String) = key == detailCornerGroup(false) || key == detailCornerGroup(true)
        fun detailCornerDp(wide: Boolean) = if (wide) 24 else 22
        data class DetailInsets(val chip: Int, val labelStart: Int, val labelEnd: Int, val labelBottom: Int)

        fun detailInsets(wide: Boolean, height: Int, diameter: Int, inset: Int, gap: Int): DetailInsets {
            val label = (inset * 1.5f).roundToInt()
            if (!wide) return DetailInsets(inset, label, label, label)
            val chip = (height - diameter).coerceAtLeast(0) / 2
            return DetailInsets(chip, chip + diameter + gap, inset, 0)
        }

        fun detailRadiusLimit(width: Int, height: Int, mediaLimit: Float = Float.POSITIVE_INFINITY) =
            minOf(minOf(width, height).coerceAtLeast(0) * .5f, mediaLimit)

        fun detailRadius(width: Int, height: Int, nativeRadius: Float, percent: Float,
            mediaLimit: Float = Float.POSITIVE_INFINITY) =
            (nativeRadius * percent / 100f).coerceIn(0f, detailRadiusLimit(width, height, mediaLimit))

        fun primaryBounds(width: Float, height: Float, cell: Cell): ChipBounds {
            val side = minOf(width, height)
            val inset = side * .09f
            val large = side * .37f
            val smallGap = side * .04f
            val small = (large - smallGap) / 2f
            val pitch = side - 2 * inset - large
            return ChipBounds(
                (width - side) / 2f + inset + cell.column / 2 * pitch + cell.column % 2 * (small + smallGap),
                (height - side) / 2f + inset + cell.row / 2 * pitch + cell.row % 2 * (small + smallGap),
                if (cell.width == 2) large else small,
            )
        }

        fun accepts(key: String) = key == "fusion" || key.startsWith("tile:") || key.startsWith("card:")
    }
}
