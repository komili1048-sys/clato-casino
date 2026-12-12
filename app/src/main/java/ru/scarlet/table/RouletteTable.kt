package ru.scarlet.table

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal fun rouletteBetLabel(pick: String): String = when (pick) {
    "red" -> "Красное"
    "black" -> "Чёрное"
    "even" -> "Чётное"
    "odd" -> "Нечётное"
    "low" -> "1–18"
    "high" -> "19–36"
    "dozen1" -> "1–12"
    "dozen2" -> "13–24"
    "dozen3" -> "25–36"
    "column1" -> "Столбец 1"
    "column2" -> "Столбец 2"
    "column3" -> "Столбец 3"
    else -> pick.toIntOrNull()?.let { "Число $it" } ?: pick
}

@Composable
internal fun RouletteBettingTable(
    bets: Map<String, String>,
    placeEnabled: Boolean,
    editEnabled: Boolean,
    place: (String) -> Unit,
    remove: (String) -> Unit,
    clear: () -> Unit
) {
    var numbersVisible by rememberSaveable { mutableStateOf(false) }
    Caption("ПОЛЕ СТАВОК", Gold)
    Text("Коснитесь клетки, чтобы поставить выбранную сумму. Повторное касание увеличивает ставку.", color = Muted, fontSize = 13.sp)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for (row in listOf(
            listOf("red", "black"), listOf("even", "odd"), listOf("low", "high"),
            listOf("dozen1", "dozen2", "dozen3"), listOf("column1", "column2", "column3")
        )) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (pick in row) {
                    RouletteBetCell(pick, rouletteBetLabel(pick), bets[pick], placeEnabled, Modifier.weight(1f)) { place(pick) }
                }
            }
        }
        TextButton(onClick = { numbersVisible = !numbersVisible }) {
            Text(if (numbersVisible) "Свернуть поле чисел" else "Открыть поле чисел 0–36")
        }
        if (numbersVisible) {
            RouletteBetCell("0", "0", bets["0"], placeEnabled, Modifier.fillMaxWidth()) { place("0") }
            (1..36).chunked(3).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    row.forEach { number ->
                        val key = number.toString()
                        RouletteBetCell(key, key, bets[key], placeEnabled, Modifier.weight(1f)) { place(key) }
                    }
                }
            }
        }
    }
    if (bets.isNotEmpty()) {
        Caption("РАЗМЕЩЁННЫЕ СТАВКИ", Gold)
        bets.forEach { (pick, amount) ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${rouletteBetLabel(pick)} · ${amount.prettyChips()} фишек", Modifier.weight(1f),
                    color = Paper, fontSize = 13.sp)
                TextButton(onClick = { remove(pick) }, enabled = editEnabled, modifier = Modifier.semantics {
                    contentDescription = "Убрать ставку: ${rouletteBetLabel(pick)}"
                }) {
                    Text("Убрать")
                }
            }
        }
        TextButton(onClick = clear, enabled = editEnabled) { Text("Очистить ставки") }
    }
}

@Composable
private fun RouletteBetCell(pick: String, title: String, amount: String?, enabled: Boolean, modifier: Modifier, place: () -> Unit) {
    val number = pick.toIntOrNull()
    val color = when {
        number == 0 -> Color(0xFF205749)
        pick == "red" || (number != null && number in redNumbers) -> Color(0xFF672538)
        pick == "black" || number != null -> Color(0xFF181722)
        else -> Color(0xFF193C36)
    }
    val odds = when {
        number != null -> "36×"
        pick.startsWith("dozen") || pick.startsWith("column") -> "3×"
        else -> "2×"
    }
    Surface(
        onClick = place, enabled = enabled,
        modifier = modifier.heightIn(min = 48.dp).semantics {
            contentDescription = "${rouletteBetLabel(pick)}, $odds" +
                (amount?.let { ", поставлено ${it.prettyChips()} фишек" }.orEmpty())
        },
        shape = Tile, color = color,
        border = BorderStroke(1.dp, if (amount == null) Line else Gold)
    ) {
        Column(Modifier.padding(horizontal = 3.dp, vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text(title, color = if (enabled) Paper else Muted, fontSize = 13.sp, textAlign = TextAlign.Center)
            Text(amount?.prettyChips() ?: odds, color = if (amount != null) Gold else Muted, fontSize = 11.sp,
                fontWeight = if (amount != null) FontWeight.Bold else FontWeight.Normal, textAlign = TextAlign.Center)
        }
    }
}
