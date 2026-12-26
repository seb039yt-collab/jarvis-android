package com.vortex.jarvis

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log 

class WhatsAppNotificationListener : NotificationListenerService() {

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        super.onNotificationPosted(sbn)

        if (sbn.packageName != "com.whatsapp" &&
            sbn.packageName != "com.whatsapp.w4b") {
            return
        }

        val extras = sbn.notification.extras

        val title = extras.getCharSequence("android.title")?.toString() ?: "WhatsApp"
        val message = extras.getCharSequence("android.text")?.toString() ?: ""

        if (message.isNotBlank()) {
            Log.d("JARVIS_WHATSAPP", "Mensaje de $title: $message")
        }
    }
}

