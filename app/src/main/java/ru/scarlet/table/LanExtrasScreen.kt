package ru.scarlet.table

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LanIdentity(model: TableModel) {
    PanelBox {
        Caption("АВАТАР")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            lanAvatars.forEachIndexed { index, symbol ->
                FilterChip(
                    selected = model.avatar == index,
                    onClick = { model.setAvatarIndex(index) },
                    label = { Text(symbol, fontSize = 19.sp) },
                    modifier = Modifier.semantics { contentDescription = "Аватар ${index + 1}" }
                )
            }
        }
    }
}

@Composable
internal fun LanExtras(model: TableModel, match: MatchView) {
    val enabled = !model.awaiting && !model.disconnected
    val send: (LanAction) -> Unit = { model.submitExtra(Request(op = "extra", extra = it)) }

    if (match.phase == "lobby") {
        LanRoomRules(model.hosting, match, enabled, send)
    }
    if (match.extras.rules.teams) {
        PanelBox(color = Navy) {
            Section("Команды")
            val team = match.roster.firstOrNull { it.name == match.name }?.team ?: 0
            if (match.phase == "lobby") {
                LanChips(listOf(0, 1, 2).map { it.toString() to lanTeamName(it) }, team.toString(), enabled) {
                    send(LanAction("team", team = it.toInt()))
                }
                Text("В зачёте сравнивается средний баланс команды за вычетом долгов.", color = Muted, fontSize = 13.sp)
            }
            match.extras.teams.forEach {
                LanLine(lanTeamName(it.team), "${it.average} · ${it.players} игрок.")
            }
            val winners = match.extras.winningTeams
            if (winners.isNotEmpty()) Text(
                if (winners.size > 1) "Командная ничья" else "Победила ${lanTeamName(winners.first()).lowercase()}",
                color = Gold
            )
        }
    }
    if (match.phase == "active") {
        SharedGamesPanel(model, match, enabled, send)
        if (Game.DICE in match.extras.rules.games) DuelsPanel(match, enabled, send)
    }
    if (match.phase == "lobby" || match.phase == "active" || match.extras.notices.isNotEmpty()) {
        PanelBox {
            Section("Быстрые сообщения")
            if (match.phase == "lobby" || match.phase == "active") {
                LanChips(quickLanMessages.toList(), "", enabled) { send(LanAction("notice", pick = it)) }
            }
            match.extras.notices.takeLast(6).forEach {
                LanLine("${lanAvatar(it.avatar)} ${it.name}", it.text)
            }
        }
    }
}

@Composable
private fun LanRoomRules(host: Boolean, match: MatchView, enabled: Boolean, send: (LanAction) -> Unit) {
    val current = match.extras.rules
    var editing by rememberSaveable(match.room) { mutableStateOf(false) }
    PanelBox(color = Navy) {
        Section("Правила комнаты")
        LanLine("Игры", "${current.games.size} из ${Game.entries.size}")
        LanLine("Зачёт", if (current.teams) "Командный" else "Личный")
        LanLine("Кредиты", if (current.credits) "Включены" else "Выключены")
        if (current.maxOpeningStake.isNotEmpty()) {
            LanLine("Лимит стартовой ставки", current.maxOpeningStake.prettyChips())
        }
        LanLine("Общие ставки", "${current.bettingSeconds} с")
        if (host) {
            OutlinedButton(onClick = { editing = true }, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
                Text("Настроить правила")
            }
        }
    }
    if (editing && host) {
        var teams by rememberSaveable(current.teams) { mutableStateOf(current.teams) }
        var credits by rememberSaveable(current.credits) { mutableStateOf(current.credits) }
        var stake by rememberSaveable(current.maxOpeningStake) { mutableStateOf(current.maxOpeningStake) }
        var seconds by rememberSaveable(current.bettingSeconds) { mutableStateOf(current.bettingSeconds.toString()) }
        var keys by rememberSaveable(current.games) { mutableStateOf<List<String>>(current.games.map(Game::name)) }
        val delaySeconds = seconds.toIntOrNull()?.takeIf { it in 5..30 }
        val valid = keys.isNotEmpty() && delaySeconds != null && (stake.isEmpty() || stake.chips() != null)
        AlertDialog(
            onDismissRequest = { editing = false },
            title = { Text("Правила комнаты") },
            text = {
                Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Caption("ЗАЧЁТ")
                    LanChips(listOf("solo" to "Личный", "team" to "Командный"), if (teams) "team" else "solo", true) {
                        teams = it == "team"
                    }
                    Caption("КРЕДИТЫ")
                    LanChips(listOf("yes" to "Разрешены", "no" to "Выключены"), if (credits) "yes" else "no", true) {
                        credits = it == "yes"
                    }
                    Input(stake, { stake = it }, "Максимальная стартовая ставка")
                    Text("Оставьте поле пустым для игры без лимита.", color = Muted, fontSize = 13.sp)
                    Input(seconds, { seconds = it }, "Приём общих ставок, 5–30 с")
                    Caption("РАЗРЕШЁННЫЕ ИГРЫ")
                    Game.entries.forEach { game ->
                        FilterChip(
                            selected = game.name in keys,
                            onClick = {
                                keys = if (game.name in keys) keys - game.name else keys + game.name
                            },
                            label = { Text(game.title) }
                        )
                    }
                }
            },
            dismissButton = { TextButton(onClick = { editing = false }) { Text("Назад") } },
            confirmButton = {
                TextButton(enabled = valid && enabled, onClick = {
                    send(LanAction("rules", rules = LanRules(keys.map(Game::valueOf).toSet(),
                        teams, credits, stake, checkNotNull(delaySeconds))))
                    editing = false
                }) { Text("Сохранить") }
            }
        )
    }
}

