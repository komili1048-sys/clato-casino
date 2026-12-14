package ru.scarlet.table

import kotlinx.serialization.Serializable
import java.math.BigDecimal
import java.math.BigInteger
import java.math.RoundingMode
import kotlin.math.exp
import kotlin.math.ln
import kotlin.random.Random

enum class Game(val title: String, val mark: String, val rules: String) {
    SLOTS("Slots", "◆", "Классика: поле 3×3, три горизонтали и две диагонали. Тройка даёт от 4× до 15×, пара — 1,5×. Расширенный режим: поле 5×3 и до 20 выбранных линий. Оплачиваются совпадения 3–5 символов с левого края линии. Wild ✦ заменяет обычные символы. Scatter ◈ в любой клетке даёт выплату и бесплатные вращения. Ставка указана за одну линию."),
    ROULETTE("Roulette", "◎", "Европейское колесо с одним нулём. Точное число приносит 36×, дюжина или колонка — 3×, цвет, чётность или диапазон 1–18 / 19–36 — 2×. Колонки: 1, 4, 7…34 / 2, 5, 8…35 / 3, 6, 9…36. Зелёный ноль выигрывает только как точное число."),
    BLACKJACK("Blackjack", "21", "Одна колода. Туз стоит 1 или 11. Дилер добирает при 16 и меньше и останавливается на 17, включая мягкие 17. Победа: 2×, натуральный Blackjack: 2,5×, ничья: 1×. Удвоение добавляет ровно одну карту. Пару можно разделить на две равные ставки, всего до четырёх рук. Разделённые тузы получают по одной карте. 21 после разделения считается обычным. При открытом тузе дилера страховка стоит половину начальной ставки с округлением вниз и выплачивает 3× при Blackjack дилера."),
    BACCARAT("Baccarat", "♣", "Восемь колод, туз = 1, десятки и картинки = 0. Счёт по последней цифре суммы. При 8–9 с первых двух карт добора нет. Player берёт при 0–5. Если Player стоит, Banker берёт при 0–5. Если Player взял третью карту, Banker берёт при 0–2 всегда, при 3 кроме 8, при 4 с 2–7, при 5 с 4–7, при 6 с 6–7. Выплаты: Player 2×, Banker 1,95×, Tie 9×. При ничьей ставка на сторону возвращается."),
    CRASH("Crash / Aviator", "↗", "Заберите ставку × текущий множитель до падения. Автовывод срабатывает на заданной цели от 1,01× до 99,99×, если самолёт ещё летит. При падении ровно на цели ставка проигрывает. Можно забрать выплату вручную раньше. Полёт может закончиться на 1×, верхний предел — 100×."),
    PLINKO("Plinko", "●", "От 1 до 20 шаров за запуск, 8, 12 или 16 рядов. Ставка указана за один шар. Выплаты каждого шара округляются вниз и складываются. На каждом ряду шар равновероятно идёт влево или вправо. Коэффициенты ячеек зависят от числа рядов и режима риска."),
    MINES("Mines", "✦", "На поле 5×5 можно спрятать от 1 до 24 мин. Мина обнуляет выплату. После первой безопасной клетки можно забрать ставку × 0,97 / вероятность открыть столько безопасных клеток подряд. Последняя безопасная клетка завершает игру."),
    DICE("Dice", "⚄", "Число от 1 до 100. Выберите строго выше или строго ниже порога от 2 до 99. При равенстве ставка проигрывает. Множитель при верном прогнозе равен 97 / количество подходящих чисел, минимум 1×."),
    POKER("Poker", "♠", "Техасский холдем против трёх ботов. Ставка задаёт ваш стек. Стеки ботов — ½, 1 и 2 ваших стека (минимум 2). Блайнды — 5% и 10% стека с округлением вниз, минимум 1 и 2 фишки. На префлопе, флопе, тёрне и ривере можно сбросить карты, пропустить ход без ставки, уравнять или поднять ставку. На вскрытии выигрывает лучшая пятёрка из двух своих и пяти общих карт. При олл-ине банки делятся по вкладам, при равной руке — поровну, остаток по порядку мест. В баланс возвращается остаток стека и выигранные банки."),
    WHEEL("Wheel", "◉", "У колеса восемь равновероятных секторов. В умеренном режиме только один сектор даёт 0×. В рискованном режиме таких секторов четыре, а наибольшая выплата достигает 4×."),
    KENO("Keno", "⁙", "Отметьте ровно 5 чисел из 20. В тираже 6 разных чисел. Одно совпадение возвращает часть ставки. Два совпадения дают множитель 1,1×."),
    HILO("Hi-Lo", "↕", "Угадайте, будет ли следующая карта выше или ниже первой. Туз старший, двойка младшая. Карты из одной колоды. Равный ранг возвращает ставку. Множитель при успехе: 0,97 × 48 / число подходящих карт, минимум 1×."),
    LIMBO("Limbo", "▲", "Укажите цель от 1,01× до 100× (до двух знаков). Если результат достиг цели, получите ставку × цель. Вероятность достижения цели — 0,97 / цель."),
    DRAGON("Dragon Tiger", "◇", "Две карты из одной колоды, туз младший. Более высокий ранг побеждает. Ставка на Dragon или Tiger приносит 2×, при равенстве проигрывает. Tie приносит 16×.")
}

