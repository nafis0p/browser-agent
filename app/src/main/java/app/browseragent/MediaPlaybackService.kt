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
import app.browseragent.browser.MediaPlaybackManager

/**
 * Keeps the app alive while media is playing with background playback turned on, so audio and
 * video continue when another app is in front or the screen is off. Its notification has Pause
 * and Close buttons. MediaPlaybackManager starts and stops it.
 */
class MediaPlaybackService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onTaskRemoved(rootIntent: Intent?) {
        // The browser was swiped away from the recent apps screen: stop playback and the service
        // instead of leaving audio running with no browser window to return to.
        MediaPlaybackManager.current?.stop()
        stopSelf()
        super.onTaskRemoved(rootIntent)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notification: Notification = MediaPlaybackManager.current?.notification()
            ?: NotificationCompat.Builder(this, MediaPlaybackManager.CHANNEL)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle("Playing media")
                .setOngoing(true)
                .build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(
                MediaPlaybackManager.NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
            )
        } else {
            startForeground(MediaPlaybackManager.NOTIFICATION_ID, notification)
        }
        return START_NOT_STICKY
    }
}

/** The Pause and Close buttons of the media notification. */
class MediaActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val manager = MediaPlaybackManager.current ?: return
        when (intent.getStringExtra("op")) {
            "pause" -> manager.pause()
            "stop" -> manager.stop()
        }
    }
}
