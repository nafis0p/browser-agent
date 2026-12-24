package app.browseragent.browser

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import app.browseragent.DownloadActionReceiver
import app.browseragent.DownloadService
import app.browseragent.MainActivity
import java.io.File
import java.util.Locale

/**
 * The notifications of the downloads. Every download that is running has one with a progress bar
 * and the buttons Pause and Cancel (a paused one: Resume and Cancel). A finished one becomes a
 * notification that opens the file when tapped, a failed one offers Retry. While anything is being
 * downloaded a small foreground service keeps the app alive, so downloads go on when the app is in
 * the background.
 */
class DownloadNotifications(
    context: Context,
    private val downloads: Downloads,
    private val askPermission: (Array<String>, (Boolean) -> Unit) -> Unit,
) : DownloadListener {
    private val context: Context = context.applicationContext
    private val manager = NotificationManagerCompat.from(this.context)
    private val sp = this.context.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)

    private val states = HashMap<String, DownloadItem>()
    private val lastShown = HashMap<String, Long>()
    private var lastSummary = 0L
    private var serviceOn = false

    init {
        current = this
        if (Build.VERSION.SDK_INT >= 26) {
            val system = this.context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            system.createNotificationChannel(
                NotificationChannel(CHANNEL_PROGRESS, "Downloads in progress", NotificationManager.IMPORTANCE_LOW),
            )
            system.createNotificationChannel(
                NotificationChannel(CHANNEL_DONE, "Finished downloads", NotificationManager.IMPORTANCE_DEFAULT),
            )
        }
    }

    // ---------------------------------------------------------------- what the downloads report

    override fun changed(item: DownloadItem) {
        val first = states[item.id] == null
        val before = states[item.id]?.state
        states[item.id] = item
        if (first && item.state == "running") askForPermissionOnce()

        val now = System.currentTimeMillis()
        val sameState = before == item.state
        // Progress of a running download changes many times a second; the notification is updated less often.
        if (!(item.state == "running" && sameState && now - (lastShown[item.id] ?: 0L) < 700L)) {
            lastShown[item.id] = now
            show(item)
        }
        syncService(now)
        if (item.state == "done" || item.state == "canceled") {
            states.remove(item.id)
            lastShown.remove(item.id)
        }
    }

    override fun removed(id: String) {
        states.remove(id)
        lastShown.remove(id)
        manager.cancel(idOf(id))
        syncService(System.currentTimeMillis())
    }

    // ---------------------------------------------------------------- the buttons of a notification

    /** Called by the receiver of the buttons (main thread). */
    fun handle(op: String, id: String) {
        when (op) {
            "pause" -> downloads.pause(id)
            "resume", "retry" -> downloads.resume(id)
            "cancel" -> downloads.cancel(id)
        }
    }

    private fun action(op: String, id: String): PendingIntent {
        val intent = Intent(context, DownloadActionReceiver::class.java)
            .setAction(ACTION)
            .putExtra("op", op)
            .putExtra("id", id)
        return PendingIntent.getBroadcast(
            context,
            id.hashCode() * 31 + op.hashCode(),
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    // ---------------------------------------------------------------- the notifications

    private fun idOf(id: String): Int = 3000 + (id.hashCode() and 0xFFFFF)

    private fun openApp(): PendingIntent? {
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return null
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return PendingIntent.getActivity(context, 1, launch, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    /** Opens the finished file in the app that handles it (PDFs open in this browser). */
    private fun openFile(item: DownloadItem): PendingIntent? {
        val pdf = isPdf(item.name, item.mime)
        val uri: Uri = when {
            item.uri.isNotBlank() -> Uri.parse(item.uri)
            item.path.isNotBlank() -> try {
                FileProvider.getUriForFile(context, context.packageName + ".files", File(item.path))
            } catch (e: Exception) {
                return openApp()
            }
            else -> return openApp()
        }
        val mime = when {
            pdf -> "application/pdf"
            item.mime.isNotBlank() -> item.mime
            else -> "*/*"
        }
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, mime)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        if (pdf) intent.setClass(context, MainActivity::class.java)
        return PendingIntent.getActivity(
            context,
            idOf(item.id),
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    private fun size(bytes: Long): String {
        if (bytes < 0) return "?"
        val mb = bytes / 1048576.0
        return if (mb >= 1) String.format(Locale.US, "%.1f MB", mb) else String.format(Locale.US, "%d KB", bytes / 1024)
    }

    private fun percent(item: DownloadItem): Int =
        if (item.total > 0) ((item.done * 100) / item.total).toInt().coerceIn(0, 100) else 0

    private fun show(item: DownloadItem) {
        if (!manager.areNotificationsEnabled()) return
        val id = idOf(item.id)
        try {
            when (item.state) {
                "running", "paused" -> {
                    val running = item.state == "running"
                    val b = NotificationCompat.Builder(context, CHANNEL_PROGRESS)
                        .setSmallIcon(android.R.drawable.stat_sys_download)
                        .setContentTitle(item.name)
                        .setOnlyAlertOnce(true)
                        .setOngoing(running)
                        .setCategory(NotificationCompat.CATEGORY_PROGRESS)
                        .setGroup(GROUP)
                        .setContentIntent(openApp())
                        .setContentText(
                            if (running) {
                                if (item.total > 0) size(item.done) + " of " + size(item.total) + "  \u00b7  " + percent(item) + "%" else size(item.done)
                            } else {
                                "Paused  \u00b7  " + size(item.done) + (if (item.total > 0) " of " + size(item.total) else "")
                            },
                        )
                    if (item.total > 0) b.setProgress(100, percent(item), false) else b.setProgress(0, 0, running)
                    if (running) b.addAction(0, "Pause", action("pause", item.id)) else b.addAction(0, "Resume", action("resume", item.id))
                    b.addAction(0, "Cancel", action("cancel", item.id))
                    manager.notify(id, b.build())
                }
                "saving" -> {
                    val b = NotificationCompat.Builder(context, CHANNEL_PROGRESS)
                        .setSmallIcon(android.R.drawable.stat_sys_download)
                        .setContentTitle(item.name)
                        .setContentText("Saving\u2026")
                        .setOnlyAlertOnce(true)
                        .setOngoing(true)
                        .setGroup(GROUP)
                        .setProgress(0, 0, true)
                    manager.notify(id, b.build())
                }
                "done" -> {
                    val b = NotificationCompat.Builder(context, CHANNEL_DONE)
                        .setSmallIcon(android.R.drawable.stat_sys_download_done)
                        .setContentTitle(item.name)
                        .setContentText("Download complete  \u00b7  " + size(item.total.coerceAtLeast(item.done)) + "  \u00b7  tap to open")
                        .setAutoCancel(true)
                        .setContentIntent(openFile(item))
                    manager.notify(id, b.build())
                }
                "failed" -> {
                    val b = NotificationCompat.Builder(context, CHANNEL_DONE)
                        .setSmallIcon(android.R.drawable.stat_notify_error)
                        .setContentTitle(item.name)
                        .setContentText("Download failed: " + item.error.ifBlank { "unknown error" })
                        .setAutoCancel(true)
                        .setContentIntent(openApp())
                        .addAction(0, "Retry", action("retry", item.id))
                    manager.notify(id, b.build())
                }
                else -> manager.cancel(id)
            }
        } catch (e: SecurityException) {
            // Notifications are not allowed: downloads go on without them.
        }
    }

    // ---------------------------------------------------------------- the service

    /** The notification of the foreground service: how many files are downloading and how far. */
    fun summary(): Notification {
        val running = states.values.filter { it.state == "running" }
        val known = running.filter { it.total > 0 }
        val done = known.sumOf { it.done }
        val total = known.sumOf { it.total }
        val text = if (total > 0) ((done * 100) / total).toString() + "%" else ""
        return NotificationCompat.Builder(context, CHANNEL_PROGRESS)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(
                if (running.size == 1) "Downloading 1 file" else "Downloading " + running.size + " files",
            )
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setGroup(GROUP)
            .setGroupSummary(true)
            .setContentIntent(openApp())
            .build()
    }

    /** Starts the service while something downloads and stops it when nothing does. */
    private fun syncService(now: Long) {
        val running = states.values.count { it.state == "running" }
        if (running > 0 && !serviceOn) {
            serviceOn = true
            try {
                ContextCompat.startForegroundService(context, Intent(context, DownloadService::class.java))
            } catch (e: Exception) {
                serviceOn = false
            }
        } else if (running == 0 && serviceOn) {
            serviceOn = false
            context.stopService(Intent(context, DownloadService::class.java))
        } else if (running > 0 && now - lastSummary > 1500L && manager.areNotificationsEnabled()) {
            lastSummary = now
            try {
                manager.notify(SERVICE_NOTIFICATION, summary())
            } catch (e: SecurityException) {
                // no notifications
            }
        }
    }

    /** Android 13 and newer: the notifications need the permission of the user (asked once). */
    private fun askForPermissionOnce() {
        if (Build.VERSION.SDK_INT < 33) return
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return
        if (sp.getBoolean("dl_notif_asked", false)) return
        sp.edit().putBoolean("dl_notif_asked", true).apply()
        askPermission(arrayOf(Manifest.permission.POST_NOTIFICATIONS)) { }
    }

    companion object {
        const val ACTION = "app.browseragent.DOWNLOAD_ACTION"
        const val SERVICE_NOTIFICATION = 2999
        private const val CHANNEL_PROGRESS = "downloads_progress"
        private const val CHANNEL_DONE = "downloads_done"
        private const val GROUP = "downloads"

        /** The one that is alive (used by the receiver of the buttons and by the service). */
        @Volatile
        var current: DownloadNotifications? = null
    }
}
