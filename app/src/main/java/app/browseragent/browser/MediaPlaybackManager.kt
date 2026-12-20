package app.browseragent.browser

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import app.browseragent.MainActivity
import app.browseragent.MediaActionReceiver
import app.browseragent.MediaPlaybackService
import app.browseragent.data.AppPrefs

/**
 * Keeps media playing while the app is in the background. When the "Play media in the background"
 * setting is on, a playing tab gets a media notification and a small foreground service keeps the
 * app alive so the page keeps playing. When the setting is off the service is stopped (and the
 * browser pauses media when it leaves the screen).
 */
class MediaPlaybackManager(
    context: Context,
    private val browser: BrowserController,
    private val prefs: AppPrefs,
    private val askPermission: (Array<String>, (Boolean) -> Unit) -> Unit,
) {
    private val appContext: Context = context.applicationContext
    private val manager = NotificationManagerCompat.from(appContext)
    private val sp = appContext.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
    private var serviceOn = false

    init {
        current = this
        if (Build.VERSION.SDK_INT >= 26) {
            val system = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            system.createNotificationChannel(
                NotificationChannel(CHANNEL, "Media playback", NotificationManager.IMPORTANCE_LOW),
            )
        }
    }

    /** Starts, updates or stops the playback service and its notification. */
    fun update() {
        val tab = if (prefs.backgroundPlayback) browser.playingMediaTab() else null
        if (tab == null) {
            stopService()
            return
        }
        askForPermissionOnce()
        val notification = notification(tab)
        if (manager.areNotificationsEnabled()) {
            try {
                manager.notify(NOTIFICATION_ID, notification)
            } catch (e: SecurityException) {
                // Notifications are not allowed; the foreground service still keeps audio playing.
            }
        }
        if (!serviceOn) {
            serviceOn = true
            try {
                ContextCompat.startForegroundService(
                    appContext,
                    Intent(appContext, MediaPlaybackService::class.java),
                )
            } catch (e: Exception) {
                serviceOn = false
            }
        }
    }

    /** The notification of the media that is playing now. */
    fun notification(tab: BrowserTab? = null): Notification {
        val current = tab ?: browser.playingMediaTab()
        val title = current?.mediaTitle?.takeIf { it.isNotBlank() }
            ?: current?.title?.takeIf { it.isNotBlank() }
            ?: "Playing media"
        val text = current?.mediaArtist?.takeIf { it.isNotBlank() }
            ?: "Playing in the background"
        return NotificationCompat.Builder(appContext, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(openApp())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .addAction(android.R.drawable.ic_media_pause, "Pause", control("pause"))
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Close", control("stop"))
            .build()
    }

    /** The Pause button of the notification. */
    fun pause() {
        browser.pausePlayingMedia()
    }

    /** The Close button of the notification. */
    fun stop() {
        browser.stopPlayingMedia()
        stopService()
    }

    /** Stops the service and notification (when the activity goes away). */
    fun release() {
        stopService()
        if (current === this) current = null
    }

    private fun stopService() {
        if (serviceOn) {
            serviceOn = false
            appContext.stopService(Intent(appContext, MediaPlaybackService::class.java))
        }
        manager.cancel(NOTIFICATION_ID)
    }

    private fun openApp(): PendingIntent {
        val launch = appContext.packageManager.getLaunchIntentForPackage(appContext.packageName)
            ?: Intent(appContext, MainActivity::class.java)
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return PendingIntent.getActivity(
            appContext,
            2,
            launch,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    private fun control(op: String): PendingIntent {
        val intent = Intent(appContext, MediaActionReceiver::class.java)
            .setAction(ACTION_CONTROL)
            .putExtra("op", op)
        return PendingIntent.getBroadcast(
            appContext,
            NOTIFICATION_ID * 31 + op.hashCode(),
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    /** Android 13 and newer: notifications need the permission of the user (asked once). */
    private fun askForPermissionOnce() {
        if (Build.VERSION.SDK_INT < 33) return
        if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return
        if (sp.getBoolean("media_notif_asked", false)) return
        sp.edit().putBoolean("media_notif_asked", true).apply()
        askPermission(arrayOf(Manifest.permission.POST_NOTIFICATIONS)) { }
    }

    companion object {
        const val NOTIFICATION_ID = 2997
        const val CHANNEL = "media_playback"
        const val ACTION_CONTROL = "app.browseragent.MEDIA_CONTROL"

        /** The one that is alive (used by the service and the notification buttons). */
        @Volatile
        var current: MediaPlaybackManager? = null
    }
}
