package ru.scarlet.table

import kotlinx.serialization.Serializable

@Serializable
data class MissionProgress(
    val rounds: Map<Game, Int> = emptyMap(),
    val wins: Map<Game, Int> = emptyMap(),
    val claimed: Set<String> = emptySet()
)

data class Mission(val id: String, val title: String, val description: String, val goal: Int, val reward: Int, val game: Game? = null, val victories: Boolean = false) {
    fun progress(state: MissionProgress): Int = when {
        id == "explorer" -> state.rounds.count { it.value > 0 }
        game != null -> (if (victories) state.wins else state.rounds)[game] ?: 0
        else -> state.rounds.values.sum()
    }.coerceAtMost(goal)
}

val missions = listOf(
    Mission("first", "Первый шаг", "Завершите 5 раундов", 5, 100),
    Mission("explorer", "Исследователь", "Завершите раунды в 5 разных играх", 5, 250),
    Mission("regular", "Завсегдатай", "Завершите 30 раундов", 30, 500)
) + Game.entries.map { game ->
    Mission("win_${game.name}", "Мастер · ${game.title}", "Завершите 3 раунда с выплатой выше ставки", 3, 150, game, true)
}

internal fun MissionProgress.record(before: Wallet, after: Wallet): MissionProgress {
    if (after.roundsPlayed <= before.roundsPlayed) return this
    var progress = this
    for (outcome in after.outcomes.filter { it.number > before.roundsPlayed && !it.cancelled }) {
        val game = outcome.game
        val completed = ((progress.rounds[game] ?: 0) + 1).coerceAtMost(30)
        val won = outcome.paid.bi() > outcome.stake.ifBlank { "0" }.bi()
        progress = progress.copy(
            rounds = progress.rounds + (game to completed),
            wins = if (won) progress.wins + (game to ((progress.wins[game] ?: 0) + 1).coerceAtMost(3)) else progress.wins
        )
    }
    return progress
}

@Serializable
data class DailyCampaign(
    val startDate: String = "",
    val latestDay: Int = 0,
    val days: Map<Int, MissionProgress> = emptyMap()
) {
    fun advance(date: java.time.LocalDate): DailyCampaign {
        if (startDate.isEmpty()) return copy(startDate = date.toString())
        val elapsed = java.time.temporal.ChronoUnit.DAYS.between(java.time.LocalDate.parse(startDate), date)
            .coerceIn(0, 30).toInt()
        return copy(latestDay = maxOf(latestDay, elapsed))
    }
}

internal fun dailyMissions(day: Int): List<Mission> {
    require(day in 0..29)
    val games = Game.entries
    val first = games[day % games.size]
    val second = games[(day + 5) % games.size]
    val level = day / 7
    return listOf(
        Mission("daily_${day}_rounds", "Разминка · день ${day + 1}", "Завершите ${5 + level} раундов", 5 + level, 80 + day * 5),
        Mission("daily_${day}_game", "Игра дня · ${first.title}", "Завершите ${3 + level} раунда в ${first.title}", 3 + level, 100 + day * 5, first),
        Mission("daily_${day}_win", "Точная игра · ${second.title}", "Получите выплату выше ставки в ${second.title}", 1, 120 + day * 5, second, true)
    )
}

internal fun PersonalState.availableRewards(): List<Mission> = buildList {
    fun include(list: List<Mission>, progress: MissionProgress) {
        addAll(list.filter { it.id !in progress.claimed && it.progress(progress) == it.goal })
    }
    include(ru.scarlet.table.missions, this@availableRewards.missions)
    for ((day, progress) in daily.days) {
        if (day in 0..29 && day <= daily.latestDay) include(dailyMissions(day), progress)
    }
}
