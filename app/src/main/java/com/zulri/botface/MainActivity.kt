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
    private var isExtractingProfile = false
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
    private var loginJustCompleted = false

    private val TAG = "ZulRiBotFace"
    private val PREFS_NAME = "ZulRiBotFacePrefs"
    private val KEY_LOGGED_IN = "isLoggedIn"
    private val KEY_USER_NAME = "userName"
    private val KEY_USER_PHOTO = "userPhoto"

    private val APP_URL = "file:///android_asset/index.html"
    private val FB_LOGIN_URL = "https://m.facebook.com/login/"
    private val FB_HOME_URL = "https://www.facebook.com/"
    private val FB_PROFILE_URL = "https://www.facebook.com/me"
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
                Log.d(TAG, "=== Página: $url ===")
                Log.d(TAG, "Estados: FB=$isFacebookMode Perfil=$isExtractingProfile Grupos=$isExtractingGroups Pub=$isPublishing")

                if (url == null) return

                // 1. Modo login: detectar cuando termina el login
                if (isFacebookMode && !isExtractingProfile && !isExtractingGroups) {
                    handleFacebookLogin(url)
                }

                // 2. Extracción de perfil (después del login)
                if (isExtractingProfile && url.contains("facebook.com")) {
                    extractProfileData(url)
                }

                // 3. Extracción de grupos
                if (isExtractingGroups && url.contains("facebook.com/groups")) {
                    extractGroupsData()
                }

                // 4. Modo publicación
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

    private fun handleFacebookLogin(url: String) {
        if (url.contains("login") || url.contains("checkpoint")) return
        if (!hasFacebookSession()) return

        Log.d(TAG, "✓ Login confirmado por cookies")
        isFacebookMode = false
        loginJustCompleted = true

        // Ir a /me para extraer el nombre de forma confiable
        isExtractingProfile = true
        webView?.loadUrl(FB_PROFILE_URL)
    }

    private fun extractProfileData(url: String) {
        if (!url.contains("facebook.com")) return
        
        val js = """
            (function() {
                var result = { name: '', photo: '', debug: '' };
                try {
                    // Método 1: Buscar el enlace principal al perfil (suele tener el nombre)
                    var profileLinks = document.querySelectorAll('a[href*="/me"], a[href*="profile.php"]');
                    for (var i = 0; i < profileLinks.length; i++) {
                        var text = profileLinks[i].textContent.trim();
                        // Filtrar textos que parezcan nombres (no "Inicio", "Facebook", etc.)
                        if (text && text.length > 2 && text.length < 50 && 
                            !text.match(/^(Inicio|Home|Facebook|Menu|Menú|Buscar|Search|Watch|Videos|Marketplace|Grupos|Groups|Gaming|Notificaciones|Notifications)$/i)) {
                            result.name = text;
                            result.debug += 'Nombre del enlace perfil. ';
                            break;
                        }
                    }
                    
                    // Método 2: Buscar en el título de la página (pero filtrar "Inicio")
                    if (!result.name && document.title) {
                        var title = document.title.split(' - ')[0].trim();
                        if (title && title !== 'Inicio' && title !== 'Home' && title !== 'Facebook' && title.length > 2 && title.length < 50) {
                            result.name = title;
                            result.debug += 'Nombre del título. ';
                        }
                    }
                    
                    // Método 3: Buscar el nombre en la cabecera de la página de perfil
                    if (!result.name) {
                        var nameElements = document.querySelectorAll('h1, [data-visualcompletion="ignore-dynamic"] span, span[dir="auto"]');
                        for (var i = 0; i < nameElements.length; i++) {
                            var text = nameElements[i].textContent.trim();
                            if (text && text.length > 2 && text.length < 50 && 
                                !text.match(/^(Inicio|Home|Facebook|Menu|Menú|Buscar|Search|Watch|Videos|Marketplace|Grupos|Groups|Gaming|Notificaciones|Notifications|Biografía|About|Acerca de|Amigos|Friends|Fotos|Photos)$/i) &&
                                !text.match(/^\d+$/)) {
                                result.name = text;
                                result.debug += 'Nombre de elemento DOM. ';
                                break;
                            }
                        }
                    }
                    
                    // Foto de perfil
                    var photoSelectors = [
                        'img[alt*="profile" i]',
                        'img[alt*="Perfil" i]',
                        'img[alt*="foto de perfil" i]',
                        '[data-imgperflogname="profilepicture"] img',
                        'header img',
                        'a[href*="/me"] img',
                        'a[href*="profile.php"] img'
                    ];
                    for (var i = 0; i < photoSelectors.length; i++) {
                        var el = document.querySelector(photoSelectors[i]);
                        if (el && el.src && el.src.includes('http')) {
                            result.photo = el.src;
                            result.debug += 'Foto encontrada. ';
                            break;
                        }
                    }
                    
                    if (!result.name) result.name = 'Usuario Facebook';
                    result.debug += 'Final: name=' + result.name + ', photo=' + (result.photo ? 'SI' : 'NO');
                    
                } catch(e) {
                    result.debug += 'Error: ' + e.message;
                }
                
                window.AndroidInterface.onProfileData(result.name, result.photo, result.debug);
            })();
        """.trimIndent()

        webView?.postDelayed({
            webView?.evaluateJavascript(js, null)
        }, 4000)
    }

    private fun extractGroupsData() {
        Log.d(TAG, "Ejecutando JS de extracción de grupos...")
        
        val js = """
            (function() {
                var result = { groups: [], debug: '', pageUrl: window.location.href };
                try {
                    result.debug += 'URL: ' + window.location.href + '. ';
                    result.debug += 'Title: ' + document.title + '. ';
                    
                    // Método 1: Buscar enlaces directos a grupos con ID numérico
                    var allLinks = document.querySelectorAll('a');
                    result.debug += 'Total links: ' + allLinks.length + '. ';
                    
                    var seen = {};
                    for (var i = 0; i < allLinks.length; i++) {
                        var href = allLinks[i].getAttribute('href') || '';
                        var match = href.match(/\/groups\/(\d+)/);
                        if (match) {
                            var id = match[1];
                            // Buscar el texto del grupo en el enlace o en su padre
                            var text = (allLinks[i].innerText || allLinks[i].textContent || '').trim().split('\n')[0].trim();
                            if (!text) {
                                // Buscar en elementos hermanos o padres
                                var parent = allLinks[i].parentElement;
                                if (parent) text = (parent.innerText || '').trim().split('\n')[0].trim();
                            }
                            if (text && text.length > 2 && text.length < 100 && !seen[id]) {
                                seen[id] = true;
                                result.groups.push({ id: id, name: text });
                            }
                        }
                    }
                    result.debug += 'Método 1 (links): ' + result.groups.length + ' grupos. ';
                    
                    // Método 2: Buscar elementos con role listitem o data attributes de grupos
                    if (result.groups.length === 0) {
                        var items = document.querySelectorAll('[role="listitem"], [data-visualcompletion="ignore-dynamic"], div[class*="group"]');
                        result.debug += 'Items método 2: ' + items.length + '. ';
                        
                        for (var i = 0; i < items.length; i++) {
                            var link = items[i].querySelector('a[href*="/groups/"]');
                            if (link) {
                                var href = link.getAttribute('href') || '';
                                var match = href.match(/\/groups\/(\d+)/);
                                if (match) {
                                    var id = match[1];
                                    var text = (items[i].innerText || '').trim().split('\n')[0].trim();
                                    if (text && text.length > 2 && text.length < 100 && !seen[id]) {
                                        seen[id] = true;
                                        result.groups.push({ id: id, name: text });
                                    }
                                }
                            }
                        }
                        result.debug += 'Método 2 (items): ' + result.groups.length + ' grupos. ';
                    }
                    
                    // Método 3: Buscar cualquier texto que parezca nombre de grupo cerca de enlaces de grupos
                    if (result.groups.length === 0) {
                        var groupLinks = document.querySelectorAll('a[href*="/groups/"]');
                        result.debug += 'Group links método 3: ' + groupLinks.length + '. ';
                        
                        for (var i = 0; i < groupLinks.length; i++) {
                            var href = groupLinks[i].getAttribute('href') || '';
                            var match = href.match(/\/groups\/(\d+)/);
                            if (match) {
                                var id = match[1];
                                // Buscar texto en el contexto (hasta 3 niveles arriba)
                                var el = groupLinks[i];
                                var text = '';
                                for (var depth = 0; depth < 3 && el; depth++) {
                                    text = (el.innerText || '').trim().split('\n')[0].trim();
                                    if (text && text.length > 2) break;
                                    el = el.parentElement;
                                }
                                if (text && text.length > 2 && text.length < 100 && !seen[id]) {
                                    seen[id] = true;
                                    result.groups.push({ id: id, name: text });
                                }
                            }
                        }
                        result.debug += 'Método 3 (contexto): ' + result.groups.length + ' grupos. ';
                    }
                    
                    result.debug += 'TOTAL: ' + result.groups.length + ' grupos encontrados.';
                    
                } catch(e) {
                    result.debug += 'Error: ' + e.message;
                }
                
                window.AndroidInterface.onGroupsData(JSON.stringify(result.groups), result.debug);
            })();
        """.trimIndent()
        
        webView?.postDelayed({ 
            webView?.evaluateJavascript(js, null)
        }, 6000)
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
        isExtractingProfile = false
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
        fun onProfileData(name: String, photo: String, debug: String) {
            runOnUiThread {
                Log.d(TAG, "Perfil final - Nombre: '$name', Foto: ${if (photo.isNotEmpty()) "SI" else "NO"}, Debug: $debug")
                isExtractingProfile = false
                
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
            runOnUiThread { 
                Log.d(TAG, "Iniciando carga de grupos...")
                isExtractingGroups = true
                isFacebookMode = false  // Importante: evitar que handleFacebookLogin interfiera
                webView?.loadUrl(FB_GROUPS_URL) 
            }
        }

        @JavascriptInterface
        fun onGroupsData(json: String, debug: String) {
            runOnUiThread {
                Log.d(TAG, "Grupos - Debug: $debug")
                isExtractingGroups = false
                try {
                    val arr = JSONArray(json)
                    val enriched = JSONArray()
                    for (i in 0 until arr.length()) {
                        val obj = arr.getJSONObject(i); obj.put("selected", false); enriched.put(obj)
                    }
                    webView?.loadUrl(APP_URL)
                    webView?.postDelayed({
                        webView?.evaluateJavascript(
                            "window.appCallbacks && window.appCallbacks.onGroupsLoaded(${enriched.toString()});", null)
                    }, 1500)
                    Toast.makeText(this@MainActivity, "${arr.length()} grupos encontrados", Toast.LENGTH_LONG).show()
                } catch (e: Exception) {
                    webView?.loadUrl(APP_URL)
                    webView?.postDelayed({
                        webView?.evaluateJavascript("window.appCallbacks && window.appCallbacks.onGroupsLoaded([]);", null)
                    }, 1500)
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
            isFacebookMode || isExtractingProfile || isExtractingGroups -> returnToApp()
            webView?.canGoBack() == true -> webView?.goBack()
            else -> super.onBackPressed()
        }
    }

    override fun onDestroy() {
        webView?.destroy()
        super.onDestroy()
    }
}