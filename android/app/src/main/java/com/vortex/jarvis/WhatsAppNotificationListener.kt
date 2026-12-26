
package com.vortex.jarvis

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Intent
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

class WhatsAppNotificationListener : NotificationListenerService() {

    companion object {
        private const val ACTION_WHATSAPP_NOTIFICATION =
            "com.vortex.jarvis.WHATSAPP_NOTIFICATION"

        private const val EXTRA_SENDER = "sender"
        private const val EXTRA_MESSAGE = "message"
        private const val EXTRA_REPLY_PENDING_INTENT =
            "reply_pending_intent"
        private const val EXTRA_REPLY_REMOTE_INPUT =
            "reply_remote_input"
        private const val EXTRA_REPLY_ACTION_TITLE =
            "reply_action_title"
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        super.onNotificationPosted(sbn)

        // Solo procesar WhatsApp normal y WhatsApp Business.
        if (
            sbn.packageName != "com.whatsapp" &&
            sbn.packageName != "com.whatsapp.w4b"
        ) {
            return
        }

        val notification = sbn.notification

        // Ignorar notificaciones que no sean mensajes.
        if (notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) {
            return
        }

        val extras = notification.extras

        val sender = extras
            .getCharSequence(Notification.EXTRA_TITLE)
            ?.toString()
            ?: "Alguien"

        val message = extras
            .getCharSequence(Notification.EXTRA_TEXT)
            ?.toString()
            ?: extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
                ?.toString()
            ?: ""

        if (message.isBlank()) return

        // Obtener todas las acciones de la notificación.
        val actions = notification.actions.orEmpty()

        // Buscar acciones que permitan introducir una respuesta.
        val replyCandidates = actions.mapNotNull { action ->

            val remoteInputs = action.remoteInputs.orEmpty()

            val usableInput = remoteInputs.firstOrNull {
                it.allowFreeFormInput &&
                    it.resultKey.isNotBlank()
            } ?: remoteInputs.firstOrNull {
                it.resultKey.isNotBlank()
            }

            if (usableInput != null) {
                Triple(
                    action,
                    usableInput,
                    action.semanticAction ==
                        Notification.Action.SEMANTIC_ACTION_REPLY
                )
            } else {
                null
            }
        }

        // Priorizar la acción que WhatsApp identifica como responder.
        val selectedReply = replyCandidates.firstOrNull {
            it.third
        } ?: replyCandidates.firstOrNull()

        val replyAction = selectedReply?.first
        val remoteInput = selectedReply?.second

        val replyPendingIntent: PendingIntent? =
            replyAction?.actionIntent

        // Enviar los datos al servicio de JARVIS.
        val intent = Intent(ACTION_WHATSAPP_NOTIFICATION).apply {
            setPackage(packageName)

            putExtra(EXTRA_SENDER, sender)
            putExtra(EXTRA_MESSAGE, message)

            if (
                replyPendingIntent != null &&
                remoteInput != null
            ) {
                putExtra(
                    EXTRA_REPLY_PENDING_INTENT,
                    replyPendingIntent
                )

                putExtra(
                    EXTRA_REPLY_REMOTE_INPUT,
                    remoteInput
                )

                putExtra(
                    EXTRA_REPLY_ACTION_TITLE,
                    replyAction.title?.toString() ?: "Responder"
                )
            }
        }

        sendBroadcast(intent)
    }
}
