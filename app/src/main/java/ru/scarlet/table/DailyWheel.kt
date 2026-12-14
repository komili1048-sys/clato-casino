package ru.scarlet.table

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.serialization.Serializable
import java.time.LocalDate

private val units = listOf("", "K", "M", "B", "T", "Qa", "Qi", "Sx", "Sp", "Oc", "No", "Dc")

// Truncate rather than round a displayed sum above the available balance.
internal fun String.prettyChips(): String {
    val digits = removePrefix("-")
    if (digits.length < 4 || digits.any { it !in '0'..'9' }) return this
    val power = (digits.length - 1) / 3
    val split = digits.length - power * 3
    val fraction = digits.substring(split, split + 2).trimEnd('0')
    return (if (startsWith('-')) "-" else "") + digits.take(split) +
        (if (fraction.isEmpty()) "" else ",$fraction") + units.getOrElse(power) { "e" + power * 3 }
}

internal val dailyPrizes = listOf(250, 2000, 750, 5000, 500, 10000, 1000, 1500)

@Serializable
data class DailyPrize(val day: Long, val amount: Int)

@Composable
internal fun DailyWheel(model: TableModel, audio: TableAudio) {
    var day by remember { mutableLongStateOf(LocalDate.now().toEpochDay()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000)
            day = LocalDate.now().toEpochDay()
        }
    }
    val prize = model.profile.prize
    val ready = prize == null || prize.day < day
    var animate by remember { mutableStateOf(false) }
    val progress = rememberVisualProgress(prize, if (animate) 2400 else 0)
    val finished by remember(progress) { derivedStateOf { progress.floatValue >= 1f } }
    LaunchedEffect(finished, animate) {
        if (animate && finished) {
            audio.win()
            animate = false
        }
    }
    PanelBox {
        Section("Бесплатное вращение")
        Text("Раз в день · от 250 до 10K фишек. У всех восьми призов равные шансы.", color = Muted)
        val chosen = if (ready) -1 else dailyPrizes.indexOf(prize?.amount).coerceAtLeast(0)
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            PrizeDial(chosen, progress)
        }
        if (ready) {
            Primary("Крутить бесплатно", !model.savingPersonal) {
                model.spinDaily {
                    animate = true
                    audio.play(Game.WHEEL)
                }
            }
        } else if (!finished) {
            Caption("Колесо вращается…")
        } else {
            Text("Выигрыш дня · +" + checkNotNull(prize).amount.toString().prettyChips() + " фишек",
                color = Green, fontSize = 20.sp)
            Caption("Следующее вращение в 00:00 по времени телефона")
        }
        if (finished) Text("Баланс · " + model.profile.wallet.balance.prettyChips(), color = Gold)
    }
}

@Composable
private fun PrizeDial(chosen: Int, progress: FloatState) {
    val paint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
        }
    }
    val labels = remember { dailyPrizes.map { it.toString().prettyChips() } }
    Canvas(Modifier.widthIn(max = 320.dp).fillMaxWidth().aspectRatio(1f)) {
        val r = size.minDimension * .445f
        val step = 360f / labels.size
        val box = Size(r*2, r*2)
        val start = center - Offset(r,r)
        paint.textSize = r * .144f
        drawCircle(Navy, r * 1.04f)
        drawCircle(Gold, r * 1.04f, style = Stroke(1.dp.toPx()))
        rotate((1440f - chosen.coerceAtLeast(0) * step) * progress.floatValue) {
            labels.forEachIndexed { i, label ->
                rotate(step * i) {
                    val highlight = i == chosen && progress.floatValue == 1f
                    val fill = if (highlight) Gold else if (i % 2 == 0) Panel else Line
                    drawArc(fill, -90f - step / 2 + .5f, step - 1f, true, start, box)
                    paint.color = (if (highlight) Ink else Paper).toArgb()
                    drawContext.canvas.nativeCanvas.drawText(label, center.x, center.y - r*.63f, paint)
                    drawCircle(if (highlight) Ink else Gold, r*.018f, Offset(center.x,center.y-r*.92f))
                }
            }
        }
        drawCircle(Ink, r*.24f)
        drawCircle(Gold, r*.23f, style = Stroke(2.dp.toPx()))
        rotate(45f) { drawRect(ActiveGold, center - Offset(r*.08f,r*.08f), Size(r*.16f,r*.16f)) }
        val pointer = Path().apply {
            moveTo(center.x - r*.105f, r*.015f)
            lineTo(center.x + r*.105f, r*.015f)
            lineTo(center.x, r*.18f)
            close()
        }
        drawPath(pointer, ActiveGold)
        drawPath(pointer, Ink, style = Stroke(1.dp.toPx()))
    }
}
