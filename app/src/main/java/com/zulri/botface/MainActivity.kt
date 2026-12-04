package com.zulri.botface

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationCompat
import org.json.JSONArray
import org.json.JSONObject

class MainActivity : AppCompatActivity() {
    
    private var webView: WebView? = null
    private var isFacebookLoginMode = false
    private val TAG = "ZulRiBotFace"
    private val PREFS_NAME = "ZulRiBotFacePrefs"
    private val KEY_LOGGED_IN = "isLoggedIn"
    private val KEY_USER_NAME = "userName"
    
    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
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
            setSupportMultipleWindows(false)
        }
        
        webView?.addJavascriptInterface(AndroidBridge(), "AndroidInterface")
        
        // WebViewClient personalizado para detectar login
        webView?.webViewClient = object : WebViewClient() {
            
            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                Log.d(TAG, "Cargando URL: $url")
                
                if (isFacebookLoginMode && url != null) {
                    // Detectar cuando el login fue exitoso
                    if (isFacebookLoggedIn(url)) {
                        isFacebookLoginMode = false
                        handleLoginSuccess(url)
                    }
                }
            }
            
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                return false // Dejar que el WebView maneje todas las URLs
            }
        }
        
        webView?.webChromeClient = WebChromeClient()
        
        createNotificationChannel()
        
        // Verificar si ya está logueado
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val isLoggedIn = prefs.getBoolean(KEY_LOGGED_IN, false)
        
        if (isLoggedIn) {
            webView?.loadUrl("file:///android_asset/index.html")
            // Notificar al JS que ya está logueado
            webView?.evaluateJavascript(
                "setTimeout(() => { if(window.appCallbacks) window.appCallbacks.onAlreadyLoggedIn('${prefs.getString(KEY_USER_NAME, "Usuario")}', true); }, 1000)",
                null
            )
        } else {
            webView?.loadUrl("file:///android_asset/index.html")
        }
        
        Log.d(TAG, "WebView inicializado")
    }
    
    private fun isFacebookLoggedIn(url: String): Boolean {
        // Facebook redirige a estas URLs cuando el login es exitoso
        return url.contains("facebook.com/home.php") ||
               url.contains("facebook.com/?sk=welcome") ||
               url.contains("facebook.com/feed") ||
               (url.contains("facebook.com") && !url.contains("login") && !url.contains("checkpoint"))
    }
    
    private fun handleLoginSuccess(url: String) {
        Log.d(TAG, "Login exitoso detectado en: $url")
        
        // Guardar estado de login
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putBoolean(KEY_LOGGED_IN, true)
            .putString(KEY_USER_NAME, "Usuario Facebook")
            .apply()
        
        // Volver a cargar la app
        webView?.loadUrl("file:///android_asset/index.html")
        
        // Notificar al JavaScript después de que cargue
        webView?.postDelayed({
            webView?.evaluateJavascript(
                "if(window.appCallbacks) window.appCallbacks.onAlreadyLoggedIn('Usuario Facebook', true);",
                null
            )
        }, 1500)
        
        Toast.makeText(this, "¡Sesión de Facebook iniciada!", Toast.LENGTH_LONG).show()
    }
    
    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                "zulribotface_channel",
                "ZulRi Bot Face",
                NotificationManager.IMPORTANCE_LOW
            )
            channel.description = "Notificaciones de publicación"
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }
    }
    
    private fun clearFacebookSession() {
        CookieManager.getInstance().removeAllCookies(null)
        CookieManager.getInstance().flush()
        
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putBoolean(KEY_LOGGED_IN, false)
            .putString(KEY_USER_NAME, "")
            .apply()
    }
    
    inner class AndroidBridge {
        
        @JavascriptInterface
        fun loginFacebook() {
            runOnUiThread {
                isFacebookLoginMode = true
                webView?.loadUrl("https://m.facebook.com/login/")
            }
        }
        
        @JavascriptInterface
        fun logoutFacebook() {
            runOnUiThread {
                clearFacebookSession()
                webView?.loadUrl("file:///android_asset/index.html")
                Toast.makeText(this@MainActivity, "Sesión cerrada", Toast.LENGTH_SHORT).show()
            }
        }
        
        @JavascriptInterface
        fun isLoggedIn(): String {
            val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            return prefs.getBoolean(KEY_LOGGED_IN, false).toString()
        }
        
        @JavascriptInterface
        fun getUserName(): String {
            val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            return prefs.getString(KEY_USER_NAME, "Usuario") ?: "Usuario"
        }
        
        @JavascriptInterface
        fun loadGroups() {
            runOnUiThread {
                // Por ahora simulamos - en la próxima fase cargaremos los grupos reales
                val groups = JSONArray()
                groups.put(JSONObject().apply {
                    put("id", "1")
                    put("name", "Grupo de Ventas")
                    put("selected", false)
                })
                groups.put(JSONObject().apply {
                    put("id", "2")
                    put("name", "Grupo de Tecnología")
                    put("selected", false)
                })
                groups.put(JSONObject().apply {
                    put("id", "3")
                    put("name", "Grupo de Música")
                    put("selected", false)
                })
                
                webView?.evaluateJavascript(
                    "if(window.appCallbacks) window.appCallbacks.onGroupsLoaded($groups);",
                    null
                )
            }
        }
        
        @JavascriptInterface
        fun startPublishing(text: String, groupList: String, files: String) {
            runOnUiThread {
                Log.d(TAG, "Publicando: $text en lista: $groupList")
                Toast.makeText(this@MainActivity, "Publicación iniciada", Toast.LENGTH_SHORT).show()
            }
        }
        
        @JavascriptInterface
        fun cancelPublishing() {
            Log.d(TAG, "Publicación cancelada")
        }
        
        @JavascriptInterface
        fun captchaResolved() {
            Log.d(TAG, "Captcha resuelto")
        }
        
        @JavascriptInterface
        fun selectFiles() {
            Log.d(TAG, "Seleccionar archivos")
        }
    }
    
    override fun onBackPressed() {
        if (webView?.canGoBack() == true && isFacebookLoginMode) {
            // Si está en modo login y quiere volver, cancelar
            isFacebookLoginMode = false
            webView?.loadUrl("file:///android_asset/index.html")
        } else if (webView?.canGoBack() == true) {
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