package ru.scarlet.table

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException
import java.security.MessageDigest

class BackupTest {
    private class Memory : SaveFile {
        var content: String? = null
        var fail = false
        override fun read() = content
        override fun write(value: String) {
            if (fail) throw IOException("Сохранение недоступно")
            content = value
        }
    }

    @Test fun settledProfileRoundTripsAndSurvivesFreshLoad() {
        val outcome = Outcome(Game.DICE, "Результат", "19", visual = listOf(1), number = 1, stake = "10", marks = listOf(50))
        val state = PersonalState(
            wallet = Wallet("1" + "0".repeat(100), outcomes = listOf(outcome), roundsPlayed = 1),
            loans = listOf(Loan(0, "25.42", 100, "40")),
            missions = MissionProgress(rounds = mapOf(Game.DICE to 1), wins = mapOf(Game.DICE to 1)),
            daily = DailyCampaign("2026-12-12", 1, mapOf(1 to MissionProgress())),
            statistics = PlayerStatistics(mapOf(Game.DICE to GameStatistics(1, 1, 0, 0, "10", "19", "9"))),
            rise = RiseProgress(Wallet(RISE_GOAL), "won", attempts = 2, victories = 1, bestBalance = RISE_GOAL),
            history = listOf(RoundRecord(Game.DICE, "10", "19", "Результат", false)),
            career = Career(played = 1, won = 1, games = setOf(Game.DICE)),
            highlights = listOf(outcome)
        )
        val exported = encodeBackup(state)
        val storage = Memory()
        val personal = Personal(storage)
        assertEquals(state, personal.restore(exported))
        assertEquals(state, personal.state)
        assertEquals(state, Personal(storage).state)
    }

    @Test fun checksumAndVersionAreEnforcedBeforeRestore() {
        val backup = encodeBackup(PersonalState(wallet = Wallet("987654321")))
        assertThrows(IllegalArgumentException::class.java) { decodeBackup(backup.replace("987654321", "123456789")) }
        assertThrows(IllegalArgumentException::class.java) { decodeBackup(backup.replace("\"version\":1", "\"version\":2")) }
        assertThrows(IllegalArgumentException::class.java) { decodeBackup("{\"version\":1}") }
    }

    @Test fun malformedPayloadWithValidChecksumIsRejected() {
        val badBalance = PersonalState(wallet = Wallet("-100"))
        val badSector = PersonalState(wallet = Wallet(outcomes = listOf(Outcome(Game.WHEEL, "", "0", visual = listOf(500)))))
        val badDate = PersonalState(daily = DailyCampaign("не дата"))
        val badLoan = PersonalState(loans = listOf(Loan(0, "1e999999999", 100)))
        for (profile in listOf(badBalance, badSector, badDate, badLoan)) {
            assertThrows(IllegalArgumentException::class.java) { decodeBackup(uncheckedBackup(profile)) }
        }
    }

    @Test fun neitherAnIncomingNorACurrentHeldRoundCanBeReplaced() {
        val held = Wallet(rounds = listOf(Round(Game.MINES, "10", deck = listOf(0, 1, 2))))
        val active = PersonalState(wallet = held)
        val activeRise = PersonalState(rise = RiseProgress(wallet = held, status = "active", attempts = 1))
        for (state in listOf(active, activeRise)) {
            assertThrows(IllegalArgumentException::class.java) { encodeBackup(state) }
            assertThrows(IllegalArgumentException::class.java) { decodeBackup(uncheckedBackup(state)) }
        }
        val personal = Personal(Memory(), Games(FixedChance()))
        personal.play(Move(Game.MINES, amount = "10"), 10)
        val before = personal.state
        assertThrows(IllegalArgumentException::class.java) { personal.restore(encodeBackup(PersonalState())) }
        assertEquals(before, personal.state)
    }

    @Test fun failedWriteLeavesProfileAndFileAsTheyWere() {
        val file = Memory()
        val personal = Personal(file)
        val before = personal.state
        file.fail = true
        assertThrows(IOException::class.java) {
            personal.restore(encodeBackup(PersonalState(wallet = Wallet("8000"))))
        }
        assertNull(file.content)
        assertEquals(before, personal.state)
    }

    @Test fun streamReaderRejectsOversizedOrInvalidUtf8Documents() {
        assertThrows(IllegalArgumentException::class.java) {
            readBackup(ByteArrayInputStream(ByteArray(MAX_BACKUP_BYTES + 1)))
        }
        assertThrows(IllegalArgumentException::class.java) {
            readBackup(ByteArrayInputStream(byteArrayOf(0xC3.toByte(), 0x28)))
        }
    }

    private fun uncheckedBackup(state: PersonalState): String {
        val payload = Json.encodeToString(PersonalState.serializer(), state)
        val hash = MessageDigest.getInstance("SHA-256").digest(payload.encodeToByteArray())
            .joinToString("") { byte -> "%02x".format(byte.toInt() and 255) }
        return buildJsonObject {
            put("format", JsonPrimitive("scarlet-table-profile"))
            put("version", JsonPrimitive(1))
            put("payload", JsonPrimitive(payload))
            put("sha256", JsonPrimitive(hash))
        }.toString()
    }
}
