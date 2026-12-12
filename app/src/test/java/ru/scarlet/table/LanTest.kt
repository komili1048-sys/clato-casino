package ru.scarlet.table

import org.junit.Assert.*
import org.junit.Test
import kotlinx.serialization.json.Json
import java.io.DataOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.Socket
import java.net.SocketException
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

class LanTest {
    private fun token() = UUID.randomUUID().toString()

    @Test fun creditsAreSequencedPrivateAndDeductedFromFinalStandings() {
        val now = AtomicLong(10_000L)
        val host = Tournament("Ведущий", clock = now::get)
        val guest = token()
        RoomServer(host, port = 0, discoveryPort = null).use { server ->
            val client = RoomClient("127.0.0.1", server.port)
            assertNotNull(client.call(Request("join-v3", "Старая версия", token())).error)
            assertEquals("Для этой комнаты нужна версия 4.0 или новее",
                client.call(Request("join-v7", "Предыдущая версия", token())).error)
            assertNotNull(client.call(Request(JOIN_ROOM, "Гость", guest)).view)
            val borrow = Request("credit", token = guest, sequence = 1, credit = CreditAction("250000"))
            assertNotNull(client.call(borrow).error)
            host.configure(2, "1000")
            val started = host.start()

            val invalidSequence = client.call(borrow.copy(sequence = 0))
            assertNotNull(invalidSequence.error)
            assertEquals(2L, invalidSequence.view?.next)
            assertEquals("1000", invalidSequence.view?.wallet?.balance)
            val firstBorrow = borrow.copy(sequence = 2)
            val initial = client.call(firstBorrow).view!!
            assertEquals("251000", initial.wallet?.balance)
            assertEquals("1000", initial.roster.first { it.name == "Гость" }.balance)
            assertEquals(initial.loans, client.call(firstBorrow).view?.loans)
            assertEquals("251000", client.call(firstBorrow).view?.wallet?.balance)
            assertTrue(host.handle(Request("poll", token = host.hostToken)).view!!.loans.isEmpty())
            for (sequence in 3L..7L) {
                assertNull(client.call(borrow.copy(sequence = sequence)).error)
            }
            val tooMany = client.call(borrow.copy(sequence = 8))
            assertNotNull(tooMany.error)
            assertEquals(CREDIT_SLOTS, tooMany.view?.loans?.size)
            val partial = borrow.copy(sequence = 9, credit = CreditAction("500", slot = 0))
            assertEquals("249500", client.call(partial).view?.loans?.first()?.principal)
            val full = borrow.copy(sequence = 10, credit = CreditAction(slot = 0))
            assertEquals(CREDIT_SLOTS - 1, client.call(full).view?.loans?.size)

            now.set(started.deadline)
            val final = client.call(Request("poll", token = guest)).view!!
            assertEquals("ended", final.phase)
            assertEquals(listOf("Ведущий"), final.winners)
            assertTrue(final.roster.first { it.name == "Гость" }.balance.bi().signum() < 0)
            assertNotNull(client.call(borrow.copy(sequence = 11)).error)
            now.addAndGet(10 * Loan.MINUTE)
            assertEquals(final.roster, client.call(Request("poll", token = guest)).view?.roster)
        }
    }

    @Test fun twoTcpClientsDiscoverJoinPlayReconnectAndSettle() {
        val now = AtomicLong(10_000L)
        val host = Tournament("Ведущий", Games(FixedChance(0)), now::get)
        RoomServer(host, port = 0, discoveryPort = 0).use { server ->
            val found = findRooms(400, checkNotNull(server.boundDiscoveryPort), listOf(InetAddress.getByName("127.0.0.1")))
            assertEquals(host.room, found.single().listing.room)
            val a = RoomClient("127.0.0.1", server.port)
            val b = RoomClient("127.0.0.1", server.port)
            val first = token()
            val second = token()
            fun join(client: RoomClient, name: String, token: String) =
                client.call(Request(JOIN_ROOM, name, token)).view!!
            assertNotNull(a.call(Request("join-v2", "Старая версия", token())).error)
            assertEquals(2, join(a, "Анна", first).roster.size)
            assertEquals(3, join(b, "Борис", second).roster.size)
            assertEquals("1000", join(b, "Борис", second).starting)
            host.configure(1, "500")
            val start = host.start()
            assertEquals("500", start.wallet!!.balance)
            assertEquals(70_000L, start.deadline)
            val action = Request("move", token = first, sequence = 1, move = Move(Game.SLOTS, amount = "10"))
            val rejected = a.call(action.copy(sequence = 2))
            assertNotNull(rejected.error)
            assertEquals(1L, rejected.view?.next)
            val settled = a.call(action).view!!
            assertEquals("1200", settled.wallet!!.balance)
            assertEquals(2L, settled.next)
            assertEquals("1200", a.call(action).view!!.wallet!!.balance)
            val basic = Personal(object : SaveFile {
                override fun read(): String? = null
                override fun write(value: String) = error("Турнир не сохраняет личные данные")
            })
            assertEquals("1000", basic.state.wallet.balance)
            val mines = b.call(Request("move", token = second, sequence = 1, move = Move(Game.MINES, amount = "120"))).view!!
            assertEquals("380", mines.wallet!!.balance)
            val held = b.call(Request("move", token = second, sequence = 2, move = Move(Game.HILO, amount = "20"))).view!!
            assertEquals("360", held.wallet!!.balance)
            assertTrue(held.wallet!!.round(Game.MINES)!!.deck.isEmpty())
            now.set(30_000)
            val reconnected = join(RoomClient("127.0.0.1", server.port), "Борис", second)
            assertEquals(held.wallet, reconnected.wallet)
            assertEquals(held.next, reconnected.next)
            assertEquals(start.deadline, reconnected.deadline)
            now.set(start.deadline)
            val final = b.call(Request("poll", token = second)).view!!
            assertEquals("ended", final.phase)
            assertEquals(listOf("Анна"), final.winners)
            assertEquals(listOf("1200", "500", "500"), final.roster.map { it.balance })
            assertEquals("120", final.wallet?.outcome(Game.MINES)?.paid)
            assertEquals("20", final.wallet?.outcome(Game.HILO)?.paid)
            assertTrue(final.wallet!!.rounds.isEmpty())
            val late = a.call(action.copy(sequence = 2))
            assertNotNull(late.error)
            assertEquals(final.roster, late.view?.roster)
        }
    }

