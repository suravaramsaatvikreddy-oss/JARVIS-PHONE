package com.jarvis.assistant.tts

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.jarvis.assistant.ai.prefs
import java.util.Locale

/** Speech in and out. Call from the main thread. */
class Voice(private val context: Context) {
    private val main = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var ready = false
    private var done: (() -> Unit)? = null
    private val tts: TextToSpeech = TextToSpeech(context) { ready = it == TextToSpeech.SUCCESS }

    init {
        tts.setAudioAttributes(AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANT)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {}
            override fun onDone(id: String?) = complete()
            @Deprecated("Deprecated in Java")
            override fun onError(id: String?) = complete()
        })
    }

    private fun complete() {
        main.post { done?.invoke(); done = null }
    }

    fun speak(text: String, onDone: () -> Unit) {
        done = onDone
        val telugu = text.any { it in '\u0C00'..'\u0C7F' }
        if (ready) {
            tts.language = Locale("" + if (telugu) "te" else "en", "IN")
            tts.setSpeechRate(0.96f)
            tts.setPitch(0.92f)
        }
        if (!ready || tts.speak(text.take(1000), TextToSpeech.QUEUE_FLUSH, null, "jarvis") == TextToSpeech.ERROR)
            complete()
    }

    fun listen(onText: (String?) -> Unit) {
        cancel()
        if (!SpeechRecognizer.isRecognitionAvailable(context)) return onText(null)
        val r = SpeechRecognizer.createSpeechRecognizer(context)
        recognizer = r
        r.setRecognitionListener(object : RecognitionListener {
            override fun onResults(results: Bundle?) =
                onText(results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull())
            override fun onError(error: Int) = onText(null)
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        r.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, prefs(context).getString("lang", "en-IN")))
    }

    fun cancel() {
        recognizer?.destroy()
        recognizer = null
        done = null
        tts.stop()
    }

    fun shutdown() {
        cancel()
        tts.shutdown()
    }
}
