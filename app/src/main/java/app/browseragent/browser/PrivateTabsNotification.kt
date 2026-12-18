package app.browseragent.browser

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import app.browseragent.MainActivity

/**
 * The ongoing notification shown while any private tab is open, like Chrome's incognito
 * notification. Tapping it brings the app back and closes every private tab.
 */
class PrivateTabsNotification(context: Context) {
    private val appContext: Context = context.applicationContext
    private val manager = NotificationManagerCompat.from(appContext)

    init {
        if (Build.VERSION.SDK_INT >= 26) {
            val system = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            system.createNotificationChannel(
                NotificationChannel(CHANNEL, "Private tabs", NotificationManager.IMPORTANCE_LOW),
            )
        }
    }

    /** Shows the notification while private tabs are open, and removes it when none are. */
    fun update(open: Boolean) {
        if (!open) {
            manager.cancel(ID)
            return
        }
        if (!manager.areNotificationsEnabled()) return
        val close = Intent(appContext, MainActivity::class.java).apply {
            action = MainActivity.ACTION_CLOSE_PRIVATE_TABS
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val tap = PendingIntent.getActivity(
            appContext,
            ID,
            close,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(appContext, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentTitle("Incognito is open")
            .setContentText("Tap to close")
            .setContentIntent(tap)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()
        try {
            manager.notify(ID, notification)
        } catch (e: SecurityException) {
            // Notifications are not allowed: private tabs still work without it.
        }
    }

    companion object {
        const val ID = 2998
        private const val CHANNEL = "private_tabs"
    }
}
