package com.hoxhallarettane.app

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.net.Uri
import android.widget.RemoteViews
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import org.json.JSONArray
import org.json.JSONObject

/**
 * Local prayer-time notifications. The page sends the next ~60 prayer times (from the bundled takvim),
 * they are stored and armed with AlarmManager, and re-armed after a reboot. Works offline.
 * Silent channel = no sound, no vibration (the default the owner asked for); sound channel = sound + vibration.
 */
object PrayerNotifications {
    private const val PREFS = "namaz"
    // v2 channels: shown on the lock screen (channel settings cannot be changed after creation, so new ids)
    private const val CH_SILENT = "namaz_silent2"
    private const val CH_SOUND = "namaz_sound2"
    // user 9 Dec 2026: with sound on, the prayer notification calls the ezan (his chosen recording, res/raw/ezan.ogg)
    private const val CH_EZAN = "namaz_ezan3"
    fun ezanUri(ctx: Context): Uri = Uri.parse("android.resource://${ctx.packageName}/${R.raw.ezan}")
    private const val MAX = 250          // Android: up to 30 days of prayers (the page sends them); iOS keeps 60

    fun createChannels(ctx: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        listOf("namaz_silent", "namaz_sound").forEach { nm.deleteNotificationChannel(it) }   // old channels (before 29 Nov)
        nm.createNotificationChannel(NotificationChannel(CH_SILENT, "Koha e namazit (pa zë)", NotificationManager.IMPORTANCE_DEFAULT).apply {
            setSound(null, null); enableVibration(false); lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            description = "Njoftim pa zë dhe pa vibrim kur hyn koha e namazit"
        })
        nm.createNotificationChannel(NotificationChannel(CH_SOUND, "Koha e namazit (me zë)", NotificationManager.IMPORTANCE_HIGH).apply {
            enableVibration(true); lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            description = "Njoftim me zë dhe vibrim kur hyn koha e namazit"
        })
        nm.createNotificationChannel(NotificationChannel(CH_EZAN, "Ezani kur hyn koha e namazit", NotificationManager.IMPORTANCE_HIGH).apply {
            setSound(ezanUri(ctx), AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            enableVibration(true); lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            description = "Thirret ezani kur hyn koha e namazit (fshije njoftimin për ta ndalur)"
        })
    }

    /** Android 12+: exact alarms need "Alarms & reminders"; without it Android may deliver the notification many minutes late. */
    fun canExact(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 31 || ctx.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    /** the sound button on a notification: every next notification with / without sound, the page learns it on open */
    @Synchronized fun setVib(ctx: Context, vib: Boolean) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("vib", vib).apply()
        arm(ctx)
    }

    /** one background line for arming (cancelAll = 250 look-ups): the screen never waits, the order stays the same */
    private val bg = java.util.concurrent.Executors.newSingleThreadExecutor()
    fun scheduleBg(ctx: Context, m: JSONObject) { val c = ctx.applicationContext; bg.execute { schedule(c, m) } }
    fun armBg(ctx: Context) { val c = ctx.applicationContext; bg.execute { arm(c) } }

    @Synchronized fun schedule(ctx: Context, m: JSONObject) {
        cancelAll(ctx)
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!m.optBoolean("on")) { prefs.edit().clear().apply(); return }
        prefs.edit().putString("items", (m.optJSONArray("items") ?: JSONArray()).toString())
            .putBoolean("vib", m.optBoolean("vib", false)).apply()
        arm(ctx)
    }

