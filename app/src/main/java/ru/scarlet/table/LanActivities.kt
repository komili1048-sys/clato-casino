package ru.scarlet.table

import kotlinx.serialization.Serializable
import java.math.BigInteger

@Serializable
data class LanRules(
    val games: Set<Game> = Game.entries.toSet(),
    val teams: Boolean = false,
    val credits: Boolean = true,
    val maxOpeningStake: String = "",
    val bettingSeconds: Int = 8
) {
    internal fun validated(): LanRules {
        requirePlay(games.isNotEmpty(), "Разрешите хотя бы одну игру")
        requirePlay(bettingSeconds in 5..30, "Время приёма общих ставок — от 5 до 30 секунд")
        val amount = if (maxOpeningStake.isEmpty()) "" else requireNotNull(maxOpeningStake.chips()) {
            "Введите положительный лимит ставки"
        }.toString()
        return copy(maxOpeningStake = amount)
    }

    internal fun checkGame(game: Game) = requirePlay(game in games, "Эта игра выключена правилами комнаты")

    internal fun checkStake(stake: BigInteger) {
        requirePlay(maxOpeningStake.isEmpty() || stake <= maxOpeningStake.bi(), "Ставка больше лимита комнаты")
    }

    internal fun checkOpeningMove(move: Move) {
        if (maxOpeningStake.isEmpty()) return
        if (move.game == Game.ROULETTE && move.rouletteBets.isNotEmpty()) {
            checkStake(move.rouletteBets.sumOf { wager ->
                requireNotNull(wager.amount.chips()) { "Введите положительные суммы ставок" }
            })
            return
        }

        val stake = move.amount.chips() ?: return
        val total = when (move.game) {
            Game.SLOTS -> {
                val lines = if (move.pick == SLOT_EXTENDED_PICK) extendedLines(move.marks) else slotPaylines.indices.toList()
                stake * lines.size.toBigInteger()
            }
            Game.PLINKO -> stake * (move.marks.firstOrNull() ?: 1).toBigInteger()
            Game.CRASH -> stake + (move.second?.takeIf { it.enabled }?.amount?.chips() ?: zero)
            else -> stake
        }
        checkStake(total)
    }
}

@Serializable
data class LanAction(
    val kind: String,
    val id: Long = 0,
    val game: Game? = null,
    val amount: String = "",
    val pick: String = "",
    val target: String = "",
    val team: Int = 0,
    val enabled: Boolean = false,
    val rules: LanRules? = null
)

@Serializable
data class LanSharedView(
    val id: Long,
    val game: Game,
    val status: String,
    val startsAt: Long,
    val players: Int,
    val flightSeed: Int = 0,
    val result: Int? = null,
    val stake: String? = null,
    val paid: String? = null,
    val ownMultiplier: Int? = null
)

@Serializable
data class LanDuelView(
    val id: Long,
    val from: String,
    val to: String,
    val stake: String,
    val expiresAt: Long,
    val fromRoll: Int? = null,
    val toRoll: Int? = null
)

@Serializable
data class LanNotice(val id: Long, val name: String, val avatar: Int, val text: String)

@Serializable
data class LanTeamStanding(val team: Int, val players: Int, val average: String)

@Serializable
data class LanExtrasView(
    val rules: LanRules = LanRules(),
    val shared: LanSharedView? = null,
    val duels: List<LanDuelView> = emptyList(),
    val notices: List<LanNotice> = emptyList(),
    val teams: List<LanTeamStanding> = emptyList(),
    val winningTeams: List<Int> = emptyList()
)

internal val lanAvatars = listOf("◆", "♠", "♥", "♣", "★", "✦", "●", "◎")
internal fun lanAvatar(index: Int) = lanAvatars.getOrElse(index) { lanAvatars.first() }
internal fun lanTeamName(team: Int) = when (team) {
    1 -> "Красная команда"
    2 -> "Синяя команда"
    else -> "Без команды"
}
internal val quickLanMessages = linkedMapOf(
    "hello" to "Привет!",
    "luck" to "Удачи!",
    "ready" to "Готов к игре",
    "nice" to "Хороший ход!",
    "again" to "Ещё раунд?",
    "wow" to "😮",
    "clap" to "👏",
    "fire" to "🔥"
)
internal val sharedRoulettePicks = linkedMapOf(
    "red" to "Красное", "black" to "Чёрное", "even" to "Чётное", "odd" to "Нечётное",
    "low" to "1–18", "high" to "19–36"
)

