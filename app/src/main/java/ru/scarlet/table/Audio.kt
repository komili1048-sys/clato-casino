package ru.scarlet.table

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.SoundPool
import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.annotation.RawRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

@Composable
internal fun rememberAudio(effects: Float, music: Float, haptics: Boolean): TableAudio {
    val context = LocalContext.current.applicationContext
    val view = LocalView.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val audio = remember(context, view, lifecycle) { TableAudio(context, view) }
    SideEffect { audio.settings(effects, music, haptics) }
    DisposableEffect(lifecycle, audio) {
        val observer = LifecycleEventObserver { _, _ ->
            audio.foreground(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
        }
        lifecycle.addObserver(observer)
        audio.foreground(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
        onDispose {
            lifecycle.removeObserver(observer)
            audio.close()
        }
    }
    return audio
}

internal class TableAudio(private val context: Context, private val view: View) {
    private val realAudio = !Build.FINGERPRINT.orEmpty().contains("robolectric", ignoreCase = true)
    private var active = false
    private var closed = false
    private var effects = 0f
    private var music = 0f
    private var haptics = false
    private var sounds: SoundPool? = null
    private var effectsUnavailable = false
    private var musicUnavailable = false
    private var player: MediaPlayer? = null
    private var musicReady = false
    private val samples = mutableMapOf<Int, Int>()
    private val loaded = mutableSetOf<Int>()
    private val streams = ArrayDeque<Int>()

    fun settings(effects: Float, music: Float, haptics: Boolean) {
        if (this.effects == effects && this.music == music && this.haptics == haptics) return
        this.effects = effects.coerceIn(0f, 1f)
        this.music = music.coerceIn(0f, 1f)
        this.haptics = haptics
        if (this.effects == 0f) stopOneShots()
        else sounds?.let { pool -> streams.forEach { pool.setVolume(it, this.effects, this.effects) } }
        syncAudio()
    }

    fun foreground(active: Boolean) {
        if (this.active == active || closed) return
        this.active = active
        if (!active) stopOneShots()
        syncAudio()
    }

    fun tap() {
        feedback(HapticFeedbackConstants.CLOCK_TICK)
        cue(R.raw.audio_chip)
    }

    fun play(game: Game) {
        feedback(HapticFeedbackConstants.VIRTUAL_KEY)
        cue(when (game) {
            Game.BLACKJACK, Game.BACCARAT, Game.POKER, Game.HILO, Game.DRAGON -> R.raw.audio_card
            Game.CRASH -> R.raw.audio_plane
            Game.SLOTS, Game.ROULETTE, Game.WHEEL, Game.PLINKO -> R.raw.audio_wheel
            else -> R.raw.audio_chip
        })
    }

    fun win() {
        feedback(if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.LONG_PRESS)
        cue(R.raw.audio_win)
    }

    private fun feedback(effect: Int) {
        if (!closed && active && haptics) view.performHapticFeedback(effect)
    }

    private fun cue(@RawRes id: Int) {
        if (!active || closed || effects == 0f) return
        val pool = sounds ?: return
        val sample = samples[id]?.takeIf { it in loaded } ?: return
        val stream = pool.play(sample, effects, effects, 1, 0, 1f)
        if (stream != 0) {
            if (streams.size >= 12) streams.removeFirst()
            streams.addLast(stream)
        }
    }

    private fun syncAudio() {
        if (closed || !realAudio) return
        if (active && effects > 0f && sounds == null && !effectsUnavailable) openEffects()
        if (active && music > 0f && player == null && !musicUnavailable) openMusic()
        updateMusicPlayback()
    }

    private fun openEffects() {
        var created: SoundPool? = null
        try {
            val pool = SoundPool.Builder()
                .setMaxStreams(4)
                .setAudioAttributes(gameAudio(AudioAttributes.CONTENT_TYPE_SONIFICATION))
                .build()
            created = pool
            sounds = pool
            pool.setOnLoadCompleteListener { source, sample, status ->
                if (sounds === source && status == 0) loaded.add(sample)
            }
            for (id in effectsResources) samples[id] = pool.load(context, id, 1)
        } catch (_: RuntimeException) {
            created?.release()
            sounds = null
            loaded.clear()
            samples.clear()
            effectsUnavailable = true
        }
    }

    private fun openMusic() {
        var created: MediaPlayer? = null
        try {
            val track = MediaPlayer()
            created = track
            player = track
            track.setAudioAttributes(gameAudio(AudioAttributes.CONTENT_TYPE_MUSIC))
            checkNotNull(context.resources.openRawResourceFd(R.raw.table_music)).use { source ->
                track.setDataSource(source.fileDescriptor, source.startOffset, source.length)
            }
            track.setOnPreparedListener {
                if (player === it && !closed) {
                    musicReady = true
                    it.isLooping = true
                    updateMusicPlayback()
                }
            }
            track.setOnErrorListener { failed, _, _ ->
                if (player === failed) forgetMusic()
                true
            }
            track.prepareAsync()
        } catch (_: Exception) {
            if (player === created) forgetMusic() else created?.release()
        }
    }

    private fun updateMusicPlayback() {
        val track = player?.takeIf { musicReady } ?: return
        try {
            if (active && music > 0f) {
                track.setVolume(music, music)
                if (!track.isPlaying) track.start()
            } else if (track.isPlaying) {
                track.pause()
            }
        } catch (_: IllegalStateException) {
            forgetMusic()
        }
    }

    private fun forgetMusic() {
        val old = player
        player = null
        musicReady = false
        musicUnavailable = true
        old?.release()
    }

    private fun stopOneShots() {
        sounds?.let { pool -> streams.forEach(pool::stop) }
        streams.clear()
    }

    fun close() {
        if (closed) return
        closed = true
        stopOneShots()
        sounds?.release()
        sounds = null
        loaded.clear()
        samples.clear()
        forgetMusic()
    }
}

private val effectsResources = intArrayOf(
    R.raw.audio_chip, R.raw.audio_card, R.raw.audio_plane, R.raw.audio_wheel, R.raw.audio_win
)

private fun gameAudio(type: Int): AudioAttributes = AudioAttributes.Builder()
    .setUsage(AudioAttributes.USAGE_GAME)
    .setContentType(type)
    .build()
