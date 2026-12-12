package com.ronide

import android.content.ComponentCallbacks2
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableStateOf
import androidx.core.view.WindowCompat
import com.ronide.data.terminal.RonX11DisplayCoordinator
import com.ronide.editor.SyntaxHighlighter
import com.ronide.ui.SpckIdeApp
import com.ronide.util.DevicePerformanceProfile

class MainActivity : ComponentActivity() {

    private val pendingNavTarget = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        DevicePerformanceProfile.init(applicationContext)
        RonX11DisplayCoordinator.init(applicationContext)
        super.onCreate(savedInstanceState)
        handleIncomingNavIntent(intent)
        // Use standard fitsSystemWindows + manifest adjustResize so the editor sits 0dp flush
        // against the keyboard and bottom navigation bar on every Android version/ROM.
        WindowCompat.setDecorFitsSystemWindows(window, true)
        // Eliminate full-screen window background overdraw and disable any window blur/compositor effects
        window.setBackgroundDrawable(null)
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            window.setBackgroundBlurRadius(0)
        }
        setContent {
            SpckIdeApp(
                pendingNavTarget = pendingNavTarget.value,
                onConsumeNavTarget = { pendingNavTarget.value = null }
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingNavIntent(intent)
    }

    private fun handleIncomingNavIntent(intent: Intent?) {
        val target = intent?.getStringExtra(EXTRA_OPEN_SECTION)
        if (!target.isNullOrBlank()) {
            pendingNavTarget.value = target
            intent.removeExtra(EXTRA_OPEN_SECTION)
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
            SyntaxHighlighter.trimMemory()
        }
    }

    companion object {
        const val EXTRA_OPEN_SECTION = "extra_open_section"
        const val EXTRA_NAV_TERMINAL = "terminal"
        const val EXTRA_NAV_EXTENSIONS = "extensions"
        const val EXTRA_NAV_CLONE_PROGRESS = "clone_progress"
    }
}
