package com.hoxhallarettane.app

import android.Manifest
import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.MediaStore
import android.provider.Settings
import android.util.Base64
import android.webkit.GeolocationPermissions
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.webkit.WebViewAssetLoader
import androidx.webkit.WebViewClientCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONObject
import java.io.File

/**
 * Hoxhallarët Tanë for Android: the website is bundled in assets/www (works offline) and served at
 * https://appassets.androidplatform.net/assets/www/ . A small bridge gives it native powers:
 * share, copy, save to Photos, vibration, location (qibla) and local prayer-time notifications.
 */
class MainActivity : ComponentActivity() {
    private lateinit var web: WebView
    private var geoCallback: GeolocationPermissions.Callback? = null
    private var geoOrigin: String? = null

    private val locPerm = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        geoCallback?.invoke(geoOrigin, res.values.any { it }, false); geoCallback = null
    }
    private val notifPerm = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (!ok) toastJs("Lejo njoftimet te Cilësimet e telefonit → Aplikacionet → Hoxhallarët Tanë") else askNext(false)
    }

    /* user 5 Dec: most users are older people who do not know phone settings: the app itself asks, one simple
       question after the other (notifications → battery "Allow" → "Alarms & reminders"), so the notifications
       come on time even with battery saving. Each question once by itself; the button on the Namazi page asks again. */
    private var askStep = 0
    /** the sound choice made with the button on a notification ("null" = never chosen there) */
    private fun nvib(): String { val p = getSharedPreferences("namaz", MODE_PRIVATE); return if (p.contains("vib")) p.getBoolean("vib", false).toString() else "null" }
    private fun batteryOk(): Boolean = Build.VERSION.SDK_INT < 23 ||
        (getSystemService(POWER_SERVICE) as android.os.PowerManager).isIgnoringBatteryOptimizations(packageName)
    private fun notifOk(): Boolean = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    private fun askNext(force: Boolean) {
        val prefs = getSharedPreferences("namaz", MODE_PRIVATE)
        if (!notifOk() && (force || !prefs.getBoolean("askedNotif", false))) {
            prefs.edit().putBoolean("askedNotif", true).apply(); notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS); return
        }
        if (!batteryOk() && (force || !prefs.getBoolean("askedBat", false))) {
            prefs.edit().putBoolean("askedBat", true).apply(); askStep = 1
            try { startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))); return } catch (e: Exception) {}
        }
        if (!PrayerNotifications.canExact(this) && Build.VERSION.SDK_INT >= 31 && (force || !prefs.getBoolean("askedExact", false))) {
            prefs.edit().putBoolean("askedExact", true).apply(); askStep = 2
            toastJs("Ndize «Hoxhallarët Tanë» këtu, që njoftimi të vijë saktë kur hyn koha e namazit")
            try { startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName"))); return } catch (e: Exception) {}
        }
        askStep = 0; ntfState()
    }
    /** the widget was just placed with our button: it counts to the exact second only with "Alarms & reminders" (Android 12+) */
    private var pinAsk = false
    private fun widgetExact() {
        if (!pinAsk || !WidgetData.placed(this)) return
        pinAsk = false
        if (PrayerNotifications.canExact(this) || Build.VERSION.SDK_INT < 31) return
        toastJs("Ndize «Hoxhallarët Tanë» këtu, që numëruesi në ekran të ndërrohet saktë kur hyn koha e namazit")
        try { startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName"))) } catch (e: Exception) {}
    }
    /** tells the page what is still missing (Namazi page shows one button "Rregulloji njoftimet") */
    private fun ntfState() {
        val p = getSharedPreferences("namaz", MODE_PRIVATE)
        js("window.HX_NTFST={n:${notifOk()},b:${batteryOk()},e:${PrayerNotifications.canExact(this)},vib:${if (p.contains("vib")) p.getBoolean("vib", false).toString() else "null"}};window.HX&&window.HX.ntfState&&window.HX.ntfState()")
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.parseColor("#130F0B")
        window.navigationBarColor = Color.parseColor("#130F0B")
        PrayerNotifications.createChannels(this)

        val loader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()
        web = WebView(this)
        // Android 15+ always draws apps edge-to-edge (behind the clock and the bottom bar). Keep the page inside
        // them with padding (system bars, camera cut-out, keyboard); the strips behind the bars stay dark as before.
        // Android 6-14 are not touched: there the system already keeps the page between the bars.
        val root = android.widget.FrameLayout(this)
        root.setBackgroundColor(Color.parseColor("#130F0B"))
        root.addView(web, android.widget.FrameLayout.LayoutParams(-1, -1))
        setContentView(root)
        if (Build.VERSION.SDK_INT >= 35) {
            androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
                val t = androidx.core.view.WindowInsetsCompat.Type.systemBars() or androidx.core.view.WindowInsetsCompat.Type.displayCutout()
                val bars = insets.getInsets(t)
                val ime = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.ime())
                v.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, ime.bottom))
                androidx.core.view.WindowInsetsCompat.CONSUMED
            }
            androidx.core.view.WindowCompat.getInsetsController(window, root).isAppearanceLightStatusBars = false
            androidx.core.view.WindowCompat.getInsetsController(window, root).isAppearanceLightNavigationBars = false
        }
        web.setBackgroundColor(Color.parseColor("#130F0B"))
        with(web.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            allowFileAccess = false
            allowContentAccess = false                       // security: no content:// files from the page
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            if (Build.VERSION.SDK_INT >= 26) safeBrowsingEnabled = true
            setGeolocationEnabled(true)
            // Samsung/Android "Font size" bigger than normal made the WebView scale every text and broke the layout
            // (prayer times overlapping, Kreu stats on top of each other). The page keeps its own designed sizes.
            textZoom = 100
        }
        web.webViewClient = object : WebViewClientCompat() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                val u = request.url
                // index.html: put the bridge into the page itself, so it runs before the site's scripts on every WebView version.
                // The page is the newest one from the site when it was fully downloaded (LiveWeb), else the APK's own copy.
                if (u.host == "appassets.androidplatform.net" && u.path == "/assets/www/index.html") {
                    return try {
                        val html = (if (live) LiveWeb.index(this@MainActivity) else null) ?: bundledIndex() ?: throw Exception()
                        val i = html.indexOf("<head>")
                        val out = if (i >= 0) html.substring(0, i + 6) + "<script>window.HX_ANDROID_VER=" + appVersion() + ";window.HX_ANDROID_SRC=" + JSONObject.quote(installSource()) + ";window.HX_LIVE=" + (live && LiveWeb.active(this@MainActivity)) + ";window.HX_NVIB=" + nvib() + ";window.HX_EKRAN=1;window.HX_WPIN=" + WidgetData.canPin(this@MainActivity) + ";" + BRIDGE_JS + "</script>" + html.substring(i + 6) else html
                        WebResourceResponse("text/html", "utf-8", out.byteInputStream(Charsets.UTF_8))
                    } catch (e: Exception) { loader.shouldInterceptRequest(u) }
                }
                // the button "Dëgjo ezanin" (31 Dec 2026): the phone's own recording (res/raw), so it plays at once and without internet
                if (u.host == "appassets.androidplatform.net" && u.path == "/assets/www/audio/ezan.mp3") {
                    try { return WebResourceResponse("audio/ogg", null, resources.openRawResource(R.raw.ezan)) } catch (e: Exception) {}
                }
                // the other files of the live page (only while a live page is used; otherwise exactly as before)
                val path = u.path ?: ""
                if (live && u.host == "appassets.androidplatform.net" && path.startsWith("/assets/www/") && LiveWeb.active(this@MainActivity)) {
                    val rel = path.removePrefix("/assets/www/")
                    val q = u.query
                    if (!q.isNullOrEmpty() || !assetExists(rel)) {
                        LiveWeb.open(this@MainActivity, rel, q)?.let { return WebResourceResponse(mimeOf(rel), null, it) }
                    }
                }
                return loader.shouldInterceptRequest(u)
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val u = request.url
                if (u.host == "appassets.androidplatform.net") return false
                openExternal(u); return true
            }
        }
        web.webChromeClient = object : WebChromeClient() {
            override fun onGeolocationPermissionsShowPrompt(origin: String, callback: GeolocationPermissions.Callback) {
                val granted = ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
                if (granted) { callback.invoke(origin, true, false); return }
                geoOrigin = origin; geoCallback = callback
                locPerm.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION))  // approximate (city) location is enough for qibla + prayer times (Play Minimum Scope Location policy)
            }
        }
        // Bridge only for our own page in the main frame (never for the YouTube iframe or any other site).
        if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
            WebViewCompat.addWebMessageListener(web, "HXA", setOf("https://appassets.androidplatform.net")) { _, msg, _, isMainFrame, _ ->
                if (isMainFrame) msg.data?.let { d -> try { handle(JSONObject(d)) } catch (e: Exception) {} }
            }
        } else web.addJavascriptInterface(Bridge(), "HXA")
        val hash = intent.getStringExtra("startHash") ?: "kreu"
        // noOnb / ci = automatic tests in GitHub's emulators: skip the welcome screens and do not count as a user
        val q = if (intent.getBooleanExtra("noOnb", false)) "?noonb" else if (intent.getBooleanExtra("ci", false)) "?ci" else ""
        val wv = webViewMajor()
        if (wv in 1 until MIN_RUNNABLE) {
            // the engine is too old to run the page at all (Android 6 that never updated WebView): a clear screen
            // with one button instead of an empty page. After the update the app opens normally (onResume).
            blockedWv = wv
            android.util.Log.i("HXDEBUG", "blocked wv=$wv")
            showUpdateWebView(wv, blocking = true)
        } else {
            live = wv >= LiveWeb.MIN_WV && !intent.getBooleanExtra("ci", false) && !intent.getBooleanExtra("noOnb", false)
            if (live) LiveWeb.init(this, appVersion())
            web.loadUrl("https://appassets.androidplatform.net/assets/www/index.html$q#$hash")
            liveCheck()
            if (!intent.getBooleanExtra("noOnb", false)) checkWebView()
        }
        // Automatic tests only (GitHub emulators start the app with noOnb / ci): after 12 s write the page state
        // (which screen is shown, its height, JavaScript errors) to the log, where the test reads it.
        if (blockedWv == 0 && (intent.getBooleanExtra("noOnb", false) || intent.getBooleanExtra("ci", false))) {
            web.postDelayed({
                web.evaluateJavascript(STATE_JS) { r -> android.util.Log.i("HXDEBUG", r ?: "null") }
            }, 12_000)
        }

        // automatic tests only: ask Android to place the widget (the same call as the button on the Namazi page)
        if (intent.getBooleanExtra("noOnb", false) && intent.getBooleanExtra("pinWidget", false)) web.postDelayed({ WidgetData.pin(this) }, 14_000)

        // automatic tests only: the ayah reminder and its widget (the same calls as in Cilësimet → Në ekranin e telefonit)
        if (intent.getBooleanExtra("noOnb", false) && intent.getBooleanExtra("pinAyah", false)) {
            web.postDelayed({ js("window.HX&&HX.ek&&HX.ek.set('on',true)") }, 13_000); web.postDelayed({ AyahScreen.pin(this) }, 16_000)
        }

        // the buttons of the car, headphones and lock screen -> the page
        PlayService.page = { k -> if (k.startsWith("@")) js("window.HX&&HX.rz&&HX.rz.at&&HX.rz.at(${k.drop(1).toLongOrNull() ?: 0})") else if (k in setOf("play", "pause", "next", "prev", "stop")) js("window.HX&&HX.rz&&HX.rz.key&&HX.rz.key('$k')") }
        // automatic tests only: the recitation starts by itself ("112" = surah inside the app)
        if (intent.getBooleanExtra("noOnb", false)) intent.getStringExtra("rz")?.toIntOrNull()?.let { n -> web.postDelayed({ js("window.HX&&HX.rz&&HX.rz.play($n,'mishary-alafasy',0)") }, 14_000) }

        // automatic tests only: play and stop at once, many times (the app must stay open)
        if (intent.getBooleanExtra("noOnb", false) && intent.getBooleanExtra("rzFlash", false)) for (n in 1..12) web.postDelayed({
            PlayService.state(applicationContext, JSONObject("""{"on":true,"title":"Provë $n","sub":"-"}""")); PlayService.state(applicationContext, JSONObject("""{"stop":1}"""))
        }, 9_000L + n * 400L)

        onBackPressedDispatcher.addCallback(this) { if (web.canGoBack()) web.goBack() else if (PlayService.playing) moveTaskToBack(true) else finish() }   // while the Qur'an plays, "back" only hides the app
    }

    // Old phones that never updated "Android System WebView" (the browser engine inside the app): the page has
    // fallbacks down to old versions, but a really old engine is slow and can still show things wrong, so we ask
    // (at most every 3 days) to update it for free from Play Store. On Android 7-9 the engine is Chrome itself.
    private var live = false
    private fun bundledIndex(): String? = try { assets.open("www/index.html").bufferedReader(Charsets.UTF_8).readText() } catch (e: Exception) { null }
    private fun assetExists(rel: String): Boolean = try { assets.open("www/$rel").close(); true } catch (e: Exception) { false }
    private fun mimeOf(rel: String): String = when (rel.substringAfterLast('.', "").lowercase()) {
        "js" -> "text/javascript"; "css" -> "text/css"; "json" -> "application/json"; "html" -> "text/html"
        "svg" -> "image/svg+xml"; "png" -> "image/png"; "jpg", "jpeg" -> "image/jpeg"; "webp" -> "image/webp"
        "woff" -> "font/woff"; "woff2" -> "font/woff2"; "ttf" -> "font/ttf"; "mp3" -> "audio/mpeg"; else -> "application/octet-stream"
    }
    /** look for a newer page on the site; when it is saved, the page reloads itself or shows a button (HX.liveNew) */
    private fun liveCheck() {
        if (!live) return
        LiveWeb.check(this, { bundledIndex() }) { js("window.HX&&window.HX.liveNew?window.HX.liveNew():location.reload()") }
    }

    private fun webViewMajor(): Int = try {
        WebViewCompat.getCurrentWebViewPackage(this)?.versionName?.substringBefore('.')?.toIntOrNull() ?: 0
    } catch (e: Exception) { 0 }

    private var blockedWv = 0

    private fun checkWebView() {
        val major = webViewMajor()
        if (major == 0 || major >= MIN_WEBVIEW) return
        val p = getSharedPreferences("wv", MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (now - p.getLong("asked", 0L) < 3L * 86_400_000L) return
        p.edit().putLong("asked", now).apply()
        showUpdateWebView(major, blocking = false)
    }

    private fun showUpdateWebView(major: Int, blocking: Boolean) {
        try {
            val pkg = WebViewCompat.getCurrentWebViewPackage(this)?.packageName ?: "com.google.android.webview"
            val b = android.app.AlertDialog.Builder(this)
                .setTitle("Përditëso motorin e faqeve")
                .setMessage((if (blocking) "Aplikacioni nuk mund të hapet, sepse telefoni yt ka" else "Telefoni yt ka") +
                    " një version shumë të vjetër të \"Android System WebView\" ($major). " +
                    "Përditësoje falas nga Play Store" + (if (blocking) ", pastaj hape përsëri aplikacionin." else ", që aplikacioni të shfaqet pa probleme.") +
                    "\n\nОбнови го „Android System WebView“ од Play Store за апликацијата да работи без проблеми.")
                .setPositiveButton("Përditëso") { _, _ -> openStore(pkg) }
            if (blocking) b.setCancelable(false).setNegativeButton("Mbyll") { _, _ -> finish() }
            else b.setNegativeButton("Më vonë", null)
            b.show()
        } catch (e: Exception) {}
    }

    private fun openStore(id: String) {
        try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$id"))) }
        catch (e: Exception) {
            try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$id"))) } catch (e2: Exception) {}
        }
    }

    override fun onDestroy() {
        if (isFinishing) { PlayService.page = null; PlayService.halt(this) }
        super.onDestroy()
    }

    // coming back from the settings (e.g. "Alarms & reminders" allowed): arm the alarms again, now exact
    override fun onResume() {
        super.onResume(); PrayerNotifications.armBg(this); liveCheck()
        val wc = applicationContext; Thread { WidgetData.refresh(wc); AyahScreen.refresh(wc) }.start()
        if (pinAsk) web.postDelayed({ widgetExact() }, 1500)
        if (askStep > 0) web.postDelayed({ askNext(false) }, 400) else ntfState()   // back from a permission screen: next question
        if (blockedWv > 0 && webViewMajor() >= MIN_RUNNABLE) recreate()   // WebView was just updated
    }

    /** versionCode of this APK (= GitHub build number); the site compares it with app/android.json to offer the update. */
    private fun appVersion(): Long = try {
        val pi = packageManager.getPackageInfo(packageName, 0)
        if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode else @Suppress("DEPRECATION") pi.versionCode.toLong()
    } catch (e: Exception) { 0L }

    /** "play" when Google Play installed this copy (it is signed with Google's key, so the APK from the site can not
     *  update it: Play updates it), otherwise "apk". */
    private fun installSource(): String = try {
        val inst = if (Build.VERSION.SDK_INT >= 30) packageManager.getInstallSourceInfo(packageName).installingPackageName
                   else @Suppress("DEPRECATION") packageManager.getInstallerPackageName(packageName)
        if (inst == "com.android.vending") "play" else "apk"
    } catch (e: Exception) { "apk" }

    private fun js(code: String) = web.post { web.evaluateJavascript(code, null) }
    private fun toastJs(msg: String) = js("window.HX&&window.HX.toast&&window.HX.toast(${JSONObject.quote(msg)})")

    private fun openExternal(u: Uri) {
        // security: only normal web links, e-mail and phone; never intent:, file:, content: or javascript:
        if (u.scheme?.lowercase() !in setOf("https", "http", "mailto", "tel")) return
        try { startActivity(Intent(Intent.ACTION_VIEW, u).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        catch (e: Exception) { Toast.makeText(this, "Nuk u hap lidhja", Toast.LENGTH_SHORT).show() }
    }

    private fun bytesFromDataUrl(s: String): ByteArray? {
        val i = s.indexOf(','); if (i < 0) return null
        return try { Base64.decode(s.substring(i + 1), Base64.DEFAULT) } catch (e: Exception) { null }
    }

    inner class Bridge {
        @JavascriptInterface
        fun post(json: String) {
            val m = try { JSONObject(json) } catch (e: Exception) { return }
            runOnUiThread { if (web.url?.startsWith("https://appassets.androidplatform.net/") == true) handle(m) }
        }
    }

    private fun handle(m: JSONObject) {
        when (m.optString("t")) {
            "vib" -> {
                val v = getSystemService(Vibrator::class.java)
                if (Build.VERSION.SDK_INT >= 26) v?.vibrate(VibrationEffect.createOneShot(25, VibrationEffect.DEFAULT_AMPLITUDE))
                else @Suppress("DEPRECATION") v?.vibrate(25)
            }
            "copy" -> {
                val cm = getSystemService(ClipboardManager::class.java)
                cm?.setPrimaryClip(ClipData.newPlainText("Hoxhallarët Tanë", m.optString("text")))
            }
            "share" -> share(m.optString("text"), m.optString("image"))
            "save" -> save(m.optString("image"))
            "video" -> openExternal(Uri.parse("https://www.youtube.com/watch?v=" + m.optString("id")))
            "ntfFix" -> askNext(true)
            "ntfState" -> ntfState()
            // reading or listening to the Qur'an: the screen does not go dark by itself (the power button still works)
            "awake" -> if (m.optBoolean("on")) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            "rz" -> PlayService.state(applicationContext, m)      // the recitation: awake with the screen off, buttons of the car
            // home-screen widget: the table of the chosen city; "widgetPin" = the button "Vendose në ekran"
            "widget" -> { val c = applicationContext; Thread { WidgetData.save(c, m); WidgetData.refresh(c) }.start() }
            // ayah / hadith on the phone's screen: the texts, how often, and the button "Vendose ajetin në ekran"
            "ekran" -> { val c = applicationContext; Thread { AyahScreen.save(c, m); AyahScreen.refresh(c) }.start() }
            "ekranPin" -> web.postDelayed({ AyahScreen.pin(this) }, 300)
            "widgetPin" -> { pinAsk = true; web.postDelayed({ WidgetData.pin(this) }, 300) }
            "notif" -> {
                PrayerNotifications.scheduleBg(this, m)
                if (m.optBoolean("on")) askNext(false) else ntfState()
            }
        }
    }

    private fun share(text: String, image: String) {
        val send = Intent(Intent.ACTION_SEND)
        val bytes = if (image.isNotEmpty()) bytesFromDataUrl(image) else null
        if (bytes != null) {
            val dir = File(cacheDir, "share").apply { mkdirs() }
            val f = File(dir, "hoxhallaret.png"); f.writeBytes(bytes)
            val uri = FileProvider.getUriForFile(this, "$packageName.files", f)
            send.type = "image/png"; send.putExtra(Intent.EXTRA_STREAM, uri); send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (text.isNotEmpty()) send.putExtra(Intent.EXTRA_TEXT, text)
        } else {
            send.type = "text/plain"; send.putExtra(Intent.EXTRA_TEXT, text)
        }
        startActivity(Intent.createChooser(send, "Shpërndaj"))
    }

    private fun save(image: String) {
        val bytes = bytesFromDataUrl(image) ?: return
        if (Build.VERSION.SDK_INT < 29) { share("", image); return }
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "hoxhallaret-${System.currentTimeMillis()}.png")
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Hoxhallaret")
        }
        val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return
        contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
        toastJs("Fotografia u ruajt te Galeria")
    }

    companion object {
        /** Below this WebView/Chrome version the app asks to update the engine (still works without it). */
        const val MIN_WEBVIEW = 70
        /** Below this the page cannot run at all (its code needs Chrome 58+, CSS variables need 49+). */
        const val MIN_RUNNABLE = 58

        /** Page state for the automatic tests (read-only: it changes nothing on the page). */
        val STATE_JS = """
            (function () {
              var on = [].slice.call(document.querySelectorAll('.view')).filter(function (x) { return x.classList.contains('on'); })
                .map(function (x) { var c = getComputedStyle(x); return x.id + '/h' + x.offsetHeight + '/' + c.display + '/o' + c.opacity; });
              var onb = document.querySelector('.onb');
              var mid = document.elementFromPoint(innerWidth / 2, innerHeight / 3);
              return 'hash=' + location.hash + ' on=' + (on.join(',') || 'none') + ' y=' + Math.round(pageYOffset) +
                ' mid=' + (mid ? (mid.id || mid.className || mid.tagName).toString().slice(0, 30) : '-') +
                ' onb=' + (onb ? (onb.hidden ? 'hidden' : 'shown') : 'no') +
                ' html=' + document.documentElement.className + ' wv=' + (navigator.userAgent.match(/Chrome\/(\d+)/) || [])[1] +
                ' cn=' + localStorage.getItem('hx-cn') + ' mp=' + localStorage.getItem('hx-mPage') + ' pal=' + localStorage.getItem('hx-pal') +
                ' err=' + JSON.stringify((window.__errs || []).slice(0, 5));
            })()
        """.trimIndent()

        /** Injected before the site's scripts: same contract as the iPhone app (window.webkit.messageHandlers.hx). */
        val BRIDGE_JS = """
            (function () {
              if (window.HX_APP) return;
              window.HX_APP = true; window.HX_ANDROID = true;
              var post = function (m) { try { var s = JSON.stringify(m); if (HXA.postMessage) HXA.postMessage(s); else HXA.post(s); } catch (e) {} };
              window.webkit = window.webkit || {}; window.webkit.messageHandlers = { hx: { postMessage: post } };
              var SITE = 'https://hoxhallaret.github.io/';
              var fixUrl = function (s) { return String(s || '').replace(/https:\/\/appassets\.androidplatform\.net\/assets\/www\/[^\s]*/g, SITE); };
              var toDataURL = function (b) { return new Promise(function (r) { var f = new FileReader(); f.onload = function () { r(f.result); }; f.readAsDataURL(b); }); };
              document.documentElement.classList.add('in-app');
              var css = document.createElement('style'); css.textContent = '[data-install]{display:none!important}';
              document.addEventListener('DOMContentLoaded', function () { document.head.appendChild(css); });
              try { Object.defineProperty(navigator, 'clipboard', { configurable: true, value: { writeText: function (t) { post({ t: 'copy', text: fixUrl(t) }); return Promise.resolve(); } } }); } catch (e) {}
              navigator.share = function (d) { d = d || {}; var m = { t: 'share', text: fixUrl([d.title, d.text, d.url].filter(Boolean).join('\n')) };
                if (d.files && d.files.length) return toDataURL(d.files[0]).then(function (u) { m.image = u; post(m); }); post(m); return Promise.resolve(); };
              navigator.canShare = function () { return true; };
              navigator.vibrate = function () { post({ t: 'vib' }); return true; };
              var aClick = HTMLAnchorElement.prototype.click;
              HTMLAnchorElement.prototype.click = function () {
                if (this.download && /^(blob|data):/.test(this.href)) { fetch(this.href).then(function (r) { return r.blob(); }).then(toDataURL).then(function (u) { post({ t: 'save', image: u }); }); return; }
                return aClick.call(this);
              };
              document.addEventListener('click', function (e) {
                var b = e.target && e.target.closest && e.target.closest('[data-vid]');
                if (b && navigator.onLine) { e.stopImmediatePropagation(); e.preventDefault(); post({ t: 'video', id: b.dataset.vid }); }
              }, true);
            })();
        """.trimIndent()
    }
}
