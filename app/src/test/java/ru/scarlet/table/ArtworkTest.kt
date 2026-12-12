package ru.scarlet.table

import android.graphics.drawable.VectorDrawable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class ArtworkTest {
    @Test fun vectorFramesAndSymbolsRetainAspectAndReuseDecodedSprites() {
        val resources = RuntimeEnvironment.getApplication().resources
        val grid = R.drawable.slots_frame_3x3
        val sprites = listOf(grid, R.drawable.slot_diamond, R.drawable.slot_heart, R.drawable.slot_star,
            R.drawable.slot_club, R.drawable.slot_spade, R.drawable.hilo_up, R.drawable.hilo_down)
        for (id in sprites + Game.entries.map(::coverArt) + listOf(R.drawable.card_face, R.drawable.chip_gold)) {
            assertTrue(resources.getDrawable(id, null) is VectorDrawable)
        }
        for (id in sprites) {
            for (sample in listOf(2, 4)) {
                val image = decodeArtwork(resources, id, sample)
                assertSame(image, cachedArtwork(id, sample))
                if (id == grid) assertEquals(image.width * 4, image.height * 9)
                else assertEquals(image.width, image.height)
            }
        }
    }

    @Test fun catalogAndCardsPreserveProportionsInBothModes() {
        val resources = RuntimeEnvironment.getApplication().resources
        for (game in Game.entries) {
            for (sample in listOf(2, 4, 8)) {
                val cover = decodeArtwork(resources, coverArt(game), sample)
                assertEquals(cover.width * 5, cover.height * 8)
            }
        }
        for (id in listOf(R.drawable.card_back, R.drawable.card_face)) {
            for (sample in listOf(1, 2)) {
                val card = decodeArtwork(resources, id, sample)
                assertEquals(card.width * 135, card.height * 100)
            }
        }
    }
}
