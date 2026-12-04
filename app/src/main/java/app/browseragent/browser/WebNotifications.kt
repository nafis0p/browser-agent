package app.browseragent.browser

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import org.mozilla.geckoview.WebNotification
import org.mozilla.geckoview.WebNotificationDelegate

/**
 * Shows the notifications that websites send (after the user allowed them for the site) as normal
 * Android notifications. Tapping one opens the app.
 */
class WebNotifications(private val context: Context) : WebNotificationDelegate {
    private val manager = NotificationManagerCompat.from(context)
    private val ids = HashMap<String, Int>()
    private var nextId = 2000

    init {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(CHANNEL, "Website notifications", NotificationManager.IMPORTANCE_DEFAULT)
            (context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager)?.createNotificationChannel(channel)
        }
    }

    private fun idFor(notification: WebNotification): Int {
        val key = notification.tag ?: (notification.title + notification.text)
        return ids.getOrPut(key) { nextId++ }
    }

    override fun onShowNotification(notification: WebNotification) {
        if (!manager.areNotificationsEnabled()) {
            notification.dismiss()
            return
        }
        val id = idFor(notification)
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?.apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP) }
            ?: Intent()
        val tap = PendingIntent.getActivity(context, id, launch, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val built = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(notification.title ?: "")
            .setContentText(notification.text ?: "")
            .setContentIntent(tap)
            .setAutoCancel(true)
            .build()
        try {
            manager.notify(id, built)
            // Tells the page that its notification is shown.
            notification.show()
        } catch (e: SecurityException) {
            notification.dismiss()
        }
    }

    override fun onCloseNotification(notification: WebNotification) {
        manager.cancel(idFor(notification))
        notification.dismiss()
    }

    private companion object {
        const val CHANNEL = "web_notifications"
    }
}
