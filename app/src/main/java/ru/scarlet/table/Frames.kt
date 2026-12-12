package ru.scarlet.table

import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import kotlin.coroutines.coroutineContext

@Composable
internal fun Modifier.panelSurface(color: Color): Modifier {
    val base = if (LocalLiteMode.current) this else shadow(3.dp, Tile, clip = false)
    return base.background(color, Tile).border(Edge, Tile)
}

// The target progress is always emitted, including when the OS disables animations.
private suspend fun visualFrames(
    durationMillis: Int,
    delayMillis: Int,
    fps: Int,
    easing: Easing,
    update: (Float) -> Unit
) {
    val scale = coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
    if (durationMillis == 0 || scale <= 0f) {
        update(1f)
        return
    }

    val duration = durationMillis * scale * 1_000_000
    val delay = delayMillis * scale * 1_000_000
    val interval = if (fps > 0) 1_000_000_000L / fps else 0
    var start = -1L
    var nextFrame = 0L
    do {
        val elapsed = withFrameNanos { frame ->
            if (start < 0) start = frame
            frame - start
        }
        val progress = ((elapsed - delay) / duration).coerceIn(0f, 1f)
        if (progress == 1f || elapsed + 350_000L >= nextFrame) {
            update(easing.transform(progress))
            // Use the display clock. A small tolerance absorbs vsync timestamp jitter.
            nextFrame = (nextFrame + interval).coerceAtLeast(elapsed + interval / 2)
        }
    } while (progress < 1f)
}

@Composable
internal fun rememberVisualProgress(
    key: Any?,
    durationMillis: Int,
    easing: Easing = FastOutSlowInEasing,
    delayMillis: Int = 0
): FloatState {
    val lite = LocalLiteMode.current
    val fps = LocalFps.current
    val duration = if (lite) 0 else durationMillis
    val phase = remember(key, duration, delayMillis) { mutableFloatStateOf(if (duration == 0) 1f else 0f) }
    LaunchedEffect(phase, fps, easing) {
        if (phase.floatValue < 1f) visualFrames(duration, delayMillis, fps, easing) {
            phase.floatValue = it
        }
    }
    return phase
}

// Keep the previous route out of the composition. Only the new surface moves.
@Composable
internal fun Modifier.reveal(key: Any?, distance: Int = 8): Modifier {
    if (LocalLiteMode.current) return this
    val phase = rememberVisualProgress(key, 205)
    return graphicsLayer {
        alpha = .45f + .55f * phase.floatValue
        translationY = distance.dp.toPx() * (1f - phase.floatValue)
    }
}

@Composable
internal fun Modifier.cardDeal(key: Any?, index: Int): Modifier {
    if (LocalLiteMode.current) return this
    val phase = rememberVisualProgress(key, 290, delayMillis = index.coerceIn(0, 8) * 38)
    return graphicsLayer {
        val fraction = phase.floatValue
        alpha = fraction
        translationY = -14.dp.toPx() * (1f - fraction)
        rotationY = 32f * (1f - fraction)
    }
}

@Composable
internal fun Modifier.pressMotion(source: MutableInteractionSource): Modifier {
    if (LocalLiteMode.current) return this
    val pressed by source.collectIsPressedAsState()
    val fps = LocalFps.current
    val factor = remember { mutableFloatStateOf(1f) }
    LaunchedEffect(pressed, fps) {
        val start = factor.floatValue
        val target = if (pressed) .972f else 1f
        if (start != target) visualFrames(if (pressed) 150 else 180, 0, fps, FastOutSlowInEasing) {
            factor.floatValue = start + (target - start) * it
        }
    }
    return graphicsLayer {
        scaleX = factor.floatValue
        scaleY = factor.floatValue
    }
}
