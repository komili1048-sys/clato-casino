package ru.scarlet.table

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.runtime.FloatState
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.IntState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin

private val Porcelain = Paper
private val Brass = ActiveGold
private val Copper = Bronze
private val Cherry = Scarlet
private val Jade = Green
private val Moss = Line
private val Deep = Ink
private val Violet = Muted
private val Haze = Muted
private val Frame = Tile
private const val StageWidth = 360f
private const val StageHeight = 160f

@Composable
internal fun GameArt(
    game: Game,
    outcome: Outcome?,
    modifier: Modifier = Modifier,
    round: Round? = null,
    flight: IntState? = null,
    flightTime: FloatState? = null,
    drawRisk: DrawRisk = DrawRisk.BALANCED,
    slotsExtended: Boolean = false,
    plinkoRows: Int = 8,
    replay: Boolean = false
) {
    val lite = LocalLiteMode.current
    val cardBack = cardBackArt(LocalCardStyle.current)
    val chipStyle = LocalChipStyle.current
    val extended = outcome?.let { it.pick == SLOT_EXTENDED_PICK } ?: slotsExtended
    val rows = (outcome?.plinkoRows ?: plinkoRows).takeIf { it in plinkoRowCounts } ?: 8
    val art = rememberStageArt(game, lite, cardBack, chipStyle, extended)
    val flatBackground = remember { Brush.verticalGradient(listOf(Navy, Ink)) }
    val flightPlot = if (game == Game.CRASH) {
        val seed = round?.trajectorySeed ?: outcome?.marks?.singleOrNull() ?: 937
        remember(seed, lite) { FlightPlot(seed, lite) }
    } else null
    val plinkoPaths = remember(game, outcome?.visual, rows) {
        if (game == Game.PLINKO) validPlinkoPaths(outcome?.visual.orEmpty(), rows) else emptyList()
    }
    val dealtCards = game in cardGames && (
        !outcome?.visual.isNullOrEmpty() || !outcome?.hands.isNullOrEmpty() || !round?.cards.isNullOrEmpty()
    )
    val duration = if (art == null || (outcome?.visual.isNullOrEmpty() && !dealtCards)) 0 else when (game) {
        Game.PLINKO -> 500 + rows * 60 + (plinkoPaths.size - 1).coerceAtLeast(0) * 42
        Game.SLOTS -> 850 + outcome?.bonusSpins.orEmpty().size * 550
        Game.ROULETTE, Game.WHEEL -> 780
        Game.CRASH -> if (replay) 1800 else 0
        Game.MINES -> if (replay) 1100 else 0
        Game.DICE, Game.LIMBO -> if (replay) 800 else 240
        Game.KENO -> if (replay) 1200 else 480
        else -> if (dealtCards) 460 else 0
    }
    val motion = rememberVisualProgress(
        outcome?.number ?: round?.cards,
        duration,
        easing = if (game == Game.PLINKO || extended || dealtCards) LinearEasing else FastOutSlowInEasing
    )
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val height = (maxWidth * .45f).coerceIn(108.dp, 166.dp)
        Canvas(Modifier.fillMaxWidth().height(height).reveal(outcome?.number ?: round?.cards?.size, 5).clip(Frame).border(Edge, Frame)) {
            if (art == null) {
                drawRect(flatBackground)
                return@Canvas
            }
            drawRect(flatBackground)
            val scale = minOf(size.width / StageWidth, size.height / StageHeight)
            val left = (size.width - StageWidth * scale) / 2
            val top = (size.height - StageHeight * scale) / 2
            withTransform({
                translate(left, top)
                scale(scale, scale, Offset.Zero)
            }) {
                val progress = motion.floatValue
                val stage = Stage(this, art, lite, cardBack, chipStyle, if (dealtCards) progress else 1f)
                when (game) {
                    Game.SLOTS -> if (extended) stage.extendedReels(outcome, progress) else stage.reels(outcome, progress)
                    Game.ROULETTE, Game.WHEEL -> stage.wheel(game, outcome, progress, drawRisk)
                    Game.CRASH -> {
                        val elapsed = if (replay && progress < 1f) outcome?.visual?.firstOrNull()?.let {
                            flightSeconds(it) * progress
                        } else null
                        val reading = elapsed?.let { (kotlin.math.exp(it / 5f) * 100).toInt() }
                        stage.flight(outcome, reading ?: flight?.intValue ?: 100,
                            elapsed ?: flightTime?.floatValue, checkNotNull(flightPlot))
                    }
                    Game.PLINKO -> stage.plinko(outcome, plinkoPaths, rows, progress, drawRisk)
                    Game.MINES -> stage.mines(if (progress >= 1f || outcome == null) outcome else
                        outcome.copy(visual = emptyList(), marks = outcome.marks.take((progress * (outcome.marks.size+1)).toInt())), round)
                    Game.DICE -> stage.dice(outcome, progress)
                    Game.LIMBO -> stage.limbo(outcome, progress)
                    Game.KENO -> stage.keno(if (progress >= 1f || outcome == null) outcome else
                        outcome.copy(visual = outcome.visual.take((progress * 6).toInt())))
                    Game.POKER -> stage.poker(outcome, round)
                    Game.HILO -> stage.hilo(outcome, round)
                    Game.DRAGON -> stage.dragonTiger(outcome)
                    Game.BLACKJACK, Game.BACCARAT -> stage.tableCards(game, outcome, round)
                }
            }
        }
    }
}

@Composable
internal fun GameCover(game: Game, modifier: Modifier = Modifier, compact: Boolean = false) {
    ArtworkImage(
        id = coverArt(game),
        modifier = modifier.clip(Tile),
        sampleSize = if (compact) 4 else 2,
        contentScale = ContentScale.Crop
    )
}

