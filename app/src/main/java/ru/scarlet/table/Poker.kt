package ru.scarlet.table

import kotlinx.serialization.Serializable
import java.math.BigInteger

internal const val POKER_PERSONALITIES_PICK = "personalities"

@Serializable
enum class PokerPersonality(val title: String) {
    TIGHT("Осторожный"), BOLD("Смелый"), LOOSE("Упрямый")
}

@Serializable
data class PokerSeat(
    val stack: String, val hole: List<Int>, val folded: Boolean = false,
    val street: String = "0", val total: String = "0", val actedAt: String? = null, val personality: PokerPersonality? = null
)

@Serializable
data class PokerTable(
    val seats: List<PokerSeat>, val board: List<Int>, val blind: String,
    val visible: Int = 0, val price: String = blind, val raiseSize: String = blind,
    val pending: List<Int> = listOf(0, 1, 2, 3), val log: String = "", val done: Boolean = false
) {
    fun toCall() = (price.bi() - seats[0].street.bi()).max(zero)
    fun minTarget() = price.bi() + raiseSize.bi()
    fun maxTarget() = seats[0].stack.bi() + seats[0].street.bi()
    fun canRaise() = Poker.mayRaise(this, 0) && maxTarget() > price.bi()
}

object Poker {
    private val names = listOf("Вы", "Бот 1", "Бот 2", "Бот 3")
    private val combinations = listOf("Старшая карта", "Пара", "Две пары", "Тройка", "Стрит", "Флеш",
        "Фулл-хаус", "Каре", "Стрит-флеш")
    val streets = mapOf(0 to "Префлоп", 3 to "Флоп", 4 to "Тёрн", 5 to "Ривер")
    private fun active(seat: PokerSeat) = !seat.folded && seat.stack.bi() > zero

    fun start(stack: BigInteger, deck: List<Int>, personalities: Boolean = false): PokerTable {
        val small = (stack / BigInteger.valueOf(20)).max(BigInteger.ONE)
        val big = (stack / BigInteger.TEN).max(BigInteger.valueOf(2))
        val stacks = listOf(stack, (stack / BigInteger.valueOf(2)).max(BigInteger.valueOf(2)), stack, stack * BigInteger.valueOf(2))
        val seats = stacks.mapIndexed { i, value ->
            val seat = PokerSeat(value.toString(), listOf(deck[i], deck[i + 4]),
                personality = if (personalities) PokerPersonality.entries.getOrNull(i - 1) else null)
            when (i) { 1 -> put(seat, small); 2 -> put(seat, big); else -> seat }
        }
        return advance(PokerTable(seats, listOf(deck[9], deck[10], deck[11], deck[13], deck[15]),
            big.toString(), pending = listOf(3, 0, 1, 2), log = "Блайнды ${small.toString().prettyChips()} / ${big.toString().prettyChips()}"))
    }

    private fun put(seat: PokerSeat, requested: BigInteger): PokerSeat {
        val amount = requested.min(seat.stack.bi())
        return seat.copy(stack = (seat.stack.bi() - amount).toString(),
            street = (seat.street.bi() + amount).toString(), total = (seat.total.bi() + amount).toString())
    }

    internal fun mayRaise(table: PokerTable, i: Int): Boolean {
        val last = table.seats[i].actedAt?.bi()
        return table.seats.anyIndexed { index, seat -> index != i && active(seat) } &&
            (last == null || table.price.bi() - last >= table.raiseSize.bi())
    }

    fun act(table: PokerTable, move: Move): PokerTable {
        requirePlay(!table.done && table.pending.firstOrNull() == 0, "Сейчас нельзя сделать ход")
        val target = when (move.kind) {
            "raise" -> requireNotNull(move.amount.chips()) { "Введите общий вклад на этой улице" }
            "allin" -> table.maxTarget()
            else -> zero
        }
        val action = if (move.kind == "allin" && target <= table.price.bi()) "call"
            else if (move.kind == "allin") "raise" else move.kind
        return advance(apply(table, 0, action, target))
    }