@Serializable
data class Move(
    val game: Game, val kind: String = "start", val amount: String = "", val pick: String = "",
    val marks: List<Int> = emptyList(), val second: SecondBet? = null,
    val rouletteBets: List<RouletteWager> = emptyList()
)

@Serializable
data class Round(
    val game: Game, val stake: String, val cards: List<Int> = emptyList(),
    val house: List<Int> = emptyList(), val deck: List<Int> = emptyList(), val selected: List<Int> = emptyList(),
    val started: Long = 0, val crashAt: Int = 100, val poker: PokerTable? = null,
    val flightSeed: Int? = null, val mineCount: Int = 3, val autoCashAt: Int? = null, val pair: FlightPair? = null,
    val blackjack: BlackjackState? = null
)

@Serializable
data class CardHand(val title: String, val cards: List<Int>, val value: String = "")

@Serializable
data class Outcome(
    val game: Game, val description: String, val paid: String,
    val visual: List<Int> = emptyList(), val number: Long = 0,
    val stake: String = "", val pick: String = "", val marks: List<Int> = emptyList(),
    val hands: List<CardHand> = emptyList(), val failureCell: Int? = null,
    val multiplier: String = "", val cancelled: Boolean = false, val payoutRevision: Int = 0,
    val bonusSpins: List<List<Int>> = emptyList(), val rouletteResults: List<RouletteWagerResult> = emptyList(),
    val plinkoRows: Int = 8
)

@Serializable
data class Wallet(
    val balance: String = "1000", val rounds: List<Round> = emptyList(),
    val outcomes: List<Outcome> = emptyList(), val roundsPlayed: Long = 0, val crashHistory: List<Int> = emptyList()) {
    fun round(game: Game): Round? = rounds.find { it.game == game }
    fun outcome(game: Game): Outcome? = outcomes.find { it.game == game }

    internal fun withRound(round: Round) = copy(rounds = listOf(round) + rounds.filterNot { it.game == round.game })
}

fun String.chips(): BigInteger? = takeIf { it.isNotEmpty() && all { c -> c in '0'..'9' } }
    ?.toBigIntegerOrNull()?.takeIf { it.signum() > 0 }
internal fun String.bi() = BigInteger(this)
internal val zero: BigInteger = BigInteger.ZERO
internal fun requirePlay(condition: Boolean, message: String) { require(condition) { message } }
internal fun cardRank(card: Int) = card % 13 + 1
internal fun highRank(card: Int) = if (cardRank(card) == 1) 14 else cardRank(card)
fun cardLabel(card: Int): String {
    val rank = when (val value = cardRank(card)) { 1 -> "A"; 11 -> "J"; 12 -> "Q"; 13 -> "K"; else -> value.toString() }
    return rank + "♠♥♣♦"[card / 13 % 4]
}
internal fun cardsText(cards: List<Int>) = cards.joinToString(" · ", transform = ::cardLabel)

interface Chance {
    fun int(bound: Int): Int
    fun fraction(): Double
}
class RandomChance(private val random: Random = Random.Default) : Chance {
    override fun int(bound: Int) = random.nextInt(bound)
    override fun fraction() = random.nextDouble()
}
internal fun Chance.shuffled(values: List<Int>): List<Int> = values.toMutableList().apply {
    for (i in lastIndex downTo 1) {
        val j = int(i + 1)
        val previous = this[i]
        this[i] = this[j]
        this[j] = previous
    }
}

val wheelPayouts = listOf("0", "0.5", "1.2", "0.5", "1.3", "1", "1.5", "1.8")
internal val legacyWheelPayouts = listOf("0", "0.5", "1", "0", "1.5", "2", "0", "3")
internal const val SLOT_GRID_SIZE = 3

internal data class SlotPayline(val title: String, val rows: List<Int>) {
    fun symbols(grid: List<Int>): List<Int> = rows.mapIndexed { column, row ->
        grid[row * rows.size + column]
    }
}

internal val slotPaylines = listOf(
    SlotPayline("Верхняя", listOf(0, 0, 0)),
    SlotPayline("Средняя", listOf(1, 1, 1)),
    SlotPayline("Нижняя", listOf(2, 2, 2)),
    SlotPayline("Диагональ ↘", listOf(0, 1, 2)),
    SlotPayline("Диагональ ↗", listOf(2, 1, 0))
)
const val MAX_PLINKO_BALLS = 20
internal const val PLINKO_PATH_SIZE = 9

internal fun slotLineMultiplier(line: List<Int>, historical: Boolean = false, singleLine: Boolean = false): BigDecimal =
    BigDecimal(when (line.distinct().size) {
        1 -> when {
            singleLine -> if (line.first() == 0) "50" else "15"
            historical -> legacySlotTriplePayouts[line.first()]
            else -> slotTriplePayouts[line.first()]
        }
        2 -> if (historical || singleLine) "1" else SLOT_PAIR_PAYOUT
        else -> "0"
    })

