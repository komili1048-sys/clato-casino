package ru.scarlet.table

import org.junit.Assert.*
import org.junit.Test
import kotlinx.serialization.json.Json

class RiseTest {
    private class Memory : SaveFile {
        var value: String? = null
        var fail = false
        override fun read() = value
        override fun write(value: String) {
            if (fail) throw java.io.IOException("disk")
            this.value = value
        }
    }

    @Test fun riseIsIsolatedRestoresAndRecordsVictoryOnce() {
        val file = Memory()
        val personal = Personal(file, Games(FixedChance(0)))
        personal.startRise()
        assertEquals("100", personal.state.rise.wallet.balance)
        val prize = personal.spinDaily().prize!!.amount
        personal.borrow("1000", 1000)
        assertEquals("100", personal.state.rise.wallet.balance)
        personal.playRise(Move(Game.SLOTS, amount = "20"), 1000)
        assertEquals("1500", personal.state.rise.wallet.balance)
        val restored = Personal(file, Games(FixedChance(0)))
        restored.playRise(Move(Game.SLOTS, amount = "300"), 1000)
        assertEquals("won", restored.state.rise.status)
        assertEquals(1, restored.state.rise.victories)
        assertEquals("22500", restored.state.rise.bestBalance)
        assertEquals((2000 + prize).toString(), restored.state.wallet.balance)
        assertEquals(2L, restored.state.statistics.total.rounds)
        assertEquals(MissionProgress(), restored.state.missions)
        assertThrows(IllegalArgumentException::class.java) { restored.playRise(Move(Game.SLOTS, amount = "1"), 1000) }
        restored.startRise()
        assertEquals("100", restored.state.rise.wallet.balance)
        assertEquals(2, restored.state.rise.attempts)
        assertEquals(1, restored.state.rise.victories)
    }

    @Test fun savedRiseFlightAutomaticallyPaysAfterRestart() {
        val file = Memory()
        val personal = Personal(file, Games(FixedChance()))
        personal.startRise()
        personal.playRise(Move(Game.CRASH, amount = "10", pick = "2"), 1000)
        assertEquals(200, personal.state.rise.wallet.round(Game.CRASH)?.autoCashAt)
        val restored = Personal(file, Games(FixedChance()))
        restored.tickRise(8000)
        assertEquals("110", restored.state.rise.wallet.balance)
        assertEquals("1000", restored.state.wallet.balance)
        assertEquals(1L, restored.state.statistics.total.wins)
        val once = restored.state
        restored.tickRise(9000)
        assertEquals(once, restored.state)
    }

    @Test fun failureRestartAbandonAndFailedSaveStayConsistent() {
        val file = Memory()
        val personal = Personal(file, Games(FixedChance(0)))
        personal.startRise()
        assertThrows(IllegalArgumentException::class.java) { personal.startRise() }
        personal.playRise(Move(Game.DICE, amount = "100", pick = "over", marks = listOf(25)), 1000)
        assertEquals("lost", personal.state.rise.status)
        assertEquals(1L, personal.state.statistics.total.losses)
        personal.startRise()
        personal.playRise(Move(Game.MINES, amount = "10"), 1000)
        val before = personal.state
        file.fail = true
        assertThrows(java.io.IOException::class.java) { personal.abandonRise() }
        assertEquals(before, personal.state)
        file.fail = false
        personal.abandonRise()
        assertEquals("abandoned", personal.state.rise.status)
        assertTrue(personal.state.rise.wallet.rounds.isEmpty())
        assertEquals(1L, personal.state.statistics.total.rounds)
        val old = Json.decodeFromString<PersonalState>("{}")
        assertEquals(RiseProgress(), old.rise)
        assertEquals(PlayerStatistics(), old.statistics)
    }
}
