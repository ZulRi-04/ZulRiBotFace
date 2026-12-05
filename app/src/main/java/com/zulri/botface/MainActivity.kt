package com.zulri.botface

import android.annotation.SuppressLint
import android.os.Bundle
import android.util.Log
import android.view.View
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
    private var isScrollingGroups = false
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
    private var scrollAttempts = 0
    private var lastGroupCount = 0
    private var maxScrollAttempts = 50

    private val TAG = "ZulRiBotFace"
    private val PREFS_NAME = "ZulRiBotFacePrefs"
    private val KEY_LOGGED_IN = "isLoggedIn"
    private val KEY_USER_NAME = "userName"
    private val KEY_USER_PHOTO = "userPhoto"

    private val APP_URL = "file:///android_asset/index.html"
    private val FB_LOGIN_URL = "https://m.facebook.com/login/"
    private val FB_HOME_URL = "https://m.facebook.com/"
    private val FB_GROUPS_URL = "https://m.facebook.com/bookmarks/groups/"

    private val MOBILE_UA = "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.6099.144 Mobile Safari/537.36"

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        webView = WebView(this)
        setContentView(webView)

        webView?.settings?.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            allowFileAccess = true
            allowContentAccess = true
            loadWithOverviewMode = true
            useWideViewPort = true
            setSupportMultipleWindows(false)
            userAgentString = MOBILE_UA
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
                Log.d(TAG, "URL: $url")
                
                if (url.startsWith("intent://") && url.contains("com.facebook.katana")) return true
                if (url.startsWith("fb://")) return true
                
                return false
            }
            
            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                Log.d(TAG, "=== Página: $url ===")

                if (url == null) return

                // Login
                if (isFacebookMode && !loginHandled && url.contains("facebook.com")) {
                    if (url.contains("login") || url.contains("checkpoint")) return
                    if (hasFacebookSession()) {
                        Log.d(TAG, "✓ Login OK")
                        loginHandled = true
                        isFacebookMode = false
                        
                        // Volver a la app
                        webView?.loadUrl(APP_URL)
                        
                        // Extraer perfil en background
                        webView?.postDelayed({
                            isExtractingProfile = true
                            webView?.loadUrl(FB_HOME_URL)
                        }, 2000)
                    }
                }

                // Extraer perfil
                if (isExtractingProfile && url.contains("facebook.com")) {
                    extractProfile()
                }

                // Scroll de grupos
                if (isScrollingGroups && url.contains("facebook.com")) {
                    startAutoScroll()
                }

                // Publicación
                if (isPublishing) handlePublishingStep(url)
            }
        }

        webView?.webChromeClient = WebChromeClient()

        // Cargar sesión guardada
        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        if (prefs.getBoolean(KEY_LOGGED_IN, false)) {
            val name = prefs.getString(KEY_USER_NAME, "Usuario") ?: "Usuario"
            val photo = prefs.getString(KEY_USER_PHOTO, "") ?: ""
            Log.d(TAG, "Sesión: $name")
            
            webView?.loadUrl(APP_URL)
            webView?.postDelayed({
                webView?.evaluateJavascript(
                    "window.appCallbacks && window.appCallbacks.onAlreadyLoggedIn('$name', '$photo', true);", null)
            }, 1000)
        } else {
            webView?.loadUrl(APP_URL)
        }
    }

    private fun hasFacebookSession(): Boolean {
        val cookies = CookieManager.getInstance().getCookie("https://m.facebook.com") ?: ""
        return cookies.contains("c_user=") && cookies.contains("xs=")
    }

    private fun extractProfile() {
        Log.d(TAG, "Extrayendo perfil...")
        
        webView?.postDelayed({
            val js = """
                (function() {
                    var name = '';
                    var photo = '';
                    
                    // Buscar nombre en enlaces del perfil
                    var links = document.querySelectorAll('a');
                    for (var i = 0; i < links.length; i++) {
                        var href = links[i].getAttribute('href') || '';
                        if (href.includes('/me') || href.includes('profile.php')) {
                            var img = links[i].querySelector('img');
                            if (img && img.alt && img.alt.length > 2 && img.alt.length < 50) {
                                name = img.alt;
                            }
                            if (img && img.src && img.src.includes('scontent')) {
                                photo = img.src;
                            }
                            if (name && photo) break;
                        }
                    }
                    
                    // Si no encontró, buscar en h1, h2
                    if (!name) {
                        var headings = document.querySelectorAll('h1, h2');
                        for (var i = 0; i < headings.length; i++) {
                            var text = headings[i].textContent.trim();
                            if (text.length > 2 && text.length < 50 && !text.match(/^(Inicio|Home|Facebook|Grupos|Groups)$/i)) {
                                name = text;
                                break;
                            }
                        }
                    }
                    
                    // Foto de perfil
                    if (!photo) {
                        var imgs = document.querySelectorAll('img[src*="scontent"]');
                        for (var i = 0; i < imgs.length; i++) {
                            if (imgs[i].src.includes('p50x50') || imgs[i].src.includes('p100x100')) {
                                photo = imgs[i].src;
                                break;
                            }
                        }
                    }
                    
                    if (!name) name = 'Usuario Facebook';
                    
                    window.AndroidInterface.onProfileData(name, photo);
                })();
            """.trimIndent()

            webView?.evaluateJavascript(js, null)
        }, 3000)
    }

    private fun startAutoScroll() {
        Log.d(TAG, "Iniciando scroll...")
        scrollAttempts = 0
        lastGroupCount = 0
        isScrollingGroups = true
        
        webView?.evaluateJavascript(
            "window.appCallbacks && window.appCallbacks.onGroupsLoading(true, 0);", null)
        
        doScrollStep()
    }

    private fun doScrollStep() {
        if (!isScrollingGroups) return
        
        val js = """
            (function() {
                window.scrollTo(0, document.body.scrollHeight);
                var links = document.querySelectorAll('a[href*="/groups/"]');
                var seen = {};
                var count = 0;
                for (var i = 0; i < links.length; i++) {
                    var href = links[i].getAttribute('href') || '';
                    var match = href.match(/\/groups\/(\d+)/);
                    if (match && !seen[match[1]]) {
                        seen[match[1]] = true;
                        count++;
                    }
                }
                return count;
            })();
        """.trimIndent()
        
        webView?.evaluateJavascript(js) { result ->
            val count = result?.replace("\"", "")?.toIntOrNull() ?: 0
            Log.d(TAG, "Scroll #$scrollAttempts - $count grupos")
            
            webView?.evaluateJavascript(
                "window.appCallbacks && window.appCallbacks.onGroupsLoading(true, $count);", null)
            
            scrollAttempts++
            
            if (count == lastGroupCount && scrollAttempts > 3) {
                Log.d(TAG, "Fin scroll. Total: $count")
                isScrollingGroups = false
                extractAllGroups()
            } else if (scrollAttempts >= maxScrollAttempts) {
                Log.d(TAG, "Máximo scrolls. Total: $count")
                isScrollingGroups = false
                extractAllGroups()
            } else {
                lastGroupCount = count
                webView?.postDelayed({ doScrollStep() }, 1500)
            }
        }
    }

    private fun extractAllGroups() {
        Log.d(TAG, "Extrayendo grupos...")
        
        val js = """
            (function() {
                var groups = [];
                var seen = {};
                var links = document.querySelectorAll('a');
                
                for (var i = 0; i < links.length; i++) {
                    var href = links[i].getAttribute('href') || '';
                    var match = href.match(/\/groups\/(\d+)/);
                    if (match) {
                        var id = match[1];
                        var text = '';
                        var el = links[i];
                        
                        for (var depth = 0; depth < 5 && el; depth++) {
                            text = (el.innerText || '').trim().split('\n')[0].trim();
                            if (text && text.length > 2) break;
                            el = el.parentElement;
                        }
                        
                        if (text && text.length > 2 && text.length < 100 && !seen[id]) {
                            var blocked = ['Inicio', 'Home', 'Facebook', 'Grupos', 'Groups', 'Más', 'More', 'Buscar', 'Search'];
                            var isBlocked = false;
                            for (var j = 0; j < blocked.length; j++) {
                                if (text.toLowerCase() === blocked[j].toLowerCase()) { isBlocked = true; break; }
                            }
                            if (!isBlocked) {
                                seen[id] = true;
                                groups.push({ id: id, name: text, selected: false });
                            }
                        }
                    }
                }
                
                window.AndroidInterface.onGroupsData(JSON.stringify(groups));
            })();
        """.trimIndent()

        webView?.evaluateJavascript(js, null)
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
            webView?.loadUrl("https://m.facebook.com/groups/$groupId/")
            return
        }

        publishToCurrentGroup(groupId, groupName)
    }

    private fun publishToCurrentGroup(groupId: String, groupName: String) {
        val js = """
            (function() {
                try {
                    var textarea = document.querySelector('textarea[placeholder*="public"], textarea[placeholder*="Write"], textarea[aria-label*="public"]');
                    if (!textarea) {
                        var buttons = document.querySelectorAll('div[role="button"], span, a');
                        for (var i = 0; i < buttons.length; i++) {
                            var text = (buttons[i].innerText || '').toLowerCase();
                            if (text.includes('crear publicación') || text.includes('write something')) {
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
                    
                    setTimeout(function() {
                        var pubButtons = document.querySelectorAll('div[role="button"], button, span');
                        for (var i = 0; i < pubButtons.length; i++) {
                            var text = (pubButtons[i].innerText || '').toLowerCase();
                            if (text === 'publicar' || text === 'post') {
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
                Log.d(TAG, "Pub en $groupName: $result")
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
                } else {
                    finishPublishing()
                }
            }
        }, 3000)
    }

    private fun scheduleNextPublish() {
        val delay = ((intervalMin + Math.random() * (intervalMax - intervalMin)) * 1000).toLong()
        webView?.postDelayed({
            if (isPublishing) handlePublishingStep(webView?.url)
        }, delay)
    }

    private fun scheduleLongPause() {
        val minutes = (pauseMin + Math.random() * (pauseMax - pauseMin)).toInt()
        val delay = (minutes * 60 * 1000).toLong()
        notifyLongPause(minutes)
        webView?.postDelayed({
            if (isPublishing) handlePublishingStep(webView?.url)
        }, delay)
    }

    private fun finishPublishing() {
        isPublishing = false
        webView?.visibility = View.VISIBLE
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
        webView?.evaluateJavascript(
            "window.appCallbacks && window.appCallbacks.onLongPause($minutes);", null)
    }

    private fun returnToApp() {
        isFacebookMode = false
        isExtractingProfile = false
        isScrollingGroups = false
        loginHandled = false
        webView?.visibility = View.VISIBLE
        webView?.loadUrl(APP_URL)
    }

    private fun saveSession(name: String, photo: String) {
        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        prefs.edit()
            .putBoolean(KEY_LOGGED_IN, true)
            .putString(KEY_USER_NAME, name)
            .putString(KEY_USER_PHOTO, photo)
            .apply()
        Log.d(TAG, "Sesión guardada: $name")
    }

    inner class AndroidBridge {

        @JavascriptInterface
        fun loginFacebook() {
            runOnUiThread { 
                isFacebookMode = true
                loginHandled = false
                webView?.loadUrl(FB_LOGIN_URL) 
            }
        }

        @JavascriptInterface
        fun backToApp() { runOnUiThread { returnToApp() } }

        @JavascriptInterface
        fun logoutFacebook() {
            runOnUiThread {
                CookieManager.getInstance().removeAllCookies(null)
                CookieManager.getInstance().flush()
                getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit()
                    .putBoolean(KEY_LOGGED_IN, false)
                    .putString(KEY_USER_NAME, "")
                    .putString(KEY_USER_PHOTO, "")
                    .apply()
                webView?.loadUrl(APP_URL)
            }
        }

        @JavascriptInterface
        fun onProfileData(name: String, photo: String) {
            runOnUiThread {
                Log.d(TAG, "Perfil: $name, Foto: ${if (photo.isNotEmpty()) "SI" else "NO"}")
                isExtractingProfile = false
                
                saveSession(name, photo)

                webView?.loadUrl(APP_URL)
                webView?.postDelayed({
                    webView?.evaluateJavascript(
                        "window.appCallbacks && window.appCallbacks.onAlreadyLoggedIn('$name', '$photo', true);", null)
                }, 1500)
            }
        }

        @JavascriptInterface
        fun loadGroups() {
            runOnUiThread { 
                Log.d(TAG, "Cargando grupos...")
                isScrollingGroups = false
                isFacebookMode = false
                loginHandled = false
                
                webView?.visibility = View.GONE
                
                webView?.postDelayed({
                    webView?.evaluateJavascript(
                        "window.appCallbacks && window.appCallbacks.onGroupsLoading(true, 0);", null)
                }, 100)
                
                webView?.loadUrl(FB_GROUPS_URL) 
            }
        }

        @JavascriptInterface
        fun onGroupsData(json: String) {
            runOnUiThread {
                Log.d(TAG, "Grupos: $json")
                isScrollingGroups = false
                
                try {
                    val arr = JSONArray(json)
                    
                    webView?.visibility = View.VISIBLE
                    
                    webView?.loadUrl(APP_URL)
                    webView?.postDelayed({
                        webView?.evaluateJavascript(
                            "window.appCallbacks && window.appCallbacks.onGroupsLoaded($json);", null)
                    }, 2000)
                    
                    Toast.makeText(this@MainActivity, "${arr.length()} grupos", Toast.LENGTH_LONG).show()
                } catch (e: Exception) {
                    webView?.visibility = View.VISIBLE
                    webView?.loadUrl(APP_URL)
                    webView?.postDelayed({
                        webView?.evaluateJavascript("window.appCallbacks && window.appCallbacks.onGroupsLoaded([]);", null)
                    }, 2000)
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

                    webView?.visibility = View.VISIBLE
                    webView?.evaluateJavascript(
                        "window.appCallbacks && window.appCallbacks.onPublishStart(${publishQueue.length()});", null)
                    handlePublishingStep(webView?.url)
                } catch (e: Exception) {
                    Log.e(TAG, "Error", e)
                }
            }
        }

        @JavascriptInterface
        fun cancelPublishing() {
            runOnUiThread {
                isPublishing = false
                webView?.visibility = View.VISIBLE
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
            isFacebookMode || isExtractingProfile || isScrollingGroups -> returnToApp()
            webView?.canGoBack() == true -> webView?.goBack()
            else -> super.onBackPressed()
        }
    }

    override fun onDestroy() {
        webView?.destroy()
        super.onDestroy()
    }
}