val slotSymbols = listOf("◆", "♣", "♥", "♠", "★")
val slotTriplePayouts = listOf("15", "5", "5", "4", "4")
internal const val SLOT_PAIR_PAYOUT = "1.5"
private val legacySlotTriplePayouts = listOf("50", "2", "3", "4", "5")
val plinkoPayouts = listOf("3", "2", "1.2", "1", "0.45", "1", "1.2", "2", "3")
internal val legacyPlinkoPayouts = listOf("12", "3", "1.4", "0.7", "0.3", "0.7", "1.4", "3", "12")
internal val riskyPlinkoPayouts = listOf("8.6", "3", "1.5", "0.7", "0.3", "0.7", "1.5", "3", "8.6")
internal val riskyWheelPayouts = listOf("0", "0.6", "0", "1.2", "0", "2", "0", "4")

internal enum class DrawRisk(val key: String, val title: String) {
    BALANCED("balanced", "Умеренный"), RISKY("risky", "Рискованный");

    fun payouts(game: Game, rows: Int = 8): List<String> = when (game) {
        Game.WHEEL -> if (this == RISKY) riskyWheelPayouts else wheelPayouts
        Game.PLINKO -> plinkoPayoutsForRows(rows, this == RISKY)
        else -> error("В этой игре нет выбора режима риска")
    }

    companion object {
        fun fromKey(key: String) = if (key.isEmpty()) BALANCED else entries.firstOrNull { it.key == key }
    }
}

private fun drawRisk(key: String): DrawRisk =
    requireNotNull(DrawRisk.fromKey(key)) { "Выберите режим риска" }
val kenoPayouts = listOf("0", "0.4", "1.1", "2.4", "10", "30")
internal const val MINE_BOARD_SIZE = 25
internal val mineCounts = 1 until MINE_BOARD_SIZE
val redNumbers = setOf(1, 3, 5, 7, 9, 12, 14, 16, 18, 19, 21, 23, 25, 27, 30, 32, 34, 36)
private val rouletteOutsidePayouts = mapOf(
    "red" to 2, "black" to 2, "even" to 2, "odd" to 2, "low" to 2, "high" to 2,
    "dozen1" to 3, "dozen2" to 3, "dozen3" to 3, "column1" to 3, "column2" to 3, "column3" to 3
)

private fun normalizeRoulettePick(pick: String): String {
    val number = pick.toIntOrNull()?.takeIf { it in 0..36 }
    if (number != null) return number.toString()
    requirePlay(pick in rouletteOutsidePayouts, "Выберите число от 0 до 36 или вид ставки")
    return pick
}

private fun rouletteMultiplier(pick: String, number: Int): Int {
    val won = when (pick) {
        "red" -> number in redNumbers
        "black" -> number != 0 && number !in redNumbers
        "even" -> number != 0 && number % 2 == 0
        "odd" -> number % 2 == 1
        "low" -> number in 1..18
        "high" -> number in 19..36
        "dozen1" -> number in 1..12
        "dozen2" -> number in 13..24
        "dozen3" -> number in 25..36
        "column1" -> number % 3 == 1
        "column2" -> number % 3 == 2
        "column3" -> number != 0 && number % 3 == 0
        else -> number == pick.toIntOrNull()
    }
    return if (won) rouletteOutsidePayouts[pick] ?: 36 else 0
}

private fun rouletteResultLabel(number: Int): String {
    val color = when {
        number == 0 -> "зелёное"
        number in redNumbers -> "красное"
        else -> "чёрное"
    }
    return "Выпало $number · $color"
}

fun diceWinningNumbers(direction: String, threshold: Int): Int = when {
    threshold !in 2..99 -> 0
    direction == "over" -> 100 - threshold
    direction == "under" -> threshold - 1
    else -> 0
}

private fun diceWinNumerator(winningNumbers: Int): Int = maxOf(97, winningNumbers)

internal fun diceWinMultiplier(winningNumbers: Int): BigDecimal =
    BigDecimal(diceWinNumerator(winningNumbers)).divide(BigDecimal(winningNumbers), 2, RoundingMode.DOWN)

internal fun dicePayout(stake: BigInteger, winningNumbers: Int): BigInteger =
    stake * diceWinNumerator(winningNumbers).toBigInteger() / winningNumbers.toBigInteger()

fun hiLoWinningCards(card: Int, direction: String): Int = when (direction) {
    "higher" -> 4 * (14 - highRank(card))
    "lower" -> 4 * (highRank(card) - 2)
    else -> 0
}

private fun ratioLabel(numerator: Long, denominator: Long): String =
    BigDecimal.valueOf(numerator).divide(BigDecimal.valueOf(denominator), 2, RoundingMode.DOWN)
        .toPlainString().replace('.', ',')

fun hiLoMultiplier(card: Int, direction: String): String? =
    hiLoWinningCards(card, direction).takeIf { it > 0 }?.let { ratioLabel(4656L.coerceAtLeast(100L * it), 100L * it) }

fun blackjackTotal(cards: List<Int>): Int {
    val low = cards.sumOf { cardRank(it).coerceAtMost(10) }
    return if (cards.any { cardRank(it) == 1 } && low <= 11) low + 10 else low
}
fun formatMultiplier(hundredths: Int): String = BigDecimal.valueOf(hundredths.toLong(), 2).toPlainString().replace('.', ',')
fun flightMultiplier(round: Round, now: Long): Int =
    (exp((now - round.started).coerceAtLeast(0) / 5000.0) * 100).toInt().coerceIn(100, 10000)
internal fun flightReached(round: Round, now: Long, multiplier: Int): Boolean =
    now - round.started >= kotlin.math.ceil(5000 * ln(multiplier / 100.0)).toLong()

