package com.zulri.botface

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationCompat
import org.json.JSONArray

class MainActivity : AppCompatActivity() {
    
    private var webView: WebView? = null
    private val TAG = "ZulRiBotFace"
    
    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        // Mantener pantalla encendida
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        
        webView = WebView(this)
        setContentView(webView)
        
        webView?.settings?.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = true
            allowContentAccess = true
            loadWithOverviewMode = true
            useWideViewPort = true
            databaseEnabled = true
        }
        
        webView?.addJavascriptInterface(AndroidBridge(), "AndroidInterface")
        webView?.webViewClient = WebViewClient()
        webView?.webChromeClient = WebChromeClient()
        webView?.loadUrl("file:///android_asset/index.html")
        
        createNotificationChannel()
        
        Log.d(TAG, "WebView cargado correctamente")
    }
    
    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                "zulribotface_channel",
                "ZulRi Bot Face",
                NotificationManager.IMPORTANCE_DEFAULT
            )
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }
    }
    
    inner class AndroidBridge {
        
        @JavascriptInterface
        fun loginFacebook() {
            runOnUiThread {
                webView?.loadUrl("https://www.facebook.com/login")
            }
        }
        
        @JavascriptInterface
        fun loadGroups() {
            // Simulación - en la próxima fase implementaremos la carga real
            val groups = JSONArray()
            groups.put(createGroupJSON("1", "Grupo de Ventas"))
            groups.put(createGroupJSON("2", "Grupo de Tecnología"))
            groups.put(createGroupJSON("3", "Grupo de Música"))
            
            runOnUiThread {
                webView?.evaluateJavascript(
                    "window.appCallbacks.onGroupsLoaded($groups)", null
                )
            }
        }
        
        @JavascriptInterface
        fun startPublishing(text: String, groupList: String, files: String) {
            Log.d(TAG, "Iniciando publicación: $text")
            runOnUiThread {
                Toast.makeText(this@MainActivity, "Publicación iniciada", Toast.LENGTH_SHORT).show()
            }
        }
        
        @JavascriptInterface
        fun cancelPublishing() {
            Log.d(TAG, "Publicación cancelada")
        }
        
        @JavascriptInterface
        fun captchaResolved() {
            Log.d(TAG, "Captcha resuelto por el usuario")
        }
        
        @JavascriptInterface
        fun selectFiles() {
            Log.d(TAG, "Selector de archivos")
        }
        
        private fun createGroupJSON(id: String, name: String): String {
            return """{"id":"$id","name":"$name","selected":false}"""
        }
    }
    
    override fun onBackPressed() {
        if (webView?.canGoBack() == true) {
            webView?.goBack()
        } else {
            super.onBackPressed()
        }
    }
    
    override fun onDestroy() {
        webView?.destroy()
        super.onDestroy()
    }
}