package com.zulri.botface

import android.annotation.SuppressLint
import android.graphics.Color
import android.os.Bundle
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONArray
import org.json.JSONObject

class MainActivity : AppCompatActivity() {

    private var mainWebView: WebView? = null
    private var groupsWebView: WebView? = null
    private var groupsContainer: FrameLayout? = null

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
    private var useDesktopFacebook = true
    private var isAddingGroupsToList = false

    private val TAG = "ZulRiBotFace"
    private val PREFS_NAME = "ZulRiBotFacePrefs"
    private val KEY_LOGGED_IN = "isLoggedIn"
    private val KEY_USER_NAME = "userName"
    private val KEY_USER_PHOTO = "userPhoto"

    private val APP_URL = "file:///android_asset/index.html"
    private val FB_LOGIN_URL = "https://www.facebook.com/login/"
    private val FB_HOME_URL = "https://www.facebook.com/"
    private val FB_GROUPS_URL = "https://www.facebook.com/groups/?category=your_groups"

    private val DESKTOP_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        // Layout raíz
        val rootLayout = FrameLayout(this)
        rootLayout.layoutParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        )

        // WebView principal (para la app)
        mainWebView = WebView(this)
        mainWebView?.id = View.generateViewId()
        rootLayout.addView(mainWebView, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        ))

        // WebView secundario (para Facebook, oculto por defecto)
        groupsWebView = WebView(this)
        groupsWebView?.id = View.generateViewId()
        groupsWebView?.visibility = View.GONE
        rootLayout.addView(groupsWebView, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        ))

        setContentView(rootLayout)

        // Configurar WebView principal
        mainWebView?.settings?.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            allowFileAccess = true
            allowContentAccess = true
            loadWithOverviewMode = true
            useWideViewPort = true
            setSupportMultipleWindows(false)
            userAgentString = DESKTOP_UA
            saveFormData = true
            cacheMode = WebSettings.LOAD_DEFAULT
        }

        // Configurar WebView de grupos
        groupsWebView?.settings?.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            allowFileAccess = true
            allowContentAccess = true
            loadWithOverviewMode = true
            useWideViewPort = true
            setSupportMultipleWindows(false)
            userAgentString = DESKTOP_UA
            saveFormData = true
            cacheMode = WebSettings.LOAD_DEFAULT
        }

        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        cookieManager.setAcceptThirdPartyCookies(mainWebView, true)
        cookieManager.setAcceptThirdPartyCookies(groupsWebView, true)

        mainWebView?.addJavascriptInterface(AndroidBridge(), "AndroidInterface")
        groupsWebView?.addJavascriptInterface(AndroidBridge(), "AndroidInterface")

        // WebView principal - maneja la app
        mainWebView?.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val url = request?.url?.toString() ?: return false
                if (url.startsWith("intent://") && url.contains("com.facebook.katana")) return true
                if (url.startsWith("fb://")) return true
                return false
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                Log.d(TAG, "Main: $url")
                if (url == null) return

                if (isFacebookMode && !loginHandled && url.contains("facebook.com")) {
                    if (url.contains("login") || url.contains("checkpoint")) return
                    if (hasFacebookSession()) {
                        Log.d(TAG, "✓ Login OK")
                        loginHandled = true
                        isFacebookMode = false
                        mainWebView?.loadUrl(APP_URL)
                        mainWebView?.postDelayed({
                            isExtractingProfile = true
                            mainWebView?.loadUrl(FB_HOME_URL)
                        }, 2000)
                    }
                }

                if (isExtractingProfile && url.contains("facebook.com")) {
                    extractProfile()
                }

                if (isPublishing) handlePublishingStep(url)
            }
        }

        // WebView de grupos - maneja Facebook y captura clicks
        groupsWebView?.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val url = request?.url?.toString() ?: return false
                Log.d(TAG, "Groups URL: $url")

                if (url.startsWith("intent://") && url.contains("com.facebook.katana")) return true
                if (url.startsWith("fb://")) return true

                // Si estamos agregando grupos a una lista, interceptar
                if (isAddingGroupsToList && url.contains("/groups/") && url.contains("facebook.com") && !url.contains("category=")) {
                    Log.d(TAG, "Grupo tocado: $url")
                    val idMatch = Regex("/groups/(\\d+)").find(url)
                    val groupId = idMatch?.groupValues?.get(1) ?: return true

                    val js = """
                        (function() {
                            var title = document.title || '';
                            var h1 = '';
                            var h1El = document.querySelector('h1');
                            if (h1El) h1 = h1El.textContent.trim();
                            return JSON.stringify({ title: title, h1: h1 });
                        })();
                    """.trimIndent()

                    groupsWebView?.evaluateJavascript(js) { result ->
                        var name = "Grupo $groupId"
                        try {
                            val clean = result?.trim()?.trim('"')?.replace("\\\"", "\"") ?: "{}"
                            val obj = JSONObject(clean)
                            val title = obj.optString("title", "")
                            val h1 = obj.optString("h1", "")
                            val candidates = listOf(h1, title)
                            for (c in candidates) {
                                val trimmed = c.trim()
                                if (trimmed.length > 3 && trimmed.length < 120 && !trimmed.equals("Facebook", ignoreCase = true)) {
                                    name = trimmed
                                    break
                                }
                            }
                        } catch (e: Exception) {}

                        runOnUiThread {
                            mainWebView?.evaluateJavascript(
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
                Log.d(TAG, "Groups: $url")
                if (url == null) return

                // Inyectar checkboxes si estamos en modo agregar
                if (isAddingGroupsToList && url.contains("facebook.com/groups")) {
                    injectCheckboxes()
                }
            }
        }

        groupsWebView?.webChromeClient = WebChromeClient()

        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        if (prefs.getBoolean(KEY_LOGGED_IN, false)) {
            val name = prefs.getString(KEY_USER_NAME, "Usuario") ?: "Usuario"
            val photo = prefs.getString(KEY_USER_PHOTO, "") ?: ""
            mainWebView?.loadUrl(APP_URL)
            mainWebView?.postDelayed({
                mainWebView?.evaluateJavascript(
                    "window.appCallbacks && window.appCallbacks.onAlreadyLoggedIn('$name', '$photo', true);", null)
            }, 1000)
        } else {
            mainWebView?.loadUrl(APP_URL)
        }
    }

    private fun hasFacebookSession(): Boolean {
        val cookies = CookieManager.getInstance().getCookie("https://www.facebook.com") ?: ""
        return cookies.contains("c_user=") && cookies.contains("xs=")
    }

    private fun extractProfile() {
        mainWebView?.postDelayed({
            val js = """
                (function() {
                    var result = { name: '', photo: '' };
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
            mainWebView?.evaluateJavascript(js, null)
        }, 3000)
    }

    private fun injectCheckboxes() {
        val js = """
            (function() {
                var links = document.querySelectorAll('a[href*="/groups/"]');
                var added = 0;
                
                for (var i = 0; i < links.length; i++) {
                    var href = links[i].getAttribute('href') || '';
                    var match = href.match(/\/groups\/(\d+)/);
                    if (match && !links[i].dataset.checkboxAdded) {
                        var id = match[1];
                        
                        var checkbox = document.createElement('input');
                        checkbox.type = 'checkbox';
                        checkbox.className = 'zulri-group-checkbox';
                        checkbox.dataset.groupId = id;
                        checkbox.style.cssText = 'margin-right: 10px; transform: scale(1.5); cursor: pointer; position: relative; z-index: 1000;';
                        
                        links[i].parentElement.insertBefore(checkbox, links[i]);
                        links[i].dataset.checkboxAdded = 'true';
                        
                        checkbox.addEventListener('click', function(e) {
                            e.preventDefault();
                            e.stopPropagation();
                            var groupId = this.dataset.groupId;
                            var link = document.querySelector('a[href*="/groups/' + groupId + '"]');
                            var name = link ? link.textContent.trim().split('\n')[0].trim() : 'Grupo ' + groupId;
                            var url = 'https://www.facebook.com/groups/' + groupId + '/';
                            
                            if (this.checked) {
                                window.AndroidInterface.onGroupCaptured(groupId, name, url);
                            } else {
                                window.AndroidInterface.onGroupRemoved(groupId);
                            }
                        });
                        
                        links[i].addEventListener('click', function(e) {
                            e.preventDefault();
                            var cb = this.parentElement.querySelector('.zulri-group-checkbox');
                            if (cb) {
                                cb.checked = !cb.checked;
                                cb.click();
                            }
                            return false;
                        });
                        
                        added++;
                    }
                }
                
                return 'Checkboxes: ' + added;
            })();
        """.trimIndent()
        
        groupsWebView?.evaluateJavascript(js) { result ->
            Log.d(TAG, "Inyección: $result")
        }
    }

    private fun handlePublishingStep(url: String?) {
        if (publishIndex >= publishQueue.length()) { finishPublishing(); return }
        val currentGroup = publishQueue.getJSONObject(publishIndex)
        val groupUrl = currentGroup.getString("url")
        val groupName = currentGroup.getString("name")

        if (url == null || !url.contains(groupUrl.substringAfterLast("groups/").substringBefore("/"))) {
            mainWebView?.loadUrl(groupUrl)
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

        mainWebView?.postDelayed({
            mainWebView?.evaluateJavascript(js) { result ->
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
        mainWebView?.postDelayed({ if (isPublishing) handlePublishingStep(mainWebView?.url) }, delay)
    }

    private fun scheduleLongPause() {
        val minutes = (pauseMin + Math.random() * (pauseMax - pauseMin)).toInt()
        val delay = (minutes * 60 * 1000).toLong()
        notifyLongPause(minutes)
        mainWebView?.postDelayed({ if (isPublishing) handlePublishingStep(mainWebView?.url) }, delay)
    }

    private fun finishPublishing() {
        isPublishing = false
        mainWebView?.evaluateJavascript(
            "window.appCallbacks && window.appCallbacks.onPublishComplete($publishSuccess, $publishFail);", null)
        Toast.makeText(this, "Completado: $publishSuccess éxitos, $publishFail fallos", Toast.LENGTH_LONG).show()
    }

    private fun notifyProgress(current: Int, total: Int, groupName: String, success: Boolean) {
        val ok = if (success) "true" else "false"
        mainWebView?.evaluateJavascript(
            "window.appCallbacks && window.appCallbacks.onPublishProgress($current, $total, '${groupName.replace("'", "\\'")}', $ok);", null)
    }

    private fun notifyLongPause(minutes: Int) {
        mainWebView?.evaluateJavascript("window.appCallbacks && window.appCallbacks.onLongPause($minutes);", null)
    }

    private fun returnToApp() {
        isFacebookMode = false
        isExtractingProfile = false
        isAddingGroupsToList = false
        loginHandled = false
        groupsWebView?.visibility = View.GONE
        mainWebView?.visibility = View.VISIBLE
        mainWebView?.loadUrl(APP_URL)
    }

    private fun saveSession(name: String, photo: String) {
        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        prefs.edit().putBoolean(KEY_LOGGED_IN, true).putString(KEY_USER_NAME, name).putString(KEY_USER_PHOTO, photo).apply()
    }

    inner class AndroidBridge {

        @JavascriptInterface
        fun loginFacebook() {
            runOnUiThread { isFacebookMode = true; loginHandled = false; mainWebView?.loadUrl(FB_LOGIN_URL) }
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
                mainWebView?.loadUrl(APP_URL)
            }
        }

        @JavascriptInterface
        fun onProfileData(name: String, photo: String, debug: String) {
            runOnUiThread {
                Log.d(TAG, "Perfil: $name")
                isExtractingProfile = false
                saveSession(name, photo)
                mainWebView?.loadUrl(APP_URL)
                mainWebView?.postDelayed({
                    mainWebView?.evaluateJavascript(
                        "window.appCallbacks && window.appCallbacks.onAlreadyLoggedIn('$name', '$photo', true);", null)
                }, 1500)
            }
        }

        @JavascriptInterface
        fun showFacebookGroups() {
            runOnUiThread {
                Log.d(TAG, "Mostrando grupos en WebView contenido")
                // Mostrar el WebView de grupos encima del principal
                groupsWebView?.visibility = View.VISIBLE
                mainWebView?.visibility = View.GONE
                groupsWebView?.loadUrl(FB_GROUPS_URL)
            }
        }

        @JavascriptInterface
        fun showFacebookGroupsForList() {
            runOnUiThread {
                Log.d(TAG, "Mostrando grupos para lista")
                isAddingGroupsToList = true
                groupsWebView?.visibility = View.VISIBLE
                mainWebView?.visibility = View.GONE
                groupsWebView?.loadUrl(FB_GROUPS_URL)
            }
        }

        @JavascriptInterface
        fun hideFacebookGroups() {
            runOnUiThread {
                Log.d(TAG, "Ocultando grupos")
                isAddingGroupsToList = false
                groupsWebView?.visibility = View.GONE
                mainWebView?.visibility = View.VISIBLE
            }
        }

        @JavascriptInterface
        fun onGroupCaptured(id: String, name: String, url: String) {
            runOnUiThread {
                Log.d(TAG, "Grupo capturado: $id - $name")
                mainWebView?.evaluateJavascript(
                    "window.appCallbacks && window.appCallbacks.onGroupCaptured('$id', '$name', '$url');",
                    null
                )
            }
        }

        @JavascriptInterface
        fun onGroupRemoved(id: String) {
            runOnUiThread {
                Log.d(TAG, "Grupo removido: $id")
                mainWebView?.evaluateJavascript(
                    "window.appCallbacks && window.appCallbacks.onGroupRemoved('$id');",
                    null
                )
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
                    mainWebView?.evaluateJavascript(
                        "window.appCallbacks && window.appCallbacks.onPublishStart(${publishQueue.length()});", null)
                    handlePublishingStep(mainWebView?.url)
                } catch (e: Exception) { Log.e(TAG, "Error", e) }
            }
        }

        @JavascriptInterface
        fun cancelPublishing() {
            runOnUiThread {
                isPublishing = false
                mainWebView?.evaluateJavascript(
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
            groupsWebView?.visibility == View.VISIBLE -> {
                groupsWebView?.visibility = View.GONE
                mainWebView?.visibility = View.VISIBLE
            }
            isFacebookMode || isExtractingProfile || isAddingGroupsToList -> returnToApp()
            mainWebView?.canGoBack() == true -> mainWebView?.goBack()
            else -> super.onBackPressed()
        }
    }

    override fun onDestroy() { 
        mainWebView?.destroy()
        groupsWebView?.destroy()
        super.onDestroy() 
    }
}