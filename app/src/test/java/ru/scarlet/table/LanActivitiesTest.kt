package ru.scarlet.table

import org.junit.Assert.*
import org.junit.Test
import java.math.BigInteger

class LanActivitiesTest {
    private class Funds : LanFunds {
        private val balances = mutableMapOf("a" to "100".bi(), "b" to "100".bi())
        override fun balance(token: String): BigInteger = balances.getValue(token)
        override fun adjust(token: String, delta: BigInteger) {
            balances[token] = balance(token) + delta
            check(balance(token) >= zero)
        }
    }

    private val rules = LanRules(bettingSeconds = 5)

    @Test fun sharedRouletteUsesTheSamePocketForEveryPlayer() {
        val ledger = Funds()
        val table = LanActivities(FixedChance(9))
        table.openShared(Game.ROULETTE, 1000, rules)
        val before = table.view("a", 1000, rules).shared!!
        table.bet(LanAction("shared-bet", id = before.id, amount = "10", pick = "9"), "a", 1500, rules, ledger)
        table.bet(LanAction("shared-bet", id = before.id, amount = "20", pick = "black"), "b", 1700, rules, ledger)
        assertNull(table.view("a", 1700, rules).shared!!.result)
        assertEquals("90".bi(), ledger.balance("a"))
        assertEquals("80".bi(), ledger.balance("b"))
        assertThrows(IllegalArgumentException::class.java) {
            table.bet(LanAction("shared-bet", id = before.id, amount = "5", pick = "9"), "a", 1800, rules, ledger)
        }

        table.advance(6000, ledger)
        table.advance(8000, ledger)
        val a = table.view("a", 8000, rules).shared!!
        val b = table.view("b", 8000, rules).shared!!
        assertEquals(9, a.result)
        assertEquals(a.result, b.result)
        assertEquals("360", a.paid)
        assertEquals("0", b.paid)
        assertEquals("450".bi(), ledger.balance("a"))
        assertEquals("80".bi(), ledger.balance("b"))
    }

    @Test fun sharedCrashResolvesManualAndEarlierAutomaticExitsExactlyOnce() {
        val ledger = Funds()
        val table = LanActivities(FixedChance())
        table.openShared(Game.CRASH, 1000, rules)
        val id = table.view("a", 1000, rules).shared!!.id
        table.bet(LanAction("shared-bet", id = id, amount = "20", pick = "1,50"), "a", 1500, rules, ledger)
        table.bet(LanAction("shared-bet", id = id, amount = "10"), "b", 1700, rules, ledger)
        table.advance(7000, ledger)
        table.cash(LanAction("shared-cash", id = id), "b", 7000, ledger)
        table.cash(LanAction("shared-cash", id = id), "b", 7100, ledger)
        assertEquals("102".bi(), ledger.balance("b"))
        assertNull(table.view("b", 7100, rules).shared!!.result)

        table.advance(15_000, ledger)
        val a = table.view("a", 15_000, rules).shared!!
        val b = table.view("b", 15_000, rules).shared!!
        assertEquals("settled", a.status)
        assertEquals(323, a.result)
        assertEquals(a.result, b.result)
        assertEquals(150, a.ownMultiplier)
        assertEquals(122, b.ownMultiplier)
        assertEquals("110".bi(), ledger.balance("a"))
        assertEquals("102".bi(), ledger.balance("b"))
    }

    @Test fun endingARoomRefundsOnlyUnsettledSharedStakes() {
        val ledger = Funds()
        val table = LanActivities(FixedChance())
        table.openShared(Game.CRASH, 1000, rules)
        val id = table.view("a", 1000, rules).shared!!.id
        table.bet(LanAction("shared-bet", id = id, amount = "20"), "a", 1200, rules, ledger)
        table.bet(LanAction("shared-bet", id = id, amount = "20"), "b", 1300, rules, ledger)
        table.cash(LanAction("shared-cash", id = id), "b", 7000, ledger)
        table.cancel(ledger)
        table.cancel(ledger)
        assertEquals("100".bi(), ledger.balance("a"))
        assertEquals("104".bi(), ledger.balance("b"))
        assertEquals("cancelled", table.view("a", 7000, rules).shared!!.status)
        assertNull(table.view("a", 7000, rules).shared!!.result)
    }