    internal fun apply(table: PokerTable, index: Int, action: String, target: BigInteger = zero, names: List<String> = this.names): PokerTable {
        val seats = table.seats.toMutableList()
        val seat = seats[index]
        val price = table.price.bi()
        val owed = (price - seat.street.bi()).max(zero)
        val maximum = seat.street.bi() + seat.stack.bi()
        var nextPrice = price
        var raiseSize = table.raiseSize.bi()
        val text = when (action) {
            "fold" -> { seats[index] = seat.copy(folded = true); "фолд" }
            "check" -> {
                requirePlay(owed == zero, "Для чека нужно сравнять ставку")
                "чек"
            }
            "call" -> {
                requirePlay(owed > zero, "Ставка уже сравнена")
                seats[index] = put(seat, owed)
                "колл ${owed.min(seat.stack.bi()).toString().prettyChips()}"
            }
            "raise" -> {
                requirePlay(mayRaise(table, index) && target > price && target <= maximum &&
                    (target - price >= raiseSize || target == maximum), "Рейз недоступен или сумма вне допустимого диапазона")
                seats[index] = put(seat, target - seat.street.bi())
                raiseSize = raiseSize.max(target - price)
                nextPrice = target
                if (target == maximum) "олл-ин ${target.toString().prettyChips()}" else "рейз до ${target.toString().prettyChips()}"
            }
            else -> throw IllegalArgumentException("Выберите действие в Poker")
        }
        seats[index] = seats[index].copy(actedAt = nextPrice.takeUnless { action == "check" && it == zero }?.toString())
        val pending = if (nextPrice == price) table.pending.drop(1) else
            (1 until seats.size).map { (index + it) % seats.size }.filter { active(seats[it]) && seats[it].street.bi() < nextPrice }
        val recent = (table.log.lines().takeLast(6) + "${names[index]}: $text").joinToString("\n")
        return table.copy(seats = seats, price = nextPrice.toString(), raiseSize = raiseSize.toString(), pending = pending, log = recent)
    }

    private fun advance(initial: PokerTable): PokerTable {
        var table = initial
        while (true) {
            if (table.seats.count { !it.folded } == 1) return settle(table)
            val active = table.seats.indices.filter { active(table.seats[it]) }
            val pending = table.pending.filter { it in active &&
                (active.size > 1 || table.seats[it].street.bi() < table.price.bi()) }
            table = table.copy(pending = pending)
            val turn = pending.firstOrNull()
            if (turn == 0) return table
            if (turn != null) {
                table = bot(table, turn)
            } else {
                if (table.visible == 5 || active.size <= 1) return settle(table.copy(visible = 5))
                val nextStreet = if (table.visible == 0) 3 else table.visible + 1
                table = table.copy(visible = nextStreet, price = "0", raiseSize = table.blind,
                    seats = table.seats.map { it.copy(street = "0", actedAt = null) },
                    pending = listOf(1, 2, 3, 0), log = streets.getValue(nextStreet))
            }
        }
    }

    private fun bot(table: PokerTable, index: Int): PokerTable {
        val seat = table.seats[index]
        val owed = table.price.bi() - seat.street.bi()
        val ranks = seat.hole.map(::highRank)
        val aggressive = seat.personality == PokerPersonality.BOLD
        val strong = if (table.visible == 0) ranks.distinct().size == 1 || ranks.sum() >= (if (aggressive) 18 else 23)
            else handValue(seat.hole + table.board.take(table.visible)) / HAND_CATEGORY >= (if (aggressive) 1 else 2)
        val pressure = when (seat.personality) {
            PokerPersonality.TIGHT -> 6
            PokerPersonality.LOOSE -> 1
            else -> 3
        }
        val target = table.price.bi() + table.raiseSize.bi()
        val maximum = seat.stack.bi() + seat.street.bi()
        return when {
            strong && table.seats.none { it.actedAt != null } && mayRaise(table, index) && target <= maximum ->
                apply(table, index, "raise", target)
            owed <= zero -> apply(table, index, "check")
            !strong && owed * pressure.toBigInteger() > seat.stack.bi() -> apply(table, index, "fold")
            else -> apply(table, index, "call")
        }
    }

