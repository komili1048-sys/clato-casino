package ru.scarlet.table

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.math.BigDecimal
import java.math.BigInteger
import java.math.RoundingMode

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun GameScreen(
    game: Game,
    wallet: Wallet,
    waitMessage: String?,
    refill: ((String, () -> Unit) -> Unit)?,
    reconnect: (() -> Unit)?,
    now: () -> Long,
    play: (Move) -> Unit
) {
    val round = wallet.round(game)
    val outcome = wallet.outcome(game)
    val frozen = waitMessage != null
    val controls = rememberSaveableStateHolder()
    val resultArea = remember(game) { BringIntoViewRequester() }
    var shownOutcome by remember(game) { mutableStateOf(outcome?.number) }
    var rulesOpen by rememberSaveable(game) { mutableStateOf(false) }
    var resultOpen by rememberSaveable(game) { mutableStateOf(false) }
    if (game == Game.CRASH && round != null) {
        val flight = remember(round.started) { mutableIntStateOf(flightMultiplier(round, now())) }
        val timeSource by rememberUpdatedState(now)
        val lite = LocalLiteMode.current
        val fps = LocalFps.current
        val flightTime = remember(round.started) { mutableFloatStateOf(flightSeconds(flight.intValue)) }
        val cashControl = remember { BringIntoViewRequester() }
        ActiveRound(round, wallet.balance.bi(), frozen, play, Modifier.bringIntoViewRequester(cashControl), flight)
        GameArt(game, outcome, round = round, flight = flight, flightTime = flightTime)
        GameHeader(game, wallet.balance, round.stake, waitMessage) { rulesOpen = true }
        LaunchedEffect(round.started, lite, fps) {
            var nextReadout = 0L
            var nextFrame = 0L
            val interval = if (fps > 0) 1_000_000_000L / fps else 0L
            while (true) {
                if (lite) {
                    delay(50)
                } else {
                    val frame = withFrameNanos { it }
                    if (frame + 350_000L < nextFrame) continue
                    nextFrame = (nextFrame + interval).coerceAtLeast(frame + interval / 2)
                }
                val nowMs = timeSource()
                // Position is read only by Canvas. Limit costly payout text updates to 20 Hz.
                flightTime.floatValue = ((nowMs - round.started) / 1000f).coerceIn(0f, flightSeconds(10000))
                if (nowMs >= nextReadout || nowMs < nextReadout - 50) {
                    flight.intValue = flightMultiplier(round, nowMs)
                    nextReadout = nowMs + 50
                }
            }
        }
        LaunchedEffect(round.started) {
            withFrameNanos { }
            cashControl.bringIntoView()
        }
    } else {
        if (round != null) {
            GameHeader(game, wallet.balance, round.stake, waitMessage) { rulesOpen = true }
            ActiveRound(round, wallet.balance.bi(), frozen, play)
        } else {
            val resultModifier = Modifier.bringIntoViewRequester(resultArea)
            val actionArt = game in animatedDraws
            controls.SaveableStateProvider(game) {
                BetForm(
                    game, wallet.balance.bi(), frozen, outcome.takeUnless { game == Game.CRASH }, resultModifier, play,
                    refill = refill, reconnect = reconnect,
                    header = {
                        GameHeader(game, wallet.balance, null, waitMessage) { rulesOpen = true }
                        if (game == Game.CRASH) {
                            CrashHistory(wallet.crashHistory)
                            if (outcome != null) {
                                PanelBox(resultModifier) { OutcomeSummary(outcome) { resultOpen = true } }
                            }
                        }
                        if (!actionArt) GameArt(game, outcome)
                    },
                    viewResult = { resultOpen = true },
                    drawStage = if (actionArt) ({ risk, slotsExtended, plinkoRows ->
                        val artOutcome = outcome?.takeIf { previous ->
                            when (game) {
                                Game.SLOTS -> (previous.pick == SLOT_EXTENDED_PICK) == slotsExtended
                                Game.PLINKO -> DrawRisk.fromKey(previous.pick) == risk && previous.plinkoRows == plinkoRows
                                Game.WHEEL -> DrawRisk.fromKey(previous.pick) == risk
                                else -> true
                            }
                        }
                        GameArt(game, artOutcome, drawRisk = risk, slotsExtended = slotsExtended, plinkoRows = plinkoRows)
                    }) else null
                )
            }
        }
    }

    LaunchedEffect(outcome?.number) {
        val number = outcome?.number ?: return@LaunchedEffect
        if (shownOutcome != number) {
            shownOutcome = number
            withFrameNanos { }
            resultArea.bringIntoView()
        }
    }
    if (outcome != null && resultOpen) {
        OutcomeDialog(outcome) { resultOpen = false }
    }
    if (rulesOpen) GameRules(game) { rulesOpen = false }
}

private val animatedDraws = setOf(Game.SLOTS, Game.ROULETTE, Game.PLINKO, Game.WHEEL)

@Composable
private fun GameHeader(game: Game, balance: String, stake: String?, waitMessage: String?, openRules: () -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Caption("ДОСТУПНО")
                Text("${balance.prettyChips()} фишек", Modifier.reveal(balance, 4), color = Gold,
                    fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            }
            FilledTonalButton(onClick = openRules, shape = Tile, colors = ButtonDefaults.filledTonalButtonColors(
                containerColor = Navy, contentColor = Paper)) { Text("Правила") }
        }
        Text(game.description, color = Muted, fontSize = 14.sp, lineHeight = 19.sp)
        if (stake != null) Text("Ставка в игре · ${stake.prettyChips()}", color = Muted, fontSize = 13.sp)
        if (waitMessage != null) Text(waitMessage, color = Gold, fontSize = 13.sp)
    }
}

