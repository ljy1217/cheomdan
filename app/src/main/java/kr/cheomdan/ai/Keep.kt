package kr.cheomdan.ai

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.IBinder
import android.os.PowerManager

/** 오래 걸리는 일(받기·옮기기·열기·공부)을 하는 동안, 다른 앱으로 가도 휴대폰이 인공지능 AI를 재우지 못하게 한다. */
class Keep : Service() {
    private var wake: PowerManager.WakeLock? = null
    private var wifi: WifiManager.WifiLock? = null
    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        startForeground(1, note(this, i?.getStringExtra("text") ?: "일하는 중"), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        if (wake == null) runCatching { wake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "cheomdan-ai:work").apply { acquire(3 * 3600_000L) } }
        @Suppress("DEPRECATION")
        if (wifi == null) runCatching { wifi = applicationContext.getSystemService(WifiManager::class.java).createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "cheomdan-ai:work").apply { acquire() } }
        // 켜지기도 전에 일이 끝났으면 바로 내린다(먼저 끄면 안드로이드가 앱을 꺼 버린다).
        running = true; if (!on) stopSelf()
        return START_NOT_STICKY
    }
    override fun onTimeout(id: Int, type: Int) { stopSelf() }
    override fun onDestroy() { running = false; runCatching { wake?.release() }; runCatching { wifi?.release() }; super.onDestroy() }

    companion object {
        private var on = false; private var running = false; private var last = ""
        private fun note(c: Context, text: String): Notification {
            val m = c.getSystemService(NotificationManager::class.java)
            m.createNotificationChannel(NotificationChannel("work", "인공지능 AI가 일하는 중", NotificationManager.IMPORTANCE_LOW))
            val open = PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            return Notification.Builder(c, "work").setSmallIcon(android.R.drawable.stat_sys_download).setContentTitle("인공지능 AI").setContentText(text).setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true).build()
        }
        /** text가 null이면 끝낸다. */
        fun set(c: Context, text: String?) {
            try {
                if (text == null) { if (on) { on = false; last = ""; if (running) c.stopService(Intent(c, Keep::class.java)) } }
                else if (!on) { on = true; last = text; try { c.startForegroundService(Intent(c, Keep::class.java).putExtra("text", text)) } catch (e: Exception) { on = false; throw e } }
                else if (text != last) { last = text; c.getSystemService(NotificationManager::class.java).notify(1, note(c, text)) }
            } catch (_: Exception) { /* 화면이 꺼진 사이에는 새로 켤 수 없다. 이어받기가 있으니 그대로 둔다. */ }
        }
    }
}
