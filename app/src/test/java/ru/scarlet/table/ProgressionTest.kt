package ru.scarlet.table

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ProgressionTest {
    @Test
    fun onlyNewSettlementsChangeStatistics() {
        val historical = Outcome(Game.WHEEL, "Старый результат", "240", number = 20, stake = "100")
        val before = Wallet(outcomes = listOf(historical), roundsPlayed = 20)
        val games = Games(FixedChance())
        val pending = games.play(before, Move(Game.CRASH, amount = "5"), 1_000)
        val empty = PlayerStatistics()
        assertSame(empty, empty.record(before, pending))
        assertSame(empty, empty.record(pending, pending.copy(balance = "100000")))
        assertSame(empty, empty.record(pending, games.cancel(pending)))

        val settled = games.play(pending, Move(Game.DICE, amount = "10", pick = "over", marks = listOf(90)), 8_000)
        val statistics = empty.record(pending, settled)
        assertEquals(setOf(Game.CRASH, Game.DICE), statistics.perGame.keys)
        assertEquals(GameStatistics(2, 1, 1, 0, "15", "97", "87"), statistics.total)
        assertEquals("82", statistics.total.netProfit)
        assertSame(statistics, statistics.record(settled, settled))
    }

    @Test
    fun oldHistoryWithoutStakeCannotBecomeAWin() {
        val before = Wallet(roundsPlayed = 5)
        val restored = before.copy(
            outcomes = listOf(Outcome(Game.ROULETTE, "Старый результат", "1000", number = 6)),
            roundsPlayed = 6
        )
        val empty = PlayerStatistics()
        assertSame(empty, empty.record(before, restored))
        assertFalse(achievements(empty, "0", 0, 0).any { it.unlocked })
    }

    @Test
    fun totalsAndBestSingleResultStayExactAcrossSaving() {
        val huge = "1" + "0".repeat(100)
        val doubled = "2" + "0".repeat(100)
        val before = Wallet()
        val outcomes = listOf(
            Outcome(Game.SLOTS, "", doubled, stake = huge, number = 1),
            Outcome(Game.ROULETTE, "", "0", stake = huge, number = 2),
            Outcome(Game.BACCARAT, "", huge, stake = huge, number = 3)
        )
        val result = PlayerStatistics().record(before, before.copy(outcomes = outcomes, roundsPlayed = 3))
        val saved = Json.encodeToString(PlayerStatistics.serializer(), result)
        val restored = Json.decodeFromString<PlayerStatistics>(saved)
        val triple = "3" + "0".repeat(100)
        assertEquals(result, restored)
        assertEquals(GameStatistics(3, 1, 1, 1, triple, triple, huge), restored.total)
        assertEquals("0", restored.total.netProfit)
        assertEquals(huge, restored.perGame.getValue(Game.SLOTS).bestProfit)
    }

    @Test
    fun badgeThresholdsUseOnlyTheirIntendedSource() {
        val stats = PlayerStatistics(
            Game.entries.associateWith { GameStatistics(8, 1, 7, 0, "2000", "2000", "1000") }
        )
        val nearly = achievements(stats, "9999", 0, 2)
        assertEquals(10, nearly.map { it.id }.distinct().size)
        assertEquals(setOf("rise_peak", "rise_victory", "three_missions"), nearly.filterNot { it.unlocked }.map { it.id }.toSet())
        assertTrue(achievements(stats, "10000", 1, 3).all { it.unlocked })
    }
}
