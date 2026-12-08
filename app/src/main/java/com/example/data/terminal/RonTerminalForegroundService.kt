package com.example.data.terminal

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R

/**
 * Foreground service modeled after TermuxService so RonIDE's embedded terminal sessions
 * stay alive in the foreground/background and display an ongoing notification with
 * "Exit" and "Acquire/Release wakelock" controls.
 */
class RonTerminalForegroundService : Service() {

    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var sessionCount: Int = 1

    override fun onCreate() {
        super.onCreate()
        isServiceRunning = true
        createNotificationChannel()
        startInForeground()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_SERVICE -> {
                Log.d(TAG, "Exit requested from terminal notification")
                releaseLocks()
                RonX11DisplayCoordinator.cancelGuiNotification(this)
                Thread {
                    runCatching { com.termux.x11.TermuxX11Manager.getInstance().shutdownAll() }
                }.start()
                // Notify ViewModel / TermuxSessionManager to terminate all running sessions cleanly
                onExitAllSessionsListener?.invoke()
                stopForegroundCompat()
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_CLOSE_X11_GUI -> {
                val disp = intent.getIntExtra(
                    com.example.ui.TermuxX11DisplayActivity.EXTRA_DISPLAY_NUMBER,
                    0
                )
                RonX11DisplayCoordinator.cancelGuiNotification(this)
                Thread {
                    runCatching {
                        com.termux.x11.TermuxX11Manager.getInstance().stopDisplay(disp)
                    }
                }.start()
                if (sessionCount <= 0 && wakeLock == null) {
                    stopForegroundCompat()
                    stopSelf()
                }
                return START_NOT_STICKY
            }

            ACTION_WAKE_LOCK -> {
                acquireLocks()
                updateNotification()
            }

            ACTION_WAKE_UNLOCK -> {
                releaseLocks()
                if (sessionCount <= 0) {
                    stopForegroundCompat()
                    stopSelf()
                    return START_NOT_STICKY
                }
                updateNotification()
            }

            ACTION_UPDATE_SESSIONS -> {
                val count = intent.getIntExtra(EXTRA_SESSION_COUNT, currentSessionCount)
                sessionCount = count.coerceAtLeast(0)
                if (sessionCount <= 0 && wakeLock == null) {
                    stopForegroundCompat()
                    stopSelf()
                    return START_NOT_STICKY
                }
                startInForeground()
            }

            else -> {
                sessionCount = currentSessionCount.coerceAtLeast(1)
                startInForeground()
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        isServiceRunning = false
        releaseLocks()
        stopForegroundCompat()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startInForeground() {
        val notification = buildNotification()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to promote terminal service to foreground", e)
        }
    }

    private fun updateNotification() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        try {
            nm.notify(NOTIFICATION_ID, buildNotification())
        } catch (e: Exception) {
            Log.e(TAG, "Failed to update terminal notification", e)
        }
    }

    private fun stopForegroundCompat() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
        } catch (_: Exception) {
            // Ignore if already stopped
        }
    }

    @SuppressLint("WakelockTimeout")
    private fun acquireLocks() {
        if (wakeLock == null) {
            runCatching {
                val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
                wakeLock = pm?.newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK,
                    "RonIDE:TerminalWakeLock"
                )?.apply {
                    setReferenceCounted(false)
                    acquire()
                }
            }
        }
        if (wifiLock == null) {
            runCatching {
                val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                } else {
                    @Suppress("DEPRECATION")
                    WifiManager.WIFI_MODE_FULL_HIGH_PERF
                }
                wifiLock = wm?.createWifiLock(mode, "RonIDE:TerminalWifiLock")?.apply {
                    setReferenceCounted(false)
                    acquire()
                }
            }
        }
    }

    private fun releaseLocks() {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
        wakeLock = null
        runCatching {
            if (wifiLock?.isHeld == true) wifiLock?.release()
        }
        wifiLock = null
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val existing = nm.getNotificationChannel(CHANNEL_ID)
        if (existing != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.terminal_notification_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.terminal_notification_channel_desc)
            setShowBadge(false)
            enableLights(false)
            enableVibration(false)
            setSound(null, null)
        }
        nm.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            action = Intent.ACTION_MAIN
            addCategory(Intent.CATEGORY_LAUNCHER)
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
        }
        val contentPendingIntent = PendingIntent.getActivity(
            this,
            REQ_OPEN_APP,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val count = sessionCount.coerceAtLeast(0)
        val wakeHeld = wakeLock?.isHeld == true
        val baseText = when (count) {
            0 -> getString(R.string.terminal_notification_sessions_zero)
            1 -> getString(R.string.terminal_notification_session_one)
            else -> getString(R.string.terminal_notification_sessions_many, count)
        }
        val contentText = if (wakeHeld) {
            "$baseText (${getString(R.string.terminal_notification_wakelock_held)})"
        } else {
            baseText
        }

        val exitIntent = Intent(this, RonTerminalForegroundService::class.java).apply {
            action = ACTION_STOP_SERVICE
        }
        val exitPendingIntent = PendingIntent.getService(
            this,
            REQ_EXIT,
            exitIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val wakeAction = if (wakeHeld) ACTION_WAKE_UNLOCK else ACTION_WAKE_LOCK
        val wakeTitle = getString(
            if (wakeHeld) R.string.terminal_notification_action_wake_unlock
            else R.string.terminal_notification_action_wake_lock
        )
        val wakeIcon = if (wakeHeld) {
            android.R.drawable.ic_lock_idle_lock
        } else {
            android.R.drawable.ic_lock_lock
        }
        val wakeIntent = Intent(this, RonTerminalForegroundService::class.java).apply {
            action = wakeAction
        }
        val wakePendingIntent = PendingIntent.getService(
            this,
            REQ_WAKE_TOGGLE,
            wakeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val priority = if (wakeHeld) {
            NotificationCompat.PRIORITY_HIGH
        } else {
            NotificationCompat.PRIORITY_LOW
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(com.termux.R.drawable.ic_service_notification)
            .setColor(0xFF38BDF8.toInt())
            .setContentTitle(getString(R.string.app_name))
            .setContentText(contentText)
            .setContentIntent(contentPendingIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setSilent(true)
            .setPriority(priority)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(
                android.R.drawable.ic_delete,
                getString(R.string.terminal_notification_action_exit),
                exitPendingIntent
            )
            .addAction(
                wakeIcon,
                wakeTitle,
                wakePendingIntent
            )
            .build()
    }

    companion object {
        private const val TAG = "RonTerminalFGS"
        private const val CHANNEL_ID = "ronide_terminal_sessions"
        private const val NOTIFICATION_ID = 1338

        private const val REQ_OPEN_APP = 100
        private const val REQ_EXIT = 101
        private const val REQ_WAKE_TOGGLE = 102

        const val ACTION_UPDATE_SESSIONS = "com.example.terminal.ACTION_UPDATE_SESSIONS"
        const val ACTION_STOP_SERVICE = "com.example.terminal.ACTION_STOP_SERVICE"
        const val ACTION_WAKE_LOCK = "com.example.terminal.ACTION_WAKE_LOCK"
        const val ACTION_WAKE_UNLOCK = "com.example.terminal.ACTION_WAKE_UNLOCK"
        const val ACTION_CLOSE_X11_GUI = "com.example.terminal.ACTION_CLOSE_X11_GUI"
        const val EXTRA_SESSION_COUNT = "extra_session_count"

        @Volatile
        private var currentSessionCount: Int = 0

        @Volatile
        private var isServiceRunning: Boolean = false

        @Volatile
        private var onExitAllSessionsListener: (() -> Unit)? = null

        fun setOnExitAllSessionsListener(listener: (() -> Unit)?) {
            onExitAllSessionsListener = listener
        }

        fun syncWithSessionCount(context: Context, activeCount: Int) {
            val appCtx = context.applicationContext
            val safeCount = activeCount.coerceAtLeast(0)
            currentSessionCount = safeCount

            if (safeCount <= 0) {
                if (isServiceRunning) {
                    val intent = Intent(appCtx, RonTerminalForegroundService::class.java).apply {
                        action = ACTION_UPDATE_SESSIONS
                        putExtra(EXTRA_SESSION_COUNT, 0)
                    }
                    runCatching { appCtx.startService(intent) }
                }
                return
            }

            val intent = Intent(appCtx, RonTerminalForegroundService::class.java).apply {
                action = ACTION_UPDATE_SESSIONS
                putExtra(EXTRA_SESSION_COUNT, safeCount)
            }
            runCatching {
                ContextCompat.startForegroundService(appCtx, intent)
            }.onFailure { err ->
                Log.w(TAG, "Unable to start terminal foreground service: ${err.message}")
            }
        }

        fun refreshIfRunning(context: Context) {
            if (currentSessionCount > 0) {
                syncWithSessionCount(context, currentSessionCount)
            }
        }

        fun stop(context: Context) {
            currentSessionCount = 0
            if (!isServiceRunning) return
            val appCtx = context.applicationContext
            runCatching {
                appCtx.stopService(Intent(appCtx, RonTerminalForegroundService::class.java))
            }
        }
    }
}
