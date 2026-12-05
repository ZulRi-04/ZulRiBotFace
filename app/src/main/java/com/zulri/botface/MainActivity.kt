package com.zulri.botface

import android.annotation.SuppressLint
import android.os.Bundle
import android.util.Log
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONArray
import org.json.JSONObject

class MainActivity : AppCompatActivity() {

    private var webView: WebView? = null
    private var isFacebookMode = false
    private var loginHandled = false
    private var isExtractingProfile = false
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
    private var useDesktopFacebook = false

    private val TAG = "ZulRiBotFace"
    private val PREFS_NAME = "ZulRiBotFacePrefs"
    private val KEY_LOGGED_IN = "isLoggedIn"
    private val KEY_USER_NAME = "userName"
    private val KEY_USER_PHOTO = "userPhoto"
    private val KEY_USE_DESKTOP = "useDesktop"

    private val APP_URL = "file:///android_asset/index.html"
    private val FB_LOGIN_MOBILE = "https://m.facebook.com/login/"
    private val FB_LOGIN_DESKTOP = "https://www.facebook.com/login/"
    private val FB_HOME_MOBILE = "https://m.facebook.com/"
    private val FB_HOME_DESKTOP = "https://www.facebook.com/"
    private val FB_GROUPS_MOBILE = "https://m.facebook.com/groups/?category=your_groups"
    private val FB_GROUPS_DESKTOP = "https://www.facebook.com/groups/?category=your_groups"

    private val MOBILE_UA = "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.6099.144 Mobile Safari/537.36"
    private val DESKTOP_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        useDesktopFacebook = prefs.getBoolean(KEY_USE_DESKTOP, false)

        webView = WebView(this)
        setContentView(webView)

        val currentUA = if (useDesktopFacebook) DESKTOP_UA else MOBILE_UA

