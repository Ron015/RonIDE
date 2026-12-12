package com.ronide.data.git

import android.Manifest
import android.annotation.SuppressLint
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
import com.ronide.MainActivity
import java.util.Locale

/**
 * Manages Android status-bar progress notifications for GitHub repository cloning,
 * especially when the user hides the clone dialog to run in the background.
 */
object GitCloneNotificationHelper {

    private const val PROGRESS_CHANNEL_ID = "ronide_git_clone_progress"
    private const val RESULT_CHANNEL_ID = "ronide_git_clone_result"
    private const val NOTIFICATION_ID = 4201

    private fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return

        if (nm.getNotificationChannel(PROGRESS_CHANNEL_ID) == null) {
            val progressChannel = NotificationChannel(
                PROGRESS_CHANNEL_ID,
                "GitHub Clone Progress",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Shows live download and file extraction progress while cloning GitHub repositories."
                setShowBadge(false)
            }
            nm.createNotificationChannel(progressChannel)
        }

        if (nm.getNotificationChannel(RESULT_CHANNEL_ID) == null) {
            val resultChannel = NotificationChannel(
                RESULT_CHANNEL_ID,
                "GitHub Clone Status",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Notifies when a GitHub repository clone finishes or fails."
            }
            nm.createNotificationChannel(resultChannel)
        }
    }

    private fun canPostNotifications(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return false
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    private fun openAppPendingIntent(context: Context, openProgress: Boolean): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            if (openProgress) {
                putExtra(MainActivity.EXTRA_OPEN_SECTION, MainActivity.EXTRA_NAV_CLONE_PROGRESS)
            }
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getActivity(context, if (openProgress) 4201 else 4202, intent, flags)
    }

    @SuppressLint("MissingPermission")
    fun showProgress(
        context: Context,
        repoName: String,
        branch: String,
        stageLabel: String,
        percent: Int,
        indeterminate: Boolean,
        bytesDownloaded: Long,
        totalBytes: Long,
        extractedFiles: Int,
        totalFiles: Int
    ) {
        ensureChannels(context)
        if (!canPostNotifications(context)) return

        val clampedPct = percent.coerceIn(0, 100)
        val detail = when {
            totalFiles > 0 -> "$stageLabel ($extractedFiles / $totalFiles files)"
            bytesDownloaded > 0L && totalBytes > 0L ->
                "$stageLabel (${formatBytes(bytesDownloaded)} / ${formatBytes(totalBytes)})"
            bytesDownloaded > 0L ->
                "$stageLabel (${formatBytes(bytesDownloaded)})"
            else -> stageLabel
        }

        val notification = NotificationCompat.Builder(context, PROGRESS_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Cloning $repoName ($branch)")
            .setContentText(detail)
            .setSubText("$clampedPct%")
            .setProgress(100, clampedPct, indeterminate)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setContentIntent(openAppPendingIntent(context, openProgress = true))
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
        }
    }

    @SuppressLint("MissingPermission")
    fun showCompleted(
        context: Context,
        repoName: String,
        branch: String,
        fileCount: Int
    ) {
        ensureChannels(context)
        if (!canPostNotifications(context)) return

        val notification = NotificationCompat.Builder(context, RESULT_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("Cloned $repoName")
            .setContentText("$fileCount files extracted from branch '$branch'. Tap to open in RonIDE.")
            .setAutoCancel(true)
            .setOngoing(false)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(openAppPendingIntent(context, openProgress = false))
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
        }
    }

    @SuppressLint("MissingPermission")
    fun showFailed(
        context: Context,
        repoName: String,
        errorMessage: String
    ) {
        ensureChannels(context)
        if (!canPostNotifications(context)) return

        val notification = NotificationCompat.Builder(context, RESULT_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setContentTitle("Clone failed: $repoName")
            .setContentText(errorMessage.ifBlank { "Unable to clone repository" })
            .setStyle(NotificationCompat.BigTextStyle().bigText(errorMessage.ifBlank { "Unable to clone repository" }))
            .setAutoCancel(true)
            .setOngoing(false)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(openAppPendingIntent(context, openProgress = true))
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
        }
    }

    fun cancel(context: Context) {
        runCatching {
            NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
        }
    }

    fun formatBytes(bytes: Long): String {
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024.0) return String.format(Locale.US, "%.2f MB", mb)
        val gb = mb / 1024.0
        return String.format(Locale.US, "%.2f GB", gb)
    }
}