    /** user 18 Dec 2026: a friend got "Dreka" 3-4 times. arm() used to be called on every return to the app without
     *  clearing first: the list starts at the next prayer, so the numbers shifted and one prayer stayed armed 2-4 times.
     *  Now every arm clears all alarms first, so each notification has exactly one alarm. */
    @Synchronized fun arm(ctx: Context) {
        cancelAll(ctx)
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val items = JSONArray(prefs.getString("items", "[]") ?: "[]")
        val vib = prefs.getBoolean("vib", false)
        val am = ctx.getSystemService(AlarmManager::class.java)
        val now = System.currentTimeMillis()
        var n = 0
        for (i in 0 until items.length()) {
            if (n >= MAX) break
            val it = items.getJSONObject(i)
            val at = it.optLong("at") * 1000
            if (at <= now) continue
            val pi = pending(ctx, n, it, vib)
            // exact, also when the phone sleeps (Doze); without the permission: the closest Android allows
            if (canExact(ctx)) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            n++
        }
    }

    private fun pending(ctx: Context, id: Int, it: JSONObject, vib: Boolean): PendingIntent {
        val i = Intent(ctx, PrayerAlarmReceiver::class.java).putExtra("id", id).putExtra("title", it.optString("title"))
            .putExtra("body", it.optString("body")).putExtra("vib", vib).putExtra("hash", it.optString("hash", "namazi"))
            .putExtra("kicker", it.optString("kicker")).putExtra("big", it.optString("big")).putExtra("sub", it.optString("sub"))
            .putExtra("icon", it.optString("icon")).putExtra("ez", it.optInt("ez", 0) == 1)
        return PendingIntent.getBroadcast(ctx, id, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun cancelAll(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        for (id in 0 until MAX) {
            val i = Intent(ctx, PrayerAlarmReceiver::class.java)
            val pi = PendingIntent.getBroadcast(ctx, id, i, PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE)
            if (pi != null) { am.cancel(pi); pi.cancel() }
        }
    }

    /** never the same notification twice (phones that still hold extra alarms from the old builds) */
    @Synchronized private fun seen(ctx: Context, key: String): Boolean {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val o = try { JSONObject(p.getString("shown", "{}") ?: "{}") } catch (e: Exception) { JSONObject() }
        val keep = JSONObject()
        o.keys().forEach { k -> val t = o.optLong(k); if (now - t in 0..6 * 3600_000L) keep.put(k, t) }
        val dup = keep.has(key)
        if (!dup) keep.put(key, now)
        p.edit().putString("shown", keep.toString()).apply()
        return dup
    }

    fun show(ctx: Context, id: Int, title: String, body: String, vib: Boolean, hash: String = "namazi",
             kicker: String = "", big: String = "", sub: String = "", icon: String = "", ez: Boolean = false) {
        if (seen(ctx, "$title|$sub|${body.hashCode()}")) return
        createChannels(ctx)
        val open = PendingIntent.getActivity(ctx, 1000 + id,
            Intent(ctx, MainActivity::class.java).putExtra("startHash", hash.ifEmpty { "namazi" }).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val nb = NotificationCompat.Builder(ctx, if (!vib) CH_SILENT else if (ez) CH_EZAN else CH_SOUND)
            .setSmallIcon(R.drawable.ic_stat_namaz)
            .setColor(0xFFF07D1F.toInt())
            .setContentTitle(title).setContentText(body)
        if (big.isNotEmpty()) {
            // our own look (user's design, 30 Nov; 1 Jan 2027: only ONE icon, the app's own, drawn by the phone): small "EZANI PO THËRRET", the prayer's name big in the
            // middle, time and place under it. The system adds the app name and the time above it.
            // user 1 Jan 2027: the dhikr shows ONLY its name ("Dhikri i" light + "mbrëmjes" extra bold), a bit bigger
            val alone = kicker.isEmpty() && sub.isEmpty(); val cut = big.lastIndexOf(' ')
            val name: CharSequence = if (!alone || cut < 1) big else android.text.SpannableString(big).apply {
                setSpan(android.text.style.TypefaceSpan("sans-serif-light"), 0, cut, 0); setSpan(android.text.style.TypefaceSpan("sans-serif-black"), cut, big.length, 0) }
            fun rv(layout: Int) = RemoteViews(ctx.packageName, layout).apply {
                setTextViewText(R.id.kicker, kicker); setTextViewText(R.id.big, name); setTextViewText(R.id.sub, sub)
                if (kicker.isEmpty()) setViewVisibility(R.id.kicker, android.view.View.GONE)
                if (sub.isEmpty()) setViewVisibility(R.id.sub, android.view.View.GONE)
                if (alone) setTextViewTextSize(R.id.big, android.util.TypedValue.COMPLEX_UNIT_SP, if (layout == R.layout.notif_prayer) 21f else 25f)
            }
            nb.setStyle(NotificationCompat.DecoratedCustomViewStyle())
                .setCustomContentView(rv(R.layout.notif_prayer))
                .setCustomHeadsUpContentView(rv(R.layout.notif_prayer))
                .setCustomBigContentView(rv(R.layout.notif_prayer_big))
        } else nb.setStyle(NotificationCompat.BigTextStyle().bigText(body))
        nb
            .setAutoCancel(true).setContentIntent(open)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)          // full text on the lock screen
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setShowWhen(true).setWhen(System.currentTimeMillis())
            .setPriority(if (vib) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
        if (!vib) nb.setSilent(true)
        else if (Build.VERSION.SDK_INT < 26) {   // old Android: no channels
            if (ez) { nb.setSound(ezanUri(ctx)); nb.setDefaults(NotificationCompat.DEFAULT_VIBRATE) }
            else nb.setDefaults(NotificationCompat.DEFAULT_SOUND or NotificationCompat.DEFAULT_VIBRATE)
        }
        // the ezan plays until it ends; one button stops it (removing the notification stops its sound)
        if (vib && ez) {
            val stop = PendingIntent.getBroadcast(ctx, 7000 + id, Intent(ctx, StopEzanReceiver::class.java).putExtra("nid", 2000 + id),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            nb.addAction(0, "⏹ Ndal ezanin", stop)
        }
        // user 5 Dec: on every prayer notification one button to switch the sound: "Ndal zërin" / "Me zë" (all prayers)
        if (big.isNotEmpty()) {
            val act = PendingIntent.getBroadcast(ctx, 5000 + id, Intent(ctx, SoundToggleReceiver::class.java).putExtra("vib", !vib).putExtra("nid", 2000 + id),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            nb.addAction(0, if (vib) "🔕 Ndal zërin (të gjitha)" else "🔔 Me zë (të gjitha)", act)
        }
        try { NotificationManagerCompat.from(ctx).notify(2000 + id, nb.build()) } catch (e: SecurityException) { /* permission not granted */ }
    }
}

class PrayerAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        AyahScreen.refresh(ctx)
        WidgetData.refresh(ctx)          // a prayer has come in: the widget counts to the next one
        PrayerNotifications.show(ctx, intent.getIntExtra("id", 0), intent.getStringExtra("title") ?: "Koha e namazit",
            intent.getStringExtra("body") ?: "", intent.getBooleanExtra("vib", false), intent.getStringExtra("hash") ?: "namazi",
            intent.getStringExtra("kicker") ?: "", intent.getStringExtra("big") ?: "", intent.getStringExtra("sub") ?: "",
            intent.getStringExtra("icon") ?: "", intent.getBooleanExtra("ez", false))
    }
}

class StopEzanReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) { NotificationManagerCompat.from(ctx).cancel(intent.getIntExtra("nid", 0)) }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) { PrayerNotifications.arm(ctx); WidgetData.refresh(ctx); AyahScreen.refresh(ctx) }
}

class SoundToggleReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val vib = intent.getBooleanExtra("vib", false)
        PrayerNotifications.setVib(ctx, vib)
        NotificationManagerCompat.from(ctx).cancel(intent.getIntExtra("nid", 0))
        android.widget.Toast.makeText(ctx, if (vib) "Njoftimet e namazit tani me zë" else "Njoftimet e namazit tani pa zë", android.widget.Toast.LENGTH_LONG).show()
    }
}
