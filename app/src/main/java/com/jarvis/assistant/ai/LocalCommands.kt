package com.jarvis.assistant.ai

import android.accessibilityservice.AccessibilityService
import com.jarvis.assistant.accessibility.JarvisAccessibilityService
import com.jarvis.assistant.notifications.JarvisNotificationListener
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.os.BatteryManager
import android.provider.AlarmClock
import android.provider.Settings
import android.view.KeyEvent
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Offline fast path. Returns null when the AI should answer. */
class LocalCommands(private val context: Context) {
    fun run(input: String): String? = try {
        val t = input.lowercase().trim().trimEnd('.', '?', '!')
        phone(t) ?: handle(t)
    } catch (e: Exception) {
        "Adi cheyyaleka poya anna."
    }

    private var pending: String? = null
    private var askedAt = 0L

    private fun phone(t: String): String? {
        val target = pending
        pending = null
        if (target != null && System.currentTimeMillis() - askedAt < 30000 &&
            t in setOf("yes", "sare", "confirm", "సరే")) {
            val ok = JarvisAccessibilityService.instance?.click(target) == true
            return if (ok) "Sare, tap chesa." else "Adi screen meeda dorakaledu."
        }
        if ("read notifications" in t || "read messages" in t)
            return JarvisNotificationListener.latest().ifBlank { "Kotha notifications emi levu." }
        val tap = Regex("^(?:click|tap) (?:on )?(.+)").find(t)?.groupValues?.get(1)
        val actions = mapOf(
            "go back" to AccessibilityService.GLOBAL_ACTION_BACK,
            "go home" to AccessibilityService.GLOBAL_ACTION_HOME,
            "recent apps" to AccessibilityService.GLOBAL_ACTION_RECENTS,
            "open notifications" to AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS,
            "lock screen" to 8)
        if (tap == null && t !in actions && t !in setOf("scroll up", "scroll down", "read screen")) return null
        val service = JarvisAccessibilityService.instance ?: return "Accessibility on cheyyi anna."
        if (tap != null) {
            pending = tap
            askedAt = System.currentTimeMillis()
            return "$tap tap cheyyala? Malli Jarvis ani pilichi, yes leda sare cheppu."
        }
        val ok = when (t) {
            "read screen" -> return service.summary().ifBlank { "Screen lo text emi ledu." }
            "scroll up" -> service.scroll(false)
            "scroll down" -> service.scroll(true)
            else -> service.performGlobalAction(actions.getValue(t))
        }
        return if (ok) "Sare." else "Adi avvaledu anna."
    }

    private fun handle(t: String): String? {
        val audio = context.getSystemService(AudioManager::class.java)
        fun volume(direction: Int): String {
            audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, 0)
            return "Sare."
        }
        fun media(code: Int): String {
            audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
            audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
            return "Sare."
        }
        val timer = Regex("(\\d+) minutes? timer|timer (?:for )?(\\d+) minutes?").find(t)
        return when {
            "flashlight" in t || "torch" in t -> {
                val cam = context.getSystemService(CameraManager::class.java)
                val id = cam.cameraIdList.first {
                    cam.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                }
                cam.setTorchMode(id, !(t.contains("off") || t.contains("aapu")))
                "Sare."
            }
            "volume up" in t -> volume(AudioManager.ADJUST_RAISE)
            "volume down" in t -> volume(AudioManager.ADJUST_LOWER)
            t == "pause" || t == "pause music" -> media(KeyEvent.KEYCODE_MEDIA_PAUSE)
            t == "play" || t == "play music" -> media(KeyEvent.KEYCODE_MEDIA_PLAY)
            t == "next" || t == "next song" -> media(KeyEvent.KEYCODE_MEDIA_NEXT)
            "battery" in t -> "Battery " + context.getSystemService(BatteryManager::class.java)
                .getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) + " percent undi."
            "what time" in t || "time entha" in t ->
                "Time " + SimpleDateFormat("h:mm a", Locale.ENGLISH).format(Date())
            timer != null -> {
                val minutes = timer.groupValues.drop(1).first { it.isNotEmpty() }.toInt()
                open(Intent(AlarmClock.ACTION_SET_TIMER)
                    .putExtra(AlarmClock.EXTRA_LENGTH, minutes * 60)
                    .putExtra(AlarmClock.EXTRA_SKIP_UI, true))
            }
            t.startsWith("open ") -> {
                val wanted = t.removePrefix("open ")
                val pm = context.packageManager
                val apps = pm.queryIntentActivities(
                    Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                    .map { it.loadLabel(pm).toString().lowercase() to it.activityInfo.packageName }
                val app = apps.firstOrNull { it.first == wanted } ?: apps.firstOrNull { wanted in it.first }
                val launch = app?.let { pm.getLaunchIntentForPackage(it.second) }
                if (launch == null) "Aa app dorakaledu." else open(launch)
            }
            else -> null
        }
    }

    private fun open(intent: Intent): String {
        if (!Settings.canDrawOverlays(context)) return "Display over other apps permission ivvu anna."
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return "Sare."
    }
}
