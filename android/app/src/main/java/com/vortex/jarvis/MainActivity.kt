
package com.vortex.jarvis

import android.Manifest
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.core.content.ContextCompat

class MainActivity : Activity() {

    private lateinit var webView: WebView

    private val webUrl =
        "https://seb039yt-collab.github.io/jarvis-android/"

    private val permissionRequestCode = 1001

    private var pendingAction: String? = null
    private var pendingMessage: String? = null
    private var receiverRegistered = false
    private var pageLoaded = false

    private val stateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val state = intent?.getStringExtra("state") ?: return
            sendStateToWeb(state)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.statusBarColor = Color.rgb(5, 11, 20)
        window.navigationBarColor = Color.rgb(5, 11, 20)

        webView = WebView(this)

        webView.setBackgroundColor(Color.rgb(5, 11, 20))

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            loadWithOverviewMode = true
            useWideViewPort = true
            builtInZoomControls = false
            displayZoomControls = false
        }

        webView.addJavascriptInterface(
            JarvisBridge(),
            "AndroidJarvis"
        )

        webView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)

                pageLoaded = true
                sendStateToWeb(getSavedState())
            }

            override fun shouldOverrideUrlLoading(
                view: WebView?,
                url: String?
            ): Boolean {
                return url?.startsWith(webUrl) != false
            }
        }

        setContentView(webView)

        if (savedInstanceState == null) {
            webView.loadUrl(webUrl)
        } else {
            webView.restoreState(savedInstanceState)
        }

        checkInitialPermissions()
    }

    override fun onResume() {
        super.onResume()

        registerStateReceiver()

        if (::webView.isInitialized) {
            webView.postDelayed({
                sendStateToWeb(getSavedState())
            }, 300)
        }
    }

    override fun onPause() {
        unregisterStateReceiver()
        super.onPause()
    }

    private fun registerStateReceiver() {
        if (receiverRegistered) return

        val filter = IntentFilter(
            "com.vortex.jarvis.JARVIS_STATE"
        )

        ContextCompat.registerReceiver(
            this,
            stateReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )

        receiverRegistered = true
    }

    private fun unregisterStateReceiver() {
        if (!receiverRegistered) return

        try {
            unregisterReceiver(stateReceiver)
        } catch (_: Exception) {
        }

        receiverRegistered = false
    }

    private fun getSavedState(): String {
        val enabled = getSharedPreferences(
            "jarvis_settings",
            MODE_PRIVATE
        ).getBoolean("continuous_listening", false)

        return if (enabled) "LISTENING" else "STOPPED"
    }

    private fun sendStateToWeb(state: String) {
        if (!::webView.isInitialized || !pageLoaded) return

        val safeState = when (state) {
            "LISTENING",
            "SPEAKING",
            "PROCESSING",
            "STARTING",
            "STOPPED",
            "ERROR" -> state

            else -> "STOPPED"
        }

        runOnUiThread {
            webView.evaluateJavascript(
                "window.updateJarvisState && window.updateJarvisState('$safeState');",
                null
            )
        }
    }

    private fun checkInitialPermissions() {
        val permissions = mutableListOf<String>()

        if (
            checkSelfPermission(Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            permissions.add(Manifest.permission.RECORD_AUDIO)
        }

        if (
            Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            permissions.add(Manifest.permission.POST_NOTIFICATIONS)
        }

        if (permissions.isNotEmpty()) {
            requestPermissions(
                permissions.toTypedArray(),
                permissionRequestCode
            )
        }
    }

    private fun hasMicrophonePermission(): Boolean {
        return checkSelfPermission(
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun runJarvisAction(
        action: String,
        message: String? = null
    ) {
        if (!hasMicrophonePermission()) {
            pendingAction = action
            pendingMessage = message

            requestPermissions(
                arrayOf(Manifest.permission.RECORD_AUDIO),
                permissionRequestCode
            )

            return
        }

        startJarvisService(action, message)
    }

    private fun startJarvisService(
        action: String,
        message: String? = null
    ) {
        val intent = Intent(
            this,
            JarvisListeningService::class.java
        ).apply {
            this.action = action

            if (!message.isNullOrBlank()) {
                putExtra("message", message)
            }
        }

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(intent)
            } else {
                startService(intent)
            }
        } catch (e: Exception) {
            Toast.makeText(
                this,
                "No se pudo iniciar JARVIS. Comprueba los permisos.",
                Toast.LENGTH_LONG
            ).show()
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

        if (requestCode == permissionRequestCode) {
            if (hasMicrophonePermission()) {
                val action = pendingAction
                val message = pendingMessage

                pendingAction = null
                pendingMessage = null

                if (action != null) {
                    startJarvisService(action, message)
                }
            } else {
                pendingAction = null
                pendingMessage = null

                Toast.makeText(
                    this,
                    "JARVIS necesita permiso del micrófono para escuchar.",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    inner class JarvisBridge {

        @JavascriptInterface
        fun sendCommand(message: String) {
            runOnUiThread {
                runJarvisAction(
                    JarvisListeningService.ACTION_TEXT_COMMAND,
                    message
                )
            }
        }

        @JavascriptInterface
        fun listenNow() {
            runOnUiThread {
                runJarvisAction(
                    JarvisListeningService.ACTION_LISTEN_NOW
                )
            }
        }

        @JavascriptInterface
        fun startJarvis() {
            listenNow()
        }

        @JavascriptInterface
        fun stopJarvis() {
            runOnUiThread {
                getSharedPreferences(
                    "jarvis_settings",
                    MODE_PRIVATE
                ).edit()
                    .putBoolean("continuous_listening", false)
                    .apply()

                val intent = Intent(
                    this@MainActivity,
                    JarvisListeningService::class.java
                ).apply {
                    action = JarvisListeningService.ACTION_STOP
                }

                try {
                    startService(intent)
                } catch (_: Exception) {
                    stopService(
                        Intent(
                            this@MainActivity,
                            JarvisListeningService::class.java
                        )
                    )
                }

                sendStateToWeb("STOPPED")
            }
        }

        @JavascriptInterface
        fun getListeningState(): String {
            return getSavedState()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        webView.saveState(outState)
    }

    @Deprecated("Deprecated in Android")
    override fun onBackPressed() {
        if (webView.canGoBack()) {
            webView.goBack()
        } else {
            super.onBackPressed()
        }
    }

    override fun onDestroy() {
        unregisterStateReceiver()

        if (::webView.isInitialized) {
            webView.destroy()
        }

        super.onDestroy()
    }
}
