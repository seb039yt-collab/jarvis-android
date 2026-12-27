
package com.vortex.jarvis

import android.Manifest
import android.app.PendingIntent
import android.app.RemoteInput
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.ContactsContract
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.Normalizer
import java.util.Locale
import kotlin.concurrent.thread

class JarvisListeningService : Service(), RecognitionListener {

    companion object {
        const val ACTION_TEXT_COMMAND = "com.vortex.jarvis.TEXT_COMMAND"
        const val ACTION_LISTEN_NOW = "com.vortex.jarvis.LISTEN_NOW"
        const val ACTION_STOP = "com.vortex.jarvis.STOP"

        private const val NOTIFICATION_ID = 1
        private const val CHANNEL_ID = "jarvis_listening"
        private const val WHATSAPP_ACTION =
            "com.vortex.jarvis.WHATSAPP_NOTIFICATION"
        private const val STATE_ACTION =
            "com.vortex.jarvis.JARVIS_STATE"
    }

    private enum class WhatsAppReplyState {
        ASK_REPLY, CAPTURE_REPLY, CONFIRM_REPLY
    }

    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null

    private var ttsReady = false
    private var waitingForCommand = false
    private var listeningEnabled = false
    private var processing = false
    private var speaking = false
    private var receiverRegistered = false
    private var serviceReady = false
    private var pendingSpeech: String? = null

    private var whatsappReplyState: WhatsAppReplyState? = null
    private var pendingReplyIntent: PendingIntent? = null
    private var pendingRemoteInput: RemoteInput? = null
    private var whatsappDraft = ""
    private var whatsappSender = ""

    private val handler = Handler(Looper.getMainLooper())

    private val listeningPrefs by lazy {
        getSharedPreferences("jarvis_settings", Context.MODE_PRIVATE)
    }

    private val apiUrl =
        "https://jarvis-api.obsidianboythe.workers.dev/"

    private val listeningRestartRunnable = Runnable {
        if (serviceReady &&
            listeningEnabled &&
            !processing &&
            !speaking
        ) {
            startListening()
        }
    }

    private val whatsappReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val sender =
                intent?.getStringExtra("sender") ?: "Alguien"

            val message =
                intent?.getStringExtra("message").orEmpty()

            if (message.isBlank()) return

