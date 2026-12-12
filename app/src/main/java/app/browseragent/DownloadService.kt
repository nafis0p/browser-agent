package app.browseragent

import android.app.Notification
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import app.browseragent.browser.DownloadNotifications

/**
 * Keeps the app alive while files are downloading, so a download does not stop when the app goes to
 * the background. Its notification shows how many files are downloading. It stops itself when
 * the downloads are done (DownloadNotifications stops it).
 */
class DownloadService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notification: Notification = DownloadNotifications.current?.summary()
            ?: NotificationCompat.Builder(this, "downloads_progress")
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle("Downloading")
                .setOngoing(true)
                .build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(
                DownloadNotifications.SERVICE_NOTIFICATION,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            startForeground(DownloadNotifications.SERVICE_NOTIFICATION, notification)
        }
        return START_NOT_STICKY
    }
}

/** The buttons of a download notification (Pause, Resume, Cancel, Retry). */
class DownloadActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val op = intent.getStringExtra("op") ?: return
        val id = intent.getStringExtra("id") ?: return
        DownloadNotifications.current?.handle(op, id)
    }
}
