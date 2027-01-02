package com.hoxhallarettane.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.BitmapFactory
import android.graphics.drawable.Icon
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import androidx.core.content.ContextCompat
import org.json.JSONObject

/**
 * The Qur'an goes on with the screen off (user 30 Dec 2026: "Kurani i lëshuar pa ndalë, telefoni fjetur, në makinë me Bluetooth").
 * The sound itself is played by the page (recit.js); this service only keeps the app awake while it plays, shows the
 * notification with ⏮ ⏯ ⏭ and passes on the buttons of the car, the headphones and the lock screen.
 */
class PlayService : Service() {
    private var ms: MediaSession? = null
    private var wake: PowerManager.WakeLock? = null
    private var wifi: WifiManager.WifiLock? = null
    private val h = Handler(Looper.getMainLooper())
    private val rest = Runnable { stopSelf() }          // paused for a long time: the notification goes away
    private val noisy = object : BroadcastReceiver() {  // the car / headphones were switched off: never loud from the phone itself
        override fun onReceive(c: Context, i: Intent) { if (i.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) send("pause") }
    }

    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate(); me = this
        if (Build.VERSION.SDK_INT >= 26) getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CH, "Recitimi i Kur'anit", NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false); lockscreenVisibility = Notification.VISIBILITY_PUBLIC })
        ms = MediaSession(this, "hoxhallaret").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() = send("play")
                override fun onPause() = send("pause")
                override fun onSkipToNext() = send("next")
                override fun onSkipToPrevious() = send("prev")
                override fun onFastForward() = send("next")
                override fun onRewind() = send("prev")
                override fun onStop() = send("pause")
                override fun onSeekTo(pos: Long) = send("@" + pos / 1000)
            }, h)
            isActive = true
        }
        wake = (getSystemService(POWER_SERVICE) as PowerManager).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "hoxhallaret:kurani").apply { setReferenceCounted(false) }
        try {
            @Suppress("DEPRECATION")
            wifi = (applicationContext.getSystemService(WIFI_SERVICE) as WifiManager).createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "hoxhallaret:kurani").apply { setReferenceCounted(false) }
        } catch (e: Exception) {}
        try { ContextCompat.registerReceiver(this, noisy, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), ContextCompat.RECEIVER_EXPORTED) } catch (e: Exception) {}
    }

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        front()
        val k = i?.action
        if (k != null && k.startsWith("rz.")) send(k.substring(3)) else if (waits > 0) waits--
        if (quit && waits == 0) stopSelf(id)          // stopped before it had really started: now it may go
        return START_NOT_STICKY
    }

    private fun front() {
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(NID, note(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK) else startForeground(NID, note())
        } catch (e: Exception) { Log.i("HXRZ", "front " + e.javaClass.simpleName) }
        update()
    }

    @Suppress("WakelockTimeout")
    private fun update() {
        val s = ms ?: return
        s.setMetadata(MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, title).putString(MediaMetadata.METADATA_KEY_ARTIST, sub)
            .putString(MediaMetadata.METADATA_KEY_ALBUM, "Hoxhallarët Tanë").putLong(MediaMetadata.METADATA_KEY_DURATION, if (dur > 0) dur else -1L).build())
        s.setPlaybackState(PlaybackState.Builder().setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
            PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or PlaybackState.ACTION_SEEK_TO or PlaybackState.ACTION_STOP)
            .setState(if (playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED, pos, if (playing) 1f else 0f).build())
        h.removeCallbacks(rest)
        // a moment between two surahs is no pause: the phone may fall asleep only after half a minute without sound
        h.removeCallbacks(sleep)
        if (playing) { wake?.acquire(); wifi?.acquire() } else { h.postDelayed(sleep, 30_000); h.postDelayed(rest, 20 * 60_000L) }
        try { getSystemService(NotificationManager::class.java).notify(NID, note()) } catch (e: Exception) {}
    }
    private val sleep = Runnable { free() }
    private fun free() { try { if (wake?.isHeld == true) wake?.release(); if (wifi?.isHeld == true) wifi?.release() } catch (e: Exception) {} }

    private fun act(k: String, icon: Int, name: String): Notification.Action {
        val pi = PendingIntent.getService(this, k.hashCode(), Intent(this, PlayService::class.java).setAction("rz.$k"), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return Notification.Action.Builder(Icon.createWithResource(this, icon), name, pi).build()
    }
    private fun note(): Notification {
        val open = PendingIntent.getActivity(this, 8800, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        @Suppress("DEPRECATION")
        val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CH) else Notification.Builder(this).setPriority(Notification.PRIORITY_LOW)
        b.setSmallIcon(R.drawable.ic_stat_namaz).setContentTitle(title).setContentText(sub).setContentIntent(open).setShowWhen(false).setOngoing(playing)
            .setVisibility(Notification.VISIBILITY_PUBLIC).setCategory(Notification.CATEGORY_TRANSPORT)
            .addAction(act("prev", android.R.drawable.ic_media_previous, "Surja para"))
            .addAction(if (playing) act("pause", android.R.drawable.ic_media_pause, "Ndalo") else act("play", android.R.drawable.ic_media_play, "Dëgjo"))
            .addAction(act("next", android.R.drawable.ic_media_next, "Surja tjetër"))
            .setStyle(Notification.MediaStyle().setMediaSession(ms?.sessionToken).setShowActionsInCompactView(0, 1, 2))
        try { b.setLargeIcon(BitmapFactory.decodeResource(resources, R.drawable.notif_logo)) } catch (e: Throwable) {}
        return b.build()
    }

    override fun onTaskRemoved(i: Intent?) { halt(this) }      // he swiped the app away: the page is gone, so is the sound

    override fun onDestroy() {
        me = null; h.removeCallbacksAndMessages(null); free()
        try { unregisterReceiver(noisy) } catch (e: Exception) {}
        ms?.isActive = false; ms?.release(); ms = null
        super.onDestroy()
    }

    companion object {
        private const val CH = "kurani"
        private const val NID = 8801
        private var me: PlayService? = null
        private var title = ""
        private var sub = ""
        private var dur = 0L
        private var pos = 0L
        @Volatile var playing = false
        /** the page (MainActivity) that really plays; set while it is alive */
        var page: ((String) -> Unit)? = null
        private fun send(k: String) { Log.i("HXRZ", "button $k"); page?.invoke(k) }

        /** the page says what is playing now */
        fun state(c: Context, m: JSONObject) {
            if (m.has("stop")) { halt(c); return }
            playing = m.optBoolean("on"); if (playing) quit = false; title = m.optString("title"); sub = m.optString("sub"); dur = m.optLong("d"); pos = m.optLong("p")
            Log.i("HXRZ", "on=$playing $title p=$pos d=$dur")
            val s = me
            if (s != null) s.update()
            else if (playing) try { ContextCompat.startForegroundService(c, Intent(c, PlayService::class.java)); waits++ } catch (e: Exception) { Log.i("HXRZ", "start " + e.javaClass.simpleName) }
        }

        // Android closes the whole app when a service is stopped after startForegroundService() but before it has shown
        // its notification (play, then stop at once, on a slow phone). Such a stop waits until onStartCommand.
        private var waits = 0
        private var quit = false
        fun halt(c: Context) {
            playing = false
            if (waits > 0) { quit = true; Log.i("HXRZ", "stop waits") } else c.stopService(Intent(c, PlayService::class.java))
        }
    }
}