internal interface LanFunds {
    fun balance(token: String): BigInteger
    fun adjust(token: String, delta: BigInteger)
}

internal class LanActivities(private val chance: Chance = RandomChance()) {
    private data class Bet(
        val stake: BigInteger,
        val pick: String,
        val autoCashAt: Int?,
        var paid: BigInteger? = null,
        var multiplier: Int? = null
    )

    private data class SharedRound(
        val id: Long,
        val game: Game,
        val startsAt: Long,
        val result: Int,
        val seed: Int,
        val bets: MutableMap<String, Bet> = linkedMapOf(),
        var closed: Boolean = false,
        var cancelled: Boolean = false
    ) {
        fun flight() =
            Round(Game.CRASH, "1", started = startsAt, crashAt = result, flightSeed = seed)
    }

    private data class Duel(
        val id: Long,
        val fromToken: String,
        val toToken: String,
        val view: LanDuelView
    ) {
        fun includes(token: String) = fromToken == token || toToken == token
    }

    private var nextId = 1L
    private var shared: SharedRound? = null
    private val duels = linkedMapOf<Long, Duel>()
    private val notices = ArrayDeque<LanNotice>()
    private val lastNotice = mutableMapOf<String, Long>()

    fun openShared(game: Game, now: Long, rules: LanRules) {
        requirePlay(game == Game.CRASH || game == Game.ROULETTE, "Нет общего режима для этой игры")
        rules.checkGame(game)
        requirePlay(shared?.closed != false, "Сначала завершите общий раунд")
        val result = if (game == Game.CRASH) (97 / (1 - chance.fraction())).toInt().coerceIn(100, 10000)
            else chance.int(37)
        val seed = if (game == Game.CRASH) chance.int(Int.MAX_VALUE) else 0
        shared = SharedRound(nextId++, game, now + rules.bettingSeconds * 1000L, result, seed)
    }

    fun bet(action: LanAction, player: String, now: Long, rules: LanRules, funds: LanFunds) {
        val round = requireNotNull(shared) { "Ведущий ещё не открыл раунд" }
        requirePlay(round.id == action.id && !round.closed && now < round.startsAt, "Приём ставок окончен")
        requirePlay(player !in round.bets, "Ваша ставка уже принята")
        val stake = requireNotNull(action.amount.chips()) { "Введите положительную ставку" }
        rules.checkStake(stake)
        val auto = if (round.game == Game.CRASH && action.pick.isNotBlank()) {
            requireNotNull(parseAutoCashTarget(action.pick)) { "Цель автовывода — от 1,01× до 99,99×" }
        } else null
        if (round.game == Game.ROULETTE) requirePlay(action.pick in sharedRoulettePicks ||
            action.pick.toIntOrNull()?.let { it in 0..36 } == true, "Выберите исход рулетки")
        requirePlay(stake <= funds.balance(player), "Недостаточно фишек")
        funds.adjust(player, stake.negate())
        round.bets[player] = Bet(stake, action.pick, auto)
    }

    fun cash(action: LanAction, player: String, now: Long, funds: LanFunds) {
        val round = requireNotNull(shared) { "Нет общего полёта" }
        requirePlay(round.id == action.id && round.game == Game.CRASH && now >= round.startsAt,
            "Нет активного общего полёта")
        val bet = requireNotNull(round.bets[player]) { "Вы не поставили на этот полёт" }
        if (bet.paid != null && bet.multiplier != null) return
        requirePlay(!round.closed && bet.paid == null, "Полёт завершён")
        payFlight(player, bet, flightMultiplier(round.flight(), now), funds)
    }

    private fun payFlight(token: String, bet: Bet, multiplier: Int, funds: LanFunds) {
        val paid = bet.stake * multiplier.toBigInteger() / 100.toBigInteger()
        funds.adjust(token, paid)
        bet.paid = paid
        bet.multiplier = multiplier
    }

    private fun rouletteFactor(pick: String, result: Int): Int = when (pick) {
        "red" -> if (result in redNumbers) 2 else 0
        "black" -> if (result != 0 && result !in redNumbers) 2 else 0
        "even" -> if (result != 0 && result % 2 == 0) 2 else 0
        "odd" -> if (result % 2 == 1) 2 else 0
        "low" -> if (result in 1..18) 2 else 0
        "high" -> if (result in 19..36) 2 else 0
        else -> if (pick.toIntOrNull() == result) 36 else 0
    }

