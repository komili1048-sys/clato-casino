package ru.scarlet.table

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import androidx.core.net.toUri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.math.BigDecimal
import java.security.MessageDigest
import java.time.LocalDate

private const val BACKUP_FORMAT = "scarlet-table-profile"
private const val BACKUP_VERSION = 1
internal const val MAX_BACKUP_BYTES = 2 * 1024 * 1024
private const val MAX_DIGITS = 4096
private const val MAX_COUNTER = Long.MAX_VALUE / 1024

@Serializable
private data class BackupEnvelope(val format: String, val version: Int, val payload: String, val sha256: String)

internal fun PersonalState.hasHeldRounds(): Boolean = wallet.rounds.isNotEmpty() || rise.wallet.rounds.isNotEmpty()

internal fun encodeBackup(state: PersonalState): String {
    validateBackup(state)
    val payload = Json.encodeToString(PersonalState.serializer(), state)
    val encoded = Json.encodeToString(BackupEnvelope.serializer(), BackupEnvelope(BACKUP_FORMAT, BACKUP_VERSION, payload, checksum(payload)))
    checkBackupSize(encoded)
    return encoded
}

internal fun decodeBackup(encoded: String): PersonalState {
    checkBackupSize(encoded)
    val envelope = parseBackup { Json.decodeFromString<BackupEnvelope>(encoded) }
    requirePlay(envelope.format == BACKUP_FORMAT && envelope.version == BACKUP_VERSION, "Версия резервной копии не поддерживается")
    requirePlay(envelope.sha256.length == 64 && MessageDigest.isEqual(
        checksum(envelope.payload).encodeToByteArray(), envelope.sha256.encodeToByteArray()), "Контрольная сумма не совпала")
    val state = parseBackup { Json.decodeFromString<PersonalState>(envelope.payload) }
    validateBackup(state)
    return state
}

private inline fun <T> parseBackup(block: () -> T): T = try {
    block()
} catch (_: SerializationException) {
    throw IllegalArgumentException("Неверный формат резервной копии")
}

private fun checkBackupSize(encoded: String) {
    requirePlay(encoded.length <= MAX_BACKUP_BYTES && encoded.encodeToByteArray().size <= MAX_BACKUP_BYTES,
        "Резервная копия превышает 2 МБ")
}

private fun checksum(value: String): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(value.encodeToByteArray())
    val hex = "0123456789abcdef"
    return buildString(64) {
        for (byte in digest) {
            val code = byte.toInt() and 255
            append(hex[code shr 4])
            append(hex[code and 15])
        }
    }
}

private fun validateBackup(state: PersonalState) {
    requirePlay(!state.hasHeldRounds(), "Сначала завершите все активные раунды")
    state.prize?.let { valid(it.amount in dailyPrizes && it.day in 0..LocalDate.MAX.toEpochDay()) }
    validateWallet(state.wallet)
    validateWallet(state.rise.wallet)

    val rise = state.rise
    valid(rise.status in setOf("ready", "active", "won", "lost", "abandoned") &&
        rise.attempts in 0 until Int.MAX_VALUE && rise.victories in 0..rise.attempts)
    validateMoney(rise.bestBalance)
    valid(state.loans.size <= CREDIT_SLOTS && state.loans.map { it.slot }.distinct().size == state.loans.size)
    for (loan in state.loans) {
        valid(loan.slot in 0 until CREDIT_SLOTS && loan.accruedThrough >= 0)
        val debt = validateDebt(loan.principal)
        loan.ceiling?.let { valid(validateDebt(it) >= debt) }
    }

    validateMissionProgress(state.missions, missions)
    val daily = state.daily
    valid(daily.latestDay in 0..30 && daily.days.keys.all { it in 0..29 && it <= daily.latestDay })
    if (daily.startDate.isEmpty()) {
        valid(daily.days.isEmpty() && daily.latestDay == 0)
    } else {
        valid(daily.startDate.length <= 16 && runCatching { LocalDate.parse(daily.startDate) }.isSuccess)
    }
    daily.days.forEach { (day, progress) -> validateMissionProgress(progress, dailyMissions(day)) }

    state.statistics.perGame.values.forEach { stats ->
        valid(stats.rounds in 0..MAX_COUNTER && stats.wins in 0..stats.rounds &&
            stats.losses in 0..stats.rounds && stats.ties in 0..stats.rounds &&
            stats.wins + stats.losses + stats.ties == stats.rounds)
        validateMoney(stats.totalStaked)
        validateMoney(stats.totalPaid)
        validateMoney(stats.bestProfit)
    }

    val career = state.career
    valid(career.played in 0 until Int.MAX_VALUE && career.won in 0..career.played && career.bonus in 0..MAX_COUNTER)
    valid(career.claimed.all { it in 0..2 } && career.upgrades.all { (hall, rank) -> hall in 0..2 && rank in 0..5 })
    valid(career.cards in 0..2 && career.chips in 0..2)

    valid(state.history.size <= 50 && state.highlights.size <= 10)
    for (record in state.history) {
        validateMoney(record.stake, positive = true)
        validateMoney(record.paid)
        valid(record.detail.length <= 32_768)
    }
    state.highlights.forEach { outcome ->
        validateOutcome(outcome)
        valid(outcome.stake.isNotEmpty())
    }
}

