package com.hoxhallarettane.app

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar

/**
 * Home-screen widgets (user 23 Dec 2026): "sa ka deri në Ikindi / Jaci". Big = countdown + the six times of the day,
 * small = countdown only. The page sends the table of the chosen city (namazi.js widgetSend), kept on the phone, so the
 * widget works for months without internet and without opening the app. The seconds are counted by the phone's own
 * Chronometer view: nothing of ours runs in the background; only one light alarm (it never wakes a sleeping phone)
 * turns the widget to the next prayer.
 */
object WidgetData {
    private const val PREFS = "widget"
    private val PRAY = intArrayOf(0, 2, 3, 4, 5)          // Sabahu, Dreka, Ikindia, Akshami, Jacia (1 = Lindja, not a prayer)

    class State(val city: String, val times: List<String>, val names: List<String>, val cur: Int,
                val target: Long, val prev: Long, val to: String, val at: String, val next: String)

    fun save(ctx: Context, m: JSONObject) {
        val d = m.optJSONArray("d") ?: return
        if (d.length() < 2) return
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("j", m.toString()).apply()
    }

    private fun key(c: Calendar) = String.format(java.util.Locale.US, "%04d-%02d-%02d", c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH))
    private fun millis(day: Calendar, hm: String): Long {
        val c = day.clone() as Calendar
        c.set(Calendar.HOUR_OF_DAY, hm.substringBefore(':').toInt()); c.set(Calendar.MINUTE, hm.substringAfter(':').toInt())
        c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0); return c.timeInMillis
    }
    private fun list(a: JSONArray?): List<String> = if (a == null) emptyList() else (0 until a.length()).map { a.optString(it) }

    /** null = the app was never opened after installing, or the table has no such day */
    fun state(ctx: Context, now: Long = System.currentTimeMillis()): State? = try {
        val j = JSONObject(ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("j", "{}") ?: "{}")
        val rows = HashMap<String, List<String>>()
        list(j.optJSONArray("d")).forEach { val p = it.split(' '); if (p.size == 7) rows[p[0]] = p.drop(1) }
        val names = list(j.optJSONArray("n")); val to = list(j.optJSONArray("to"))
        fun day(off: Int) = Calendar.getInstance().apply { timeInMillis = now; add(Calendar.DAY_OF_MONTH, off) }
        val today = day(0); val t = rows[key(today)]
        if (t == null || names.size < 7 || to.size < 7) null else {
            val fri = today.get(Calendar.DAY_OF_WEEK) == Calendar.FRIDAY
            val at = t.map { millis(today, it) }
            val i = PRAY.firstOrNull { at[it] > now }
            val last = PRAY.lastOrNull { at[it] <= now }
            val yRow = rows[key(day(-1))]; val nRow = rows[key(day(1))]
            val target: Long; val label: String; val hm: String; val nx = i ?: 0
            if (i != null) { target = at[i]; label = if (i == 2 && fri) to[6] else to[i]; hm = t[i] }
            else { val r = nRow ?: t; target = millis(day(1), r[0]); label = to[0]; hm = r[0] }
            val prev = if (last != null) at[last] else if (yRow != null) millis(day(-1), yRow[5]) else at[0] - 10 * 3600_000L
            State(j.optString("city"), t,
                names.take(6).mapIndexed { k, n -> if (k == 2 && fri) names[6] else n }, at.indexOfLast { it <= now }, target, prev, label, hm, if (nx == 2 && fri) names[6] else names[nx])
        }
    } catch (e: Exception) { null }

    private fun ids(ctx: Context, c: Class<*>) = AppWidgetManager.getInstance(ctx)?.getAppWidgetIds(ComponentName(ctx, c)) ?: IntArray(0)

    /** redraws every placed widget and sets the alarm for the next change; does nothing when no widget is placed */
    @Synchronized fun refresh(ctx: Context) {
        try {
            val m = AppWidgetManager.getInstance(ctx) ?: return
            val bigIds = ids(ctx, PrayerWidget::class.java); val smallIds = ids(ctx, PrayerWidgetSmall::class.java)
            if (bigIds.isEmpty() && smallIds.isEmpty()) return
            val s = state(ctx)
            bigIds.forEach { m.updateAppWidget(it, big(ctx, s, m.getAppWidgetOptions(it))) }
            smallIds.forEach { m.updateAppWidget(it, small(ctx, s)) }
            alarm(ctx, s)
        } catch (e: Exception) { android.util.Log.w("HXWIDGET", "refresh", e) }
    }

    private fun alarm(ctx: Context, s: State?) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        fun pi(id: Int) = PendingIntent.getBroadcast(ctx, id, Intent(ctx, PrayerWidget::class.java).setAction(ACTION), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val now = System.currentTimeMillis()
        // RTC (not RTC_WAKEUP): waits until the phone is awake by itself, so it costs no battery
        if (s != null) {
            if (PrayerNotifications.canExact(ctx)) am.setExact(AlarmManager.RTC, s.target + 500, pi(9001))
            // without the "Alarms & reminders" permission Android may come up to 10 minutes late: first change to the fixed time
            else if (s.target - now > NEAR) am.setWindow(AlarmManager.RTC, s.target - NEAR + 500, 10 * 60_000L, pi(9001))
            else am.setWindow(AlarmManager.RTC, s.target + 500, 60_000L, pi(9001))
        }
        am.set(AlarmManager.RTC, now + 10 * 60_000L, pi(9002))          // the thin progress line
    }

    private fun open(ctx: Context) = PendingIntent.getActivity(ctx, 9003,
        Intent(ctx, MainActivity::class.java).putExtra("startHash", "namazi").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    /** last minutes on a phone that does not allow exact alarms: "13:58 Ikindia" instead of a countdown that could go below zero */
    private const val NEAR = 12 * 60_000L
    private fun fixed(ctx: Context, s: State) = !PrayerNotifications.canExact(ctx) && s.target - System.currentTimeMillis() <= NEAR

    private fun count(ctx: Context, v: RemoteViews, s: State?) {
        if (s != null && Build.VERSION.SDK_INT >= 24 && !fixed(ctx, s)) {
            v.setViewVisibility(R.id.w_count, View.VISIBLE); v.setViewVisibility(R.id.w_time, View.GONE)
            v.setChronometerCountDown(R.id.w_count, true)
            v.setChronometer(R.id.w_count, SystemClock.elapsedRealtime() + (s.target - System.currentTimeMillis()), null, true)
        } else {          // Android 6 has no countdown view: the time of the next prayer
            v.setViewVisibility(R.id.w_count, View.GONE); v.setViewVisibility(R.id.w_time, View.VISIBLE)
            v.setTextViewText(R.id.w_time, s?.at ?: "—")
        }
    }

    private fun RemoteViews.label(ctx: Context, s: State?, dp: Float, at: Boolean) {
        val t = if (s == null) ctx.getString(R.string.widget_open) else if (fixed(ctx, s)) s.next else s.to
        setImageViewBitmap(R.id.w_to, if (s == null) WidgetArt.line(ctx, dp * 0.85f, t to false) else if (at && !fixed(ctx, s)) { val i = t.lastIndexOf(' ') + 1; WidgetArt.line(ctx, dp, t.take(i) to false, t.drop(i) to true, " " + s.at to false) } else WidgetArt.lastBold(ctx, dp, t))
        setContentDescription(R.id.w_to, if (s == null) t else "$t ${s.at}")
    }

    private fun small(ctx: Context, s: State?): RemoteViews = RemoteViews(ctx.packageName, R.layout.widget_small).apply {
        setOnClickPendingIntent(R.id.w_root, open(ctx)); count(ctx, this, s); label(ctx, s, 11.5f, true)
    }

    private fun big(ctx: Context, s: State?, o: Bundle?): RemoteViews = RemoteViews(ctx.packageName, R.layout.widget_big).apply {
        setOnClickPendingIntent(R.id.w_root, open(ctx)); count(ctx, this, s)
        // low cells (small phones, 5-6 rows): the logo gives its place to the countdown
        val h = o?.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0) ?: 0; val w = o?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0) ?: 0
        setViewVisibility(R.id.w_logo, if (h in 1..112) View.GONE else View.VISIBLE)
        // tall and wide cells (most new phones): bigger letters
        val roomy = h >= 170 && w >= 320
        for (id in intArrayOf(R.id.w_count, R.id.w_time)) setTextViewTextSize(id, android.util.TypedValue.COMPLEX_UNIT_DIP, if (roomy) 40f else if (w in 1..279) 29f else 35f)
        label(ctx, s, if (roomy) 16f else if (w in 1..279) 12.5f else 14.5f, false)
        setViewVisibility(R.id.w_grid, if (s == null) View.INVISIBLE else View.VISIBLE); setViewVisibility(R.id.w_bar, if (s == null) View.INVISIBLE else View.VISIBLE)
        if (s != null) {
            setImageViewBitmap(R.id.w_grid, WidgetArt.grid(ctx, s, ((if (w > 0) w else 320) - 32) * 0.5146f, ((if (h > 0) h else 150) - 26).coerceIn(60, 220).toFloat()))
            setContentDescription(R.id.w_grid, s.city + ": " + (0..5).joinToString { s.names[it] + " " + s.times[it] })
            val now = System.currentTimeMillis()
            setProgressBar(R.id.w_bar, 1000, ((now - s.prev) * 1000 / (s.target - s.prev).coerceAtLeast(1)).toInt().coerceIn(0, 1000), false)
        }
    }

    /** the button "Vendose në ekran": Android itself asks where to put the widget (Android 8+) */
    fun canPin(ctx: Context) = Build.VERSION.SDK_INT >= 26 && try { ctx.getSystemService(AppWidgetManager::class.java).isRequestPinAppWidgetSupported } catch (e: Exception) { false }
    fun placed(ctx: Context) = try { ids(ctx, PrayerWidget::class.java).isNotEmpty() || ids(ctx, PrayerWidgetSmall::class.java).isNotEmpty() } catch (e: Exception) { false }
    fun pin(ctx: Context) { if (Build.VERSION.SDK_INT >= 26 && canPin(ctx)) ctx.getSystemService(AppWidgetManager::class.java).requestPinAppWidget(ComponentName(ctx, PrayerWidget::class.java), null, null) }

    const val ACTION = "com.hoxhallarettane.app.WIDGET"
}

open class PrayerWidget : AppWidgetProvider() {
    override fun onReceive(ctx: Context, intent: Intent) {
        super.onReceive(ctx, intent)
        when (intent.action) { WidgetData.ACTION, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_BOOT_COMPLETED -> WidgetData.refresh(ctx) }
    }
    override fun onUpdate(ctx: Context, m: AppWidgetManager, ids: IntArray) { WidgetData.refresh(ctx) }
    override fun onAppWidgetOptionsChanged(ctx: Context, m: AppWidgetManager, id: Int, o: Bundle) { WidgetData.refresh(ctx) }
}

class PrayerWidgetSmall : PrayerWidget()
