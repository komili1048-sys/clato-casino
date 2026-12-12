package ru.scarlet.table

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.Serializable
import java.time.LocalDate

internal val LocalCardStyle = compositionLocalOf { 0 }
internal val LocalChipStyle = compositionLocalOf { 0 }
internal val LocalFps = compositionLocalOf { 0 }

@Serializable
data class Career(
    val monday: Long? = null, val played: Int = 0, val won: Int = 0,
    val games: Set<Game> = emptySet(), val claimed: Set<Int> = emptySet(),
    val bonus: Long = 0, val upgrades: Map<Int,Int> = emptyMap(),
    val cards: Int = 0, val chips: Int = 0
) {
    fun current(date: LocalDate): Career {
        val week = date.toEpochDay() - date.dayOfWeek.value + 1
        return if (monday == null || monday < week) copy(monday = week, played = 0, won = 0,
            games = emptySet(), claimed = emptySet()) else this
    }

    fun record(records: List<RoundRecord>): Career = if (records.isEmpty()) this else copy(
        played = played + records.size, won = won + records.count { it.profit > zero },
        games = games + records.map { it.game }, bonus = bonus + records.sumOf { record ->
            upgrades[halls.indexOfFirst { record.game in it.games }] ?: 0
        })
    fun counts() = listOf(played, games.size, won)
    fun ready(i: Int) = i in goals.indices && i !in claimed && counts()[i] >= goals[i]
    fun revenue() = upgrades.values.sum()
}

private val goals = listOf(25, 6, 10)
private val weekly = listOf("Завершить раунды", "Попробовать разные игры", "Выиграть раунды")
private data class Hall(val title: String, val level: Int, val games: List<Game>)
private val halls = listOf(
    Hall("Гранд-холл",1,listOf(Game.SLOTS,Game.ROULETTE,Game.DICE,Game.WHEEL)),
    Hall("Клуб карт",3,listOf(Game.BLACKJACK, Game.POKER,Game.BACCARAT,Game.HILO,Game.DRAGON)),
    Hall("Панорама",6,listOf(Game.CRASH,Game.PLINKO,Game.MINES,Game.KENO,Game.LIMBO))
)
internal val PersonalState.xp get() = statistics.perGame.values.sumOf { it.rounds * 10 + it.wins * 5 } + career.bonus
internal val PersonalState.level get() = (xp / 100).coerceIn(0, 99).toInt() + 1
private val PersonalState.title get() = when (level) {
    in 1..2 -> "Новичок"
    in 3..5 -> "Знаток"
    in 6..9 -> "Профи"
    in 10..19 -> "Мастер"
    else -> "Легенда"
}

internal fun PersonalState.improve(kind: String, i: Int, date: LocalDate): PersonalState {
    val c = career.current(date)
    val changed = when (kind) {
        "weekly" -> {
            requirePlay(c.ready(i), "Награда недоступна")
            c.copy(claimed = c.claimed + i, bonus = c.bonus + 50)
        }
        "hall" -> {
            val rank = c.upgrades[i] ?: 0
            requirePlay(i in halls.indices && level >= halls[i].level && level > c.revenue() && rank < 5, "Улучшение недоступно")
            c.copy(upgrades = c.upgrades + (i to rank + 1))
        }
        else -> {
            requirePlay(i in 0..2 && level >= 1 + 3*i && kind in setOf("cards","chips"), "Стиль ещё закрыт")
            if (kind == "cards") c.copy(cards = i) else c.copy(chips = i)
        }
    }
    return copy(career = changed)
}

@Composable
internal fun Weekly(model: TableModel) {
    val c = model.profile.career
    PanelBox {
        Section("Неделя · до воскресенья")
        Caption("С понедельника · личная игра и «Подъём»")
        weekly.forEachIndexed { i, label ->
            Text(label + " · " + c.counts()[i].coerceAtMost(goals[i]) + "/" + goals[i])
            if (c.ready(i)) Primary("Забрать 50 XP", !model.savingPersonal) { model.improve("weekly", i) }
            else Caption(if (i in c.claimed) "✓ Получено" else "Награда · 50 XP")
        }
    }
}