@Composable
private fun BetForm(
    game: Game,
    balance: BigInteger,
    frozen: Boolean,
    outcome: Outcome?,
    modifier: Modifier,
    play: (Move) -> Unit,
    refill: ((String, () -> Unit) -> Unit)?,
    reconnect: (() -> Unit)?,
    header: @Composable () -> Unit,
    viewResult: () -> Unit,
    drawStage: (@Composable (DrawRisk, Boolean, Int) -> Unit)?
) {
    var pick by rememberSaveable(game) { mutableStateOf(betOptions(game).firstOrNull()?.key.orEmpty()) }
    var value by rememberSaveable(game) {
        mutableStateOf(when (game) {
            Game.CRASH -> ""
            Game.DICE -> "25"
            Game.LIMBO -> "1,5"
            else -> "0"
        })
    }
    var marks by rememberSaveable(game) { mutableStateOf<List<Int>>(emptyList()) }
    var rouletteBets by rememberSaveable { mutableStateOf<Map<String, String>>(emptyMap()) }
    var slotExtended by rememberSaveable { mutableStateOf(outcome?.pick == SLOT_EXTENDED_PICK) }
    var slotLines by rememberSaveable { mutableStateOf(slotExtendedPaylines.indices.toList()) }
    var ballCount by rememberSaveable(game) { mutableStateOf("1") }
    var plinkoRows by rememberSaveable { mutableIntStateOf(outcome?.plinkoRows?.takeIf { it in plinkoRowCounts } ?: 8) }
    var mineInput by rememberSaveable(game) { mutableStateOf("1") }
    var second by rememberSaveable { mutableStateOf(SecondBet()) }
    var drawRisk by rememberSaveable(game) {
        mutableStateOf(outcome?.let { DrawRisk.fromKey(it.pick) } ?: DrawRisk.BALANCED)
    }
    val balls = ballCount.toIntOrNull()?.takeIf { it in 1..MAX_PLINKO_BALLS }
    val mines = mineInput.toIntOrNull()?.takeIf { it in mineCounts }
    val betsTotal = rouletteBets.values.fold(zero) { sum, amount -> sum + amount.bi() }
    val units = when (game) {
        Game.SLOTS -> if (slotExtended) slotLines.size.coerceAtLeast(1) else slotPaylines.size
        Game.PLINKO -> balls ?: 1
        else -> 1
    }
    val chipBudget = when (game) {
        Game.ROULETTE -> (balance - betsTotal).max(zero)
        Game.CRASH -> (balance - (if (second.enabled) second.amount.chips() ?: zero else zero)).max(zero)
        else -> balance
    }
    val maxPerUnit = chipBudget / units.toBigInteger()
    val minStake = if (game == Game.POKER) BigInteger.valueOf(2) else BigInteger.ONE
    val defaultStake = if (game == Game.SLOTS) BigInteger.valueOf(2) else BigInteger.TEN
    var stake by rememberSaveable(game) { mutableStateOf(maxPerUnit.min(defaultStake).max(minStake).toString()) }
    val amount = stake.chips()
    val stakeError = when {
        game == Game.ROULETTE && maxPerUnit < minStake -> null
        maxPerUnit < minStake -> "Недостаточно фишек для общей ставки"
        amount == null -> "Введите целое положительное число"
        amount < minStake -> "Стек начинается с 2 фишек"
        amount > maxPerUnit -> "Общая ставка превышает доступный баланс"
        else -> null
    }
    val choices = betOptions(game)
    val chosenOption = choices.find { it.key == pick }
    val threshold = value.toIntOrNull()?.takeIf { it in 2..99 }
    val target = if (game == Game.LIMBO) parseLimboTarget(value)?.let { BigDecimal.valueOf(it.toLong(), 2) } else null
    val autoCashTarget = if (game == Game.CRASH) parseAutoCashTarget(value) else null
    val selectionReady = when (game) {
        Game.CRASH -> (value.isBlank() || autoCashTarget != null) && second.valid(balance, amount)
        Game.ROULETTE -> betsTotal > zero && betsTotal <= balance
        Game.SLOTS -> !slotExtended || slotLines.isNotEmpty()
        Game.MINES -> mines != null
        Game.DICE -> threshold != null
        Game.LIMBO -> target != null
        Game.KENO -> marks.size == 5
        Game.PLINKO -> balls != null
        else -> true
    }
    val validStake = amount.takeIf { stakeError == null && selectionReady }
    val canPlaceRoulette = amount != null && amount <= chipBudget
    val focus = LocalFocusManager.current

    val minimum = units.toBigInteger() * minStake
    val needsRefill = refill != null && balance < minimum
    var refillOpen by rememberSaveable { mutableStateOf(false) }
    if (refillOpen && refill != null) {
        RefillDialog(frozen, { refillOpen = false }) { amount ->
            refill(amount) { refillOpen = false }
        }
    }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            header()
            PanelBox {
                Caption(if (game == Game.POKER) "СТЕК НА РАЗДАЧУ" else "СТАВКА", Gold)
                val stakeLabel = when (game) {
                    Game.POKER -> "Фишки за столом"
                    Game.SLOTS -> if (slotExtended) "Фишек за линию" else "Фишек за линию (5 линий)"
                    Game.ROULETTE -> "Фишек на клетку"
                    Game.PLINKO -> "Фишек за шар"
                    else -> "Сумма в фишках"
                }
                GameInput(stake, { stake = it }, stakeLabel, frozen, error = stakeError)
                QuickChips(stake, maxPerUnit, minStake, defaultStake, frozen,
                    validUnits = game != Game.PLINKO || balls != null) {
                    focus.clearFocus()
                    stake = it
                }
                if (game == Game.SLOTS) {
                    Caption("РАЗМЕР БАРАБАНОВ", Gold)
                    BetChoices(listOf(BetOption("classic", "3 × 3"), BetOption("extended", "5 × 3")),
                        if (slotExtended) "extended" else "classic", !frozen) { slotExtended = it == "extended" }
                    if (slotExtended) {
                        SlotLinePicker(slotLines, !frozen) { slotLines = it }
                    }
                }
                if (game == Game.PLINKO) {
                    GameInput(ballCount, { ballCount = it }, "Количество шаров", frozen,
                        error = if (balls == null) "От 1 до $MAX_PLINKO_BALLS шаров" else null)
                    BetChoices(listOf(1, 5, 10, MAX_PLINKO_BALLS).map { BetOption(it.toString(), it.toString()) },
                        ballCount, !frozen) { ballCount = it }
                    Caption("РЯДЫ ПРЕПЯТСТВИЙ")
                    BetChoices(plinkoRowCounts.map { BetOption(it.toString(), it.toString()) },
                        plinkoRows.toString(), !frozen) { plinkoRows = it.toInt() }
                }
                if (game.hasDrawRisk) {
                    Caption("РЕЖИМ РИСКА")
                    BetChoices(DrawRisk.entries.map { BetOption(it.key, it.title) }, drawRisk.key, !frozen) {
                        drawRisk = checkNotNull(DrawRisk.fromKey(it))
                    }
                    Text(drawRisk.summary(game, plinkoRows), color = Gold, fontSize = 13.sp)
                    if (game == Game.PLINKO) PlinkoPayoutTable(drawRisk, plinkoRows)
                }
                if (game == Game.MINES) {
                    GameInput(mineInput, { mineInput = it }, "Количество мин · 1–24", frozen,
                        error = if (mines == null) "Укажите от 1 до 24 мин" else null)
                    BetChoices(listOf(1, 3, 5, 10, 24).map { BetOption(it.toString(), it.toString()) },
                        mineInput, !frozen) { mineInput = it }
                    if (mines != null) {
                        Text("Шанс открыть первую безопасную клетку · ${mineSafetyPercent(MINE_BOARD_SIZE, mines)}%",
                            color = Gold, fontSize = 13.sp)
                        MinesPayoutTable(mines, validStake)
                    }
                }
                if (game == Game.SLOTS || (game == Game.PLINKO && balls != null)) {
                    val totalStake = amount?.multiply(units.toBigInteger())
                    BetMetric("Общая ставка", totalStake?.chipLabel() ?: "—")
                    if (amount == maxPerUnit && totalStake != null && totalStake < balance) {
                        BetMetric("Останется на балансе", (balance - totalStake).chipLabel())
                    }
                }
                if (choices.isNotEmpty()) {
                    BetChoices(choices, pick, !frozen) { pick = it }
                }
                when (game) {
                    Game.CRASH -> {
                        val error = if (value.isNotBlank() && autoCashTarget == null)
                            "От 1,01 до 99,99, до двух знаков после запятой" else null
                        GameInput(value, { value = it }, "Автовывод ×", frozen, KeyboardType.Decimal, error)
                        BetChoices(
                            listOf(BetOption("", "Вручную"), BetOption("1,5", "1,5×"), BetOption("2", "2×"), BetOption("3", "3×")),
                            if (value.isBlank()) "" else autoCashTarget?.let {
                                BigDecimal.valueOf(it.toLong(), 2).displayNumber()
                            }.orEmpty().ifBlank { value },
                            !frozen
                        ) { value = it }
                        if (validStake != null && autoCashTarget != null) {
                            val targetPayout = validStake * autoCashTarget.toBigInteger() / BigInteger.valueOf(100)
                            BetMetric("Если автовывод сработает", targetPayout.chipLabel())
                        }
                        CrashOptions(balance, !frozen, second) { second = it }
                    }
                    Game.ROULETTE -> {
                        BetMetric("Общая ставка", betsTotal.chipLabel())
                        BetMetric("Можно добавить", chipBudget.chipLabel())
                        RouletteBettingTable(
                            rouletteBets, !frozen && canPlaceRoulette, !frozen,
                            place = { cell ->
                                if (amount != null && canPlaceRoulette) {
                                    focus.clearFocus()
                                    val prior = rouletteBets[cell]?.bi() ?: zero
                                    rouletteBets = rouletteBets + (cell to (prior + amount).toString())
                                }
                            },
                            remove = { cell -> rouletteBets = rouletteBets - cell },
                            clear = { rouletteBets = emptyMap() }
                        )
                    }
                    Game.DICE -> {
                        GameInput(value, { value = it }, "Порог 2–99", frozen,
                            error = if (threshold == null) "Укажите число от 2 до 99" else null)
                        BetChoices(listOf("25", "50", "75").map { BetOption(it, it) }, value, !frozen) { value = it }
                        if (threshold != null) {
                            val wins = diceWinningNumbers(pick, threshold)
                            val range = if (pick == "over") "${threshold + 1}–100" else "1–${threshold - 1}"
                            val multiplier = diceWinMultiplier(wins).displayNumber()
                            Text("Выигрышные числа $range · шанс $wins% · выплата ≈ $multiplier×", color = Gold, fontSize = 13.sp)
                            if (validStake != null) {
                                BetMetric("Выплата при победе", dicePayout(validStake, wins).chipLabel())
                            }
                        }
                    }
                    Game.LIMBO -> {
                        GameInput(value, { value = it }, "Цель от 1,01× до 100×", frozen, KeyboardType.Decimal,
                            if (target == null) "Укажите число с точностью до двух знаков" else null)
                        BetChoices(listOf("1,2", "1,5", "2", "3").map { BetOption(it, "$it×") },
                            target?.displayNumber().orEmpty(), !frozen) { value = it }
                        if (target != null) {
                            val percent = BigDecimal(97).divide(target, 2, RoundingMode.DOWN).displayNumber()
                            Text("Шанс достижения цели ≈ $percent%", color = Gold, fontSize = 13.sp)
                            if (validStake != null) {
                                BetMetric("Выплата при достижении цели", payoutAt(validStake, target).chipLabel())
                            }
                        }
                    }
                    Game.KENO -> {
                        val selectionFull = marks.size == 5
                        Text("Выбрано ${marks.size} из 5", color = Gold, fontWeight = FontWeight.Medium)
                        GameActionPair("Случайные числа", "Очистить", !frozen,
                            { marks = (1..20).shuffled().take(5).sorted() }, { marks = emptyList() },
                            alternativeEnabled = !frozen && marks.isNotEmpty())
                        NumberBoard(1..20, 5, cells = { n ->
                            val picked = n in marks
                            Cell(n.toString(), picked, playable = picked || !selectionFull)
                        }, enabled = !frozen) { n ->
                            if (n in marks || !selectionFull) marks = if (n in marks) marks - n else marks + n
                        }
                        if (selectionFull) Text("Снимите отметку с числа, чтобы заменить его.", color = Muted, fontSize = 13.sp)
                    }
                    else -> Unit
                }
                val conditionalMultiplier = chosenOption?.multiplier
                if (validStake != null && conditionalMultiplier != null) {
                    val multiplier = conditionalMultiplier.toBigDecimal()
                    BetMetric("Выплата при победе", payoutAt(validStake, multiplier).chipLabel())
                }
                Column(
                    modifier = if (drawStage != null) modifier else Modifier,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    drawStage?.invoke(drawRisk, slotExtended, plinkoRows)
                    if (outcome != null) {
                        HorizontalDivider(color = Line)
                        OutcomeSummary(outcome, if (drawStage == null) modifier else Modifier, viewResult)
                    }
                }
            }
        }
        when {
            reconnect != null -> Primary("Повторить подключение", onClick = reconnect)
            needsRefill -> Primary("Пополнить баланс", !frozen) {
                focus.clearFocus()
                refillOpen = true
            }
            game != Game.ROULETTE && amount != null && amount > maxPerUnit && maxPerUnit >= minStake ->
                Primary("Снизить ставку до ${maxPerUnit.toString().prettyChips()}", !frozen) {
                    stake = maxPerUnit.toString()
                }
            else -> {
                val total = if (game == Game.ROULETTE) betsTotal.takeIf { selectionReady }
                    else validStake?.let { value ->
                        value * units.toBigInteger() + if (game == Game.CRASH && second.enabled) second.amount.bi() else zero
                    }
                val choice = when (game) {
                    Game.DICE -> "${chosenOption?.title} $threshold"
                    Game.ROULETTE -> "Клеток со ставкой · ${rouletteBets.size}"
                    Game.BACCARAT, Game.DRAGON -> chosenOption?.title
                    Game.PLINKO -> "${drawRisk.title} · шаров $balls · рядов $plinkoRows"
                    Game.WHEEL -> drawRisk.title
                    Game.MINES -> "Мин на поле · $mines"
                    Game.CRASH -> autoCashTarget?.let { "Автовывод ${formatMultiplier(it)}×" } ?: "Вручную"
                    Game.LIMBO -> "Цель ${target?.displayNumber()}×"
                    Game.KENO -> marks.joinToString(" ")
                    else -> null
                }
                val hint = when {
                    game == Game.ROULETTE && betsTotal == zero -> "Выберите клетку на поле, чтобы поставить фишки"
                    game == Game.ROULETTE && betsTotal > balance -> "Общая ставка превышает доступный баланс"
                    game != Game.ROULETTE && stakeError != null -> stakeError
                    game == Game.SLOTS && slotExtended && slotLines.isEmpty() -> "Выберите хотя бы одну линию"
                    game == Game.KENO && !selectionReady -> "Выберите ещё ${5 - marks.size} из 20"
                    !selectionReady -> "Проверьте параметры раунда"
                    else -> "Ставка · ${total.toString().prettyChips()}" + (choice?.let { "   /   $it" } ?: "")
                }
                Text(hint, color = if (total == null) Scarlet else Muted, fontSize = 13.sp,
                    maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                Primary(game.startLabel, !frozen && (game == Game.ROULETTE || stakeError == null) && selectionReady) {
                    focus.clearFocus()
                    val selection = when {
                        game == Game.SLOTS && slotExtended -> SLOT_EXTENDED_PICK
                        game == Game.BLACKJACK -> BLACKJACK_ADVANCED_PICK
                        game == Game.POKER -> POKER_PERSONALITIES_PICK
                        game == Game.LIMBO || game == Game.CRASH -> value
                        game.hasDrawRisk -> drawRisk.key
                        else -> pick
                    }
                    val numbers = when (game) {
                        Game.DICE -> listOfNotNull(threshold)
                        Game.PLINKO -> listOf(checkNotNull(balls), plinkoRows)
                        Game.MINES -> listOf(checkNotNull(mines))
                        Game.SLOTS -> if (slotExtended) slotLines else emptyList()
                        else -> marks
                    }
                    play(Move(
                        game, amount = stake, pick = selection, marks = numbers,
                        rouletteBets = if (game == Game.ROULETTE) rouletteBets.map { (cell, value) -> RouletteWager(cell, value) }
                            else emptyList(),
                        second = second.takeIf { game == Game.CRASH && it.enabled }
                    ))
                }
            }
        }
    }
}

