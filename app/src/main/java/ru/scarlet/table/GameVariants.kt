package ru.scarlet.table

import kotlinx.serialization.Serializable

internal const val SLOT_EXTENDED_PICK = "extended"
internal const val SLOT_EXTENDED_COLUMNS = 5
internal const val SLOT_EXTENDED_ROWS = 3
internal const val SLOT_WILD = 5
internal const val SLOT_SCATTER = 6
internal val slotExtendedSymbols = slotSymbols + listOf("✦", "◈")

internal val slotExtendedPaylines = listOf(
    "00000", "11111", "22222", "01210", "21012",
    "01010", "12121", "10101", "21212", "00011",
    "11100", "11122", "22211", "00122", "22100",
    "10001", "12221", "01110", "21112", "02020"
).mapIndexed { index, rows -> SlotPayline("Линия ${index + 1}", rows.map(Char::digitToInt)) }

internal val slotExtendedPaytable = listOf(
    listOf(15, 34, 85), listOf(9, 23, 53), listOf(9, 23, 53),
    listOf(6, 15, 34), listOf(6, 15, 34)
)

private val slotStops = listOf(12, 30, 48, 69, 90, 95, 100)

internal fun Chance.extendedSlotGrid(): List<Int> =
    List(SLOT_EXTENDED_COLUMNS * SLOT_EXTENDED_ROWS) {
        val stop = int(slotStops.last())
        slotStops.indexOfFirst { stop < it }
    }

internal fun extendedLines(marks: List<Int>): List<Int> {
    if (marks.isEmpty()) return slotExtendedPaylines.indices.toList()
    requirePlay(marks.size <= slotExtendedPaylines.size && marks.distinct().size == marks.size &&
        marks.all { it in slotExtendedPaylines.indices }, "Выберите разные линии от 1 до 20")
    return marks.sorted()
}

internal fun extendedSlotLineMultiplier(line: List<Int>): Int =
    slotExtendedPaytable.indices.maxOf { symbol ->
        var matches = 0
        for (stop in line) {
            if (stop != symbol && stop != SLOT_WILD) break
            matches++
        }
        if (matches >= 3) slotExtendedPaytable[symbol][matches - 3] else 0
    }

internal data class SlotFeature(val multiplier: Int, val freeSpins: Int)

internal fun extendedSlotFeature(scatter: Int): SlotFeature = when (scatter) {
    3 -> SlotFeature(1, 5)
    4 -> SlotFeature(3, 8)
    in 5..15 -> SlotFeature(10, 12)
    else -> SlotFeature(0, 0)
}

internal val plinkoRowCounts = listOf(8, 12, 16)

internal fun plinkoPayoutsForRows(rows: Int, risky: Boolean): List<String> {
    val left = when (rows) {
        8 -> return if (risky) riskyPlinkoPayouts else plinkoPayouts
        12 -> if (risky) listOf("30", "8", "4", "2", "1.1", "0.6", "0.3")
            else listOf("8", "4", "2.2", "1.6", "1.2", "0.83", "0.4")
        16 -> if (risky) listOf("100", "26", "9", "5", "3", "1.6", "1.2", "0.4", "0.12")
            else listOf("20", "8", "4", "3", "2", "1.5", "1.05", "0.8", "0.27")
        else -> throw IllegalArgumentException("Выберите 8, 12 или 16 рядов")
    }
    return left + left.dropLast(1).asReversed()
}

@Serializable
data class RouletteWager(val pick: String, val amount: String)

@Serializable
data class RouletteWagerResult(val pick: String, val amount: String, val paid: String)
