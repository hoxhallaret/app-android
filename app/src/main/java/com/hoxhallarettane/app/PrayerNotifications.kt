package com.hoxhallarettane.app

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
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
    private const val MAX = 64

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
    }

    /** Android 12+: exact alarms need "Alarms & reminders"; without it Android may deliver the notification many minutes late. */
    fun canExact(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 31 || ctx.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    fun schedule(ctx: Context, m: JSONObject) {
        cancelAll(ctx)
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!m.optBoolean("on")) { prefs.edit().clear().apply(); return }
        prefs.edit().putString("items", (m.optJSONArray("items") ?: JSONArray()).toString())
            .putBoolean("vib", m.optBoolean("vib", false)).apply()
        arm(ctx)
    }

    fun arm(ctx: Context) {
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
            val pi = pending(ctx, n, it.optString("title"), it.optString("body"), vib, it.optString("hash", "namazi"))
            // exact, also when the phone sleeps (Doze); without the permission: the closest Android allows
            if (canExact(ctx)) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            n++
        }
    }

    private fun pending(ctx: Context, id: Int, title: String, body: String, vib: Boolean, hash: String): PendingIntent {
        val i = Intent(ctx, PrayerAlarmReceiver::class.java).putExtra("id", id).putExtra("title", title).putExtra("body", body).putExtra("vib", vib).putExtra("hash", hash)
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

    fun show(ctx: Context, id: Int, title: String, body: String, vib: Boolean, hash: String = "namazi") {
        createChannels(ctx)
        val open = PendingIntent.getActivity(ctx, 1000 + id,
            Intent(ctx, MainActivity::class.java).putExtra("startHash", hash.ifEmpty { "namazi" }).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val nb = NotificationCompat.Builder(ctx, if (vib) CH_SOUND else CH_SILENT)
            .setSmallIcon(R.drawable.ic_stat_namaz)
            .setColor(0xFFF07D1F.toInt())
            .setContentTitle(title).setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true).setContentIntent(open)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)          // full text on the lock screen
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setShowWhen(true).setWhen(System.currentTimeMillis())
            .setPriority(if (vib) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
        if (!vib) nb.setSilent(true)
        else if (Build.VERSION.SDK_INT < 26) nb.setDefaults(NotificationCompat.DEFAULT_SOUND or NotificationCompat.DEFAULT_VIBRATE)   // old Android: no channels
        try { NotificationManagerCompat.from(ctx).notify(2000 + id, nb.build()) } catch (e: SecurityException) { /* permission not granted */ }
    }
}

class PrayerAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        PrayerNotifications.show(ctx, intent.getIntExtra("id", 0), intent.getStringExtra("title") ?: "Koha e namazit",
            intent.getStringExtra("body") ?: "", intent.getBooleanExtra("vib", false), intent.getStringExtra("hash") ?: "namazi")
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) { PrayerNotifications.arm(ctx) }
}
