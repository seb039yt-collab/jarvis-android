
package com.vortex.jarvis

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast

class MainActivity : Activity() {

    private lateinit var webView: WebView

    private val webUrl =
        "https://seb039yt-collab.github.io/jarvis-android/"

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
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                url: String?
            ): Boolean {
                return url?.startsWith(webUrl) != false
            }
        }

        webView.webChromeClient = WebChromeClient()

        setContentView(webView)

        if (savedInstanceState == null) {
            webView.loadUrl(webUrl)
        } else {
            webView.restoreState(savedInstanceState)
        }
    }

    inner class JarvisBridge {

        @JavascriptInterface
        fun sendCommand(message: String) {
            runOnUiThread {
                val intent = Intent(
                    this@MainActivity,
                    JarvisListeningService::class.java
                ).apply {
                    action = "com.vortex.jarvis.TEXT_COMMAND"
                    putExtra("message", message)
                }

                try {
                    startForegroundService(intent)
                } catch (e: Exception) {
                    Toast.makeText(
                        this@MainActivity,
                        "No se pudo enviar el comando",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }

        @JavascriptInterface
        fun listenNow() {
            runOnUiThread {
                val intent = Intent(
                    this@MainActivity,
                    JarvisListeningService::class.java
                ).apply {
                    action = "com.vortex.jarvis.LISTEN_NOW"
                }

                try {
                    startForegroundService(intent)
                } catch (e: Exception) {
                    Toast.makeText(
                        this@MainActivity,
                        "No se pudo activar JARVIS. Comprueba los permisos.",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }

        @JavascriptInterface
        fun startJarvis() {
            runOnUiThread {
                try {
                    startForegroundService(
                        Intent(
                            this@MainActivity,
                            JarvisListeningService::class.java
                        )
                    )
                } catch (e: Exception) {
                    Toast.makeText(
                        this@MainActivity,
                        "No se pudo iniciar JARVIS",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }

        @JavascriptInterface
        fun stopJarvis() {
            runOnUiThread {
                stopService(
                    Intent(
                        this@MainActivity,
                        JarvisListeningService::class.java
                    )
                )
            }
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
        webView.destroy()
        super.onDestroy()
    }
}
