package com.zulri.botface

import android.annotation.SuppressLint
import android.os.Bundle
import android.util.Log
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONArray
import org.json.JSONObject

class MainActivity : AppCompatActivity() {

    private var webView: WebView? = null
    private var isFacebookMode = false
    private var isExtractingGroups = false
    private val TAG = "ZulRiBotFace"
    private val PREFS_NAME = "ZulRiBotFacePrefs"
    private val KEY_LOGGED_IN = "isLoggedIn"
    private val KEY_USER_NAME = "userName"

    private val APP_URL = "file:///android_asset/index.html"
    private val FB_LOGIN_URL = "https://m.facebook.com/login/"
    private val FB_GROUPS_URL = "https://www.facebook.com/groups/?category=memberships"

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

        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)

        webView?.addJavascriptInterface(AndroidBridge(), "AndroidInterface")

        webView?.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                Log.d(TAG, "Página cargada: $url")

                if (isFacebookMode && url != null) {
                    handleFacebookPage(url)
                }

                if (isExtractingGroups && url != null && url.contains("facebook.com/groups")) {
                    extractGroups()
                }
            }
        }

        webView?.webChromeClient = WebChromeClient()

        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        val isLoggedIn = prefs.getBoolean(KEY_LOGGED_IN, false)

        if (isLoggedIn) {
            webView?.loadUrl(APP_URL)
            webView?.postDelayed({
                val name = prefs.getString(KEY_USER_NAME, "Usuario") ?: "Usuario"
                webView?.evaluateJavascript(
                    "window.appCallbacks && window.appCallbacks.onAlreadyLoggedIn('$name', true);",
                    null
                )
            }, 1200)
        } else {
            webView?.loadUrl(APP_URL)
        }
    }

    private fun handleFacebookPage(url: String) {
        val loggedIn = url.contains("facebook.com/home") ||
                url.contains("facebook.com/feed") ||
                url.contains("facebook.com/groups") ||
                (url.contains("facebook.com/") && !url.contains("login") && !url.contains("checkpoint"))

        if (loggedIn) {
            isFacebookMode = false
            Log.d(TAG, "Login detectado en: $url")

            val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
            prefs.edit()
                .putBoolean(KEY_LOGGED_IN, true)
                .putString(KEY_USER_NAME, "Usuario Facebook")
                .apply()

            Toast.makeText(this, "✓ Sesión iniciada correctamente", Toast.LENGTH_LONG).show()

            webView?.postDelayed({
                webView?.loadUrl(APP_URL)
                webView?.postDelayed({
                    webView?.evaluateJavascript(
                        "window.appCallbacks && window.appCallbacks.onAlreadyLoggedIn('Usuario Facebook', true);",
                        null
                    )
                }, 1500)
            }, 1000)
        }
    }

    private fun extractGroups() {
        isExtractingGroups = false
        val js = """
            (function() {
                try {
                    var groups = [];
                    var seen = {};
                    var links = document.querySelectorAll('a[href*="/groups/"]');
                    links.forEach(function(link) {
                        var href = link.getAttribute('href') || '';
                        var match = href.match(/\/groups\/(\d+)/);
                        if (match) {
                            var id = match[1];
                            var text = (link.innerText || '').trim().split('\n')[0].trim();
                            if (text && text.length > 2 && text.length < 100 && !seen[id]) {
                                seen[id] = true;
                                groups.push({ id: id, name: text });
                            }
                        }
                    });
                    if (groups.length === 0) {
                        var items = document.querySelectorAll('div[role="listitem"]');
                        items.forEach(function(item, idx) {
                            var nameEl = item.querySelector('span[dir="auto"], div[dir="auto"]');
                            if (nameEl && nameEl.textContent) {
                                var name = nameEl.textContent.trim();
                                if (name && !seen[name]) {
                                    seen[name] = true;
                                    groups.push({ id: 'g' + idx, name: name });
                                }
                            }
                        });
                    }
                    window.AndroidInterface.onGroupsExtracted(JSON.stringify(groups));
                } catch(e) {
                    window.AndroidInterface.onGroupsExtracted('[]');
                }
            })();
        """.trimIndent()

        webView?.postDelayed({
            webView?.evaluateJavascript(js, null)
        }, 3000)
    }

    private fun returnToApp() {
        isFacebookMode = false
        isExtractingGroups = false
        webView?.loadUrl(APP_URL)
    }

    inner class AndroidBridge {

        @JavascriptInterface
        fun loginFacebook() {
            runOnUiThread {
                isFacebookMode = true
                webView?.loadUrl(FB_LOGIN_URL)
            }
        }

        @JavascriptInterface
        fun backToApp() {
            runOnUiThread { returnToApp() }
        }

        @JavascriptInterface
        fun logoutFacebook() {
            runOnUiThread {
                CookieManager.getInstance().removeAllCookies(null)
                CookieManager.getInstance().flush()

                val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
                prefs.edit()
                    .putBoolean(KEY_LOGGED_IN, false)
                    .putString(KEY_USER_NAME, "")
                    .apply()

                webView?.loadUrl(APP_URL)
                Toast.makeText(this@MainActivity, "Sesión cerrada", Toast.LENGTH_SHORT).show()
            }
        }

        @JavascriptInterface
        fun loadGroups() {
            runOnUiThread {
                isExtractingGroups = true
                webView?.loadUrl(FB_GROUPS_URL)
            }
        }

        @JavascriptInterface
        fun onGroupsExtracted(json: String) {
            runOnUiThread {
                try {
                    val arr = JSONArray(json)
                    val enriched = JSONArray()
                    for (i in 0 until arr.length()) {
                        val obj = arr.getJSONObject(i)
                        obj.put("selected", false)
                        enriched.put(obj)
                    }
                    webView?.evaluateJavascript(
                        "window.appCallbacks && window.appCallbacks.onGroupsLoaded(${enriched.toString()});",
                        null
                    )
                    Toast.makeText(this@MainActivity, "✓ ${arr.length()} grupos cargados", Toast.LENGTH_SHORT).show()
                } catch (e: Exception) {
                    Log.e(TAG, "Error al extraer grupos", e)
                    webView?.evaluateJavascript(
                        "window.appCallbacks && window.appCallbacks.onGroupsLoaded([]);",
                        null
                    )
                }
            }
        }

        @JavascriptInterface
        fun startPublishing(text: String, groupList: String, files: String) {
            runOnUiThread {
                Toast.makeText(this@MainActivity, "Fase 3: Publicación real", Toast.LENGTH_SHORT).show()
            }
        }

        @JavascriptInterface
        fun cancelPublishing() {}

        @JavascriptInterface
        fun captchaResolved() {}

        @JavascriptInterface
        fun selectFiles() {
            runOnUiThread {
                Toast.makeText(this@MainActivity, "Fase 3: Selector de archivos", Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onBackPressed() {
        if (isFacebookMode) {
            returnToApp()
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