@Composable
private fun SharedGamesPanel(
    model: TableModel,
    match: MatchView,
    enabled: Boolean,
    send: (LanAction) -> Unit
) {
    val shared = match.extras.shared
    val games = listOf(Game.CRASH, Game.ROULETTE).filter { it in match.extras.rules.games }
    if (games.isEmpty()) return
    PanelBox(color = Navy) {
        Section("Общий раунд")
        if (model.hosting && shared?.status !in setOf("betting", "running")) {
            games.forEach { game ->
                OutlinedButton(
                    onClick = { send(LanAction("shared-open", game = game)) },
                    enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                ) { Text("Открыть ${game.title}") }
            }
        } else if (shared == null) {
            Text("Ведущий открывает общий Crash или Roulette.", color = Muted, fontSize = 13.sp)
        }
        if (shared != null) SharedRoundContent(model, shared, enabled, send)
    }
}

@Composable
private fun SharedRoundContent(
    model: TableModel, shared: LanSharedView, enabled: Boolean, send: (LanAction) -> Unit
) {
    var now by remember(shared.id) { mutableLongStateOf(model.tournamentTime) }
    val round = remember(shared.id, shared.startsAt, shared.flightSeed) {
        Round(Game.CRASH, "1", started = shared.startsAt, flightSeed = shared.flightSeed)
    }
    val flight = remember(shared.id) { mutableIntStateOf(flightMultiplier(round, now)) }
    val seconds = remember(shared.id) { mutableFloatStateOf(0f) }
    val live = shared.status == "betting" || shared.status == "running"
    val fps = LocalFps.current
    val lite = LocalLiteMode.current
    LaunchedEffect(shared.id, live, shared.status, fps, lite) {
        if (live) while (true) {
            if (shared.status == "running") {
                val clock = model.tournamentTime
                flight.intValue = flightMultiplier(round, clock)
                seconds.floatValue = ((clock - round.started) / 1000f).coerceIn(0f,flightSeconds(10000))
                delay(if (lite) 80L else if (fps == 30) 34L else 17L)
            } else {
                now = model.tournamentTime
                delay(150)
            }
        }
    }
    val remaining = ((shared.startsAt - now + 999) / 1000).coerceAtLeast(0)
    Caption(shared.game.title, Gold)
    when (shared.status) {
        "betting" -> {
            LanLine("Приём ставок", "$remaining с · ${shared.players} ставок")
            if (shared.stake == null) SharedBetForm(shared, enabled && remaining > 0, send)
        }
        "running" -> {
            if (shared.stake != null && shared.paid == null) {
                Primary("Забрать выигрыш", enabled) { send(LanAction("shared-cash", id = shared.id)) }
            }
            GameArt(Game.CRASH, null, round = round, flight = flight, flightTime = seconds)
        }
        "settled" -> {
            val result = shared.result
            if (result != null) {
                val label = if (shared.game == Game.CRASH) "Полёт завершился на ${formatMultiplier(result)}×"
                    else "Выпало число $result"
                Text(label, color = Gold)
                if (shared.game == Game.ROULETTE) {
                    GameArt(Game.ROULETTE, Outcome(Game.ROULETTE, label, "0", listOf(result), shared.id))
                }
            }
        }
        "cancelled" -> Text("Незаконченные ставки возвращены.", color = Muted)
    }
    shared.stake?.let { LanLine("Ваша ставка", it.prettyChips()) }
    shared.paid?.let { LanLine("Ваша выплата", it.prettyChips()) }
    shared.ownMultiplier?.let { LanLine("Вывод", "${formatMultiplier(it)}×") }
}

