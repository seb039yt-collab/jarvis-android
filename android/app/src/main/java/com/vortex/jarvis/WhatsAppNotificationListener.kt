package com.vortex.jarvis

import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Intent
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

class WhatsAppNotificationListener : NotificationListenerService() {

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        super.onNotificationPosted(sbn)

        if (
            sbn.packageName != "com.whatsapp" &&
            sbn.packageName != "com.whatsapp.w4b"
        ) {
            return
        }

        val notification = sbn.notification
        val extras = notification.extras

        val sender = extras
            .getCharSequence("android.title")
            ?.toString()
            ?: "Alguien"

        val message = extras
            .getCharSequence("android.text")
            ?.toString()
            ?: ""

        if (message.isBlank()) return

        // Buscar la acción de respuesta rápida de WhatsApp.
        val replyAction = notification.actions
            ?.firstOrNull { !it.remoteInputs.isNullOrEmpty() }

        val remoteInput = replyAction
            ?.remoteInputs
            ?.firstOrNull()

        val intent = Intent(
            "com.vortex.jarvis.WHATSAPP_NOTIFICATION"
        ).apply {
            setPackage(packageName)

            putExtra("sender", sender)
            putExtra("message", message)

            if (replyAction != null && remoteInput != null) {
                putExtra(
                    "reply_pending_intent",
                    replyAction.actionIntent
                )

                putExtra(
                    "reply_remote_input",
                    remoteInput
                )
            }
        }

        sendBroadcast(intent)
    }
}
