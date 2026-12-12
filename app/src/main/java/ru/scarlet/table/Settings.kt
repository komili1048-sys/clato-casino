package ru.scarlet.table

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import kotlinx.serialization.Serializable

@Serializable
data class Preferences(val fps: Int = 0, val music: Float = 0f, val effects: Float = .45f,
    val haptics: Boolean = true, val reminder: Int = 0, val limit: Int = 0)

internal class Session {
    private var elapsed = 0L
    private var start: Long? = null
    private var reminderAt = 0L
    private var announced = false
    var notice by mutableStateOf<String?>(null)
    fun elapsed(now: Long) = elapsed + (start?.let { now-it } ?: 0L)
    fun running(active: Boolean, now: Long) {
        elapsed = elapsed(now)
        start = if (active) now else null
    }
    fun blocked(p: Preferences, now: Long) = p.limit > 0 && elapsed(now) >= p.limit * 60000L
    fun tick(p: Preferences, now: Long) {
        if (blocked(p,now)) {
            if (!announced) notice = "Лимит сессии достигнут. Можно завершить открытые раунды. Новые ставки отключены до следующей сессии."
            announced = true
        } else {
            announced = false
            if (p.reminder > 0 && elapsed(now) - reminderAt >= p.reminder * 60000L) {
                reminderAt = elapsed(now)
                notice = "Вы играете " + (elapsed(now) / 60000) + " мин. Пора сделать перерыв."
            }
        }
    }
    fun reset(now: Long) {
        elapsed = 0
        if (start != null) start = now
        reminderAt = 0
        announced = false
        notice = null
    }
}

@Composable
internal fun SessionClock(model: TableModel, open: Boolean) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val session = model.session
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME || event == Lifecycle.Event.ON_PAUSE)
                session.running(event == Lifecycle.Event.ON_RESUME,android.os.SystemClock.elapsedRealtime())
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            session.running(false,android.os.SystemClock.elapsedRealtime())
        }
    }
    val p = model.options
    LaunchedEffect(p.limit,p.reminder) {
        while (p.limit != 0 || p.reminder != 0) {
            session.tick(p,android.os.SystemClock.elapsedRealtime())
            delay(1000)
        }
    }
    if (!open) session.notice?.let { message ->
        AlertDialog(onDismissRequest = { session.notice = null },title = { Text("Время в игре") },
            text = { Text(message) },confirmButton = { TextButton({ session.notice = null }) { Text("Понятно") } })
    }
}

@Composable
private fun Choices(text: String, value: Int, options: List<Int>, off: String = "Выкл", change: (Int) -> Unit) {
    Caption(text)
    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items(options.size) {
            val next = options[it]
            FilterChip(value == next, { change(next) },label = { Text(if (next == 0) off else next.toString()) })
        }
    }
}

@Composable
internal fun SettingsControls(model: TableModel) {
    val p = model.options
    fun save(next: Preferences) = model.setPreferences(next)
    Spacer(Modifier.height(12.dp))
    Choices("Частота анимации · FPS",p.fps,listOf(0,30,60),"Авто") { save(p.copy(fps = it)) }
    Caption("Звуки · " + (p.effects*100).toInt() + "%")
    Slider(p.effects,{ save(p.copy(effects = it)) })
    Caption("Музыка · " + (p.music*100).toInt() + "%")
    Slider(p.music,{ save(p.copy(music = it)) })
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Виброотклик", Modifier.weight(1f))
        Switch(p.haptics,{ save(p.copy(haptics = it)) })
    }
    Choices("Напоминание · мин",p.reminder,listOf(0,10,20,30,60)) { save(p.copy(reminder = it)) }
    Choices("Лимит сессии · мин",p.limit,listOf(0,15,30,60,90)) { save(p.copy(limit = it)) }
    Caption("Учитывается только время на экране. Лимит останавливает новые ставки.")
    var reset by remember { mutableStateOf(false) }
    TextButton({ reset = true }) { Text("Начать новую сессию") }
    if (reset) AlertDialog(onDismissRequest = { reset = false }, text = { Text("Обнулить таймер сессии? Баланс и статистика сохранятся.") },
        confirmButton = { TextButton({ model.session.reset(android.os.SystemClock.elapsedRealtime()); reset = false }) { Text("Обнулить") } },
        dismissButton = { TextButton({ reset = false }) { Text("Отмена") } })
    BackupControls(model)
}