internal fun flightEnds(round: Round, now: Long): Boolean = flightReached(round, now, round.crashAt)

private fun autoCashReached(round: Round, now: Long): Int? =
    round.autoCashAt?.takeIf { it in 101 until round.crashAt && flightReached(round, now, it) }

internal fun flightSettles(round: Round, now: Long): Boolean =
    flightEnds(round, now) || (round.pair?.exitA == null && autoCashReached(round, now) != null) ||
        round.pair?.let { pair -> pair.exitB == null && pair.target?.let { it < round.crashAt && flightReached(round, now, it) } == true } == true

private fun parseMultiplierTarget(text: String, maxHundredths: Int): Int? =
    text.trim().replace(',', '.').toBigDecimalOrNull()
        ?.takeIf { it.scale() in 0..2 && it >= BigDecimal("1.01") && it <= BigDecimal.valueOf(maxHundredths.toLong(), 2) }
        ?.movePointRight(2)?.intValueExact()

internal fun parseAutoCashTarget(text: String): Int? = parseMultiplierTarget(text, 9_999)
internal fun parseLimboTarget(text: String): Int? = parseMultiplierTarget(text, 10_000)

internal const val CRASH_AUTO_PICK = "auto"
private fun mineRatio(count: Int, mines: Int): Pair<BigInteger, BigInteger> {
    val total = (0 until count).fold(BigInteger.valueOf(97)) { value, i -> value * (MINE_BOARD_SIZE - i).toBigInteger() }
    val safe = (0 until count).fold(BigInteger.valueOf(100)) { value, i -> value * (MINE_BOARD_SIZE - mines - i).toBigInteger() }
    return total to safe
}

fun mineMultiplier(count: Int, mines: Int = 3): String {
    val (n, d) = mineRatio(count, mines)
    return n.toBigDecimal().divide(d.toBigDecimal(), 2, RoundingMode.DOWN).toPlainString().replace('.', ',')
}

internal fun minePayout(stake: BigInteger, count: Int, mines: Int): BigInteger {
    val (n, d) = mineRatio(count, mines)
    return stake * n / d
}

class Games(private val chance: Chance = RandomChance()) {
    private val flightRandom = java.util.Random()

    fun play(current: Wallet, move: Move, now: Long): Wallet {
        val wallet = tick(current, now)
        if (move.kind == "start") {
            requirePlay(wallet.round(move.game) == null, "Сначала завершите начатый раунд в этой игре")
            if (move.game == Game.ROULETTE && move.rouletteBets.isNotEmpty()) {
                return rouletteMulti(wallet, move.rouletteBets)
            }
            val stake = requireNotNull(move.amount.chips()) { "Введите целую положительную ставку" }
            val count = when (move.game) {
                Game.SLOTS -> if (move.pick == SLOT_EXTENDED_PICK) extendedLines(move.marks).size else slotPaylines.size
                Game.PLINKO -> {
                    val balls = move.marks.firstOrNull() ?: 1
                    requirePlay(move.marks.size <= 2 && (move.marks.getOrNull(1) ?: 8) in plinkoRowCounts,
                        "Выберите 8, 12 или 16 рядов")
                    requirePlay(balls in 1..MAX_PLINKO_BALLS, "Выберите от 1 до $MAX_PLINKO_BALLS шаров")
                    balls
                }
                else -> 1
            }
            val total = stake * count.toBigInteger()
            requirePlay(total <= wallet.balance.bi(), "Недостаточно фишек для общей ставки")
            val account = wallet.copy(balance = (wallet.balance.bi() - total).toString(),
                outcomes = wallet.outcomes.filterNot { it.game == move.game })
            return start(account, move, stake, now, count)
        }
        val round = wallet.round(move.game)
        if (round == null && move.game == Game.CRASH && move.kind in listOf("cash", "cash2") &&
            (current.round(Game.CRASH) != null || wallet.outcome(Game.CRASH)?.pick == CRASH_AUTO_PICK)) return wallet
        requirePlay(round != null, "Нет активного раунда")
        return act(wallet, checkNotNull(round), move, now)
    }

    fun tick(wallet: Wallet, now: Long): Wallet {
        val round = wallet.round(Game.CRASH) ?: return wallet
        if (round.pair != null) return resolvePair(wallet, round, now)
        // An earlier automatic withdrawal still counts when observation is delayed past the crash.
        val autoCash = autoCashReached(round, now)
        if (autoCash != null) return crashCash(wallet, round, autoCash, automatic = true)
        return if (flightEnds(round, now))
            finish(wallet.copy(crashHistory = (listOf(round.crashAt) + wallet.crashHistory).take(20)), round.game, round.stake.bi(), "Полёт закончился на ${formatMultiplier(round.crashAt)}×", zero,
                visual = listOf(round.crashAt), marks = listOf(round.trajectorySeed), multiplier = "0")
        else wallet
    }
    fun cancel(wallet: Wallet): Wallet = wallet.rounds.fold(wallet) { account, round ->
        val refund = round.pair?.refund() ?: round.stake.bi()
        finish(account, round.game, round.stake.bi(), "Раунд отменён. Незакрытые ставки возвращены", refund, cancelled = true)
    }

