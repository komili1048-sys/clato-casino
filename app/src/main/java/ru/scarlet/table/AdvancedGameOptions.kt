package ru.scarlet.table

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.math.BigInteger

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SlotLinePicker(selected: List<Int>, enabled: Boolean, update: (List<Int>) -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Text("Активные линии · ${selected.size} из ${slotExtendedPaylines.size}", color = Gold, fontSize = 13.sp)
    TextButton(onClick = { expanded = !expanded }) {
        Text(if (expanded) "Скрыть линии" else "Выбрать линии")
    }
    if (expanded) {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TextButton(onClick = { update(slotExtendedPaylines.indices.toList()) },
                enabled = enabled && selected.size < slotExtendedPaylines.size) { Text("Все линии") }
            TextButton(onClick = { update(emptyList()) }, enabled = enabled && selected.isNotEmpty()) { Text("Снять выбор") }
        }
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            slotExtendedPaylines.forEachIndexed { index, line ->
                FilterChip(index in selected, onClick = {
                    update(if (index in selected) selected - index else (selected + index).sorted())
                }, enabled = enabled, label = { Text(line.title, fontSize = 13.sp) })
            }
        }
    }
}

@Composable
internal fun MinesPayoutTable(mines: Int, stake: BigInteger?, opened: Int = 0) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    TextButton(onClick = { expanded = !expanded }) {
        Text(if (expanded) "Скрыть таблицу выплат" else "Таблица выплат")
    }
    if (!expanded) return
    Text(if (stake == null) "Безопасные клетки · множитель" else "Безопасные клетки · множитель · выплата",
        color = Muted, fontSize = 12.sp)
    for (count in 1..MINE_BOARD_SIZE - mines) {
        val emphasized = count == opened
        val color = if (emphasized) Gold else Paper
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(count.toString(), Modifier.weight(.65f), color = color, fontSize = 13.sp)
            Text("${mineMultiplier(count, mines)}×", Modifier.weight(1f), color = color,
                fontSize = 13.sp, textAlign = TextAlign.End)
            if (stake != null) {
                Text(minePayout(stake, count, mines).toString().prettyChips(), Modifier.weight(1.25f),
                    color = color, fontSize = 13.sp, textAlign = TextAlign.End,
                    fontWeight = if (emphasized) FontWeight.SemiBold else FontWeight.Normal)
            }
        }
    }
}

@Composable
internal fun PlinkoPayoutTable(risk: DrawRisk, rows: Int) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    TextButton(onClick = { expanded = !expanded }) {
        Text(if (expanded) "Скрыть множители" else "Множители ячеек")
    }
    if (!expanded) return
    val payouts = risk.payouts(Game.PLINKO, rows)
    for (index in 0..payouts.lastIndex / 2) {
        val opposite = payouts.lastIndex - index
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(if (opposite == index) "Ячейка ${index + 1}" else "Ячейки ${index + 1} и ${opposite + 1}",
                Modifier.weight(1f), color = Muted, fontSize = 13.sp)
            Text("${payouts[index].replace('.', ',')}×", color = Gold, fontSize = 13.sp)
        }
    }
}