            @Suppress("DEPRECATION")
            val replyIntent: PendingIntent? =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent?.getParcelableExtra(
                        "reply_pending_intent",
                        PendingIntent::class.java
                    )
                } else {
                    intent?.getParcelableExtra<PendingIntent>(
                        "reply_pending_intent"
                    )
                }

            @Suppress("DEPRECATION")
            val remoteInput: RemoteInput? =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent?.getParcelableExtra(
                        "reply_remote_input",
                        RemoteInput::class.java
                    )
                } else {
                    intent?.getParcelableExtra<RemoteInput>(
                        "reply_remote_input"
                    )
                }

            recognizer?.cancel()
            waitingForCommand = false

            whatsappSender = sender
            pendingReplyIntent = replyIntent
            pendingRemoteInput = remoteInput
            whatsappDraft = ""

            if (replyIntent != null && remoteInput != null) {
                whatsappReplyState = WhatsAppReplyState.ASK_REPLY

                speak(
                    "Señor, tiene un mensaje de $sender. " +
                    "Dice: $message. ¿Desea responder?"
                )
            } else {
                whatsappReplyState = null

                speak(
                    "Señor, tiene un mensaje de $sender. " +
                    "Dice: $message. " +
                    "No encuentro la opción de respuesta rápida."
                )
            }
        }
    }

    override fun onCreate() {
        super.onCreate()

        if (!hasPermission(Manifest.permission.RECORD_AUDIO)) {
            stopSelf()
            return
        }

        broadcastJarvisState("STARTING")
        createNotificationChannel()

        try {
            startForeground(
                NOTIFICATION_ID,
                createNotification()
            )
            serviceReady = true
        } catch (_: Exception) {
            broadcastJarvisState("ERROR")
            stopSelf()
            return
        }

        try {
            ContextCompat.registerReceiver(
                this,
                whatsappReceiver,
                IntentFilter(WHATSAPP_ACTION),
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            receiverRegistered = true
        } catch (_: Exception) {
            receiverRegistered = false
        }

        // Inicializar voz de JARVIS
        tts = TextToSpeech(this) { status ->

            ttsReady = status == TextToSpeech.SUCCESS

            if (ttsReady) {
                tts?.language = Locale("es", "CO")

                tts?.setOnUtteranceProgressListener(
                    object : UtteranceProgressListener() {

                        override fun onStart(utteranceId: String?) {
                            speaking = true
                        }

                        override fun onDone(utteranceId: String?) {
                            finishSpeaking()
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            finishSpeaking()
                        }

                        override fun onError(
                            utteranceId: String?,
                            errorCode: Int
                        ) {
                            finishSpeaking()
                        }
                    }
                )

                val message = pendingSpeech
                pendingSpeech = null

                if (!message.isNullOrBlank()) {
                    speak(message)
                }
            } else {
                broadcastJarvisState("ERROR")
            }
        }

        // Inicializar reconocimiento de voz
        if (SpeechRecognizer.isRecognitionAvailable(this)) {
            recognizer =
                SpeechRecognizer.createSpeechRecognizer(this).also {
                    it.setRecognitionListener(this)
                }
        } else {
            broadcastJarvisState("ERROR")
        }

        listeningEnabled =
            listeningPrefs.getBoolean("continuous_listening", false)

        if (listeningEnabled && recognizer != null) {
            handler.postDelayed({
                startListening()
            }, 1000)
        }
    }

    private fun hasPermission(permission: String): Boolean {
        return ContextCompat.checkSelfPermission(
            this,
            permission
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun normalize(text: String): String {
        return Normalizer.normalize(
            text.lowercase(Locale.ROOT),
            Normalizer.Form.NFD
        )
            .replace("\\p{Mn}+".toRegex(), "")
            .replace(Regex("[¿?¡!,.;:]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun broadcastJarvisState(state: String) {
        sendBroadcast(
            Intent(STATE_ACTION).apply {
                setPackage(packageName)
                putExtra("state", state)
            }
        )
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "JARVIS - Escucha activa",
                NotificationManager.IMPORTANCE_LOW
            )

            getSystemService(NotificationManager::class.java)
                .createNotificationChannel(channel)
        }
    }

    private fun createNotification(): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("JARVIS está activo")
            .setContentText("Escucha continua de JARVIS")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setOngoing(true)
            .build()
    }

    private fun startListening() {
        if (!serviceReady ||
            !listeningEnabled ||
            processing ||
            speaking ||
            recognizer == null
        ) {
            return
        }

        if (!hasPermission(Manifest.permission.RECORD_AUDIO)) {
            broadcastJarvisState("ERROR")
            return
        }

        try {
            val speechIntent =
                Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {

                    putExtra(
                        RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                        RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                    )

                    putExtra(
                        RecognizerIntent.EXTRA_LANGUAGE,
                        "es-CO"
                    )

                    putExtra(
                        RecognizerIntent.EXTRA_PARTIAL_RESULTS,
                        false
                    )

                    putExtra(
                        RecognizerIntent.EXTRA_MAX_RESULTS,
                        3
                    )
                }

            recognizer?.startListening(speechIntent)

        } catch (_: Exception) {
            restartListening()
        }
    }

    private fun restartListening() {
        if (!serviceReady || !listeningEnabled) return

        handler.removeCallbacks(listeningRestartRunnable)

        handler.postDelayed(
            listeningRestartRunnable,
            1200
        )
    }

    override fun onResults(results: Bundle?) {
        val matches = results?.getStringArrayList(
            SpeechRecognizer.RESULTS_RECOGNITION
        )

        val spokenText = normalize(
            matches?.firstOrNull().orEmpty()
        )

        if (spokenText.isEmpty()) {
            restartListening()
            return
        }

        when (whatsappReplyState) {

            WhatsAppReplyState.ASK_REPLY -> {
                when {
                    spokenText.contains("si") ||
                    spokenText.contains("claro") ||
                    spokenText.contains("responder") -> {

                        whatsappReplyState =
                            WhatsAppReplyState.CAPTURE_REPLY

                        speak(
                            "¿Qué desea responderle a $whatsappSender?"
                        )
                    }

                    spokenText.contains("no") ||
                    spokenText.contains("cancelar") -> {

                        clearWhatsAppReply()
                        speak("De acuerdo, señor.")
                    }

                    else -> {
                        speak("No entendí. ¿Desea responder?")
                    }
                }
                return
            }

            WhatsAppReplyState.CAPTURE_REPLY -> {
                whatsappDraft = spokenText

                whatsappReplyState =
                    WhatsAppReplyState.CONFIRM_REPLY

                speak(
                    "He entendido: $whatsappDraft. ¿La envío?"
                )
                return
            }

            WhatsAppReplyState.CONFIRM_REPLY -> {
                when {
                    spokenText.contains("si") ||
                    spokenText.contains("enviala") ||
                    spokenText.contains("enviar") -> {
                        sendWhatsAppReply()
                    }

                    spokenText.contains("no") ||
                    spokenText.contains("cancelar") -> {
                        clearWhatsAppReply()
                        speak("Respuesta cancelada, señor.")
                    }

                    else -> {
                        speak("No entendí. ¿Desea que la envíe?")
                    }
                }
                return
            }

            null -> {
                // No hay respuesta de WhatsApp pendiente.
            }
        }

        if (!waitingForCommand) {

            if (spokenText == "jarvis" ||
                spokenText.startsWith("jarvis ")
            ) {
                val command = spokenText
                    .replaceFirst(
                        Regex("^jarvis\\s*"),
                        ""
                    )
                    .trim()

                if (command.isNotEmpty()) {
                    processUserCommand(command)
                } else {
                    waitingForCommand = true
                    speak("Te escucho.")
                }

            } else {
                restartListening()
            }

        } else {
            waitingForCommand = false
            processUserCommand(spokenText)
        }
    }

    private fun clearWhatsAppReply() {
        whatsappReplyState = null
        pendingReplyIntent = null
        pendingRemoteInput = null
        whatsappDraft = ""
    }

    private fun sendWhatsAppReply() {
        val replyPendingIntent = pendingReplyIntent
        val remoteInput = pendingRemoteInput
        val message = whatsappDraft.trim()

        if (replyPendingIntent == null || remoteInput == null) {
            clearWhatsAppReply()
            speak("No tengo disponible la acción de respuesta de WhatsApp.")
            return
        }

        if (message.isBlank()) {
            whatsappReplyState =
                WhatsAppReplyState.CAPTURE_REPLY

            speak("La respuesta está vacía. Dígame qué desea enviar.")
            return
        }

        try {
            val fillInIntent = Intent()

            val results = Bundle().apply {
                putCharSequence(
                    remoteInput.resultKey,
                    message
                )
            }

            RemoteInput.addResultsToIntent(
                arrayOf(remoteInput),
                fillInIntent,
                results
            )

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                RemoteInput.setResultsSource(
                    fillInIntent,
                    RemoteInput.SOURCE_FREE_FORM_INPUT
                )
            }

            replyPendingIntent.send(
                this,
                0,
                fillInIntent
            )

            clearWhatsAppReply()

            speak(
                "He enviado la solicitud de respuesta a WhatsApp, señor. " +
                "Compruebe que el mensaje aparezca en la conversación."
            )

        } catch (_: PendingIntent.CanceledException) {
            clearWhatsAppReply()
            speak("WhatsApp canceló la acción de respuesta.")

        } catch (_: Exception) {
            clearWhatsAppReply()
            speak("No pude ejecutar la respuesta de WhatsApp.")
        }
    }

    private fun processUserCommand(message: String) {
        val command = normalize(message)

        if (command.isBlank()) {
            restartListening()
            return
        }

        if (handlePhoneCommand(command)) return

        sendToJarvis(message)
    }

    private fun handlePhoneCommand(command: String): Boolean {

        // Linterna
        if (command.contains("linterna") ||
            command.contains("flash")
        ) {
            when {
                command.contains("enciende") ||
                command.contains("prende") ||
                command.contains("activa") -> {
                    setFlashlight(true)
                    return true
                }

                command.contains("apaga") ||
                command.contains("desactiva") -> {
                    setFlashlight(false)
                    return true
                }
            }
        }

        // Volumen
        if (command.contains("volumen") ||
            command.contains("sonido")
        ) {
            val audio =
                getSystemService(Context.AUDIO_SERVICE) as AudioManager

            when {
                command.contains("sube") ||
                command.contains("aumenta") ||
                command.contains("mas volumen") -> {

                    audio.adjustStreamVolume(
                        AudioManager.STREAM_MUSIC,
                        AudioManager.ADJUST_RAISE,
                        AudioManager.FLAG_SHOW_UI
                    )

                    speak("Subiendo el volumen.")
                    return true
                }

                command.contains("baja") ||
                command.contains("disminuye") ||
                command.contains("menos volumen") -> {

                    audio.adjustStreamVolume(
                        AudioManager.STREAM_MUSIC,
                        AudioManager.ADJUST_LOWER,
                        AudioManager.FLAG_SHOW_UI
                    )

                    speak("Bajando el volumen.")
                    return true
                }

                command.contains("silencia") ||
                command.contains("silencio") ||
                command.contains("quita el sonido") -> {

                    audio.setStreamVolume(
                        AudioManager.STREAM_MUSIC,
                        0,
                        AudioManager.FLAG_SHOW_UI
                    )

                    speak("Sonido silenciado.")
                    return true
                }

                command.contains("activa el sonido") ||
                command.contains("quita el silencio") -> {

                    audio.adjustStreamVolume(
                        AudioManager.STREAM_MUSIC,
                        AudioManager.ADJUST_UNMUTE,
                        AudioManager.FLAG_SHOW_UI
                    )

                    speak("Sonido activado.")
                    return true
                }
            }
        }

        // Alarmas
        if (command.contains("alarma") ||
            command.contains("despertador")
        ) {
            val timeRegex =
                "(?:a las|para las|las)\\s*(\\d{1,2})(?::(\\d{2}))?\\s*(am|pm)?".toRegex()

            val match = timeRegex.find(command)

            if (match == null) {
                speak(
                    "Dígame la hora. Por ejemplo, pon una alarma a las siete treinta."
                )
                return true
            }

            var hour =
                match.groupValues[1].toIntOrNull() ?: -1

            val minute =
                match.groupValues[2].toIntOrNull() ?: 0

            val meridiem =
                match.groupValues[3]

            if (hour !in 0..23 || minute !in 0..59) {
                speak("Esa hora no es válida.")
                return true
            }

            if (meridiem == "pm" && hour in 1..11) {
                hour += 12
            }

            if (meridiem == "am" && hour == 12) {
                hour = 0
            }

            try {
                startActivity(
                    Intent("android.intent.action.SET_ALARM").apply {
                        putExtra(
                            "android.intent.extra.alarm.HOUR",
                            hour
                        )

                        putExtra(
                            "android.intent.extra.alarm.MINUTES",
                            minute
                        )

                        putExtra(
                            "android.intent.extra.alarm.MESSAGE",
                            "Alarma de JARVIS"
                        )

                        putExtra(
                            "android.intent.extra.alarm.SKIP_UI",
                            false
                        )

                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                )

                speak("Abriendo el reloj para configurar la alarma.")

            } catch (_: Exception) {
                speak("No pude abrir la aplicación de reloj.")
            }

            return true
        }

        // Ajustes
        if (command.contains("abre ajustes") ||
            command.contains("abre configuracion") ||
            command.contains("abre configuraciones") ||
            command.contains("abre los ajustes") ||
            command.contains("abrir ajustes")
        ) {
            try {
                startActivity(
                    Intent(Settings.ACTION_SETTINGS).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                )

                speak("Abriendo los ajustes.")

            } catch (_: Exception) {
                speak("No pude abrir los ajustes.")
            }

            return true
        }

        // Aplicaciones
        val launchWords = listOf(
            "abre",
            "abrir",
            "abreme",
            "inicia",
            "iniciar",
            "ejecuta",
            "ejecutar",
            "lanza",
            "abrir la aplicacion",
            "abre la aplicacion",
            "quiero abrir",
            "pon",
            "reproduce",
            "entra a",
            "entra en",
            "ve a"
        )

        fun isLaunchRequest(aliases: List<String>): Boolean {
            val appMentioned =
                aliases.any { command.contains(it) }

            if (!appMentioned) return false

            return launchWords.any { command.contains(it) } ||
                aliases.any { command == it }
        }

        if (isLaunchRequest(
                listOf("spotify", "spoty", "espotify")
            )
        ) {
            openApp("Spotify", "com.spotify.music")
            return true
        }

        if (isLaunchRequest(
                listOf("youtube", "you tube", "yutub", "yu tu")
            )
        ) {
            openApp("YouTube", "com.google.android.youtube")
            return true
        }

        if (isLaunchRequest(
                listOf(
                    "whatsapp",
                    "what sapp",
                    "what's app",
                    "wasap",
                    "guasap",
                    "guasapp",
                    "watsap",
                    "watsapp"
                )
            )
        ) {
            openApp("WhatsApp", "com.whatsapp")
            return true
        }

        // Cámara
        if (command.contains("camara") &&
            (
                command.contains("abre") ||
                command.contains("abrir") ||
                command.contains("inicia") ||
                command.contains("abreme")
            )
        ) {
            try {
                startActivity(
                    Intent(
                        android.provider.MediaStore.ACTION_IMAGE_CAPTURE
                    ).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                )

                speak("Abriendo la cámara.")

            } catch (_: Exception) {
                speak("No pude abrir la cámara.")
            }

            return true
        }

        // Llamadas y contactos
        val callRegex = Regex(
            "^(?:por favor\\s+)?(?:" +
                "quiero llamar a\\s+|" +
                "puedes llamar a\\s+|" +
                "haz una llamada a\\s+|" +
                "hazme una llamada a\\s+|" +
                "llama(?:me)?\\s+(?:a\\s+)?|" +
                "llamar\\s+(?:a\\s+)?|" +
                "marca\\s+(?:a\\s+)?" +
                ")(.+)$"
        )

        val callMatch = callRegex.find(command)

        if (callMatch != null) {
            val contactName =
                callMatch.groupValues[1].trim()

            val viaWhatsApp =
                contactName.contains("por whatsapp") ||
                contactName.contains("en whatsapp") ||
                contactName.contains("via whatsapp") ||
                contactName.contains("por wasap")

            val cleanName = contactName
                .replace("por whatsapp", "")
                .replace("en whatsapp", "")
                .replace("via whatsapp", "")
                .replace("por wasap", "")
                .trim()

            if (viaWhatsApp) {
                openWhatsAppContact(cleanName)
            } else {
                callContact(cleanName)
            }

            return true
        }

        return false
    }

    private fun setFlashlight(enabled: Boolean) {
        try {
            val cameraManager =
                getSystemService(Context.CAMERA_SERVICE) as CameraManager

            val cameraId =
                cameraManager.cameraIdList.firstOrNull { id ->

                    cameraManager.getCameraCharacteristics(id)
                        .get(
                            CameraCharacteristics.FLASH_INFO_AVAILABLE
                        ) == true
                }

            if (cameraId == null) {
                speak("Este dispositivo no tiene una linterna disponible.")
                return
            }

            cameraManager.setTorchMode(cameraId, enabled)

            speak(
                if (enabled) {
                    "Linterna encendida."
                } else {
                    "Linterna apagada."
                }
            )

        } catch (_: SecurityException) {
            speak("No tengo permiso para controlar la linterna.")

        } catch (_: Exception) {
            speak("No pude controlar la linterna.")
        }
    }

    private fun callContact(name: String) {
        if (!hasPermission(Manifest.permission.READ_CONTACTS)) {
            speak("Necesito permiso para consultar tus contactos.")
            return
        }

        val phone = findContact(name)

        if (phone.isNullOrBlank()) {
            speak("No encontré a $name en tus contactos.")
            return
        }

        if (!hasPermission(Manifest.permission.CALL_PHONE)) {
            speak("Necesito permiso para realizar llamadas.")
            return
        }

        try {
            val callIntent = Intent(Intent.ACTION_CALL).apply {
                data = Uri.parse("tel:${Uri.encode(phone)}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }

            startActivity(callIntent)

        } catch (_: SecurityException) {
            speak("No tengo autorización para realizar la llamada.")

        } catch (_: Exception) {
            speak("No pude iniciar la llamada.")
        }
    }

    private fun findContact(name: String): String? {
        if (!hasPermission(Manifest.permission.READ_CONTACTS)) {
            return null
        }

        return try {
            val projection = arrayOf(
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER
            )

            contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                projection,
                null,
                null,
                null
            )?.use { cursor ->

                val nameIndex = cursor.getColumnIndex(
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME
                )

                val numberIndex = cursor.getColumnIndex(
                    ContactsContract.CommonDataKinds.Phone.NUMBER
                )

                while (cursor.moveToNext()) {
                    val contactName =
                        cursor.getString(nameIndex)

                    val number =
                        cursor.getString(numberIndex)

                    if (
                        normalize(contactName).contains(
                            normalize(name)
                        )
                    ) {
                        return number
                    }
                }
            }

            null

        } catch (_: Exception) {
            null
        }
    }

    private fun openWhatsAppContact(name: String) {
        if (!hasPermission(Manifest.permission.READ_CONTACTS)) {
            speak("Necesito permiso para consultar tus contactos.")
            return
        }

        val phone = findContact(name)

        if (phone.isNullOrBlank()) {
            speak("No encontré a $name en tus contactos.")
            return
        }

        try {
            val digits =
                phone.replace(Regex("[^0-9+]"), "")

            val intent = Intent(
                Intent.ACTION_VIEW,
                Uri.parse(
                    "https://wa.me/${digits.replace("+", "")}"
                )
            ).apply {
                setPackage("com.whatsapp")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }

            startActivity(intent)

            speak(
                "Abriendo el chat de $name. " +
                "Para llamar, pulsa el botón de llamada."
            )

        } catch (_: Exception) {
            speak("No pude abrir el chat de WhatsApp.")
        }
    }

    private fun openApp(
        appName: String,
        packageNameToOpen: String
    ) {
        try {
            val launchIntent =
                packageManager.getLaunchIntentForPackage(
                    packageNameToOpen
                )

            if (launchIntent != null) {
                launchIntent.addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK
                )

                startActivity(launchIntent)
                speak("Abriendo $appName.")

            } else {
                speak("$appName no está instalada en este dispositivo.")
            }

        } catch (_: Exception) {
            speak("No pude abrir $appName.")
        }
    }

    // CONEXIÓN CON EL SERVIDOR DE JARVIS
    private fun sendToJarvis(message: String) {
        if (processing) return

        processing = true
        broadcastJarvisState("PROCESSING")

        thread {
            var answer = ""
            var connection: HttpURLConnection? = null

            try {
                connection =
                    (URL(apiUrl).openConnection() as HttpURLConnection).apply {
                        requestMethod = "POST"
                        connectTimeout = 15000
                        readTimeout = 30000
                        doOutput = true
                        setRequestProperty(
                            "Content-Type",
                            "application/json; charset=UTF-8"
                        )
                        setRequestProperty(
                            "Accept",
                            "application/json"
                        )
                    }

                val body = JSONObject().apply {
                    put("message", message)
                    put("text", message)
                }.toString()

                connection.outputStream.use { output ->
                    output.write(
                        body.toByteArray(Charsets.UTF_8)
                    )
                }

                val responseCode = connection.responseCode

                val responseStream =
                    if (responseCode in 200..299) {
                        connection.inputStream
                    } else {
                        connection.errorStream
                    }

                val responseText =
                    responseStream
                        ?.bufferedReader()
                        ?.use { it.readText() }
                        .orEmpty()

                if (responseCode in 200..299 &&
                    responseText.isNotBlank()
                ) {
                    val json = JSONObject(responseText)

                    answer = json.optString("reply")
                        .ifBlank {
                            json.optString("response")
                        }
                        .ifBlank {
                            json.optString("message")
                        }
                        .ifBlank {
                            json.optString("text")
                        }

                } else {
                    answer =
                        "El servidor respondió con un error: $responseCode."
                }

            } catch (_: Exception) {
                answer =
                    "No pude conectarme al servidor en este momento."

            } finally {
                connection?.disconnect()
            }

            handler.post {
                processing = false

                if (answer.isBlank()) {
                    answer = "No recibí una respuesta válida del servidor."
                }

                speak(answer)
            }
        }
    }

    // VOZ DE JARVIS
    private fun speak(message: String) {
        if (message.isBlank()) return

        if (!ttsReady || tts == null) {
            pendingSpeech = message
            return
        }

        try {
            speaking = true
            waitingForCommand = false

            handler.removeCallbacks(
                listeningRestartRunnable
            )

            recognizer?.cancel()

            broadcastJarvisState("SPEAKING")

            val utteranceId =
                "jarvis_${System.currentTimeMillis()}"

            tts?.speak(
                message,
                TextToSpeech.QUEUE_FLUSH,
                null,
                utteranceId
            )

        } catch (_: Exception) {
            speaking = false
            restartListening()
        }
    }

    private fun finishSpeaking() {
        handler.post {
            speaking = false

            if (whatsappReplyState != null) {
                broadcastJarvisState("LISTENING")
                restartListening()

            } else if (listeningEnabled) {
                broadcastJarvisState("LISTENING")
                restartListening()

            } else {
                broadcastJarvisState("IDLE")
            }
        }
    }

    // EVENTOS DEL RECONOCIMIENTO DE VOZ
    override fun onReadyForSpeech(params: Bundle?) {
        broadcastJarvisState("LISTENING")
    }

    override fun onBeginningOfSpeech() {
        broadcastJarvisState("HEARING")
    }

    override fun onRmsChanged(rmsdB: Float) {}

    override fun onBufferReceived(buffer: ByteArray?) {}

    override fun onEndOfSpeech() {
        broadcastJarvisState("PROCESSING")
    }

    override fun onError(error: Int) {
        if (
            error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS
        ) {
            listeningEnabled = false

            listeningPrefs.edit()
                .putBoolean("continuous_listening", false)
                .apply()

            broadcastJarvisState("ERROR")
            return
        }

        if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) {
            try {
                recognizer?.cancel()
            } catch (_: Exception) {
            }
        }

        restartListening()
    }

    override fun onPartialResults(partialResults: Bundle?) {}

    override fun onEvent(
        eventType: Int,
        params: Bundle?
    ) {}

    // ACCIONES RECIBIDAS DESDE MAINACTIVITY
    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int
    ): Int {

        when (intent?.action) {

            ACTION_TEXT_COMMAND -> {
                val command =
                    intent.getStringExtra("message").orEmpty()

                if (command.isNotBlank()) {
                    processUserCommand(command)
                }
            }

            ACTION_LISTEN_NOW -> {
                listeningEnabled = true
                waitingForCommand = true

                listeningPrefs.edit()
                    .putBoolean("continuous_listening", true)
                    .apply()

                if (serviceReady) {
                    startListening()
                }
            }

            ACTION_STOP -> {
                listeningEnabled = false
                waitingForCommand = false

                listeningPrefs.edit()
                    .putBoolean("continuous_listening", false)
                    .apply()

                try {
                    recognizer?.cancel()
                } catch (_: Exception) {
                }

                handler.removeCallbacksAndMessages(null)

                broadcastJarvisState("IDLE")

                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }

            else -> {
                if (
                    listeningPrefs.getBoolean(
                        "continuous_listening",
                        false
                    )
                ) {
                    listeningEnabled = true
                    startListening()
                }
            }
        }

        return START_STICKY
    }

    override fun onDestroy() {
        serviceReady = false
        listeningEnabled = false

        handler.removeCallbacksAndMessages(null)

        try {
            recognizer?.cancel()
            recognizer?.destroy()
            recognizer = null
        } catch (_: Exception) {
        }

        try {
            tts?.stop()
            tts?.shutdown()
            tts = null
        } catch (_: Exception) {
        }

        if (receiverRegistered) {
            try {
                unregisterReceiver(whatsappReceiver)
            } catch (_: Exception) {
            }

            receiverRegistered = false
        }

        broadcastJarvisState("IDLE")

        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