    @Test fun onlyDuelParticipantsSeeTheOfferAndAcceptanceTransfersOneStake() {
        val rolls = listOf(3, 90).iterator()
        val table = LanActivities(object : Chance {
            override fun int(bound: Int) = rolls.next()
            override fun fraction() = error("Unused")
        })
        val ledger = Funds()
        table.offerDuel("a", "Анна", "b", "Борис", "15", 100, rules, ledger)
        assertTrue(table.view("visitor", 101, rules).duels.isEmpty())
        val offer = table.view("b", 101, rules).duels.single()
        assertEquals("100".bi(), ledger.balance("a"))
        assertThrows(IllegalArgumentException::class.java) { table.answerDuel(offer.id, "a", true, 200, ledger) }
        table.answerDuel(offer.id, "b", true, 200, ledger)
        assertEquals(4, table.view("a", 200, rules).duels.single().fromRoll)
        assertEquals(91, table.view("a", 200, rules).duels.single().toRoll)
        assertEquals("85".bi(), ledger.balance("a"))
        assertEquals("115".bi(), ledger.balance("b"))
        assertThrows(IllegalArgumentException::class.java) { table.answerDuel(offer.id, "b", true, 220, ledger) }
    }

    @Test fun configuredOpeningCapCountsAllUnitsAndCompoundStakes() {
        val capped = LanRules(maxOpeningStake = "20")
        capped.checkOpeningMove(Move(Game.SLOTS, amount = "4"))
        assertThrows(IllegalArgumentException::class.java) {
            capped.checkOpeningMove(Move(Game.SLOTS, amount = "7", pick = SLOT_EXTENDED_PICK, marks = listOf(0, 1, 2)))
        }
        assertThrows(IllegalArgumentException::class.java) {
            capped.checkOpeningMove(Move(Game.PLINKO, amount = "7", marks = listOf(3, 12)))
        }
        assertThrows(IllegalArgumentException::class.java) {
            capped.checkOpeningMove(Move(Game.CRASH, amount = "11", second = SecondBet(true, "10")))
        }
        assertThrows(IllegalArgumentException::class.java) {
            capped.checkOpeningMove(Move(Game.ROULETTE,
                rouletteBets = listOf(RouletteWager("red", "11"), RouletteWager("1", "10"))))
        }
        capped.checkOpeningMove(Move(Game.CRASH, amount = "20", second = SecondBet(false, "1000")))
    }

    @Test fun teamStandingsUseAverageAndOnlyHostCanSetRules() {
        var now = 1000L
        val tournament = Tournament("Анна", Games(FixedChance(0))) { now }
        val blue = "00000000-0000-0000-0000-000000000001"
        val red = "00000000-0000-0000-0000-000000000002"
        assertNotNull(tournament.handle(Request(JOIN_ROOM, "Борис", blue, avatar = 3)).view)
        assertNotNull(tournament.handle(Request(JOIN_ROOM, "Саша", red)).view)
        val restricted = LanAction("rules", rules = LanRules(teams = true, credits = false))
        assertNotNull(tournament.handle(Request("extra", token = blue, sequence = 1, extra = restricted)).error)
        val host = tournament.hostToken
        assertNull(tournament.handle(Request("extra", token = host, sequence = 1, extra = restricted)).error)
        val blueLobby = tournament.handle(Request("extra", token = blue, sequence = 2, extra = LanAction("team", team = 2)))
        assertEquals(3, blueLobby.view!!.roster.first { it.name == "Борис" }.avatar)
        assertEquals(2, blueLobby.view.roster.first { it.name == "Борис" }.team)
        tournament.configure(1, "1000")
        val active = tournament.start()
        assertEquals(listOf(1, 2), active.extras.teams.map { it.players }.sorted())
        assertNull(tournament.handle(Request("move", token = host, sequence = 2, move = Move(Game.SLOTS, amount = "5"))).error)
        assertNull(tournament.handle(Request("move", token = blue, sequence = 3, move = Move(Game.SLOTS, amount = "4"))).error)
        assertNotNull(tournament.handle(Request("credit", token = red, sequence = 1, credit = CreditAction("10"))).error)

        now = active.deadline
        val final = tournament.handle(Request("poll", token = blue)).view!!
        assertEquals("Анна", final.roster.first().name)
        assertEquals(listOf(2), final.extras.winningTeams)
        assertEquals(listOf("Борис"), final.winners)
        assertEquals("1280", final.extras.teams.first().average)
    }

    @Test fun quickMessagesValidateAndThrottleOnTheHost() {
        val table = LanActivities()
        table.announce("a", "Анна", 4, "fire", 1000)
        assertThrows(IllegalArgumentException::class.java) { table.announce("a", "Анна", 4, "ready", 1799) }
        assertThrows(IllegalArgumentException::class.java) { table.announce("a", "Анна", 4, "free text", 1800) }
        table.announce("a", "Анна", 4, "ready", 1800)
        assertEquals(listOf("🔥", "Готов к игре"), table.view("b", 1800, rules).notices.map { it.text })
    }
}