private val reelArt = listOf(
    R.drawable.slot_diamond, R.drawable.slot_club, R.drawable.slot_heart,
    R.drawable.slot_spade, R.drawable.slot_star
)
private val extendedReelArt = reelArt + listOf(R.drawable.slot_wild, R.drawable.slot_scatter)
private val diceArt = listOf(
    R.drawable.dice_1, R.drawable.dice_2, R.drawable.dice_3,
    R.drawable.dice_4, R.drawable.dice_5, R.drawable.dice_6
)
private val cardFaces = listOf(R.drawable.card_face) + "♠♥♣♦".map(::suitArt)
private val pokerChips = listOf(R.drawable.chip_red, R.drawable.chip_gold, R.drawable.chip_blue)
private val cardGames = setOf(Game.BLACKJACK, Game.BACCARAT, Game.POKER, Game.HILO, Game.DRAGON)

@Composable
private fun rememberStageArt(game: Game, lite: Boolean, cardBack: Int, chipStyle: Int, extended: Boolean): StageArt? {
    val resources = LocalContext.current.resources
    val assets = remember(game, lite, cardBack, chipStyle, extended) {
        stageAssets(game, lite, cardBack, chipStyle, extended)
    }
    var art by remember(assets, resources) { mutableStateOf(assets.load(::cachedArtwork)) }
    LaunchedEffect(assets, resources) {
        if (art == null) {
            art = withContext(artworkDispatcher) {
                assets.load { id, sampleSize -> decodeArtwork(resources, id, sampleSize) }
            }
        }
    }
    return art
}

private class StageAssets(private val samples: Map<Int, Int>) {
    fun load(bitmap: (Int, Int) -> Bitmap?): StageArt? {
        val sprites = HashMap<Int, Bitmap>(samples.size)
        for ((id, sampleSize) in samples) {
            sprites[id] = bitmap(id, sampleSize) ?: return null
        }
        return StageArt(sprites)
    }
}

private fun stageAssets(game: Game, lite: Boolean, cardBack: Int, chipStyle: Int, extended: Boolean): StageAssets {
    val cardArt = cardFaces + cardBack
    val ids = when (game) {
        Game.SLOTS -> if (extended) extendedReelArt else reelArt + R.drawable.slots_frame_3x3
        Game.ROULETTE -> listOf(R.drawable.roulette_wheel, R.drawable.roulette_ball)
        Game.BLACKJACK -> cardArt
        Game.BACCARAT -> cardArt
        Game.CRASH -> if (lite) listOf(R.drawable.aviator_plane)
            else listOf(R.drawable.aviator_plane, R.drawable.crash_sky, R.drawable.crash_clouds)
        Game.PLINKO -> listOf(R.drawable.plinko_ball) +
            if (lite) emptyList() else listOf(R.drawable.plinko_peg)
        Game.MINES -> listOf(R.drawable.mines_closed, R.drawable.mines_mine, R.drawable.mines_safe)
        Game.DICE -> diceArt
        Game.POKER -> cardArt + pokerChips.map { chipArt(it, chipStyle) }
        Game.WHEEL -> listOf(R.drawable.wheel_8, R.drawable.wheel_pointer)
        Game.KENO -> listOf(R.drawable.keno_ball)
        Game.HILO -> cardArt + listOf(R.drawable.hilo_up, R.drawable.hilo_down)
        Game.LIMBO -> listOf(R.drawable.limbo_marker)
        Game.DRAGON -> cardArt + listOf(R.drawable.dragon_emblem, R.drawable.tiger_emblem)
    }
    return StageAssets(ids.associateWith { id ->
        val canSample = id in largeStageArt || id in smallDrawnSprites || id == cardBack
        when {
            lite && id in largeStageArt -> 4
            lite || canSample -> 2
            else -> 1
        }
    })
}

private val largeStageArt = setOf(
    R.drawable.slots_frame_3x3, R.drawable.roulette_wheel, R.drawable.wheel_8,
    R.drawable.crash_sky, R.drawable.crash_clouds
)

// These source images are drawn at 63 stage units or less.
private val smallDrawnSprites = (extendedReelArt + diceArt + cardFaces + pokerChips + listOf(
    R.drawable.aviator_plane, R.drawable.roulette_ball, R.drawable.plinko_ball, R.drawable.plinko_peg,
    R.drawable.chip_red, R.drawable.chip_gold, R.drawable.chip_blue, R.drawable.keno_ball
)).toSet()

private class StageArt(val sprites: Map<Int, Bitmap>) {
    val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    val filter = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    val destination = RectF()
    val sans: Typeface = Typeface.create("sans-serif", Typeface.BOLD)
    val condensed: Typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)

}

