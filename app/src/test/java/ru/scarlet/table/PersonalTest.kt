package ru.scarlet.table

import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

class PersonalTest {
    private class Memory : SaveFile {
        var snapshot: String? = null
        var failed = false
        override fun read() = snapshot
        override fun write(value: String) {
            if (failed) throw IOException("Запись прервана")
            snapshot = value
        }
    }

    @Test fun savedRoundCanResumeAndPayoutIsNotReapplied() {
        val dir = Files.createTempDirectory("scarlet-test")
        try {
            val save = object : SaveFile {
                val path = dir.resolve("save.json")
                override fun read(): String? = if (Files.exists(path)) Files.readAllBytes(path).decodeToString() else null
                override fun write(value: String) {
                    val tmp = Files.write(dir.resolve("save.tmp"), value.encodeToByteArray())
                    Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
                }
            }
            val game = Games(FixedChance())
            val initial = Personal(save, game)
            assertEquals("1000", initial.state.wallet.balance)
            initial.play(Move(Game.MINES, amount = "100"), 10)
            val restored = Personal(save, game)
            assertEquals("900", restored.state.wallet.balance)
            restored.play(Move(Game.MINES, "reveal", marks = listOf(3)), 20)
            Personal(save, game).play(Move(Game.MINES, "cash"), 40)
            val final = Personal(save, game)
            assertEquals("1010", final.state.wallet.balance)
            assertEquals("110", final.state.wallet.outcome(Game.MINES)?.paid)
            assertThrows(IllegalArgumentException::class.java) { final.play(Move(Game.MINES, "cash"), 50) }
            assertEquals(final.state, Personal(save, game).state)
        } finally { dir.toFile().deleteRecursively() }
    }

    @Test fun dailyWheelSurvivesRestartClockRollbackAndOlderBackup() {
        val save = Memory()
        var date = java.time.LocalDate.of(2026,12,14)
        val p = Personal(save) { date }
        val original = encodeBackup(p.state)
        val first = p.spinDaily()
        assertTrue(first.prize!!.amount in dailyPrizes)
        assertEquals((1000 + first.prize.amount).toString(), first.wallet.balance)
        assertEquals(0L, first.wallet.roundsPlayed)
        assertTrue(first.history.isEmpty())
        val reopened = Personal(save) { date }
        assertThrows(IllegalArgumentException::class.java) { reopened.spinDaily() }
        reopened.restore(original)
        assertThrows(IllegalArgumentException::class.java) { reopened.spinDaily() }
        date = date.minusDays(1)
        assertThrows(IllegalArgumentException::class.java) { reopened.spinDaily() }
        date = date.plusDays(2)
        val next = reopened.spinDaily()
        assertEquals((1000 + next.prize!!.amount).toString(), next.wallet.balance)
        assertEquals(next, decodeBackup(encodeBackup(next)))
    }

    @Test fun creditsHaveIndependentClocksAndRates() {
        val save = Memory()
        val personal = Personal(save)
        for (time in listOf(0L, 500L, 1000L)) personal.borrow("1000", time)
        val revived = Personal(save)
        assertEquals(listOf(10, 11, 12), revived.state.loans.map { it.rate })
        val original = save.snapshot
        assertEquals(listOf("1210", "1222", "1244"), revived.state.loans.map { it.accrued(120_000).due().toString() })
        assertEquals(listOf("1210", "1233", "1255"), revived.state.loans.map { it.accrued(121_000).due().toString() })
        assertEquals(original, save.snapshot)
        revived.repay(1, "100", 122_000)
        val remaining = Personal(save).state.loans[1]
        assertEquals("1132.1", remaining.principal)
        assertEquals(120_500L, remaining.accruedThrough)
        assertEquals("1257", remaining.accrued(180_500).due().toString())
        revived.repay(1, null, 122_000)
        assertEquals("2767", revived.state.wallet.balance)
        revived.borrow("10", 123_000)
        assertEquals(listOf(10, 11, 12), revived.state.loans.map { it.rate })
        assertEquals("2777", revived.state.wallet.balance)
    }

    @Test fun sixCreditSlotsExtendAnExistingSaveAndReuseItsFirstFreeSlot() {
        val save = Memory().apply {
            snapshot = """{"wallet":{"balance":"1030"},"loans":[
                {"slot":0,"principal":"10","accruedThrough":100},
                {"slot":1,"principal":"20","accruedThrough":200},
                {"slot":2,"principal":"30","accruedThrough":300}]}"""
        }
        val personal = Personal(save)
        val previousLoans = personal.state.loans
        assertThrows(IllegalArgumentException::class.java) { personal.borrow("250001", 400) }
        personal.borrow("250000", 400)
        personal.borrow("10", 500)
        personal.borrow("10", 600)
        val full = Personal(save).state
        assertEquals(previousLoans, full.loans.take(3))
        assertEquals((10..15).toList(), full.loans.map(Loan::rate))
        assertEquals("251050", full.wallet.balance)
        assertThrows(IllegalArgumentException::class.java) { personal.borrow("1", 700) }
        assertEquals(full, personal.state)

        val released = creditRepay(full, 1, null, 800)
        val reused = creditBorrow(released, "25", 900)
        assertEquals(Loan(1, "25", 900), reused.loans[1])
        assertEquals("251055", reused.wallet.balance)
        assertEquals(full, Personal(save).state)
    }

    @Test fun sharedCreditRulesRejectRepaymentThatExceedsDebtOrAvailableChips() {
        val initial = PersonalState(wallet = Wallet("0"))
        val borrowed = creditBorrow(initial, "250000", 0)
        assertThrows(IllegalArgumentException::class.java) { creditRepay(borrowed, 0, "250001", 0) }
        assertThrows(IllegalArgumentException::class.java) { creditRepay(borrowed, 0, null, Loan.MINUTE) }
        assertEquals("275000", borrowed.loans.single().accrued(Loan.MINUTE).due().toString())
        assertEquals("250000", borrowed.wallet.balance)
        assertEquals("0", initial.wallet.balance)
    }

    @Test fun failedWriteLeavesStakeAndCreditUnchanged() {
        val save = Memory()
        val model = Personal(save, Games(FixedChance()))
        save.failed = true
        assertThrows(IOException::class.java) { model.play(Move(Game.SLOTS, amount = "5"), 100) }
        assertThrows(IOException::class.java) { model.borrow("100", 100) }
        assertThrows(IOException::class.java) { model.spinDaily() }
        assertEquals(PersonalState(), model.state)
        assertNull(save.snapshot)
    }
}
