package ru.scarlet.table

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.math.BigDecimal
import java.math.RoundingMode

const val CREDIT_SLOTS = 6
const val MAX_CREDIT = 250_000

@Serializable
data class Loan(val slot: Int, val principal: String, val accruedThrough: Long, val ceiling: String? = null) {
    val rate: Int get() = rateForSlot(slot)

    fun accrued(now: Long): Loan {
        if (now <= accruedThrough || capped) return this
        val steps = (now - accruedThrough) / STEP
        if (steps == 0L) return this
        val minutes = steps / STEPS_PER_MINUTE
        val extraSteps = steps % STEPS_PER_MINUTE
        val debt = principal.toBigDecimal()
        val limit = limit()
        // Even the slowest rate multiplies the debt by more than ten every 25 minutes.
        // Bound work independently of time offline, including a fractional debt after repayment.
        val digits = limit.precision() - limit.scale() - debt.precision() + debt.scale() + 1
        val updated = if (minutes >= 25L * digits) limit else {
            val factor = BigDecimal.valueOf(100L + rate, 2).stripTrailingZeros()
            // Project from the last payment. Compound whole minutes, then prorate
            // the remaining five-second periods without rounding each one to chips.
            val base = debt * factor.pow(minutes.toInt())
            if (extraSteps == 0L || base >= limit) base.min(limit) else {
                val interest = (base * BigDecimal.valueOf(rate * extraSteps))
                    .divide(BigDecimal.valueOf(100 * STEPS_PER_MINUTE), 18, RoundingMode.HALF_EVEN)
                (base + interest).min(limit)
            }
        }
        return copy(principal = updated.stripTrailingZeros().toPlainString(),
            accruedThrough = accruedThrough + steps * STEP, ceiling = limit.toPlainString())
    }
    // Legacy saves contain only the outstanding principal.
    fun limit(): BigDecimal = ceiling?.toBigDecimal() ?: principal.toBigDecimal() * BigDecimal(2)
    val capped get() = ceiling != null && principal.toBigDecimal() >= limit()
    fun due() = principal.toBigDecimal().setScale(0, RoundingMode.CEILING).toBigInteger()
    fun secondsLeft(now: Long): Long {
        val elapsed = (now - accruedThrough).coerceAtLeast(0) % STEP
        return (STEP - elapsed + 999) / 1000
    }

    companion object {
        const val MINUTE = 60_000L
        const val STEP = 5_000L
        private const val STEPS_PER_MINUTE = MINUTE / STEP
        fun rateForSlot(slot: Int): Int = 10 + slot
    }
}

@Serializable
data class PersonalState(
    val wallet: Wallet = Wallet(),
    val loans: List<Loan> = emptyList(),
    val missions: MissionProgress = MissionProgress(),
    val daily: DailyCampaign = DailyCampaign(),
    val statistics: PlayerStatistics = PlayerStatistics(),
    val rise: RiseProgress = RiseProgress(),
    val history: List<RoundRecord> = emptyList(),
    val prize: DailyPrize? = null,
    val career: Career = Career(), val highlights: List<Outcome> = emptyList()
)

@Serializable
data class RoundRecord(val game: Game, val stake: String, val paid: String, val detail: String, val rise: Boolean) {
    val profit get() = paid.bi() - stake.bi()
}

private fun Wallet.recordsSince(before: Wallet, rise: Boolean): List<RoundRecord> =
    if (roundsPlayed <= before.roundsPlayed) emptyList() else outcomes
        .filter { !it.cancelled && it.number > before.roundsPlayed && it.stake.isNotEmpty() }
        .sortedByDescending { it.number }
        .map { RoundRecord(it.game, it.stake, it.paid, it.description, rise) }

fun creditBorrow(state: PersonalState, amount: String, now: Long): PersonalState {
    val chips = requireNotNull(amount.chips()) { "Введите целую положительную сумму" }
    requirePlay(chips <= MAX_CREDIT.toBigInteger(), "Лимит кредита — 250K фишек")
    val slot = requireNotNull((0 until CREDIT_SLOTS).firstOrNull { candidate ->
        state.loans.none { it.slot == candidate }
    }) { "Все шесть слотов заняты" }
    return state.copy(
        wallet = state.wallet.copy(balance = (state.wallet.balance.bi() + chips).toString()),
        loans = (state.loans + Loan(slot, chips.toString(), now)).sortedBy { it.slot }
    )
}

fun creditRepay(state: PersonalState, slot: Int, amount: String?, now: Long): PersonalState {
    val loan = requireNotNull(state.loans.find { it.slot == slot }) { "Кредит уже погашен" }.accrued(now)
    val due = loan.due()
    val payment = if (amount == null) due else requireNotNull(amount.chips()) { "Введите целую положительную сумму" }
    requirePlay(payment <= due, "Платёж превышает долг")
    requirePlay(payment <= state.wallet.balance.bi(), "Недостаточно фишек")
    val remaining = if (payment == due) null
        else loan.copy(ceiling = (loan.limit() - payment.toBigDecimal()).toPlainString(), principal = (loan.principal.toBigDecimal() - payment.toBigDecimal()).stripTrailingZeros().toPlainString())
    return state.copy(
        wallet = state.wallet.copy(balance = (state.wallet.balance.bi() - payment).toString()),
        loans = state.loans.mapNotNull { if (it.slot == slot) remaining else it }
    )
}

