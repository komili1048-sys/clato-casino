package ru.scarlet.table

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.math.BigDecimal
import java.math.RoundingMode

internal val Game.description: String get() = when (this) {
    Game.SLOTS -> "Выберите 3 × 3 или 5 × 3, затем соберите совпадения на линиях."
    Game.ROULETTE -> "Разместите фишки на одном или нескольких полях рулетки."
    Game.BLACKJACK -> "Наберите больше дилера и уложитесь в 21."
    Game.BACCARAT -> "Выберите руку, которая окажется ближе к девяти."
    Game.CRASH -> "Заберите растущую выплату до окончания полёта."
    Game.PLINKO -> "Запустите до 20 шаров через 8, 12 или 16 рядов препятствий."
    Game.MINES -> "Выберите сложность, открывайте безопасные клетки и заберите выигрыш до мины."
    Game.DICE -> "Угадайте, окажется ли число от 1 до 100 выше или ниже порога."
    Game.POKER -> "Сыграйте раздачу техасского холдема против трёх ботов."
    Game.WHEEL -> "Крутите колесо с восемью секторами выплат."
    Game.KENO -> "Выберите пять чисел и сравните их с тиражом."
    Game.HILO -> "Угадайте, будет ли следующая карта старше или младше."
    Game.LIMBO -> "Выберите множитель, до которого должен дойти результат."
    Game.DRAGON -> "Выберите Dragon, Tiger или ничью. Побеждает старшая карта."
}

internal val Game.hasDrawRisk: Boolean get() = this == Game.PLINKO || this == Game.WHEEL

internal fun DrawRisk.summary(game: Game, rows: Int = 8): String = when (game) {
    Game.PLINKO -> {
        val payouts = payouts(game, rows).map { it.toBigDecimal() }
        var pathsToCell = 1L
        var returningPaths = 0L
        payouts.forEachIndexed { column, payout ->
            if (payout >= BigDecimal.ONE) returningPaths += pathsToCell
            pathsToCell = pathsToCell * (rows - column) / (column + 1)
        }
        val chance = BigDecimal.valueOf(100 * returningPaths)
            .divide(BigDecimal.valueOf(1L shl rows), 1, RoundingMode.HALF_UP)
            .stripTrailingZeros().toPlainString().replace('.', ',')
        val maximum = payouts.max().stripTrailingZeros().toPlainString().replace('.', ',')
        "Ставка или больше в $chance% случаев · до $maximum× за шар"
    }
    Game.WHEEL -> if (this == DrawRisk.RISKY) "3 из 8 секторов возвращают ставку или больше · до 4×"
        else "5 из 8 секторов возвращают ставку или больше · до 1,8×"
    else -> error("В этой игре нет выбора режима риска")
}

private val Game.decisionGuide: String get() = when (this) {
    Game.SLOTS -> "На поле 3 × 3 учитываются пять линий. На поле 5 × 3 отметьте нужные линии. Общая ставка равна ставке за линию, умноженной на их число."
    Game.ROULETTE -> "Все фишки на поле участвуют в одном вращении. Одно число может принести выплаты по нескольким выбранным полям."
    Game.BLACKJACK -> "Две карты одного ранга можно разделить, добавив ставку за вторую руку. Всего до четырёх рук. Разделённые тузы получают по одной карте. Открытый туз дилера даёт выбор страховки за половину ставки, округлённую вниз. При Blackjack дилера её выплата составит 3×."
    Game.BACCARAT -> "На Banker приходится около 45,9% раздач, на Player — 44,6%, на Tie — 9,5%."
    Game.CRASH -> "Выберите цель автовывода от 1,01× до 99,99× или оставьте поле пустым для ручного вывода."
    Game.PLINKO -> "Множитель зависит от числа уходов вправо. Ячейки у краёв встречаются реже центральных."
    Game.MINES -> "На поле можно разместить от 1 до 24 мин. Таблица выплат зависит от выбранного числа мин. После безопасного хода можно забрать выплату или продолжить."
    Game.DICE -> "Выше 25 выпадает в 75% бросков, выше 50 — в 50%, выше 75 — в 25%. Если прогноз покрывает 97 или 98 чисел, верный ответ возвращает ставку."
    Game.POKER -> "Осторожный бот чаще сбрасывает карты, смелый чаще поднимает ставку, упрямый чаще уравнивает. Для рейза введите общий размер своей ставки на этой улице."
    Game.WHEEL -> "Перед вращением сравните число секторов без выплаты и наибольший множитель."
    Game.KENO -> "Любые пять разных чисел имеют одинаковые шансы. Можно выбрать числа вручную или случайно."
    Game.HILO -> "У каждой кнопки указано, сколько из 51 оставшейся карты подходит. При более редком исходе множитель выше."
    Game.LIMBO -> "Цель 1,2× достигается примерно в 81% попыток, 2× — в 49%, 3× — в 32%."
    Game.DRAGON -> "Dragon и Tiger имеют по 24 шанса из 51, равенство — 3 из 51."
}

