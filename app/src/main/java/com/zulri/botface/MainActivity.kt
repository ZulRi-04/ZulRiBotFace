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
    private var isPublishing = false
    private var publishQueue: JSONArray = JSONArray()
    private var publishIndex = 0
    private var publishText = ""
    private var publishSuccess = 0
    private var publishFail = 0
    private var pauseAfterGroups = 10
    private var intervalMin = 5
    private var intervalMax = 20
    private var pauseMin = 10
    private var pauseMax = 30

    private val TAG = "ZulRiBotFace"
    private val PREFS_NAME = "ZulRiBotFacePrefs"
    private val KEY_LOGGED_IN = "isLoggedIn"
    private val KEY_USER_NAME = "userName"
    private val KEY_USER_PHOTO = "userPhoto"

    private val APP_URL = "file:///android_asset/index.html"
    private val FB_LOGIN_URL = "https://m.facebook.com/login/"
    private val FB_HOME_URL = "https://www.facebook.com/"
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
            userAgentString = "Mozilla/5.0 (Linux; Android 10; SM-G960F) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
        }

        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)

        webView?.addJavascriptInterface(AndroidBridge(), "AndroidInterface")

        webView?.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                Log.d(TAG, "Página: $url")

                if (isFacebookMode && url != null) handleFacebookPage(url)
                if (isExtractingGroups && url != null && url.contains("facebook.com")) extractGroups()
                if (isPublishing) handlePublishingStep(url)
            }
        }

        webView?.webChromeClient = WebChromeClient()

        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        if (prefs.getBoolean(KEY_LOGGED_IN, false)) {
            webView?.loadUrl(APP_URL)
            webView?.postDelayed({
                val name = prefs.getString(KEY_USER_NAME, "Usuario") ?: "Usuario"
                val photo = prefs.getString(KEY_USER_PHOTO, "") ?: ""
                webView?.evaluateJavascript(
                    "window.appCallbacks && window.appCallbacks.onAlreadyLoggedIn('$name', '$photo', true);", null)
            }, 1200)
        } else {
            webView?.loadUrl(APP_URL)
        }
    }

    private fun hasFacebookSession(): Boolean {
        val cookies = CookieManager.getInstance().getCookie("https://www.facebook.com") ?: return false
        return cookies.contains("c_user=") && cookies.contains("xs=")
    }

    private fun handleFacebookPage(url: String) {
        if (url.contains("login") || url.contains("checkpoint")) return
        if (!hasFacebookSession()) return

        isFacebookMode = false
        Log.d(TAG, "Login confirmado")

        // Extraer nombre y foto del usuario
        extractUserProfile()
    }

    private fun extractUserProfile() {
        val js = """
            (function() {
                var name = '';
                var photo = '';
                try {
                    // Intentar múltiples selectores para el nombre
                    var nameSelectors = [
                        'header h1 span',
                        '[data-pagelet="ProfileTilesFeed_0"] a span',
                        '[href*="/profile.php"] span',
                        'span[dir="auto"]',
                        '.userEntityName'
                    ];
                    for (var i = 0; i < nameSelectors.length; i++) {
                        var el = document.querySelector(nameSelectors[i]);
                        if (el && el.textContent && el.textContent.trim().length > 1) {
                            name = el.textContent.trim();
                            break;
                        }
                    }
                    // Foto de perfil
                    var photoSelectors = [
                        'img[alt*="profile" i]',
                        'img[alt*="Perfil" i]',
                        '[data-imgperflogname="profilepicture"] img',
                        'header img'
                    ];
                    for (var i = 0; i < photoSelectors.length; i++) {
                        var el = document.querySelector(photoSelectors[i]);
                        if (el && el.src) {
                            photo = el.src;
                            break;
                        }
                    }
                } catch(e) {}
                window.AndroidInterface.onUserProfileExtracted(name || 'Usuario Facebook', photo);
            })();
        """.trimIndent()

        webView?.postDelayed({
            webView?.evaluateJavascript(js, null)
        }, 2000)
    }

    private fun extractGroups() {
        isExtractingGroups = false
        val js = """
            (function() {
                try {
                    var groups = [];
                    var seen = {};
                    // Método 1: enlaces con /groups/ID
                    var links = document.querySelectorAll('a[href*="/groups/"]');
                    for (var i = 0; i < links.length; i++) {
                        var href = links[i].getAttribute('href') || '';
                        var match = href.match(/\/groups\/(\d+)/);
                        if (match) {
                            var id = match[1];
                            var text = (links[i].innerText || '').trim().split('\n')[0].trim();
                            if (text && text.length > 2 && text.length < 100 && !seen[id]) {
                                seen[id] = true;
                                groups.push({ id: id, name: text });
                            }
                        }
                    }
                    // Método 2: elementos de lista
                    if (groups.length === 0) {
                        var items = document.querySelectorAll('div[role="listitem"], [data-visualcompletion="ignore-dynamic"]');
                        for (var i = 0; i < items.length; i++) {
                            var nameEl = items[i].querySelector('span[dir="auto"], div[dir="auto"], strong');
                            if (nameEl && nameEl.textContent) {
                                var name = nameEl.textContent.trim();
                                if (name && name.length > 2 && !seen[name]) {
                                    seen[name] = true;
                                    groups.push({ id: 'g' + i, name: name });
                                }
                            }
                        }
                    }
                    window.AndroidInterface.onGroupsExtracted(JSON.stringify(groups));
                } catch(e) {
                    window.AndroidInterface.onGroupsExtracted('[]');
                }
            })();
        """.trimIndent()
        webView?.postDelayed({ webView?.evaluateJavascript(js, null) }, 4000)
    }

    private fun handlePublishingStep(url: String?) {
        if (publishIndex >= publishQueue.length()) {
            finishPublishing()
            return
        }

        val currentGroup = publishQueue.getJSONObject(publishIndex)
        val groupId = currentGroup.getString("id")
        val groupName = currentGroup.getString("name")

        if (url == null || !url.contains(groupId)) {
            // Navegar al grupo
            webView?.loadUrl("https://www.facebook.com/groups/$groupId/")
            return
        }

        // Ya estamos en el grupo, intentar publicar
        publishToCurrentGroup(groupId, groupName)
    }

    private fun publishToCurrentGroup(groupId: String, groupName: String) {
        val js = """
            (function() {
                try {
                    // Buscar el textarea de crear publicación
                    var textarea = document.querySelector('textarea[placeholder*="public"], textarea[placeholder*="Write"], textarea[aria-label*="public"], div[contenteditable="true"][role="textbox"]');
                    if (!textarea) {
                        // Intentar hacer click en "Crear publicación"
                        var buttons = document.querySelectorAll('div[role="button"], span, a');
                        for (var i = 0; i < buttons.length; i++) {
                            var text = (buttons[i].innerText || '').toLowerCase();
                            if (text.includes('crear publicación') || text.includes('write something') || text.includes('qué estás pensando')) {
                                buttons[i].click();
                                return 'CLICKED_CREATE';
                            }
                        }
                        return 'NO_TEXTAREA';
                    }
                    textarea.focus();
                    textarea.value = ${JSONObject.quote(publishText)};
                    textarea.dispatchEvent(new Event('input', { bubbles: true }));
                    textarea.dispatchEvent(new Event('change', { bubbles: true }));
                    
                    // Buscar botón Publicar
                    setTimeout(function() {
                        var pubButtons = document.querySelectorAll('div[role="button"], button, span');
                        for (var i = 0; i < pubButtons.length; i++) {
                            var text = (pubButtons[i].innerText || '').toLowerCase();
                            if (text === 'publicar' || text === 'post' || text === 'publicar ahora') {
                                pubButtons[i].click();
                                return 'PUBLISHED';
                            }
                        }
                    }, 1000);
                    return 'TEXT_ENTERED';
                } catch(e) {
                    return 'ERROR: ' + e.message;
                }
            })();
        """.trimIndent()

        webView?.postDelayed({
            webView?.evaluateJavascript(js) { result ->
                Log.d(TAG, "Resultado publicación en $groupName: $result")
                if (result != null && (result.contains("PUBLISHED") || result.contains("TEXT_ENTERED"))) {
                    publishSuccess++
                    notifyProgress(publishIndex + 1, publishQueue.length(), groupName, true)
                } else {
                    publishFail++
                    notifyProgress(publishIndex + 1, publishQueue.length(), groupName, false)
                }
                publishIndex++

                // Verificar si toca pausa larga
                if (publishIndex > 0 && publishIndex % pauseAfterGroups == 0 && publishIndex < publishQueue.length()) {
                    scheduleLongPause()
                } else if (publishIndex < publishQueue.length()) {
                    scheduleNextPublish()
                } else {
                    finishPublishing()
                }
            }
        }, 3000)
    }

    private fun scheduleNextPublish() {
        val delay = ((intervalMin + Math.random() * (intervalMax - intervalMin)) * 1000).toLong()
        Log.d(TAG, "Siguiente publicación en ${delay}ms")
        webView?.postDelayed({
            if (isPublishing) handlePublishingStep(webView?.url)
        }, delay)
    }

    private fun scheduleLongPause() {
        val minutes = (pauseMin + Math.random() * (pauseMax - pauseMin)).toInt()
        val delay = (minutes * 60 * 1000).toLong()
        Log.d(TAG, "Pausa larga de $minutes minutos")
        notifyLongPause(minutes)
        webView?.postDelayed({
            if (isPublishing) handlePublishingStep(webView?.url)
        }, delay)
    }

    private fun finishPublishing() {
        isPublishing = false
        webView?.evaluateJavascript(
            "window.appCallbacks && window.appCallbacks.onPublishComplete($publishSuccess, $publishFail);", null)
        Toast.makeText(this, "Publicación completada: $publishSuccess éxitos, $publishFail fallos", Toast.LENGTH_LONG).show()
    }

    private fun notifyProgress(current: Int, total: Int, groupName: String, success: Boolean) {
        val ok = if (success) "true" else "false"
        webView?.evaluateJavascript(
            "window.appCallbacks && window.appCallbacks.onPublishProgress($current, $total, '${groupName.replace("'", "\\'")}', $ok);", null)
    }

    private fun notifyLongPause(minutes: Int) {
        webView?.evaluateJavascript(
            "window.appCallbacks && window.appCallbacks.onLongPause($minutes);", null)
    }

    private fun returnToApp() {
        isFacebookMode = false
        isExtractingGroups = false
        webView?.loadUrl(APP_URL)
    }

    inner class AndroidBridge {

        @JavascriptInterface
        fun loginFacebook() {
            runOnUiThread { isFacebookMode = true; webView?.loadUrl(FB_LOGIN_URL) }
        }

        @JavascriptInterface
        fun backToApp() { runOnUiThread { returnToApp() } }

        @JavascriptInterface
        fun logoutFacebook() {
            runOnUiThread {
                CookieManager.getInstance().removeAllCookies(null)
                CookieManager.getInstance().flush()
                getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit()
                    .putBoolean(KEY_LOGGED_IN, false).putString(KEY_USER_NAME, "").putString(KEY_USER_PHOTO, "").apply()
                webView?.loadUrl(APP_URL)
            }
        }

        @JavascriptInterface
        fun onUserProfileExtracted(name: String, photo: String) {
            runOnUiThread {
                Log.d(TAG, "Usuario: $name, Foto: $photo")
                val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
                prefs.edit()
                    .putBoolean(KEY_LOGGED_IN, true)
                    .putString(KEY_USER_NAME, name)
                    .putString(KEY_USER_PHOTO, photo)
                    .apply()

                webView?.loadUrl(APP_URL)
                webView?.postDelayed({
                    webView?.evaluateJavascript(
                        "window.appCallbacks && window.appCallbacks.onAlreadyLoggedIn('$name', '$photo', true);", null)
                }, 1500)
            }
        }

        @JavascriptInterface
        fun loadGroups() {
            runOnUiThread { isExtractingGroups = true; webView?.loadUrl(FB_GROUPS_URL) }
        }

        @JavascriptInterface
        fun onGroupsExtracted(json: String) {
            runOnUiThread {
                try {
                    val arr = JSONArray(json)
                    val enriched = JSONArray()
                    for (i in 0 until arr.length()) {
                        val obj = arr.getJSONObject(i); obj.put("selected", false); enriched.put(obj)
                    }
                    webView?.evaluateJavascript(
                        "window.appCallbacks && window.appCallbacks.onGroupsLoaded(${enriched.toString()});", null)
                    Toast.makeText(this@MainActivity, "✓ ${arr.length()} grupos encontrados", Toast.LENGTH_LONG).show()
                } catch (e: Exception) {
                    webView?.evaluateJavascript("window.appCallbacks && window.appCallbacks.onGroupsLoaded([]);", null)
                }
            }
        }

        @JavascriptInterface
        fun startPublishing(text: String, groupIdsJson: String, settingsJson: String) {
            runOnUiThread {
                try {
                    publishText = text
                    publishQueue = JSONArray(groupIdsJson)
                    val settings = JSONObject(settingsJson)
                    intervalMin = settings.optInt("intervalMin", 5)
                    intervalMax = settings.optInt("intervalMax", 20)
                    pauseAfterGroups = settings.optInt("pauseAfterGroups", 10)
                    pauseMin = settings.optInt("pauseMin", 10)
                    pauseMax = settings.optInt("pauseMax", 30)
                    publishIndex = 0
                    publishSuccess = 0
                    publishFail = 0
                    isPublishing = true

                    webView?.evaluateJavascript(
                        "window.appCallbacks && window.appCallbacks.onPublishStart(${publishQueue.length()});", null)
                    handlePublishingStep(webView?.url)
                } catch (e: Exception) {
                    Log.e(TAG, "Error al iniciar publicación", e)
                }
            }
        }

        @JavascriptInterface
        fun cancelPublishing() {
            runOnUiThread {
                isPublishing = false
                webView?.evaluateJavascript(
                    "window.appCallbacks && window.appCallbacks.onPublishComplete($publishSuccess, $publishFail);", null)
            }
        }

        @JavascriptInterface
        fun captchaResolved() {}

        @JavascriptInterface
        fun selectFiles() {}
    }

    override fun onBackPressed() {
        when {
            isFacebookMode || isExtractingGroups -> returnToApp()
            webView?.canGoBack() == true -> webView?.goBack()
            else -> super.onBackPressed()
        }
    }

    override fun onDestroy() {
        webView?.destroy()
        super.onDestroy()
    }
}