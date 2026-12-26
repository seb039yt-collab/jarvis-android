
package com.vortex.jarvis

import android.Manifest
import android.app.PendingIntent
import android.app.RemoteInput
import android.os.Bundle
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

    private enum class WhatsAppReplyState {
        ASK_REPLY,
        CAPTURE_REPLY,
        CONFIRM_REPLY
    }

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
        if (
            serviceReady &&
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
                intent?.getStringExtra("message") ?: ""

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
                    "Dice: $message. No encuentro la opción de respuesta rápida."
                )
            }
        }
    }

    override fun onCreate() {
        super.onCreate()

        if (
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.RECORD_AUDIO
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            stopSelf()
            return
        }

        broadcastJarvisState("STARTING")
        createNotificationChannel()

        try {
            startForeground(1, createNotification())
            serviceReady = true
        } catch (e: Exception) {
            broadcastJarvisState("ERROR")
            stopSelf()
            return
        }

        val filter = IntentFilter(
            "com.vortex.jarvis.WHATSAPP_NOTIFICATION"
        )

        ContextCompat.registerReceiver(
            this,
            whatsappReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )

        receiverRegistered = true

        tts = TextToSpeech(this) { status ->
            ttsReady = status == TextToSpeech.SUCCESS

            if (ttsReady) {
                tts?.language = Locale("es", "CO")

                val waitingMessage = pendingSpeech
                pendingSpeech = null

                if (!waitingMessage.isNullOrBlank()) {
                    speak(waitingMessage)
                }
            }
        }

        if (SpeechRecognizer.isRecognitionAvailable(this)) {
            recognizer =
                SpeechRecognizer.createSpeechRecognizer(this)

            recognizer?.setRecognitionListener(this)
        } else {
            broadcastJarvisState("ERROR")
        }

        listeningEnabled = listeningPrefs.getBoolean(
            "continuous_listening",
            false
        )

        if (listeningEnabled && recognizer != null) {
            handler.postDelayed({
                startListening()
            }, 1000)
        }
    }

    // =====================================================
    // NORMALIZACIÓN DEL TEXTO
    // =====================================================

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
        val intent = Intent(
            "com.vortex.jarvis.JARVIS_STATE"
        ).apply {
            setPackage(packageName)
            putExtra("state", state)
        }

        sendBroadcast(intent)
    }

    // =====================================================
    // NOTIFICACIÓN
    // =====================================================

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                "jarvis_listening",
                "JARVIS - Escucha activa",
                NotificationManager.IMPORTANCE_LOW
            )

            getSystemService(NotificationManager::class.java)
                .createNotificationChannel(channel)
        }
    }

    private fun createNotification(): Notification {
        return NotificationCompat.Builder(
            this,
            "jarvis_listening"
        )
            .setContentTitle("JARVIS está activo")
            .setContentText("Escucha continua de JARVIS")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setOngoing(true)
            .build()
    }

    // =====================================================
    // ESCUCHA CONTINUA
    // =====================================================

    private fun startListening() {
        if (!serviceReady || !listeningEnabled) return
        if (processing || speaking || recognizer == null) return

        if (
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.RECORD_AUDIO
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            broadcastJarvisState("ERROR")
            return
        }

        try {
            val speechIntent = Intent(
                RecognizerIntent.ACTION_RECOGNIZE_SPEECH
            ).apply {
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

        } catch (e: Exception) {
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

    // =====================================================
    // RESULTADOS DEL RECONOCIMIENTO
    // =====================================================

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

        // RESPUESTAS DE WHATSAPP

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

                        whatsappReplyState = null
                        pendingReplyIntent = null
                        pendingRemoteInput = null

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

                        whatsappReplyState = null
                        pendingReplyIntent = null
                        pendingRemoteInput = null
                        whatsappDraft = ""

                        speak("Respuesta cancelada, señor.")
                    }

                    else -> {
                        speak("No entendí. ¿Desea que la envíe?")
                    }
                }

                return
            }

            null -> {
                // Continúa con los comandos habituales.
            }
        }

        // DETECTAR LA PALABRA DE ACTIVACIÓN

        if (!waitingForCommand) {

            if (
                spokenText == "jarvis" ||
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

    // =====================================================
    // ENVÍO DE RESPUESTAS DE WHATSAPP
    // =====================================================

    private fun sendWhatsAppReply() {

        val pendingIntent = pendingReplyIntent
        val remoteInput = pendingRemoteInput
        val message = whatsappDraft.trim()

        if (pendingIntent == null || remoteInput == null) {
            whatsappReplyState = null

            speak(
                "No tengo disponible la acción de respuesta de WhatsApp."
            )

            return
        }

        if (message.isBlank()) {
            speak(
                "La respuesta está vacía. Dígame qué desea enviar."
            )

            whatsappReplyState =
                WhatsAppReplyState.CAPTURE_REPLY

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

            pendingIntent.send(
                this,
                0,
                fillInIntent
            )

            whatsappReplyState = null
            pendingReplyIntent = null
            pendingRemoteInput = null
            whatsappDraft = ""

            speak(
                "He enviado la solicitud de respuesta a WhatsApp, señor. " +
                "Compruebe que el mensaje aparezca en la conversación."
            )

        } catch (e: PendingIntent.CanceledException) {
            whatsappReplyState = null
            pendingReplyIntent = null
            pendingRemoteInput = null

            speak("WhatsApp canceló la acción de respuesta.")

        } catch (e: Exception) {
            whatsappReplyState = null
            pendingReplyIntent = null
            pendingRemoteInput = null

            speak("No pude ejecutar la respuesta de WhatsApp.")
        }
    }

    // =====================================================
    // PROCESAMIENTO DE COMANDOS
    // =====================================================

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

        // LINTERNA

        if (
            command.contains("linterna") ||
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

        // VOLUMEN

        if (
            command.contains("volumen") ||
            command.contains("sonido")
        ) {
            val audio = getSystemService(
                Context.AUDIO_SERVICE
            ) as AudioManager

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

        // ALARMAS

        if (
            command.contains("alarma") ||
            command.contains("despertador")
        ) {
            val regex =
                "(?:a las|para las|las)\\s*(\\d{1,2})(?::(\\d{2}))?\\s*(am|pm)?"
                    .toRegex()

            val match = regex.find(command)

            if (match == null) {
                speak(
                    "Dígame la hora. Por ejemplo, " +
                    "pon una alarma a las siete treinta."
                )

                return true
            }

            var hour =
                match.groupValues[1].toIntOrNull() ?: -1

            val minute =
                match.groupValues[2].toIntOrNull() ?: 0

            val meridiem = match.groupValues[3]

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
                val alarmIntent = Intent(
                    "android.intent.action.SET_ALARM"
                ).apply {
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

                startActivity(alarmIntent)

                speak(
                    "Abriendo el reloj para configurar la alarma."
                )

            } catch (e: Exception) {
                speak("No pude abrir la aplicación de reloj.")
            }

            return true
        }

        // AJUSTES

        if (
            command.contains("abre ajustes") ||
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

            } catch (e: Exception) {
                speak("No pude abrir los ajustes.")
            }

            return true
        }

        // APLICACIONES: RECONOCIMIENTO AMPLIADO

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

        fun isLaunchRequest(
            aliases: List<String>
        ): Boolean {
            val appMentioned = aliases.any { alias ->
                command.contains(alias)
            }

            if (!appMentioned) return false

            val hasLaunchWord = launchWords.any { word ->
                command.contains(word)
            }

            val onlyAppName = aliases.any { alias ->
                command == alias
            }

            return hasLaunchWord || onlyAppName
        }

        // SPOTIFY

        if (
            isLaunchRequest(
                listOf("spotify", "spoty", "espotify")
            )
        ) {
            openApp("Spotify", "com.spotify.music")
            return true
        }

        // YOUTUBE

        if (
            isLaunchRequest(
                listOf("youtube", "you tube", "yutub", "yu tu")
            )
        ) {
            openApp("YouTube", "com.google.android.youtube")
            return true
        }

        // WHATSAPP

        if (
            isLaunchRequest(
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

        // CÁMARA

        if (
            command.contains("camara") &&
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

            } catch (e: Exception) {
                speak("No pude abrir la cámara.")
            }

            return true
        }

        // LLAMADAS Y CONTACTOS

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
            var contactName =
                callMatch.groupValues[1].trim()

            val viaWhatsApp =
                contactName.contains("por whatsapp") ||
                contactName.contains("en whatsapp") ||
                contactName.contains("via whatsapp") ||
                contactName.contains("por wasap")

            contactName = contactName
                .replace("por whatsapp", "")
                .replace("en whatsapp", "")
                .replace("via whatsapp", "")
                .replace("por wasap", "")
                .trim()

            if (contactName.isBlank()) {
                speak("¿A quién desea llamar?")
                return true
            }

            callContact(
                contactName,
                viaWhatsApp
            )

            return true
        }

        return false
    }

    // =====================================================
    // LINTERNA
    // =====================================================

    private fun setFlashlight(enabled: Boolean) {

        if (
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.CAMERA
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            speak(
                "Necesito permiso de cámara para controlar la linterna."
            )

            return
        }

        try {
            val cameraManager =
                getSystemService(Context.CAMERA_SERVICE)
                    as CameraManager

            val cameraId =
                cameraManager.cameraIdList.firstOrNull { id ->
                    cameraManager.getCameraCharacteristics(id)
                        .get(
                            CameraCharacteristics.FLASH_INFO_AVAILABLE
                        ) == true
                }

            if (cameraId == null) {
                speak(
                    "Este dispositivo no tiene una linterna disponible."
                )

                return
            }

            cameraManager.setTorchMode(
                cameraId,
                enabled
            )

            speak(
                if (enabled) {
                    "Linterna encendida."
                } else {
                    "Linterna apagada."
                }
            )

        } catch (e: SecurityException) {
            speak(
                "No tengo permiso para controlar la linterna."
            )
        } catch (e: Exception) {
            speak(
                "No pude cambiar el estado de la linterna."
            )
        }
    }

    // =====================================================
    // CONTACTOS Y LLAMADAS
    // =====================================================

    private fun callContact(
        name: String,
        viaWhatsApp: Boolean
    ) {

        if (
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.READ_CONTACTS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            speak(
                "Necesito permiso para consultar tus contactos."
            )

            return
        }

        val contact = findContact(name)

        if (contact == null) {
            speak(
                "No encontré a $name en tus contactos."
            )

            return
        }

        val number = contact.second

        if (viaWhatsApp) {
            val digits = number.filter {
                it.isDigit()
            }

            val internationalNumber = when {
                digits.startsWith("57") -> digits
                digits.length == 10 -> "57$digits"
                else -> digits
            }

            try {
                val intent = Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse("https://wa.me/$internationalNumber")
                ).apply {
                    setPackage("com.whatsapp")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }

                startActivity(intent)

                speak(
                    "Abriendo el chat de ${contact.first} en WhatsApp. " +
                    "Para iniciar la llamada, pulsa el botón de llamada."
                )

            } catch (e: Exception) {
                speak(
                    "No pude abrir WhatsApp. Comprueba que esté instalado."
                )
            }

            return
        }

        if (
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.CALL_PHONE
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            speak(
                "Necesito permiso para realizar llamadas telefónicas."
            )

            return
        }

        try {
            val intent = Intent(
                Intent.ACTION_CALL,
                Uri.parse("tel:$number")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }

            startActivity(intent)

            speak("Llamando a ${contact.first}.")

        } catch (e: SecurityException) {
            speak(
                "No tengo permiso para realizar esa llamada."
            )
        } catch (e: Exception) {
            speak("No pude iniciar la llamada.")
        }
    }

    private fun findContact(
        name: String
    ): Pair<String, String>? {

        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER
        )

        return try {
            contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                projection,
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?",
                arrayOf("%$name%"),
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC"
            )?.use { cursor ->

                if (cursor.moveToFirst()) {
                    val nameIndex =
                        cursor.getColumnIndex(
                            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME
                        )

                    val numberIndex =
                        cursor.getColumnIndex(
                            ContactsContract.CommonDataKinds.Phone.NUMBER
                        )

                    if (
                        nameIndex >= 0 &&
                        numberIndex >= 0
                    ) {
                        Pair(
                            cursor.getString(nameIndex),
                            cursor.getString(numberIndex)
                        )
                    } else {
                        null
                    }
                } else {
                    null
                }
            }
        } catch (e: Exception) {
            null
        }
    }

    // =====================================================
    // ABRIR APLICACIONES
    // =====================================================

    private fun openApp(
        label: String,
        packageName: String
    ) {
        try {
            val launchIntent =
                packageManager.getLaunchIntentForPackage(packageName)

            if (launchIntent == null) {
                speak("No encuentro la aplicación $label.")
                return
            }

            launchIntent.addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK
            )

            startActivity(launchIntent)

            speak("Abriendo $label.")

        } catch (e: Exception) {
            speak(
                "Android no me permitió abrir $label directamente. " +
                "Puede que necesite que abras la aplicación desde la notificación."
            )

            showOpenAppNotification(label, packageName)
        }
    }

    private fun showOpenAppNotification(
        label: String,
        packageName: String
    ) {
        try {
            val launchIntent =
                packageManager.getLaunchIntentForPackage(packageName)
                    ?: return

            launchIntent.addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK
            )

            val pendingIntent = PendingIntent.getActivity(
                this,
                packageName.hashCode(),
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or
                    PendingIntent.FLAG_IMMUTABLE
            )

            val notification = NotificationCompat.Builder(
                this,
                "jarvis_listening"
            )
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle("JARVIS")
                .setContentText("Pulsa aquí para abrir $label")
                .setContentIntent(pendingIntent)
                .setAutoCancel(true)
                .build()

            val manager =
                getSystemService(Context.NOTIFICATION_SERVICE)
                    as NotificationManager

            manager.notify(
                packageName.hashCode(),
                notification
            )

        } catch (_: Exception) {
            // Android puede impedir mostrar o abrir la actividad.
        }
    }

    // =====================================================
    // CONEXIÓN CON LA IA
    // =====================================================

    private fun sendToJarvis(message: String) {

        if (processing) return

        processing = true
        broadcastJarvisState("PROCESSING")

        thread {
            var reply =
                "No pude conectarme con mi sistema."

            var connection: HttpURLConnection? = null

            try {
                connection = URL(apiUrl)
                    .openConnection() as HttpURLConnection

                connection.requestMethod = "POST"
                connection.connectTimeout = 15000
                connection.readTimeout = 30000
                connection.doOutput = true

                connection.setRequestProperty(
                    "Content-Type",
                    "application/json"
                )

                val body = JSONObject()
                    .put("message", message)
                    .toString()

                connection.outputStream.use {
                    it.write(
                        body.toByteArray(Charsets.UTF_8)
                    )
                }

                val responseCode =
                    connection.responseCode

                val stream =
                    if (responseCode in 200..299) {
                        connection.inputStream
                    } else {
                        connection.errorStream
                            ?: throw Exception(
                                "Respuesta HTTP $responseCode"
                            )
                    }

                val response =
                    stream.bufferedReader().use {
                        it.readText()
                    }

                if (responseCode in 200..299) {
                    reply = JSONObject(response)
                        .optString("reply", reply)
                }

            } catch (e: Exception) {
                reply = "Tengo problemas de conexión."
            } finally {
                connection?.disconnect()
            }

            handler.post {
                processing = false
                speak(reply)
            }
        }
    }

    // =====================================================
    // RESPUESTA POR VOZ
    // =====================================================

    private fun speak(message: String) {

        if (!ttsReady) {
            pendingSpeech = message
            return
        }

        speaking = true
        broadcastJarvisState("SPEAKING")

        tts?.setOnUtteranceProgressListener(
            object : UtteranceProgressListener() {

                override fun onStart(utteranceId: String?) {}

                override fun onDone(utteranceId: String?) {
                    handler.post {
                        speaking = false

                        if (
                            !processing &&
                            listeningEnabled
                        ) {
                            broadcastJarvisState("LISTENING")
                            restartListening()
                        }
                    }
                }

                override fun onError(utteranceId: String?) {
                    handler.post {
                        speaking = false

                        if (
                            !processing &&
                            listeningEnabled
                        ) {
                            broadcastJarvisState("LISTENING")
                            restartListening()
                        }
                    }
                }
            }
        )

        tts?.speak(
            message,
            TextToSpeech.QUEUE_FLUSH,
            null,
            "jarvis_response"
        )
    }

    // =====================================================
    // RECONOCIMIENTO DE VOZ
    // =====================================================

    override fun onError(error: Int) {
        if (
            !speaking &&
            !processing &&
            listeningEnabled
        ) {
            broadcastJarvisState("LISTENING")
        }

        restartListening()
    }

    override fun onReadyForSpeech(params: Bundle?) {
        if (
            !speaking &&
            !processing &&
            listeningEnabled
        ) {
            broadcastJarvisState("LISTENING")
        }
    }

    override fun onBeginningOfSpeech() {}

    override fun onRmsChanged(rmsdB: Float) {}

    override fun onBufferReceived(buffer: ByteArray?) {}

    override fun onEndOfSpeech() {}

    override fun onPartialResults(partialResults: Bundle?) {}

    override fun onEvent(
        eventType: Int,
        params: Bundle?
    ) {}

    // =====================================================
    // ACCIONES DEL SERVICIO
    // =====================================================

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int
    ): Int {

        if (!serviceReady) {
            stopSelf(startId)
            return START_NOT_STICKY
        }

        when (intent?.action) {

            ACTION_TEXT_COMMAND -> {
                val message =
                    intent.getStringExtra("message")

                if (!message.isNullOrBlank()) {
                    handler.post {
                        recognizer?.cancel()
                        waitingForCommand = false
                        processUserCommand(message)
                    }
                }
            }

            ACTION_LISTEN_NOW -> {
                handler.post {
                    listeningEnabled = true

                    listeningPrefs.edit()
                        .putBoolean(
                            "continuous_listening",
                            true
                        )
                        .apply()

                    waitingForCommand = false
                    recognizer?.cancel()

                    handler.removeCallbacks(
                        listeningRestartRunnable
                    )

                    speak(
                        "JARVIS está escuchando. " +
                        "Diga Jarvis para llamarme."
                    )
                }
            }

            ACTION_STOP -> {
                listeningEnabled = false

                listeningPrefs.edit()
                    .putBoolean(
                        "continuous_listening",
                        false
                    )
                    .apply()

                handler.removeCallbacksAndMessages(null)
                recognizer?.cancel()

                broadcastJarvisState("STOPPED")
                stopSelf(startId)

                return START_NOT_STICKY
            }
        }

        return START_STICKY
    }

    // =====================================================
    // CIERRE DEL SERVICIO
    // =====================================================

    override fun onDestroy() {

        serviceReady = false

        handler.removeCallbacksAndMessages(null)

        if (receiverRegistered) {
            try {
                unregisterReceiver(whatsappReceiver)
            } catch (_: Exception) {
                // El receptor ya no estaba registrado.
            }

            receiverRegistered = false
        }

        recognizer?.destroy()
        recognizer = null

        tts?.shutdown()
        tts = null

        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
package com.vortex.jarvis

import android.Manifest
import android.app.PendingIntent
import android.app.RemoteInput
import android.os.Bundle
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

    private enum class WhatsAppReplyState {
        ASK_REPLY,
        CAPTURE_REPLY,
        CONFIRM_REPLY
    }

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
        if (
            serviceReady &&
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
                intent?.getStringExtra("message") ?: ""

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
                    "Dice: $message. No encuentro la opción de respuesta rápida."
                )
            }
        }
    }

    override fun onCreate() {
        super.onCreate()

        if (
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.RECORD_AUDIO
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            stopSelf()
            return
        }

        broadcastJarvisState("STARTING")
        createNotificationChannel()

        try {
            startForeground(1, createNotification())
            serviceReady = true
        } catch (e: Exception) {
            broadcastJarvisState("ERROR")
            stopSelf()
            return
        }

        val filter = IntentFilter(
            "com.vortex.jarvis.WHATSAPP_NOTIFICATION"
        )

        ContextCompat.registerReceiver(
            this,
            whatsappReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )

        receiverRegistered = true

        tts = TextToSpeech(this) { status ->
            ttsReady = status == TextToSpeech.SUCCESS

            if (ttsReady) {
                tts?.language = Locale("es", "CO")

                val waitingMessage = pendingSpeech
                pendingSpeech = null

                if (!waitingMessage.isNullOrBlank()) {
                    speak(waitingMessage)
                }
            }
        }

        if (SpeechRecognizer.isRecognitionAvailable(this)) {
            recognizer =
                SpeechRecognizer.createSpeechRecognizer(this)

            recognizer?.setRecognitionListener(this)
        } else {
            broadcastJarvisState("ERROR")
        }

        listeningEnabled = listeningPrefs.getBoolean(
            "continuous_listening",
            false
        )

        if (listeningEnabled && recognizer != null) {
            handler.postDelayed({
                startListening()
            }, 1000)
        }
    }

    // =====================================================
    // NORMALIZACIÓN DEL TEXTO
    // =====================================================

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
        val intent = Intent(
            "com.vortex.jarvis.JARVIS_STATE"
        ).apply {
            setPackage(packageName)
            putExtra("state", state)
        }

        sendBroadcast(intent)
    }

    // =====================================================
    // NOTIFICACIÓN
    // =====================================================

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                "jarvis_listening",
                "JARVIS - Escucha activa",
                NotificationManager.IMPORTANCE_LOW
            )

            getSystemService(NotificationManager::class.java)
                .createNotificationChannel(channel)
        }
    }

    private fun createNotification(): Notification {
        return NotificationCompat.Builder(
            this,
            "jarvis_listening"
        )
            .setContentTitle("JARVIS está activo")
            .setContentText("Escucha continua de JARVIS")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setOngoing(true)
            .build()
    }

    // =====================================================
    // ESCUCHA CONTINUA
    // =====================================================

    private fun startListening() {
        if (!serviceReady || !listeningEnabled) return
        if (processing || speaking || recognizer == null) return

        if (
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.RECORD_AUDIO
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            broadcastJarvisState("ERROR")
            return
        }

        try {
            val speechIntent = Intent(
                RecognizerIntent.ACTION_RECOGNIZE_SPEECH
            ).apply {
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

        } catch (e: Exception) {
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

    // =====================================================
    // RESULTADOS DEL RECONOCIMIENTO
    // =====================================================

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

        // RESPUESTAS DE WHATSAPP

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

                        whatsappReplyState = null
                        pendingReplyIntent = null
                        pendingRemoteInput = null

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

                        whatsappReplyState = null
                        pendingReplyIntent = null
                        pendingRemoteInput = null
                        whatsappDraft = ""

                        speak("Respuesta cancelada, señor.")
                    }

                    else -> {
                        speak("No entendí. ¿Desea que la envíe?")
                    }
                }

                return
            }

            null -> {
                // Continúa con los comandos habituales.
            }
        }

        // DETECTAR LA PALABRA DE ACTIVACIÓN

        if (!waitingForCommand) {

            if (
                spokenText == "jarvis" ||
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

    // =====================================================
    // ENVÍO DE RESPUESTAS DE WHATSAPP
    // =====================================================

    private fun sendWhatsAppReply() {

        val pendingIntent = pendingReplyIntent
        val remoteInput = pendingRemoteInput
        val message = whatsappDraft.trim()

        if (pendingIntent == null || remoteInput == null) {
            whatsappReplyState = null

            speak(
                "No tengo disponible la acción de respuesta de WhatsApp."
            )

            return
        }

        if (message.isBlank()) {
            speak(
                "La respuesta está vacía. Dígame qué desea enviar."
            )

            whatsappReplyState =
                WhatsAppReplyState.CAPTURE_REPLY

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

            pendingIntent.send(
                this,
                0,
                fillInIntent
            )

            whatsappReplyState = null
            pendingReplyIntent = null
            pendingRemoteInput = null
            whatsappDraft = ""

            speak(
                "He enviado la solicitud de respuesta a WhatsApp, señor. " +
                "Compruebe que el mensaje aparezca en la conversación."
            )

        } catch (e: PendingIntent.CanceledException) {
            whatsappReplyState = null
            pendingReplyIntent = null
            pendingRemoteInput = null

            speak("WhatsApp canceló la acción de respuesta.")

        } catch (e: Exception) {
            whatsappReplyState = null
            pendingReplyIntent = null
            pendingRemoteInput = null

            speak("No pude ejecutar la respuesta de WhatsApp.")
        }
    }

    // =====================================================
    // PROCESAMIENTO DE COMANDOS
    // =====================================================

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

        // LINTERNA

        if (
            command.contains("linterna") ||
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

        // VOLUMEN

        if (
            command.contains("volumen") ||
            command.contains("sonido")
        ) {
            val audio = getSystemService(
                Context.AUDIO_SERVICE
            ) as AudioManager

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

        // ALARMAS

        if (
            command.contains("alarma") ||
            command.contains("despertador")
        ) {
            val regex =
                "(?:a las|para las|las)\\s*(\\d{1,2})(?::(\\d{2}))?\\s*(am|pm)?"
                    .toRegex()

            val match = regex.find(command)

            if (match == null) {
                speak(
                    "Dígame la hora. Por ejemplo, " +
                    "pon una alarma a las siete treinta."
                )

                return true
            }

            var hour =
                match.groupValues[1].toIntOrNull() ?: -1

            val minute =
                match.groupValues[2].toIntOrNull() ?: 0

            val meridiem = match.groupValues[3]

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
                val alarmIntent = Intent(
                    "android.intent.action.SET_ALARM"
                ).apply {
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

                startActivity(alarmIntent)

                speak(
                    "Abriendo el reloj para configurar la alarma."
                )

            } catch (e: Exception) {
                speak("No pude abrir la aplicación de reloj.")
            }

            return true
        }

        // AJUSTES

        if (
            command.contains("abre ajustes") ||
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

            } catch (e: Exception) {
                speak("No pude abrir los ajustes.")
            }

            return true
        }

        // APLICACIONES: RECONOCIMIENTO AMPLIADO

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

        fun isLaunchRequest(
            aliases: List<String>
        ): Boolean {
            val appMentioned = aliases.any { alias ->
                command.contains(alias)
            }

            if (!appMentioned) return false

            val hasLaunchWord = launchWords.any { word ->
                command.contains(word)
            }

            val onlyAppName = aliases.any { alias ->
                command == alias
            }

            return hasLaunchWord || onlyAppName
        }

        // SPOTIFY

        if (
            isLaunchRequest(
                listOf("spotify", "spoty", "espotify")
            )
        ) {
            openApp("Spotify", "com.spotify.music")
            return true
        }

        // YOUTUBE

        if (
            isLaunchRequest(
                listOf("youtube", "you tube", "yutub", "yu tu")
            )
        ) {
            openApp("YouTube", "com.google.android.youtube")
            return true
        }

        // WHATSAPP

        if (
            isLaunchRequest(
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

        // CÁMARA

        if (
            command.contains("camara") &&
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

            } catch (e: Exception) {
                speak("No pude abrir la cámara.")
            }

            return true
        }

        // LLAMADAS Y CONTACTOS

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
            var contactName =
                callMatch.groupValues[1].trim()

            val viaWhatsApp =
                contactName.contains("por whatsapp") ||
                contactName.contains("en whatsapp") ||
                contactName.contains("via whatsapp") ||
                contactName.contains("por wasap")

            contactName = contactName
                .replace("por whatsapp", "")
                .replace("en whatsapp", "")
                .replace("via whatsapp", "")
                .replace("por wasap", "")
                .trim()

            if (contactName.isBlank()) {
                speak("¿A quién desea llamar?")
                return true
            }

            callContact(
                contactName,
                viaWhatsApp
            )

            return true
        }

        return false
    }

    // =====================================================
    // LINTERNA
    // =====================================================

    private fun setFlashlight(enabled: Boolean) {

        if (
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.CAMERA
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            speak(
                "Necesito permiso de cámara para controlar la linterna."
            )

            return
        }

        try {
            val cameraManager =
                getSystemService(Context.CAMERA_SERVICE)
                    as CameraManager

            val cameraId =
                cameraManager.cameraIdList.firstOrNull { id ->
                    cameraManager.getCameraCharacteristics(id)
                        .get(
                            CameraCharacteristics.FLASH_INFO_AVAILABLE
                        ) == true
                }

            if (cameraId == null) {
                speak(
                    "Este dispositivo no tiene una linterna disponible."
                )

                return
            }

            cameraManager.setTorchMode(
                cameraId,
                enabled
            )

            speak(
                if (enabled) {
                    "Linterna encendida."
                } else {
                    "Linterna apagada."
                }
            )

        } catch (e: SecurityException) {
            speak(
                "No tengo permiso para controlar la linterna."
            )
        } catch (e: Exception) {
            speak(
                "No pude cambiar el estado de la linterna."
            )
        }
    }

    // =====================================================
    // CONTACTOS Y LLAMADAS
    // =====================================================

    private fun callContact(
        name: String,
        viaWhatsApp: Boolean
    ) {

        if (
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.READ_CONTACTS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            speak(
                "Necesito permiso para consultar tus contactos."
            )

            return
        }

        val contact = findContact(name)

        if (contact == null) {
            speak(
                "No encontré a $name en tus contactos."
            )

            return
        }

        val number = contact.second

        if (viaWhatsApp) {
            val digits = number.filter {
                it.isDigit()
            }

            val internationalNumber = when {
                digits.startsWith("57") -> digits
                digits.length == 10 -> "57$digits"
                else -> digits
            }

            try {
                val intent = Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse("https://wa.me/$internationalNumber")
                ).apply {
                    setPackage("com.whatsapp")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }

                startActivity(intent)

                speak(
                    "Abriendo el chat de ${contact.first} en WhatsApp. " +
                    "Para iniciar la llamada, pulsa el botón de llamada."
                )

            } catch (e: Exception) {
                speak(
                    "No pude abrir WhatsApp. Comprueba que esté instalado."
                )
            }

            return
        }

        if (
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.CALL_PHONE
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            speak(
                "Necesito permiso para realizar llamadas telefónicas."
            )

            return
        }

        try {
            val intent = Intent(
                Intent.ACTION_CALL,
                Uri.parse("tel:$number")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }

            startActivity(intent)

            speak("Llamando a ${contact.first}.")

        } catch (e: SecurityException) {
            speak(
                "No tengo permiso para realizar esa llamada."
            )
        } catch (e: Exception) {
            speak("No pude iniciar la llamada.")
        }
    }

    private fun findContact(
        name: String
    ): Pair<String, String>? {

        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER
        )

        return try {
            contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                projection,
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?",
                arrayOf("%$name%"),
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC"
            )?.use { cursor ->

                if (cursor.moveToFirst()) {
                    val nameIndex =
                        cursor.getColumnIndex(
                            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME
                        )

                    val numberIndex =
                        cursor.getColumnIndex(
                            ContactsContract.CommonDataKinds.Phone.NUMBER
                        )

                    if (
                        nameIndex >= 0 &&
                        numberIndex >= 0
                    ) {
                        Pair(
                            cursor.getString(nameIndex),
                            cursor.getString(numberIndex)
                        )
                    } else {
                        null
                    }
                } else {
                    null
                }
            }
        } catch (e: Exception) {
            null
        }
    }

    // =====================================================
    // ABRIR APLICACIONES
    // =====================================================

    private fun openApp(
        label: String,
        packageName: String
    ) {
        try {
            val launchIntent =
                packageManager.getLaunchIntentForPackage(packageName)

            if (launchIntent == null) {
                speak("No encuentro la aplicación $label.")
                return
            }

            launchIntent.addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK
            )

            startActivity(launchIntent)

            speak("Abriendo $label.")

        } catch (e: Exception) {
            speak(
                "Android no me permitió abrir $label directamente. " +
                "Puede que necesite que abras la aplicación desde la notificación."
            )

            showOpenAppNotification(label, packageName)
        }
    }

    private fun showOpenAppNotification(
        label: String,
        packageName: String
    ) {
        try {
            val launchIntent =
                packageManager.getLaunchIntentForPackage(packageName)
                    ?: return

            launchIntent.addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK
            )

            val pendingIntent = PendingIntent.getActivity(
                this,
                packageName.hashCode(),
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or
                    PendingIntent.FLAG_IMMUTABLE
            )

            val notification = NotificationCompat.Builder(
                this,
                "jarvis_listening"
            )
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle("JARVIS")
                .setContentText("Pulsa aquí para abrir $label")
                .setContentIntent(pendingIntent)
                .setAutoCancel(true)
                .build()

            val manager =
                getSystemService(Context.NOTIFICATION_SERVICE)
                    as NotificationManager

            manager.notify(
                packageName.hashCode(),
                notification
            )

        } catch (_: Exception) {
            // Android puede impedir mostrar o abrir la actividad.
        }
    }

    // =====================================================
    // CONEXIÓN CON LA IA
    // =====================================================

    private fun sendToJarvis(message: String) {

        if (processing) return

        processing = true
        broadcastJarvisState("PROCESSING")

        thread {
            var reply =
                "No pude conectarme con mi sistema."

            var connection: HttpURLConnection? = null

            try {
                connection = URL(apiUrl)
                    .openConnection() as HttpURLConnection

                connection.requestMethod = "POST"
                connection.connectTimeout = 15000
                connection.readTimeout = 30000
                connection.doOutput = true

                connection.setRequestProperty(
                    "Content-Type",
                    "application/json"
                )

                val body = JSONObject()
                    .put("message", message)
                    .toString()

                connection.outputStream.use {
                    it.write(
                        body.toByteArray(Charsets.UTF_8)
                    )
                }

                val responseCode =
                    connection.responseCode

                val stream =
                    if (responseCode in 200..299) {
                        connection.inputStream
                    } else {
                        connection.errorStream
                            ?: throw Exception(
                                "Respuesta HTTP $responseCode"
                            )
                    }

                val response =
                    stream.bufferedReader().use {
                        it.readText()
                    }

                if (responseCode in 200..299) {
                    reply = JSONObject(response)
                        .optString("reply", reply)
                }

            } catch (e: Exception) {
                reply = "Tengo problemas de conexión."
            } finally {
                connection?.disconnect()
            }

            handler.post {
                processing = false
                speak(reply)
            }
        }
    }

    // =====================================================
    // RESPUESTA POR VOZ
    // =====================================================

    private fun speak(message: String) {

        if (!ttsReady) {
            pendingSpeech = message
            return
        }

        speaking = true
        broadcastJarvisState("SPEAKING")

        tts?.setOnUtteranceProgressListener(
            object : UtteranceProgressListener() {

                override fun onStart(utteranceId: String?) {}

                override fun onDone(utteranceId: String?) {
                    handler.post {
                        speaking = false

                        if (
                            !processing &&
                            listeningEnabled
                        ) {
                            broadcastJarvisState("LISTENING")
                            restartListening()
                        }
                    }
                }

                override fun onError(utteranceId: String?) {
                    handler.post {
                        speaking = false

                        if (
                            !processing &&
                            listeningEnabled
                        ) {
                            broadcastJarvisState("LISTENING")
                            restartListening()
                        }
                    }
                }
            }
        )

        tts?.speak(
            message,
            TextToSpeech.QUEUE_FLUSH,
            null,
            "jarvis_response"
        )
    }

    // =====================================================
    // RECONOCIMIENTO DE VOZ
    // =====================================================

    override fun onError(error: Int) {
        if (
            !speaking &&
            !processing &&
            listeningEnabled
        ) {
            broadcastJarvisState("LISTENING")
        }

        restartListening()
    }

    override fun onReadyForSpeech(params: Bundle?) {
        if (
            !speaking &&
            !processing &&
            listeningEnabled
        ) {
            broadcastJarvisState("LISTENING")
        }
    }

    override fun onBeginningOfSpeech() {}

    override fun onRmsChanged(rmsdB: Float) {}

    override fun onBufferReceived(buffer: ByteArray?) {}

    override fun onEndOfSpeech() {}

    override fun onPartialResults(partialResults: Bundle?) {}

    override fun onEvent(
        eventType: Int,
        params: Bundle?
    ) {}

    // =====================================================
    // ACCIONES DEL SERVICIO
    // =====================================================

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int
    ): Int {

        if (!serviceReady) {
            stopSelf(startId)
            return START_NOT_STICKY
        }

        when (intent?.action) {

            ACTION_TEXT_COMMAND -> {
                val message =
                    intent.getStringExtra("message")

                if (!message.isNullOrBlank()) {
                    handler.post {
                        recognizer?.cancel()
                        waitingForCommand = false
                        processUserCommand(message)
                    }
                }
            }

            ACTION_LISTEN_NOW -> {
                handler.post {
                    listeningEnabled = true

                    listeningPrefs.edit()
                        .putBoolean(
                            "continuous_listening",
                            true
                        )
                        .apply()

                    waitingForCommand = false
                    recognizer?.cancel()

                    handler.removeCallbacks(
                        listeningRestartRunnable
                    )

                    speak(
                        "JARVIS está escuchando. " +
                        "Diga Jarvis para llamarme."
                    )
                }
            }

            ACTION_STOP -> {
                listeningEnabled = false

                listeningPrefs.edit()
                    .putBoolean(
                        "continuous_listening",
                        false
                    )
                    .apply()

                handler.removeCallbacksAndMessages(null)
                recognizer?.cancel()

                broadcastJarvisState("STOPPED")
                stopSelf(startId)

                return START_NOT_STICKY
            }
        }

        return START_STICKY
    }

    // =====================================================
    // CIERRE DEL SERVICIO
    // =====================================================

    override fun onDestroy() {

        serviceReady = false

        handler.removeCallbacksAndMessages(null)

        if (receiverRegistered) {
            try {
                unregisterReceiver(whatsappReceiver)
            } catch (_: Exception) {
                // El receptor ya no estaba registrado.
            }

            receiverRegistered = false
        }

        recognizer?.destroy()
        recognizer = null

        tts?.shutdown()
        tts = null

        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