private fun payoutPairs(base: List<String>, risky: List<String>, label: String) =
    base.zip(risky).mapIndexed { i, (steady, high) ->
        "$label ${i + 1}" to "${steady.replace('.', ',')}× / ${high.replace('.', ',')}×"
    }

private val Game.payoutRows: List<Pair<String, String>> get() = when (this) {
    Game.SLOTS -> slotSymbols.zip(slotTriplePayouts).map { (symbol, payout) ->
        "$symbol $symbol $symbol" to "${payout.replace('.', ',')}×"
    } + listOf("Ровно пара" to "${SLOT_PAIR_PAYOUT.replace('.', ',')}×", "Три разных символа" to "0×")
    Game.ROULETTE -> listOf("Одно число" to "36×", "Цвет, чётность, 1–18, 19–36" to "2×", "Дюжина или столбец" to "3×")
    Game.BLACKJACK -> listOf("Обычная победа" to "2×", "Blackjack" to "2,5×", "Ничья" to "1×")
    Game.BACCARAT -> listOf("Player" to "2×", "Banker" to "1,95×", "Tie" to "9×")
    Game.PLINKO -> payoutPairs(plinkoPayouts, riskyPlinkoPayouts, "Ячейка")
    Game.WHEEL -> payoutPairs(wheelPayouts, riskyWheelPayouts, "Сектор")
    Game.KENO -> kenoPayouts.mapIndexed { hits, payout -> "Совпадений: $hits" to "${payout.replace('.', ',')}×" }
    Game.DRAGON -> listOf("Dragon" to "2×", "Tiger" to "2×", "Tie" to "16×")
    else -> emptyList()
}

@Composable
internal fun GameRules(game: Game, close: () -> Unit) {
    AlertDialog(
        shape = Tile,
        onDismissRequest = close,
        title = { Text("Правила · ${game.title}") },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(game.description, color = Paper, fontWeight = FontWeight.Bold)
                Text(game.rules, color = Paper)
                Text(game.decisionGuide, color = Muted)
                if (game.payoutRows.isNotEmpty()) {
                    HorizontalDivider(color = Line)
                    Caption("ТАБЛИЦА ВЫПЛАТ", Gold)
                    if (game == Game.PLINKO) Text("8 рядов · умеренный / рискованный", color = Muted)
                    if (game == Game.WHEEL) Text("Умеренный / рискованный", color = Muted)
                    if (game == Game.SLOTS) Text("3 × 3 · за одну линию", color = Muted)
                    game.payoutRows.forEach { (label, amount) ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(label, color = Paper, modifier = Modifier.weight(1f))
                            Text(amount, color = Gold, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                if (game == Game.SLOTS) {
                    HorizontalDivider(color = Line)
                    Caption("5 × 3 · ВЫПЛАТЫ ЗА ЛИНИЮ", Gold)
                    Text("Три / четыре / пять совпадений подряд с левого барабана.", color = Muted)
                    slotExtendedPaytable.forEachIndexed { index, values ->
                        Text("${slotExtendedSymbols[index]} · ${values.joinToString(" / ") { "${it}×" }}", color = Paper)
                    }
                    Text("✦ Wild заменяет обычный символ. Три, четыре или пять и более ◈ Scatter в любых клетках " +
                        "дают 1×, 3× или 10× общей ставки и 5, 8 или 12 бесплатных вращений. " +
                        "Бесплатные вращения начисляют только выплаты по выбранным линиям.", color = Muted)
                }
                if (game != Game.POKER) {
                    Text("Выплата включает ставку. Дробный остаток округляется вниз.", color = Muted)
                }
            }
        },
        confirmButton = { TextButton(onClick = close) { Text("Закрыть") } },
        containerColor = Panel
    )
}
