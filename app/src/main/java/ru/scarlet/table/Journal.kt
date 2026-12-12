package ru.scarlet.table

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.math.BigInteger
import java.math.MathContext

internal fun BigInteger.signedChips() = (if (signum() > 0) "+" else "") + toString().prettyChips()

@Composable
internal fun Journal(history: List<RoundRecord>) {
    var mode by rememberSaveable { mutableIntStateOf(0) }
    var game by rememberSaveable { mutableStateOf<Game?>(null) }
    val records = remember(history, mode, game) {
        history.filter { (mode == 0 || it.rise == (mode == 2)) && (game == null || game == it.game) }
    }
    val sums = remember(records) { records.asReversed().runningFold(zero) { sum, row -> sum + row.profit } }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Column {
                Text("Последние 50 раундов с версии 2.4. Сверху свежие результаты.", color = Muted)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(3) { index ->
                        FilterChip(mode == index, { mode = index }, shape = Tile,
                            label = { Text(listOf("Все", "Личные", "Подъём")[index]) })
                    }
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item { FilterChip(game == null, { game = null }, shape = Tile, label = { Text("Все игры") }) }
                    items(history.map { it.game }.distinct().sortedBy { it.ordinal }) { option ->
                        FilterChip(game == option, { game = option }, shape = Tile, label = { Text(option.title) })
                    }
                }
            }
        }
        if (records.isEmpty()) item { Text("Нет раундов для выбранных условий.", color = Muted) }
        else item {
            PanelBox(color = Navy) {
                Caption("ИТОГ · РАУНДОВ ${records.size}")
                val color = when (sums.last().signum()) { 1 -> Green; -1 -> Scarlet; else -> Gold }
                Text(sums.last().signedChips() + " фишек", color = color, fontSize = 24.sp)
                val points = remember(sums) {
                    val low = sums.min()
                    val range = (sums.max() - low).max(BigInteger.ONE).toBigDecimal()
                    sums.map { (it - low).toBigDecimal().divide(range, MathContext.DECIMAL32).toFloat() }
                }
                var selected by remember(records) { mutableIntStateOf(points.lastIndex) }
                Canvas(Modifier.fillMaxWidth().height(88.dp).padding(5.dp).pointerInput(records) {
                    detectTapGestures { selected = (it.x / size.width * points.lastIndex).roundToInt().coerceIn(1, points.lastIndex) }
                }) {
                    fun point(i: Int) = Offset(size.width * i / points.lastIndex, size.height * (1f - points[i]))
                    drawLine(Muted, point(0), Offset(size.width, point(0).y), 1.dp.toPx())
                    for (i in 1..points.lastIndex)
                        drawLine(color, point(i-1), point(i), 2.dp.toPx(), StrokeCap.Round)
                    drawLine(Gold,point(selected),Offset(point(selected).x,size.height),1.dp.toPx())
                    drawCircle(Gold, 4.dp.toPx(), point(selected))
                }
                val row = records[records.size - selected]
                Text("№$selected · " + row.game.title + " · " + row.profit.signedChips() + " · итог " + sums[selected].signedChips(), color = Gold)
                Text("Коснитесь графика для выбора. Прибыль с первого выбранного раунда по последний. Серая линия — ноль.", color = Muted, fontSize = 12.sp)
            }
        }
        items(records) { record ->
            PanelBox {
                Caption(if (record.rise) "ПОДЪЁМ" else "ЛИЧНАЯ ИГРА")
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(record.game.title, Modifier.weight(1f), color = Paper, fontSize = 18.sp)
                    Text(record.profit.signedChips(), Modifier.weight(1f, fill = false),
                        color = when (record.profit.signum()) { 1 -> Green; -1 -> Scarlet; else -> Gold })
                }
                Text(record.detail, color = Paper)
                Text("Ставка ${record.stake.prettyChips()} · Выплата ${record.paid.prettyChips()}", color = Muted)
            }
        }
    }
}
