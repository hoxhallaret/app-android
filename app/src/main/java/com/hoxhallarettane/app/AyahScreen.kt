package com.hoxhallarettane.app

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import org.json.JSONArray
import org.json.JSONObject
import java.util.TimeZone

/**
 * Ayah / hadith on the phone's own screen (user 30 Dec 2026: "ta vendosësh në ekran … të bën kujtesë me hadithe, ajete, praktik, modern"):
 * a home-screen widget and a quiet reminder on the lock screen. The page sends the short texts once (namazi.js ekSend); they stay on the
 * phone, so everything works without internet and without opening the app. Same text on both at the same time.
 */
object AyahScreen {
    private const val PREFS = "ekran"
    private const val CH = "ekran_ajeti"
    private const val NID = 8800
    const val ACTION = "com.hoxhallarettane.app.EKRAN"

    private class St(val on: Boolean, val every: Long, val bg: Int, val items: JSONArray)

    fun save(ctx: Context, m: JSONObject) {
        val items = m.optJSONArray("i") ?: return
        if (items.length() == 0) return
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("j", m.toString()).apply()
        if (!m.optBoolean("on")) NotificationManagerCompat.from(ctx).cancel(NID)
    }

    private fun load(ctx: Context): St? = try {
        val j = JSONObject(ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("j", "{}") ?: "{}")
        val a = j.optJSONArray("i")
        if (a == null || a.length() == 0) null
        else St(j.optBoolean("on"), j.optLong("e", 3).coerceIn(1, 24) * 3600_000L, try { Color.parseColor(j.optString("bg")) } catch (e: Exception) { 0xFF0E3A5A.toInt() }, a)
    } catch (e: Exception) { null }

    private fun slot(s: St, now: Long) = (now + TimeZone.getDefault().getOffset(now)) / s.every
    private fun ids(ctx: Context) = AppWidgetManager.getInstance(ctx)?.getAppWidgetIds(ComponentName(ctx, AyahWidget::class.java)) ?: IntArray(0)

    /** redraws the widget and, once per turn, the quiet reminder; sets one light alarm for the next text */
    @Synchronized fun refresh(ctx: Context) {
        try {
            val w = ids(ctx); val s = load(ctx)
            val m = AppWidgetManager.getInstance(ctx)
            if (s == null) { w.forEach { m?.updateAppWidget(it, view(ctx, null, "", "", null)) }; return }
            val now = System.currentTimeMillis(); val k = slot(s, now); val x = s.items.getJSONArray((k % s.items.length()).toInt())
            val head = x.optString(0); val text = x.optString(1)
            w.forEach { m?.updateAppWidget(it, view(ctx, s, head, text, m.getAppWidgetOptions(it))) }
            val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            if (s.on && p.getString("shown", "") != "$k|$text") { p.edit().putString("shown", "$k|$text").apply(); remind(ctx, head, text, s.every) }
            if (s.on || w.isNotEmpty()) {
                val at = (k + 1) * s.every - TimeZone.getDefault().getOffset(now) + 2000
                // RTC, not RTC_WAKEUP: waits until the phone is awake by itself, so it costs no battery
                ctx.getSystemService(AlarmManager::class.java)?.set(AlarmManager.RTC, at, PendingIntent.getBroadcast(ctx, 9101,
                    Intent(ctx, AyahWidget::class.java).setAction(ACTION), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            }
        } catch (e: Exception) { android.util.Log.w("HXWIDGET", "ayah", e) }
    }

    private fun open(ctx: Context, id: Int) = PendingIntent.getActivity(ctx, id,
        Intent(ctx, MainActivity::class.java).putExtra("startHash", "kreu").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    /** no sound, no vibration, one single reminder that changes its text (never a pile of them) */
    private fun remind(ctx: Context, head: String, text: String, every: Long) {
        if (Build.VERSION.SDK_INT >= 26) ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CH, ctx.getString(R.string.ayah_n), NotificationManager.IMPORTANCE_DEFAULT).apply {
                setSound(null, null); enableVibration(false); setShowBadge(false); lockscreenVisibility = Notification.VISIBILITY_PUBLIC })
        val n = NotificationCompat.Builder(ctx, CH).setSmallIcon(R.drawable.ic_stat_namaz).setContentTitle(head).setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text)).setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_REMINDER).setOnlyAlertOnce(true).setSilent(true).setShowWhen(false).setAutoCancel(true)
            .setTimeoutAfter(every + 3600_000L).setContentIntent(open(ctx, 9102)).build()
        try { NotificationManagerCompat.from(ctx).notify(NID, n) } catch (e: SecurityException) { }
    }

    private fun view(ctx: Context, s: St?, head: String, text: String, o: Bundle?) = RemoteViews(ctx.packageName, R.layout.widget_ayah).apply {
        setOnClickPendingIntent(R.id.a_root, open(ctx, 9103))
        setInt(R.id.a_bg, "setColorFilter", s?.bg ?: 0xFF0E3A5A.toInt())
        setTextViewText(R.id.a_head, head); setTextViewText(R.id.a_text, if (s == null) ctx.getString(R.string.widget_open) else text)
        val w = o?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0) ?: 0; val h = o?.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0) ?: 0
        // the whole text is always seen: the letters follow its length and the size of the widget
        val room = (if (w > 0) w else 300) * ((if (h > 0) h else 130) - 62).coerceAtLeast(48)
        val dp = Math.sqrt(room / (text.length.coerceAtLeast(30) * 0.80)).toFloat().coerceIn(12f, 21f)
        setTextViewTextSize(R.id.a_text, TypedValue.COMPLEX_UNIT_DIP, dp)
        val t = if (s == null) null else WidgetData.state(ctx)
        setViewVisibility(R.id.a_foot, if (t == null || h in 1..104) View.GONE else View.VISIBLE)
        if (t != null) setTextViewText(R.id.a_foot, "${t.next} ${t.at}")
    }

    fun pin(ctx: Context) { if (Build.VERSION.SDK_INT >= 26 && WidgetData.canPin(ctx)) ctx.getSystemService(AppWidgetManager::class.java).requestPinAppWidget(ComponentName(ctx, AyahWidget::class.java), null, null) }
}

class AyahWidget : AppWidgetProvider() {
    override fun onReceive(ctx: Context, intent: Intent) {
        super.onReceive(ctx, intent)
        when (intent.action) { AyahScreen.ACTION, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED -> AyahScreen.refresh(ctx) }
    }
    override fun onUpdate(ctx: Context, m: AppWidgetManager, ids: IntArray) { AyahScreen.refresh(ctx) }
    override fun onAppWidgetOptionsChanged(ctx: Context, m: AppWidgetManager, id: Int, o: Bundle) { AyahScreen.refresh(ctx) }
}
