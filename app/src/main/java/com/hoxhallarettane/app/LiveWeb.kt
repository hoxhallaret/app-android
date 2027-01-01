package com.hoxhallarettane.app

import android.content.Context
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * User 5 Dec 2026: "every change must reach Android too, by itself or with one button" — without a new APK.
 *
 * The app still opens its own copy (assets/www) at https://appassets.androidplatform.net/assets/www/ (same origin,
 * so the user's saved data stays). In the background it checks the live site (hoxhallaret.github.io/index.html).
 * When that is different, it downloads every file the new page names with ?v= (app.js?v=92, rregullat.css?v=51 …)
 * into the phone's own storage, and only when ALL of them are saved it switches to the new page (never half old,
 * half new). Then the page is told (HX.liveNew) and reloads itself or shows a button.
 *
 * Only for WebView 111+: older engines need the copy that the build makes for old phones (lowered JS/CSS fallbacks).
 * A new APK (newer than the saved copy) wins: the saved copy is dropped on the first start of a new APK.
 */
object LiveWeb {
    private const val SITE = "https://hoxhallaret.github.io/"
    const val MIN_WV = 111
    @Volatile private var busy = false
    @Volatile private var lastCheck = 0L

    private fun dir(ctx: Context) = File(ctx.filesDir, "live")
    private fun idx(ctx: Context) = File(dir(ctx), "index.html")
    private fun key(rel: String, q: String?) = (rel + if (q.isNullOrEmpty()) "" else "@" + q).replace(Regex("[^A-Za-z0-9._@=-]"), "_")
    private fun file(ctx: Context, rel: String, q: String?) = File(File(dir(ctx), "f"), key(rel, q))

    /** first start of a (new) APK: drop the copy saved by an older APK */
    fun init(ctx: Context, apkVersion: Long) {
        val tag = File(dir(ctx), "apk")
        val old = try { tag.readText().trim().toLong() } catch (e: Exception) { -1L }
        if (old != apkVersion) { dir(ctx).deleteRecursively(); dir(ctx).mkdirs(); tag.writeText(apkVersion.toString()) }
    }

    /** the live page if one was fully downloaded, else null (= use the APK's own copy) */
    fun index(ctx: Context): String? = try { idx(ctx).takeIf { it.exists() }?.readText(Charsets.UTF_8) } catch (e: Exception) { null }

    fun active(ctx: Context) = idx(ctx).exists()

    /** a file for the live page: saved copy, else from the site (then saved), else null (= the APK's own file) */
    fun open(ctx: Context, rel: String, q: String?): InputStream? {
        val f = file(ctx, rel, q)
        if (f.exists()) return f.inputStream()
        return if (download(SITE + rel + (if (q.isNullOrEmpty()) "" else "?$q"), f)) f.inputStream() else null
    }

    private fun get(url: String): ByteArray? = try {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 5000; c.readTimeout = 10000; c.useCaches = false
        c.setRequestProperty("Cache-Control", "no-cache")
        try { if (c.responseCode == 200) c.inputStream.use { it.readBytes() } else null } finally { c.disconnect() }
    } catch (e: Exception) { null }

    private fun download(url: String, to: File): Boolean {
        val b = get(url) ?: return false
        return try { to.parentFile?.mkdirs(); val t = File(to.path + ".tmp"); t.writeBytes(b); t.renameTo(to) } catch (e: Exception) { false }
    }

    /** background check; onNew runs (on this background thread) when a new page was switched on */
    fun check(ctx: Context, bundled: () -> String?, onNew: () -> Unit) {
        val now = System.currentTimeMillis()
        if (busy || now - lastCheck < 5 * 60_000) return
        busy = true; lastCheck = now
        Thread {
            var ok = false
            try {
                // 1 Jan 2027: the internet often comes a few seconds after the app opens; then try again at once, not after 5 minutes
                for (wait in longArrayOf(0, 4_000, 10_000, 20_000, 40_000)) { if (wait > 0) Thread.sleep(wait); ok = once(ctx, bundled, onNew); if (ok) break }
            } catch (e: Exception) {
            } finally { busy = false; if (!ok) lastCheck = 0L }   // still nothing: the next time he comes to the app it is tried again
        }.start()
    }

    /** one try; true = the phone has the newest page, false = no internet or a file did not come */
    private fun once(ctx: Context, bundled: () -> String?, onNew: () -> Unit): Boolean {
        val html = get(SITE + "index.html?t=${System.currentTimeMillis()}")?.toString(Charsets.UTF_8) ?: return false
        if (!html.contains("<head>") || !html.contains("app.js")) return false
        val cur = index(ctx) ?: bundled()
        if (html == cur) return true
        // every file of the new page with a version: all must be saved before the switch
        val refs = Regex("""(?:src|href)="([^"#:]+)\?([^"#]*v=[^"#]*)"""").findAll(html).map { it.groupValues[1] to it.groupValues[2] }.toSet()
        for ((rel, q) in refs) {
            val f = file(ctx, rel, q)
            if (!f.exists() && !download(SITE + rel + "?" + q, f)) return false
        }
        val t = File(dir(ctx), "index.html.tmp"); t.writeText(html, Charsets.UTF_8)
        if (!t.renameTo(idx(ctx))) return false
        // drop files of older pages (a file still needed is downloaded again when asked for)
        val keep = refs.map { key(it.first, it.second) }.toSet()
        File(dir(ctx), "f").listFiles()?.forEach { if (it.name !in keep) it.delete() }
        onNew()
        return true
    }
}
