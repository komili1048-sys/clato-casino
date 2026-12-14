package ru.scarlet.table

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import kotlinx.serialization.Serializable
import java.security.SecureRandom

@Serializable
data class LanPokerAction(val kind: String, val amount: String = "")

@Serializable
data class LanPokerView(val names: List<String>, val seat: Int, val buy: String,
    val table: PokerTable?, val deadline: Long)

internal class LanPokerTable {
    private val players = linkedMapOf<String, String>()
    private var buy = "0"
    private var table: PokerTable? = null
    private var deadline = 0L
    private var button = 0

    fun view(token: String): LanPokerView? {
        if (players.isEmpty()) return null
        val own = players.keys.indexOf(token)
        val safe = table?.let { t ->
            val showdown = t.done && t.seats.count { !it.folded } > 1
            t.copy(board = t.board.take(t.visible), seats = t.seats.mapIndexed { i, seat ->
                if (i == own || showdown && !seat.folded) seat else seat.copy(hole = emptyList())
            })
        }
        return LanPokerView(players.values.toList(), own, buy, safe, deadline)
    }

    fun action(action: LanPokerAction, token: String, name: String, now: Long, balances: LanFunds) {
        val t = table
        if (t != null && !t.done) {
            requirePlay(players.keys.indexOf(token) == t.pending.first(), "Сейчас ход другого игрока")
            val target = if (action.kind == "raise") requireNotNull(action.amount.chips()) { "Введите сумму рейза" } else zero
            step(Poker.apply(t, t.pending.first(), action.kind, target, players.values.toList()), now, balances)
            return
        }
        when (action.kind) {
            "sit" -> {
                val cost = requireNotNull(action.amount.chips()) { "Введите стек" }
                requirePlay(cost >= 20.toBigInteger() && cost <= balances.balance(token), "Нужно от 20 фишек в пределах баланса")
                if (t?.done == true) { players.clear(); table = null }
                requirePlay(players.isEmpty() || buy == cost.toString(), "За столом другой стек")
                requirePlay(players.size < 8 && token !in players, "Место недоступно")
                buy = cost.toString()
                players[token] = name
                balances.adjust(token, -cost)
                deadline = now + 60_000
            }
            "leave" -> {
                requirePlay(t == null && players.remove(token) != null, "Нет места за столом")
                balances.adjust(token, buy.bi())
            }
            "start" -> {
                requirePlay(t == null && token in players && players.size >= 2, "Нужно минимум два участника")
                val order = players.entries.map { it.key to it.value }
                val n = order.size
                players.clear()
                repeat(n) { players += order[(it + button) % n] }
                button = (button + 1) % n
                val deck = (0..51).toMutableList()
                java.util.Collections.shuffle(deck, SecureRandom())
                val sb = if (n == 2) 0 else 1
                val bb = (sb + 1) % n
                val big = buy.bi() / 10.toBigInteger()
                val seats = List(n) { i ->
                    val blind = when (i) { sb -> big / 2.toBigInteger(); bb -> big; else -> zero }
                    PokerSeat((buy.bi() - blind).toString(), listOf(deck[i],deck[i+n]),
                        total = blind.toString(), street = blind.toString())
                }
                table = PokerTable(seats, deck.takeLast(5), big.toString(), pending = List(n) { (bb + 1 + it) % n })
                deadline = now + 25_000
            }
            else -> throw IllegalArgumentException("Раздача ещё не началась")
        }
    }

    private fun step(t: PokerTable, now: Long, balances: LanFunds) {
        val names = players.values.toList()
        val live = t.seats.indices.filter { !t.seats[it].folded && t.seats[it].stack.bi() > zero }
        val waiting = t.pending.filter { it in live && (live.size > 1 || t.seats[it].street.bi() < t.price.bi()) }
        val result = when {
            t.seats.count { !it.folded } == 1 -> Poker.settle(t, names)
            waiting.isNotEmpty() -> t.copy(pending = waiting)
            t.visible == 5 || live.size <= 1 -> Poker.settle(t.copy(visible = 5), names)
            else -> t.copy(visible = maxOf(3, t.visible + 1), price = "0", raiseSize = t.blind,
                seats = t.seats.map { it.copy(street = "0", actedAt = null) },
                pending = live.sortedBy { if (it == 0) live.size + t.seats.size else it })
        }
        table = result
        deadline = now + 25_000
        if (result.done) players.keys.forEachIndexed { i, key -> balances.adjust(key, result.seats[i].stack.bi()) }
    }

