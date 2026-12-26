package com.example.player

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.example.model.SubtitleCue
import com.example.model.TargetLanguage
import java.util.Locale
import kotlin.math.abs

/**
 * Dual-mode voice-over engine:
 *  1. Streams neural dubbed MP3 audio from a configured VOT Worker via MediaPlayer.
 *  2. Falls back seamlessly to on-device Android TextToSpeech synchronized with subtitle cues,
 *     automatically ducking the original video volume while a translated phrase is spoken.
 */
class VoiceOverEngine(
    context: Context,
    private val onDuckingChanged: (Boolean) -> Unit,
) : TextToSpeech.OnInitListener {

    private var tts: TextToSpeech? = try {
        TextToSpeech(context.applicationContext, this)
    } catch (_: Throwable) {
        null
    }
    private var ttsReady = false
    private var currentLang: TargetLanguage = TargetLanguage.RU
    private var currentRate: Float = 1.05f
    private var lastSpokenCueIndex: Int = -1

    private var votMediaPlayer: MediaPlayer? = null
    private var votAudioUrl: String? = null
    private var votPrepared = false

    override fun onInit(status: Int) {
        ttsReady = status == TextToSpeech.SUCCESS
        if (ttsReady) {
            applyLanguage(currentLang)
            tts?.setSpeechRate(currentRate)
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    onDuckingChanged(true)
                }

                override fun onDone(utteranceId: String?) {
                    onDuckingChanged(false)
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    onDuckingChanged(false)
                }

                override fun onStop(utteranceId: String?, interrupted: Boolean) {
                    onDuckingChanged(false)
                }
            })
        }
    }

    fun setLanguage(language: TargetLanguage) {
        if (currentLang == language) return
        currentLang = language
        if (ttsReady) applyLanguage(language)
    }

    fun setSpeechRate(rate: Float) {
        currentRate = rate.coerceIn(0.7f, 1.8f)
        if (ttsReady) tts?.setSpeechRate(currentRate)
    }

    private fun applyLanguage(language: TargetLanguage) {
        val locale = Locale.forLanguageTag(language.localeTag)
        val res = tts?.setLanguage(locale)
        if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
            tts?.setLanguage(Locale(language.code))
        }
    }

    fun loadVotAudio(url: String?) {
        releaseVotPlayer()
        votAudioUrl = url?.takeIf { it.startsWith("https://") }
        val target = votAudioUrl ?: return
        try {
            val mp = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                setDataSource(target)
                setOnPreparedListener {
                    votPrepared = true
                }
                setOnErrorListener { _, _, _ ->
                    votPrepared = false
                    votAudioUrl = null
                    true
                }
                prepareAsync()
            }
            votMediaPlayer = mp
        } catch (_: Exception) {
            releaseVotPlayer()
        }
    }

    fun hasActiveVotStream(): Boolean = votPrepared && votMediaPlayer != null

    fun syncPlayback(
        positionMs: Long,
        isPlaying: Boolean,
        voiceOverEnabled: Boolean,
        activeCue: SubtitleCue?,
    ) {
        if (!voiceOverEnabled) {
            pauseAll()
            return
        }

        // Prefer VOT Worker dubbed MP3 stream if available and prepared
        val mp = votMediaPlayer
        if (mp != null && votPrepared) {
            tts?.stop()
            if (isPlaying) {
                val drift = abs(mp.currentPosition - positionMs)
                if (drift > 1200L) {
                    mp.seekTo(positionMs.toInt().coerceAtLeast(0))
                }
                if (!mp.isPlaying) {
                    mp.start()
                    onDuckingChanged(true)
                }
            } else if (mp.isPlaying) {
                mp.pause()
                onDuckingChanged(false)
            }
            return
        }

        // Synchronized on-device TTS voice-over fallback
        if (!isPlaying) {
            tts?.stop()
            onDuckingChanged(false)
            return
        }

        if (activeCue == null) {
            return
        }

        val textToSpeak = activeCue.translatedText.ifBlank { activeCue.originalText }.trim()
        if (textToSpeak.isEmpty()) return

        if (activeCue.index != lastSpokenCueIndex && ttsReady) {
            lastSpokenCueIndex = activeCue.index
            val cueDurSec = ((activeCue.endMs - activeCue.startMs).coerceAtLeast(1500L)) / 1000f
            val wordCount = textToSpeak.split(Regex("\\s+")).size
            val desiredRate = when {
                wordCount / cueDurSec > 3.2f -> (currentRate * 1.25f).coerceAtMost(1.85f)
                wordCount / cueDurSec > 2.4f -> (currentRate * 1.1f).coerceAtMost(1.65f)
                else -> currentRate
            }
            tts?.setSpeechRate(desiredRate)
            tts?.speak(
                textToSpeak,
                TextToSpeech.QUEUE_FLUSH,
                null,
                "cue_${activeCue.index}",
            )
        }
    }

    fun onSeek() {
        lastSpokenCueIndex = -1
        tts?.stop()
        onDuckingChanged(false)
    }

    fun pauseAll() {
        tts?.stop()
        votMediaPlayer?.let {
            if (it.isPlaying) it.pause()
        }
        onDuckingChanged(false)
    }

    fun resetForNewVideo() {
        lastSpokenCueIndex = -1
        tts?.stop()
        releaseVotPlayer()
        onDuckingChanged(false)
    }

    private fun releaseVotPlayer() {
        votPrepared = false
        votAudioUrl = null
        try {
            votMediaPlayer?.stop()
        } catch (_: Exception) {
        }
        try {
            votMediaPlayer?.release()
        } catch (_: Exception) {
        }
        votMediaPlayer = null
    }

    fun release() {
        releaseVotPlayer()
        tts?.stop()
        tts?.shutdown()
        tts = null
        ttsReady = false
    }
}