interface SaveFile {
    fun read(): String?
    fun write(value: String)
}

class Personal(private val file: SaveFile, private val games: Games = Games(), private val date: () -> java.time.LocalDate = { java.time.LocalDate.now() }) {
    var state: PersonalState = file.read()?.let { Json.decodeFromString<PersonalState>(it) } ?: PersonalState()
        private set

    @Synchronized
    fun restore(encoded: String, refresh: Boolean = false): PersonalState {
        requirePlay(!state.hasHeldRounds(), "Сначала завершите все активные раунды")
        val imported = decodeBackup(encoded)
        val latest = listOfNotNull(state.prize, imported.prize).maxByOrNull { it.day }
        val source = imported.copy(prize = latest)
        val today = date()
        val restored = if (refresh) source.copy(daily = source.daily.advance(today), career = source.career.current(today)) else source
        file.write(Json.encodeToString(PersonalState.serializer(), restored))
        state = restored
        return restored
    }

    @Synchronized
    private fun update(operation: (PersonalState) -> PersonalState): PersonalState {
        val changed = operation(state)
        val today = date()
        val campaign = changed.daily.advance(today)
        val day = campaign.latestDay
        val daily = if (day < 30) campaign.copy(days = campaign.days +
            (day to (campaign.days[day] ?: MissionProgress()).record(state.wallet, changed.wallet))) else campaign
        val statistics = changed.statistics.record(state.wallet, changed.wallet)
            .record(state.rise.wallet, changed.rise.wallet)
        val records = changed.wallet.recordsSince(state.wallet, false) +
            changed.rise.wallet.recordsSince(state.rise.wallet, true)
        val history = if (records.isEmpty()) state.history else (records + state.history).take(50)
        fun victories(before: Wallet, after: Wallet) = after.outcomes.filter {
            it.number > before.roundsPlayed && !it.cancelled && it.stake.isNotEmpty() && it.paid.bi() > it.stake.bi()
        }
        val highlights = if (records.isEmpty()) state.highlights else
            (state.highlights + victories(state.wallet, changed.wallet) + victories(state.rise.wallet, changed.rise.wallet))
                .sortedByDescending { it.paid.bi() - it.stake.bi() }.take(10)
        val next = changed.copy(history = history, career = changed.career.current(today).record(records),
            highlights = highlights, missions = changed.missions.record(state.wallet, changed.wallet), daily = daily, statistics = statistics)
        if (next != state) {
            file.write(Json.encodeToString(PersonalState.serializer(), next))
            state = next
        }
        return state
    }

    fun play(move: Move, now: Long) = update { it.copy(wallet = games.play(it.wallet, move, now)) }
    fun tick(now: Long) = update { it.copy(wallet = games.tick(it.wallet, now)) }

    fun startRise() = update { it.copy(rise = it.rise.start()) }

    fun abandonRise() = update { current ->
        requirePlay(current.rise.status == "active", "Нет активной попытки")
        current.copy(rise = current.rise.copy(wallet = games.cancel(current.rise.wallet), status = "abandoned"))
    }

    fun playRise(move: Move, now: Long) = update { current ->
        requirePlay(current.rise.status == "active", "Начните новую попытку")
        current.copy(rise = current.rise.advance(games.play(current.rise.wallet, move, now)))
    }

    fun tickRise(now: Long) = update { current ->
        if (current.rise.status == "active") current.copy(rise = current.rise.advance(games.tick(current.rise.wallet, now)))
        else current
    }

    fun improve(kind: String, index: Int) = update { it.improve(kind, index, date()) }

    fun refreshDaily() = update { it }

    fun claimAll() = update { current ->
        val eligible = current.availableRewards()
        requirePlay(eligible.isNotEmpty(), "Нет доступных наград")
        eligible.fold(current) { state, mission -> state.collect(mission) }
    }

    fun claimMission(id: String) = update { current ->
        val eligible = current.availableRewards().find { it.id == id }
        current.collect(requireNotNull(eligible) { "Награда недоступна или уже получена" })
    }

    private fun PersonalState.collect(mission: Mission): PersonalState {
        val id = mission.id
        val paid = wallet.copy(balance = (wallet.balance.bi() + mission.reward.toBigInteger()).toString())
        if (!id.startsWith("daily_")) return copy(wallet = paid, missions = missions.copy(claimed = missions.claimed + id))
        val day = id.split('_')[1].toInt()
        val progress = daily.days.getValue(day)
        return copy(wallet = paid, daily = daily.copy(days = daily.days +
            (day to progress.copy(claimed = progress.claimed + id))))
    }

    fun spinDaily() = update { current ->
        val today = date().toEpochDay()
        requirePlay(current.prize == null || current.prize.day < today, "Сегодня колесо уже вращалось")
        val prize = DailyPrize(today, dailyPrizes.random())
        val balance = current.wallet.balance.bi() + prize.amount.toBigInteger()
        current.copy(prize = prize, wallet = current.wallet.copy(balance = balance.toString()))
    }

    fun borrow(amount: String, now: Long) = update { creditBorrow(it, amount, now) }
    fun repay(slot: Int, amount: String?, now: Long) = update { creditRepay(it, slot, amount, now) }
}
