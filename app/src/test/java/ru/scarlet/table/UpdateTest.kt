package ru.scarlet.table

import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.time.LocalDate

class UpdateTest {
    private class Memory : SaveFile {
        var data: String? = null
        var fail = false
        override fun read() = data
        override fun write(value: String) {
            if (fail) throw IOException("failed")
            data = value
        }
    }

    @Test fun debtCannotGrowBeyondDoubleAfterLongAbsenceOrPartialPayments() {
        val old = Loan(2, "125.5", 0)
        val far = Loan.MINUTE * 20_000_000L
        assertEquals("251", old.accrued(far).due().toString())
        val state = creditBorrow(PersonalState(), "1000", 0)
        val part = creditRepay(state, 0, "500", Loan.MINUTE)
        val capped = part.loans.single().accrued(far)
        assertTrue(capped.capped)
        assertEquals("1500", capped.principal)
        val next = creditRepay(part, 0, "350", far)
        assertEquals("1150", next.loans.single().accrued(far * 2).principal)
        assertTrue(creditRepay(next, 0, null, far * 2).loans.isEmpty())
    }

    @Test fun rewardsAcrossDaysCollectedOnceAndSavedTogether() {
        val file = Memory()
        var date = LocalDate.of(2026, 1, 1)
        val p = Personal(file, Games(FixedChance(0))) { date }
        repeat(2) {
            repeat(5) { p.play(Move(Game.SLOTS, amount = "2"), 0) }
            date = date.plusDays(1)
        }
        val before = p.state
        val total = before.availableRewards().sumOf { it.reward }
        assertEquals(515, total)
        file.fail = true
        assertThrows(IOException::class.java) { p.claimAll() }
        assertEquals(before, p.state)
        file.fail = false
        p.claimAll()
        assertEquals(before.wallet.balance.bi() + total.toBigInteger(), p.state.wallet.balance.bi())
        assertTrue(Personal(file).state.availableRewards().isEmpty())
        assertThrows(IllegalArgumentException::class.java) { p.claimAll() }
    }

    @Test fun historyKeepsFiftySettledResultsAndIgnoresCancelledRounds() {
        val file = Memory()
        val p = Personal(file, Games(FixedChance(0)))
        repeat(52) { p.play(Move(Game.SLOTS, amount = (it+1).toString()), 0) }
        p.startRise()
        p.playRise(Move(Game.SLOTS, amount = "1"), 0)
        p.playRise(Move(Game.MINES, amount = "10"), 0)
        p.abandonRise()
        p.topUp("100")
        val rows = Personal(file).state.history
        assertEquals(50, rows.size)
        assertTrue(rows.first().rise)
        assertEquals("70", rows.first().profit.toString())
        assertEquals("260", rows[1].stake)
        assertEquals("20", rows.last().stake)
    }
}
