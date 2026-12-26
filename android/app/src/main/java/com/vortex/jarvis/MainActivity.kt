
package com.vortex.jarvis

import android.Manifest
import android.app.Activity
import android.content.Intent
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

class MainActivity : Activity() {

    private lateinit var statusText: TextView
    private lateinit var description: TextView
    private lateinit var reactor: ReactorView

    private val cyan = Color.rgb(0, 220, 255)
    private val blue = Color.rgb(0, 105, 210)
    private val dark = Color.rgb(5, 11, 20)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.statusBarColor = dark
        window.navigationBarColor = dark

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            setBackgroundColor(dark)
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(20), dp(18), dp(20), dp(20))
            setBackgroundColor(dark)
        }

        // ENCABEZADO

        val header = TextView(this).apply {
            text = "VORTEX STUDIOS  /  ADVANCED SYSTEMS"
            textSize = 10f
            letterSpacing = 0.18f
            gravity = Gravity.CENTER
            setTextColor(cyan)
        }

        val title = TextView(this).apply {
            text = "J.A.R.V.I.S"
            textSize = 37f
            letterSpacing = 0.20f
            gravity = Gravity.CENTER
            typeface = Typeface.create(
                "sans-serif-light",
                Typeface.NORMAL
            )
            setTextColor(Color.WHITE)
        }

        val subtitle = TextView(this).apply {
            text = "JUST A RATHER VERY INTELLIGENT SYSTEM"
            textSize = 8f
            letterSpacing = 0.15f
            gravity = Gravity.CENTER
            setTextColor(Color.GRAY)
        }

        // PANEL SUPERIOR

        val systemPanel = createPanel(
            "SYSTEM ONLINE",
            "VORTEX AI  •  VERSION 2.0",
            cyan
        )

        // REACTOR

        reactor = ReactorView()

        // ESTADO

        statusText = TextView(this).apply {
            text = "● SISTEMA EN ESPERA"
            textSize = 14f
            gravity = Gravity.CENTER
            letterSpacing = 0.08f
            setTextColor(cyan)
        }

        description = TextView(this).apply {
            text = "Todos los sistemas preparados"
            textSize = 11f
            gravity = Gravity.CENTER
            setTextColor(Color.LTGRAY)
        }

        // INDICADORES

        val indicators = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }

        indicators.addView(
            createInfoPanel("AI CORE", "GEMINI"),
            LinearLayout.LayoutParams(0, dp(75), 1f).apply {
                marginEnd = dp(5)
            }
        )

        indicators.addView(
            createInfoPanel("VOICE", "READY"),
            LinearLayout.LayoutParams(0, dp(75), 1f).apply {
                marginStart = dp(5)
            }
        )

        // WHATSAPP

        val whatsappPanel = createPanel(
            "WHATSAPP MODULE",
            "◈  SISTEMA DE NOTIFICACIONES",
            cyan
        )

        // BOTONES

        val startButton = createButton(
            "◈   ACTIVAR JARVIS",
            cyan,
            Color.BLACK
        ) {
            requestPermissionsAndStart()
        }

        val stopButton = createButton(
            "■   DETENER SISTEMA",
            Color.rgb(20, 39, 57),
            Color.WHITE
        ) {
            stopService(
                Intent(
                    this@MainActivity,
                    JarvisListeningService::class.java
                )
            )

            statusText.text = "● SISTEMA DETENIDO"
            statusText.setTextColor(Color.LTGRAY)
            description.text = "JARVIS está fuera de servicio"
            reactor.setActive(false)
        }

        // PIE DE PANTALLA

        val footer = TextView(this).apply {
            text = "VORTEX STUDIOS  •  INTELLIGENT TECHNOLOGY"
            textSize = 8f
            letterSpacing = 0.12f
            gravity = Gravity.CENTER
            setTextColor(Color.GRAY)
        }

        // CONSTRUIR INTERFAZ

        root.addView(header, matchHeight(30))
        root.addView(title, matchHeight(48))
        root.addView(subtitle, matchHeight(24))

        root.addView(
            systemPanel,
            matchHeight(62, 12)
        )

        root.addView(
            reactor,
            matchHeight(300, 5)
        )

        root.addView(statusText, matchHeight(30))
        root.addView(description, matchHeight(26))

        root.addView(
            indicators,
            matchHeight(82, 8)
        )

        root.addView(
            whatsappPanel,
            matchHeight(68, 8)
        )

        root.addView(
            startButton,
            matchHeight(55, 14)
        )

        root.addView(
            stopButton,
            matchHeight(55, 8)
        )

        root.addView(
            footer,
            matchHeight(40, 14)
        )

        scroll.addView(root)
        setContentView(scroll)
    }

    private fun createPanel(
        heading: String,
        detail: String,
        color: Int
    ): LinearLayout {

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = panelBackground(color)
        }

        val title = TextView(this).apply {
            text = heading
            textSize = 11f
            gravity = Gravity.CENTER
            letterSpacing = 0.12f
            setTextColor(color)
        }

        val subtitle = TextView(this).apply {
            text = detail
            textSize = 9f
            gravity = Gravity.CENTER
            setTextColor(Color.LTGRAY)
        }

        panel.addView(title)
        panel.addView(subtitle)

        return panel
    }

    private fun createInfoPanel(
        heading: String,
        value: String
    ): LinearLayout {

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = panelBackground(blue)
        }

        val title = TextView(this).apply {
            text = heading
            textSize = 9f
            gravity = Gravity.CENTER
            setTextColor(Color.GRAY)
        }

        val valueText = TextView(this).apply {
            text = value
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(cyan)
        }

        panel.addView(title)
        panel.addView(valueText)

        return panel
    }

    private fun panelBackground(color: Int): GradientDrawable {
        return GradientDrawable().apply {
            setColor(Color.rgb(9, 22, 36))
            cornerRadius = dp(12).toFloat()
            setStroke(dp(1), color)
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
            letterSpacing = 0.08f
            setTextColor(textColor)

            background = GradientDrawable().apply {
                setColor(color)
                cornerRadius = dp(14).toFloat()
                setStroke(dp(1), cyan)
            }

            setOnClickListener {
                action()
            }
        }
    }

    private fun matchHeight(
        height: Int,
        topMargin: Int = 0
    ): LinearLayout.LayoutParams {

        return LinearLayout.LayoutParams(
            -1,
            dp(height)
        ).apply {
            this.topMargin = dp(topMargin)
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
            statusText.text = "● FALTA PERMISO DE MICRÓFONO"
            reactor.setActive(false)
        }
    }

    private fun startJarvisService() {

        val intent = Intent(
            this,
            JarvisListeningService::class.java
        )

        try {
            ContextCompat.startForegroundService(
                this,
                intent
            )

            statusText.text = "● JARVIS ACTIVÁNDOSE"
            statusText.setTextColor(cyan)
            description.text = "Sistema de voz inicializando"
            reactor.setActive(true)

        } catch (e: Exception) {

            statusText.text = "● ERROR AL ACTIVAR"
            description.text = "No se pudo iniciar el sistema"
            reactor.setActive(false)
        }
    }

    private fun dp(value: Int): Int {
        return (
            value * resources.displayMetrics.density
        ).toInt()
    }

    // REACTOR HOLOGRAFICO

    inner class ReactorView : View(this@MainActivity) {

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

            val radius = minOf(width, height) * 0.30f

            val time = SystemClock.uptimeMillis()
            val rotation = (time / 20f) % 360f

            // CUADRICULA HOLOGRAFICA

            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 1f
            paint.color = Color.rgb(0, 65, 100)
            paint.alpha = 70

            for (i in -3..3) {
                canvas.drawLine(
                    cx + i * radius * 0.45f,
                    cy - radius * 1.4f,
                    cx + i * radius * 0.45f,
                    cy + radius * 1.4f,
                    paint
                )

                canvas.drawLine(
                    cx - radius * 1.4f,
                    cy + i * radius * 0.45f,
                    cx + radius * 1.4f,
                    cy + i * radius * 0.45f,
                    paint
                )
            }

            // ANILLOS EXTERIORES

            paint.color = Color.rgb(0, 100, 190)
            paint.alpha = 130
            paint.strokeWidth = 2f

            canvas.drawCircle(cx, cy, radius * 1.4f, paint)
            canvas.drawCircle(cx, cy, radius * 1.25f, paint)

            // MARCAS TECNICAS

            canvas.save()
            canvas.rotate(rotation, cx, cy)

            paint.color = Color.rgb(0, 220, 255)
            paint.alpha = 220
            paint.strokeWidth = 3f

            val outer = RectF(
                cx - radius * 1.15f,
                cy - radius * 1.15f,
                cx + radius * 1.15f,
                cy + radius * 1.15f
            )

            canvas.drawArc(
                outer,
                10f,
                65f,
                false,
                paint
            )

            canvas.drawArc(
                outer,
                190f,
                65f,
                false,
                paint
            )

            // ANILLO INTERIOR

            paint.strokeWidth = 2f

            val inner = RectF(
                cx - radius * 0.88f,
                cy - radius * 0.88f,
                cx + radius * 0.88f,
                cy + radius * 0.88f
            )

            canvas.drawArc(
                inner,
                40f,
                100f,
                false,
                paint
            )

            canvas.drawArc(
                inner,
                220f,
                100f,
                false,
                paint
            )

            // PEQUENAS MARCAS

            paint.strokeWidth = 2f

            for (i in 0 until 48) {

                val angle = Math.toRadians(
                    (i * 7.5).toDouble()
                )

                val r1 = radius * 1.29f
                val r2 = if (i % 4 == 0) {
                    radius * 1.40f
                } else {
                    radius * 1.34f
                }

                val x1 = cx + Math.cos(angle).toFloat() * r1
                val y1 = cy + Math.sin(angle).toFloat() * r1

                val x2 = cx + Math.cos(angle).toFloat() * r2
                val y2 = cy + Math.sin(angle).toFloat() * r2

                canvas.drawLine(x1, y1, x2, y2, paint)
            }

            canvas.restore()

            // NUCLEO LUMINOSO

            paint.style = Paint.Style.FILL
            paint.color = Color.rgb(0, 180, 255)
            paint.alpha = if (active) 35 else 18

            val pulse = if (active) {
                1f + 0.08f *
                    kotlin.math.sin(time / 180.0).toFloat()
            } else {
                1f
            }

            canvas.drawCircle(
                cx,
                cy,
                radius * 0.78f * pulse,
                paint
            )

            paint.color = Color.rgb(0, 220, 255)
            paint.alpha = if (active) 255 else 150

            canvas.drawCircle(
                cx,
                cy,
                radius * 0.17f * pulse,
                paint
            )

            // TEXTO CENTRAL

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

            paint.color = Color.rgb(0, 220, 255)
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
