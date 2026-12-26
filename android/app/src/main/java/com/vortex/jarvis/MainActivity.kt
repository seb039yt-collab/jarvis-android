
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
import android.widget.TextView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

class MainActivity : Activity() {

    private lateinit var statusText: TextView
    private lateinit var reactor: ReactorView

    private val cyan = Color.rgb(0, 217, 255)
    private val backgroundColor = Color.rgb(5, 11, 20)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.statusBarColor = backgroundColor
        window.navigationBarColor = backgroundColor

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(20), dp(24), dp(20))
            setBackgroundColor(backgroundColor)
        }

        val header = TextView(this).apply {
            text = "VORTEX STUDIOS  //  AI SYSTEM"
            textSize = 11f
            letterSpacing = 0.2f
            gravity = Gravity.CENTER
            setTextColor(cyan)
        }

        val title = TextView(this).apply {
            text = "J.A.R.V.I.S"
            textSize = 34f
            letterSpacing = 0.18f
            gravity = Gravity.CENTER
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
            setTextColor(Color.WHITE)
        }

        val subtitle = TextView(this).apply {
            text = "JUST A RATHER VERY INTELLIGENT SYSTEM"
            textSize = 9f
            letterSpacing = 0.12f
            gravity = Gravity.CENTER
            setTextColor(Color.GRAY)
        }

        reactor = ReactorView()

        statusText = TextView(this).apply {
            text = "● SISTEMA EN ESPERA"
            textSize = 14f
            gravity = Gravity.CENTER
            letterSpacing = 0.08f
            setTextColor(cyan)
        }

        val description = TextView(this).apply {
            text = "Todos los sistemas preparados"
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(Color.LTGRAY)
        }

        val startButton = createButton(
            "ACTIVAR JARVIS",
            cyan,
            Color.BLACK
        ) {
            requestPermissionsAndStart()
        }

        val stopButton = createButton(
            "DETENER SISTEMA",
            Color.rgb(35, 49, 65),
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

        val whatsappPanel = TextView(this).apply {
            text = "◈  MÓDULO WHATSAPP\nACCESO A NOTIFICACIONES"
            textSize = 11f
            gravity = Gravity.CENTER
            setTextColor(cyan)
            setPadding(dp(12), dp(14), dp(12), dp(14))
            background = roundedBackground(
                Color.rgb(10, 25, 39),
                cyan,
                12
            )
        }

        root.addView(
            header,
            LinearLayout.LayoutParams(
                -1,
                dp(28)
            )
        )

        root.addView(
            title,
            LinearLayout.LayoutParams(
                -1,
                dp(48)
            )
        )

        root.addView(
            subtitle,
            LinearLayout.LayoutParams(
                -1,
                dp(25)
            )
        )

        root.addView(
            reactor,
            LinearLayout.LayoutParams(
                -1,
                dp(275)
            )
        )

        root.addView(
            statusText,
            LinearLayout.LayoutParams(
                -1,
                dp(35)
            )
        )

        root.addView(
            description,
            LinearLayout.LayoutParams(
                -1,
                dp(30)
            )
        )

        root.addView(
            startButton,
            buttonParams()
        )

        root.addView(
            stopButton,
            buttonParams()
        )

        root.addView(
            whatsappPanel,
            LinearLayout.LayoutParams(
                -1,
                dp(65)
            ).apply {
                topMargin = dp(12)
            }
        )

        val footer = TextView(this).apply {
            text = "VORTEX STUDIOS  •  JARVIS 2.0"
            textSize = 10f
            gravity = Gravity.CENTER
            setTextColor(Color.DKGRAY)
        }

        root.addView(
            footer,
            LinearLayout.LayoutParams(
                -1,
                dp(35)
            )
        )

        setContentView(root)
    }

    private fun createButton(
        label: String,
        color: Int,
        textColor: Int,
        action: () -> Unit
    ): Button {
        return Button(this).apply {
            text = label
            textSize = 13f
            isAllCaps = false
            letterSpacing = 0.08f
            setTextColor(textColor)
            background = roundedBackground(color, color, 16)
            setOnClickListener { action() }
        }
    }

    private fun roundedBackground(
        color: Int,
        strokeColor: Int,
        radius: Int
    ): GradientDrawable {
        return GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radius).toFloat()
            setStroke(dp(1), strokeColor)
        }
    }

    private fun buttonParams(): LinearLayout.LayoutParams {
        return LinearLayout.LayoutParams(
            -1,
            dp(54)
        ).apply {
            topMargin = dp(9)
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
            reactor.setActive(true)

        } catch (e: Exception) {
            statusText.text = "● ERROR AL ACTIVAR"
            reactor.setActive(false)
        }
    }

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density).toInt()
    }

    override fun onDestroy() {
        super.onDestroy()
    }

    inner class ReactorView : View(this@MainActivity) {

        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        private var active = false

        private val cyanColor = Color.rgb(0, 217, 255)
        private val blueColor = Color.rgb(0, 105, 210)

        fun setActive(value: Boolean) {
            active = value
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)

            val cx = width / 2f
            val cy = height / 2f
            val radius = minOf(width, height) * 0.36f

            val time = SystemClock.uptimeMillis() / 20f
            val rotation = time % 360f

            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2f
            paint.color = blueColor
            paint.alpha = 110

            canvas.drawCircle(cx, cy, radius * 1.25f, paint)
            canvas.drawCircle(cx, cy, radius * 1.12f, paint)

            paint.color = cyanColor
            paint.alpha = if (active) 220 else 100
            paint.strokeWidth = 3f

            canvas.save()
            canvas.rotate(rotation, cx, cy)

            val rect = RectF(
                cx - radius,
                cy - radius,
                cx + radius,
                cy + radius
            )

            canvas.drawArc(rect, 15f, 75f, false, paint)
            canvas.drawArc(rect, 195f, 75f, false, paint)

            paint.strokeWidth = 1.5f

            val innerRect = RectF(
                cx - radius * 0.85f,
                cy - radius * 0.85f,
                cx + radius * 0.85f,
                cy + radius * 0.85f
            )

            canvas.drawArc(innerRect, 100f, 100f, false, paint)
            canvas.drawArc(innerRect, 280f, 45f, false, paint)

            canvas.restore()

            paint.style = Paint.Style.FILL
            paint.color = cyanColor
            paint.alpha = if (active) 35 else 15

            canvas.drawCircle(cx, cy, radius * 0.7f, paint)

            paint.color = cyanColor
            paint.alpha = if (active) 255 else 170

            canvas.drawCircle(cx, cy, radius * 0.12f, paint)

            paint.color = Color.WHITE
            paint.textAlign = Paint.Align.CENTER
            paint.textSize = 15f
            paint.typeface = Typeface.create(
                "sans-serif-light",
                Typeface.NORMAL
            )

            canvas.drawText(
                if (active) "J.A.R.V.I.S" else "STANDBY",
                cx,
                cy + radius + 38f,
                paint
            )

            if (active) {
                paint.color = cyanColor
                paint.textSize = 10f

                canvas.drawText(
                    "VOICE SYSTEM ACTIVE",
                    cx,
                    cy + radius + 56f,
                    paint
                )
            }

            if (isAttachedToWindow) {
                postInvalidateDelayed(40)
            }
        }
    }
}