    private fun finish(
        wallet: Wallet, game: Game, stake: BigInteger, detail: String, paid: BigInteger,
        visual: List<Int> = emptyList(), pick: String = "", marks: List<Int> = emptyList(),
        hands: List<CardHand> = emptyList(), failureCell: Int? = null, multiplier: String = "", cancelled: Boolean = false,
        bonusSpins: List<List<Int>> = emptyList(), rouletteResults: List<RouletteWagerResult> = emptyList(), plinkoRows: Int = 8
    ): Wallet {
        val outcome = Outcome(game, detail, paid.toString(), visual, wallet.roundsPlayed + 1, stake.toString(),
            pick, marks, hands, failureCell, multiplier, cancelled, payoutRevision = 1,
            bonusSpins = bonusSpins, rouletteResults = rouletteResults, plinkoRows = plinkoRows)
        return wallet.copy(
            balance = (wallet.balance.bi() + paid).toString(),
            rounds = wallet.rounds.filterNot { it.game == game },
            outcomes = listOf(outcome) + wallet.outcomes.filterNot { it.game == game },
            roundsPlayed = outcome.number
        )
    }

    private fun start(wallet: Wallet, move: Move, stake: BigInteger, now: Long, count: Int): Wallet {
        val game = move.game
        fun result(
            detail: String, multiplier: String, visual: List<Int>,
            pick: String = "", marks: List<Int> = emptyList(), hands: List<CardHand> = emptyList()
        ) = finish(wallet, game, stake, detail, (stake.toBigDecimal() * BigDecimal(multiplier)).toBigInteger(),
            visual, pick, marks, hands, multiplier = multiplier.replace('.', ','))
        fun deck(size: Int = 52) = chance.shuffled((0 until size).toList())
        return when (game) {
            Game.SLOTS -> {
                if (move.pick == SLOT_EXTENDED_PICK) return extendedSlots(wallet, stake, extendedLines(move.marks))
                val grid = List(SLOT_GRID_SIZE * SLOT_GRID_SIZE) { chance.int(slotSymbols.size) }
                val lines = slotPaylines.map { it.symbols(grid) }
                val multipliers = lines.map { slotLineMultiplier(it) }
                val paid = (stake.toBigDecimal() * multipliers.sumOf { it }).toBigInteger()
                val paidLines = multipliers.count { it.signum() > 0 }
                val details = lines.mapIndexed { i, row ->
                    val multiplier = multipliers[i].toPlainString().replace('.', ',')
                    "${slotPaylines[i].title} · ${row.joinToString("  ") { slotSymbols[it] }} · ${multiplier}×"
                }
                finish(wallet, game, stake * count.toBigInteger(),
                    (listOf("Линий с выплатой: $paidLines из $count") + details).joinToString("\n"),
                    paid, grid, marks = slotPaylines.indices.toList())
            }
            Game.ROULETTE -> {
                val pick = normalizeRoulettePick(move.pick)
                val n = chance.int(37)
                result(rouletteResultLabel(n), rouletteMultiplier(pick, n).toString(), listOf(n), pick = pick)
            }
            Game.BLACKJACK -> {
                val d = deck()
                val round = Round(game, stake.toString(), listOf(d[0], d[2]), listOf(d[1], d[3]), d.drop(4))
                if (move.pick == BLACKJACK_ADVANCED_PICK) return blackjackUpdate(Blackjack.start(wallet, round))
                val player = blackjackTotal(round.cards)
                val dealer = blackjackTotal(round.house)
                when {
                    player == 21 && dealer == 21 -> blackjackFinish(wallet, round, "Blackjack у обоих. Ставка возвращена", "1")
                    player == 21 -> blackjackFinish(wallet, round, "Натуральный Blackjack с двух карт", "2.5")
                    dealer == 21 -> blackjackFinish(wallet, round, "Blackjack у дилера", "0")
                    else -> wallet.withRound(round)
                }
            }
            Game.BACCARAT -> {
                requirePlay(move.pick in listOf("Player", "Banker", "Tie"), "Выберите сторону")
                val d = deck(416)
                val player = mutableListOf(d[0], d[2])
                val banker = mutableListOf(d[1], d[3])
                fun points(cards: List<Int>) = cards.sumOf { if (cardRank(it) < 10) cardRank(it) else 0 } % 10
                if (points(player) < 8 && points(banker) < 8) {
                    if (points(player) <= 5) player.add(d[4])
                    val third = player.getOrNull(2)?.let { if (cardRank(it) < 10) cardRank(it) else 0 }
                    val draw = if (third == null) points(banker) <= 5 else when (points(banker)) {
                        0, 1, 2 -> true
                        3 -> third != 8
                        4 -> third in 2..7
                        5 -> third in 4..7
                        6 -> third in 6..7
                        else -> false
                    }
                    if (draw) banker.add(d[if (third == null) 4 else 5])
                }
                val a = points(player)
                val b = points(banker)
                val winner = when { a > b -> "Player"; b > a -> "Banker"; else -> "Tie" }
                val payout = if (winner == move.pick) when (winner) { "Player" -> "2"; "Banker" -> "1.95"; else -> "9" }
                    else if (winner == "Tie") "1" else "0"
                result("$winner · $a:$b\nPlayer: ${cardsText(player)}\nBanker: ${cardsText(banker)}", payout, player + banker,
                    pick = move.pick, hands = listOf(CardHand("Player", player, a.toString()), CardHand("Banker", banker, b.toString())))
            }
            Game.CRASH -> {
                val autoCash = if (move.pick.isBlank()) null else requireNotNull(parseAutoCashTarget(move.pick)) {
                    "Введите цель автовывода от 1,01 до 99,99, до двух знаков после запятой"
                }
                val extra = move.second?.takeIf { it.enabled }
                requirePlay(extra == null || extra.valid(wallet.balance.bi() + stake, stake), "Проверьте сумму и цель второй ставки")
                val pair = extra?.let { FlightPair(stake.toString(), it.amount, parseAutoCashTarget(it.target)) }
                val cost = pair?.second?.bi() ?: zero
                tick(wallet.copy(balance = (wallet.balance.bi() - cost).toString()).withRound(
                    Round(game, (stake + cost).toString(), started = now, crashAt = randomMultiplier(), pair = pair,
                    flightSeed = flightRandom.nextInt(), autoCashAt = autoCash)), now)
            }
            Game.PLINKO -> {
                val risk = drawRisk(move.pick)
                val rows = move.marks.getOrNull(1) ?: 8
                val payouts = risk.payouts(game, rows)
                val paths = List(count) { List(rows) { chance.int(2) }.runningFold(0, Int::plus) }
                val values = paths.map { payouts[it.last()] }
                val paid = values.sumOf { (stake.toBigDecimal() * BigDecimal(it)).toBigInteger() }
                val bins = paths.map { it.last() }
                val details = bins.mapIndexed { i, bin ->
                    "Шар ${i + 1} · ячейка ${bin + 1} · ${values[i].replace('.', ',')}×"
                }
                val title = if (count == 1) "Ячейка ${bins.first() + 1} · ${values.first().replace('.', ',')}×"
                    else "Шаров приземлилось: $count"
                finish(wallet, game, stake * count.toBigInteger(),
                    if (count == 1) title else (listOf(title) + details).joinToString("\n"),
                    paid, paths.flatten(), pick = risk.key, multiplier = if (count == 1) values.first().replace('.', ',') else "",
                    plinkoRows = rows)
            }
            Game.MINES -> {
                val mines = if (move.marks.isEmpty()) 3 else move.marks.singleOrNull() ?: 0
                requirePlay(mines in mineCounts, "Выберите от 1 до 24 мин")
                wallet.withRound(Round(game, stake.toString(), deck = deck(MINE_BOARD_SIZE).take(mines), mineCount = mines))
            }
            Game.DICE -> {
                val threshold = move.marks.singleOrNull() ?: 0
                val count = diceWinningNumbers(move.pick, threshold)
                requirePlay(count > 0, "Выберите направление и порог от 2 до 99")
                val n = 1 + chance.int(100)
                val won = if (move.pick == "over") n > threshold else n < threshold
                val paid = if (won) dicePayout(stake, count) else zero
                val detail = if (n == threshold) "Выпало ровно $threshold. Ставка проиграла."
                    else "Выпало $n · порог $threshold"
                finish(wallet, game, stake, detail, paid, listOf(n), pick = move.pick, marks = listOf(threshold),
                    multiplier = if (won) diceWinMultiplier(count).toPlainString().replace('.', ',') else "0")
            }
            Game.POKER -> {
                requirePlay(stake >= BigInteger.valueOf(2), "Минимальный стек — 2 фишки")
                pokerUpdate(wallet, Round(game, stake.toString()), Poker.start(stake, deck(), move.pick == POKER_PERSONALITIES_PICK))
            }
            Game.WHEEL -> {
                val risk = drawRisk(move.pick)
                val payouts = risk.payouts(game)
                val index = chance.int(payouts.size)
                val multiplier = payouts[index]
                result("Сектор ${index + 1} · ${multiplier.replace('.', ',')}×", multiplier, listOf(index), pick = risk.key)
            }
            Game.KENO -> {
                requirePlay(move.marks.size == 5 && move.marks.distinct().size == 5 && move.marks.all { it in 1..20 }, "Выберите ровно пять чисел")
                val drawn = chance.shuffled((1..20).toList()).take(6).sorted()
                val hits = drawn.count { it in move.marks }
                result("Тираж: ${drawn.joinToString(" · ")}\nСовпадений: $hits", kenoPayouts[hits], drawn,
                    marks = move.marks.sorted())
            }
            Game.HILO -> {
                val d = deck()
                wallet.withRound(Round(game, stake.toString(), cards = listOf(d[0]), deck = d.drop(1)))
            }
            Game.LIMBO -> {
                val target = requireNotNull(parseLimboTarget(move.pick)) { "Введите цель от 1,01 до 100, до двух знаков" }
                val draw = randomMultiplier()
                result("Результат ${formatMultiplier(draw)}× · цель ${formatMultiplier(target)}×",
                    if (draw >= target) BigDecimal.valueOf(target.toLong(), 2).toPlainString() else "0", listOf(draw),
                    pick = formatMultiplier(target))
            }
            Game.DRAGON -> {
                requirePlay(move.pick in listOf("Dragon", "Tiger", "Tie"), "Выберите сторону")
                val d = deck().take(2)
                val winner = when {
                    cardRank(d[0]) > cardRank(d[1]) -> "Dragon"
                    cardRank(d[1]) > cardRank(d[0]) -> "Tiger"
                    else -> "Tie"
                }
                result("$winner · Dragon ${cardLabel(d[0])} / Tiger ${cardLabel(d[1])}",
                    if (winner != move.pick) "0" else if (winner == "Tie") "16" else "2", d,
                    pick = move.pick, hands = listOf(CardHand("Dragon", d.take(1)), CardHand("Tiger", d.drop(1))))
            }
        }
    }