@Composable
private fun SharedBetForm(shared: LanSharedView, enabled: Boolean, send: (LanAction) -> Unit) {
    var stake by rememberSaveable(shared.id) { mutableStateOf("10") }
    var pick by rememberSaveable(shared.id) {
        mutableStateOf(if (shared.game == Game.ROULETTE) "red" else "")
    }
    var number by rememberSaveable(shared.id) { mutableStateOf("") }
    Input(stake, { stake = it }, "Ставка общего раунда")
    val selected = if (shared.game == Game.ROULETTE) {
        LanChips(sharedRoulettePicks.toList() + ("number" to "Число"), pick, enabled) { pick = it }
        if (pick == "number") {
            Input(number, { number = it }, "Число от 0 до 36")
            number.takeIf { it.toIntOrNull()?.let { n -> n in 0..36 } == true }
        } else pick
    } else {
        Input(pick, { pick = it }, "Автовывод × (необязательно)", KeyboardType.Decimal)
        pick.takeIf { it.isBlank() || parseAutoCashTarget(it) != null }
    }
    Primary("Поставить на общий раунд", enabled && selected != null && stake.chips() != null) {
        send(LanAction("shared-bet", id = shared.id, amount = stake, pick = checkNotNull(selected)))
    }
}

@Composable
private fun DuelsPanel(match: MatchView, enabled: Boolean, send: (LanAction) -> Unit) {
    val opponents = match.roster.filter { it.name != match.name }
    var waiting by rememberSaveable(match.room) { mutableStateOf(false) }
    var target by rememberSaveable(match.room) { mutableStateOf("") }
    var stake by rememberSaveable(match.room) { mutableStateOf("10") }
    PanelBox {
        Section("Дуэль на кубиках")
        Text("Ведущий бросает по кубику 1–100. Победитель забирает ставку соперника.", color = Muted, fontSize = 13.sp)
        val pending = match.extras.duels.any { it.fromRoll == null }
        OutlinedButton(onClick = { waiting = !waiting }, modifier = Modifier.fillMaxWidth(),
            enabled = enabled && !pending && opponents.isNotEmpty()) {
            Text(if (waiting) "Скрыть приглашение" else "Вызвать игрока")
        }
        if (waiting && !pending) {
            LanChips(opponents.map { it.name to "${lanAvatar(it.avatar)} ${it.name}" }, target, enabled) { target = it }
            Input(stake, { stake = it }, "Ставка каждого игрока")
            Primary("Отправить вызов", enabled && target.isNotEmpty() && stake.chips() != null) {
                send(LanAction("duel-offer", amount = stake, target = target))
                waiting = false
            }
        }
        match.extras.duels.forEach { duel ->
            HorizontalDivider(color = Line)
            Text("${duel.from} · ${duel.to} · ${duel.stake.prettyChips()} фишек", color = Gold)
            if (duel.fromRoll != null && duel.toRoll != null) {
                val result = when {
                    duel.fromRoll > duel.toRoll -> "Победил игрок ${duel.from}"
                    duel.fromRoll < duel.toRoll -> "Победил игрок ${duel.to}"
                    else -> "Ничья"
                }
                Text("${duel.fromRoll} : ${duel.toRoll} · $result", color = Paper)
            } else if (duel.to == match.name) {
                Primary("Принять дуэль", enabled) { send(LanAction("duel-answer", id = duel.id, enabled = true)) }
                OutlinedButton(onClick = { send(LanAction("duel-answer", id = duel.id)) }, enabled = enabled) {
                    Text("Отклонить")
                }
            } else Text("Ожидаем решения", color = Muted)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LanChips(options: List<Pair<String, String>>, selected: String, enabled: Boolean, pick: (String) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEach { (key, label) ->
            FilterChip(selected = key == selected, onClick = { pick(key) }, enabled = enabled, label = { Text(label) })
        }
    }
}

@Composable
private fun LanLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, modifier = Modifier.weight(1f), color = Paper)
        Text(value, modifier = Modifier.weight(1f, fill = false), color = Gold)
    }
}
