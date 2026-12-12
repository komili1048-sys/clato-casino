package ru.scarlet.table

import org.junit.Assert.*
import org.junit.Test
import java.math.BigInteger
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

class LanPokerTest {
    private class Ledger(tokens: List<String>) : LanFunds {
        private val wallets = tokens.associateWith { "1000".bi() }.toMutableMap()
        override fun balance(token: String): BigInteger = wallets.getValue(token)
        override fun adjust(token: String, delta: BigInteger) {
            val after = balance(token) + delta
            require(after >= zero)
            wallets[token] = after
        }
        fun total(): BigInteger = wallets.values.sumOf { it }
    }

    private class TableFixture(count: Int) {
        val players = (0 until count).map { "player-$it" }
        val observer = "observer"
        val funds = Ledger(players + observer)
        val poker = LanPokerTable()
        var time = 100L
        val hand: PokerTable get() = poker.view(observer)!!.table!!

        fun send(player: String, kind: String, amount: String = "") =
            poker.action(LanPokerAction(kind, amount), player, player, time, funds)

        fun reserve(player: String, amount: String = "100") = send(player, "sit", amount)

        fun start() {
            players.forEach { reserve(it) }
            send(players.first(), "start")
        }

        fun act(kind: String, amount: String = "") {
            val player = poker.view(observer)!!.names[hand.pending.first()]
            send(player, kind, amount)
        }
    }

    @Test fun seatsTwoThroughEightPostBlindsAndDoNotExposeUndealtCards() {
        for (count in 2..8) {
            val room = TableFixture(count)
            room.start()
            val view = room.poker.view(room.observer)!!
            val start = room.hand
            assertEquals(count, view.names.size)
            assertEquals(-1, view.seat)
            assertEquals(emptyList<Int>(), start.board)
            assertTrue(start.seats.all { it.hole.isEmpty() })
            for (player in room.players) {
                val own = room.poker.view(player)!!
                assertEquals(player, own.names[own.seat])
                assertEquals(2, own.table!!.seats[own.seat].hole.size)
                assertTrue(own.table.seats.filterIndexed { i, _ -> i != own.seat }.all { it.hole.isEmpty() })
                assertEquals("900".bi(), room.funds.balance(player))
            }
            val small = if (count == 2) 0 else 1
            val big = small + 1
            assertEquals("5", start.seats[small].street)
            assertEquals("10", start.seats[big].street)
            assertEquals((big + 1) % count, start.pending.first())
            assertEquals("15".bi(), start.seats.sumOf { it.total.bi() })
            assertEquals(100.toBigInteger() * count.toBigInteger(), start.seats.sumOf { it.total.bi() + it.stack.bi() })
            val hands = room.players.flatMap { token ->
                val own = room.poker.view(token)!!
                own.table!!.seats[own.seat].hole
            }
            assertEquals(2 * count, hands.toSet().size)
        }
    }

    @Test fun seatingChecksAmountAndCapacityBeforeTakingChips() {
        val room = TableFixture(9)
        val a = room.players.first()
        assertThrows(IllegalArgumentException::class.java) { room.reserve(a, "19") }
        assertThrows(IllegalArgumentException::class.java) { room.reserve(a, "1001") }
        room.reserve(a)
        assertThrows(IllegalArgumentException::class.java) { room.send(a, "start") }
        assertThrows(IllegalArgumentException::class.java) { room.reserve(a) }
        assertThrows(IllegalArgumentException::class.java) { room.reserve(room.players[1], "101") }
        room.players.drop(1).take(7).forEach { room.reserve(it) }
        assertThrows(IllegalArgumentException::class.java) { room.reserve(room.players.last()) }

        assertEquals(8, room.poker.view(room.observer)!!.names.size)
        assertEquals("1000".bi(), room.funds.balance(room.players.last()))
        assertEquals("900".bi(), room.funds.balance(a))
        room.send(a, "leave")
        assertEquals("1000".bi(), room.funds.balance(a))
        room.reserve(room.players.last())
        assertEquals(8, room.poker.view(room.observer)!!.names.size)
    }

