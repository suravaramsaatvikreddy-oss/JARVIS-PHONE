package com.jarvis.assistant.service

import android.Manifest
import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.*
import android.os.*
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import android.view.KeyEvent
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.jarvis.assistant.ai.Brain
import com.jarvis.assistant.ai.LocalCommands
import com.jarvis.assistant.tts.Voice
import com.jarvis.assistant.audio.BluetoothAudioRouter
import com.jarvis.assistant.wakeword.VadKeywordEngine
import com.jarvis.assistant.wakeword.WakeWordEngine

class JarvisForegroundService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var router: BluetoothAudioRouter
    private lateinit var engine: WakeWordEngine
    private var session: MediaSessionCompat? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var paused = false
    @Volatile private var cycling = false
    private var busy = false
    private lateinit var voice: Voice
    private lateinit var brain: Brain
    private lateinit var commands: LocalCommands
    private val watchdog = Runnable { finishTurn() }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        router = BluetoothAudioRouter(this)
        voice = Voice(this)
        brain = Brain(this)
        commands = LocalCommands(this)
        engine = VadKeywordEngine(this) { if (cycling) 2500.0 else 1200.0 }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            STOP -> { stopSelf(); return START_NOT_STICKY }
            PAUSE -> paused = !paused
            CYCLING -> cycling = !cycling
        }
        try {
            val type = if (Build.VERSION.SDK_INT >= 30) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0
            ServiceCompat.startForeground(this, 1, notification(), type)
        } catch (e: Exception) {
            remind(this)
            stopSelf()
            return START_NOT_STICKY
        }
        if (session == null) setUp()
        if (!busy) {
            if (paused) {
                engine.stop()
                holdCpu(false)
            } else {
                holdCpu(true)
                engine.start(::trigger)
            }
        }
        return START_STICKY
    }

    private fun trigger() {
        if (busy) return
        busy = true
        engine.stop()
        router.engage()
        handler.postDelayed(watchdog, 60000)
        handler.postDelayed({
            voice.listen { heard ->
                if (heard == null) finishTurn() else Thread {
                    val reply = commands.run(heard) ?: brain.ask(heard, cycling)
                    handler.post { if (busy) voice.speak(reply) { finishTurn() } }
                }.start()
            }
        }, 800)
    }

    private fun finishTurn() {
        if (!busy) return
        handler.removeCallbacks(watchdog)
        voice.cancel()
        router.release()
        busy = false
        if (paused) holdCpu(false) else {
            holdCpu(true)
            engine.start(::trigger)
        }
    }

    private fun setUp() {
        session = MediaSessionCompat(this, "Jarvis").apply {
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onMediaButtonEvent(mediaButtonEvent: Intent): Boolean {
                    @Suppress("DEPRECATION")
                    val key = mediaButtonEvent.getParcelableExtra<KeyEvent>(Intent.EXTRA_KEY_EVENT) ?: return false
                    if (key.action == KeyEvent.ACTION_DOWN && key.repeatCount == 0) trigger()
                    return true
                }
            })
            setPlaybackState(PlaybackStateCompat.Builder()
                .setActions(PlaybackStateCompat.ACTION_PLAY_PAUSE or PlaybackStateCompat.ACTION_SKIP_TO_NEXT)
                .setState(PlaybackStateCompat.STATE_PLAYING, 0, 1f).build())
            isActive = true
        }
        // A moment of silent playback helps Android send earbud buttons here.
        val silence = ShortArray(1600)
        val track = AudioTrack.Builder()
            .setAudioFormat(AudioFormat.Builder().setSampleRate(16000)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(silence.size * 2).build()
        track.write(silence, 0, silence.size)
        track.play()
        handler.postDelayed({ track.release() }, 500)
    }

    /** Keeps the CPU awake with the screen off. This costs battery; Pause releases it. */
    private fun holdCpu(on: Boolean) {
        if (on && wakeLock == null) {
            wakeLock = getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "jarvis:listen").apply { acquire() }
        } else if (!on) {
            wakeLock?.release()
            wakeLock = null
        }
    }

    private fun notification(): Notification {
        channel(this)
        fun action(a: String) = PendingIntent.getService(this, a.hashCode(),
            Intent(this, JarvisForegroundService::class.java).setAction(a), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, "jarvis")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle(if (paused) "JARVIS paused" else "JARVIS listening")
            .setContentText(if (cycling) "Cycling mode" else "Normal mode")
            .setOngoing(true)
            .addAction(0, if (paused) "Resume" else "Pause", action(PAUSE))
            .addAction(0, "Cycling Mode", action(CYCLING))
            .addAction(0, "Stop", action(STOP))
            .build()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        busy = false
        voice.shutdown()
        engine.stop()
        router.release()
        session?.release()
        holdCpu(false)
        super.onDestroy()
    }

    companion object {
        private const val PAUSE = "pause"
        private const val CYCLING = "cycling"
        private const val STOP = "stop"

        fun start(context: Context) {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED)
                ContextCompat.startForegroundService(context, Intent(context, JarvisForegroundService::class.java))
        }

        private fun channel(context: Context) {
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel("jarvis", "JARVIS", NotificationManager.IMPORTANCE_LOW))
        }

        /** Android 14+ blocks starting the mic from the background, so ask for a tap. */
        fun remind(context: Context) {
            channel(context)
            val open = PendingIntent.getActivity(context, 0,
                context.packageManager.getLaunchIntentForPackage(context.packageName), PendingIntent.FLAG_IMMUTABLE)
            context.getSystemService(NotificationManager::class.java).notify(2,
                NotificationCompat.Builder(context, "jarvis")
                    .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                    .setContentTitle("Tap to restart JARVIS")
                    .setContentIntent(open).setAutoCancel(true).build())
        }
    }
}
