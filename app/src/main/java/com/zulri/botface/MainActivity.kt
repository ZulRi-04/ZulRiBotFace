package com.zulri.botface

import android.annotation.SuppressLint
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONArray
import org.json.JSONObject

class MainActivity : AppCompatActivity() {

    private var webView: WebView? = null
    private var loadingOverlay: LinearLayout? = null
    private var loadingCountText: TextView? = null
    private var loadingTitleText: TextView? = null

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

    // Estado de extracción grupo por grupo
    private var extractedGroups = JSONArray()
    private val visitedGroupIds = HashSet<String>()
    private var waitingForGroupPage = false
    private var returningFromGroup = false
    private var noNewGroupsCount = 0
    private var useDesktopFacebook = false
    private var currentGroupLinkText = ""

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

    // User-Agent realista de Chrome 120 en Pixel 7
    private val MOBILE_UA = "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.6099.144 Mobile Safari/537.36"
    private val DESKTOP_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        useDesktopFacebook = prefs.getBoolean(KEY_USE_DESKTOP, false)

        val root = FrameLayout(this)
        root.layoutParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        )

        webView = WebView(this)
        root.addView(webView, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        ))

        loadingOverlay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#E60F0C29"))
            visibility = View.GONE
        }

        val spinner = ProgressBar(this, null, android.R.attr.progressBarStyleLarge).apply {
            indeterminateTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#667eea"))
        }
        loadingOverlay?.addView(spinner, LinearLayout.LayoutParams(dp(64), dp(64)).apply { bottomMargin = dp(20) })

        loadingTitleText = TextView(this).apply {
            text = "Buscando tus grupos..."
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        }
        loadingOverlay?.addView(loadingTitleText, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(24) })

        loadingCountText = TextView(this).apply {
            text = "0"
            setTextColor(Color.parseColor("#667eea"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 56f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        }
        loadingOverlay?.addView(loadingCountText, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))

        val counterLabel = TextView(this).apply {
            text = "grupos visitados"
            setTextColor(Color.parseColor("#B3FFFFFF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            gravity = Gravity.CENTER
        }
        loadingOverlay?.addView(counterLabel, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(24) })

        val hint = TextView(this).apply {
            text = "Entrando a cada grupo automáticamente"
            setTextColor(Color.parseColor("#99FFFFFF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            gravity = Gravity.CENTER
        }
        loadingOverlay?.addView(hint, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))

        root.addView(loadingOverlay, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        ))

        setContentView(root)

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
            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            mediaPlaybackRequiresUserGesture = false
        }

        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        cookieManager.setAcceptThirdPartyCookies(webView, true)

        webView?.addJavascriptInterface(AndroidBridge(), "AndroidInterface")

        webView?.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val url = request?.url?.toString() ?: return false
                if (url.startsWith("intent://") && url.contains("com.facebook.katana")) return true
                if (url.startsWith("fb://")) return true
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

                if (isScrollingGroups && url.contains("facebook.com")) {
                    if (waitingForGroupPage && isGroupPageUrl(url)) {
                        captureCurrentGroup(url)
                    } else if (isGroupsListUrl(url)) {
                        returningFromGroup = false
                        waitingForGroupPage = false
                        webView?.postDelayed({
                            if (isScrollingGroups) collectAndVisitNext()
                        }, 3500)
                    }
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

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun getLoginUrl() = if (useDesktopFacebook) FB_LOGIN_DESKTOP else FB_LOGIN_MOBILE
    private fun getHomeUrl() = if (useDesktopFacebook) FB_HOME_DESKTOP else FB_HOME_MOBILE
    private fun getGroupsUrl() = if (useDesktopFacebook) FB_GROUPS_DESKTOP else FB_GROUPS_MOBILE

    private fun showLoading(title: String) {
        runOnUiThread {
            loadingTitleText?.text = title
            loadingCountText?.text = "0"
            loadingOverlay?.visibility = View.VISIBLE
        }
    }

    private fun updateLoadingCount(count: Int) {
        runOnUiThread { loadingCountText?.text = count.toString() }
    }

    private fun hideLoading() {
        runOnUiThread { loadingOverlay?.visibility = View.GONE }
    }

    private fun hasFacebookSession(): Boolean {
        val mobileCookies = CookieManager.getInstance().getCookie("https://m.facebook.com") ?: ""
        val desktopCookies = CookieManager.getInstance().getCookie("https://www.facebook.com") ?: ""
        val allCookies = mobileCookies + ";" + desktopCookies
        return allCookies.contains("c_user=") && allCookies.contains("xs=")
    }

    private fun isGroupsListUrl(url: String): Boolean {
        return url.contains("facebook.com/groups") &&
               (url.contains("category=") || url.contains("your_groups") ||
                url.endsWith("/groups/") || url.endsWith("/groups"))
    }

    private fun isGroupPageUrl(url: String): Boolean {
        val match = Regex("/groups/(\\d+)").find(url)
        return match != null && !url.contains("category=") && !url.endsWith("/groups/")
    }

    private fun extractProfile() {
        webView?.postDelayed({
            val js = """
                (function() {
                    var result = { name: '', photo: '', isBlocked: false };
                    var bodyText = document.body.innerText || '';
                    
                    // Detectar si Facebook bloqueó el WebView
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

    private fun collectAndVisitNext() {
        if (!isScrollingGroups) return

        val scrollJs = """
            (function() {
                window.scrollTo(0, document.body.scrollHeight);
                
                // Verificar si la página está bloqueada
                var bodyText = document.body.innerText || '';
                if (bodyText.includes('navegador no es compatible') || 
                    bodyText.includes('browser is not supported')) {
                    return JSON.stringify({ error: 'blocked' });
                }
                
                return 'scrolled';
            })();
        """.trimIndent()
        
        webView?.evaluateJavascript(scrollJs) { result ->
            if (result?.contains("blocked") == true) {
                Log.d(TAG, "Facebook bloqueó WebView, cambiando a desktop...")
                if (!useDesktopFacebook) {
                    useDesktopFacebook = true
                    getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit()
                        .putBoolean(KEY_USE_DESKTOP, true).apply()
                    webView?.settings?.userAgentString = DESKTOP_UA
                    Toast.makeText(this, "Facebook bloqueó móvil. Usando desktop...", Toast.LENGTH_LONG).show()
                    webView?.loadUrl(FB_GROUPS_DESKTOP)
                } else {
                    finishGroupExtraction()
                }
                return@evaluateJavascript
            }
            
            webView?.postDelayed({
                val collectJs = """
                    (function() {
                        var hrefs = {};
                        var ids = {};

                        function addHref(href, text) {
                            if (!href) return;
                            var match = href.match(/\/groups\/(\d+)/);
                            if (match) {
                                var id = match[1];
                                if (!ids[id]) {
                                    ids[id] = true;
                                    var fullUrl = href;
                                    if (href.startsWith('/')) {
                                        fullUrl = '${if (useDesktopFacebook) "https://www.facebook.com" else "https://m.facebook.com"}' + href;
                                    }
                                    hrefs[id] = { id: id, url: fullUrl, text: (text || '').trim().substring(0, 100) };
                                }
                            }
                        }

                        var allLinks = document.querySelectorAll('a');
                        for (var i = 0; i < allLinks.length; i++) {
                            var href = allLinks[i].getAttribute('href') || '';
                            var text = (allLinks[i].textContent || '').trim().split('\n')[0].trim();
                            addHref(href, text);
                        }

                        var allEls = document.querySelectorAll('[href], [data-href], [data-async-href]');
                        for (var i = 0; i < allEls.length; i++) {
                            var href = allEls[i].getAttribute('href') || allEls[i].getAttribute('data-href') || allEls[i].getAttribute('data-async-href') || '';
                            var text = (allEls[i].textContent || '').trim().split('\n')[0].trim();
                            addHref(href, text);
                        }

                        var html = document.documentElement.innerHTML;
                        var matches = html.match(/\/groups\/\d+/g);
                        if (matches) {
                            for (var i = 0; i < matches.length; i++) {
                                var m = matches[i].match(/\/groups\/(\d+)/);
                                if (m) {
                                    var id = m[1];
                                    if (!ids[id]) {
                                        ids[id] = true;
                                        hrefs[id] = { id: id, url: '${if (useDesktopFacebook) "https://www.facebook.com" else "https://m.facebook.com"}/groups/' + id + '/', text: '' };
                                    }
                                }
                            }
                        }

                        var arr = [];
                        for (var k in hrefs) arr.push(hrefs[k]);
                        return JSON.stringify(arr);
                    })();
                """.trimIndent()

                webView?.evaluateJavascript(collectJs) { result2 ->
                    if (!isScrollingGroups) return@evaluateJavascript

                    try {
                        val clean = result2?.trim()?.trim('"')?.replace("\\\"", "\"") ?: "[]"
                        val arr = JSONArray(clean)
                        Log.d(TAG, "Recopilados ${arr.length()} grupos únicos")

                        var nextGroup: JSONObject? = null
                        for (i in 0 until arr.length()) {
                            val g = arr.getJSONObject(i)
                            val id = g.getString("id")
                            if (!visitedGroupIds.contains(id)) {
                                nextGroup = g
                                break
                            }
                        }

                        if (nextGroup == null) {
                            noNewGroupsCount++
                            Log.d(TAG, "Sin grupos nuevos (intentos: $noNewGroupsCount)")

                            if (noNewGroupsCount >= 3) {
                                Log.d(TAG, "Fin de extracción. Total: ${extractedGroups.length()}")
                                finishGroupExtraction()
                            } else {
                                webView?.postDelayed({
                                    if (isScrollingGroups) collectAndVisitNext()
                                }, 2500)
                            }
                            return@evaluateJavascript
                        }

                        noNewGroupsCount = 0
                        val groupId = nextGroup!!.getString("id")
                        val groupUrl = nextGroup!!.getString("url")
                        val groupText = nextGroup!!.getString("text")

                        Log.d(TAG, "Visitando grupo $groupId: $groupUrl")

                        visitedGroupIds.add(groupId)
                        waitingForGroupPage = true
                        currentGroupLinkText = groupText

                        webView?.loadUrl(groupUrl)

                    } catch (e: Exception) {
                        Log.e(TAG, "Error en collectAndVisitNext", e)
                        finishGroupExtraction()
                    }
                }
            }, 2000)
        }
    }

    private fun captureCurrentGroup(url: String) {
        Log.d(TAG, "Capturando grupo en: $url")

        val idMatch = Regex("/groups/(\\d+)").find(url)
        val groupId = idMatch?.groupValues?.get(1) ?: return

        waitingForGroupPage = false
        returningFromGroup = true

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

                val candidates = listOf(h1, title, currentGroupLinkText)
                for (c in candidates) {
                    val trimmed = c.trim()
                    if (trimmed.length > 3 && trimmed.length < 120 &&
                        !trimmed.equals("Facebook", ignoreCase = true) &&
                        !trimmed.contains("navegador") &&
                        !trimmed.contains("browser")) {
                        name = trimmed
                        break
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error capturando título", e)
            }

            Log.d(TAG, "Grupo capturado: ID=$groupId, Nombre=$name")

            val group = JSONObject()
            group.put("id", groupId)
            group.put("name", name)
            group.put("url", url)
            group.put("selected", false)
            extractedGroups.put(group)

            updateLoadingCount(extractedGroups.length())

            Log.d(TAG, "Volviendo a la lista...")
            webView?.loadUrl(getGroupsUrl())
        }
    }

    private fun finishGroupExtraction() {
        isScrollingGroups = false
        hideLoading()

        Log.d(TAG, "Extracción completada. Total: ${extractedGroups.length()} grupos")

        webView?.loadUrl(APP_URL)
        webView?.postDelayed({
            webView?.evaluateJavascript(
                "window.appCallbacks && window.appCallbacks.onGroupsLoaded(${extractedGroups.toString()});", null)
        }, 2000)
        Toast.makeText(this, "${extractedGroups.length()} grupos cargados", Toast.LENGTH_LONG).show()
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
        isScrollingGroups = false
        loginHandled = false
        waitingForGroupPage = false
        returningFromGroup = false
        hideLoading()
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
                
                // Si Facebook bloqueó, cambiar a desktop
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
        fun loadGroups() {
            runOnUiThread {
                Log.d(TAG, "Cargando grupos (desktop=$useDesktopFacebook)...")
                isScrollingGroups = true
                isFacebookMode = false
                loginHandled = false
                extractedGroups = JSONArray()
                visitedGroupIds.clear()
                noNewGroupsCount = 0
                waitingForGroupPage = false
                returningFromGroup = false
                showLoading("Buscando tus grupos...")
                webView?.loadUrl(getGroupsUrl())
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
            isFacebookMode || isExtractingProfile || isScrollingGroups -> returnToApp()
            webView?.canGoBack() == true -> webView?.goBack()
            else -> super.onBackPressed()
        }
    }

    override fun onDestroy() { webView?.destroy(); super.onDestroy() }
}