    @Test fun raisesRespectTurnAndOpeningMinimumThenShowdownConservesWallets() {
        val room = TableFixture(2)
        val startTotal = room.funds.total()
        room.start()
        assertThrows(IllegalArgumentException::class.java) { room.send(room.players[1], "raise", "20") }
        assertThrows(IllegalArgumentException::class.java) { room.act("raise", "19") }
        room.act("raise", "20")
        assertEquals("20", room.hand.price)
        assertEquals("20", room.hand.seats.first().street)
        room.act("call")
        assertEquals(3, room.hand.board.size)
        assertEquals(3, room.hand.visible)
        assertEquals("40".bi(), room.hand.seats.sumOf { it.total.bi() })
        assertTrue(room.hand.seats.all { it.hole.isEmpty() })

        for (visible in listOf(3, 4, 5)) {
            assertEquals(visible, room.hand.visible)
            room.act("check")
            room.act("check")
        }
        val finished = room.hand
        assertTrue(finished.done)
        assertEquals(5, finished.board.size)
        assertEquals(2, finished.seats.count { it.hole.size == 2 })
        assertEquals(9, (finished.board + finished.seats.flatMap { it.hole }).toSet().size)
        assertEquals(startTotal, room.funds.total())
        room.poker.advance(room.time + 120_000, room.funds)
        room.poker.cancel(room.funds)
        assertEquals(startTotal, room.funds.total())
    }

    @Test fun missingTurnFoldsAtDeadlineAndMuckedCardsStayPrivate() {
        val room = TableFixture(2)
        val a = room.players.first()
        val b = room.players.last()
        room.start()
        val expires = room.poker.view(a)!!.deadline
        room.poker.advance(expires - 1, room.funds)
        assertFalse(room.hand.done)
        assertFalse(room.hand.seats.first().folded)
        room.poker.advance(expires, room.funds)
        assertTrue(room.hand.done)
        assertTrue(room.hand.seats.first().folded)
        assertTrue(room.hand.seats.all { it.hole.isEmpty() })
        assertTrue(room.poker.view(b)!!.table!!.seats.first().hole.isEmpty())
        assertEquals("995".bi(), room.funds.balance(a))
        assertEquals("1005".bi(), room.funds.balance(b))
        room.poker.advance(expires + 30_000, room.funds)
        assertEquals("1005".bi(), room.funds.balance(b))
    }

    @Test fun waitingTimeoutAndActiveCancellationRefundExactlyOnce() {
        val room = TableFixture(2)
        val a = room.players.first()
        room.reserve(a)
        val expires = room.poker.view(a)!!.deadline
        room.poker.advance(expires - 1, room.funds)
        assertEquals("900".bi(), room.funds.balance(a))
        room.poker.advance(expires, room.funds)
        assertNull(room.poker.view(a))
        assertEquals("1000".bi(), room.funds.balance(a))

        room.time = expires + 1
        room.start()
        room.act("raise", "20")
        room.poker.cancel(room.funds)
        room.poker.cancel(room.funds)
        assertNull(room.poker.view(a))
        room.players.forEach { assertEquals("1000".bi(), room.funds.balance(it)) }
    }

    @Test fun reconnectKeepsSeatCardsSequenceAndReservedBalance() {
        val now = AtomicLong(1000)
        val tournament = Tournament("Ведущий", clock = now::get)
        val guest = UUID.randomUUID().toString()
        RoomServer(tournament, port = 0, discoveryPort = null).use { server ->
            val client = RoomClient("127.0.0.1", server.port)
            val join = Request(JOIN_ROOM, "Гость", guest)
            assertNotNull(client.call(join).view)
            tournament.start()
            fun action(token: String, seq: Long, kind: String, amount: String = "") =
                Request("poker", token = token, sequence = seq, poker = LanPokerAction(kind, amount))

            val host = tournament.hostToken
            assertNull(tournament.handle(action(host, 1, "sit", "100")).error)
            val seat = action(guest, 1, "sit", "100")
            assertEquals("900", client.call(seat).view!!.wallet!!.balance)
            assertEquals("900", client.call(seat).view!!.wallet!!.balance)
            val start = client.call(action(guest, 2, "start")).view!!
            assertEquals(3L, start.next)
            val own = start.poker!!
            val ownTable = own.table!!
            assertEquals(2, ownTable.seats[own.seat].hole.size)
            assertTrue(ownTable.seats.filterIndexed { index, _ -> index != own.seat }.all { it.hole.isEmpty() })

            val rejoined = RoomClient("127.0.0.1", server.port).call(join).view!!
            assertEquals(start.token, rejoined.token)
            assertEquals(start.poker, rejoined.poker)
            assertEquals(start.next, rejoined.next)
            assertEquals("900", rejoined.wallet!!.balance)
        }
    }
}