    @Test fun discoveryRetriesAfterOneLostDatagramAndDeduplicatesReplies() {
        val loopback = InetAddress.getByName("127.0.0.1")
        val room = RoomListing(token(), "Ведущий", 2)
        DatagramSocket(0, loopback).use { udp ->
            udp.soTimeout = 2500
            val responder = CompletableFuture.runAsync {
                udp.receive(DatagramPacket(ByteArray(64), 64))
                val retry = DatagramPacket(ByteArray(64), 64)
                udp.receive(retry)
                assertEquals("SCARLET-TABLE/8", retry.data.decodeToString(endIndex = retry.length))
                val payload = Json.encodeToString(RoomListing.serializer(), room).encodeToByteArray()
                repeat(2) { udp.send(DatagramPacket(payload, payload.size, retry.address, retry.port)) }
            }
            assertEquals(listOf(FoundRoom("127.0.0.1", room)),
                findRooms(timeout = 1000, discoveryPort = udp.localPort, targets = listOf(loopback)))
            responder.get(3, TimeUnit.SECONDS)
        }
    }

    @Test fun closingTheHostShutsDownOpenAndQueuedClientSockets() {
        RoomServer(Tournament("Ведущий"), port = 0, discoveryPort = null).use { server ->
            val sockets = List(12) {
                Socket("127.0.0.1", server.port).apply {
                    soTimeout = 1500
                    DataOutputStream(getOutputStream()).apply {
                        writeInt(50)
                        flush()
                    }
                }
            }
            try {
                server.close()
                sockets.forEach { socket ->
                    val read = try { socket.getInputStream().read() } catch (_: SocketException) { -1 }
                    assertEquals(-1, read)
                }
            } finally {
                sockets.forEach { it.close() }
            }
        }
    }

    @Test fun hostCancellationRefundsPendingRoundsAndRejectsLateActions() {
        val now = AtomicLong(10_000L)
        val host = Tournament("Ведущий", Games(FixedChance(0)), now::get)
        val guest = token()
        RoomServer(host, port = 0, discoveryPort = null).use { server ->
            val client = RoomClient("127.0.0.1", server.port)
            assertNotNull(client.call(Request(JOIN_ROOM, "Гость", guest)).view)
            host.start()
            val move = Request("move", token = guest, sequence = 1, move = Move(Game.MINES, amount = "40"))
            assertEquals("960", client.call(move).view?.wallet?.balance)

            server.cancelWithNotice()
            val late = client.call(move.copy(sequence = 2, move = Move(Game.SLOTS, amount = "10")))
            val view = late.view!!
            assertNotNull(late.error)
            assertEquals("cancelled", view.phase)
            assertTrue(view.winners.isEmpty())
            assertEquals("1000", view.wallet?.balance)
            assertTrue(view.wallet!!.rounds.isEmpty())
            assertTrue(view.wallet.outcome(Game.MINES)!!.cancelled)
            now.addAndGet(Loan.MINUTE)
            val reconnect = client.call(Request(JOIN_ROOM, "Гость", guest)).view!!
            assertEquals(view.wallet, reconnect.wallet)
            assertEquals(view.roster, reconnect.roster)
        }
    }

    @Test fun deadlineIncludesEarlierCrashesAndRefundsLaterFlights() {
        var now = 0L
        val host = Tournament("Ведущий", Games(FixedChance())) { now }
        val guest = token()
        host.handle(Request(JOIN_ROOM, "Гость", guest))
        host.configure(1, "1000")
        host.start()
        val move = Move(Game.CRASH, amount = "50")
        host.handle(Request("move", token = guest, sequence = 1, move = move))
        now = 59_999
        host.handle(Request("move", token = host.hostToken, sequence = 1, move = move))
        now = 60_000
        val standings = host.handle(Request("poll", token = guest)).view!!.roster
        assertEquals(listOf("1000", "950"), standings.map { it.balance })
    }

    @Test fun capacityAndHostCancellationAndTies() {
        var now = 1L
        val host = Tournament("Ведущий") { now }
        assertThrows(IllegalArgumentException::class.java) { host.start() }
        val clients = List(8) { token() }
        clients.take(7).forEachIndexed { i, identity -> assertNotNull(host.handle(Request(JOIN_ROOM, "Гость $i", identity)).view) }
        assertNotNull(host.handle(Request(JOIN_ROOM, "Лишний", clients.last())).error)
        host.start()
        host.stop()
        assertEquals("cancelled", host.handle(Request("poll", token = clients.first())).view!!.phase)

        val tie = Tournament("Ведущий") { now }
        tie.handle(Request(JOIN_ROOM, "Гость", clients.first()))
        tie.configure(1, "1000")
        now = tie.start().deadline
        assertEquals(listOf("Ведущий", "Гость"), tie.handle(Request("poll", token = clients.first())).view!!.winners)
    }
}