@Composable
internal fun CareerScreen(model: TableModel, play: (Game) -> Unit) {
    val p = model.profile
    val c = p.career
    val level = p.level
    PanelBox {
        Section(p.title + " · уровень " + level)
        LinearProgressIndicator(progress = { if (level == 100) 1f else (p.xp % 100) / 100f }, modifier = Modifier.fillMaxWidth(), color = Gold, trackColor = Line)
        Text(p.xp.toString() + " XP · " + if (level == 100) "максимум" else "до уровня " + (level+1) + " ещё " + (100 - p.xp%100))
        Caption("10 XP за раунд и ещё 5 за победу. Размер ставки не влияет на опыт.")
    }
    PanelBox {
        Section("Моё казино · " + (level - c.revenue()) + " очк. развития")
        Caption("Каждый уровень даёт одно очко. Улучшения приносят больше опыта в играх зала. Общий каталог открыт всегда.")
        var hall by rememberSaveable { mutableIntStateOf(0) }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(halls.size) { i ->
                FilterChip(hall == i, { hall = i },label = { Text(halls[i].title) })
            }
        }
        val h = halls[hall]
        val rank = c.upgrades[hall] ?: 0
        key(hall) {
            Column(Modifier.reveal(hall),verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    h.games.take(3).forEach { game ->
                        ArtworkImage(coverArt(game), Modifier.weight(1f).height(68.dp), sampleSize = 2)
                    }
                }
                if (level < h.level) Text("Откроется на уровне " + h.level)
                else {
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        repeat(5) { i ->
                            HorizontalDivider(Modifier.weight(1f), thickness = 4.dp, color = if (i < rank) Gold else Muted.copy(alpha = .3f))
                        }
                    }
                    Text("Зал " + rank + "/5 · +" + rank + " XP за раунд")
                    if (rank < 5) Primary("Улучшить за 1 очко", !model.savingPersonal && level > c.revenue()) { model.improve("hall",hall) }
                    h.games.forEach { game -> OutlinedButton({ play(game) }, Modifier.fillMaxWidth(),shape = Tile) { Text(game.title) } }
                }
            }
        }
    }
    PanelBox {
        Section("Коллекция")
        listOf("cards","chips").forEach { kind ->
            val cards = kind == "cards"
            Caption(if (cards) "РУБАШКИ" else "ФИШКИ")
            val styles = listOf("Классика", if (cards) "Лунный" else "Графит","Рубин")
            styles.forEachIndexed { i, name ->
                val selected = (if (cards) c.cards else c.chips) == i
                val needed = 1 + i * 3
                OutlinedButton({ model.improve(kind,i) }, Modifier.fillMaxWidth(),shape = Tile,
                    enabled = !selected && level >= needed && !model.savingPersonal) {
                    ArtworkImage(if (cards) cardBackArt(i) else chipArt(R.drawable.chip_gold,i), Modifier.size(36.dp),applyCollectibleStyle = false)
                    Text("  " + name + if (selected) " ✓" else if (level < needed) " · уровень $needed" else "")
                }
            }
        }
    }
    Weekly(model)
}

@Composable
internal fun Replays(items: List<Outcome>) {
    Caption("Десять лучших результатов личной игры и «Подъёма». Просмотр не меняет баланс.")
    if (items.isEmpty()) Text("Здесь появятся ваши первые победы.")
    else {
        var selected by remember(items) { mutableIntStateOf(0) }
        var replay by remember { mutableIntStateOf(0) }
        val o = items[selected]
        PanelBox {
            Section(o.game.title + " · " + (o.paid.bi() - o.stake.bi()).signedChips())
            key(selected,replay) { GameArt(o.game, o, replay = true) }
            Text("Ставка " + o.stake.prettyChips() + " · выплата " + o.paid.prettyChips(), color = Gold)
            Text(o.description)
            o.hands.forEach { Text(it.title + " · " + cardsText(it.cards)) }
            Primary("Повторить момент") { replay++ }
        }
        items.forEachIndexed { i, item ->
            OutlinedButton({ selected = i }, Modifier.fillMaxWidth(),shape = Tile) {
                Text((i+1).toString() + ". " + item.game.title + " · " + (item.paid.bi()-item.stake.bi()).signedChips())
            }
        }
    }
}
