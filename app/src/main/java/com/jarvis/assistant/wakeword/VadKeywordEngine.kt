package com.jarvis.assistant.wakeword

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import kotlin.math.sqrt

/** Cheap energy gate, then a short SpeechRecognizer check for the word "Jarvis". */
class VadKeywordEngine(private val context: Context, private val threshold: () -> Double) : WakeWordEngine {
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var generation = 0
    private var recognizer: SpeechRecognizer? = null
    private var worker: Thread? = null

    override fun start(onWake: () -> Unit) {
        stop()
        listen(generation, onWake)
    }

    override fun stop() {
        generation++
        main.removeCallbacksAndMessages(null)
        worker?.join(500)
        worker = null
        recognizer?.destroy()
        recognizer = null
    }

    @SuppressLint("MissingPermission")
    private fun listen(id: Int, onWake: () -> Unit) {
        worker = Thread {
            val rate = 16000
            val min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            var record: AudioRecord? = null
            var heard = false
            try {
                record = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, rate,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, 6400))
                record.startRecording()
                val buf = ShortArray(1600)
                var loud = 0
                while (id == generation && !heard) {
                    val n = record.read(buf, 0, buf.size)
                    if (n <= 0) break
                    var sum = 0.0
                    for (i in 0 until n) sum += buf[i].toDouble() * buf[i]
                    loud = if (sqrt(sum / n) > threshold()) loud + 1 else 0
                    heard = loud >= 2
                }
            } catch (e: Exception) {
                android.util.Log.w("JarvisVad", "Mic unavailable", e)
            } finally {
                record?.release()
            }
            main.post {
                if (id != generation) return@post
                if (heard) verify(id, onWake) else main.postDelayed({ listen(id, onWake) }, 2000)
            }
        }.also { it.start() }
    }

    private fun verify(id: Int, onWake: () -> Unit) {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) return
        recognizer?.destroy()
        val r = SpeechRecognizer.createSpeechRecognizer(context)
        recognizer = r
        fun finish(matched: Boolean) {
            if (id != generation) return
            r.destroy()
            recognizer = null
            if (matched) onWake() else main.postDelayed({ listen(id, onWake) }, 500)
        }
        r.setRecognitionListener(object : RecognitionListener {
            override fun onResults(results: Bundle?) {
                val texts = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                finish(texts.any { it.contains("jarvis", true) || it.contains("జార్విస్") })
            }
            override fun onError(error: Int) = finish(false)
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
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN"))
    }
}
