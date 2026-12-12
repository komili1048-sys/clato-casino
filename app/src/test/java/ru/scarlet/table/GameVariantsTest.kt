package ru.scarlet.table

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class GameVariantsTest {
    @Test fun extendedSlotsDebitsSelectedLinesAndSettlesScatterBonusOnce() {
        val grid = listOf(1, SLOT_WILD, 1, 2, 2, SLOT_SCATTER, SLOT_SCATTER, SLOT_SCATTER, 1, 2, 2, 3, 4, 0, 1)
        val freeShifts = List(15) { SLOT_SCATTER } + List(4 * 15) { 0 }
        val weighted = listOf(0, 12, 30, 48, 69, 90, 95)
        val stops = (grid + freeShifts).map { weighted[it] }.iterator()
        val engine = Games(object : Chance {
            override fun int(bound: Int): Int = stops.next()
            override fun fraction(): Double = error("Unused")
        })
        val move = Move(Game.SLOTS, amount = "10", pick = SLOT_EXTENDED_PICK, marks = listOf(0, 1))
        val result = engine.play(Wallet(), move, 0)
        val outcome = result.outcome(Game.SLOTS)!!
        assertEquals("20", outcome.stake)
        assertEquals("6910", outcome.paid)
        assertEquals("7890", result.balance)
        assertEquals(grid, outcome.visual)
        assertEquals(listOf(0), outcome.marks)
        assertEquals(5, outcome.bonusSpins.size)
        assertEquals(1L, result.roundsPlayed)
        assertFalse(stops.hasNext())
        assertEquals(20, slotExtendedPaylines.map { it.rows }.distinct().size)
    }

    @Test fun rouletteMultibetUsesOneNumberAndIgnoresUnusedSingleStake() {
        val engine = Games(FixedChance(36))
        val tickets = listOf(RouletteWager("36", "10"), RouletteWager("red", "20"), RouletteWager("dozen1", "5"))
        val move = Move(Game.ROULETTE, amount = "ignored", rouletteBets = tickets)
        val result = engine.play(Wallet(), move, 0)
        val outcome = result.outcome(Game.ROULETTE)!!
        assertEquals("35", outcome.stake)
        assertEquals("400", outcome.paid)
        assertEquals("1365", result.balance)
        assertEquals(listOf(36), outcome.visual)
        assertEquals(listOf("360", "40", "0"), outcome.rouletteResults.map { it.paid })
        assertThrows(IllegalArgumentException::class.java) { engine.play(Wallet("34"), move, 0) }
        assertThrows(IllegalArgumentException::class.java) {
            engine.play(Wallet(), move.copy(rouletteBets = tickets + RouletteWager("036", "1")), 0)
        }
    }

    @Test fun plinkoUsesChosenRowsForEachBallAndRetainsThemInOutcome() {
        val engine = Games(FixedChance())
        val move = Move(Game.PLINKO, amount = "10", pick = DrawRisk.RISKY.key, marks = listOf(2, 16))
        val result = engine.play(Wallet(), move, 0)
        val outcome = result.outcome(Game.PLINKO)!!
        assertEquals(16, outcome.plinkoRows)
        assertEquals((0..16).toList().let { it + it }, outcome.visual)
        assertEquals("20", outcome.stake)
        assertEquals("2000", outcome.paid)
        assertEquals("2980", result.balance)
        assertThrows(IllegalArgumentException::class.java) {
            engine.play(Wallet(), move.copy(marks = listOf(2, 15)), 0)
        }
    }

    @Test fun minesAtMaximumRiskSettlesTheOnlySafeCellWithExactPayout() {
        val engine = Games(FixedChance())
        val opened = engine.play(Wallet(), Move(Game.MINES, amount = "10", marks = listOf(24)), 0)
        val round = opened.round(Game.MINES)!!
        assertEquals(24, round.mineCount)
        assertEquals((0..23).toList(), round.deck)
        val result = engine.play(opened, Move(Game.MINES, "reveal", marks = listOf(24)), 1)
        assertNull(result.round(Game.MINES))
        assertEquals("242", result.outcome(Game.MINES)!!.paid)
        assertEquals("24,25", result.outcome(Game.MINES)!!.multiplier)
        assertEquals("1232", result.balance)
    }

    @Test fun blackjackInsuranceIsOptionalAndUsesHalfTheOriginalStake() {
        val engine = blackjackDeck(9, 0, 8, 22)
        val initial = engine.play(Wallet(), Move(Game.BLACKJACK, amount = "11", pick = BLACKJACK_ADVANCED_PICK), 0)
        val round = initial.round(Game.BLACKJACK)!!
        assertTrue(round.blackjack!!.insuranceOffered)
        assertEquals("5", blackjackInsuranceCost(round).toString())
        val insured = engine.play(initial, Move(Game.BLACKJACK, "insure"), 1)
        assertEquals("999", insured.balance)
        val insuredOutcome = insured.outcome(Game.BLACKJACK)!!
        assertEquals("16", insuredOutcome.stake)
        assertEquals("15", insuredOutcome.paid)
        val declined = engine.play(initial, Move(Game.BLACKJACK, "decline"), 1)
        assertEquals("989", declined.balance)
        assertEquals("0", declined.outcome(Game.BLACKJACK)!!.paid)
    }

    @Test fun blackjackSplitAcesGetOneCardEachAndReceiveNormalPayout() {
        val engine = blackjackDeck(0, 8, 13, 21, 9, 10)
        val initial = engine.play(Wallet(), Move(Game.BLACKJACK, amount = "10", pick = BLACKJACK_ADVANCED_PICK), 0)
        assertTrue(canSplitBlackjack(initial.round(Game.BLACKJACK)!!, initial.balance))
        val result = engine.play(initial, Move(Game.BLACKJACK, "split"), 1)
        val outcome = result.outcome(Game.BLACKJACK)!!
        assertEquals(listOf(listOf(0, 9), listOf(13, 10), listOf(8, 21)), outcome.hands.map { it.cards })
        assertEquals("20", outcome.stake)
        assertEquals("40", outcome.paid)
        assertEquals("1020", result.balance)
    }

    @Test fun blackjackSplitHandCanDoubleAndRestoredRoundKeepsAllHeldChips() {
        val engine = blackjackDeck(7, 8, 20, 21, 1, 2, 9)
        val initial = engine.play(Wallet(), Move(Game.BLACKJACK, amount = "10", pick = BLACKJACK_ADVANCED_PICK), 0)
        val split = engine.play(initial, Move(Game.BLACKJACK, "split"), 1)
        val saved = Json.encodeToString(Wallet.serializer(), split)
        val restored = Json.decodeFromString<Wallet>(saved)
        assertEquals("980", restored.balance)
        val doubled = engine.play(restored, Move(Game.BLACKJACK, "double"), 2)
        val state = doubled.round(Game.BLACKJACK)!!.blackjack!!
        assertEquals(1, state.activeIndex)
        assertTrue(state.hands[0].ended)
        assertFalse(state.hands[1].ended)
        val result = engine.play(doubled, Move(Game.BLACKJACK, "stand"), 3)
        assertEquals("30", result.outcome(Game.BLACKJACK)!!.stake)
        assertEquals("40", result.outcome(Game.BLACKJACK)!!.paid)
        assertEquals("1010", result.balance)
    }

    @Test fun soloPokerPersonalitiesPersistOnTheirSeatsAndLegacyDealStillWorks() {
        val engine = Games(FixedChance())
        val legacy = engine.play(Wallet(), Move(Game.POKER, amount = "10"), 0)
        assertTrue(legacy.round(Game.POKER)!!.poker!!.seats.all { it.personality == null })

        val styled = engine.play(Wallet(), Move(Game.POKER, amount = "10", pick = POKER_PERSONALITIES_PICK), 0)
        val restored = Json.decodeFromString<Wallet>(Json.encodeToString(Wallet.serializer(), styled))
        assertEquals(PokerPersonality.entries, restored.round(Game.POKER)!!.poker!!.seats.drop(1).map { it.personality })
        assertNull(restored.round(Game.POKER)!!.poker!!.seats.first().personality)
        assertTrue(engine.play(restored, Move(Game.POKER, "fold"), 1).outcome(Game.POKER) != null)
    }

    private fun blackjackDeck(vararg opening: Int): Games {
        val deck = (0..51).toMutableList()
        val ordered = opening.toList() + deck.filter { it !in opening }
        val swaps = (deck.lastIndex downTo 1).map { index ->
            val previous = deck.indexOf(ordered[index])
            java.util.Collections.swap(deck, index, previous)
            previous
        }.iterator()
        return Games(object : Chance {
            override fun int(bound: Int): Int = swaps.next()
            override fun fraction(): Double = error("Unused")
        })
    }
}
