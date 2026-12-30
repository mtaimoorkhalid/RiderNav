package com.example.ridernav.navigation

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

class VoiceGuide(context: Context, private val onStatus: (String) -> Unit) {
    private val handler = Handler(Looper.getMainLooper())
    private val audio = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        .setAudioAttributes(attributes)
        .setOnAudioFocusChangeListener { change ->
            if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
                tts?.stop()
            }
        }.build()
    private var tts: TextToSpeech? = null
    private var ready = false
    private var closed = false
    private var pending: String? = null
    @Volatile private var latestUtterance = ""
    private var sequence = 0L

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            handler.post {
                if (!closed) {
                    val engine = tts
                    if (status == TextToSpeech.SUCCESS && engine != null) {
                        val language = engine.setLanguage(Locale.UK)
                        ready = language >= TextToSpeech.LANG_AVAILABLE
                        engine.setAudioAttributes(attributes)
                        engine.setSpeechRate(1.0f)
                        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                            override fun onStart(utteranceId: String?) {}
                            override fun onDone(utteranceId: String?) {
                                if (utteranceId == latestUtterance) audio.abandonAudioFocusRequest(focus)
                            }
                            @Deprecated("Required by TextToSpeech")
                            override fun onError(utteranceId: String?) {
                                if (utteranceId == latestUtterance) audio.abandonAudioFocusRequest(focus)
                                handler.post { if (!closed) onStatus("Voice playback failed; check your phone's speech settings.") }
                            }
                        })
                        onStatus(if (ready) "Voice ready" else "English voice unavailable. Install an English text-to-speech voice on your phone.")
                        val queued = pending
                        pending = null
                        if (ready && queued != null) speak(queued)
                    } else {
                        onStatus("Text-to-speech unavailable on this phone.")
                    }
                }
            }
        }
    }

    fun speak(text: String) {
        if (closed || text.isBlank()) return
        if (!ready) {
            pending = text
            return
        }
        if (audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            onStatus("Audio is busy; guidance remains on screen.")
            return
        }
        latestUtterance = "ridernav-${++sequence}"
        val result = tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, latestUtterance)
        if (result == TextToSpeech.ERROR) {
            audio.abandonAudioFocusRequest(focus)
            onStatus("Voice playback failed.")
        } else onStatus("Voice ready")
    }

    fun stop() {
        pending = null
        latestUtterance = ""
        tts?.stop()
        audio.abandonAudioFocusRequest(focus)
    }

    fun close() {
        closed = true
        stop()
        tts?.shutdown()
        tts = null
    }
}