    private fun randomMultiplier() = (97 / (1 - chance.fraction())).toInt().coerceIn(100, 10000)

    private fun extendedSlots(wallet: Wallet, stake: BigInteger, lines: List<Int>): Wallet {
        val grid = chance.extendedSlotGrid()
        fun wins(board: List<Int>) = lines.map { line ->
            extendedSlotLineMultiplier(slotExtendedPaylines[line].symbols(board))
        }
        val base = wins(grid)
        val scatter = grid.count { it == SLOT_SCATTER }
        val feature = extendedSlotFeature(scatter)
        val bonus = List(feature.freeSpins) { chance.extendedSlotGrid() }
        val bonusMultiplier = bonus.sumOf { wins(it).sum() }
        val total = stake * lines.size.toBigInteger()
        val paid = stake * (base.sum() + bonusMultiplier).toBigInteger() + total * feature.multiplier.toBigInteger()
        val wonLines = lines.filterIndexed { index, _ -> base[index] > 0 }
        val detail = buildList {
            add("Линий с выплатой: ${wonLines.size} из ${lines.size}")
            lines.forEachIndexed { index, line ->
                add("${slotExtendedPaylines[line].title} · ${base[index]}×")
            }
            if (feature.freeSpins > 0) {
                add("Scatter: $scatter · ${feature.multiplier}× от общей ставки")
                add("Бесплатных вращений: ${feature.freeSpins} · выплата ${(stake * bonusMultiplier.toBigInteger()).toString().prettyChips()}")
            }
        }.joinToString("\n")
        return finish(wallet, Game.SLOTS, total, detail, paid, grid, SLOT_EXTENDED_PICK, wonLines, bonusSpins = bonus)
    }

