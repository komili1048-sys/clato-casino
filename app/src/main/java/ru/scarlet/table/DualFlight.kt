package ru.scarlet.table

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.Serializable
import java.math.BigInteger

@Serializable
data class SecondBet(val enabled: Boolean = false, val amount: String = "10", val target: String = "") : java.io.Serializable {
    fun valid(balance: BigInteger, first: BigInteger?): Boolean {
        if (!enabled) return true
        val extra = amount.chips() ?: return false
        return first != null && first + extra <= balance && (target.isBlank() || parseAutoCashTarget(target) != null)
    }
}

@Serializable
data class FlightPair(val first: String, val second: String, val target: Int?,
                      val exitA: Int? = null, val exitB: Int? = null) {
    fun paid() = amountAt(first, exitA) + amountAt(second, exitB)
    fun refund() = (if (exitA == null) first.bi() else zero) + (if (exitB == null) second.bi() else zero)
}

private fun amountAt(stake: String, exit: Int?) = stake.bi() * (exit ?: 0).toBigInteger() / 100.toBigInteger()

internal fun resolvePair(wallet: Wallet, round: Round, now: Long, manual: String = ""): Wallet {
    val pair = checkNotNull(round.pair)
    val ended = flightEnds(round, now)
    fun exit(old: Int?, goal: Int?, action: String): Int? = when {
        old != null -> old
        goal != null && goal < round.crashAt && flightReached(round, now, goal) -> goal
        ended -> 0
        manual == action -> flightMultiplier(round, now)
        else -> null
    }
    val updated = pair.copy(exitA = exit(pair.exitA, round.autoCashAt, "cash"), exitB = exit(pair.exitB, pair.target, "cash2"))
    if (updated == pair) return wallet
    val credited = wallet.copy(balance = (wallet.balance.bi() + updated.paid() - pair.paid()).toString())
    val a = updated.exitA
    val b = updated.exitB
    if (a == null || b == null) return credited.withRound(round.copy(pair = updated))
    val end = if (minOf(a,b) == 0) round.crashAt else maxOf(a,b)
    val result = Outcome(Game.CRASH, "A · ${formatMultiplier(a)}×   B · ${formatMultiplier(b)}×",
        updated.paid().toString(), listOf(end), wallet.roundsPlayed + 1, round.stake,
        pick = "dual", marks = listOf(round.trajectorySeed))
    return credited.copy(rounds = credited.rounds.filterNot { it.game == Game.CRASH },
        roundsPlayed = result.number, outcomes = listOf(result) + credited.outcomes.filterNot { it.game == Game.CRASH },
        crashHistory = (listOf(round.crashAt) + wallet.crashHistory).take(20))
}

@Composable
internal fun CrashHistory(history: List<Int>) {
    if (history.isEmpty()) return
    Caption("ПОСЛЕДНИЕ ПОЛЁТЫ · ${history.size}/20")
    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        items(history) { Text(formatMultiplier(it) + "×", color = if (it >= 200) ActiveGold else Muted) }
    }
}

@Composable
internal fun CrashOptions(balance: BigInteger, enabled: Boolean, config: SecondBet, update: (SecondBet) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Вторая ставка", Modifier.weight(1f), color = Paper)
        Switch(config.enabled, { update(config.copy(enabled = it)) }, enabled = enabled)
    }
    if (config.enabled) {
        Input(config.amount, { update(config.copy(amount = it)) }, "Ставка B", enabled = enabled)
        Input(config.target, { update(config.copy(target = it)) }, "Автовывод B или пусто", KeyboardType.Decimal, enabled = enabled)
        Text("Один полёт, два независимых вывода. Общий лимит · ${balance.toString().prettyChips()}", color = Muted, fontSize = 13.sp)
    }
}

@Composable
internal fun CrashControls(round: Round, flight: IntState, frozen: Boolean, play: (Move) -> Unit) {
    val pair = round.pair
    @Composable fun bet(label: String, amount: String, auto: Int?, exit: Int?, kind: String) {
        val multiplier = exit ?: flight.intValue.coerceAtMost(auto ?: 10000)
        val paid = amountAt(amount, multiplier).toString().prettyChips()
        if (exit != null) Text("$label · зафиксировано $paid на ${formatMultiplier(exit)}×", color = Green)
        else {
            Primary(if (pair == null) "Забрать выигрыш" else "Забрать $label · $paid", !frozen) { play(Move(Game.CRASH, kind)) }
            if (pair == null) Text("Выплата при выводе сейчас · $paid фишек", color = Gold)
            if (auto != null) Text("Автовывод $label · ${formatMultiplier(auto)}×", color = Muted)
        }
    }
    bet("A", pair?.first ?: round.stake, round.autoCashAt, pair?.exitA, "cash")
    if (pair != null) bet("B", pair.second, pair.target, pair.exitB, "cash2")
}
