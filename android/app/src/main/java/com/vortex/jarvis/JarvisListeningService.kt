
package com.vortex.jarvis

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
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
import java.util.Locale
import kotlin.concurrent.thread

class JarvisListeningService : Service(), RecognitionListener {

    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var waitingForCommand = false
    private var processing = false
    private var speaking = false
    private var receiverRegistered = false

    private val handler = Handler(Looper.getMainLooper())

    private val apiUrl =
        "https://jarvis-api.obsidianboythe.workers.dev/"

    private val whatsappReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val sender = intent?.getStringExtra("sender") ?: "Alguien"
            val message = intent?.getStringExtra("message") ?: ""

            if (message.isNotBlank() && !processing) {
                recognizer?.cancel()
                waitingForCommand = false
                speak("Señor, tiene un mensaje de $sender. Dice: $message")
            }
        }
    }

    override fun onCreate() {
        super.onCreate()

        broadcastJarvisState("STARTING")

        createNotificationChannel()
        startForeground(1, createNotification())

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
            }
        }

        if (SpeechRecognizer.isRecognitionAvailable(this)) {
            recognizer = SpeechRecognizer.createSpeechRecognizer(this)
            recognizer?.setRecognitionListener(this)

            handler.postDelayed({
                startListening()
            }, 1000)
        }
    }

    private fun broadcastJarvisState(state: String) {
        val intent = Intent("com.vortex.jarvis.JARVIS_STATE").apply {
            setPackage(packageName)
            putExtra("state", state)
        }
        sendBroadcast(intent)
    }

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
        return NotificationCompat.Builder(this, "jarvis_listening")
            .setContentTitle("JARVIS está activo")
            .setContentText("Escuchando y atento a tus mensajes")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setOngoing(true)
            .build()
    }

    private fun startListening() {
        if (processing || speaking || recognizer == null) return

        try {
            val intent = Intent(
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
            }

            recognizer?.startListening(intent)

        } catch (e: Exception) {
            restartListening()
        }
    }

    private fun restartListening() {
        handler.postDelayed({
            startListening()
        }, 1000)
    }

    override fun onResults(results: android.os.Bundle?) {
        val matches = results?.getStringArrayList(
            SpeechRecognizer.RESULTS_RECOGNITION
        )

        val spokenText = matches?.firstOrNull()
            ?.trim()
            ?.lowercase(Locale.ROOT)
            .orEmpty()

        if (spokenText.isEmpty()) {
            restartListening()
            return
        }

        if (!waitingForCommand) {
            if (spokenText.contains("jarvis")) {
                val command = spokenText
                    .substringAfter("jarvis")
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

    private fun processUserCommand(message: String) {
        val command = message.lowercase(Locale.ROOT)

        val wantsToOpen = listOf(
            "abre", "abrir", "inicia", "iniciar",
            "lanza", "lanzar", "ejecuta", "ejecutar"
        ).any { command.contains(it) }

        if (!wantsToOpen) {
            sendToJarvis(message)
            return
        }

        when {
            command.contains("youtube") -> {
                openApp("YouTube", "com.google.android.youtube")
            }

            command.contains("whatsapp") -> {
                openApp("WhatsApp", "com.whatsapp")
            }

            command.contains("cámara") ||
            command.contains("camara") -> {
                try {
                    val camera = Intent(
                        android.provider.MediaStore.ACTION_IMAGE_CAPTURE
                    ).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }

                    startActivity(camera)
                    speak("Abriendo la cámara.")

                } catch (e: Exception) {
                    speak("No pude abrir la cámara.")
                }
            }

            else -> sendToJarvis(message)
        }
    }

    private fun openApp(label: String, packageName: String) {
        try {
            if (packageName == "com.whatsapp") {
                val whatsappIntent = Intent(
                    Intent.ACTION_VIEW,
                    android.net.Uri.parse("whatsapp://send")
                ).apply {
                    setPackage(packageName)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }

                try {
                    startActivity(whatsappIntent)
                    speak("Abriendo WhatsApp.")
                    return
                } catch (e: Exception) {
                    // Intentar con el lanzador normal
                }
            }

            val launchIntent =
                packageManager.getLaunchIntentForPackage(packageName)

            if (launchIntent != null) {
                launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(launchIntent)
                speak("Abriendo $label.")
            } else {
                speak("No encuentro la aplicación $label.")
            }

        } catch (e: Exception) {
            speak("No pude abrir $label.")
        }
    }

    private fun sendToJarvis(message: String) {
        processing = true
        broadcastJarvisState("PROCESSING")

        thread {
            var reply = "No pude conectarme con mi sistema."

            try {
                val connection = URL(apiUrl)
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
                    it.write(body.toByteArray(Charsets.UTF_8))
                }

                val responseCode = connection.responseCode

                val stream = if (responseCode in 200..299) {
                    connection.inputStream
                } else {
                    connection.errorStream
                }

                val response = stream.bufferedReader().use {
                    it.readText()
                }

                if (responseCode in 200..299) {
                    reply = JSONObject(response)
                        .optString("reply", reply)
                }

                connection.disconnect()

            } catch (e: Exception) {
                reply = "Tengo problemas de conexión."
            }

            handler.post {
                processing = false
                speak(reply)
            }
        }
    }

    private fun speak(message: String) {
        if (!ttsReady) {
            restartListening()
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
                        if (!processing) {
                            broadcastJarvisState("LISTENING")
                            startListening()
                        }
                    }
                }

                override fun onError(utteranceId: String?) {
                    handler.post {
                        speaking = false
                        if (!processing) {
                            broadcastJarvisState("LISTENING")
                            startListening()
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

    override fun onError(error: Int) {
        if (!speaking && !processing) {
            broadcastJarvisState("LISTENING")
        }
        restartListening()
    }

    override fun onReadyForSpeech(params: android.os.Bundle?) {
        if (!speaking && !processing) {
            broadcastJarvisState("LISTENING")
        }
    }

    override fun onBeginningOfSpeech() {}
    override fun onRmsChanged(rmsdB: Float) {}
    override fun onBufferReceived(buffer: ByteArray?) {}
    override fun onEndOfSpeech() {}

    override fun onPartialResults(
        partialResults: android.os.Bundle?
    ) {}

    override fun onEvent(
        eventType: Int,
        params: android.os.Bundle?
    ) {}

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int
    ): Int {
        return START_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)

        if (receiverRegistered) {
            unregisterReceiver(whatsappReceiver)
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