private class Stage(
    scope: DrawScope,
    private val art: StageArt,
    private val lite: Boolean,
    private val cardBack: Int,
    private val chipStyle: Int,
    private val dealProgress: Float
) : DrawScope by scope {
    private var nextCard = 0
    private fun sprite(id: Int, at: Offset, width: Float, opacity: Float = 1f) {
        val bitmap = art.sprites.getValue(id)
        val halfWidth = width / 2
        val halfHeight = halfWidth * bitmap.height / bitmap.width
        art.destination.set(at.x - halfWidth, at.y - halfHeight, at.x + halfWidth, at.y + halfHeight)
        art.filter.alpha = (255 * opacity).toInt()
        drawIntoCanvas { it.nativeCanvas.drawBitmap(bitmap, null, art.destination, art.filter) }
    }

    private fun type(text: String, at: Offset, height: Float, tint: Color = Porcelain, compact: Boolean = false) {
        val paint = art.textPaint
        paint.color = tint.toArgb()
        paint.textSize = height
        paint.typeface = if (compact) art.condensed else art.sans
        val baseline = at.y - (paint.ascent() + paint.descent()) / 2
        drawIntoCanvas { it.nativeCanvas.drawText(text, at.x, baseline, paint) }
    }

    private fun rule(start: Offset, end: Offset, tint: Color = Brass.copy(alpha = .3f), thickness: Float = 1f) =
        drawLine(tint, start, end, thickness, StrokeCap.Round)

    private fun rect(left: Float, top: Float, width: Float, height: Float, radius: Float, fill: Color, edge: Color? = null) {
        val origin = Offset(left, top)
        val extent = Size(width, height)
        drawRoundRect(fill, origin, extent, CornerRadius(radius))
        if (edge != null) drawRoundRect(edge, origin, extent, CornerRadius(radius), style = Stroke(1f))
    }

    private fun label(text: String, x: Float, y: Float, tint: Color = Haze) =
        type(text, Offset(x, y), 9.5f, tint, compact = true)

    private fun polygon(points: List<Offset>): Path = Path().apply {
        moveTo(points[0].x, points[0].y)
        for (point in points.drop(1)) lineTo(point.x, point.y)
        close()
    }

    private fun polar(center: Offset, radius: Float, angle: Float): Offset {
        val radians = angle * PI / 180
        return center + Offset((cos(radians) * radius).toFloat(), (sin(radians) * radius).toFloat())
    }

    private fun diamond(center: Offset, width: Float, height: Float, tint: Color) {
        val halfW = width / 2
        val halfH = height / 2
        val face = polygon(listOf(
            center - Offset(0f, halfH),
            center + Offset(halfW, 0f),
            center + Offset(0f, halfH),
            center - Offset(halfW, 0f)
        ))
        drawPath(face, Brush.linearGradient(listOf(tint.copy(alpha = .45f), tint), center - Offset(0f, halfH), center + Offset(0f, halfH)))
        rule(center - Offset(0f, halfH), center, Color.White.copy(alpha = .58f))
        rule(center - Offset(halfW, 0f), center + Offset(halfW, 0f), Color.White.copy(alpha = .40f))
        drawPath(face, tint.copy(alpha = .85f), style = Stroke(1f))
    }

    private fun card(
        center: Offset,
        width: Float,
        card: Int?,
        tilt: Float = 0f,
        slot: Boolean = false
    ) {
        val height = width * 1.35f
        val left = center.x - width / 2
        val top = center.y - height / 2
        val dealIndex = if (slot) 0 else nextCard++
        val progress = if (slot || dealProgress >= 1f) 1f else FastOutSlowInEasing.transform(
            (dealProgress * 1.45f - dealIndex.coerceAtMost(7) * .055f).coerceIn(0f, 1f)
        )
        if (progress <= 0f) return
        val face = card.takeIf { progress >= .47f }
        val flip = if (card != null) abs(progress * 2f - 1f).coerceAtLeast(.08f) else 1f
        withTransform({
            translate(9f * (1f - progress), -19f * (1f - progress))
            rotate(tilt + (1f - progress) * 13f, center)
            scale(flip, 1f, center)
        }) {
            if (slot) {
                this@Stage.rect(left, top, width, height, width * .13f, Deep.copy(alpha = .2f), Porcelain.copy(alpha = .16f))
                this@Stage.rule(center - Offset(width * .09f, 0f), center + Offset(width * .09f, 0f), Porcelain.copy(alpha = .25f))
                return@withTransform
            }
            this@Stage.sprite(if (face == null) this@Stage.cardBack else R.drawable.card_face, center, width)
            if (face != null) {
                val code = cardLabel(face)
                val suit = code.last()
                val color = if (suit == '♥' || suit == '♦') Scarlet else Deep
                this@Stage.type(code.dropLast(1), Offset(left + width * .27f, top + height * .25f), width * .29f, color)
                this@Stage.sprite(suitArt(suit), Offset(center.x, top + height * .66f), width * .43f)
            }
        }
    }

    private fun cardGroup(centerX: Float, y: Float, cards: List<Int?>, width: Float, limit: Int = 4) {
        val visible = cards.take(limit)
        val gap = minOf(width * .92f, 120f / visible.size.coerceAtLeast(1))
        visible.forEachIndexed { i, c ->
            val distance = i - (visible.size - 1) / 2f
            card(Offset(centerX + gap * distance, y), width, c, distance * 4f)
        }
    }

    fun tableCards(game: Game, outcome: Outcome?, round: Round?) {
        val leftHand = outcome?.hands?.getOrNull(0)
        val rightHand = outcome?.hands?.getOrNull(1)
        val left = when {
            leftHand != null -> leftHand.cards
            round != null -> round.cards
            else -> List<Int?>(2) { null }
        }
        val right = when {
            rightHand != null -> rightHand.cards
            round != null -> round.house.take(1) + listOf(null)
            else -> List<Int?>(2) { null }
        }
        val leftScore = leftHand?.value?.takeIf { it.isNotBlank() } ?: round?.let { blackjackTotal(round.cards).toString() }
        val rightScore = rightHand?.value?.takeIf { it.isNotBlank() }
        if (game == Game.BLACKJACK) {
            rule(Offset(180f, 26f), Offset(180f, 134f))
            label("ДИЛЕР", 78f, 47f, Brass)
            label("ВЫ", 78f, 115f, ActiveGold)
            cardGroup(180f, 44f, right, 29f, limit = 5)
            cardGroup(180f, 115f, left, 29f, limit = 5)
            rightScore?.let { type(it, Offset(280f, 47f), 18f, Brass) }
            leftScore?.let { type(it, Offset(280f, 115f), 18f, Jade) }
            return
        }
        val border = Brass.copy(alpha = .32f)
        rect(12f, 14f, 160f, 132f, 11f, Deep.copy(alpha = .29f), border)
        rect(188f, 14f, 160f, 132f, 11f, Deep.copy(alpha = .29f), border)
        label("PLAYER", 92f, 31f, ActiveGold)
        label("BANKER", 268f, 31f, Brass)
        cardGroup(92f, 83f, left, 43f)
        cardGroup(268f, 83f, right, 43f)
        if (leftScore != null) type(leftScore, Offset(92f, 129f), 15f, Jade)
        if (rightScore != null) type(rightScore, Offset(268f, 129f), 15f, Brass)
    }

    fun poker(outcome: Outcome?, round: Round?) {
        val ovalCenter = Offset(180f, 82f)
        drawRoundRect(Navy, Offset(15f, 16f), Size(330f, 128f), CornerRadius(64f))
        drawRoundRect(Brass.copy(alpha = .55f), Offset(15f, 16f), Size(330f, 128f), CornerRadius(64f), style = Stroke(2.5f))
        drawRoundRect(Brush.radialGradient(listOf(Moss, Navy), ovalCenter, 172f),
            Offset(24f, 24f), Size(312f, 110f), CornerRadius(55f))
        drawRoundRect(Bronze.copy(alpha = .5f), Offset(29f, 29f), Size(302f, 100f), CornerRadius(50f), style = Stroke(1f))
        val table = round?.poker
        val board = if (table != null) table.board.take(table.visible) else outcome?.visual.orEmpty()
        val player = table?.seats?.firstOrNull()?.hole ?: outcome?.hands?.firstOrNull()?.cards.orEmpty()
        for (i in 0..4) {
            val c = board.getOrNull(i)
            card(Offset(112f + i * 34f, 70f), 28f, c, slot = c == null)
        }
        card(Offset(166f, 124f), 28f, player.getOrNull(0), -10f)
        card(Offset(194f, 124f), 28f, player.getOrNull(1), 10f)
        val seats = listOf(Offset(55f, 78f), Offset(180f, 28f), Offset(305f, 78f))
        seats.forEachIndexed { index, center ->
            val folded = table?.seats?.getOrNull(index + 1)?.folded == true
            val chip = chipArt(pokerChips[index], chipStyle)
            sprite(chip, center, 28f, if (folded) .35f else 1f)
            type((index + 1).toString(), center, 10f)
        }
    }

    fun hilo(outcome: Outcome?, round: Round?) {
        val first = outcome?.hands?.getOrNull(0)?.cards?.firstOrNull() ?: outcome?.visual?.firstOrNull() ?: round?.cards?.firstOrNull()
        val next = outcome?.hands?.getOrNull(1)?.cards?.firstOrNull() ?: outcome?.visual?.getOrNull(1)
        label("ОТКРЫТАЯ", 95f, 26f, Brass)
        label("СЛЕДУЮЩАЯ", 265f, 26f, ActiveGold)
        card(Offset(95f, 88f), 63f, first, -8f)
        card(Offset(265f, 88f), 63f, next, 8f)
        val comparison = if (first != null && next != null) highRank(next).compareTo(highRank(first)) else null
        sprite(R.drawable.hilo_up, Offset(180f, 61f), 35f, if (comparison == null || comparison > 0) 1f else .4f)
        sprite(R.drawable.hilo_down, Offset(180f, 108f), 35f, if (comparison == null || comparison < 0) 1f else .4f)
        if (comparison == 0) type("=", Offset(180f, 85f), 23f, Brass)
    }

    fun dragonTiger(outcome: Outcome?) {
        drawCircle(Cherry.copy(alpha = .10f), 57f, Offset(67f, 83f))
        drawCircle(Brass.copy(alpha = .10f), 57f, Offset(293f, 83f))
        sprite(R.drawable.dragon_emblem, Offset(46f, 90f), 78f)
        sprite(R.drawable.tiger_emblem, Offset(314f, 90f), 78f)
        val dragon = outcome?.hands?.getOrNull(0)?.cards?.firstOrNull() ?: outcome?.visual?.getOrNull(0)
        val tiger = outcome?.hands?.getOrNull(1)?.cards?.firstOrNull() ?: outcome?.visual?.getOrNull(1)
        label("DRAGON", 112f, 26f, Cherry)
        label("TIGER", 248f, 26f, Brass)
        card(Offset(112f, 90f), 60f, dragon, -9f)
        card(Offset(248f, 90f), 60f, tiger, 9f)
        rule(Offset(180f, 42f), Offset(180f, 63f))
        type("×", Offset(180f, 84f), 26f, Brass)
        rule(Offset(180f, 106f), Offset(180f, 127f))
    }

    fun reels(outcome: Outcome?, progress: Float) {
        val entries = outcome?.visual?.takeIf { (it.size == 3 || it.size == 9) && it.all(slotSymbols.indices::contains) }
        val rows = when (entries?.size) {
            9 -> entries.chunked(3)
            3 -> listOf(emptyList(), entries, emptyList())
            else -> listOf(listOf(1, 4, 3), listOf(0, 2, 4), listOf(2, 3, 1))
        }
        rect(8f, 5f, 344f, 150f, 10f, Deep)
        // Centres of the 104 × 42 windows in artwork/slots_frame_3x3.svg.
        sprite(R.drawable.slots_frame_3x3, Offset(180f, 80f), 360f)
        val pitch = 47f
        fun rowY(row: Int) = 33f + row * pitch
        fun columnX(column: Int) = 72f + column * 108f
        for (column in 0 until SLOT_GRID_SIZE) {
            val x = columnX(column)
            if (entries == null || progress >= 1f) {
                for (row in 0 until SLOT_GRID_SIZE) {
                    rows[row].getOrNull(column)?.let { symbol(it, Offset(x, rowY(row)), 26f) }
                }
                continue
            }
            val stopped = (progress * (1.20f - column * .10f)).coerceAtMost(1f)
            val travel = (1f - stopped) * (7f + column)
            val step = floor(travel).toInt()
            val offset = (travel - step) * pitch
            for (window in 0 until SLOT_GRID_SIZE) {
                val y = rowY(window)
                clipRect(x - 50f, y - 20f, x + 50f, y + 20f) {
                    for (row in window - 1..window + 1) {
                        val symbol = rows[(row + step).mod(SLOT_GRID_SIZE)].getOrNull(column) ?: continue
                        this@Stage.symbol(symbol, Offset(x, rowY(row) - offset), 26f)
                    }
                }
            }
        }
        val historical = outcome?.payoutRevision == 0
        val singleLine = entries?.size == 3
        for (row in 0 until SLOT_GRID_SIZE) {
            val y = rowY(row)
            val multiplier = rows[row].takeIf { entries != null && progress >= .999f && it.size == 3 }
                ?.let { slotLineMultiplier(it, historical, singleLine) }
            val tone = if (multiplier?.signum() == 1) Jade else Brass
            if (multiplier?.signum() == 1) {
                drawRoundRect(tone.copy(alpha = .78f), Offset(24f, y - 17f), Size(312f, 34f),
                    CornerRadius(5f), style = Stroke(1f))
            }
            type((row + 1).toString(), Offset(33f, y), 10f, tone)
            if (multiplier != null) type(multiplier.toPlainString().replace('.', ',') + "×", Offset(323f, y), 11f, tone, compact = true)
        }
        if (entries?.size == SLOT_GRID_SIZE * SLOT_GRID_SIZE && progress >= .999f) {
            for (index in outcome.marks.filter { it in SLOT_GRID_SIZE until slotPaylines.size }) {
                val line = slotPaylines[index]
                if (slotLineMultiplier(line.symbols(entries), historical).signum() <= 0) continue
                val start = Offset(columnX(0), rowY(line.rows.first()))
                val end = Offset(columnX(2), rowY(line.rows.last()))
                val tone = if (line.rows.first() < line.rows.last()) Jade else Gold
                rule(start, end, Deep.copy(alpha = .78f), 4f)
                rule(start, end, tone, 2f)
                type((index + 1).toString(), start - Offset(29f, 0f), 9f, tone)
            }
        }
    }

    private fun symbol(index: Int, at: Offset, extent: Float) =
        sprite(reelArt[index], at, extent * 1.48f)

    fun extendedReels(outcome: Outcome?, progress: Float) {
        val base = outcome?.visual?.takeIf { it.size == 15 && it.all(slotExtendedSymbols.indices::contains) }
        val bonuses = outcome?.bonusSpins.orEmpty().filter { it.size == 15 }
        val timeline = progress * (bonuses.size + 1)
        val bonus = if (progress < 1f) timeline.toInt().coerceAtMost(bonuses.size) else 0
        val board = bonuses.getOrNull(bonus - 1) ?: base ?: extendedPreview
        val phase = if (progress >= 1f || base == null) 1f else FastOutSlowInEasing.transform(timeline - bonus)
        val pitch = 38f
        fun rowY(row: Int) = 48f + row * pitch
        fun columnX(column: Int) = 52f + column * 64f
        rect(13f, 10f, 334f, 140f, 11f, Navy, Brass.copy(alpha = .66f))
        label(if (bonus > 0) "БОНУС · $bonus / ${bonuses.size}" else "5 × 3", 180f, 22f, Brass)
        for (column in 0..4) {
            val x = columnX(column)
            val travel = (1f - (phase * (1.16f - column * .04f)).coerceAtMost(1f)) * (7f + column)
            val whole = travel.toInt()
            val offset = (travel - whole) * pitch
            for (row in 0..2) {
                val y = rowY(row)
                rect(x - 29f, y - 17f, 58f, 34f, 5f, Deep, Brass.copy(alpha = .22f))
                if (travel == 0f) {
                    val symbol = board[row * 5 + column]
                    extendedReelArt.getOrNull(symbol)?.let { sprite(it, Offset(x, y), 31f) }
                } else clipRect(x - 28f, y - 16f, x + 28f, y + 16f) {
                    for (sourceRow in row - 1..row + 1) {
                        val symbol = board[(sourceRow + whole).mod(3) * 5 + column]
                        extendedReelArt.getOrNull(symbol)?.let {
                            this@Stage.sprite(it, Offset(x, rowY(sourceRow) - offset), 31f)
                        }
                    }
                }
            }
        }
        if (base != null && bonus == 0 && phase >= .999f) {
            outcome.marks.forEachIndexed { markIndex, index ->
                val line = slotExtendedPaylines.getOrNull(index) ?: return@forEachIndexed
                val tone = if (markIndex % 2 == 0) Jade else Gold
                line.rows.zipWithNext().forEachIndexed { column, (from, to) ->
                    val start = Offset(columnX(column), rowY(from) + 11f)
                    val end = Offset(columnX(column + 1), rowY(to) + 11f)
                    rule(start, end, Deep.copy(alpha = .75f), 3.1f)
                    rule(start, end, tone.copy(alpha = .8f), 1.5f)
                }
            }
        }
    }

    fun wheel(game: Game, outcome: Outcome?, progress: Float, risk: DrawRisk) {
        val roulette = game == Game.ROULETTE
        val payouts = if (outcome?.payoutRevision == 0) legacyWheelPayouts else risk.payouts(Game.WHEEL)
        val sectors = if (roulette) RouletteOrder.size else payouts.size
        val chosen = outcome?.visual?.firstOrNull()?.let { if (roulette) RouletteOrder.indexOf(it) else it }
            ?.takeIf { it in 0 until sectors }
        val center = Offset(126f, 83f)
        val radius = 69f
        val sweep = 360f / sectors
        // The first pocket or sector is centered at 12 o'clock in both bitmaps.
        val rotation = -(chosen ?: 0) * sweep + (1f - progress) * 720f
        rotate(rotation, center) {
            this@Stage.sprite(if (roulette) R.drawable.roulette_wheel else R.drawable.wheel_8, center, radius * 2)
        }
        if (roulette) {
            val ballAngle = -90f - if (chosen == null) 72f else (1f - progress) * 1080f
            sprite(R.drawable.roulette_ball, polar(center, radius * .56f, ballAngle), 9f)
        } else {
            payouts.forEachIndexed { index, payout ->
                val at = polar(center, radius * .66f, -90f + rotation + index * sweep)
                type(payout.replace('.', ',') + "×", at, 10.5f, Porcelain, compact = true)
            }
            sprite(R.drawable.wheel_pointer, Offset(center.x, 17f), 20f)
        }
        val output = chosen?.let {
            if (roulette) RouletteOrder[it].toString()
            else outcome?.multiplier.orEmpty().ifBlank { payouts[it] }.replace('.', ',') + "×"
        }
        rect(222f, 40f, 115f, 83f, 12f, Deep.copy(alpha = .62f), Brass.copy(alpha = .35f))
        label(if (roulette) "НОМЕР" else "МНОЖИТЕЛЬ", 279.5f, 58f)
        type(if (progress >= .999f) output ?: "—" else "· · ·", Offset(279.5f, 89f), 31f,
            if (roulette && chosen != null && RouletteOrder[chosen] == 0) Jade else Brass, compact = true)
    }

    fun plinko(outcome: Outcome?, paths: List<List<Int>>, rows: Int, progress: Float, risk: DrawRisk) {
        val gapX = 286f / rows
        val gapY = 99f / rows
        val pegSize = if (rows == 8) 7.5f else 5.5f
        fun peg(row: Int, column: Int) =
            Offset(180f + (column - row / 2f) * gapX, 20f + row * gapY)
        for (row in 0..rows) {
            for (column in 0..row) {
                val at = peg(row, column)
                if (lite || rows >= 16) drawCircle(Brass, pegSize / 4f, at)
                else sprite(R.drawable.plinko_peg, at, pegSize)
            }
        }
        val stagger = .045f
        val timeline = progress * (1f + (paths.size - 1).coerceAtLeast(0) * stagger)
        val payouts = if (outcome?.payoutRevision == 0 && rows == 8) legacyPlinkoPayouts else risk.payouts(Game.PLINKO, rows)
        val landed = IntArray(payouts.size)
        paths.forEachIndexed { i, path ->
            if (timeline - i * stagger >= .999f) landed[path.last()]++
        }
        payouts.forEachIndexed { index, payout ->
            val recorded = outcome?.multiplier.takeIf { paths.singleOrNull()?.lastOrNull() == index }
            val text = (recorded?.ifBlank { payout } ?: payout).replace('.', ',') + "×"
            val x = peg(rows, index).x
            val count = landed[index]
            val binWidth = gapX - 2f
            val tint = if (count > 0) Jade else Brass
            rect(x - binWidth / 2f, 131f, binWidth, 19f, 3f,
                tint.copy(alpha = if (count > 0) .24f else .10f), tint.copy(alpha = .55f))
            val font = minOf(10.5f, binWidth / (text.length * .48f))
            type(text, Offset(x, 140.5f), font, Porcelain, compact = true)
            if (count > 0 && paths.size > 1) type("$count", Offset(x, 126f), 7.5f, Jade)
        }
        if (paths.isEmpty()) sprite(R.drawable.plinko_ball, peg(0, 0), 13f)
        paths.forEachIndexed { i, path ->
            val fraction = timeline - i * stagger
            if (fraction in 0f..<1f) {
                val step = fraction * (rows + 1)
                val row = step.toInt().coerceAtMost(path.lastIndex)
                val part = step - row
                val contact = Offset(0f, pegSize * .6f)
                val from = peg(row, path[row]) - contact
                val to = if (row == path.lastIndex) Offset(from.x, 129f) else peg(row + 1, path[row + 1]) - contact
                val rebound = if (row < path.lastIndex) gapY * .30f else 0f
                val arc = 4f * part * (1f - part)
                val point = Offset(
                    from.x + (to.x - from.x) * part,
                    from.y + (to.y - from.y) * part * part - rebound * arc
                )
                val tint = if (i % 2 == 0) Brass else Jade
                rule(from, point, tint.copy(alpha = .60f), 1.4f)
                if (part < .24f) drawCircle(tint.copy(alpha = .55f * (1f - part * 4f)), pegSize * .45f,
                    peg(row, path[row]), style = Stroke(.8f))
                sprite(R.drawable.plinko_ball, point, if (rows == 8) 11f else 9f)
            }
        }
    }

    fun flight(outcome: Outcome?, current: Int, time: Float?, plot: FlightPlot) {
        val flying = time != null
        val recovered = outcome?.visual?.firstOrNull()?.takeIf { it in 100..10000 }
        val reading = if (flying) current else recovered
        val seconds = time ?: reading?.let(::flightSeconds) ?: 0f
        if (!lite) {
            clipRect(0f, 0f, StageWidth, StageHeight) {
                this@Stage.sprite(R.drawable.crash_sky, Offset(180f, 80f), 360f)
                this@Stage.sprite(R.drawable.crash_clouds, Offset(217f - plot.distance(seconds) * 81f, 72f), 470f, .66f)
            }
        }
        val paid = outcome?.paid?.let { it != "0" }
        val tint = when {
            flying -> Brass
            paid == true -> Jade
            paid == false -> Cherry
            else -> Brass.copy(alpha = .78f)
        }
        if (!lite) {
            for (i in 1..5) {
                val x = 20f + i * 52f
                rule(Offset(x, 16f), Offset(x, 138f), Haze.copy(alpha = .13f))
            }
        }
        for (i in 1..4) {
            val y = 16f + i * 24f
            rule(Offset(20f, y), Offset(340f, y), Haze.copy(alpha = .13f))
        }
        rule(Offset(20f, 138f), Offset(339f, 138f), Haze.copy(alpha = .36f))
        val finish = plot.update(seconds)
        if (!lite) {
            drawPath(plot.shadow(finish), plot.shading(tint))
            drawPath(plot.trace, tint.copy(alpha = .21f), style = Stroke(6f, cap = StrokeCap.Round))
        }
        drawPath(plot.trace, tint, style = Stroke(2.7f, cap = StrokeCap.Round))
        val heading = finish - plot.pointAt((seconds - .06f).coerceAtLeast(0f))
        val angle = Math.toDegrees(kotlin.math.atan2(heading.y, heading.x).toDouble()).toFloat().coerceIn(-48f, 48f)
        if (!flying && recovered != null) {
            drawCircle(tint, 5f, finish)
            drawCircle(tint.copy(alpha = .45f), 11f, finish, style = Stroke(1.8f))
            if (!lite && paid == false) {
                for (direction in 0 until 360 step 60) {
                    rule(polar(finish, 15f, direction.toFloat()), polar(finish, 22f, direction.toFloat()),
                        tint.copy(alpha = .75f), 1.4f)
                }
            }
        } else rotate(angle, finish) {
            if (flying && !this@Stage.lite) {
                val pulse = 4f * sin(seconds * 21f)
                this@Stage.rule(finish - Offset(33f + pulse, 0f), finish - Offset(14f, 0f),
                    Brass.copy(alpha = .63f), 2.6f)
            }
            this@Stage.sprite(R.drawable.aviator_plane, finish, 48f)
        }
        val value = reading?.let { formatMultiplier(it) + "×" } ?: "—"
        type(value, Offset(72f, 25f), 24f, Porcelain, compact = true)
    }

    fun mines(outcome: Outcome?, round: Round?) {
        val open = round?.selected?.toSet() ?: outcome?.marks?.toSet().orEmpty()
        val mines = outcome?.visual?.toSet().orEmpty()
        rect(20f, 14f, 145f, 132f, 12f, Deep.copy(alpha = .48f), Brass.copy(alpha = .32f))
        for (i in 0..24) {
            val point = Offset(48f + (i % 5) * 22f, 34f + (i / 5) * 22f)
            val tile = when (i) {
                in mines -> R.drawable.mines_mine
                in open -> R.drawable.mines_safe
                else -> R.drawable.mines_closed
            }
            sprite(tile, point, 21f)
            if (i == outcome?.failureCell) {
                drawRoundRect(Cherry, point - Offset(10f, 10f), Size(20f, 20f),
                    CornerRadius(4f), style = Stroke(1f))
            }
        }
        val hero = when {
            outcome?.failureCell != null -> R.drawable.mines_mine
            open.isNotEmpty() -> R.drawable.mines_safe
            else -> R.drawable.mines_closed
        }
        sprite(hero, Offset(255f, 80f), 108f)
    }


    fun dice(outcome: Outcome?, progress: Float) {
        val result = outcome?.visual?.firstOrNull()?.takeIf { it in 1..100 }
        val threshold = outcome?.marks?.singleOrNull()?.takeIf { it in 2..99 }
        val start = Offset(32f, 112f)
        val end = Offset(200f, 112f)
        val marker = threshold?.let { start + (end - start) * ((it - 1) / 99f) }
        if (marker != null) {
            val over = outcome?.pick == "over"
            rule(start, end, Cherry.copy(alpha = .65f), 8f)
            rule(if (over) marker else start, if (over) end else marker, Moss, 8f)
            rule(marker - Offset(0f, 9f), marker + Offset(0f, 9f), Brass, 2f)
            label(threshold.toString(), marker.x, 126f, Brass)
        } else {
            rule(start, end, Violet, 8f)
        }
        result?.let { drawCircle(Porcelain, 5.5f, start + (end - start) * ((it - 1) / 99f)) }
        label("1", start.x, 139f)
        label("100", end.x, 139f)
        type(result?.toString() ?: "D100", Offset(116f, 61f), 35f, Porcelain, compact = true)
        if (result != null) {
            val center = Offset(273f, 80f - 14f * sin(progress * 3.141593f))
            rotate((progress - 1f) * 155f, center) {
                this@Stage.die(center, 49f, result.toString())
            }
        } else {
            diceArt.forEachIndexed { i, id ->
                sprite(id, Offset(232f + (i % 3) * 39f, 60f + (i / 3) * 42f), 36f)
            }
        }
    }

    private fun die(center: Offset, radius: Float, face: String) {
        val vertices = (0..5).map { polar(center, radius, -90f + it * 60f) }
        val outline = polygon(vertices)
        val compass = polygon(listOf(center - Offset(0f, radius * .42f),
            center + Offset(radius * .51f, radius * .27f), center + Offset(-radius * .51f, radius * .27f)))
        drawPath(outline, Brush.linearGradient(listOf(Brass, Bronze, Violet), vertices[0], vertices[3]))
        drawPath(outline, Brass, style = Stroke(2f))
        drawPath(compass, Panel)
        drawPath(compass, Porcelain.copy(alpha = .70f), style = Stroke(1.4f))
        for (p in vertices) rule(center + (p - center) * .5f, p, Porcelain.copy(alpha = .41f), .8f)
        type(face, center + Offset(0f, 3f), radius * .43f, Porcelain, compact = true)
    }

    fun limbo(outcome: Outcome?, progress: Float) {
        val result = outcome?.visual?.firstOrNull()?.takeIf { it in 100..10000 }
        val target = outcome?.pick?.let(::parseLimboTarget)
            ?.takeIf { it in 101..10000 }
        val origin = Offset(238f, 123f)
        val levelColor = if (result != null && target != null && result >= target) Jade else Brass
        val extent = 95f
        rule(origin, origin + Offset(0f, -extent), Haze.copy(alpha = .44f), 13f)
        for (i in 0..5) {
            val y = origin.y - i * extent / 5
            rule(Offset(origin.x - 17f, y), Offset(origin.x + 17f, y), Haze.copy(alpha = .24f))
        }
        fun position(multiplier: Int) = origin.y - ln(multiplier / 100f).coerceIn(0f, Ln100) / Ln100 * extent
        if (result != null) {
            val tip = Offset(origin.x, origin.y + (position(result) - origin.y) * progress)
            rule(origin, tip, levelColor, 10f)
            diamond(tip, 18f, 23f, levelColor)
        }
        if (target != null) {
            val marker = position(target)
            rule(Offset(origin.x - 22f, marker), Offset(origin.x + 22f, marker), Cherry, 1.5f)
            sprite(R.drawable.limbo_marker, Offset(origin.x + 27f, marker), 17f)
            label(formatMultiplier(target) + "×", origin.x + 65f, marker, Cherry)
        }
        diamond(Offset(110f, 115f), 27f, 29f, Violet)
        type(result?.let { formatMultiplier(it) + "×" } ?: "—", Offset(110f, 70f), 33f, Porcelain, compact = true)
    }

    fun keno(outcome: Outcome?) {
        val drawn = outcome?.visual.orEmpty().toSet()
        val marks = outcome?.marks.orEmpty().toSet()
        for (index in 0 until 20) {
            val n = index + 1
            val at = Offset(34f + 32.5f * (index % 10), 51f + 48f * (index / 10))
            val hit = n in drawn && n in marks
            val tint = when {
                hit -> Jade
                n in drawn -> Brass
                n in marks -> Violet
                else -> null
            }
            sprite(R.drawable.keno_ball, at, 28f, if (tint != null) 1f else .65f)
            if (tint != null) drawCircle(tint, 13.5f, at, style = Stroke(1.4f))
            type(n.toString(), at, 10f, Deep, compact = true)
            if (hit) drawCircle(Jade.copy(alpha = .67f), 15.9f, at, style = Stroke(.7f))
        }
        if (outcome != null && drawn.isNotEmpty()) {
            val hits = drawn.intersect(marks).size
            if (marks.isNotEmpty()) label("СОВПАДЕНИЙ: $hits", 180f, 137f, Jade)
        }
    }

}

