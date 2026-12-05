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
    private var useDesktopFacebook = false
    private var scrollAttempts = 0
    private var lastGroupCount = 0
    private var maxScrollAttempts = 50
    private var loginRedirectPending = false
    private var profileExtracted = false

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
    private val FB_PROFILE_MOBILE = "https://m.facebook.com/me"
    private val FB_PROFILE_DESKTOP = "https://www.facebook.com/me"
    private val FB_GROUPS_MOBILE = "https://m.facebook.com/bookmarks/groups/"
    private val FB_GROUPS_DESKTOP = "https://www.facebook.com/bookmarks/groups/"

    private val MOBILE_UA = "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.6099.144 Mobile Safari/537.36"
    private val DESKTOP_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        webView = WebView(this)
        setContentView(webView)

        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        useDesktopFacebook = prefs.getBoolean(KEY_USE_DESKTOP, false)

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
                Log.d(TAG, "Interceptando: $url")
                
                if (url.startsWith("intent://") && url.contains("com.facebook.katana")) return true
                if (url.startsWith("fb://")) return true
                
                return false
            }
            
            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                Log.d(TAG, "=== Página: $url ===")

                if (url == null) return

                // 1. MODO LOGIN: detectar cuando termina el login
                if (isFacebookMode && !loginHandled && !loginRedirectPending && url.contains("facebook.com")) {
                    if (url.contains("login") || url.contains("checkpoint") || url.contains("save-device")) return
                    if (hasFacebookSession()) {
                        Log.d(TAG, "✓ Login confirmado - preparando redirección")
                        loginRedirectPending = true
                        webView?.postDelayed({
                            doLoginRedirect()
                        }, 2000)
                    }
                }

                // 2. Extracción de perfil: ahora acepta CUALQUIER página de Facebook
                if (isExtractingProfile && !profileExtracted && url.contains("facebook.com")) {
                    Log.d(TAG, "Extrayendo perfil desde: $url")
                    profileExtracted = true
                    extractProfileData()
                }

                // 3. Scroll automático de grupos
                if (isScrollingGroups && url.contains("facebook.com")) {
                    startAutoScroll()
                }

                // 4. Modo publicación
                if (isPublishing) handlePublishingStep(url)
            }
        }

        webView?.webChromeClient = WebChromeClient()

        val isLoggedIn = prefs.getBoolean(KEY_LOGGED_IN, false)

        if (isLoggedIn) {
            val name = prefs.getString(KEY_USER_NAME, "Usuario") ?: "Usuario"
            val photo = prefs.getString(KEY_USER_PHOTO, "") ?: ""
            Log.d(TAG, "Sesión cargada: $name")
            
            webView?.loadUrl(APP_URL)
            webView?.postDelayed({
                webView?.evaluateJavascript(
                    "window.appCallbacks && window.appCallbacks.onAlreadyLoggedIn('$name', '$photo', true);", null)
            }, 1000)
        } else {
            webView?.loadUrl(APP_URL)
        }
    }

    private fun doLoginRedirect() {
        Log.d(TAG, "Ejecutando redirección post-login")
        loginRedirectPending = false
        loginHandled = true
        isFacebookMode = false
        profileExtracted = false
        
        // PRIMERO: ir a Facebook para extraer perfil
        isExtractingProfile = true
        webView?.loadUrl(getProfileUrl())
    }

    private fun getLoginUrl(): String = if (useDesktopFacebook) FB_LOGIN_DESKTOP else FB_LOGIN_MOBILE
    private fun getProfileUrl(): String = if (useDesktopFacebook) FB_PROFILE_DESKTOP else FB_PROFILE_MOBILE
    private fun getGroupsUrl(): String = if (useDesktopFacebook) FB_GROUPS_DESKTOP else FB_GROUPS_MOBILE

    private fun hasFacebookSession(): Boolean {
        val mobileCookies = CookieManager.getInstance().getCookie("https://m.facebook.com") ?: ""
        val desktopCookies = CookieManager.getInstance().getCookie("https://www.facebook.com") ?: ""
        val allCookies = mobileCookies + ";" + desktopCookies
        return allCookies.contains("c_user=") && allCookies.contains("xs=")
    }

    private fun extractProfileData() {
        Log.d(TAG, "Ejecutando JS de extracción de perfil...")
        
        webView?.postDelayed({
            val js = """
                (function() {
                    var result = { name: '', photo: '', debug: '', isBlocked: false };
                    try {
                        var bodyText = document.body.innerText || '';
                        if (bodyText.includes('navegador no es compatible') || 
                            bodyText.includes('browser is not supported')) {
                            result.isBlocked = true;
                            result.debug = 'Facebook bloqueó WebView';
                            window.AndroidInterface.onProfileData('', '', result.debug);
                            return;
                        }
                        
                        var blockedNames = [
                            'Inicio', 'Home', 'Facebook', 'Menu', 'Menú', 'Buscar', 'Search',
                            'Watch', 'Videos', 'Marketplace', 'Grupos', 'Groups', 'Gaming',
                            'Notificaciones', 'Notifications', 'Messenger', 'Más', 'More',
                            'Biografía', 'About', 'Acerca de', 'Amigos', 'Friends', 'Fotos',
                            'Photos', 'Publicaciones', 'Posts', 'Información', 'Info',
                            'ZulRi', 'Bot', 'Face', 'Perfil', 'Profile',
                            'Este navegador no es compatible', 'This browser is not supported',
                            'Configuración', 'Settings', 'Privacidad', 'Privacy',
                            'Ayuda', 'Help', 'Cerrar sesión', 'Log Out', 'Log out',
                            'Crear', 'Create', 'Qué estás pensando', "What's on your mind",
                            'Reels', 'Stories', 'Recuerdos', 'Memories', 'Guardado', 'Saved',
                            'Páginas', 'Pages', 'Eventos', 'Events', 'Anuncios', 'Ads',
                            'Amistades', 'Friendships', 'Listas', 'Lists', 'Favoritos', 'Favorites',
                            'Reciente', 'Recent', 'Sugerencias', 'Suggestions', 'Explorar', 'Explore',
                            'Ver más', 'See more', 'Ver menos', 'See less', 'Mostrar más', 'Show more',
                            'Ocultar', 'Hide', 'Reportar', 'Report', 'Bloquear', 'Block',
                            'Compartir', 'Share', 'Comentar', 'Comment', 'Me gusta', 'Like',
                            'Reaccionar', 'React', 'Enviar', 'Send', 'Mensaje', 'Message',
                            'Llamar', 'Call', 'Video', 'Live', 'En vivo', 'Live video',
                            'Noticia', 'News', 'Feed', 'Muro', 'Wall', 'Timeline',
                            'Actividad', 'Activity', 'Registro', 'Log', 'Historial', 'History',
                            'Cuenta', 'Account', 'Seguridad', 'Security', 'Idioma', 'Language',
                            'Región', 'Region', 'Zona horaria', 'Timezone', 'Moneda', 'Currency',
                            'Pago', 'Payment', 'Suscripción', 'Subscription', 'Premium',
                            'Profesional', 'Professional', 'Negocio', 'Business', 'Creator',
                            'Herramientas', 'Tools', 'Estadísticas', 'Stats', 'Insights',
                            'Análisis', 'Analytics', 'Rendimiento', 'Performance', 'Alcance', 'Reach',
                            'Seguidores', 'Followers', 'Seguidos', 'Following', 'Contactos', 'Contacts'
                        ];
                        
                        function isValidName(text) {
                            if (!text || text.length < 2 || text.length > 50) return false;
                            if (/^\d+$/.test(text)) return false;
                            var lower = text.toLowerCase().trim();
                            for (var i = 0; i < blockedNames.length; i++) {
                                if (lower === blockedNames[i].toLowerCase()) return false;
                            }
                            return true;
                        }
                        
                        // Método 1: Buscar en el URL del perfil
                        if (!result.name) {
                            var profileUrl = window.location.href;
                            var urlMatch = profileUrl.match(/facebook\.com\/([a-zA-Z0-9.]+)/);
                            if (urlMatch && urlMatch[1] !== 'me' && urlMatch[1] !== 'profile.php' && urlMatch[1] !== '') {
                                result.name = urlMatch[1];
                                result.debug += 'Nombre del URL. ';
                            }
                        }
                        
                        // Método 2: Buscar en enlaces al perfil
                        if (!result.name) {
                            var profileLinks = document.querySelectorAll('a[href*="/me"], a[href*="profile.php?id="]');
                            for (var i = 0; i < profileLinks.length; i++) {
                                var img = profileLinks[i].querySelector('img');
                                if (img && img.alt && isValidName(img.alt)) {
                                    result.name = img.alt;
                                    result.debug += 'Nombre del alt de imagen. ';
                                    break;
                                }
                                var text = profileLinks[i].textContent.trim();
                                if (isValidName(text)) {
                                    result.name = text;
                                    result.debug += 'Nombre de enlace perfil. ';
                                    break;
                                }
                            }
                        }
                        
                        // Método 3: Buscar en h1, h2, strong
                        if (!result.name) {
                            var elements = document.querySelectorAll('h1, h2, strong, [data-sigil="profile-name"]');
                            for (var i = 0; i < elements.length; i++) {
                                var text = elements[i].textContent.trim();
                                if (isValidName(text)) {
                                    result.name = text;
                                    result.debug += 'Nombre de h1/h2/strong. ';
                                    break;
                                }
                            }
                        }
                        
                        // Método 4: Del título
                        if (!result.name && document.title) {
                            var title = document.title.trim();
                            var titleParts = title.split(' - ');
                            if (titleParts.length > 1) {
                                var potentialName = titleParts[0].trim();
                                if (isValidName(potentialName)) {
                                    result.name = potentialName;
                                    result.debug += 'Nombre del título. ';
                                }
                            }
                        }
                        
                        // Foto de perfil
                        var photoSelectors = [
                            'img[alt*="profile" i]', 'img[alt*="Perfil" i]',
                            'img[alt*="foto de perfil" i]',
                            '[data-sigil="profile-picture"] img',
                            'header img', 'a[href*="/me/"] img',
                            'img[src*="scontent"][src*="p50x50"]',
                            'img[src*="scontent"][src*="p100x100"]',
                            'img[src*="scontent"][src*="p160x160"]',
                            'img[src*="scontent"][src*="p200x200"]'
                        ];
                        
                        for (var i = 0; i < photoSelectors.length; i++) {
                            var el = document.querySelector(photoSelectors[i]);
                            if (el && el.src && el.src.includes('http') && el.src.includes('scontent')) {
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

            webView?.evaluateJavascript(js, null)
        }, 4000)
    }

    private fun startAutoScroll() {
        Log.d(TAG, "Iniciando scroll automático para cargar todos los grupos...")
        scrollAttempts = 0
        lastGroupCount = 0
        isScrollingGroups = true
        isExtractingGroups = false
        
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
            val currentCount = result?.replace("\"", "")?.toIntOrNull() ?: 0
            Log.d(TAG, "Scroll #$scrollAttempts - Grupos: $currentCount")
            
            webView?.evaluateJavascript(
                "window.appCallbacks && window.appCallbacks.onGroupsLoading(true, $currentCount);", null)
            
            scrollAttempts++
            
            if (currentCount == lastGroupCount && scrollAttempts > 3) {
                Log.d(TAG, "No hay más grupos. Total: $currentCount")
                isScrollingGroups = false
                isExtractingGroups = true
                extractAllGroups()
            } else if (scrollAttempts >= maxScrollAttempts) {
                Log.d(TAG, "Máximo scrolls. Total: $currentCount")
                isScrollingGroups = false
                isExtractingGroups = true
                extractAllGroups()
            } else {
                lastGroupCount = currentCount
                webView?.postDelayed({ doScrollStep() }, 1500)
            }
        }
    }

    private fun extractAllGroups() {
        Log.d(TAG, "Extrayendo todos los grupos...")
        
        val js = """
            (function() {
                var result = { groups: [], debug: '' };
                try {
                    var allLinks = document.querySelectorAll('a');
                    result.debug += 'Total links: ' + allLinks.length + '. ';
                    
                    var seen = {};
                    var blockedNames = ['Inicio', 'Home', 'Facebook', 'Grupos', 'Groups', 'Más', 'More', 'Buscar', 'Search', 'Reels', 'Stories', 'Watch', 'Videos', 'Marketplace', 'Gaming', 'Notificaciones', 'Notifications', 'Messenger', 'Menú', 'Menu', 'Configuración', 'Settings', 'Ayuda', 'Help', 'Cerrar sesión', 'Log Out'];
                    
                    for (var i = 0; i < allLinks.length; i++) {
                        var href = allLinks[i].getAttribute('href') || '';
                        var match = href.match(/\/groups\/(\d+)/);
                        if (match) {
                            var id = match[1];
                            var text = '';
                            var el = allLinks[i];
                            
                            for (var depth = 0; depth < 5 && el; depth++) {
                                text = (el.innerText || el.textContent || '').trim().split('\n')[0].trim();
                                if (text && text.length > 2) break;
                                el = el.parentElement;
                            }
                            
                            var isValid = text && text.length > 2 && text.length < 100 && !seen[id];
                            if (isValid) {
                                var lower = text.toLowerCase();
                                var isBlocked = false;
                                for (var j = 0; j < blockedNames.length; j++) {
                                    if (lower === blockedNames[j].toLowerCase()) { isBlocked = true; break; }
                                }
                                if (!isBlocked) {
                                    seen[id] = true;
                                    result.groups.push({ id: id, name: text });
                                }
                            }
                        }
                    }
                    result.debug += 'Grupos finales: ' + result.groups.length + '. ';
                    
                } catch(e) {
                    result.debug += 'Error: ' + e.message;
                }
                
                window.AndroidInterface.onGroupsData(JSON.stringify(result.groups), result.debug);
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
            val baseUrl = if (useDesktopFacebook) "https://www.facebook.com" else "https://m.facebook.com"
            webView?.loadUrl("$baseUrl/groups/$groupId/")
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
        isExtractingGroups = false
        loginHandled = false
        loginRedirectPending = false
        profileExtracted = false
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
                loginRedirectPending = false
                profileExtracted = false
                webView?.loadUrl(getLoginUrl()) 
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
        fun onProfileData(name: String, photo: String, debug: String) {
            runOnUiThread {
                Log.d(TAG, "Perfil recibido - Nombre: '$name', Foto: ${if (photo.isNotEmpty()) "SI" else "NO"}, Debug: $debug")
                isExtractingProfile = false
                profileExtracted = false
                
                if (debug.contains("bloqueó") || name.contains("navegador") || name.contains("browser")) {
                    if (!useDesktopFacebook) {
                        Log.d(TAG, "Facebook bloqueó mobile, cambiando a desktop...")
                        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
                        prefs.edit().putBoolean(KEY_USE_DESKTOP, true).apply()
                        useDesktopFacebook = true
                        
                        Toast.makeText(this@MainActivity, "Facebook bloqueó móvil. Usando versión desktop...", Toast.LENGTH_LONG).show()
                        
                        webView?.settings?.userAgentString = DESKTOP_UA
                        profileExtracted = false
                        webView?.loadUrl(FB_PROFILE_DESKTOP)
                        isExtractingProfile = true
                        return@runOnUiThread
                    } else {
                        Toast.makeText(this@MainActivity, "Facebook bloquea WebViews.", Toast.LENGTH_LONG).show()
                    }
                }
                
                saveSession(name, photo)

                // AHORA SÍ: volver a la app definitivamente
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
                isScrollingGroups = false
                isExtractingGroups = false
                isFacebookMode = false
                loginHandled = false
                loginRedirectPending = false
                profileExtracted = false
                
                webView?.visibility = View.GONE
                
                webView?.postDelayed({
                    webView?.evaluateJavascript(
                        "window.appCallbacks && window.appCallbacks.onGroupsLoading(true, 0);", null)
                }, 100)
                
                webView?.loadUrl(getGroupsUrl()) 
            }
        }

        @JavascriptInterface
        fun onGroupsData(json: String, debug: String) {
            runOnUiThread {
                Log.d(TAG, "Grupos - Debug: $debug")
                isScrollingGroups = false
                isExtractingGroups = false
                
                try {
                    val arr = JSONArray(json)
                    val enriched = JSONArray()
                    for (i in 0 until arr.length()) {
                        val obj = arr.getJSONObject(i)
                        obj.put("selected", false)
                        enriched.put(obj)
                    }
                    
                    webView?.visibility = View.VISIBLE
                    
                    webView?.loadUrl(APP_URL)
                    webView?.postDelayed({
                        webView?.evaluateJavascript(
                            "window.appCallbacks && window.appCallbacks.onGroupsLoaded(${enriched.toString()});", null)
                    }, 2000)
                    
                    Toast.makeText(this@MainActivity, "${arr.length()} grupos encontrados", Toast.LENGTH_LONG).show()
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
                    Log.e(TAG, "Error inicio publicación", e)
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
            isFacebookMode || isExtractingProfile || isScrollingGroups || isExtractingGroups -> returnToApp()
            webView?.canGoBack() == true -> webView?.goBack()
            else -> super.onBackPressed()
        }
    }

    override fun onDestroy() {
        webView?.destroy()
        super.onDestroy()
    }
}