    private fun rouletteMulti(wallet: Wallet, wagers: List<RouletteWager>): Wallet {
        requirePlay(wagers.size <= 37 + rouletteOutsidePayouts.size, "Слишком много ставок")
        val tickets = wagers.map { wager ->
            val amount = requireNotNull(wager.amount.chips()) { "Введите целую положительную ставку" }
            normalizeRoulettePick(wager.pick) to amount
        }
        requirePlay(tickets.map { it.first }.distinct().size == tickets.size, "Каждый вид ставки можно выбрать один раз")
        val total = tickets.sumOf { it.second }
        requirePlay(total <= wallet.balance.bi(), "Недостаточно фишек для общей ставки")
        val number = chance.int(37)
        val results = tickets.map { (pick, amount) ->
            RouletteWagerResult(pick, amount.toString(), (amount * rouletteMultiplier(pick, number).toBigInteger()).toString())
        }
        val debit = wallet.copy(balance = (wallet.balance.bi() - total).toString())
        return finish(debit, Game.ROULETTE, total, rouletteResultLabel(number), results.sumOf { it.paid.bi() },
            listOf(number), rouletteResults = results)
    }

    private fun blackjackFinish(wallet: Wallet, round: Round, title: String, multiplier: String): Wallet {
        val player = blackjackTotal(round.cards)
        val dealer = blackjackTotal(round.house)
        val stake = round.stake.bi()
        return finish(wallet, round.game, stake, "$title\nВы: ${cardsText(round.cards)} ($player)\nДилер: ${cardsText(round.house)} ($dealer)",
            (stake.toBigDecimal() * BigDecimal(multiplier)).toBigInteger(), round.cards + round.house,
            hands = listOf(CardHand("Вы", round.cards, player.toString()), CardHand("Дилер", round.house, dealer.toString())),
            multiplier = multiplier.replace('.', ','))
    }

    private fun blackjackUpdate(update: BlackjackUpdate): Wallet {
        val round = update.round
        val detail = update.detail ?: return update.wallet.withRound(round)
        val state = checkNotNull(round.blackjack)
        val hands = state.hands.mapIndexed { index, hand ->
            val name = if (state.hands.size == 1) "Вы" else "Рука ${index + 1}"
            CardHand(name, hand.cards, blackjackTotal(hand.cards).toString())
        } + CardHand("Дилер", round.house, blackjackTotal(round.house).toString())
        return finish(update.wallet, Game.BLACKJACK, round.stake.bi(), detail, update.paid,
            hands.flatMap { it.cards }, hands = hands)
    }

