package com.example.ui

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.MainActivity
import com.example.data.model.EditorThemeId
import com.example.data.terminal.RonVncServerController
import com.example.data.terminal.RonX11DisplayCoordinator
import com.example.ui.components.TermuxX11DisplayScreen
import com.example.ui.theme.SpckStudioTheme
import com.example.util.DevicePerformanceProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Dedicated Android window Activity for rendering real X11 GUI applications from any language
 * (Python Tkinter/Pygame/Qt/Matplotlib, C/C++ X11/GTK/SDL2, Java Swing/AWT, Go, Rust, Ruby, etc.)
 * via Termux `Xvnc` + RonIDE's embedded RFB 3.8 viewer.
 */
class TermuxX11DisplayActivity : ComponentActivity() {

    private var requestedDisplayState = mutableIntStateOf(RonVncServerController.DEFAULT_DISPLAY_NUMBER)

    override fun onCreate(savedInstanceState: Bundle?) {
        DevicePerformanceProfile.init(applicationContext)
        RonX11DisplayCoordinator.init(applicationContext)
        super.onCreate(savedInstanceState)

        WindowCompat.setDecorFitsSystemWindows(window, true)
        window.setBackgroundDrawable(null)
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            window.setBackgroundBlurRadius(0)
        }

        val initialDisplay = intent?.getIntExtra(
            EXTRA_DISPLAY_NUMBER,
            RonVncServerController.state.value.activeDisplayNumber
        ) ?: RonVncServerController.DEFAULT_DISPLAY_NUMBER
        requestedDisplayState.intValue = initialDisplay
        currentDisplayNumber = initialDisplay

        setContent {
            val scope = rememberCoroutineScope()
            val vncState by RonVncServerController.state.collectAsStateWithLifecycle()
            val targetDisplay = requestedDisplayState.intValue

            LaunchedEffect(targetDisplay) {
                currentDisplayNumber = targetDisplay
                withContext(Dispatchers.IO) {
                    if (RonVncServerController.refreshInstallStatus()) {
                        RonVncServerController.ensureXvncStarted(
                            displayNumber = targetDisplay,
                            width = DevicePerformanceProfile.x11DefaultWidth,
                            height = DevicePerformanceProfile.x11DefaultHeight
                        )
                    }
                }
            }

            SpckStudioTheme(themeId = EditorThemeId.SPCK_DARK) {
                TermuxX11DisplayScreen(
                    vncState = vncState,
                    activeDisplayNumber = targetDisplay,
                    onSelectDisplay = { num ->
                        requestedDisplayState.intValue = num
                        currentDisplayNumber = num
                        RonVncServerController.selectDisplay(num)
                    },
                    onCreateNewDisplay = {
                        scope.launch(Dispatchers.IO) {
                            if (!RonVncServerController.refreshInstallStatus()) {
                                withContext(Dispatchers.Main) {
                                    Toast.makeText(
                                        this@TermuxX11DisplayActivity,
                                        "Install TigerVNC first to create displays",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                                return@launch
                            }
                            val created = RonVncServerController.createNextDisplay(
                                width = DevicePerformanceProfile.x11DefaultWidth,
                                height = DevicePerformanceProfile.x11DefaultHeight
                            )
                            withContext(Dispatchers.Main) {
                                if (created != null) {
                                    requestedDisplayState.intValue = created
                                    currentDisplayNumber = created
                                    Toast.makeText(
                                        this@TermuxX11DisplayActivity,
                                        "Started Display :$created (DISPLAY=:$created)",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                } else {
                                    Toast.makeText(
                                        this@TermuxX11DisplayActivity,
                                        "Unable to start another GUI display",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            }
                        }
                    },
                    onCloseDisplay = { num ->
                        scope.launch(Dispatchers.IO) {
                            RonVncServerController.stopDisplay(num)
                        }
                    },
                    onResizeDisplay = { num, w, h ->
                        scope.launch(Dispatchers.IO) {
                            RonVncServerController.resizeDisplay(num, w, h)
                        }
                    },
                    onInstallTigerVnc = {
                        RonX11DisplayCoordinator.triggerInstallTigerVnc()
                        returnToMainActivity(MainActivity.EXTRA_NAV_TERMINAL)
                    },
                    onReconnectDisplay = { num ->
                        scope.launch(Dispatchers.IO) {
                            RonVncServerController.ensureXvncStarted(
                                displayNumber = num,
                                width = DevicePerformanceProfile.x11DefaultWidth,
                                height = DevicePerformanceProfile.x11DefaultHeight
                            )
                        }
                    },
                    onLaunchGuiCommand = { num, cmd ->
                        val launched = RonX11DisplayCoordinator.dispatchGuiCommand(num, cmd)
                        if (!launched) {
                            returnToMainActivity(MainActivity.EXTRA_NAV_TERMINAL)
                        }
                    },
                    onOpenTerminal = {
                        returnToMainActivity(MainActivity.EXTRA_NAV_TERMINAL)
                    },
                    onOpenExtensions = {
                        returnToMainActivity(MainActivity.EXTRA_NAV_EXTENSIONS)
                    },
                    onBack = {
                        finish()
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val disp = intent.getIntExtra(
            EXTRA_DISPLAY_NUMBER,
            RonVncServerController.state.value.activeDisplayNumber
        )
        requestedDisplayState.intValue = disp
        currentDisplayNumber = disp
    }

    override fun onResume() {
        super.onResume()
        isForeground = true
    }

    override fun onPause() {
        isForeground = false
        super.onPause()
    }

    private fun returnToMainActivity(navTarget: String) {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_OPEN_SECTION, navTarget)
        }
        startActivity(intent)
        finish()
    }

    companion object {
        const val EXTRA_DISPLAY_NUMBER = "extra_x11_display_number"

        @Volatile
        var isForeground: Boolean = false
            private set

        @Volatile
        var currentDisplayNumber: Int = RonVncServerController.DEFAULT_DISPLAY_NUMBER
            private set
    }
}
