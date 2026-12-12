package ru.scarlet.table

import android.content.res.Resources
import android.graphics.Bitmap
import androidx.core.graphics.createBitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.withContext

internal val LocalLiteMode = compositionLocalOf { false }

@DrawableRes
internal fun cardBackArt(style: Int): Int = when (style) {
    1 -> R.drawable.card_back_lunar
    2 -> R.drawable.card_back_ruby
    else -> R.drawable.card_back
}

@DrawableRes
internal fun chipArt(@DrawableRes original: Int, style: Int): Int = when (style) {
    1 -> R.drawable.chip_graphite
    2 -> R.drawable.chip_ruby
    else -> original
}

private val chipSprites = setOf(R.drawable.chip_red, R.drawable.chip_gold, R.drawable.chip_blue)

@DrawableRes
internal fun suitArt(suit: Char) = when (suit) {
    '♠' -> R.drawable.suit_spade
    '♥' -> R.drawable.suit_heart
    '♣' -> R.drawable.suit_club
    '♦' -> R.drawable.suit_diamond
    else -> error("Unknown suit: $suit")
}

@DrawableRes
internal fun coverArt(game: Game) =
    when (game) {
        Game.SLOTS -> R.drawable.cover_slots
        Game.ROULETTE -> R.drawable.cover_roulette
        Game.BLACKJACK -> R.drawable.cover_blackjack
        Game.BACCARAT -> R.drawable.cover_baccarat
        Game.CRASH -> R.drawable.cover_crash
        Game.PLINKO -> R.drawable.cover_plinko
        Game.MINES -> R.drawable.cover_mines
        Game.DICE -> R.drawable.cover_dice
        Game.POKER -> R.drawable.cover_poker
        Game.WHEEL -> R.drawable.cover_wheel
        Game.KENO -> R.drawable.cover_keno
        Game.HILO -> R.drawable.cover_hilo
        Game.LIMBO -> R.drawable.cover_limbo
        Game.DRAGON -> R.drawable.cover_dragon
    }

private data class ArtworkKey(@DrawableRes val id: Int, val sampleSize: Int)

// All game artwork is bundled in drawable-nodpi and shared by the canvas and Compose.
private val artworkCache = object : LruCache<ArtworkKey, Bitmap>(16 * 1024 * 1024) {
    override fun sizeOf(key: ArtworkKey, value: Bitmap): Int = value.allocationByteCount
}

@OptIn(ExperimentalCoroutinesApi::class)
internal val artworkDispatcher = Dispatchers.IO.limitedParallelism(2)

internal fun cachedArtwork(@DrawableRes id: Int, sampleSize: Int): Bitmap? =
    artworkCache.get(ArtworkKey(id, sampleSize))

private val rasterSprites = setOf(
    R.drawable.roulette_wheel, R.drawable.wheel_8, R.drawable.crash_sky,
    R.drawable.crash_clouds, R.drawable.dragon_emblem, R.drawable.tiger_emblem
)
private val covers = Game.entries.map(::coverArt).toSet()

internal fun decodeArtwork(resources: Resources, @DrawableRes id: Int, sampleSize: Int = 1): Bitmap {
    cachedArtwork(id, sampleSize)?.let { return it }
    // Rasterize once on the artwork dispatcher, never during reel animation.
    if (id !in rasterSprites) {
        val vector = resources.getDrawable(id, null)
        val base = when (id) {
            R.drawable.slots_frame_3x3 -> 2160
            in covers -> 1088
            else -> 320
        }
        val width = (base / sampleSize).coerceAtLeast(1)
        val height = when (id) {
            R.drawable.slots_frame_3x3 -> width * 4 / 9
            R.drawable.card_back, R.drawable.card_back_lunar, R.drawable.card_back_ruby,
            R.drawable.card_face -> width * 135 / 100
            R.drawable.aviator_plane -> width * 56 / 100
            in covers -> width * 5 / 8
            else -> width
        }.coerceAtLeast(1)
        val bitmap = createBitmap(width, height)
        vector.setBounds(0, 0, width, height)
        vector.draw(android.graphics.Canvas(bitmap))
        artworkCache.put(ArtworkKey(id, sampleSize), bitmap)
        return bitmap
    }
    val options = BitmapFactory.Options().apply {
        inSampleSize = sampleSize
        inScaled = false
    }
    return checkNotNull(BitmapFactory.decodeResource(resources, id, options)).also {
        artworkCache.put(ArtworkKey(id, sampleSize), it)
    }
}

@Composable
private fun rememberArtwork(@DrawableRes id: Int, sampleSize: Int = 1): Bitmap? {
    val resources = LocalContext.current.resources
    var bitmap by remember(resources, id, sampleSize) {
        mutableStateOf(cachedArtwork(id, sampleSize))
    }
    LaunchedEffect(resources, id, sampleSize) {
        if (bitmap == null) {
            bitmap = withContext(artworkDispatcher) { decodeArtwork(resources, id, sampleSize) }
        }
    }
    return bitmap
}

@Composable
internal fun ArtworkImage(
    @DrawableRes id: Int,
    modifier: Modifier,
    sampleSize: Int = 1,
    contentScale: ContentScale = ContentScale.Fit,
    applyCollectibleStyle: Boolean = true
) {
    val selected = when {
        !applyCollectibleStyle -> id
        id == R.drawable.card_back -> cardBackArt(LocalCardStyle.current)
        id in chipSprites -> chipArt(id, LocalChipStyle.current)
        else -> id
    }
    val bitmap = rememberArtwork(selected, if (LocalLiteMode.current) sampleSize * 2 else sampleSize)
    if (bitmap == null) {
        Box(modifier)
    } else {
        Image(remember(bitmap) { bitmap.asImageBitmap() }, null, modifier, contentScale = contentScale)
    }
}
