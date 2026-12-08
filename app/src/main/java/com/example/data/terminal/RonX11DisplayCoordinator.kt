package com.example.data.terminal

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.app.NotificationCompat
import com.example.R
import com.example.ui.TermuxX11DisplayActivity
import com.termux.shared.termux.TermuxConstants
import com.termux.x11.TermuxX11Manager
import com.termux.x11.X11ProtocolTypes
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Process-wide coordinator bridging [TermuxX11Manager] with:
 * 1. Auto-opening the dedicated [TermuxX11DisplayActivity] window whenever any GUI app
 *    (Python Tkinter/Pygame/Qt, C/C++ X11/GTK/SDL2, Java Swing, Go, Rust, Ruby, etc.) maps a window.
 * 2. Showing a clickable GUI notification with "Open Window" and "Close GUI" actions so the user
 *    can switch between Editor/Terminal and the running GUI window at any time.
 */
object RonX11DisplayCoordinator {

    private const val TAG = "RonX11Coordinator"
    const val CHANNEL_ID_X11_GUI = "ronide_x11_gui_windows"
    const val NOTIFICATION_ID_X11_GUI = 1339

    private const val REQ_OPEN_X11_ACTIVITY = 200
    private const val REQ_CLOSE_X11_GUI = 201

    private val initialized = AtomicBoolean(false)
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var guiCommandRunner: ((displayNumber: Int, command: String) -> Unit)? = null

    @Volatile
    private var lastAutoLaunchAtMs: Long = 0L

    private val hostListener = object : TermuxX11Manager.HostListener {
        override fun onDisplaysUpdated(
            displays: List<X11ProtocolTypes.DisplaySnapshot>,
            activeDisplayNumber: Int
        ) {
            val ctx = appContext ?: return
            val activeWithGui = displays.firstOrNull { it.displayNumber == activeDisplayNumber && it.mappedWindows > 0 }
                ?: displays.firstOrNull { it.mappedWindows > 0 }

            if (activeWithGui != null) {
                showOrUpdateGuiNotification(ctx, activeWithGui)
            } else {
                cancelGuiNotification(ctx)
            }
        }

        override fun onGuiDisplayNeeded(displayNumber: Int) {
            val ctx = appContext ?: return
            val mgr = TermuxX11Manager.getInstance()
            val snap = mgr.getDisplay(displayNumber)?.snapshot()
            if (snap != null) {
                showOrUpdateGuiNotification(ctx, snap)
            }
            mainHandler.post {
                val now = System.currentTimeMillis()
                // Avoid duplicate rapid activity launches when a toolkit maps multiple top-level widgets
                if (!TermuxX11DisplayActivity.isForeground ||
                    TermuxX11DisplayActivity.currentDisplayNumber != displayNumber
                ) {
                    if (now - lastAutoLaunchAtMs > 250L) {
                        lastAutoLaunchAtMs = now
                        openDisplayActivity(ctx, displayNumber)
                    }
                }
            }
        }
    }

    fun init(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        val mgr = TermuxX11Manager.getInstance()
        val tmpDir = File(TermuxConstants.TERMUX_PREFIX_DIR, "tmp").absolutePath
        mgr.configureTmpDir(tmpDir)
        if (initialized.compareAndSet(false, true)) {
            createNotificationChannel(ctx)
            mgr.addHostListener(hostListener)
        }
        mgr.ensurePreSetupReadyAsync()
    }

    fun setGuiCommandRunner(runner: ((displayNumber: Int, command: String) -> Unit)?) {
        guiCommandRunner = runner
    }

    fun dispatchGuiCommand(displayNumber: Int, command: String): Boolean {
        val runner = guiCommandRunner ?: return false
        runner(displayNumber, command)
        return true
    }

    fun openDisplayActivity(context: Context, displayNumber: Int) {
        val appCtx = context.applicationContext
        val intent = createDisplayActivityIntent(appCtx, displayNumber)
        runCatching {
            appCtx.startActivity(intent)
        }.onFailure { err ->
            Log.w(TAG, "Unable to auto-open TermuxX11DisplayActivity: ${err.message}")
        }
    }

    fun createDisplayActivityIntent(context: Context, displayNumber: Int): Intent {
        return Intent(context, TermuxX11DisplayActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(TermuxX11DisplayActivity.EXTRA_DISPLAY_NUMBER, displayNumber)
        }
    }

    fun showOrUpdateGuiNotification(context: Context, snapshot: X11ProtocolTypes.DisplaySnapshot) {
        createNotificationChannel(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return

        val openIntent = createDisplayActivityIntent(context, snapshot.displayNumber)
        val openPendingIntent = PendingIntent.getActivity(
            context,
            REQ_OPEN_X11_ACTIVITY,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val closeIntent = Intent(context, RonTerminalForegroundService::class.java).apply {
            action = RonTerminalForegroundService.ACTION_CLOSE_X11_GUI
            putExtra(TermuxX11DisplayActivity.EXTRA_DISPLAY_NUMBER, snapshot.displayNumber)
        }
        val closePendingIntent = PendingIntent.getService(
            context,
            REQ_CLOSE_X11_GUI,
            closeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val windowTitle = snapshot.activeWindowTitle.takeIf { !it.isNullOrBlank() }
        val title = if (windowTitle != null) {
            context.getString(R.string.x11_notification_title_named, windowTitle, snapshot.displayNumber)
        } else {
            context.getString(R.string.x11_notification_title_default, snapshot.displayNumber)
        }
        val body = context.getString(
            R.string.x11_notification_body,
            snapshot.mappedWindows,
            snapshot.envValue
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID_X11_GUI)
            .setSmallIcon(com.termux.R.drawable.ic_service_notification)
            .setColor(0xFF38BDF8.toInt())
            .setContentTitle(title)
            .setContentText(body)
            .setContentIntent(openPendingIntent)
            .setOngoing(false)
            .setAutoCancel(false)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .addAction(
                android.R.drawable.ic_menu_view,
                context.getString(R.string.x11_notification_action_open),
                openPendingIntent
            )
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                context.getString(R.string.x11_notification_action_close),
                closePendingIntent
            )
            .build()

        runCatching {
            nm.notify(NOTIFICATION_ID_X11_GUI, notification)
        }.onFailure { err ->
            Log.w(TAG, "Unable to show X11 GUI notification: ${err.message}")
        }
    }

    fun cancelGuiNotification(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        runCatching {
            nm.cancel(NOTIFICATION_ID_X11_GUI)
        }
    }

    private fun createNotificationChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (nm.getNotificationChannel(CHANNEL_ID_X11_GUI) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID_X11_GUI,
            context.getString(R.string.x11_notification_channel_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = context.getString(R.string.x11_notification_channel_desc)
            setShowBadge(true)
            enableLights(false)
            enableVibration(false)
            setSound(null, null)
        }
        nm.createNotificationChannel(channel)
    }
}