        webView?.settings?.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            allowFileAccess = true
            allowContentAccess = true
            loadWithOverviewMode = true
            useWideViewPort = true
            setSupportMultipleWindows(false)
            userAgentString = currentUA
            saveFormData = true
            cacheMode = WebSettings.LOAD_DEFAULT
        }

        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        cookieManager.setAcceptThirdPartyCookies(webView, true)

        webView?.addJavascriptInterface(AndroidBridge(), "AndroidInterface")

        webView?.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val url = request?.url?.toString() ?: return false
                Log.d(TAG, "URL interceptada: $url")

                // Bloquear intents de Facebook app
                if (url.startsWith("intent://") && url.contains("com.facebook.katana")) return true
                if (url.startsWith("fb://")) return true

                // Si estamos en modo grupos y el usuario toca un grupo, capturar sin navegar
                if (url.contains("/groups/") && url.contains("facebook.com") && !url.contains("category=")) {
                    Log.d(TAG, "Grupo tocado: $url")
                    // Extraer ID del grupo
                    val idMatch = Regex("/groups/(\\d+)").find(url)
                    val groupId = idMatch?.groupValues?.get(1) ?: return true

                    // Capturar título de la página (nombre del grupo)
                    val js = """
                        (function() {
                            var title = document.title || '';
                            var h1 = '';
                            var h1El = document.querySelector('h1');
                            if (h1El) h1 = h1El.textContent.trim();
                            return JSON.stringify({ title: title, h1: h1 });
                        })();
                    """.trimIndent()

                    webView?.evaluateJavascript(js) { result ->
                        var name = "Grupo $groupId"
                        try {
                            val clean = result?.trim()?.trim('"')?.replace("\\\"", "\"") ?: "{}"
                            val obj = JSONObject(clean)
                            val title = obj.optString("title", "")
                            val h1 = obj.optString("h1", "")

                            val candidates = listOf(h1, title)
                            for (c in candidates) {
                                val trimmed = c.trim()
                                if (trimmed.length > 3 && trimmed.length < 120 &&
                                    !trimmed.equals("Facebook", ignoreCase = true)) {
                                    name = trimmed
                                    break
                                }
                            }
                        } catch (e: Exception) {
                            Log.e(TAG, "Error capturando título", e)
                        }

                        Log.d(TAG, "Grupo capturado: ID=$groupId, Nombre=$name, URL=$url")

                        // Enviar a la app
                        runOnUiThread {
                            webView?.evaluateJavascript(
                                "window.appCallbacks && window.appCallbacks.onGroupCaptured('$groupId', '$name', '$url');",
                                null
                            )
                        }
                    }

                    return true // Prevenir navegación
                }

                return false
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                Log.d(TAG, "=== Página: $url ===")
                if (url == null) return

                if (isFacebookMode && !loginHandled && url.contains("facebook.com")) {
                    if (url.contains("login") || url.contains("checkpoint")) return
                    if (hasFacebookSession()) {
                        Log.d(TAG, "✓ Login OK")
                        loginHandled = true
                        isFacebookMode = false
                        webView?.loadUrl(APP_URL)
                        webView?.postDelayed({
                            isExtractingProfile = true
                            webView?.loadUrl(getHomeUrl())
                        }, 2000)
                    }
                }

                if (isExtractingProfile && url.contains("facebook.com")) {
                    extractProfile()
                }

                if (isPublishing) handlePublishingStep(url)
            }
        }

        webView?.webChromeClient = WebChromeClient()

        if (prefs.getBoolean(KEY_LOGGED_IN, false)) {
            val name = prefs.getString(KEY_USER_NAME, "Usuario") ?: "Usuario"
            val photo = prefs.getString(KEY_USER_PHOTO, "") ?: ""
            webView?.loadUrl(APP_URL)
            webView?.postDelayed({
                webView?.evaluateJavascript(
                    "window.appCallbacks && window.appCallbacks.onAlreadyLoggedIn('$name', '$photo', true);", null)
            }, 1000)
        } else {
            webView?.loadUrl(APP_URL)
        }
    }

    private fun getLoginUrl() = if (useDesktopFacebook) FB_LOGIN_DESKTOP else FB_LOGIN_MOBILE
    private fun getHomeUrl() = if (useDesktopFacebook) FB_HOME_DESKTOP else FB_HOME_MOBILE
    private fun getGroupsUrl() = if (useDesktopFacebook) FB_GROUPS_DESKTOP else FB_GROUPS_MOBILE

    private fun hasFacebookSession(): Boolean {
        val mobileCookies = CookieManager.getInstance().getCookie("https://m.facebook.com") ?: ""
        val desktopCookies = CookieManager.getInstance().getCookie("https://www.facebook.com") ?: ""
        val allCookies = mobileCookies + ";" + desktopCookies
        return allCookies.contains("c_user=") && allCookies.contains("xs=")
    }

    private fun extractProfile() {
        webView?.postDelayed({
            val js = """
                (function() {
                    var result = { name: '', photo: '', isBlocked: false };
                    var bodyText = document.body.innerText || '';
                    
                    if (bodyText.includes('navegador no es compatible') || 
                        bodyText.includes('browser is not supported')) {
                        result.isBlocked = true;
                        result.name = 'BLOQUEADO';
                        window.AndroidInterface.onProfileData(result.name, '', 'Facebook bloqueó WebView');
                        return;
                    }
                    
                    function isBadName(t) {
                        if (!t) return true;
                        var l = t.toLowerCase();
                        if (l.includes('zulri') || l.includes('bot') || l.includes('face')) return true;
                        if (l === 'inicio' || l === 'home' || l === 'facebook' || l === 'grupos' || l === 'groups') return true;
                        return false;
                    }
                    
                    var links = document.querySelectorAll('a');
                    for (var i = 0; i < links.length; i++) {
                        var href = links[i].getAttribute('href') || '';
                        if (href.includes('/me') || href.includes('profile.php')) {
                            var img = links[i].querySelector('img');
                            if (img && img.alt && img.alt.length > 2 && img.alt.length < 50 && !isBadName(img.alt)) result.name = img.alt;
                            if (img && img.src && img.src.includes('scontent')) result.photo = img.src;
                            if (result.name && result.photo) break;
                        }
                    }
                    
                    if (!result.name) {
                        var headings = document.querySelectorAll('h1, h2');
                        for (var i = 0; i < headings.length; i++) {
                            var text = headings[i].textContent.trim();
                            if (text.length > 2 && text.length < 50 && !isBadName(text)) { result.name = text; break; }
                        }
                    }
                    
                    if (!result.photo) {
                        var imgs = document.querySelectorAll('img[src*="scontent"]');
                        for (var i = 0; i < imgs.length; i++) {
                            if (imgs[i].src.includes('p50x50') || imgs[i].src.includes('p100x100')) { result.photo = imgs[i].src; break; }
                        }
                    }
                    
                    if (!result.name) result.name = 'Usuario Facebook';
                    window.AndroidInterface.onProfileData(result.name, result.photo, '');
                })();
            """.trimIndent()
            webView?.evaluateJavascript(js, null)
        }, 3000)
    }

    private fun handlePublishingStep(url: String?) {
        if (publishIndex >= publishQueue.length()) { finishPublishing(); return }
        val currentGroup = publishQueue.getJSONObject(publishIndex)
        val groupUrl = currentGroup.getString("url")
        val groupName = currentGroup.getString("name")

        if (url == null || !url.contains(groupUrl.substringAfterLast("groups/").substringBefore("/"))) {
            webView?.loadUrl(groupUrl)
            return
        }
        publishToCurrentGroup(groupName)
    }

    private fun publishToCurrentGroup(groupName: String) {
        val js = """
            (function() {
                try {
                    var textarea = document.querySelector('textarea[placeholder*="public"], textarea[placeholder*="Write"], textarea[aria-label*="public"], div[contenteditable="true"][role="textbox"]');
                    if (!textarea) {
                        var buttons = document.querySelectorAll('div[role="button"], span, a');
                        for (var i = 0; i < buttons.length; i++) {
                            var text = (buttons[i].innerText || '').toLowerCase();
                            if (text.includes('crear publicación') || text.includes('write something') || text.includes('qué estás pensando')) {
                                buttons[i].click(); return 'CLICKED_CREATE';
                            }
                        }
                        return 'NO_TEXTAREA';
                    }
                    textarea.focus();
                    textarea.value = ${JSONObject.quote(publishText)};
                    textarea.dispatchEvent(new Event('input', { bubbles: true }));
                    textarea.dispatchEvent(new Event('change', { bubbles: true }));
                    setTimeout(function() {
                        var pubButtons = document.querySelectorAll('div[role="button"], button, span');
                        for (var i = 0; i < pubButtons.length; i++) {
                            var text = (pubButtons[i].innerText || '').toLowerCase();
                            if (text === 'publicar' || text === 'post') { pubButtons[i].click(); return 'PUBLISHED'; }
                        }
                    }, 1000);
                    return 'TEXT_ENTERED';
                } catch(e) { return 'ERROR: ' + e.message; }
            })();
        """.trimIndent()

        webView?.postDelayed({
            webView?.evaluateJavascript(js) { result ->
                if (result != null && (result.contains("PUBLISHED") || result.contains("TEXT_ENTERED"))) {
                    publishSuccess++
                    notifyProgress(publishIndex + 1, publishQueue.length(), groupName, true)
                } else {
                    publishFail++
                    notifyProgress(publishIndex + 1, publishQueue.length(), groupName, false)
                }
                publishIndex++
                if (publishIndex > 0 && publishIndex % pauseAfterGroups == 0 && publishIndex < publishQueue.length()) {
                    scheduleLongPause()
                } else if (publishIndex < publishQueue.length()) {
                    scheduleNextPublish()
                } else { finishPublishing() }
            }
        }, 3000)
    }

    private fun scheduleNextPublish() {
        val delay = ((intervalMin + Math.random() * (intervalMax - intervalMin)) * 1000).toLong()
        webView?.postDelayed({ if (isPublishing) handlePublishingStep(webView?.url) }, delay)
    }

    private fun scheduleLongPause() {
        val minutes = (pauseMin + Math.random() * (pauseMax - pauseMin)).toInt()
        val delay = (minutes * 60 * 1000).toLong()
        notifyLongPause(minutes)
        webView?.postDelayed({ if (isPublishing) handlePublishingStep(webView?.url) }, delay)
    }

    private fun finishPublishing() {
        isPublishing = false
        webView?.evaluateJavascript(
            "window.appCallbacks && window.appCallbacks.onPublishComplete($publishSuccess, $publishFail);", null)
        Toast.makeText(this, "Completado: $publishSuccess éxitos, $publishFail fallos", Toast.LENGTH_LONG).show()
    }

    private fun notifyProgress(current: Int, total: Int, groupName: String, success: Boolean) {
        val ok = if (success) "true" else "false"
        webView?.evaluateJavascript(
            "window.appCallbacks && window.appCallbacks.onPublishProgress($current, $total, '${groupName.replace("'", "\\'")}', $ok);", null)
    }

    private fun notifyLongPause(minutes: Int) {
        webView?.evaluateJavascript("window.appCallbacks && window.appCallbacks.onLongPause($minutes);", null)
    }

    private fun returnToApp() {
        isFacebookMode = false
        isExtractingProfile = false
        loginHandled = false
        webView?.loadUrl(APP_URL)
    }

    private fun saveSession(name: String, photo: String) {
        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        prefs.edit().putBoolean(KEY_LOGGED_IN, true).putString(KEY_USER_NAME, name).putString(KEY_USER_PHOTO, photo).apply()
    }

    inner class AndroidBridge {

        @JavascriptInterface
        fun loginFacebook() {
            runOnUiThread { isFacebookMode = true; loginHandled = false; webView?.loadUrl(getLoginUrl()) }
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
        fun onProfileData(name: String, photo: String, debug: String) {
            runOnUiThread {
                Log.d(TAG, "Perfil: $name, Debug: $debug")
                isExtractingProfile = false
                
                if (name == "BLOQUEADO" || debug.contains("bloqueó")) {
                    if (!useDesktopFacebook) {
                        Log.d(TAG, "Facebook bloqueó mobile, cambiando a desktop...")
                        useDesktopFacebook = true
                        getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit()
                            .putBoolean(KEY_USE_DESKTOP, true).apply()
                        webView?.settings?.userAgentString = DESKTOP_UA
                        Toast.makeText(this@MainActivity, "Facebook bloqueó móvil. Usando desktop...", Toast.LENGTH_LONG).show()
                        webView?.loadUrl(FB_HOME_DESKTOP)
                        isExtractingProfile = true
                        return@runOnUiThread
                    } else {
                        Toast.makeText(this@MainActivity, "Facebook bloquea WebViews.", Toast.LENGTH_LONG).show()
                    }
                }
                
                saveSession(name, photo)
                webView?.loadUrl(APP_URL)
                webView?.postDelayed({
                    webView?.evaluateJavascript(
                        "window.appCallbacks && window.appCallbacks.onAlreadyLoggedIn('$name', '$photo', true);", null)
                }, 1500)
            }
        }

        @JavascriptInterface
        fun showFacebookGroups() {
            runOnUiThread {
                Log.d(TAG, "Mostrando grupos de Facebook")
                webView?.loadUrl(getGroupsUrl())
            }
        }

        @JavascriptInterface
        fun hideFacebookGroups() {
            runOnUiThread {
                Log.d(TAG, "Ocultando grupos de Facebook")
                webView?.loadUrl(APP_URL)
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
                    publishIndex = 0; publishSuccess = 0; publishFail = 0
                    isPublishing = true
                    webView?.evaluateJavascript(
                        "window.appCallbacks && window.appCallbacks.onPublishStart(${publishQueue.length()});", null)
                    handlePublishingStep(webView?.url)
                } catch (e: Exception) { Log.e(TAG, "Error", e) }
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
            isFacebookMode || isExtractingProfile -> returnToApp()
            webView?.canGoBack() == true -> webView?.goBack()
            else -> super.onBackPressed()
        }
    }

    override fun onDestroy() { webView?.destroy(); super.onDestroy() }
}