    fun advance(now: Long, balances: LanFunds) {
        if (now < deadline || players.isEmpty()) return
        val t = table ?: return cancel(balances)
        if (!t.done) step(Poker.apply(t,t.pending.first(),"fold", names = players.values.toList()), now, balances)
    }

    fun cancel(balances: LanFunds) {
        if (table?.done != true) players.keys.forEach { balances.adjust(it, buy.bi()) }
        players.clear()
        table = null
    }
}

@Composable
internal fun LanPokerPanel(model: TableModel, match: MatchView) {
    val v = match.poker
    val t = v?.table
    var stake by remember { mutableStateOf("100") }
    var expanded by remember { mutableStateOf(false) }
    val ready = !model.disconnected && !model.awaiting
    fun send(kind: String, amount: String = "") = model.submitExtra(Request("poker", poker = LanPokerAction(kind,amount)))
    PanelBox {
        TextButton({ expanded = !expanded }) { Text("Холдем LAN · " + (v?.names?.size ?: 0) + "/8 " + if (expanded) "↑" else "↓") }
        if (!expanded) return@PanelBox
        if (v != null) {
            Caption("СТЕК · " + v.buy.prettyChips())
            v.names.forEachIndexed { i, name ->
                val s = t?.seats?.get(i)
                Text((if (t?.pending?.firstOrNull() == i) "→ " else "") + name +
                    (if (s == null) "" else " · " + s.stack.prettyChips() + (if (s.folded) " · пас" else " · вклад " + s.total.prettyChips()) + " " + cardsText(s.hole)))
            }
        }
        if (t != null) {
            Text("Банк " + t.seats.sumOf { it.total.bi() }.toString().prettyChips() + " · " + Poker.streets[t.visible], color = Gold)
            if (t.board.isNotEmpty()) Section(cardsText(t.board))
            Text(t.log, color = Muted)
        }
        when {
            v == null || t?.done == true || t == null && v.seat < 0 -> {
                if (v == null || t?.done == true) Input(stake, { stake = it }, "Стек от 20")
                Caption("Стек резервируется на одну раздачу. Если за минуту игра не начнётся, фишки вернутся.")
                Primary("Занять место",ready) { send("sit", if (v == null || t?.done == true) stake else v.buy) }
            }
            t == null -> {
                Primary("Сдать карты", ready && v.names.size >= 2) { send("start") }
                TextButton({ send("leave") },enabled = ready) { Text("Встать из-за стола") }
            }
            else -> {
                val i = t.pending.first()
                Text("Ходит " + v.names[i] + " · 25 секунд, затем пас")
                if (i == v.seat) {
                    val seat = t.seats[i]
                    val owed = t.price.bi() - seat.street.bi()
                    Primary(if (owed == zero) "Чек" else "Колл · " + owed.min(seat.stack.bi()).toString().prettyChips(),ready) { send(if (owed == zero) "check" else "call") }
                    val max = seat.stack.bi() + seat.street.bi()
                    if (Poker.mayRaise(t,i) && max > t.price.bi()) {
                        var raise by remember(t.price, t.visible) { mutableStateOf(t.minTarget().min(max).toString()) }
                        Input(raise, { raise = it }, "Рейз до · максимум ${max.toString().prettyChips()}")
                        Primary("Повысить", ready) { send("raise", raise) }
                    }
                    TextButton({ send("fold") },enabled = ready) { Text("Пас") }
                }
            }
        }
    }
}