@Composable
private fun RefillDialog(frozen: Boolean, dismiss: () -> Unit, confirm: (String) -> Unit) {
    var amount by rememberSaveable { mutableStateOf("1000") }
    AlertDialog(
        shape = Tile,
        onDismissRequest = { if (!frozen) dismiss() },
        title = { Text("Пополнить баланс") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Для новой ставки не хватает фишек. Пополнение виртуальное и бесплатное.", color = Muted)
                Input(amount, { amount = it }, "Сколько добавить", enabled = !frozen)
            }
        },
        confirmButton = { TextButton({ confirm(amount) }, enabled = !frozen && amount.chips() != null) {
            Text("Пополнить")
        } },
        dismissButton = { TextButton(dismiss, enabled = !frozen) { Text("Отмена") } }
    )

}

private val Game.startLabel: String get() = when (this) {
    Game.SLOTS -> "Крутить барабаны"
    Game.ROULETTE, Game.WHEEL -> "Крутить колесо"
    Game.BLACKJACK, Game.POKER -> "Начать раздачу"
    Game.CRASH -> "Начать полёт"
    Game.PLINKO -> "Запустить Plinko"
    Game.MINES -> "Открыть поле"
    Game.DICE -> "Бросить кубик"
    Game.KENO -> "Начать тираж"
    Game.HILO, Game.BACCARAT, Game.DRAGON -> "Раздать карты"
    Game.LIMBO -> "Проверить цель"
}