    private fun act(wallet: Wallet, round: Round, move: Move, now: Long): Wallet = when (round.game) {
        Game.BLACKJACK -> if (round.blackjack != null) blackjackUpdate(Blackjack.act(wallet, round, move.kind)) else {
            val hit = move.kind == "hit" || move.kind == "double"
            requirePlay(hit || move.kind == "stand", "Выберите игровое действие")
            var account = wallet
            var hand = round
            if (move.kind == "double") {
                val stake = round.stake.bi()
                requirePlay(round.cards.size == 2 && stake <= wallet.balance.bi(), "Удвоение недоступно")
                account = wallet.copy(balance = (wallet.balance.bi() - stake).toString())
                hand = round.copy(stake = (stake * BigInteger.valueOf(2)).toString())
            }
            if (hit) hand = hand.copy(cards = hand.cards + hand.deck.first(), deck = hand.deck.drop(1))
            val player = blackjackTotal(hand.cards)
            if (player > 21) blackjackFinish(account, hand, "Перебор", "0")
            else if (move.kind == "hit" && player < 21) account.withRound(hand)
            else {
                while (blackjackTotal(hand.house) < 17) hand = hand.copy(house = hand.house + hand.deck.first(), deck = hand.deck.drop(1))
                val dealer = blackjackTotal(hand.house)
                when {
                    dealer > 21 -> blackjackFinish(account, hand, "У дилера перебор", "2")
                    player > dealer -> blackjackFinish(account, hand, "У вас больше очков", "2")
                    dealer == player -> blackjackFinish(account, hand, "Ничья", "1")
                    else -> blackjackFinish(account, hand, "У дилера больше очков", "0")
                }
            }
        }
        Game.CRASH -> {
            requirePlay(move.kind == "cash" || (move.kind == "cash2" && round.pair != null), "Выберите «Забрать»")
            if (round.pair != null) resolvePair(wallet, round, now, move.kind) else crashCash(wallet, round, flightMultiplier(round, now), automatic = false)
        }
        Game.MINES -> {
            val count = round.selected.size
            if (move.kind == "cash") {
                requirePlay(count > 0, "Сначала откройте клетку")
                mineFinish(wallet, round, count, "Выигрыш забран")
            } else {
                val cell = move.marks.singleOrNull()
                requirePlay(move.kind == "reveal" && cell != null && cell in 0 until MINE_BOARD_SIZE && cell !in round.selected, "Выберите закрытую клетку")
                val opened = checkNotNull(cell)
                if (opened in round.deck) finish(wallet, round.game, round.stake.bi(), "Мина · клетка ${opened + 1}",
                    zero, round.deck, marks = round.selected, failureCell = opened, multiplier = "0")
                else {
                    val nextRound = round.copy(selected = round.selected + opened)
                    val safeCells = MINE_BOARD_SIZE - round.mineCount
                    if (nextRound.selected.size == safeCells) mineFinish(wallet, nextRound, safeCells, "Все безопасные клетки открыты")
                    else wallet.withRound(nextRound)
                }
            }
        }
        Game.HILO -> {
            requirePlay(move.kind in listOf("higher", "lower"), "Выберите «Выше» или «Ниже»")
            val openCard = round.cards.first()
            val nextCard = round.deck.first()
            val first = highRank(openCard)
            val next = highRank(nextCard)
            val higher = move.kind == "higher"
            val count = hiLoWinningCards(openCard, move.kind)
            requirePlay(count > 0, if (higher) "Выше туза карты нет" else "Ниже двойки карты нет")
            val stake = round.stake.bi()
            val won = (higher && next > first) || (!higher && next < first)
            val paid = when {
                first == next -> stake
                won ->
                    (stake * BigInteger.valueOf(4656) / BigInteger.valueOf(100L * count)).max(stake)
                else -> zero
            }
            val detail = when {
                first == next -> "Равные карты. Ставка возвращена."
                won -> "Направление угадано."
                else -> "Направление не угадано."
            }
            val multiplier = when {
                first == next -> "1"
                won -> checkNotNull(hiLoMultiplier(openCard, move.kind))
                else -> "0"
            }
            finish(wallet, round.game, stake, "$detail ${cardsText(listOf(openCard, nextCard))}", paid,
                visual = listOf(openCard, nextCard), pick = move.kind, multiplier = multiplier,
                hands = listOf(CardHand("Открытая", listOf(openCard)), CardHand("Следующая", listOf(nextCard))))
        }
        Game.POKER -> pokerUpdate(wallet, round, Poker.act(checkNotNull(round.poker), move))
        else -> error("У игры нет продолжаемого раунда")
    }

    private fun crashCash(wallet: Wallet, round: Round, multiplier: Int, automatic: Boolean): Wallet {
        val stake = round.stake.bi()
        val label = formatMultiplier(multiplier)
        val detail = if (automatic) "Автовывод на ${label}×" else "Забрано на ${label}×"
        return finish(wallet.copy(crashHistory = (listOf(round.crashAt) + wallet.crashHistory).take(20)), round.game, stake, detail,
            stake * multiplier.toBigInteger() / BigInteger.valueOf(100),
            visual = listOf(multiplier), pick = if (automatic) CRASH_AUTO_PICK else "",
            marks = listOf(round.trajectorySeed), multiplier = label)
    }

    private fun mineFinish(wallet: Wallet, round: Round, count: Int, title: String): Wallet {
        val stake = round.stake.bi()
        return finish(wallet, round.game, stake, "$title · открыто $count", minePayout(stake, count, round.mineCount), round.deck,
            marks = round.selected, multiplier = mineMultiplier(count, round.mineCount))
    }

    private fun pokerUpdate(wallet: Wallet, round: Round, table: PokerTable): Wallet =
        if (table.done) finish(wallet, Game.POKER, round.stake.bi(), table.log, table.seats.first().stack.bi(),
            table.board.take(table.visible), hands = Poker.resultHands(table))
        else wallet.withRound(round.copy(poker = table))
}
