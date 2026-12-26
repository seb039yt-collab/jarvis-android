package com.vortex.jarvis

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.content.Intent

class WhatsAppNotificationListener : NotificationListenerService() {

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        super.onNotificationPosted(sbn)

        if (
            sbn.packageName != "com.whatsapp" &&
            sbn.packageName != "com.whatsapp.w4b"
        ) {
            return
        }

        val extras = sbn.notification.extras

        val sender = extras
            .getCharSequence("android.title")
            ?.toString()
            ?: "Alguien"

        val message = extras
            .getCharSequence("android.text")
            ?.toString()
            ?: ""

        if (message.isBlank()) return

        val intent = Intent(
            "com.vortex.jarvis.WHATSAPP_NOTIFICATION"
        ).apply {
            setPackage(packageName)
            putExtra("sender", sender)
            putExtra("message", message)
        }

        sendBroadcast(intent)
    }
}