private data class BetOption(val key: String, val title: String, val multiplier: String? = null)

private fun betOptions(game: Game): List<BetOption> = when (game) {
    Game.BACCARAT -> listOf(BetOption("Player", "Player", "2"), BetOption("Banker", "Banker", "1.95"), BetOption("Tie", "Tie", "9"))
    Game.DRAGON -> listOf(BetOption("Dragon", "Dragon", "2"), BetOption("Tiger", "Tiger", "2"), BetOption("Tie", "Tie", "16"))
    Game.DICE -> listOf(BetOption("over", "Строго выше"), BetOption("under", "Строго ниже"))
    else -> emptyList()
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BetChoices(items: List<BetOption>, selected: String, enabled: Boolean, choose: (String) -> Unit) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items.forEach { option ->
            FilterChip(option.key == selected, { choose(option.key) }, enabled = enabled, shape = Tile,
                label = { Text(option.title + option.multiplier?.let { " · ${it.replace('.', ',')}×" }.orEmpty()) })
        }
    }
}

@Composable
private fun QuickChips(
    stake: String,
    balance: BigInteger,
    min: BigInteger,
    default: BigInteger,
    frozen: Boolean,
    validUnits: Boolean,
    setStake: (String) -> Unit
) {
    val options = listOf(min, default, BigInteger.valueOf(5), BigInteger.TEN, BigInteger.valueOf(25))
        .distinct().sorted().filter { it <= balance }
    val maximum = balance.toString()
    val canMax = validUnits && balance >= min
    val labels = options.map { it.toString() } + "max"
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val perRow = if (maxWidth / labels.size >= 48.dp * LocalDensity.current.fontScale) labels.size
            else (labels.size + 1) / 2
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            labels.chunked(perRow).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (label in row) {
                        val all = label == "max"
                        val selected = if (canMax && stake == maximum) all else stake == label
                        val enabled = !frozen && (!all || canMax)
                        val fill = if (selected) ActiveGold else Navy
                        val color = when {
                            !enabled -> Muted
                            selected -> Ink
                            all -> Gold
                            else -> Paper
                        }
                        Surface(onClick = { setStake(if (all) maximum else label) },
                            enabled = enabled, modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                                .semantics { this.selected = selected },
                            color = fill, border = if (selected) null else Edge, shape = Tile) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(label, color = color, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GameInput(
    value: String,
    change: (String) -> Unit,
    label: String,
    frozen: Boolean,
    keyboard: KeyboardType = KeyboardType.Number,
    error: String? = null
) {
    val focus = LocalFocusManager.current
    OutlinedTextField(value, change, Modifier.fillMaxWidth(), enabled = !frozen, singleLine = true,
        label = { Text(label) }, shape = Tile, isError = error != null,
        supportingText = error?.let { message -> { Text(message) } },
        keyboardOptions = KeyboardOptions(keyboardType = keyboard, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }))
}

private fun BigDecimal.displayNumber(): String = stripTrailingZeros().toPlainString().replace('.', ',')

private fun BigInteger.chipLabel(signed: Boolean = false): String {
    val prefix = if (signed && signum() > 0) "+" else ""
    return "$prefix${toString().prettyChips()} фишек"
}

private fun payoutAt(stake: BigInteger, multiplier: BigDecimal): BigInteger =
    (stake.toBigDecimal() * multiplier).toBigInteger()

private fun mineSafetyPercent(cells: Int, mines: Int): String =
    BigDecimal(100 * (cells - mines)).divide(BigDecimal(cells), 1, RoundingMode.DOWN).displayNumber()

@Composable
private fun ActiveRound(
    round: Round,
    balance: BigInteger,
    frozen: Boolean,
    play: (Move) -> Unit,
    modifier: Modifier = Modifier,
    flight: IntState? = null
) {
    val focus = LocalFocusManager.current
    fun act(kind: String, amount: String = "", marks: List<Int> = emptyList()) {
        focus.clearFocus()
        play(Move(round.game, kind, amount = amount, marks = marks))
    }

    PanelBox(modifier) {
        when (round.game) {
            Game.BLACKJACK -> BlackjackRound(round, balance, frozen) { act(it) }
            Game.CRASH -> CrashControls(round, checkNotNull(flight), frozen, play)
            Game.MINES -> {
                val opened = round.selected.size
                val mines = round.mineCount
                val safe = MINE_BOARD_SIZE - mines
                Caption("ПОЛЕ 5×5 · МИН: $mines", Gold)
                BetMetric("Безопасных клеток", "$opened из $safe")
                BetMetric("Шанс на следующий ход", "${mineSafetyPercent(MINE_BOARD_SIZE - opened, mines)}%")
                NumberBoard(0..24, 5, cells = { n ->
                    val safe = n in round.selected
                    Cell(if (safe) "◆" else (n + 1).toString(), safe,
                        tone = if (safe) safeTone else Navy,
                        playable = !safe, description = if (safe) "Клетка ${n + 1}, безопасна" else "Открыть клетку ${n + 1}",
                        tile = if (safe) R.drawable.mines_safe else R.drawable.mines_closed)
                }, enabled = !frozen) { act("reveal", marks = listOf(it)) }
                if (opened > 0) {
                    BetMetric("Текущий множитель", "${mineMultiplier(opened, mines)}×")
                    BetMetric("Можно забрать", minePayout(round.stake.bi(), opened, mines).chipLabel())
                } else {
                    Text("Вывод станет доступен после первой безопасной клетки.", color = Muted, fontSize = 13.sp)
                }
                Primary("Забрать выигрыш", !frozen && opened > 0) { act("cash") }
                MinesPayoutTable(mines, round.stake.bi(), opened)
            }
            Game.HILO -> {
                CardHandView("Открытая карта", round.cards, faceDown = 1)
                val card = round.cards.first()
                for ((kind, label) in listOf("higher" to "Выше", "lower" to "Ниже")) {
                    val multiplier = hiLoMultiplier(card, kind)
                    val chance = hiLoWinningCards(card, kind)
                    Surface(
                        onClick = { act(kind) }, enabled = !frozen && multiplier != null,
                        modifier = Modifier.fillMaxWidth(),
                        shape = Tile, color = Navy
                    ) {
                        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            ArtworkImage(if (kind == "higher") R.drawable.hilo_up else R.drawable.hilo_down,
                                Modifier.size(34.dp), sampleSize = 2)
                            Column(Modifier.weight(1f)) {
                                Text(if (multiplier == null) "$label · нет подходящих карт" else "$label · $multiplier×",
                                    color = if (frozen || multiplier == null) Muted else Paper, fontWeight = FontWeight.Bold)
                                if (chance > 0) Text("Выигрышных карт: $chance из 51", color = Muted, fontSize = 13.sp)
                            }
                        }
                    }
                }
                Text("При равном ранге ставка вернётся.", color = Muted, fontSize = 13.sp)
            }
            Game.POKER -> round.poker?.let { table ->
                PokerRound(table, frozen, act = { kind, amount -> act(kind, amount) })
            }
            else -> Unit
        }
    }
}

@Composable
private fun BlackjackRound(round: Round, balance: BigInteger, frozen: Boolean, act: (String) -> Unit) {
    val state = round.blackjack
    val currentHand = state?.let { it.hands.getOrNull(it.activeIndex) }
    val cards = currentHand?.cards ?: round.cards
    val stake = (currentHand?.stake ?: round.stake).bi()
    val dealerCard = round.house.take(1)
    if ((state == null || state.hands.size == 1) && LocalDensity.current.fontScale < 1.2f && cards.size <= 5) {
        GameArt(Game.BLACKJACK, outcome = null, round = round,
            modifier = Modifier.semantics {
                contentDescription = "Дилер ${cardsText(dealerCard)} и закрытая карта. " +
                    "Ваша рука ${cardsText(cards)}, очков ${blackjackTotal(cards)}."
            })
    } else {
        CardHandView("Дилер", dealerCard, faceDown = 1)
        if (state == null || state.hands.size == 1) {
            CardHandView("Ваша рука", cards, points = blackjackTotal(cards).toString())
        } else {
            state.hands.forEachIndexed { index, hand ->
                val active = index == state.activeIndex && !hand.ended
                CardHandView("Рука ${index + 1}${if (active) " · ваш ход" else ""}", hand.cards,
                    points = "${blackjackTotal(hand.cards)} очков")
                BetMetric("Ставка руки ${index + 1}", hand.stake.bi().chipLabel())
            }
        }
    }
    if (state?.insuranceOffered == true) {
        val cost = blackjackInsuranceCost(round)
        Caption("СТРАХОВКА", Gold)
        Text("У дилера открыт туз. Страховка выплачивает 3×, если у него Blackjack.", color = Muted, fontSize = 13.sp)
        BetMetric("Стоимость", cost.chipLabel())
        GameActionPair("Взять страховку", "Отказаться", !frozen && cost > zero && balance >= cost,
            { act("insure") }, { act("decline") }, alternativeEnabled = !frozen)
        return
    }
    if (state != null && state.insuranceStake.bi() > zero) {
        BetMetric("Страховка", state.insuranceStake.bi().chipLabel())
    }
    val enabled = !frozen && currentHand?.ended != true
    GameActionPair("Взять карту", "Остановиться", enabled, { act("hit") }, { act("stand") })
    val canDouble = cards.size == 2 && currentHand?.splitAces != true && balance >= stake
    OutlinedButton(onClick = { act("double") }, shape = Tile, modifier = Modifier.fillMaxWidth(), enabled = enabled && canDouble) {
        Text("Удвоить ставку")
    }
    if (cards.size == 2 && balance < stake) {
        Text("Для удвоения нужна дополнительная ставка ${stake.chipLabel()}.", color = Muted, fontSize = 13.sp)
    }
    if (state != null && cards.size == 2 && cardRank(cards.first()) == cardRank(cards.last()) && currentHand?.splitAces != true) {
        OutlinedButton(onClick = { act("split") }, shape = Tile, modifier = Modifier.fillMaxWidth(),
            enabled = enabled && canSplitBlackjack(round, balance.toString())) {
            Text("Разделить карты · ${stake.chipLabel()}")
        }
    }
}

@Composable
private fun PokerRound(table: PokerTable, frozen: Boolean, act: (String, String) -> Unit) {
    var raise by rememberSaveable(table.visible, table.price) { mutableStateOf("") }
    var tableLog by rememberSaveable { mutableStateOf(false) }
    Caption(Poker.streets.getValue(table.visible).uppercase(), Gold)
    val committed = table.seats.fold(zero) { sum, seat -> sum + seat.total.bi() }
    BetMetric("Банк", committed.toString().prettyChips())
    CardHandView("Общие карты", table.board.take(table.visible), faceDown = 5 - table.visible)
    CardHandView("Ваша рука", table.seats.first().hole, points = "${table.seats.first().stack.prettyChips()} фишек")
    val canCheck = table.toCall() == zero
    val stack = table.seats.first().stack.bi()
    val call = table.toCall().min(stack)
    BetMetric("До уравнивания", call.toString().prettyChips())
    GameActionPair(
        if (canCheck) "Чек" else "Колл · ${call.toString().prettyChips()}", "Фолд", !frozen,
        { act(if (canCheck) "check" else "call", "") }, { act("fold", "") }
    )
    if (table.canRaise()) {
        val lower = table.minTarget().min(table.maxTarget())
        val higher = table.maxTarget()
        val amount = raise.chips()
        val valid = amount != null && amount in lower..higher
        BetMetric("Рейз до", "${lower.toString().prettyChips()}–${higher.toString().prettyChips()}")
        GameInput(raise, { raise = it }, "Общая ставка на улице", frozen,
            error = if (raise.isNotEmpty() && !valid) "Сумма вне диапазона" else null)
        if (higher > lower) {
            BetChoices(listOf(BetOption(lower.toString(), "Минимум"), BetOption(higher.toString(), "Весь стек")),
                raise, !frozen) { raise = it }
        }
        if (valid) BetMetric("Добавится к ставке", (amount - table.seats.first().street.bi()).chipLabel())
        OutlinedButton(onClick = { act("raise", raise) }, shape = Tile, modifier = Modifier.fillMaxWidth(), enabled = !frozen && valid) {
            Text("Сделать рейз")
        }
    }
    if (table.canRaise() || table.toCall() >= stack) {
        OutlinedButton(onClick = { act("allin", "") }, shape = Tile, modifier = Modifier.fillMaxWidth(), enabled = !frozen) {
            Text("Олл-ин")
        }
    }
    HorizontalDivider(color = Line)
    table.seats.drop(1).forEachIndexed { index, seat ->
        val status = when {
            seat.folded -> "Фолд"
            seat.stack == "0" -> "Олл-ин"
            else -> "Вклад ${seat.street.prettyChips()}"
        }
        val opponent = seat.personality?.let { "Бот ${index + 1} · ${it.title}" } ?: "Бот ${index + 1}"
        BetMetric("$opponent · $status", "${seat.stack.prettyChips()} фишек")
    }
    TextButton(onClick = { tableLog = !tableLog }) { Text(if (tableLog) "Скрыть ходы" else "Ходы за столом") }
    if (tableLog) Text(table.log, color = Muted, fontSize = 13.sp)
}

@Composable
private fun BetMetric(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, color = Muted, fontSize = 13.sp, modifier = Modifier.weight(1f))
        Text(value, color = Gold, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f, fill = false), textAlign = TextAlign.End)
    }
}

