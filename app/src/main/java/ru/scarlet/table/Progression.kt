package ru.scarlet.table

import kotlinx.serialization.Serializable

@Serializable
data class GameStatistics(
    val rounds: Long = 0,
    val wins: Long = 0,
    val losses: Long = 0,
    val ties: Long = 0,
    val totalStaked: String = "0",
    val totalPaid: String = "0",
    val bestProfit: String = "0"
) {
    val netProfit: String get() = (totalPaid.bi() - totalStaked.bi()).toString()

    internal fun combine(other: GameStatistics) = GameStatistics(
        rounds = rounds + other.rounds,
        wins = wins + other.wins,
        losses = losses + other.losses,
        ties = ties + other.ties,
        totalStaked = (totalStaked.bi() + other.totalStaked.bi()).toString(),
        totalPaid = (totalPaid.bi() + other.totalPaid.bi()).toString(),
        bestProfit = bestProfit.bi().max(other.bestProfit.bi()).toString()
    )
}

@Serializable
data class PlayerStatistics(val perGame: Map<Game, GameStatistics> = emptyMap()) {
    val total: GameStatistics
        get() = perGame.values.fold(GameStatistics(), GameStatistics::combine)

    fun record(before: Wallet, after: Wallet): PlayerStatistics {
        if (after.roundsPlayed <= before.roundsPlayed) return this

        val updated = perGame.toMutableMap()
        for (outcome in after.outcomes) {
            if (outcome.cancelled || outcome.number <= before.roundsPlayed || outcome.number > after.roundsPlayed) continue
            val stake = outcome.stake.chips() ?: continue
            val paid = outcome.paid.toBigIntegerOrNull()?.takeIf { it.signum() >= 0 } ?: continue
            val profit = paid - stake
            val statistics = GameStatistics(
                rounds = 1,
                wins = if (profit.signum() > 0) 1 else 0,
                losses = if (profit.signum() < 0) 1 else 0,
                ties = if (profit.signum() == 0) 1 else 0,
                totalStaked = stake.toString(),
                totalPaid = paid.toString(),
                bestProfit = profit.max(zero).toString()
            )
            val previous = updated[outcome.game] ?: GameStatistics()
            updated[outcome.game] = previous.combine(statistics)
        }
        return if (updated == perGame) this else PlayerStatistics(updated)
    }
}

data class Achievement(
    val id: String,
    val title: String,
    val description: String,
    val mark: String,
    val unlocked: Boolean
)

fun achievements(
    stats: PlayerStatistics,
    riseBest: String,
    riseVictories: Int,
    completedMissions: Int
): List<Achievement> {
    val total = stats.total
    val gamesPlayed = stats.perGame.values.count { it.rounds > 0 }
    val peak = riseBest.toBigIntegerOrNull() ?: zero
    return listOf(
        Achievement("first_round", "Первая ставка", "Завершите первый раунд", "◆", total.rounds >= 1),
        Achievement("first_win", "Первая победа", "Получите выплату выше ставки", "★", total.wins >= 1),
        Achievement("ten_wins", "Десять побед", "Выиграйте 10 раундов", "✦", total.wins >= 10),
        Achievement("hundred_rounds", "Завсегдатай", "Завершите 100 раундов", "◉", total.rounds >= 100),
        Achievement("five_games", "Любопытный игрок", "Завершите раунд в 5 разных играх", "◎", gamesPlayed >= 5),
        Achievement("all_games", "Весь каталог", "Завершите хотя бы один раунд в каждой игре", "♣", gamesPlayed == Game.entries.size),
        Achievement("big_win", "Крупный выигрыш", "Получите 1 000 фишек чистой прибыли за раунд", "♠",
            total.bestProfit.bi() >= 1_000.toBigInteger()),
        Achievement("rise_victory", "Покоритель подъёма", "Успешно завершите «Подъём»", "↗", riseVictories >= 1),
        Achievement("rise_peak", "На высоте", "Достигните баланса 10 000 фишек в «Подъёме»", "▲",
            peak >= 10_000.toBigInteger()),
        Achievement("three_missions", "Всё по плану", "Завершите 3 миссии", "✓", completedMissions >= 3)
    )
}