    internal fun settle(table: PokerTable, names: List<String> = this.names): PokerTable {
        val seats = table.seats
        val eligible = seats.indices.filter { !seats[it].folded }
        val ranks = if (eligible.size == 1) emptyMap() else eligible.associateWith { handValue(seats[it].hole + table.board) }
        val levels = seats.map { it.total.bi() }.filter { it > zero }.distinct().sorted()
        val awards = MutableList(seats.size) { zero }
        val messages = mutableListOf<String>()
        var previous = zero
        var potNumber = 0
        for (level in levels) {
            val contributors = seats.indices.filter { seats[it].total.bi() >= level }
            val pot = (level - previous) * BigInteger.valueOf(contributors.size.toLong())
            previous = level
            val contenders = contributors.filter { it in eligible }
            val winners = when {
                contributors.size == 1 -> contributors
                contenders.isEmpty() -> contributors
                contenders.size == 1 -> contenders
                else -> {
                    val best = contenders.maxOf { ranks.getValue(it) }
                    contenders.filter { ranks.getValue(it) == best }
                }
            }
            val (share, remainder) = pot.divideAndRemainder(BigInteger.valueOf(winners.size.toLong()))
            winners.forEachIndexed { order, i ->
                awards[i] += share + if (order < remainder.toInt()) BigInteger.ONE else zero
            }
            val label = if (contributors.size == 1 || contenders.isEmpty()) "Возврат"
                else if (potNumber++ == 0) "Основной банк" else "Побочный банк ${potNumber - 1}"
            messages += "$label ${pot.toString().prettyChips()} · ${winners.joinToString { names[it] }}"
        }
        if (ranks.isNotEmpty()) {
            messages += "Вскрытие: " + eligible.joinToString(" / ") { "${names[it]} ${cardsText(seats[it].hole)}" }
        }
        return table.copy(seats = seats.mapIndexed { i, seat -> seat.copy(stack = (seat.stack.bi() + awards[i]).toString()) },
            done = true, pending = emptyList(), log = messages.joinToString("\n"))
    }

    internal fun resultHands(table: PokerTable): List<CardHand> {
        val showdown = table.visible == 5 && table.seats.count { !it.folded } > 1
        return table.seats.mapIndexedNotNull { i, seat ->
            if (i != 0 && (!showdown || seat.folded)) return@mapIndexedNotNull null
            val value = when {
                seat.folded -> "Карты сброшены"
                !showdown -> ""
                else -> {
                    val rank = handValue(seat.hole + table.board)
                    if (rank / HAND_CATEGORY == 8 && rank % HAND_CATEGORY == 14 * (HAND_CATEGORY / 15))
                        "Роял-флеш"
                    else combinations[rank / HAND_CATEGORY]
                }
            }
            CardHand(names[i], seat.hole, value)
        }
    }

    private inline fun <T> Iterable<T>.anyIndexed(predicate: (Int, T) -> Boolean): Boolean =
        withIndex().any { predicate(it.index, it.value) }
}

private const val HAND_CATEGORY = 759375 // 15^5

internal fun handValue(cards: List<Int>): Int {
    var best = 0
    for (a in 0 until cards.size - 4)
        for (b in a + 1 until cards.size - 3)
            for (c in b + 1 until cards.size - 2)
                for (d in c + 1 until cards.size - 1)
                    for (e in d + 1 until cards.size)
                        best = maxOf(best, fiveCardValue(listOf(cards[a], cards[b], cards[c], cards[d], cards[e])))
    return best
}

private fun fiveCardValue(cards: List<Int>): Int {
    val ranks = cards.map(::highRank).sortedDescending()
    val groups = ranks.groupingBy { it }.eachCount().entries.sortedWith(
        compareByDescending<Map.Entry<Int, Int>> { it.value }.thenByDescending { it.key })
    val distinct = ranks.distinct()
    val straight = when {
        distinct == listOf(14, 5, 4, 3, 2) -> 5
        distinct.size == 5 && distinct.first() - distinct.last() == 4 -> distinct.first()
        else -> 0
    }
    val flush = cards.map { it / 13 }.distinct().size == 1
    val category = when {
        flush && straight > 0 -> 8
        groups[0].value == 4 -> 7
        groups[0].value == 3 && groups[1].value == 2 -> 6
        flush -> 5
        straight > 0 -> 4
        groups[0].value == 3 -> 3
        groups[0].value == 2 && groups[1].value == 2 -> 2
        groups[0].value == 2 -> 1
        else -> 0
    }
    val kickers = when (category) {
        8, 4 -> listOf(straight)
        5, 0 -> ranks
        else -> groups.map { it.key }
    }
    return (kickers + List(5 - kickers.size) { 0 }).fold(category) { value, rank -> value * 15 + rank }
}
