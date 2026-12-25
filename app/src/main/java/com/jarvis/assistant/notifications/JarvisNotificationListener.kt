package com.jarvis.assistant.notifications

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

class JarvisNotificationListener : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName == packageName || sbn.isOngoing) return
        val extras = sbn.notification.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE) ?: return
        val text = extras.getCharSequence(Notification.EXTRA_TEXT) ?: ""
        synchronized(recent) {
            recent.remove("$title: $text")
            recent.addFirst("$title: $text")
            while (recent.size > 10) recent.removeLast()
        }
    }

    companion object {
        private val recent = ArrayDeque<String>()
        /** Kept in memory only, never sent to an AI provider. */
        fun latest(count: Int = 3): String = synchronized(recent) { recent.take(count).joinToString(". ") }
    }
}