private fun validateWallet(wallet: Wallet) {
    validateMoney(wallet.balance)
    valid(wallet.roundsPlayed in 0..MAX_COUNTER && wallet.outcomes.size <= Game.entries.size)
    valid(wallet.outcomes.map { it.game }.distinct().size == wallet.outcomes.size)
    valid(wallet.crashHistory.size <= 20 && wallet.crashHistory.all { it in 100..10_000 })
    wallet.outcomes.forEach {
        valid(it.number in 0..wallet.roundsPlayed)
        validateOutcome(it)
    }
}

private fun validateOutcome(outcome: Outcome) {
    validateMoney(outcome.paid)
    if (outcome.stake.isNotEmpty()) validateMoney(outcome.stake, positive = true)
    valid(outcome.number in 0..MAX_COUNTER && outcome.payoutRevision in 0..1 &&
        outcome.description.length <= 32_768 && outcome.pick.length <= 128 && outcome.multiplier.length <= 128 &&
        outcome.marks.size <= 25 && outcome.hands.size <= 8 && outcome.plinkoRows in plinkoRowCounts)

    val highestCard = if (outcome.game == Game.BACCARAT) 415 else 51
    valid(outcome.hands.all { hand ->
        hand.title.length <= 128 && hand.value.length <= 128 && hand.cards.size <= 52 &&
            hand.cards.all { it in 0..highestCard }
    })
    outcome.failureCell?.let { valid(outcome.game == Game.MINES && it in 0 until MINE_BOARD_SIZE) }
    val visual = outcome.visual
    if (visual.isNotEmpty()) {
        valid(when (outcome.game) {
            Game.SLOTS -> when (visual.size) {
                3, 9 -> visual.all { it in slotSymbols.indices }
                15 -> visual.all { it in slotExtendedSymbols.indices }
                else -> false
            }
            Game.PLINKO -> {
                val pathSize = outcome.plinkoRows + 1
                visual.size % pathSize == 0 && visual.size <= pathSize * MAX_PLINKO_BALLS &&
                    visual.chunked(pathSize).all { path ->
                        path.first() == 0 && path.zipWithNext().all { (a, b) -> b - a in 0..1 }
                    }
            }
            Game.ROULETTE -> visual.size == 1 && visual.first() in 0..36
            Game.WHEEL -> visual.size == 1 && visual.first() in wheelPayouts.indices
            Game.CRASH, Game.LIMBO -> visual.size == 1 && visual.first() in 100..10_000
            Game.DICE -> visual.size == 1 && visual.first() in 1..100
            Game.MINES -> visual.size in mineCounts && visual.all { it in 0 until MINE_BOARD_SIZE }
            Game.KENO -> visual.size == 6 && visual.all { it in 1..20 }
            Game.BLACKJACK -> visual.size <= 52 && visual.all { it in 0..51 }
            Game.BACCARAT -> visual.size <= 6 && visual.all { it in 0..415 }
            Game.POKER -> visual.size <= 5 && visual.all { it in 0..51 }
            Game.DRAGON, Game.HILO -> visual.size == 2 && visual.all { it in 0..51 }
        })
    }
    valid(outcome.bonusSpins.size <= 12 && (outcome.bonusSpins.isEmpty() || outcome.game == Game.SLOTS))
    valid(outcome.bonusSpins.all { grid -> grid.size == 15 && grid.all { it in slotExtendedSymbols.indices } })
    valid(outcome.rouletteResults.size <= 49 && (outcome.rouletteResults.isEmpty() || outcome.game == Game.ROULETTE))
    for (wager in outcome.rouletteResults) {
        valid(wager.pick.length in 1..32)
        validateMoney(wager.amount, positive = true)
        validateMoney(wager.paid)
    }
}

