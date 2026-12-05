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
            userAgentString = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
        }

        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)

        webView?.addJavascriptInterface(AndroidBridge(), "AndroidInterface")

        webView?.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                Log.d(TAG, "=== Página cargada: $url ===")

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
        Log.d(TAG, "✓ Login confirmado por cookies")
        extractUserProfile()
    }

    private fun extractUserProfile() {
        Log.d(TAG, "Extrayendo perfil de usuario...")
        
        val js = """
            (function() {
                var result = { name: '', photo: '', debug: '' };
                try {
                    // Método 1: Buscar en el header de la página de perfil
                    var headerLinks = document.querySelectorAll('a[href*="/profile.php"], a[href*="/me"]');
                    for (var i = 0; i < headerLinks.length; i++) {
                        var img = headerLinks[i].querySelector('img');
                        if (img && img.src) {
                            result.photo = img.src;
                            result.debug += 'Foto desde header link. ';
                            break;
                        }
                    }
                    
                    // Método 2: Buscar imagen con alt que contenga el nombre
                    if (!result.photo) {
                        var allImgs = document.querySelectorAll('img');
                        for (var i = 0; i < allImgs.length; i++) {
                            var alt = allImgs[i].getAttribute('alt') || '';
                            if (alt.includes('profile') || alt.includes('Perfil') || alt.includes('foto de perfil')) {
                                result.photo = allImgs[i].src;
                                result.debug += 'Foto desde alt. ';
                                break;
                            }
                        }
                    }
                    
                    // Método 3: Buscar por data attributes
                    if (!result.photo) {
                        var dataImg = document.querySelector('[data-imgperflogname="profilepicture"] img, [data-testid="profile_picture"] img');
                        if (dataImg && dataImg.src) {
                            result.photo = dataImg.src;
                            result.debug += 'Foto desde data attribute. ';
                        }
                    }
                    
                    // Extraer nombre
                    // Método 1: Del título de la página
                    if (document.title && !document.title.includes('Facebook')) {
                        result.name = document.title.split(' - ')[0].trim();
                        result.debug += 'Nombre del título. ';
                    }
                    
                    // Método 2: De enlaces al perfil
                    if (!result.name) {
                        var profileLinks = document.querySelectorAll('a[href*="profile.php?id="]');
                        for (var i = 0; i < profileLinks.length; i++) {
                            var text = profileLinks[i].textContent.trim();
                            if (text && text.length > 2 && text.length < 50) {
                                result.name = text;
                                result.debug += 'Nombre de enlace perfil. ';
                                break;
                            }
                        }
                    }
                    
                    // Método 3: Del contenido de la página
                    if (!result.name) {
                        var nameElements = document.querySelectorAll('h1, h2, strong');
                        for (var i = 0; i < nameElements.length; i++) {
                            var text = nameElements[i].textContent.trim();
                            if (text && text.length > 2 && text.length < 50 && !text.includes('Facebook')) {
                                result.name = text;
                                result.debug += 'Nombre de h1/h2/strong. ';
                                break;
                            }
                        }
                    }
                    
                    if (!result.name) result.name = 'Usuario Facebook';
                    if (!result.photo) result.debug += 'No se encontró foto. ';
                    
                } catch(e) {
                    result.debug += 'Error: ' + e.message;
                }
                
                window.AndroidInterface.onUserProfileExtracted(result.name, result.photo, result.debug);
            })();
        """.trimIndent()

        webView?.postDelayed({
            webView?.evaluateJavascript(js, null)
        }, 3000)
    }

    private fun extractGroups() {
        isExtractingGroups = false
        Log.d(TAG, "Extrayendo grupos...")
        
        val js = """
            (function() {
                var result = { groups: [], debug: '', html: '' };
                try {
                    // Guardar fragmento del HTML para debug
                    result.html = document.body.innerHTML.substring(0, 500);
                    
                    // Método 1: Enlaces con /groups/ID
                    var links = document.querySelectorAll('a[href*="/groups/"]');
                    result.debug += 'Links encontrados: ' + links.length + '. ';
                    
                    for (var i = 0; i < links.length; i++) {
                        var href = links[i].getAttribute('href') || '';
                        var match = href.match(/\/groups\/(\d+)/);
                        if (match) {
                            var id = match[1];
                            var text = (links[i].innerText || '').trim().split('\n')[0].trim();
                            if (text && text.length > 2 && text.length < 100) {
                                result.groups.push({ id: id, name: text });
                            }
                        }
                    }
                    
                    // Método 2: Elementos con role="listitem"
                    if (result.groups.length === 0) {
                        var listItems = document.querySelectorAll('[role="listitem"]');
                        result.debug += 'List items: ' + listItems.length + '. ';
                        
                        for (var i = 0; i < listItems.length; i++) {
                            var nameEl = listItems[i].querySelector('span, strong, div');
                            if (nameEl && nameEl.textContent) {
                                var name = nameEl.textContent.trim();
                                if (name && name.length > 2 && name.length < 100) {
                                    result.groups.push({ id: 'g' + i, name: name });
                                }
                            }
                        }
                    }
                    
                    // Método 3: Buscar cualquier elemento que parezca un grupo
                    if (result.groups.length === 0) {
                        var allElements = document.querySelectorAll('div, span, a');
                        result.debug += 'Total elementos: ' + allElements.length + '. ';
                        
                        for (var i = 0; i < Math.min(allElements.length, 1000); i++) {
                            var el = allElements[i];
                            var text = (el.textContent || '').trim();
                            var href = el.getAttribute('href') || '';
                            
                            if (href.includes('/groups/') && text.length > 2 && text.length < 100) {
                                var match = href.match(/\/groups\/(\d+)/);
                                if (match) {
                                    result.groups.push({ id: match[1], name: text });
                                }
                            }
                        }
                    }
                    
                    result.debug += 'Grupos encontrados: ' + result.groups.length + '. ';
                    
                } catch(e) {
                    result.debug += 'Error: ' + e.message;
                }
                
                window.AndroidInterface.onGroupsExtracted(JSON.stringify(result.groups), result.debug, result.html);
            })();
        """.trimIndent()
        
        webView?.postDelayed({ webView?.evaluateJavascript(js, null) }, 5000)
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
            webView?.loadUrl("https://www.facebook.com/groups/$groupId/")
            return
        }

        publishToCurrentGroup(groupId, groupName)
    }

    private fun publishToCurrentGroup(groupId: String, groupName: String) {
        val js = """
            (function() {
                try {
                    var textarea = document.querySelector('textarea[placeholder*="public"], textarea[placeholder*="Write"], textarea[aria-label*="public"], div[contenteditable="true"][role="textbox"]');
                    if (!textarea) {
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
                Log.d(TAG, "Publicación en $groupName: $result")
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
        Log.d(TAG, "Siguiente en ${delay}ms")
        webView?.postDelayed({
            if (isPublishing) handlePublishingStep(webView?.url)
        }, delay)
    }

    private fun scheduleLongPause() {
        val minutes = (pauseMin + Math.random() * (pauseMax - pauseMin)).toInt()
        val delay = (minutes * 60 * 1000).toLong()
        Log.d(TAG, "Pausa de $minutes min")
        notifyLongPause(minutes)
        webView?.postDelayed({
            if (isPublishing) handlePublishingStep(webView?.url)
        }, delay)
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
        fun onUserProfileExtracted(name: String, photo: String, debug: String) {
            runOnUiThread {
                Log.d(TAG, "Perfil - Nombre: $name, Foto: $photo, Debug: $debug")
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
        fun onGroupsExtracted(json: String, debug: String, html: String) {
            runOnUiThread {
                Log.d(TAG, "Grupos - Debug: $debug")
                Log.d(TAG, "HTML fragment: $html")
                try {
                    val arr = JSONArray(json)
                    val enriched = JSONArray()
                    for (i in 0 until arr.length()) {
                        val obj = arr.getJSONObject(i); obj.put("selected", false); enriched.put(obj)
                    }
                    webView?.evaluateJavascript(
                        "window.appCallbacks && window.appCallbacks.onGroupsLoaded(${enriched.toString()});", null)
                    Toast.makeText(this@MainActivity, "${arr.length()} grupos encontrados", Toast.LENGTH_LONG).show()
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
                    Log.e(TAG, "Error inicio publicación", e)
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