@Composable
private fun GameActionPair(
    main: String,
    alternative: String,
    enabled: Boolean,
    primary: () -> Unit,
    secondary: () -> Unit,
    alternativeEnabled: Boolean = enabled
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth < 235.dp || LocalDensity.current.fontScale >= 1.3f) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Primary(main, enabled, primary)
                OutlinedButton(secondary, Modifier.fillMaxWidth().heightIn(min = 48.dp), alternativeEnabled, shape = Tile) { Text(alternative) }
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val padding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                Button(primary, Modifier.weight(1f).heightIn(min = 48.dp), enabled, shape = Tile, contentPadding = padding) { Text(main) }
                OutlinedButton(secondary, Modifier.weight(1f).heightIn(min = 48.dp), alternativeEnabled, shape = Tile, contentPadding = padding) { Text(alternative) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CardHandView(title: String, cards: List<Int>, points: String = "", faceDown: Int = 0) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (points.isBlank()) Caption(title.uppercase()) else BetMetric(title, points)
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val faces = cards.map(::cardLabel)
            (faces + List(faceDown) { null }).forEachIndexed { index, face ->
                val suit = face?.last()
                val label = face ?: "Закрытая карта"
                Box(Modifier.size(42.dp, 58.dp).cardDeal("$title:$index:$face", index).semantics(mergeDescendants = true) {
                    contentDescription = label
                }) {
                    ArtworkImage(
                        if (suit == null) R.drawable.card_back else R.drawable.card_face,
                        modifier = Modifier.matchParentSize()
                    )
                    if (suit != null) {
                        val rank = face.dropLast(1)
                        Text(rank, Modifier.align(Alignment.TopStart).padding(start = 7.dp, top = 3.dp),
                            color = if (suit in "♥♦") Scarlet else Ink,
                            fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        ArtworkImage(suitArt(suit),
                            modifier = Modifier.align(Alignment.Center).offset(y = 6.dp).size(19.dp))
                    }
                }
            }
        }
    }
}