private fun validateMissionProgress(progress: MissionProgress, available: List<Mission>) {
    valid(progress.rounds.values.all { it in 0..30 } && progress.wins.values.all { it in 0..3 })
    valid(progress.claimed.all { id -> available.any { it.id == id } })
}

private fun validateMoney(value: String, positive: Boolean = false) {
    valid(value.length in 1..MAX_DIGITS && value.all { it in '0'..'9' } && (!positive || value.any { it != '0' }))
}

private fun validateDebt(value: String): BigDecimal {
    valid(value.length in 1..MAX_DIGITS && value.all { it in '0'..'9' || it == '.' } && value.count { it == '.' } <= 1)
    val number = value.toBigDecimalOrNull()
    valid(number != null && number.signum() > 0)
    return checkNotNull(number)
}

private fun valid(condition: Boolean) = requirePlay(condition, "Недопустимые данные профиля")

internal fun readBackup(input: InputStream): String {
    val bytes = ByteArrayOutputStream()
    val chunk = ByteArray(8 * 1024)
    while (true) {
        val count = input.read(chunk)
        if (count < 0) break
        requirePlay(bytes.size() + count <= MAX_BACKUP_BYTES, "Резервная копия превышает 2 МБ")
        bytes.write(chunk, 0, count)
    }
    return runCatching { bytes.toByteArray().decodeToString(throwOnInvalidSequence = true) }
        .getOrElse { throw IllegalArgumentException("Резервная копия должна быть в формате UTF-8") }
}

internal fun transferBackup(context: Context, store: Personal, uri: Uri, importing: Boolean): PersonalState {
    requirePlay(uri.scheme == ContentResolver.SCHEME_CONTENT, "Выберите файл в системном диалоге")
    val resolver = context.contentResolver
    val current = store.state
    requirePlay(!current.hasHeldRounds(), "Сначала завершите все активные раунды")
    if (importing) {
        val encoded = requireNotNull(resolver.openInputStream(uri)) { "Не удалось открыть резервную копию" }.use(::readBackup)
        return store.restore(encoded, refresh = true)
    }
    val encoded = encodeBackup(current)
    requireNotNull(resolver.openOutputStream(uri, "wt")) { "Не удалось сохранить резервную копию" }.use {
        it.write(encoded.encodeToByteArray())
    }
    return current
}

@Composable
internal fun BackupControls(model: TableModel) {
    var pendingImport by rememberSaveable { mutableStateOf<String?>(null) }
    var status by rememberSaveable { mutableStateOf<String?>(null) }
    val active = model.profile.hasHeldRounds()
    val available = !active && !model.loadingProfile && !model.savingPersonal
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) model.transfer(uri, false) { status = "Резервная копия сохранена" }
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) pendingImport = uri.toString()
    }
    PanelBox {
        Section("Резервная копия")
        Caption("Личный баланс, кредиты, статистика и прогресс")
        if (active) Text("Завершите все активные раунды.", color = Muted)
        Primary("Сохранить копию", available && !model.profileLoadError) {
            status = null
            create.launch("clato-profile.json")
        }
        OutlinedButton(onClick = {
            status = null
            open.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
        }, modifier = Modifier.fillMaxWidth(), enabled = available, shape = Tile) { Text("Восстановить из файла") }
        status?.let { Text(it, color = Green) }
    }
    pendingImport?.let { source ->
        AlertDialog(
            onDismissRequest = { pendingImport = null },
            title = { Text("Восстановить профиль?") },
            text = { Text("Данные из копии заменят текущий личный профиль.") },
            confirmButton = {
                TextButton(enabled = available, onClick = {
                    pendingImport = null
                    model.transfer(source.toUri(), true) { status = "Профиль восстановлен" }
                }) { Text("Заменить профиль") }
            },
            dismissButton = { TextButton({ pendingImport = null }) { Text("Отмена") } }
        )
    }
}
