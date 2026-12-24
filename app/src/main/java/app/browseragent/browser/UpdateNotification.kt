package app.browseragent.browser

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import app.browseragent.MainActivity
import app.browseragent.data.ReleaseInfo
import app.browseragent.data.Updates

/**
 * A one-shot notification when GitHub has a newer release than the installed app. The wording is
 * picked at random so it feels like a friendly nudge rather than a system warning. Tapping it
 * opens the release in Browser Agent; a Download action opens the APK download directly.
 */
class UpdateNotification(context: Context) {
    private val appContext: Context = context.applicationContext
    private val manager = NotificationManagerCompat.from(appContext)

    init {
        if (Build.VERSION.SDK_INT >= 26) {
            val system = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            system.createNotificationChannel(
                NotificationChannel(CHANNEL, "App updates", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "Tells you when a newer Browser Agent release is available"
                },
            )
        }
    }

    /** Posts the notification. Returns false when notifications are not allowed or posting failed. */
    fun show(release: ReleaseInfo, installedVersion: String): Boolean {
        if (!manager.areNotificationsEnabled()) return false
        val v = Updates.versionLabel(release.tag)
        val title = listOf(
            "Hey, $v is available!",
            "You're lagging behind — update now! $v is out",
            "You are lagging behind — update now! $v is available",
            "$v just dropped",
            "New update: $v is ready",
            "Update time! $v is available",
            "Psst… $v is waiting for you",
            "Your browser wants an upgrade: $v",
            "A fresh version is here: $v",
        ).random()
        val text = listOf(
            "You have $installedVersion. Tap to see what's new and download it.",
            "You're running $installedVersion. Tap to grab the new APK from GitHub.",
            "Still on $installedVersion? Tap to update to $v.",
        ).random()
        val page = release.pageUrl.ifBlank { RELEASES_URL }
        val builder = NotificationCompat.Builder(appContext, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_RECOMMENDATION)
            .setAutoCancel(true)
            .setContentIntent(openInApp(page, REQ_PAGE))
        val apk = release.apkUrl
        if (apk != null) {
            builder.addAction(0, "Download update", openInApp(apk, REQ_APK))
        }
        return try {
            manager.notify(ID, builder.build())
            true
        } catch (e: SecurityException) {
            false
        }
    }

    /** Opens the URL in Browser Agent itself, where the download notification takes over. */
    private fun openInApp(url: String, requestCode: Int): PendingIntent {
        val intent = Intent(appContext, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            data = Uri.parse(url)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        return PendingIntent.getActivity(
            appContext,
            requestCode,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    companion object {
        const val ID = 2997
        private const val CHANNEL = "app_updates"
        private const val REQ_PAGE = 7101
        private const val REQ_APK = 7102
        private const val RELEASES_URL = "https://github.com/nafis0p/browser-agent/releases/latest"
    }
}
