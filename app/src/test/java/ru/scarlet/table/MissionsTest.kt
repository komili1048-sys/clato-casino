package ru.scarlet.table

import org.junit.Assert.*
import org.junit.Test
import kotlinx.serialization.json.Json

class MissionsTest {
    private class Memory : SaveFile {
        var saved: String? = null
        var fail = false
        override fun read() = saved
        override fun write(value: String) {
            if (fail) throw java.io.IOException("disk")
            saved = value
        }
    }

    @Test fun thirtyDaysOpenByDateAndProgressNeverCarriesForward() {
        var date = java.time.LocalDate.of(2026, 12, 1)
        val file = Memory()
        val personal = Personal(file, Games(FixedChance(0))) { date }
        personal.refreshDaily()
        repeat(5) { personal.play(Move(Game.SLOTS, amount = "2"), 1000L) }
        assertEquals(5, dailyMissions(0).first().progress(personal.state.daily.days.getValue(0)))
        date = date.plusDays(1)
        personal.refreshDaily()
        assertEquals(1, personal.state.daily.latestDay)
        assertEquals(0, dailyMissions(1).first().progress(personal.state.daily.days.getValue(1)))
        personal.claimMission("daily_0_rounds")
        assertThrows(IllegalArgumentException::class.java) { personal.claimMission("daily_0_rounds") }
        assertThrows(IllegalArgumentException::class.java) { personal.claimMission("daily_2_rounds") }
        date = date.minusDays(1)
        personal.refreshDaily()
        assertEquals(1, personal.state.daily.latestDay)
        date = java.time.LocalDate.of(2026, 12, 30)
        personal.refreshDaily()
        assertEquals(29, personal.state.daily.latestDay)
        date = date.plusDays(1)
        personal.refreshDaily()
        assertEquals(30, personal.state.daily.latestDay)
        val restored = Personal(file, Games()) { date }
        assertEquals(personal.state.daily, restored.state.daily)
        assertEquals(90, (0..29).flatMap(::dailyMissions).map { it.id }.toSet().size)
    }

    @Test fun progressSurvivesRestartAndRewardIsAtomicAndSingleUse() {
        val file = Memory()
        val personal = Personal(file, Games(FixedChance(0)))
        repeat(5) { personal.play(Move(Game.SLOTS, amount = "2"), 1000L) }
        val restored = Personal(file)
        assertEquals(5, restored.state.missions.rounds[Game.SLOTS])
        val balance = restored.state.wallet.balance.bi()
        file.fail = true
        assertThrows(java.io.IOException::class.java) { restored.claimMission("first") }
        assertEquals(balance, restored.state.wallet.balance.bi())
        assertFalse("first" in restored.state.missions.claimed)
        file.fail = false
        restored.claimMission("first")
        assertEquals(balance + 100.toBigInteger(), restored.state.wallet.balance.bi())
        assertThrows(IllegalArgumentException::class.java) { restored.claimMission("first") }
        assertTrue("first" in Personal(file).state.missions.claimed)
    }

    @Test fun oldSavesAndCancelledRoundsDoNotGrantProgress() {
        val old = Json.decodeFromString<PersonalState>("{\"wallet\":{\"balance\":\"500\"}}")
        assertEquals(MissionProgress(), old.missions)
        val before = Wallet()
        val after = before.copy(roundsPlayed = 1, outcomes = listOf(Outcome(Game.MINES, "cancelled", "10", number = 1, stake = "10", cancelled = true)))
        assertEquals(MissionProgress(), MissionProgress().record(before, after))
        val file = Memory()
        val personal = Personal(file)
        personal.topUp("100")
        assertEquals(MissionProgress(), personal.state.missions)
        assertThrows(IllegalArgumentException::class.java) { personal.claimMission("first") }
    }
}
