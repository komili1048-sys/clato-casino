package ru.scarlet.table

import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class InterestTest {
    @Test fun twelveStepsPerMinuteForAllSixRates() {
        for (slot in 0..5) {
            val loan = Loan(slot, "1200", 750)
            for (step in 0..12) {
                val at = 750L + step * 5000
                val estimate = loan.accrued(at)
                assertEquals(at, estimate.accruedThrough)
                assertEquals((1200 + step * (10 + slot)).toString(), estimate.due().toString())
                assertEquals(5L, estimate.secondsLeft(at))
                assertEquals(1L, estimate.secondsLeft(at + 4999))
                assertEquals(estimate, loan.accrued(at + 4999))
            }
        }
        assertEquals("1452", Loan(0, "1200", 0).accrued(120000).due().toString())
    }

    @Test fun paymentKeepsUnfinishedStepAndUsesRemainingDebt() {
        val borrowed = creditBorrow(PersonalState(), "1200", 100)
        val partial = creditRepay(borrowed, 0, "610", 9800)
        val loan = partial.loans.single()
        assertEquals("600", loan.principal)
        assertEquals(5100L, loan.accruedThrough)
        assertEquals("605", loan.accrued(10100).due().toString())
        val paid = creditRepay(partial, 0, null, 10100)
        assertTrue(paid.loans.isEmpty())
        assertEquals("985", paid.wallet.balance)
    }

    @Test fun tournamentUsesSameFiveSecondBoundary() {
        var now = 100L
        val host = Tournament("Ведущий", clock = { now })
        val guest = UUID.randomUUID().toString()
        host.handle(Request(JOIN_ROOM, "Гость", guest))
        host.start()
        host.handle(Request("credit", token = guest, sequence = 1, credit = CreditAction("1200")))
        fun net() = host.handle(Request("poll", token = guest)).view!!.roster.first { it.name == "Гость" }.balance
        now += 4999
        assertEquals("1000", net())
        now++
        assertEquals("990", net())
        val paid = host.handle(Request("credit", token = guest, sequence = 2, credit = CreditAction(slot = 0)))
        assertEquals("990", paid.view!!.wallet!!.balance)
    }
}
