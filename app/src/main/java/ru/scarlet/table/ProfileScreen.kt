package ru.scarlet.table

import androidx.compose.foundation.background
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun StatisticsScreen(stats: PlayerStatistics) {
    PanelBox(color = Navy) {
        Caption("ОДИНОЧНЫЕ ИГРЫ", Gold)
        Section("Итоги всех игр")
        StatisticsMetrics(stats.total)
        if (stats.total.rounds == 0L) {
            Text("Завершите раунд, чтобы здесь появилась статистика.", color = Muted, fontSize = 13.sp)
        }
        Text("Раунды учитываются начиная с версии 2.3.", color = Muted, fontSize = 13.sp)
    }

    Section("По играм")
    Game.entries.forEach { game ->
        PerGameStatistics(game, stats.perGame[game] ?: GameStatistics())
    }
}

@Composable
private fun StatisticsMetrics(stats: GameStatistics) {
    ProfileMetric("Завершено раундов", stats.rounds.toString().prettyChips())
    ProfileMetric("Победы", stats.wins.toString().prettyChips())
    ProfileMetric("Поражения", stats.losses.toString().prettyChips())
    ProfileMetric("Ничьи", stats.ties.toString().prettyChips())
    HorizontalDivider(color = Line)
    ProfileMetric("Всего поставлено", stats.totalStaked.asChips())
    ProfileMetric("Всего выплачено", stats.totalPaid.asChips())
    ProfileMetric("Чистый результат", stats.netProfit.asChips(signed = true), profitColor(stats.netProfit))
    ProfileMetric("Лучшая прибыль за раунд", stats.bestProfit.asChips(signed = true), profitColor(stats.bestProfit))
}

@Composable
private fun PerGameStatistics(game: Game, stats: GameStatistics) {
    var expanded by rememberSaveable(game.name) { mutableStateOf(false) }
    PanelBox(if (LocalLiteMode.current) Modifier else Modifier.animateContentSize(androidx.compose.animation.core.tween(200))) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(game.title, color = Paper, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                if (!expanded) {
                    Text(if (stats.rounds == 0L) "Пока нет раундов" else "Раундов: ${stats.rounds.toString().prettyChips()}",
                        color = Muted, fontSize = 13.sp)
                }
            }
            if (stats.rounds > 0) {
                TextButton(onClick = { expanded = !expanded }) {
                    Text(if (expanded) "Скрыть" else "Подробнее")
                }
            }
        }
        if (stats.rounds > 0) {
            if (expanded) {
                StatisticsMetrics(stats)
            } else {
                ProfileMetric("Чистый результат", stats.netProfit.asChips(signed = true), profitColor(stats.netProfit))
            }
        }
    }
}

@Composable
internal fun AchievementsScreen(stats: PlayerStatistics, riseBest: String, riseVictories: Int, completedMissions: Int) {
    val badges = achievements(stats, riseBest, riseVictories, completedMissions)
    val unlocked = badges.count { it.unlocked }
    PanelBox(color = Navy) {
        Section("Открыто $unlocked из ${badges.size}")
        if (badges.isNotEmpty()) {
            LinearProgressIndicator(
                progress = { unlocked.toFloat() / badges.size },
                modifier = Modifier.fillMaxWidth(),
                color = Gold,
                trackColor = Line
            )
        }
    }
    badges.forEach { badge ->
        PanelBox {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
                Box(
                    Modifier.size(44.dp).background(
                        if (badge.unlocked) Bronze.copy(alpha = .18f) else Navy,
                        Tile
                    ),
                    contentAlignment = Alignment.Center
                ) {
                    Text(badge.mark, color = if (badge.unlocked) Gold else Muted, fontSize = 20.sp, textAlign = TextAlign.Center)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(badge.title, color = Paper, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    Text(badge.description, color = Muted)
                    Caption(if (badge.unlocked) "ОТКРЫТО" else "ЗАКРЫТО", if (badge.unlocked) Green else Muted)
                }
            }
        }
    }
}

@Composable
private fun ProfileMetric(label: String, value: String, valueColor: Color = Paper) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, modifier = Modifier.weight(1f), color = Muted, fontSize = 14.sp)
        Text(value, modifier = Modifier.weight(1f, fill = false), color = valueColor,
            fontSize = 14.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.End)
    }
}

private fun profitColor(amount: String): Color = when (amount.bi().signum()) {
    1 -> Green
    -1 -> Scarlet
    else -> Paper
}

private fun String.asChips(signed: Boolean = false): String {
    val sign = if (signed && bi().signum() > 0) "+" else ""
    return "$sign${prettyChips()} фишек"
}
