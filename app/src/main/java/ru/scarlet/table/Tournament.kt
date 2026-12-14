package ru.scarlet.table

import kotlinx.serialization.Serializable
import java.math.BigDecimal
import java.math.BigInteger
import java.math.RoundingMode
import java.util.UUID

@Serializable
data class Standing(val name: String, val balance: String, val avatar: Int = 0, val team: Int = 0)

@Serializable
data class MatchView(
    val room: String, val phase: String, val minutes: Int, val starting: String,
    val roster: List<Standing>, val name: String, val token: String, val next: Long,
    val serverTime: Long, val deadline: Long = 0, val wallet: Wallet? = null, val winners: List<String> = emptyList(),
    val loans: List<Loan> = emptyList(), val extras: LanExtrasView = LanExtrasView(), val poker: LanPokerView? = null
)

@Serializable
data class CreditAction(val amount: String? = null, val slot: Int? = null)

@Serializable
data class Request(
    val op: String, val name: String = "", val token: String = "",
    val sequence: Long = 0, val move: Move? = null, val credit: CreditAction? = null,
    val avatar: Int = 0, val extra: LanAction? = null, val poker: LanPokerAction? = null
)

@Serializable
data class Reply(val view: MatchView? = null, val error: String? = null)

class Tournament(
    hostName: String,
    private val games: Games = Games(),
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 }
) {
    private data class Member(
        val name: String, var avatar: Int = 0, var team: Int = 0,
        var state: PersonalState = PersonalState(), var next: Long = 1, var error: String? = null
    )

    val room = UUID.randomUUID().toString()
    val hostToken = UUID.randomUUID().toString()
    private val members = linkedMapOf(hostToken to Member(cleanName(hostName)))
    private var minutes = 10
    private var starting = "1000"
    private var phase = "lobby"
    private var deadline = 0L
    private var closedAt: Long? = null
    private var rules = LanRules()
    private val activities = LanActivities()
    private val pokerTable = LanPokerTable()
    private val funds = object : LanFunds {
        override fun balance(token: String): BigInteger = members.getValue(token).state.wallet.balance.bi()

        override fun adjust(token: String, delta: BigInteger) {
            val member = members.getValue(token)
            val state = member.state
            val balance = state.wallet.balance.bi() + delta
            requirePlay(balance >= zero, "Недостаточно фишек")
            member.state = state.copy(wallet = state.wallet.copy(balance = balance.toString()))
        }
    }

    @Synchronized
    fun setHostAvatar(index: Int) {
        requirePlay(index in lanAvatars.indices, "Выберите аватар")
        members.getValue(hostToken).avatar = index
    }

    private fun cleanName(name: String): String = name.trim().also {
        requirePlay(it.isNotEmpty() && it.length <= 24 && it.none(Char::isISOControl), "Имя должно содержать от 1 до 24 символов")
    }

    @Synchronized
    fun configure(duration: Int, chips: String) {
        requirePlay(phase == "lobby", "Матч уже начался")
        requirePlay(duration > 0, "Введите положительную длительность в минутах")
        val balance = requireNotNull(chips.chips()) { "Введите положительный стартовый баланс" }
        minutes = duration
        starting = balance.toString()
    }

    @Synchronized
    fun start(): MatchView {
        requirePlay(phase == "lobby" && members.size in 2..8, "Для старта нужны от 2 до 8 игроков")
        val now = clock()
        if (rules.teams) assignTeams()
        members.values.forEach { it.state = PersonalState(wallet = Wallet(starting)) }
        deadline = now + minutes * Loan.MINUTE
        phase = "active"
        return snapshot(hostToken, now)
    }

    private fun assignTeams() {
        val counts = IntArray(3)
        members.values.filter { it.team != 0 }.forEach { counts[it.team]++ }
        val assignments = members.values.filter { it.team == 0 }.map { member ->
            val team = if (counts[1] <= counts[2]) 1 else 2
            counts[team]++
            member to team
        }
        requirePlay(counts[1] > 0 && counts[2] > 0, "В каждой команде нужен хотя бы один игрок")
        assignments.forEach { (member, team) -> member.team = team }
    }

    @Synchronized
    fun stop() {
        val now = clock()
        advance(now)
        if (phase == "active" || phase == "lobby") finishMatch("cancelled", now)
    }

    @Synchronized
    fun listing(): RoomListing? = if (phase == "lobby")
        RoomListing(room, members.getValue(hostToken).name, members.size) else null

    @Synchronized
    fun handle(request: Request): Reply {
        val now = clock()
        advance(now)
        if (request.op in listOf("join", "join-v2", "join-v3", "join-v4", "join-v5", "join-v6", "join-v7", "join-v8")) {
            return Reply(error = "Для этой комнаты нужна версия 4.2 или новее")
        }
        if (request.op == JOIN_ROOM) {
            if (request.token in members) return Reply(snapshot(request.token, now))
            return try {
                requirePlay(phase == "lobby", "Подключение доступно только из лобби")
                requirePlay(members.size < 8, "В комнате уже восемь игроков")
                val name = cleanName(request.name)
                requirePlay(members.values.none { it.name.equals(name, true) }, "Это имя уже занято")
                val token = request.token
                requirePlay(runCatching { UUID.fromString(token).toString() == token }.getOrDefault(false), "Недействительный ключ игрока")
                requirePlay(request.avatar in lanAvatars.indices, "Выберите аватар")
                members[token] = Member(name, avatar = request.avatar)
                Reply(snapshot(token, now))
            } catch (e: IllegalArgumentException) { Reply(error = e.message) }
        }
        val member = members[request.token] ?: return Reply(error = "Место игрока в этой комнате не найдено")
        if (request.op == "leave") {
            if (phase == "lobby" && request.token != hostToken) {
                members.remove(request.token)
                activities.leaveLobby(request.token)
            }
            return Reply()
        }
        if (request.op == "poll") return Reply(snapshot(request.token, now))
        if (request.op !in setOf("move", "credit", "extra", "poker")) return Reply(error = "Неизвестное действие комнаты")
        if (request.sequence <= 0 || request.sequence > member.next) {
            return Reply(snapshot(request.token, now), "Порядок действий нарушен")
        }
        if (request.sequence < member.next) return Reply(snapshot(request.token, now),
            if (request.sequence == member.next - 1) member.error else null)
        member.error = try {
            val token = request.token
            val state = member.state
            when (request.op) {
                "move" -> {
                    requireActive()
                    val move = requireNotNull(request.move) { "Действие отсутствует" }
                    rules.checkGame(move.game)
                    if (move.kind == "start") rules.checkOpeningMove(move)
                    member.state = state.copy(wallet = games.play(state.wallet, move, now))
                }
                "credit" -> {
                    requireActive()
                    requirePlay(rules.credits, "Кредиты выключены правилами комнаты")
                    val action = requireNotNull(request.credit) { "Кредитное действие отсутствует" }
                    val slot = action.slot
                    member.state = if (slot == null) creditBorrow(state, action.amount.orEmpty(), now)
                    else creditRepay(state, slot, action.amount, now)
                }
                "poker" -> {
                    requireActive()
                    rules.checkGame(Game.POKER)
                    val action = requireNotNull(request.poker) { "Действие за столом отсутствует" }
                    if (action.kind == "sit") action.amount.chips()?.let(rules::checkStake)
                    pokerTable.action(action, token, member.name, now, funds)
                }
                "extra" -> extra(requireNotNull(request.extra) { "Действие отсутствует" }, token, member, now)
            }
            null
        } catch (e: IllegalArgumentException) { e.message }
        member.next++
        return Reply(snapshot(request.token, now), member.error)
    }

    private fun requireActive() = requirePlay(phase == "active", "Матч завершён или ещё не начался")

    private fun extra(action: LanAction, token: String, member: Member, now: Long) {
        when (action.kind) {
            "rules" -> {
                requirePlay(token == hostToken && phase == "lobby", "Правила меняет ведущий до начала матча")
                rules = requireNotNull(action.rules) { "Правила отсутствуют" }.validated()
            }
            "team" -> {
                requirePlay(phase == "lobby" && rules.teams, "Команду можно выбрать до начала командного матча")
                requirePlay(action.team in 0..2, "Выберите красную или синюю команду")
                member.team = action.team
            }
            "notice" -> {
                requirePlay(phase == "lobby" || phase == "active", "Комната закрыта")
                activities.announce(token, member.name, member.avatar, action.pick, now)
            }
            "shared-open" -> {
                requireActive()
                requirePlay(token == hostToken, "Общий раунд открывает ведущий")
                requirePlay(deadline - now > rules.bettingSeconds * 1000L, "До конца матча не хватит времени принять ставки")
                activities.openShared(requireNotNull(action.game) { "Выберите общую игру" }, now, rules)
            }
            "shared-bet" -> { requireActive(); activities.bet(action, token, now, rules, funds) }
            "shared-cash" -> { requireActive(); activities.cash(action, token, now, funds) }
            "duel-offer" -> {
                requireActive()
                val opponent = requireNotNull(members.entries.find { it.value.name == action.target }) {
                    "Участник не найден"
                }
                activities.offerDuel(token, member.name, opponent.key, opponent.value.name, action.amount, now, rules, funds)
            }
            "duel-answer" -> { requireActive(); activities.answerDuel(action.id, token, action.enabled, now, funds) }
            else -> throw IllegalArgumentException("Неизвестное действие комнаты")
        }
    }

    private fun advance(now: Long) {
        if (phase != "active") return
        val reachedDeadline = now >= deadline
        val tickAt = if (reachedDeadline) deadline - 1 else now
        members.values.forEach { member -> tick(member, tickAt) }
        activities.advance(tickAt, funds)
        pokerTable.advance(tickAt, funds)
        if (reachedDeadline) finishMatch("ended", deadline)
    }

    private fun tick(member: Member, now: Long) {
        val state = member.state
        val wallet = games.tick(state.wallet, now)
        if (wallet !== state.wallet) member.state = state.copy(wallet = wallet)
    }

    private fun finishMatch(terminalPhase: String, now: Long) {
        members.values.forEach { member ->
            val state = member.state
            if (state.wallet.rounds.isNotEmpty()) member.state = state.copy(wallet = games.cancel(state.wallet))
        }
        activities.cancel(funds)
        pokerTable.cancel(funds)
        phase = terminalPhase
        closedAt = now
    }

    private fun snapshot(token: String, now: Long): MatchView {
        val member = members.getValue(token)
        val roster = members.values.map { player ->
            val balance = if (phase == "lobby") starting.bi() else {
                val debt = player.state.loans.sumOf { it.accrued(closedAt ?: now).due() }
                player.state.wallet.balance.bi() - debt
            }
            Standing(player.name, balance.toString(), player.avatar, player.team.takeIf { rules.teams } ?: 0)
        }.sortedByDescending { it.balance.bi() }
        val groups = if (rules.teams) roster.filter { it.team != 0 }.groupBy { it.team } else emptyMap()
        val teams = groups.map { (team, players) ->
            val sum = players.sumOf { it.balance.bi() }
            val average = sum.toBigDecimal().divide(BigDecimal.valueOf(players.size.toLong()), 2, RoundingMode.HALF_UP)
            TeamScore(team, sum, players.size, average.stripTrailingZeros().toPlainString().replace('.', ','))
        }.sortedWith { a, b -> b.compareTo(a) }
        val winningTeams = if (phase == "ended") teams.takeWhile { it.compareTo(teams.first()) == 0 }.map { it.team }
            else emptyList()
        val result = if (phase != "ended") emptyList()
            else if (rules.teams) roster.filter { it.team in winningTeams }.map { it.name }
            else roster.filter { it.balance == roster.first().balance }.map { it.name }
        val extras = activities.view(token, closedAt ?: now, rules).copy(
            teams = teams.map { LanTeamStanding(it.team, it.players, it.average) }, winningTeams = winningTeams
        )
        return MatchView(room, phase, minutes, starting, roster, member.name, token, member.next, now, deadline,
            member.state.wallet.publicView().takeUnless { phase == "lobby" }, result, member.state.loans,
            extras, pokerTable.view(token))
    }

    private data class TeamScore(val team: Int, val total: BigInteger, val players: Int, val average: String) : Comparable<TeamScore> {
        override fun compareTo(other: TeamScore): Int = (total * other.players.toBigInteger())
            .compareTo(other.total * players.toBigInteger())
    }

    private fun Wallet.publicView() = copy(rounds = rounds.map { r ->
        r.copy(deck = emptyList(), crashAt = 100, house = r.house.take(1), poker = r.poker?.let { table ->
            table.copy(board = table.board.take(table.visible), seats = table.seats.mapIndexed { i, seat ->
                if (i == 0) seat else seat.copy(hole = emptyList())
            })
        })
    })
}
