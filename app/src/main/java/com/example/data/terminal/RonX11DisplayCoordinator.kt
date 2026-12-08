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
import com.example.util.DevicePerformanceProfile
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Process-wide coordinator bridging [RonVncServerController] (real Termux `Xvnc` + built-in RFB viewer)
 * with:
 * 1. Auto-opening the dedicated [TermuxX11DisplayActivity] window whenever any GUI app in any language
 *    (Python Tkinter/Pygame/Qt/Matplotlib, C/C++ X11/GTK/SDL2, Java Swing, Go, Rust, Ruby, etc.) renders UI.
 * 2. Showing a clickable GUI notification with "Open Window" and "Close GUI" actions so the user
 *    can switch seamlessly between Editor/Terminal and the live GUI display at any time.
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
    private var installTigerVncRunner: (() -> Unit)? = null

    @Volatile
    private var lastAutoLaunchAtMs: Long = 0L

    fun init(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        if (initialized.compareAndSet(false, true)) {
            createNotificationChannel(ctx)
            RonVncServerController.setGuiContentCallback { displayNumber, desktopName, autoOpen ->
                notifyGuiActive(displayNumber, desktopName, autoOpen)
            }
        }
        // Pre-warm Xvnc :1 silently in background if tigervnc is already installed
        Thread {
            if (RonVncServerController.refreshInstallStatus()) {
                RonVncServerController.ensureXvncStarted(
                    displayNumber = RonVncServerController.DEFAULT_DISPLAY_NUMBER,
                    width = DevicePerformanceProfile.x11DefaultWidth,
                    height = DevicePerformanceProfile.x11DefaultHeight
                )
            }
        }.start()
    }

    fun setGuiCommandRunner(runner: ((displayNumber: Int, command: String) -> Unit)?) {
        guiCommandRunner = runner
    }

    fun setInstallTigerVncRunner(runner: (() -> Unit)?) {
        installTigerVncRunner = runner
    }

    fun dispatchGuiCommand(displayNumber: Int, command: String): Boolean {
        val runner = guiCommandRunner ?: return false
        runner(displayNumber, command)
        return true
    }

    fun triggerInstallTigerVnc(): Boolean {
        val runner = installTigerVncRunner ?: return false
        runner()
        return true
    }

    fun notifyGuiActive(
        displayNumber: Int = RonVncServerController.DEFAULT_DISPLAY_NUMBER,
        label: String = "",
        autoOpen: Boolean = true
    ) {
        val ctx = appContext ?: return
        showOrUpdateGuiNotification(ctx, displayNumber, label)
        if (autoOpen) {
            mainHandler.post {
                val now = System.currentTimeMillis()
                if (!TermuxX11DisplayActivity.isForeground ||
                    TermuxX11DisplayActivity.currentDisplayNumber != displayNumber
                ) {
                    if (now - lastAutoLaunchAtMs > 500L) {
                        lastAutoLaunchAtMs = now
                        openDisplayActivity(ctx, displayNumber)
                    }
                }
            }
        }
    }

    fun openDisplayActivity(
        context: Context,
        displayNumber: Int = RonVncServerController.DEFAULT_DISPLAY_NUMBER
    ) {
        val appCtx = context.applicationContext
        val intent = createDisplayActivityIntent(appCtx, displayNumber)
        runCatching {
            appCtx.startActivity(intent)
        }.onFailure { err ->
            Log.w(TAG, "Unable to open TermuxX11DisplayActivity: ${err.message}")
        }
    }

    fun createDisplayActivityIntent(context: Context, displayNumber: Int): Intent {
        return Intent(context, TermuxX11DisplayActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(TermuxX11DisplayActivity.EXTRA_DISPLAY_NUMBER, displayNumber)
        }
    }

    fun showOrUpdateGuiNotification(
        context: Context,
        displayNumber: Int,
        windowTitle: String = ""
    ) {
        createNotificationChannel(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return

        val openIntent = createDisplayActivityIntent(context, displayNumber)
        val openPendingIntent = PendingIntent.getActivity(
            context,
            REQ_OPEN_X11_ACTIVITY,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val closeIntent = Intent(context, RonTerminalForegroundService::class.java).apply {
            action = RonTerminalForegroundService.ACTION_CLOSE_X11_GUI
            putExtra(TermuxX11DisplayActivity.EXTRA_DISPLAY_NUMBER, displayNumber)
        }
        val closePendingIntent = PendingIntent.getService(
            context,
            REQ_CLOSE_X11_GUI,
            closeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val cleanTitle = windowTitle.trim().takeIf { it.isNotEmpty() && !it.startsWith("Display :") }
        val title = if (cleanTitle != null) {
            context.getString(R.string.x11_notification_title_named, cleanTitle, displayNumber)
        } else {
            context.getString(R.string.x11_notification_title_default, displayNumber)
        }
        val body = context.getString(
            R.string.x11_notification_body,
            1,
            RonVncServerController.displayEnvFor(displayNumber)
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
            Log.w(TAG, "Unable to show GUI notification: ${err.message}")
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
