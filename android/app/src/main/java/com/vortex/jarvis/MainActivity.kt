
package com.vortex.jarvis

import android.Manifest
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import kotlin.math.cos
import kotlin.math.sin

class MainActivity : Activity() {

    private val cyan = Color.rgb(0, 220, 255)
    private val blue = Color.rgb(0, 105, 210)
    private val dark = Color.rgb(3, 8, 18)
    private val panel = Color.rgb(8, 19, 34)

    private lateinit var statusText: TextView
    private lateinit var description: TextView
    private lateinit var reactor: ReactorView
    private lateinit var aiStatus: TextView
    private lateinit var voiceStatus: TextView
    private lateinit var whatsappStatus: TextView

    private var receiverRegistered = false

    private val stateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val state = intent?.getStringExtra("state") ?: return
            updateStatus(state)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.statusBarColor = dark
        window.navigationBarColor = dark

        buildInterface()
    }

    override fun onStart() {
        super.onStart()

        if (!receiverRegistered) {
            val filter = IntentFilter("com.vortex.jarvis.JARVIS_STATE")

            ContextCompat.registerReceiver(
                this,
                stateReceiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED
            )

            receiverRegistered = true
        }
    }

    override fun onStop() {
        if (receiverRegistered) {
            unregisterReceiver(stateReceiver)
            receiverRegistered = false
        }

        super.onStop()
    }

    private fun buildInterface() {

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            setBackgroundColor(dark)
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(18), dp(22), dp(18), dp(28))
            setBackgroundColor(dark)
        }

        // ENCABEZADO

        root.addView(
            text(
                "VORTEX STUDIOS  /  ADVANCED SYSTEMS",
                10f, cyan, true
            ),
            matchHeight(28)
        )

        root.addView(
            text(
                "J.A.R.V.I.S",
                38f, Color.WHITE, true
            ).apply {
                letterSpacing = 0.20f
                typeface = Typeface.create(
                    "sans-serif-light",
                    Typeface.NORMAL
                )
            },
            matchHeight(52)
        )

        root.addView(
            text(
                "JUST A RATHER VERY INTELLIGENT SYSTEM",
                8f, Color.GRAY, false
            ),
            matchHeight(25)
        )

        // PANEL DEL SISTEMA

        root.addView(
            createPanel(
                "SYSTEM ONLINE",
                "VORTEX ARTIFICIAL INTELLIGENCE",
                cyan
            ),
            matchHeight(68, 14)
        )

        // NÚCLEO CENTRAL

        reactor = ReactorView(this)

        root.addView(
            reactor,
            matchHeight(310, 10)
        )

        // ESTADO

        statusText = text(
            "● SISTEMA EN ESPERA",
            14f, cyan, true
        )

        description = text(
            "Todos los sistemas preparados",
            11f, Color.LTGRAY, false
        )

        root.addView(statusText, matchHeight(32, 4))
        root.addView(description, matchHeight(28))

        // INDICADORES

        root.addView(
            sectionTitle("SYSTEM DIAGNOSTICS"),
            matchHeight(36, 14)
        )

        val indicators = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }

        aiStatus = createInfoPanel(
            indicators,
            "AI CORE",
            "GEMINI"
        )

        voiceStatus = createInfoPanel(
            indicators,
            "VOICE",
            "READY"
        )

        root.addView(
            indicators,
            matchHeight(82, 4)
        )

        // MÓDULOS

        root.addView(
            sectionTitle("INTEGRATED MODULES"),
            matchHeight(38, 12)
        )

        whatsappStatus = createModule(
            root,
            "WHATSAPP",
            "Notificaciones y respuesta por voz",
            "MODULE READY"
        )

        createModule(
            root,
            "VOICE RECOGNITION",
            "Activación mediante palabra JARVIS",
            "ACTIVE"
        )

        createModule(
            root,
            "PHONE CONTROL",
            "Alarmas, linterna, llamadas y aplicaciones",
            "INTEGRATED"
        )

        // CONTROLES

        root.addView(
            sectionTitle("SYSTEM CONTROL"),
            matchHeight(38, 14)
        )

        val startButton = createButton(
            "◈   ACTIVAR JARVIS",
            cyan,
            Color.BLACK
        ) {
            requestPermissionsAndStart()
        }

        val stopButton = createButton(
            "■   DETENER SISTEMA",
            Color.rgb(17, 34, 51),
            Color.WHITE
        ) {
            stopService(
                Intent(
                    this@MainActivity,
                    JarvisListeningService::class.java
                )
            )

            updateStatus("STOPPED")
        }

        root.addView(startButton, matchHeight(56, 4))
        root.addView(stopButton, matchHeight(56, 10))

        // PIE

        root.addView(
            text(
                "VORTEX STUDIOS",
                11f, cyan, true
            ),
            matchHeight(30, 24)
        )

        root.addView(
            text(
                "INTELLIGENT TECHNOLOGY  •  JARVIS SYSTEM",
                8f, Color.GRAY, false
            ),
            matchHeight(24)
        )

        scroll.addView(root)
        setContentView(scroll)
    }

    private fun updateStatus(state: String) {

        when (state) {
            "STARTING" -> {
                statusText.text = "● INICIANDO SISTEMA"
                description.text = "Preparando inteligencia artificial"
                voiceStatus.text = "STARTING"
                reactor.setActive(true)
            }

            "LISTENING" -> {
                statusText.text = "● ESCUCHA ACTIVA"
                description.text = "JARVIS está esperando instrucciones"
                voiceStatus.text = "LISTENING"
                reactor.setActive(true)
            }

            "SPEAKING" -> {
                statusText.text = "● JARVIS RESPONDIENDO"
                description.text = "Procesando respuesta de voz"
                voiceStatus.text = "SPEAKING"
                reactor.setActive(true)
            }

            "PROCESSING" -> {
                statusText.text = "● PROCESANDO"
                description.text = "Inteligencia artificial trabajando"
                aiStatus.text = "PROCESSING"
                reactor.setActive(true)
            }

            "STOPPED" -> {
                statusText.text = "● SISTEMA DETENIDO"
                description.text = "JARVIS está fuera de servicio"
                voiceStatus.text = "OFFLINE"
                aiStatus.text = "STANDBY"
                reactor.setActive(false)
            }
        }

        if (state != "PROCESSING") {
            aiStatus.text = "GEMINI"
        }
    }

    private fun requestPermissionsAndStart() {

        val permissions = mutableListOf(
            Manifest.permission.RECORD_AUDIO
        )

        if (Build.VERSION.SDK_INT >= 33) {
            permissions.add(
                Manifest.permission.POST_NOTIFICATIONS
            )
        }

        val missing = permissions.filter {
            ContextCompat.checkSelfPermission(
                this,
                it
            ) != PackageManager.PERMISSION_GRANTED
        }

        if (missing.isNotEmpty()) {
            ActivityCompat.requestPermissions(
                this,
                missing.toTypedArray(),
                100
            )
        } else {
            startJarvisService()
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(
            requestCode,
            permissions,
            grantResults
        )

        if (
            requestCode == 100 &&
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
        ) {
            startJarvisService()
        } else {
            statusText.text = "● FALTA PERMISO"
            description.text = "Se necesita acceso al micrófono"
            reactor.setActive(false)
        }
    }

    private fun startJarvisService() {

        try {
            ContextCompat.startForegroundService(
                this,
                Intent(this, JarvisListeningService::class.java)
            )

            updateStatus("STARTING")

        } catch (e: Exception) {
            statusText.text = "● ERROR AL ACTIVAR"
            description.text = "No se pudo iniciar JARVIS"
            reactor.setActive(false)
        }
    }

    private fun createInfoPanel(
        parent: LinearLayout,
        heading: String,
        value: String
    ): TextView {

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = panelBackground(blue)
        }

        container.addView(
            text(heading, 9f, Color.GRAY, true)
        )

        val valueText = text(value, 12f, cyan, true)

        container.addView(valueText)

        parent.addView(
            container,
            LinearLayout.LayoutParams(0, dp(76), 1f).apply {
                marginStart = dp(5)
                marginEnd = dp(5)
            }
        )

        return valueText
    }

    private fun createModule(
        root: LinearLayout,
        heading: String,
        detail: String,
        status: String
    ): TextView {

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = panelBackground(cyan)
        }

        container.addView(
            text(heading, 11f, cyan, true)
        )

        container.addView(
            text(detail, 10f, Color.LTGRAY, false)
        )

        val statusText = text(
            "● $status",
            9f,
            Color.rgb(100, 220, 160),
            true
        )

        container.addView(statusText)

        root.addView(container, matchHeight(76, 7))

        return statusText
    }

    private fun createPanel(
        heading: String,
        detail: String,
        color: Int
    ): LinearLayout {

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = panelBackground(color)
        }

        container.addView(text(heading, 12f, color, true))
        container.addView(text(detail, 9f, Color.LTGRAY, false))

        return container
    }

    private fun sectionTitle(value: String): TextView {
        return text(value, 10f, cyan, true).apply {
            gravity = Gravity.CENTER_VERTICAL
        }
    }

    private fun text(
        value: String,
        size: Float,
        color: Int,
        bold: Boolean
    ): TextView {

        return TextView(this).apply {
            text = value
            textSize = size
            gravity = Gravity.CENTER
            setTextColor(color)
            letterSpacing = 0.07f

            if (bold) {
                typeface = Typeface.DEFAULT_BOLD
            }
        }
    }

    private fun createButton(
        label: String,
        color: Int,
        textColor: Int,
        action: () -> Unit
    ): Button {

        return Button(this).apply {
            text = label
            textSize = 12f
            isAllCaps = false
            letterSpacing = 0.07f
            setTextColor(textColor)

            background = GradientDrawable().apply {
                setColor(color)
                cornerRadius = dp(14).toFloat()
                setStroke(dp(1), cyan)
            }

            setOnClickListener { action() }
        }
    }

    private fun panelBackground(color: Int): GradientDrawable {
        return GradientDrawable().apply {
            setColor(panel)
            cornerRadius = dp(13).toFloat()
            setStroke(dp(1), color)
        }
    }

    private fun matchHeight(
        height: Int,
        topMargin: Int = 0
    ): LinearLayout.LayoutParams {

        return LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            dp(height)
        ).apply {
            this.topMargin = dp(topMargin)
        }
    }

    private fun dp(value: Int): Int {
        return (
            value * resources.displayMetrics.density
        ).toInt()
    }

    // NÚCLEO HOLOGRÁFICO

    inner class ReactorView(context: Context) : View(context) {

        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private var active = false

        fun setActive(value: Boolean) {
            active = value
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)

            val cx = width / 2f
            val cy = height / 2f
            val radius = minOf(width, height) * 0.29f

            val time = SystemClock.uptimeMillis()
            val rotation = (time / 22f) % 360f

            // CUADRÍCULA

            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 1f
            paint.color = Color.rgb(0, 80, 125)
            paint.alpha = 65

            for (i in -3..3) {
                canvas.drawLine(
                    cx + i * radius * 0.45f,
                    cy - radius * 1.5f,
                    cx + i * radius * 0.45f,
                    cy + radius * 1.5f,
                    paint
                )

                canvas.drawLine(
                    cx - radius * 1.5f,
                    cy + i * radius * 0.45f,
                    cx + radius * 1.5f,
                    cy + i * radius * 0.45f,
                    paint
                )
            }

            // ANILLOS

            paint.color = Color.rgb(0, 100, 190)
            paint.alpha = 150
            paint.strokeWidth = 2f

            canvas.drawCircle(cx, cy, radius * 1.4f, paint)
            canvas.drawCircle(cx, cy, radius * 1.24f, paint)

            canvas.save()
            canvas.rotate(rotation, cx, cy)

            val outer = RectF(
                cx - radius * 1.15f,
                cy - radius * 1.15f,
                cx + radius * 1.15f,
                cy + radius * 1.15f
            )

            paint.color = cyan
            paint.alpha = 230
            paint.strokeWidth = 3f

            canvas.drawArc(outer, 10f, 65f, false, paint)
            canvas.drawArc(outer, 190f, 65f, false, paint)

            val inner = RectF(
                cx - radius * 0.88f,
                cy - radius * 0.88f,
                cx + radius * 0.88f,
                cy + radius * 0.88f
            )

            paint.strokeWidth = 2f

            canvas.drawArc(inner, 40f, 100f, false, paint)
            canvas.drawArc(inner, 220f, 100f, false, paint)

            // MARCAS

            paint.strokeWidth = 2f

            for (i in 0 until 48) {
                val angle = Math.toRadians((i * 7.5).toDouble())

                val r1 = radius * 1.29f
                val r2 = if (i % 4 == 0) {
                    radius * 1.40f
                } else {
                    radius * 1.34f
                }

                val x1 = cx + cos(angle).toFloat() * r1
                val y1 = cy + sin(angle).toFloat() * r1
                val x2 = cx + cos(angle).toFloat() * r2
                val y2 = cy + sin(angle).toFloat() * r2

                canvas.drawLine(x1, y1, x2, y2, paint)
            }

            canvas.restore()

            // NÚCLEO

            paint.style = Paint.Style.FILL
            paint.color = Color.rgb(0, 180, 255)
            paint.alpha = if (active) 45 else 20

            val pulse = if (active) {
                1f + 0.09f * sin(time / 180.0).toFloat()
            } else {
                1f
            }

            canvas.drawCircle(
                cx, cy,
                radius * 0.78f * pulse,
                paint
            )

            paint.color = cyan
            paint.alpha = if (active) 255 else 150

            canvas.drawCircle(
                cx, cy,
                radius * 0.17f * pulse,
                paint
            )

            // TEXTO

            paint.color = Color.WHITE
            paint.textAlign = Paint.Align.CENTER
            paint.textSize = 15f
            paint.typeface = Typeface.create(
                "sans-serif-light",
                Typeface.NORMAL
            )

            canvas.drawText(
                "VORTEX CORE",
                cx,
                cy + radius * 1.75f,
                paint
            )

            paint.color = cyan
            paint.textSize = 9f

            canvas.drawText(
                if (active) "VOICE SYSTEM ACTIVE"
                else "SYSTEM STANDBY",
                cx,
                cy + radius * 1.95f,
                paint
            )

            if (isAttachedToWindow) {
                postInvalidateDelayed(40)
            }
        }
    }
}