private val extendedPreview = listOf(1, 3, 0, 5, 4, 2, 6, 4, 0, 1, 4, 1, 3, 2, 6)

private fun validPlinkoPaths(results: List<Int>, rows: Int): List<List<Int>> =
    results.chunked(rows + 1).filter { path ->
        path.size == rows + 1 && path.withIndex().all { (row, column) -> column in 0..row }
    }

private class FlightPlot(seed: Int, lite: Boolean) {
    private val trajectory = FlightTrajectory(seed)
    private val duration = flightSeconds(10_000)
    private val stepSeconds = if (lite) .18f else 1f / 30
    private val start = pointAt(0f)
    private val history = Path().apply { moveTo(start.x, start.y) }
    private val fill = Path()
    private val shading = mutableMapOf<Color, Brush>()
    private var plottedSamples = 0
    val trace = Path()

    fun distance(seconds: Float): Float =
        (ln(1f + seconds.coerceIn(0f, duration) * .70f) / ln(1f + duration * .70f)).pow(.86f)

    fun pointAt(seconds: Float): Offset =
        Offset(30f + distance(seconds) * 286f, 138f - trajectory.heightAt(seconds))

    fun update(seconds: Float): Offset {
        val wholeSamples = (seconds / stepSeconds).toInt()
        if (wholeSamples < plottedSamples) {
            history.rewind()
            history.moveTo(start.x, start.y)
            plottedSamples = 0
        }
        // Reuse the old path when the displayed flight time advances.
        while (plottedSamples < wholeSamples) {
            plottedSamples++
            val sample = pointAt(plottedSamples * stepSeconds)
            history.lineTo(sample.x, sample.y)
        }
        val end = pointAt(seconds)
        trace.rewind()
        trace.addPath(history)
        trace.lineTo(end.x, end.y)
        return end
    }

    fun shadow(end: Offset): Path {
        fill.rewind()
        fill.addPath(trace)
        fill.lineTo(end.x, 138f)
        fill.lineTo(start.x, 138f)
        fill.close()
        return fill
    }

    fun shading(tint: Color): Brush = shading.getOrPut(tint) {
        Brush.verticalGradient(listOf(tint.copy(alpha = .22f), Color.Transparent), startY = 24f, endY = 140f)
    }
}

private val Ln100 = ln(100f)
private val RouletteOrder = listOf(
    0, 32, 15, 19, 4, 21, 2, 25, 17, 34, 6, 27, 13, 36, 11, 30, 8, 23, 10, 5, 24, 16,
    33, 1, 20, 14, 31, 9, 22, 18, 29, 7, 28, 12, 35, 3, 26
)
