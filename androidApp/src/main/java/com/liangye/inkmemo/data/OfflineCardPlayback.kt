package com.liangye.inkmemo.data

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaDataSource
import android.media.MediaPlayer
import app.kompakt.flashcards.core.Card
import app.kompakt.flashcards.core.RichText
import app.kompakt.flashcards.core.japaneseReading
import app.kompakt.flashcards.core.offlineAudioEntry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/** Plays local recordings first, using system speech when the card has no recording. */
internal class OfflineCardPlayback(
    context: Context,
    private val scope: CoroutineScope,
    private val showError: (String) -> Unit,
) {
    private val pack = OfflineAudioPack(context.filesDir)
    private val speech = OfflineSpeech(context, showError)
    private var lookup: Job? = null
    private var player: MediaPlayer? = null

    fun play(card: Card, reportUnavailable: Boolean = false) {
        stop()
        lookup = scope.launch {
            val clip = withContext(Dispatchers.IO) {
                runCatching { pack.readClip(card.offlineAudioEntry()) }.getOrNull()
            }
            val fallback = {
                val reading = card.japaneseReading()
                val front = RichText.plain(card.front).trim()
                when {
                    reading != null -> speech.speak(reading, Locale.JAPANESE, reportUnavailable)
                    englishFront.matches(front) -> speech.speak(front, Locale.US, reportUnavailable)
                    reportUnavailable -> showError("该卡片没有可用的离线发音。")
                    else -> Unit
                }
            }
            if (clip == null) fallback() else playClip(clip, fallback)
        }
    }

    fun stop() {
        lookup?.cancel()
        lookup = null
        releasePlayer()
        speech.stop()
    }

    fun close() {
        stop()
        speech.close()
    }

    private fun playClip(clip: ByteArray, fallback: () -> Unit) {
        val playing = MediaPlayer()
        player = playing
        val prepared = runCatching {
            playing.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            playing.setDataSource(ClipSource(clip))
            playing.setOnPreparedListener {
                if (it === player && runCatching { it.start() }.isFailure) {
                    releasePlayer()
                    fallback()
                }
            }
            playing.setOnCompletionListener { if (it === player) releasePlayer() }
            playing.setOnErrorListener { failedPlayer, _, _ ->
                if (failedPlayer === player) {
                    releasePlayer()
                    fallback()
                }
                true
            }
            playing.prepareAsync()
        }
        if (prepared.isFailure) {
            releasePlayer()
            fallback()
        }
    }

    private fun releasePlayer() {
        player?.release()
        player = null
    }

    private class ClipSource(private val clip: ByteArray) : MediaDataSource() {
        override fun getSize(): Long = clip.size.toLong()

        override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
            if (size == 0) return 0
            if (position < 0 || position >= clip.size) return -1
            val start = position.toInt()
            val count = minOf(size, clip.size - start)
            clip.copyInto(buffer, offset, start, start + count)
            return count
        }

        override fun close() = Unit
    }

    private companion object {
        val englishFront = Regex("^[A-Za-z][A-Za-z0-9'’\\-.,!? /\\s]*$")
    }
}