private val safeTone = Green.copy(alpha = .22f)
private val mineTone = Scarlet.copy(alpha = .22f)
private val drawTone = Bronze.copy(alpha = .24f)

private data class Cell(
    val label: String,
    val picked: Boolean = false,
    val tone: Color = Navy,
    val playable: Boolean = true,
    val description: String? = null,
    val tile: Int? = null
)

@Composable
private fun NumberBoard(
    range: IntRange,
    columns: Int,
    cells: (Int) -> Cell,
    enabled: Boolean,
    choose: (Int) -> Unit
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        range.chunked(columns).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                row.forEach { n ->
                    val cell = cells(n)
                    val shape = Tile
                    FilledTonalButton(
                        onClick = { choose(n) },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).semantics {
                            if (cell.picked) selected = true
                            cell.description?.let { contentDescription = it }
                        },
                        enabled = enabled && cell.playable,
                        contentPadding = PaddingValues(0.dp), shape = shape,
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = if (cell.tile != null) Color.Transparent else if (cell.picked) ActiveGold else cell.tone,
                            contentColor = if (cell.picked) Ink else Paper,
                            disabledContainerColor = if (cell.tile != null) Color.Transparent else cell.tone,
                            disabledContentColor = Paper
                        )
                    ) {
                        val tile = cell.tile
                        if (tile == null) {
                            Text(cell.label, fontWeight = FontWeight.Bold)
                        } else {
                            val border = if (cell.tone == Scarlet) Modifier.border(androidx.compose.ui.unit.Dp.Hairline, Scarlet, shape) else Modifier
                            Box(Modifier.sizeIn(maxWidth = 48.dp).fillMaxWidth().height(44.dp).then(border)) {
                                ArtworkImage(tile, Modifier.matchParentSize())
                                if (tile == R.drawable.mines_closed) {
                                    Text(cell.label, Modifier.align(Alignment.BottomCenter),
                                        color = Paper, fontSize = 10.sp, lineHeight = 11.sp)
                                }
                            }
                        }
                    }
                }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun OutcomeSummary(outcome: Outcome, modifier: Modifier = Modifier, view: () -> Unit) {
    val paid = outcome.paid.bi()
    val stake = outcome.stake.chips()
    val difference = stake?.let { paid - it }
    Column(modifier.fillMaxWidth().reveal(outcome.number).background(Navy, Tile).padding(12.dp).semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Caption("ПОСЛЕДНИЙ РАУНД", Gold)
        Text(outcome.description.substringBefore('\n'), color = Paper, maxLines = 2)
        if (outcome.bonusSpins.isNotEmpty()) {
            BetMetric("Бесплатных вращений", outcome.bonusSpins.size.toString())
        }
        if (outcome.game == Game.KENO && outcome.marks.size == 5 && !outcome.cancelled) {
            val matches = outcome.marks.count { it in outcome.visual }
            BetMetric("Совпадения", "$matches из 5")
        }
        BetMetric("Выплата", paid.chipLabel())
        if (difference != null) {
            val color = when (difference.signum()) { 1 -> Green; -1 -> Scarlet; else -> Paper }
            Text(
                if (outcome.cancelled) "Ставка возвращена"
                else "Чистый результат · ${difference.chipLabel(signed = true)}",
                color = color, fontWeight = FontWeight.Bold
            )
        }
        TextButton(onClick = view, contentPadding = PaddingValues(horizontal = 0.dp)) { Text("Детали результата") }
    }
}

