package ru.scarlet.table

import kotlinx.serialization.Serializable

internal const val RISE_START = "100"
internal const val RISE_GOAL = "10000"

@Serializable
data class RiseProgress(
    val wallet: Wallet = Wallet(balance = RISE_START),
    val status: String = "ready",
    val attempts: Int = 0,
    val victories: Int = 0,
    val bestBalance: String = "0"
) {
    fun start(): RiseProgress {
        requirePlay(status != "active", "Сначала завершите текущую попытку")
        return copy(wallet = Wallet(balance = RISE_START), status = "active", attempts = attempts + 1,
            bestBalance = bestBalance.bi().max(RISE_START.bi()).toString())
    }

    fun advance(next: Wallet): RiseProgress {
        val finished = next.rounds.isEmpty()
        val won = finished && next.balance.bi() >= RISE_GOAL.bi()
        val lost = finished && next.balance.bi().signum() == 0
        return copy(wallet = next,
            status = when { won -> "won"; lost -> "lost"; else -> "active" },
            victories = victories + if (won && status == "active") 1 else 0,
            bestBalance = bestBalance.bi().max(next.balance.bi()).toString())
    }
}
