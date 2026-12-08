package com.example.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DesktopWindows
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Mouse
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.example.data.terminal.RonVncServerController
import com.example.data.terminal.VncControllerState
import com.example.ui.theme.LocalSyntaxPalette
import com.termux.x11.LorieView
import com.termux.x11.X11KeySymMapper

/**
 * Multi-display X11 GUI screen powered by real native Termux `Xvnc` (`tigervnc`)
 * and RonIDE's built-in RFB 3.8 viewer ([VncDisplayView]), requiring zero external VNC app.
 */
@Composable
fun TermuxX11DisplayScreen(
    vncState: VncControllerState,
    activeDisplayNumber: Int,
    onSelectDisplay: (Int) -> Unit,
    onCreateNewDisplay: () -> Unit,
    onCloseDisplay: (Int) -> Unit,
    onResizeDisplay: (Int, Int, Int) -> Unit,
    onInstallTigerVnc: () -> Unit,
    onReconnectDisplay: (Int) -> Unit,
    onLaunchGuiCommand: (Int, String) -> Unit,
    onOpenTerminal: () -> Unit,
    onOpenExtensions: () -> Unit,
    onBack: () -> Unit
) {
    val palette = LocalSyntaxPalette.current
    val context = LocalContext.current

    BackHandler(onBack = onBack)

    var touchMode by remember { mutableStateOf(LorieView.TouchMode.DIRECT_TOUCH) }
    var autoFit by remember { mutableStateOf(true) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var showIdleHint by remember { mutableStateOf(true) }
    var vncViewRef by remember { mutableStateOf<VncDisplayView?>(null) }

    // Sticky modifier state for special keys bar
    var ctrlSticky by remember { mutableStateOf(false) }
    var altSticky by remember { mutableStateOf(false) }
    var shiftSticky by remember { mutableStateOf(false) }

    val activeSnapshot = vncState.displays.firstOrNull { it.displayNumber == activeDisplayNumber }
        ?: vncState.displays.firstOrNull()
    val effectiveDisplayNum = activeSnapshot?.displayNumber ?: activeDisplayNumber
    val preferredDisplayValue = RonVncServerController.displayEnvFor(effectiveDisplayNum)

    DisposableEffect(Unit) {
        onDispose {
            vncViewRef?.attachClient(null)
        }
    }

    fun sendKeySym(keysym: Int) {
        val client = RonVncServerController.getClient(effectiveDisplayNum) ?: return
        if (ctrlSticky) client.sendKeyEvent(X11KeySymMapper.XK_Control_L, true)
        if (altSticky) client.sendKeyEvent(X11KeySymMapper.XK_Alt_L, true)
        if (shiftSticky) client.sendKeyEvent(X11KeySymMapper.XK_Shift_L, true)

        client.sendKeyEvent(keysym, true)
        client.sendKeyEvent(keysym, false)

        if (shiftSticky) {
            client.sendKeyEvent(X11KeySymMapper.XK_Shift_L, false)
            shiftSticky = false
        }
        if (altSticky) {
            client.sendKeyEvent(X11KeySymMapper.XK_Alt_L, false)
            altSticky = false
        }
        if (ctrlSticky) {
            client.sendKeyEvent(X11KeySymMapper.XK_Control_L, false)
            ctrlSticky = false
        }
    }

    fun sendMouseButton(buttonBit: Int) {
        val client = RonVncServerController.getClient(effectiveDisplayNum) ?: return
        val x = vncViewRef?.getCursorX() ?: (client.framebufferWidth / 2)
        val y = vncViewRef?.getCursorY() ?: (client.framebufferHeight / 2)
        client.sendPointerEvent(x, y, buttonBit)
        client.sendPointerEvent(x, y, 0)
    }

    fun copyDisplayEnv() {
        val envVal = "export DISPLAY=$preferredDisplayValue"
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText("DISPLAY", envVal))
        Toast.makeText(context, "Copied: $envVal", Toast.LENGTH_SHORT).show()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF090D16))
            .testTag("termux_x11_screen")
    ) {
        // Top Multi-Display Chrome Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.surfaceChrome)
                .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.size(40.dp).testTag("x11_back_btn")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Return to Editor",
                    tint = palette.textPrimary
                )
            }

            // Multi-Display Tabs (:1, :2, ...) + New Display button
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                vncState.displays.forEach { snap ->
                    val selected = snap.displayNumber == effectiveDisplayNum
                    val dotColor = when {
                        snap.isConnected && snap.hasVisibleGuiContent -> Color(0xFF22C55E)
                        snap.isConnected -> Color(0xFF38BDF8)
                        snap.isServerRunning -> Color(0xFFF59E0B)
                        else -> palette.gutterText.copy(alpha = 0.6f)
                    }
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(9.dp))
                            .background(
                                if (selected) palette.accent.copy(alpha = 0.2f)
                                else palette.surfaceElevated
                            )
                            .border(
                                width = 1.dp,
                                color = if (selected) palette.accent else palette.borderSubtle,
                                shape = RoundedCornerShape(9.dp)
                            )
                            .clickable { onSelectDisplay(snap.displayNumber) }
                            .padding(horizontal = 9.dp, vertical = 6.dp)
                            .testTag("x11_display_tab_${snap.displayNumber}"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(dotColor)
                        )
                        Text(
                            text = ":${snap.displayNumber}",
                            style = MaterialTheme.typography.labelMedium,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            color = if (selected) palette.accent else palette.textPrimary
                        )
                        if (vncState.displays.size > 1 && snap.displayNumber != RonVncServerController.DEFAULT_DISPLAY_NUMBER) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Close Display :${snap.displayNumber}",
                                tint = palette.gutterText,
                                modifier = Modifier
                                    .size(14.dp)
                                    .clickable { onCloseDisplay(snap.displayNumber) }
                            )
                        }
                    }
                }

                // + Add Display button
                Surface(
                    shape = RoundedCornerShape(9.dp),
                    color = palette.surfaceElevated,
                    modifier = Modifier
                        .clip(RoundedCornerShape(9.dp))
                        .border(1.dp, palette.borderSubtle, RoundedCornerShape(9.dp))
                        .clickable(onClick = onCreateNewDisplay)
                        .testTag("x11_add_display_btn")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = "New GUI Display",
                            tint = palette.accent,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = "New",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.textPrimary,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            // Direct Touch vs Trackpad Mode toggle
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = if (touchMode == LorieView.TouchMode.TOUCHPAD) {
                    palette.accent.copy(alpha = 0.2f)
                } else palette.surfaceElevated,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable {
                        touchMode = if (touchMode == LorieView.TouchMode.DIRECT_TOUCH) {
                            LorieView.TouchMode.TOUCHPAD
                        } else {
                            LorieView.TouchMode.DIRECT_TOUCH
                        }
                    }
                    .testTag("x11_touch_mode_btn")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = if (touchMode == LorieView.TouchMode.TOUCHPAD) {
                            Icons.Rounded.Mouse
                        } else Icons.Rounded.TouchApp,
                        contentDescription = "Toggle Touch Mode",
                        tint = if (touchMode == LorieView.TouchMode.TOUCHPAD) palette.accent else palette.textPrimary,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = if (touchMode == LorieView.TouchMode.TOUCHPAD) "Pad" else "Touch",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textPrimary,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            // Soft Keyboard toggle
            IconButton(
                onClick = {
                    val view = vncViewRef ?: return@IconButton
                    view.requestFocus()
                    val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                    val imeVisible = ViewCompat.getRootWindowInsets(view)
                        ?.isVisible(WindowInsetsCompat.Type.ime()) == true
                    if (imeVisible) {
                        imm?.hideSoftInputFromWindow(view.windowToken, 0)
                    } else {
                        imm?.showSoftInput(view, InputMethodManager.SHOW_IMPLICIT)
                    }
                },
                modifier = Modifier.size(38.dp).testTag("x11_keyboard_btn")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Keyboard,
                    contentDescription = "Toggle Keyboard",
                    tint = palette.textPrimary,
                    modifier = Modifier.size(20.dp)
                )
            }

            // Quick Jump to Terminal
            IconButton(
                onClick = onOpenTerminal,
                modifier = Modifier.size(38.dp).testTag("x11_terminal_btn")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Terminal,
                    contentDescription = "Open Terminal",
                    tint = palette.accent,
                    modifier = Modifier.size(20.dp)
                )
            }

            // Display Settings & Quick Launch Menu
            Box {
                IconButton(
                    onClick = { showOverflowMenu = true },
                    modifier = Modifier.size(38.dp).testTag("x11_menu_btn")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = "GUI Display Options",
                        tint = palette.textPrimary
                    )
                }
                DropdownMenu(
                    expanded = showOverflowMenu,
                    onDismissRequest = { showOverflowMenu = false }
                ) {
                    DropdownMenuItem(
                        leadingIcon = { Icon(Icons.Rounded.Refresh, contentDescription = null) },
                        text = { Text("Reconnect / Start Xvnc :$effectiveDisplayNum") },
                        onClick = {
                            showOverflowMenu = false
                            onReconnectDisplay(effectiveDisplayNum)
                        }
                    )
                    DropdownMenuItem(
                        leadingIcon = { Icon(Icons.Rounded.ContentCopy, contentDescription = null) },
                        text = { Text("Copy DISPLAY=$preferredDisplayValue") },
                        onClick = { showOverflowMenu = false; copyDisplayEnv() }
                    )
                    DropdownMenuItem(
                        leadingIcon = { Icon(Icons.Rounded.PlayArrow, contentDescription = null) },
                        text = { Text("Run XTerm on :$effectiveDisplayNum") },
                        onClick = {
                            showOverflowMenu = false
                            onLaunchGuiCommand(effectiveDisplayNum, "xterm")
                        }
                    )
                    DropdownMenuItem(
                        leadingIcon = { Icon(Icons.Rounded.PlayArrow, contentDescription = null) },
                        text = { Text("Run XClock on :$effectiveDisplayNum") },
                        onClick = {
                            showOverflowMenu = false
                            onLaunchGuiCommand(effectiveDisplayNum, "xclock")
                        }
                    )
                    DropdownMenuItem(
                        leadingIcon = { Icon(Icons.Rounded.DesktopWindows, contentDescription = null) },
                        text = { Text("Start Openbox WM on :$effectiveDisplayNum") },
                        onClick = {
                            showOverflowMenu = false
                            onLaunchGuiCommand(effectiveDisplayNum, "openbox")
                        }
                    )
                    DropdownMenuItem(
                        leadingIcon = { Icon(Icons.Rounded.DesktopWindows, contentDescription = null) },
                        text = { Text("Start XFCE4 Desktop on :$effectiveDisplayNum") },
                        onClick = {
                            showOverflowMenu = false
                            onLaunchGuiCommand(effectiveDisplayNum, "startxfce4")
                        }
                    )
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = { Text(if (autoFit) "✓ Zoom: Fit Screen" else "Zoom: Fit Screen") },
                        onClick = {
                            showOverflowMenu = false
                            autoFit = true
                            vncViewRef?.resetZoom()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Resolution: 1280 × 720 (HD)") },
                        onClick = {
                            showOverflowMenu = false
                            autoFit = false
                            onResizeDisplay(effectiveDisplayNum, 1280, 720)
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Resolution: 1920 × 1080 (FHD)") },
                        onClick = {
                            showOverflowMenu = false
                            autoFit = false
                            onResizeDisplay(effectiveDisplayNum, 1920, 1080)
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Resolution: 1024 × 768") },
                        onClick = {
                            showOverflowMenu = false
                            autoFit = false
                            onResizeDisplay(effectiveDisplayNum, 1024, 768)
                        }
                    )
                    HorizontalDivider()
                    DropdownMenuItem(
                        leadingIcon = { Icon(Icons.Rounded.Extension, contentDescription = null) },
                        text = { Text("Install X11 / GUI Packages") },
                        onClick = { showOverflowMenu = false; onOpenExtensions() }
                    )
                }
            }
        }
        HorizontalDivider(color = palette.borderSubtle, thickness = 1.dp)

        // Native Built-in RFB/VNC Framebuffer Canvas
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            AndroidView(
                factory = { ctx ->
                    VncDisplayView(ctx).also { view ->
                        view.setTouchMode(touchMode)
                        view.setAutoFitDisplaySize(autoFit)
                        view.attachClient(RonVncServerController.getOrCreateClient(effectiveDisplayNum))
                        vncViewRef = view
                    }
                },
                update = { view ->
                    vncViewRef = view
                    view.setTouchMode(touchMode)
                    view.setAutoFitDisplaySize(autoFit)
                    view.attachClient(RonVncServerController.getOrCreateClient(effectiveDisplayNum))
                },
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("x11_lorie_surface")
            )

            // Top-right telemetry badge
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = Color(0xCC0F172A),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp)
            ) {
                val badgeText = when {
                    vncState.isInstalling -> "Installing TigerVNC..."
                    vncState.isStarting -> "Starting Xvnc :$effectiveDisplayNum..."
                    !vncState.isTigerVncInstalled -> "TigerVNC not installed"
                    activeSnapshot?.isConnected == true ->
                        "DISPLAY=$preferredDisplayValue • ${activeSnapshot.width}×${activeSnapshot.height} • Live"
                    else -> "DISPLAY=$preferredDisplayValue • Connecting..."
                }
                Text(
                    text = badgeText,
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = if (activeSnapshot?.isConnected == true) Color(0xFF4ADE80) else Color(0xFFCBD5E1),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }

            // State-specific overlay: Install TigerVNC / Installing / Ready Hint
            val shouldShowOverlay = !vncState.isTigerVncInstalled ||
                vncState.isInstalling ||
                vncState.isStarting ||
                (activeSnapshot?.isConnected != true) ||
                (activeSnapshot.hasVisibleGuiContent.not() && showIdleHint)

            if (shouldShowOverlay) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color(0xF0111827),
                    tonalElevation = 0.dp,
                    shadowElevation = 0.dp,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(20.dp)
                        .widthIn(max = 430.dp)
                        .border(1.dp, palette.borderSubtle, RoundedCornerShape(12.dp))
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DesktopWindows,
                                    contentDescription = null,
                                    tint = palette.accent,
                                    modifier = Modifier.size(22.dp)
                                )
                                Text(
                                    text = when {
                                        vncState.isInstalling -> "Installing Display Server..."
                                        !vncState.isTigerVncInstalled -> "GUI Display Setup Required"
                                        vncState.isStarting -> "Starting Display :$effectiveDisplayNum..."
                                        activeSnapshot?.isConnected == true -> "GUI Display :$effectiveDisplayNum Ready"
                                        else -> "Connecting to Display :$effectiveDisplayNum"
                                    },
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White
                                )
                            }
                            if (activeSnapshot?.isConnected == true) {
                                IconButton(
                                    onClick = { showIdleHint = false },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Hide Overlay",
                                        tint = Color(0xFF94A3B8),
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }

                        if (vncState.isInstalling || vncState.isStarting) {
                            FlatLoadingBar(color = palette.accent)
                            Text(
                                text = vncState.statusMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFCBD5E1)
                            )
                        } else if (!vncState.isTigerVncInstalled) {
                            Text(
                                text = "RonIDE renders real Linux X11 desktop apps (Python Tkinter, Pygame, PyQt, GTK, SDL2, Java Swing, Go, Rust, C/C++) using Termux TigerVNC (Xvnc) directly inside this window—no external VNC viewer needed.",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFCBD5E1)
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = onInstallTigerVnc,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = palette.accent,
                                        contentColor = Color(0xFF041322)
                                    ),
                                    modifier = Modifier.weight(1f).testTag("x11_install_tigervnc_btn")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Download,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text("Install TigerVNC", fontWeight = FontWeight.Bold)
                                }
                                OutlinedButton(
                                    onClick = onOpenTerminal,
                                    modifier = Modifier.weight(1f).testTag("x11_idle_open_terminal_btn")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Terminal,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text("Terminal")
                                }
                            }
                        } else {
                            Text(
                                text = "Native X.Org VNC server (Xvnc) is running on DISPLAY=$preferredDisplayValue (127.0.0.1:${RonVncServerController.rfbPortFor(effectiveDisplayNum)}). Run any GUI app in Python, C/C++, Java, Go, Rust, or Ruby and it renders live here.",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFCBD5E1)
                            )
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = Color(0xFF090D16),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { copyDisplayEnv() }
                            ) {
                                Text(
                                    text = "DISPLAY=$preferredDisplayValue python3 main.py",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = Color(0xFF38BDF8),
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (activeSnapshot?.isConnected != true) {
                                    Button(
                                        onClick = { onReconnectDisplay(effectiveDisplayNum) },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = palette.accent,
                                            contentColor = Color(0xFF041322)
                                        ),
                                        modifier = Modifier.weight(1f).testTag("x11_reconnect_btn")
                                    ) {
                                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Start / Connect", fontWeight = FontWeight.Bold)
                                    }
                                } else {
                                    Button(
                                        onClick = onOpenTerminal,
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = palette.accent,
                                            contentColor = Color(0xFF041322)
                                        ),
                                        modifier = Modifier.weight(1f).testTag("x11_idle_open_terminal_btn")
                                    ) {
                                        Icon(Icons.Rounded.Terminal, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Open Terminal", fontWeight = FontWeight.Bold)
                                    }
                                }
                                OutlinedButton(
                                    onClick = onOpenExtensions,
                                    modifier = Modifier.weight(1f).testTag("x11_idle_extensions_btn")
                                ) {
                                    Icon(Icons.Rounded.Extension, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("GUI Packages")
                                }
                            }
                        }
                    }
                }
            }
        }

        // Bottom Compact Special Keys & Pointer Action Bar
        HorizontalDivider(color = palette.borderSubtle, thickness = 1.dp)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.surfaceChrome)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            X11KeyChip("ESC") { sendKeySym(X11KeySymMapper.XK_Escape) }
            X11KeyChip("TAB") { sendKeySym(X11KeySymMapper.XK_Tab) }
            X11KeyChip("CTRL", active = ctrlSticky) { ctrlSticky = !ctrlSticky }
            X11KeyChip("ALT", active = altSticky) { altSticky = !altSticky }
            X11KeyChip("SHIFT", active = shiftSticky) { shiftSticky = !shiftSticky }
            X11KeyChip("SUPER") { sendKeySym(X11KeySymMapper.XK_Super_L) }
            X11KeyChip("←") { sendKeySym(X11KeySymMapper.XK_Left) }
            X11KeyChip("↑") { sendKeySym(X11KeySymMapper.XK_Up) }
            X11KeyChip("↓") { sendKeySym(X11KeySymMapper.XK_Down) }
            X11KeyChip("→") { sendKeySym(X11KeySymMapper.XK_Right) }
            X11KeyChip("DEL") { sendKeySym(X11KeySymMapper.XK_Delete) }
            X11KeyChip("F1") { sendKeySym(X11KeySymMapper.XK_F1) }
            X11KeyChip("F4") { sendKeySym(X11KeySymMapper.XK_F4) }
            X11KeyChip("F11") { sendKeySym(X11KeySymMapper.XK_F11) }
            X11KeyChip("R-Click") { sendMouseButton(1 shl 2) }
            X11KeyChip("M-Click") { sendMouseButton(1 shl 1) }
        }
    }
}

@Composable
private fun X11KeyChip(
    label: String,
    active: Boolean = false,
    onClick: () -> Unit
) {
    val palette = LocalSyntaxPalette.current
    Surface(
        shape = RoundedCornerShape(7.dp),
        color = if (active) palette.accent.copy(alpha = 0.25f) else palette.surfaceElevated,
        modifier = Modifier
            .clip(RoundedCornerShape(7.dp))
            .border(
                width = 1.dp,
                color = if (active) palette.accent else palette.borderSubtle,
                shape = RoundedCornerShape(7.dp)
            )
            .clickable(onClick = onClick)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.SemiBold,
            color = if (active) palette.accent else palette.textPrimary,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
        )
    }
}