@Composable
private fun OutcomeDialog(outcome: Outcome, close: () -> Unit) {
    AlertDialog(
        shape = Tile,
        onDismissRequest = close,
        title = { Text("Результат · ${outcome.game.title}") },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val description = if (outcome.hands.isNotEmpty() && outcome.game == Game.BACCARAT) {
                    outcome.description.substringBefore('\n')
                } else outcome.description
                Text(description, color = Paper)
                val chosen = when (outcome.game) {
                    Game.ROULETTE -> outcome.pick.takeIf { it.isNotBlank() && outcome.rouletteResults.isEmpty() }?.let(::rouletteBetLabel)
                    Game.BACCARAT, Game.DRAGON, Game.DICE ->
                        betOptions(outcome.game).find { it.key == outcome.pick }?.title
                    Game.WHEEL, Game.PLINKO -> DrawRisk.fromKey(outcome.pick)?.title
                    Game.HILO -> when (outcome.pick) {
                        "higher" -> "Выше"
                        "lower" -> "Ниже"
                        else -> null
                    }
                    else -> null
                }
                if (chosen != null) BetMetric("Ваш выбор", chosen)
                if (outcome.rouletteResults.isNotEmpty()) {
                    Caption("СТАВКА → ВЫПЛАТА", Gold)
                    outcome.rouletteResults.forEach { wager ->
                        BetMetric(rouletteBetLabel(wager.pick), "${wager.amount.prettyChips()} → ${wager.paid.prettyChips()}")
                    }
                }
                for (hand in outcome.hands) CardHandView(hand.title, hand.cards, hand.value)
                if (outcome.game == Game.KENO && outcome.visual.isNotEmpty()) {
                    val matched = outcome.visual.intersect(outcome.marks.toSet())
                    if (outcome.marks.isNotEmpty()) Text("Совпадения · ${matched.size}", color = Gold)
                    val selection = outcome.marks.toSet()
                    val draw = outcome.visual.toSet()
                    Text("Зелёный — совпадение. Бордовый — выбор. Синий — тираж.", color = Muted, fontSize = 13.sp)
                    NumberBoard(1..20, 5, cells = { n ->
                        val (tone, label) = when {
                            n in matched -> safeTone to "совпадение"
                            n in selection -> mineTone to "выбрано"
                            n in draw -> drawTone to "выпало"
                            else -> Navy to ""
                        }
                        Cell(n.toString(), n in matched, tone, false, "$n $label".trimEnd())
                    }, enabled = false) {}
                }
                if (outcome.game == Game.MINES && outcome.visual.isNotEmpty()) {
                    Text("Зелёная клетка безопасна. Бордовая — мина. Красная рамка отмечает роковой ход.",
                        color = Muted, fontSize = 13.sp)
                    NumberBoard(0..24, 5, cells = { n ->
                        val safe = n in outcome.marks
                        val mine = n in outcome.visual
                        val fatal = n == outcome.failureCell
                        val (symbol, tone, label) = when {
                            fatal -> Triple("×", Scarlet, "открытая мина")
                            mine -> Triple("✦", mineTone, "мина")
                            safe -> Triple("◆", safeTone, "безопасна")
                            else -> Triple((n + 1).toString(), Navy, "не открыта")
                        }
                        val art = when {
                            mine || fatal -> R.drawable.mines_mine
                            safe -> R.drawable.mines_safe
                            else -> R.drawable.mines_closed
                        }
                        Cell(symbol, safe, tone, false, "Клетка ${n + 1}, $label", art)
                    }, enabled = false) {}
                }
                val paid = outcome.paid.bi()
                val stake = outcome.stake.chips()
                if (stake != null) BetMetric("Ставка", stake.chipLabel())
                if (outcome.multiplier.isNotBlank()) BetMetric("Множитель", "${outcome.multiplier}×")
                BetMetric("Выплата", paid.chipLabel())
                if (stake != null && !outcome.cancelled) {
                    val difference = paid - stake
                    BetMetric("Чистый результат", difference.chipLabel(signed = true))
                }
            }
        },
        confirmButton = { TextButton(onClick = close) { Text("Закрыть") } },
        containerColor = Panel
    )
}
