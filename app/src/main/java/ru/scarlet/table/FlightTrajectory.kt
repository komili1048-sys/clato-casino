package ru.scarlet.table

import kotlin.math.ln
import kotlin.random.Random

internal val Round.trajectorySeed: Int
    get() = flightSeed ?: started.hashCode()

internal fun flightSeconds(multiplier: Int): Float =
    5f * ln(multiplier.coerceIn(100, 10_000) / 100f)

/** Extends the flight with new gusts as time advances, using the round's saved visual seed. */
internal class FlightTrajectory(seed: Int) {
    private data class Point(val seconds: Float, val height: Float)

    private val random = Random(seed)
    private val points = mutableListOf(Point(0f, 58f))

    fun heightAt(seconds: Float): Float {
        if (seconds <= 0f) return points.first().height
        while (points.last().seconds < seconds) {
            val from = points.last()
            val sharp = random.nextInt(4) == 0
            val duration = if (sharp) .24f + random.nextFloat() * .42f else .48f + random.nextFloat() * .9f
            val rises = when {
                from.height < 34f -> true
                from.height > 86f -> false
                else -> random.nextBoolean()
            }
            val shift = if (sharp) 25f + random.nextFloat() * 34f else 7f + random.nextFloat() * 27f
            val height = (from.height + if (rises) shift else -shift).coerceIn(20f, 100f)
            points += Point(from.seconds + duration, height)
        }
        val end = points.indexOfFirst { it.seconds >= seconds }
        val from = points[end - 1]
        val to = points[end]
        val part = (seconds - from.seconds) / (to.seconds - from.seconds)
        val smooth = part * part * (3f - 2f * part)
        return from.height + (to.height - from.height) * smooth
    }
}
