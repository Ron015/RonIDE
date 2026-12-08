package com.example.ui

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import com.example.MainActivity
import com.example.data.model.EditorThemeId
import com.example.data.terminal.RonX11DisplayCoordinator
import com.example.ui.components.TermuxX11DisplayScreen
import com.example.ui.theme.SpckStudioTheme
import com.example.util.DevicePerformanceProfile
import com.termux.x11.TermuxX11Manager
import com.termux.x11.X11ProtocolTypes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Dedicated Android window Activity for rendering X11 GUI applications from any language
 * (Python Tkinter/Pygame/Qt/Matplotlib, C/C++ X11/GTK/SDL2, Java Swing/AWT, Go, Rust, Ruby, etc.).
 * Pressing Back returns cleanly to the RonIDE editor/terminal while keeping the GUI app alive.
 */
class TermuxX11DisplayActivity : ComponentActivity() {

    private var requestedDisplayState = mutableIntStateOf(0)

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
            TermuxX11Manager.getInstance().activeDisplayNumber
        ) ?: TermuxX11Manager.getInstance().activeDisplayNumber
        requestedDisplayState.intValue = initialDisplay
        currentDisplayNumber = initialDisplay

        setContent {
            val scope = rememberCoroutineScope()
            val mgr = remember { TermuxX11Manager.getInstance() }
            var displays by remember { mutableStateOf<List<X11ProtocolTypes.DisplaySnapshot>>(mgr.displaySnapshots) }
            var activeDisplay by remember { mutableIntStateOf(requestedDisplayState.intValue) }

            LaunchedEffect(requestedDisplayState.intValue) {
                val target = requestedDisplayState.intValue
                activeDisplay = target
                currentDisplayNumber = target
                withContext(Dispatchers.IO) {
                    mgr.ensurePreSetupReady()
                    mgr.createOrGetDisplay(
                        target,
                        DevicePerformanceProfile.x11DefaultWidth,
                        DevicePerformanceProfile.x11DefaultHeight
                    )
                    mgr.selectDisplay(target)
                }
            }

            DisposableEffect(mgr) {
                val listener = object : TermuxX11Manager.HostListener {
                    override fun onDisplaysUpdated(
                        updated: List<X11ProtocolTypes.DisplaySnapshot>,
                        activeDisplayNumber: Int
                    ) {
                        runOnUiThread {
                            displays = updated
                            if (updated.none { it.displayNumber == activeDisplay }) {
                                activeDisplay = activeDisplayNumber
                                currentDisplayNumber = activeDisplayNumber
                            }
                        }
                    }

                    override fun onGuiDisplayNeeded(displayNumber: Int) {
                        runOnUiThread {
                            activeDisplay = displayNumber
                            currentDisplayNumber = displayNumber
                        }
                    }
                }
                mgr.addHostListener(listener)
                onDispose {
                    mgr.removeHostListener(listener)
                }
            }

            SpckStudioTheme(themeId = EditorThemeId.SPCK_DARK) {
                TermuxX11DisplayScreen(
                    displays = displays,
                    activeDisplayNumber = activeDisplay,
                    onSelectDisplay = { num ->
                        activeDisplay = num
                        currentDisplayNumber = num
                        scope.launch(Dispatchers.IO) {
                            mgr.selectDisplay(num)
                        }
                    },
                    onCreateNewDisplay = {
                        scope.launch(Dispatchers.IO) {
                            mgr.ensurePreSetupReady()
                            val created = mgr.createNextDisplay()
                            withContext(Dispatchers.Main) {
                                if (created != null) {
                                    activeDisplay = created.displayNumber
                                    currentDisplayNumber = created.displayNumber
                                    Toast.makeText(
                                        this@TermuxX11DisplayActivity,
                                        "Started Display :${created.displayNumber} (DISPLAY=${created.preferredDisplayEnv})",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                } else {
                                    Toast.makeText(
                                        this@TermuxX11DisplayActivity,
                                        "Unable to start another X11 display",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            }
                        }
                    },
                    onCloseDisplay = { num ->
                        scope.launch(Dispatchers.IO) {
                            mgr.stopDisplay(num)
                        }
                    },
                    onResizeDisplay = { num, w, h ->
                        scope.launch(Dispatchers.IO) {
                            mgr.resizeDisplay(num, w, h)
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
            TermuxX11Manager.getInstance().activeDisplayNumber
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
        var currentDisplayNumber: Int = 0
            private set
    }
}