    fun advance(now: Long, funds: LanFunds) {
        duels.entries.removeAll { (_, duel) -> duel.view.expiresAt <= now }
        val round = shared ?: return
        if (round.closed || now < round.startsAt) return
        if (round.game == Game.ROULETTE) {
            round.bets.forEach { (token, bet) ->
                val paid = bet.stake * rouletteFactor(bet.pick, round.result).toBigInteger()
                funds.adjust(token, paid)
                bet.paid = paid
            }
            round.closed = true
            return
        }
        val crashed = flightEnds(round.flight(), now)
        round.bets.forEach { (token, bet) ->
            if (bet.paid != null) return@forEach
            val auto = bet.autoCashAt
            if (auto != null && auto < round.result && flightReached(round.flight(), now, auto)) {
                payFlight(token, bet, auto, funds)
            } else if (crashed) bet.paid = zero
        }
        if (crashed) round.closed = true
    }

    fun cancel(funds: LanFunds) {
        duels.entries.removeAll { (_, duel) -> duel.view.fromRoll == null }
        val round = shared ?: return
        if (round.closed) return
        round.bets.forEach { (token, bet) ->
            if (bet.paid == null) {
                funds.adjust(token, bet.stake)
                bet.paid = bet.stake
            }
        }
        round.cancelled = true
        round.closed = true
    }

    fun offerDuel(
        fromToken: String, fromName: String, toToken: String, toName: String,
        amount: String, now: Long, rules: LanRules, funds: LanFunds
    ) {
        requirePlay(fromToken != toToken, "Выберите другого участника")
        rules.checkGame(Game.DICE)
        val stake = requireNotNull(amount.chips()) { "Введите положительную ставку дуэли" }
        rules.checkStake(stake)
        requirePlay(stake <= funds.balance(fromToken), "У вас недостаточно фишек")
        requirePlay(stake <= funds.balance(toToken), "У соперника недостаточно фишек")
        requirePlay(duels.values.none { it.view.fromRoll == null && (it.includes(fromToken) || it.includes(toToken)) },
            "У одного из игроков уже есть приглашение")
        val id = nextId++
        duels[id] = Duel(id, fromToken, toToken, LanDuelView(id, fromName, toName, stake.toString(), now + 30_000))
    }

    fun answerDuel(id: Long, token: String, accept: Boolean, now: Long, funds: LanFunds) {
        val duel = requireNotNull(duels[id]) { "Приглашение истекло" }
        requirePlay(duel.toToken == token && duel.view.fromRoll == null, "Это приглашение нельзя принять")
        if (!accept) { duels.remove(id); return }
        val stake = duel.view.stake.bi()
        requirePlay(stake <= funds.balance(duel.fromToken) && stake <= funds.balance(duel.toToken),
            "Фишек недостаточно для дуэли")
        val fromRoll = chance.int(100) + 1
        val toRoll = chance.int(100) + 1
        val comparison = fromRoll.compareTo(toRoll)
        if (comparison != 0) {
            val loser = if (comparison < 0) duel.fromToken else duel.toToken
            val winner = if (comparison > 0) duel.fromToken else duel.toToken
            funds.adjust(loser, stake.negate())
            funds.adjust(winner, stake)
        }
        duels[id] = duel.copy(view = duel.view.copy(fromRoll = fromRoll, toRoll = toRoll, expiresAt = now + 20_000))
    }

    fun announce(token: String, name: String, avatar: Int, key: String, now: Long) {
        val text = requireNotNull(quickLanMessages[key]) { "Неизвестное быстрое сообщение" }
        val previous = lastNotice[token]
        requirePlay(previous == null || now - previous >= 800, "Подождите перед следующим сообщением")
        lastNotice[token] = now
        notices.addLast(LanNotice(nextId++, name, avatar, text))
        if (notices.size > 12) notices.removeFirst()
    }

    fun leaveLobby(token: String) { lastNotice.remove(token) }

    fun view(token: String, now: Long, rules: LanRules) = LanExtrasView(
        rules = rules,
        shared = shared?.let { round ->
            val bet = round.bets[token]
            val status = when {
                round.cancelled -> "cancelled"
                round.closed -> "settled"
                now < round.startsAt -> "betting"
                else -> "running"
            }
            LanSharedView(round.id, round.game, status, round.startsAt, round.bets.size, round.seed,
                round.result.takeIf { round.closed && !round.cancelled }, bet?.stake?.toString(),
                bet?.paid?.toString(), bet?.multiplier)
        },
        duels = duels.values.filter { it.includes(token) }.map(Duel::view),
        notices = notices.toList()
    )
}
