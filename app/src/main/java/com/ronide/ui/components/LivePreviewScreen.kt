package com.ronide.ui.components

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Message
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.DesktopWindows
import androidx.compose.material.icons.rounded.DeveloperMode
import androidx.compose.material.icons.rounded.Laptop
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.TabletAndroid
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.ronide.data.model.ConsoleEntry
import com.ronide.data.model.ConsoleLevel
import com.ronide.data.model.ViewportMode
import com.ronide.ui.theme.JetBrainsMonoFamily
import com.ronide.ui.theme.LocalSyntaxPalette
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.min
import kotlin.math.roundToInt

private const val LOCAL_HOST = "ronide.local"

private const val MOBILE_USER_AGENT =
    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

private const val DESKTOP_USER_AGENT =
    "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

private data class ViewportEmulationSpec(
    val isFull: Boolean = true,
    val targetWidthCss: Int? = null,
    val targetHeightCss: Int? = null,
    val initialScalePercent: Int = 0
)

private class RonConsoleBridge(
    private val onLog: (ConsoleLevel, String) -> Unit
) {
    @JavascriptInterface
    fun postLog(level: String, message: String) {
        val mapped = when (level.uppercase()) {
            "WARN" -> ConsoleLevel.WARN
            "ERROR" -> ConsoleLevel.ERROR
            "INFO" -> ConsoleLevel.INFO
            "RESULT" -> ConsoleLevel.RESULT
            else -> ConsoleLevel.LOG
        }
        onLog(mapped, message)
    }
}

private fun deviceIconFor(mode: ViewportMode?, isCustom: Boolean): ImageVector {
    if (isCustom) return Icons.Rounded.Tune
    return when (mode) {
        null, ViewportMode.FULL -> Icons.Rounded.Laptop
        ViewportMode.IPHONE_SE, ViewportMode.IPHONE_15_PRO, ViewportMode.PIXEL_8, ViewportMode.GALAXY_S24 -> Icons.Rounded.PhoneAndroid
        ViewportMode.IPAD_MINI, ViewportMode.IPAD_PRO -> Icons.Rounded.TabletAndroid
        ViewportMode.LAPTOP, ViewportMode.DESKTOP -> Icons.Rounded.DesktopWindows
    }
}

@SuppressLint("SetJavaScriptEnabled")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LivePreviewScreen(
    projectDir: File,
    entryRelativePath: String,
    consoleLogs: List<ConsoleEntry>,
    defaultViewport: ViewportMode = ViewportMode.FULL,
    erudaEnabledByDefault: Boolean = true,
    previewServerPort: Int = 8080,
    onAppendLog: (ConsoleLevel, String) -> Unit,
    onClearLogs: () -> Unit,
    onBack: () -> Unit
) {
    BackHandler {
        onBack()
    }
    val palette = LocalSyntaxPalette.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val density = LocalDensity.current.density

    var viewportMode by remember(defaultViewport) { mutableStateOf(defaultViewport) }
    var useCustomSize by remember { mutableStateOf(false) }
    var customWidthCss by remember { mutableIntStateOf(1024) }
    var customHeightCss by remember { mutableIntStateOf(768) }
    var customWInput by remember { mutableStateOf("1024") }
    var customHInput by remember { mutableStateOf("768") }
    var isLandscape by remember { mutableStateOf(false) }
    var deviceDropdownOpen by remember { mutableStateOf(false) }

    // User zoom multiplier on top of fit-to-screen (0.35x to 3.0x)
    var userZoom by remember { mutableFloatStateOf(1f) }
    var reloadNonce by remember { mutableIntStateOf(0) }

    // Eruda DevTools state
    var erudaEnabled by remember(erudaEnabledByDefault) { mutableStateOf(erudaEnabledByDefault) }
    var erudaPanelOpen by remember { mutableStateOf(false) }

    var showConsole by remember { mutableStateOf(false) }
    var consoleFilter by remember { mutableStateOf<ConsoleLevel?>(null) }
    var replInput by remember { mutableStateOf("") }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var popupWebView by remember { mutableStateOf<WebView?>(null) }
    var popupTitle by remember { mutableStateOf("Popup") }
    var popupUrl by remember { mutableStateOf("") }

    val emulationRef = remember { AtomicReference(ViewportEmulationSpec()) }
    val erudaEnabledRef = remember { AtomicBoolean(erudaEnabledByDefault) }
    erudaEnabledRef.set(erudaEnabled)

    val entryUrl = "https://$LOCAL_HOST/$entryRelativePath"
    val filteredLogs = remember(consoleLogs, consoleFilter) {
        if (consoleFilter == null) consoleLogs else consoleLogs.filter { it.level == consoleFilter }
    }

    val isFullMode = !useCustomSize && viewportMode == ViewportMode.FULL
    val rawW = if (useCustomSize) customWidthCss else viewportMode.widthDp
    val rawH = if (useCustomSize) customHeightCss else viewportMode.heightDp
    val targetW = if (isFullMode || rawW == null || rawH == null) null else if (isLandscape) rawH else rawW
    val targetH = if (isFullMode || rawW == null || rawH == null) null else if (isLandscape) rawW else rawH

    val activeDeviceLabel = if (useCustomSize) "Custom" else viewportMode.label

    // Reset zoom to Fit (100% of fit frame) when switching devices or orientation
    LaunchedEffect(viewportMode, useCustomSize, customWidthCss, customHeightCss, isLandscape) {
        userZoom = 1f
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            containerColor = palette.editorBg,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            topBar = {
                Column(modifier = Modifier.fillMaxWidth().background(palette.surfaceChrome)) {
                    TopAppBar(
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = palette.surfaceChrome,
                            titleContentColor = palette.textPrimary
                        ),
                        navigationIcon = {
                            IconButton(onClick = onBack, modifier = Modifier.testTag("preview_back_btn")) {
                                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Close Preview", tint = palette.textPrimary)
                            }
                        },
                        title = {
                            Text(
                                text = entryRelativePath,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        actions = {
                            // Eruda DevTools pill button: immediately enables & opens/toggles Eruda drawer!
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (erudaEnabled) palette.runGreen.copy(alpha = 0.22f) else palette.surfaceElevated,
                                modifier = Modifier
                                    .padding(end = 4.dp)
                                    .border(
                                        1.dp,
                                        if (erudaEnabled) palette.runGreen else palette.borderSubtle,
                                        RoundedCornerShape(8.dp)
                                    )
                                    .clickable {
                                        val wv = webViewRef
                                        if (!erudaEnabled) {
                                            erudaEnabled = true
                                            erudaPanelOpen = true
                                            wv?.evaluateJavascript(ERUDA_SHOW_JS, null)
                                        } else {
                                            erudaPanelOpen = !erudaPanelOpen
                                            wv?.evaluateJavascript(
                                                if (erudaPanelOpen) ERUDA_SHOW_JS else ERUDA_HIDE_JS,
                                                null
                                            )
                                        }
                                    }
                                    .testTag("preview_eruda_btn")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.DeveloperMode,
                                        contentDescription = "Open Eruda DevTools",
                                        tint = if (erudaEnabled) palette.runGreen else palette.gutterText,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = "Eruda",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = if (erudaEnabled) palette.runGreen else palette.gutterText
                                    )
                                }
                            }

                            IconButton(
                                onClick = {
                                    runCatching {
                                        val url = com.ronide.preview.LocalPreviewServer.startAndBuildUrl(
                                            rootDir = projectDir,
                                            entryRelativePath = entryRelativePath,
                                            preferredPort = previewServerPort
                                        )
                                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        }
                                        context.startActivity(intent)
                                        Toast.makeText(context, "Serving at $url", Toast.LENGTH_SHORT).show()
                                    }.onFailure { err ->
                                        Toast.makeText(context, "Browser launch failed: ${err.message}", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                modifier = Modifier.size(36.dp).testTag("preview_open_browser_btn")
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Rounded.OpenInNew,
                                    contentDescription = "Open in System Browser (localhost)",
                                    tint = palette.accent,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                            IconButton(
                                onClick = { showConsole = !showConsole },
                                modifier = Modifier.size(36.dp).testTag("preview_console_btn")
                            ) {
                                Icon(
                                    Icons.Rounded.Terminal,
                                    contentDescription = "Toggle JS Console",
                                    tint = if (showConsole) palette.accent else palette.textPrimary,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                            IconButton(
                                onClick = {
                                    onClearLogs()
                                    reloadNonce++
                                },
                                modifier = Modifier.size(36.dp).testTag("preview_refresh_btn")
                            ) {
                                Icon(
                                    Icons.Rounded.Refresh,
                                    contentDescription = "Reload Preview",
                                    tint = palette.textPrimary,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                        }
                    )

                    // Device Dropdown + Rotate + Zoom Out / Zoom In Bar
                    HorizontalDivider(color = palette.borderSubtle.copy(alpha = 0.6f))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(palette.gutterBg)
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        // Device Selector Dropdown Trigger
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = palette.surfaceElevated,
                            modifier = Modifier
                                .weight(1f)
                                .border(1.dp, if (deviceDropdownOpen) palette.accent else palette.borderSubtle, RoundedCornerShape(8.dp))
                                .clickable { deviceDropdownOpen = !deviceDropdownOpen }
                                .testTag("preview_device_dropdown_btn")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    imageVector = deviceIconFor(viewportMode, useCustomSize),
                                    contentDescription = null,
                                    tint = palette.accent,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = activeDeviceLabel,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = palette.textPrimary,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = if (targetW != null && targetH != null) "${targetW}×${targetH}" else "Full",
                                    style = TextStyle(
                                        fontFamily = JetBrainsMonoFamily,
                                        fontSize = 10.sp,
                                        color = palette.accent
                                    )
                                )
                                Icon(
                                    Icons.Rounded.ArrowDropDown,
                                    contentDescription = "Select Device",
                                    tint = palette.gutterText,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }

                        // Rotate button
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (isLandscape && !isFullMode) palette.accent.copy(alpha = 0.2f) else palette.surfaceElevated,
                            modifier = Modifier
                                .border(
                                    1.dp,
                                    if (isLandscape && !isFullMode) palette.accent else palette.borderSubtle,
                                    RoundedCornerShape(8.dp)
                                )
                                .clickable(enabled = !isFullMode) { isLandscape = !isLandscape }
                                .testTag("preview_rotate_btn")
                        ) {
                            Box(
                                modifier = Modifier.size(34.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Rounded.ScreenRotation,
                                    contentDescription = "Rotate Orientation",
                                    tint = when {
                                        isFullMode -> palette.gutterText.copy(alpha = 0.35f)
                                        isLandscape -> palette.accent
                                        else -> palette.textPrimary
                                    },
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }

                        // Zoom Out / Reset / Zoom In controls
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(palette.surfaceElevated)
                                .border(1.dp, palette.borderSubtle, RoundedCornerShape(8.dp)),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(width = 30.dp, height = 34.dp)
                                    .clickable {
                                        if (isFullMode) {
                                            webViewRef?.zoomOut()
                                            userZoom = (userZoom - 0.15f).coerceIn(0.4f, 3.0f)
                                        } else {
                                            userZoom = (userZoom - 0.2f).coerceIn(0.4f, 3.0f)
                                        }
                                    }
                                    .testTag("preview_zoom_out_btn"),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Rounded.Remove,
                                    contentDescription = "Zoom Out",
                                    tint = palette.textPrimary,
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                            Text(
                                text = "${(userZoom * 100).roundToInt()}%",
                                style = TextStyle(
                                    fontFamily = JetBrainsMonoFamily,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = palette.accent
                                ),
                                modifier = Modifier
                                    .clickable {
                                        userZoom = 1f
                                        if (isFullMode) {
                                            webViewRef?.setInitialScale(0)
                                            reloadNonce++
                                        }
                                    }
                                    .padding(horizontal = 4.dp)
                                    .testTag("preview_zoom_reset_btn")
                            )
                            Box(
                                modifier = Modifier
                                    .size(width = 30.dp, height = 34.dp)
                                    .clickable {
                                        if (isFullMode) {
                                            webViewRef?.zoomIn()
                                            userZoom = (userZoom + 0.15f).coerceIn(0.4f, 3.0f)
                                        } else {
                                            userZoom = (userZoom + 0.2f).coerceIn(0.4f, 3.0f)
                                        }
                                    }
                                    .testTag("preview_zoom_in_btn"),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Rounded.Add,
                                    contentDescription = "Zoom In",
                                    tint = palette.textPrimary,
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                        }
                    }
                }
            }
        ) { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
            ) {
                HorizontalDivider(color = palette.borderSubtle)

                // Forced Device Size + 2D Zoomable Preview Stage
                BoxWithConstraints(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .background(palette.gutterBg),
                    contentAlignment = Alignment.Center
                ) {
                    val availW = (maxWidth.value - if (isFullMode) 0f else 16f).coerceAtLeast(120f)
                    val availH = (maxHeight.value - if (isFullMode) 0f else 34f).coerceAtLeast(160f)

                    val fitScale = if (isFullMode || targetW == null || targetH == null) {
                        1f
                    } else {
                        min(availW / targetW.toFloat(), availH / targetH.toFloat()).coerceIn(0.15f, 1.0f)
                    }

                    // Exact base frame size (in dp) that holds the WebView at fitScale
                    val baseFrameW = if (isFullMode || targetW == null) maxWidth.value else (targetW * fitScale)
                    val baseFrameH = if (isFullMode || targetH == null) maxHeight.value else (targetH * fitScale)

                    // Exact Chromium physical pixel scale so window.innerWidth === targetW CSS pixels!
                    val initialScalePct = if (isFullMode || targetW == null) {
                        0
                    } else {
                        ((baseFrameW * density) / targetW.toFloat() * 100f).roundToInt().coerceIn(10, 400)
                    }

                    // Publish synchronously BEFORE AndroidView factory runs
                    emulationRef.set(
                        ViewportEmulationSpec(
                            isFull = isFullMode,
                            targetWidthCss = targetW,
                            targetHeightCss = targetH,
                            initialScalePercent = initialScalePct
                        )
                    )

                    val isDesktopUa = !isFullMode && (
                        (!useCustomSize && viewportMode.isDesktopUa) ||
                            (targetW != null && targetW >= 1024)
                        )

                    if (isFullMode) {
                        // Full-screen Responsive mode with native pinch-zoom enabled
                        key("full", reloadNonce) {
                            PreviewWebViewHost(
                                projectDir = projectDir,
                                entryUrl = entryUrl,
                                isDesktopUa = false,
                                isFullMode = true,
                                initialScalePercent = 0,
                                emulationRef = emulationRef,
                                erudaEnabledRef = erudaEnabledRef,
                                onWebViewReady = { webViewRef = it },
                                onOpenPopup = { child, title, url ->
                                    popupTitle = title
                                    popupUrl = url
                                    popupWebView = child
                                },
                                onPopupMetaUpdate = { title, url ->
                                    if (!title.isNullOrBlank()) popupTitle = title
                                    if (!url.isNullOrBlank()) popupUrl = url
                                },
                                onClosePopup = { popupWebView = null },
                                onAppendLog = onAppendLog,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    } else {
                        // Forced Device Size mode with visual bezel, exact CSS width/height, and 2D pan + zoom
                        val displayW = (baseFrameW * userZoom).dp
                        val displayH = (baseFrameH * userZoom).dp
                        val hScroll = rememberScrollState()
                        val vScroll = rememberScrollState()

                        Column(
                            modifier = Modifier.fillMaxSize(),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            // Forced dimension status chip
                            Row(
                                modifier = Modifier
                                    .padding(top = 5.dp, bottom = 4.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(palette.surfaceElevated)
                                    .padding(horizontal = 8.dp, vertical = 2.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "$activeDeviceLabel • Forced ${targetW}×${targetH}px • ${if (isDesktopUa) "Desktop UA" else "Mobile UA"} • ${(fitScale * userZoom * 100).roundToInt()}%",
                                    style = TextStyle(
                                        fontFamily = JetBrainsMonoFamily,
                                        fontSize = 10.sp,
                                        color = palette.accent
                                    )
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .verticalScroll(vScroll)
                                    .horizontalScroll(hScroll)
                                    .padding(8.dp),
                                contentAlignment = Alignment.TopCenter
                            ) {
                                // Outer box reserves exact zoomed scroll space; inner WebView keeps locked baseFrameW x baseFrameH scaled smoothly!
                                Box(
                                    modifier = Modifier
                                        .width(displayW)
                                        .height(displayH)
                                        .clip(RoundedCornerShape(10.dp))
                                        .border(
                                            width = 1.5.dp,
                                            color = palette.accent.copy(alpha = 0.65f),
                                            shape = RoundedCornerShape(10.dp)
                                        )
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .width(baseFrameW.dp)
                                            .height(baseFrameH.dp)
                                            .graphicsLayer(
                                                scaleX = userZoom,
                                                scaleY = userZoom,
                                                transformOrigin = TransformOrigin(0f, 0f)
                                            )
                                    ) {
                                        key(viewportMode, useCustomSize, customWidthCss, customHeightCss, isLandscape, reloadNonce) {
                                            PreviewWebViewHost(
                                                projectDir = projectDir,
                                                entryUrl = entryUrl,
                                                isDesktopUa = isDesktopUa,
                                                isFullMode = false,
                                                initialScalePercent = initialScalePct,
                                                emulationRef = emulationRef,
                                                erudaEnabledRef = erudaEnabledRef,
                                                onWebViewReady = { webViewRef = it },
                                                onOpenPopup = { child, title, url ->
                                                    popupTitle = title
                                                    popupUrl = url
                                                    popupWebView = child
                                                },
                                                onPopupMetaUpdate = { title, url ->
                                                    if (!title.isNullOrBlank()) popupTitle = title
                                                    if (!url.isNullOrBlank()) popupUrl = url
                                                },
                                                onClosePopup = { popupWebView = null },
                                                onAppendLog = onAppendLog,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Collapsible Bottom JS Console & Interactive REPL
                if (showConsole) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(240.dp)
                            .background(palette.surfaceChrome)
                    ) {
                        HorizontalDivider(color = palette.accent.copy(alpha = 0.5f), thickness = 1.5.dp)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text("Console", style = MaterialTheme.typography.titleSmall, color = palette.textPrimary)
                            ConsoleFilterChip("All", consoleFilter == null) { consoleFilter = null }
                            ConsoleFilterChip("Log", consoleFilter == ConsoleLevel.LOG) { consoleFilter = ConsoleLevel.LOG }
                            ConsoleFilterChip("Warn", consoleFilter == ConsoleLevel.WARN) { consoleFilter = ConsoleLevel.WARN }
                            ConsoleFilterChip("Err", consoleFilter == ConsoleLevel.ERROR) { consoleFilter = ConsoleLevel.ERROR }
                            Spacer(Modifier.weight(1f))
                            IconButton(onClick = onClearLogs, modifier = Modifier.size(30.dp)) {
                                Icon(Icons.Rounded.DeleteSweep, contentDescription = "Clear console", tint = palette.gutterText, modifier = Modifier.size(18.dp))
                            }
                        }
                        HorizontalDivider(color = palette.borderSubtle)

                        LazyColumn(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            if (filteredLogs.isEmpty()) {
                                item {
                                    Text(
                                        text = "Console ready — logs, errors, and REPL results appear here.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = palette.gutterText,
                                        modifier = Modifier.padding(vertical = 8.dp)
                                    )
                                }
                            } else {
                                items(filteredLogs, key = { it.id }) { entry ->
                                    ConsoleEntryRow(entry)
                                }
                            }
                        }

                        HorizontalDivider(color = palette.borderSubtle)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = ">",
                                style = TextStyle(fontFamily = JetBrainsMonoFamily, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = palette.accent)
                            )
                            CompactIdeInput(
                                value = replInput,
                                onValueChange = { replInput = it },
                                placeholder = "Evaluate JavaScript expression...",
                                modifier = Modifier.weight(1f).testTag("console_repl_input")
                            )
                            IconButton(
                                onClick = {
                                    val expr = replInput.trim()
                                    if (expr.isNotEmpty()) {
                                        onAppendLog(ConsoleLevel.INFO, "> $expr")
                                        webViewRef?.evaluateJavascript(
                                            """(function(){ try { var r = eval(${org.json.JSONObject.quote(expr)}); return typeof r === 'object' ? JSON.stringify(r) : String(r); } catch(e) { return 'Error: ' + e.message; } })()"""
                                        ) { result ->
                                            val cleaned = result?.trim('"')?.replace("\\\"", "\"")?.replace("\\n", "\n") ?: "undefined"
                                            val lvl = if (cleaned.startsWith("Error:")) ConsoleLevel.ERROR else ConsoleLevel.RESULT
                                            onAppendLog(lvl, "← $cleaned")
                                        }
                                        replInput = ""
                                    }
                                },
                                modifier = Modifier.size(36.dp).testTag("console_repl_run_btn")
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "Evaluate JS", tint = palette.runGreen)
                            }
                        }
                    }
                }
            }
        }

        // In-tree Overlay Device Dropdown (renders guaranteed on top of WebView without PopupWindow glitches)
        if (deviceDropdownOpen) {
            BackHandler { deviceDropdownOpen = false }
            val scrimInteraction = remember { MutableInteractionSource() }
            val cardInteraction = remember { MutableInteractionSource() }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0x88000000))
                    .clickable(
                        interactionSource = scrimInteraction,
                        indication = null,
                        onClick = { deviceDropdownOpen = false }
                    )
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = palette.surfaceElevated,
                    border = BorderStroke(1.dp, palette.accent.copy(alpha = 0.55f)),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(top = 104.dp, start = 10.dp, end = 10.dp)
                        .widthIn(min = 270.dp, max = 360.dp)
                        .heightIn(max = 480.dp)
                        .clickable(
                            interactionSource = cardInteraction,
                            indication = null,
                            onClick = {}
                        )
                        .testTag("preview_device_dropdown_menu")
                ) {
                    Column(
                        modifier = Modifier
                            .verticalScroll(rememberScrollState())
                            .padding(vertical = 6.dp)
                    ) {
                        Text(
                            text = "Select Force Device Size",
                            style = MaterialTheme.typography.labelLarge,
                            color = palette.accent,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                        )
                        HorizontalDivider(color = palette.borderSubtle)

                        ViewportMode.entries.forEach { preset ->
                            val selected = !useCustomSize && preset == viewportMode
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(if (selected) palette.accent.copy(alpha = 0.16f) else Color.Transparent)
                                    .clickable {
                                        useCustomSize = false
                                        viewportMode = preset
                                        if (preset == ViewportMode.FULL) isLandscape = false
                                        deviceDropdownOpen = false
                                    }
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = deviceIconFor(preset, isCustom = false),
                                    contentDescription = null,
                                    tint = if (selected) palette.accent else palette.gutterText,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = preset.label,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (selected) palette.accent else palette.textPrimary,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = preset.dimensionLabel,
                                    style = TextStyle(
                                        fontFamily = JetBrainsMonoFamily,
                                        fontSize = 11.sp,
                                        color = palette.gutterText
                                    )
                                )
                                if (selected) {
                                    Icon(
                                        Icons.Rounded.Check,
                                        contentDescription = "Selected",
                                        tint = palette.accent,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }

                        HorizontalDivider(color = palette.borderSubtle, modifier = Modifier.padding(vertical = 6.dp))

                        // Custom Width x Height Force Size Row
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "Custom Force Size (CSS px)",
                                style = MaterialTheme.typography.labelMedium,
                                color = palette.textPrimary,
                                fontWeight = FontWeight.SemiBold
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = customWInput,
                                    onValueChange = { customWInput = it.filter(Char::isDigit).take(4) },
                                    label = { Text("Width") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    modifier = Modifier.weight(1f)
                                )
                                Text("×", color = palette.gutterText, fontWeight = FontWeight.Bold)
                                OutlinedTextField(
                                    value = customHInput,
                                    onValueChange = { customHInput = it.filter(Char::isDigit).take(4) },
                                    label = { Text("Height") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            Button(
                                onClick = {
                                    val w = (customWInput.toIntOrNull() ?: 1024).coerceIn(240, 2560)
                                    val h = (customHInput.toIntOrNull() ?: 768).coerceIn(320, 2560)
                                    customWidthCss = w
                                    customHeightCss = h
                                    customWInput = w.toString()
                                    customHInput = h.toString()
                                    useCustomSize = true
                                    deviceDropdownOpen = false
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = palette.accent,
                                    contentColor = Color(0xFF062033)
                                ),
                                modifier = Modifier.fillMaxWidth().height(36.dp)
                            ) {
                                Text("Apply Custom Size", style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                }
            }
        }

        // In-tree modal overlay for window.open / target="_blank" popup windows
        val activePopup = popupWebView
        if (activePopup != null) {
            BackHandler { popupWebView = null }
            val scrimInteraction = remember { MutableInteractionSource() }
            val cardInteraction = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xA6000000))
                    .clickable(
                        interactionSource = scrimInteraction,
                        indication = null,
                        onClick = {}
                    )
                    .padding(12.dp),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = palette.surfaceChrome,
                    border = BorderStroke(1.dp, palette.accent.copy(alpha = 0.65f)),
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable(
                            interactionSource = cardInteraction,
                            indication = null,
                            onClick = {}
                        )
                        .testTag("preview_popup_window_dialog")
                ) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(palette.surfaceElevated)
                                .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = popupTitle.ifBlank { "Popup" },
                                    style = MaterialTheme.typography.labelLarge,
                                    color = palette.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (popupUrl.isNotBlank()) {
                                    Text(
                                        text = popupUrl,
                                        style = TextStyle(
                                            fontFamily = JetBrainsMonoFamily,
                                            fontSize = 10.sp,
                                            color = palette.gutterText
                                        ),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            IconButton(
                                onClick = { popupWebView = null },
                                modifier = Modifier.testTag("preview_popup_close_btn")
                            ) {
                                Icon(
                                    Icons.Rounded.Close,
                                    contentDescription = "Close Popup",
                                    tint = palette.textPrimary
                                )
                            }
                        }
                        HorizontalDivider(color = palette.borderSubtle)
                        key(activePopup) {
                            AndroidView(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                                factory = { activePopup },
                                onRelease = { child ->
                                    runCatching {
                                        child.stopLoading()
                                        child.destroy()
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun PreviewWebViewHost(
    projectDir: File,
    entryUrl: String,
    isDesktopUa: Boolean,
    isFullMode: Boolean,
    initialScalePercent: Int,
    emulationRef: AtomicReference<ViewportEmulationSpec>,
    erudaEnabledRef: AtomicBoolean,
    onWebViewReady: (WebView) -> Unit,
    onOpenPopup: (WebView, String, String) -> Unit,
    onPopupMetaUpdate: (String?, String?) -> Unit,
    onClosePopup: () -> Unit,
    onAppendLog: (ConsoleLevel, String) -> Unit,
    modifier: Modifier = Modifier
) {
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            WebView.setWebContentsDebuggingEnabled(true)
            fun configurePreviewSettings(view: WebView, desktopUa: Boolean, fullMode: Boolean, scalePct: Int) {
                view.layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                view.settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    allowContentAccess = true
                    allowFileAccess = false
                    cacheMode = WebSettings.LOAD_NO_CACHE
                    mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                    defaultTextEncodingName = "UTF-8"
                    textZoom = 100
                    useWideViewPort = true
                    // Disable overview zoom-out so pages, modals, and fixed bottom popups render at true browser scale
                    loadWithOverviewMode = false
                    mediaPlaybackRequiresUserGesture = false
                    javaScriptCanOpenWindowsAutomatically = true
                    setSupportMultipleWindows(true)
                    setSupportZoom(true)
                    builtInZoomControls = true
                    displayZoomControls = false
                    userAgentString = if (desktopUa) DESKTOP_USER_AGENT else MOBILE_USER_AGENT
                }
                view.setInitialScale(if (fullMode) 0 else scalePct)
            }

            WebView(ctx).apply {
                configurePreviewSettings(this, isDesktopUa, isFullMode, initialScalePercent)

                addJavascriptInterface(
                    RonConsoleBridge { lvl, msg ->
                        post { onAppendLog(lvl, msg) }
                    },
                    "RonBridge"
                )

                webChromeClient = object : WebChromeClient() {
                    override fun onConsoleMessage(consoleMessage: ConsoleMessage): Boolean {
                        val lvl = when (consoleMessage.messageLevel()) {
                            ConsoleMessage.MessageLevel.ERROR -> ConsoleLevel.ERROR
                            ConsoleMessage.MessageLevel.WARNING -> ConsoleLevel.WARN
                            ConsoleMessage.MessageLevel.TIP -> ConsoleLevel.INFO
                            else -> ConsoleLevel.LOG
                        }
                        post {
                            onAppendLog(
                                lvl,
                                "${consoleMessage.message()} (Ln ${consoleMessage.lineNumber()})"
                            )
                        }
                        return true
                    }

                    override fun onCreateWindow(
                        view: WebView,
                        isDialog: Boolean,
                        isUserGesture: Boolean,
                        resultMsg: Message?
                    ): Boolean {
                        val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
                        val childWebView = WebView(view.context).apply {
                            configurePreviewSettings(this, desktopUa = isDesktopUa, fullMode = true, scalePct = 0)
                            webChromeClient = object : WebChromeClient() {
                                override fun onReceivedTitle(v: WebView?, title: String?) {
                                    post { onPopupMetaUpdate(title, v?.url) }
                                }

                                override fun onCloseWindow(window: WebView?) {
                                    post { onClosePopup() }
                                }

                                override fun onConsoleMessage(consoleMessage: ConsoleMessage): Boolean {
                                    val lvl = when (consoleMessage.messageLevel()) {
                                        ConsoleMessage.MessageLevel.ERROR -> ConsoleLevel.ERROR
                                        ConsoleMessage.MessageLevel.WARNING -> ConsoleLevel.WARN
                                        ConsoleMessage.MessageLevel.TIP -> ConsoleLevel.INFO
                                        else -> ConsoleLevel.LOG
                                    }
                                    post {
                                        onAppendLog(
                                            lvl,
                                            "[popup] ${consoleMessage.message()} (Ln ${consoleMessage.lineNumber()})"
                                        )
                                    }
                                    return true
                                }
                            }
                            webViewClient = object : WebViewClient() {
                                override fun shouldInterceptRequest(
                                    v: WebView,
                                    request: WebResourceRequest
                                ): WebResourceResponse? {
                                    val uri = request.url
                                    if (uri.host != LOCAL_HOST) return super.shouldInterceptRequest(v, request)
                                    val rel = uri.path?.trimStart('/').orEmpty().ifEmpty { "index.html" }
                                    return serveLocalProjectResource(
                                        projectDir = projectDir,
                                        relativePath = rel,
                                        viewportSpec = ViewportEmulationSpec(isFull = true),
                                        injectEruda = false,
                                        isMainFrame = request.isForMainFrame
                                    )
                                }

                                override fun onPageFinished(v: WebView, url: String?) {
                                    super.onPageFinished(v, url)
                                    post { onPopupMetaUpdate(v.title, url) }
                                }
                            }
                        }
                        transport.webView = childWebView
                        resultMsg.sendToTarget()
                        post { onOpenPopup(childWebView, "Popup", "") }
                        return true
                    }
                }

                webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(
                        view: WebView,
                        request: WebResourceRequest
                    ): WebResourceResponse? {
                        val uri = request.url
                        if (uri.host != LOCAL_HOST) return super.shouldInterceptRequest(view, request)
                        val rel = uri.path?.trimStart('/').orEmpty().ifEmpty { "index.html" }
                        return serveLocalProjectResource(
                            projectDir = projectDir,
                            relativePath = rel,
                            viewportSpec = emulationRef.get(),
                            injectEruda = erudaEnabledRef.get(),
                            isMainFrame = request.isForMainFrame
                        )
                    }

                    override fun onPageFinished(view: WebView, url: String?) {
                        super.onPageFinished(view, url)
                        view.evaluateJavascript(CONSOLE_HOOK_JS, null)
                        if (erudaEnabledRef.get()) {
                            view.evaluateJavascript(ERUDA_BOOT_JS, null)
                        }
                    }
                }

                loadUrl(entryUrl)
                onWebViewReady(this)
            }
        },
        onRelease = { view ->
            runCatching {
                view.stopLoading()
                view.removeJavascriptInterface("RonBridge")
                view.destroy()
            }
        }
    )
}

@Composable
private fun ConsoleFilterChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val palette = LocalSyntaxPalette.current
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = if (selected) palette.accent.copy(alpha = 0.2f) else palette.surfaceElevated,
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) palette.accent else palette.gutterText,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

@Composable
fun ConsoleEntryRow(entry: ConsoleEntry) {
    val palette = LocalSyntaxPalette.current
    val (color, bg) = when (entry.level) {
        ConsoleLevel.ERROR -> palette.diffRemoveText to palette.diffRemoveBg
        ConsoleLevel.WARN -> Color(0xFFFBBF24) to Color(0x22FBBF24)
        ConsoleLevel.RESULT -> palette.runGreen to palette.diffAddBg
        ConsoleLevel.INFO -> palette.accent to Color.Transparent
        ConsoleLevel.LOG -> palette.textPrimary to Color.Transparent
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .padding(horizontal = 6.dp, vertical = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = entry.timestamp,
            style = TextStyle(fontFamily = JetBrainsMonoFamily, fontSize = 11.sp, color = palette.gutterText)
        )
        Text(
            text = entry.message,
            style = TextStyle(fontFamily = JetBrainsMonoFamily, fontSize = 12.sp, color = color),
            modifier = Modifier.weight(1f)
        )
    }
}

private val VIEWPORT_META_REGEX = Regex(
    """<meta\s+[^>]*name\s*=\s*["']viewport["'][^>]*>""",
    setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
)

private val DOCTYPE_REGEX = Regex("""<!DOCTYPE\s+[^>]*>""", RegexOption.IGNORE_CASE)
private val HTML_OPEN_REGEX = Regex("""<html[^>]*>""", RegexOption.IGNORE_CASE)
private val HEAD_OPEN_REGEX = Regex("""<head[^>]*>""", RegexOption.IGNORE_CASE)

private fun patchHtmlForPreview(
    html: String,
    spec: ViewportEmulationSpec,
    injectEruda: Boolean
): String {
    val hasViewport = VIEWPORT_META_REGEX.containsMatchIn(html)
    val shouldForceViewport = !spec.isFull && spec.targetWidthCss != null
    val baseHtml = if (shouldForceViewport) {
        VIEWPORT_META_REGEX.replace(html, "")
    } else {
        html
    }

    val viewportMeta = when {
        shouldForceViewport ->
            """<meta name="viewport" content="width=${spec.targetWidthCss}, minimum-scale=0.1, maximum-scale=5.0, user-scalable=yes">"""
        !hasViewport ->
            """<meta name="viewport" content="width=device-width, initial-scale=1.0">"""
        else -> ""
    }

    val earlyHeadHook = if (injectEruda) {
        "<script>$EARLY_CAPTURE_JS</script>"
    } else {
        ""
    }

    val headPayload = listOf(viewportMeta, earlyHeadHook).filter { it.isNotEmpty() }.joinToString("\n")
    val withHead = if (headPayload.isEmpty()) {
        baseHtml
    } else {
        val headMatch = HEAD_OPEN_REGEX.find(baseHtml)
        val htmlMatch = HTML_OPEN_REGEX.find(baseHtml)
        val doctypeMatch = DOCTYPE_REGEX.find(baseHtml)
        when {
            headMatch != null ->
                baseHtml.substring(0, headMatch.range.last + 1) + "\n" + headPayload + "\n" + baseHtml.substring(headMatch.range.last + 1)
            htmlMatch != null ->
                baseHtml.substring(0, htmlMatch.range.last + 1) + "\n<head>\n" + headPayload + "\n</head>\n" + baseHtml.substring(htmlMatch.range.last + 1)
            doctypeMatch != null ->
                baseHtml.substring(0, doctypeMatch.range.last + 1) + "\n" + headPayload + "\n" + baseHtml.substring(doctypeMatch.range.last + 1)
            else ->
                "$headPayload\n$baseHtml"
        }
    }

    if (!injectEruda) return withHead

    val bodyClose = Regex("""</body\s*>""", RegexOption.IGNORE_CASE).find(withHead)
    val erudaBootTag = "\n<script>$ERUDA_BOOT_JS</script>\n"
    return if (bodyClose != null) {
        withHead.substring(0, bodyClose.range.first) + erudaBootTag + withHead.substring(bodyClose.range.first)
    } else {
        withHead + erudaBootTag
    }
}

private fun serveLocalProjectResource(
    projectDir: File,
    relativePath: String,
    viewportSpec: ViewportEmulationSpec,
    injectEruda: Boolean,
    isMainFrame: Boolean = true
): WebResourceResponse {
    val target = File(projectDir, relativePath)
    if (!target.canonicalPath.startsWith(projectDir.canonicalPath) || !target.exists() || !target.isFile) {
        val html404 = "<html><body style='background:#141824;color:#f87171;font-family:sans-serif;padding:24px;'><h3>404 — File Not Found</h3><p>$relativePath</p></body></html>"
        return WebResourceResponse("text/html", "UTF-8", 404, "Not Found", emptyMap(), ByteArrayInputStream(html404.toByteArray()))
    }

    val ext = target.extension.lowercase()
    if (isMainFrame && (ext == "md" || ext == "markdown")) {
        val rendered = patchHtmlForPreview(wrapMarkdownAsHtml(target.name, target.readText()), viewportSpec, injectEruda)
        return WebResourceResponse("text/html", "UTF-8", ByteArrayInputStream(rendered.toByteArray()))
    }
    if (isMainFrame && ext == "svg") {
        val rendered = patchHtmlForPreview(wrapSvgAsHtml(target.name, target.readText()), viewportSpec, injectEruda)
        return WebResourceResponse("text/html", "UTF-8", ByteArrayInputStream(rendered.toByteArray()))
    }
    if (ext == "html" || ext == "htm") {
        val rawHtml = runCatching { target.readText() }.getOrDefault("")
        val patched = patchHtmlForPreview(rawHtml, viewportSpec, injectEruda)
        return WebResourceResponse("text/html", "UTF-8", ByteArrayInputStream(patched.toByteArray()))
    }

    val (mime, encoding) = when (ext) {
        "css" -> "text/css" to "UTF-8"
        "js", "mjs", "jsx" -> "application/javascript" to "UTF-8"
        "ts", "tsx", "txt", "csv" -> "text/plain" to "UTF-8"
        "json", "map" -> "application/json" to "UTF-8"
        "xml" -> "application/xml" to "UTF-8"
        "svg" -> "image/svg+xml" to "UTF-8"
        "png" -> "image/png" to null
        "jpg", "jpeg" -> "image/jpeg" to null
        "webp" -> "image/webp" to null
        "avif" -> "image/avif" to null
        "gif" -> "image/gif" to null
        "ico" -> "image/x-icon" to null
        "woff2" -> "font/woff2" to null
        "woff" -> "font/woff" to null
        "ttf" -> "font/ttf" to null
        "otf" -> "font/otf" to null
        "wasm" -> "application/wasm" to null
        "mp3" -> "audio/mpeg" to null
        "wav" -> "audio/wav" to null
        "ogg" -> "audio/ogg" to null
        "mp4" -> "video/mp4" to null
        "webm" -> "video/webm" to null
        else -> "application/octet-stream" to null
    }
    return WebResourceResponse(mime, encoding, FileInputStream(target))
}

private fun wrapMarkdownAsHtml(title: String, markdown: String): String {
    val escaped = markdown.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    val html = escaped
        .replace(Regex("(?m)^### (.+)$"), "<h3>$1</h3>")
        .replace(Regex("(?m)^## (.+)$"), "<h2>$1</h2>")
        .replace(Regex("(?m)^# (.+)$"), "<h1>$1</h1>")
        .replace(Regex("(?m)^> (.+)$"), "<blockquote>$1</blockquote>")
        .replace(Regex("(?s)```[a-zA-Z]*\\n(.*?)```"), "<pre><code>$1</code></pre>")
        .replace(Regex("`([^`]+)`"), "<code>$1</code>")
        .replace(Regex("\\*\\*([^*]+)\\*\\*"), "<strong>$1</strong>")
        .replace(Regex("(?m)^- \\[x\\] (.+)$"), "<li class='done'>☑ $1</li>")
        .replace(Regex("(?m)^- \\[ \\] (.+)$"), "<li>☐ $1</li>")
        .replace(Regex("(?m)^- (.+)$"), "<li>• $1</li>")
        .replace("\n\n", "<br/><br/>")

    return """
<!DOCTYPE html>
<html>
<head>
<meta name="viewport" content="width=device-width, initial-scale=1.0"/>
<title>$title</title>
<style>
  body { background:#0f1420; color:#e6edf7; font-family:system-ui,sans-serif; padding:22px; line-height:1.65; max-width:720px; margin:0 auto; }
  h1,h2,h3 { color:#38bdf8; margin-top:18px; }
  code { background:#1e293b; color:#6ee7b7; padding:2px 6px; border-radius:6px; font-family:monospace; }
  pre { background:#182032; border:1px solid #2a3652; padding:14px; border-radius:12px; overflow-x:auto; }
  pre code { background:none; padding:0; }
  blockquote { border-left:3px solid #38bdf8; margin:12px 0; padding:6px 14px; background:#182032; border-radius:0 8px 8px 0; color:#94a3b8; }
  li { list-style:none; margin:4px 0; }
  li.done { color:#34d399; }
</style>
</head>
<body>$html</body>
</html>
    """.trimIndent()
}

private fun wrapSvgAsHtml(title: String, svgSource: String): String = """
<!DOCTYPE html>
<html>
<head>
<meta name="viewport" content="width=device-width, initial-scale=1.0"/>
<title>$title</title>
<style>
  body {
    margin:0; min-height:100vh; display:grid; place-items:center;
    background-color:#141824;
    background-image: linear-gradient(45deg, #1d2436 25%, transparent 25%),
      linear-gradient(-45deg, #1d2436 25%, transparent 25%),
      linear-gradient(45deg, transparent 75%, #1d2436 75%),
      linear-gradient(-45deg, transparent 75%, #1d2436 75%);
    background-size: 24px 24px;
    background-position: 0 0, 0 12px, 12px -12px, -12px 0;
  }
  svg { max-width:92vw; max-height:85vh; }
</style>
</head>
<body>$svgSource</body>
</html>
""".trimIndent()

private val CONSOLE_HOOK_JS = """
(function() {
  if (window.__ronideHooked) return;
  window.__ronideHooked = true;
  window.addEventListener('error', function(e) {
    if (window.RonBridge) RonBridge.postLog('ERROR', e.message + ' (Ln ' + e.lineno + ')');
  });
  window.addEventListener('unhandledrejection', function(e) {
    if (window.RonBridge) RonBridge.postLog('ERROR', 'Unhandled Promise: ' + String(e.reason));
  });
})();
""".trimIndent()

// Captures logs & fetch/XHR requests from line 1 before user scripts execute
private val EARLY_CAPTURE_JS = """
(function(){
  if (window.__ronLogs) return;
  window.__ronLogs = [];
  window.__ronNet = [];
  ['log','warn','error','info'].forEach(function(fn){
    var orig = console[fn];
    console[fn] = function(){
      try {
        var msg = Array.prototype.slice.call(arguments).map(function(a){
          if (typeof a === 'object') { try { return JSON.stringify(a); } catch(e){ return String(a); } }
          return String(a);
        }).join(' ');
        window.__ronLogs.push({ t: fn.toUpperCase(), m: msg });
        if (window.__ronLogs.length > 200) window.__ronLogs.shift();
        if (window.__ronRefreshEruda) window.__ronRefreshEruda();
      } catch(e){}
      if (orig) return orig.apply(console, arguments);
    };
  });
  if (window.fetch) {
    var origFetch = window.fetch;
    window.fetch = function(input, init) {
      var url = typeof input === 'string' ? input : (input && input.url ? input.url : '');
      var method = (init && init.method) ? init.method : 'GET';
      var t0 = Date.now();
      return origFetch.apply(this, arguments).then(function(res){
        window.__ronNet.push({ method: method, url: url, status: res.status, ms: Date.now() - t0 });
        if (window.__ronRefreshEruda) window.__ronRefreshEruda();
        return res;
      }, function(err){
        window.__ronNet.push({ method: method, url: url, status: 'ERR', ms: Date.now() - t0 });
        if (window.__ronRefreshEruda) window.__ronRefreshEruda();
        throw err;
      });
    };
  }
})();
""".trimIndent()

// Loads official Eruda CDN (2.5s fast timeout), automatically upgrading or falling back to built-in Eruda DevTools
private val ERUDA_BOOT_JS = """
(function() {
  if (window.__ronideErudaBooting) return;
  window.__ronideErudaBooting = true;

  function removeFallback() {
    var fb = document.getElementById('__ronide_eruda_root');
    if (fb) fb.remove();
  }

  function initOfficialEruda(openNow) {
    removeFallback();
    if (!window.eruda) return false;
    try {
      if (!window.__ronideErudaReady) {
        window.eruda.init({ defaults: { displaySize: 52, theme: 'Dark' } });
        window.__ronideErudaReady = true;
      }
      if (openNow || window.__ronideWantShow) {
        window.eruda.show();
      }
      return true;
    } catch (e) {
      return false;
    }
  }

  function mountBuiltInEruda(openNow) {
    if (window.eruda && window.__ronideErudaReady) return;
    var existing = document.getElementById('__ronide_eruda_root');
    if (existing) {
      if (openNow && window.__ronideShowBuiltIn) {
        window.__ronideShowBuiltIn();
      }
      return;
    }
    var root = document.createElement('div');
    root.id = '__ronide_eruda_root';
    root.style.cssText = 'all:initial;position:fixed;right:0;bottom:0;width:0;height:0;overflow:visible;z-index:2147483647;pointer-events:none;';
    var shadow = root.attachShadow ? root.attachShadow({ mode: 'open' }) : root;

    var fab = document.createElement('button');
    fab.id = '__ronide_eruda_fab';
    fab.textContent = '⚙';
    fab.style.cssText = 'position:fixed;right:12px;bottom:12px;width:44px;height:44px;border-radius:22px;border:2px solid #38bdf8;background:#0f172a;color:#38bdf8;font-size:20px;box-shadow:0 4px 16px rgba(0,0,0,0.55);cursor:pointer;display:flex;align-items:center;justify-content:center;pointer-events:auto;box-sizing:border-box;margin:0;padding:0;z-index:2147483647;';

    var panel = document.createElement('div');
    panel.id = '__ronide_eruda_panel';
    panel.style.cssText = 'display:' + ((openNow || window.__ronideWantShow) ? 'flex' : 'none') + ';flex-direction:column;position:fixed;left:0;right:0;bottom:0;height:52vh;background:#0f172a;color:#e2e8f0;border-top:2px solid #38bdf8;z-index:2147483646;font-family:monospace;font-size:12px;box-shadow:0 -6px 24px rgba(0,0,0,0.6);pointer-events:auto;box-sizing:border-box;margin:0;padding:0;';

    var activeTab = 'console';
    panel.innerHTML =
      '<div style="display:flex;align-items:center;gap:4px;background:#1e293b;padding:6px 8px;border-bottom:1px solid #334155;">' +
        '<button data-tab="console" class="__rtab" style="background:#38bdf8;color:#062033;border:none;border-radius:6px;padding:4px 9px;font-weight:bold;font-size:11px;">Console</button>' +
        '<button data-tab="elements" class="__rtab" style="background:#0f172a;color:#cbd5e1;border:1px solid #334155;border-radius:6px;padding:4px 9px;font-size:11px;">Elements</button>' +
        '<button data-tab="network" class="__rtab" style="background:#0f172a;color:#cbd5e1;border:1px solid #334155;border-radius:6px;padding:4px 9px;font-size:11px;">Network</button>' +
        '<button data-tab="storage" class="__rtab" style="background:#0f172a;color:#cbd5e1;border:1px solid #334155;border-radius:6px;padding:4px 9px;font-size:11px;">Storage</button>' +
        '<button data-tab="info" class="__rtab" style="background:#0f172a;color:#cbd5e1;border:1px solid #334155;border-radius:6px;padding:4px 9px;font-size:11px;">Info</button>' +
        '<span style="flex:1"></span>' +
        '<button id="__ronide_eruda_close" style="background:#334155;color:#f8fafc;border:none;border-radius:6px;padding:4px 9px;font-weight:bold;">✕</button>' +
      '</div>' +
      '<div id="__ronide_eruda_body" style="flex:1;overflow:auto;padding:8px;white-space:pre-wrap;word-break:break-word;"></div>' +
      '<div id="__ronide_eruda_repl" style="display:flex;gap:6px;padding:6px 8px;background:#1e293b;border-top:1px solid #334155;">' +
        '<input id="__ronide_eruda_input" placeholder="Run JS expression..." style="flex:1;background:#0f172a;color:#f8fafc;border:1px solid #334155;border-radius:6px;padding:6px 8px;font-family:monospace;font-size:12px;" />' +
        '<button id="__ronide_eruda_run" style="background:#34d399;color:#042f1e;border:none;border-radius:6px;padding:6px 12px;font-weight:bold;">Run</button>' +
      '</div>';

    shadow.appendChild(fab);
    shadow.appendChild(panel);
    (document.body || document.documentElement).appendChild(root);

    function esc(s){ return String(s).replace(/&/g,'&amp;').replace(/</g,'&lt;').replace(/>/g,'&gt;'); }
    function qs(sel){ return shadow.querySelector(sel); }

    function renderTab() {
      var body = qs('#__ronide_eruda_body');
      var repl = qs('#__ronide_eruda_repl');
      if (!body) return;
      if (repl) repl.style.display = activeTab === 'console' ? 'flex' : 'none';
      if (activeTab === 'console') {
        var logs = window.__ronLogs || [];
        if (!logs.length) {
          body.innerHTML = '<div style="color:#94a3b8;">Eruda DevTools Console ready. Run JS below or log from your script.</div>';
        } else {
          body.innerHTML = logs.map(function(l){
            var c = l.t === 'ERROR' ? '#f87171' : (l.t === 'WARN' ? '#fbbf24' : '#e2e8f0');
            return '<div style="padding:3px 0;border-bottom:1px solid #1e293b;color:' + c + '">[' + l.t + '] ' + esc(l.m) + '</div>';
          }).join('');
        }
      } else if (activeTab === 'elements') {
        var clone = document.documentElement.cloneNode(true);
        var rm = clone.querySelector('#__ronide_eruda_root');
        if (rm) rm.remove();
        body.innerHTML = '<pre style="margin:0;color:#6ee7b7;font-size:11px;">' + esc(clone.outerHTML.slice(0, 12000)) + '</pre>';
      } else if (activeTab === 'network') {
        var net = window.__ronNet || [];
        body.innerHTML = net.length ? net.map(function(n){
          return '<div style="padding:4px 0;border-bottom:1px solid #1e293b;"><b>' + esc(n.method) + '</b> ' + esc(n.url) + ' <span style="color:#38bdf8;">(' + n.status + ' • ' + n.ms + 'ms)</span></div>';
        }).join('') : '<div style="color:#94a3b8;">No fetch requests captured yet.</div>';
      } else if (activeTab === 'storage') {
        var rows = [];
        try {
          for (var i = 0; i < localStorage.length; i++) {
            var k = localStorage.key(i);
            rows.push('localStorage.' + k + ' = ' + localStorage.getItem(k));
          }
        } catch(e){}
        rows.push('cookies: ' + (document.cookie || '(none)'));
        body.innerHTML = '<pre style="margin:0;color:#cbd5e1;">' + esc(rows.join('\n')) + '</pre>';
      } else if (activeTab === 'info') {
        body.innerHTML =
          '<div style="line-height:1.7;">' +
          '<div><b>Viewport:</b> ' + window.innerWidth + ' × ' + window.innerHeight + ' px</div>' +
          '<div><b>Screen:</b> ' + screen.width + ' × ' + screen.height + ' (DPR ' + window.devicePixelRatio + ')</div>' +
          '<div><b>URL:</b> ' + esc(location.href) + '</div>' +
          '<div><b>User-Agent:</b> ' + esc(navigator.userAgent) + '</div>' +
          '</div>';
      }
    }

    window.__ronRefreshEruda = renderTab;
    window.__ronideShowBuiltIn = function(){ panel.style.display = 'flex'; renderTab(); };
    window.__ronideHideBuiltIn = function(){ panel.style.display = 'none'; };

    fab.onclick = function() {
      var open = panel.style.display === 'none';
      panel.style.display = open ? 'flex' : 'none';
      if (open) renderTab();
    };
    var closeBtn = qs('#__ronide_eruda_close');
    if (closeBtn) closeBtn.onclick = function(){ panel.style.display = 'none'; };

    var tabs = panel.querySelectorAll('.__rtab');
    for (var i = 0; i < tabs.length; i++) {
      (function(btn){
        btn.onclick = function(){
          activeTab = btn.getAttribute('data-tab');
          for (var j = 0; j < tabs.length; j++) {
            var act = tabs[j].getAttribute('data-tab') === activeTab;
            tabs[j].style.background = act ? '#38bdf8' : '#0f172a';
            tabs[j].style.color = act ? '#062033' : '#cbd5e1';
            tabs[j].style.fontWeight = act ? 'bold' : 'normal';
          }
          renderTab();
        };
      })(tabs[i]);
    }

    var runBtn = qs('#__ronide_eruda_run');
    var inputEl = qs('#__ronide_eruda_input');
    function evalInput() {
      if (!inputEl) return;
      var code = inputEl.value.trim();
      if (!code) return;
      inputEl.value = '';
      window.__ronLogs.push({ t: 'INFO', m: '> ' + code });
      try {
        var r = eval(code);
        window.__ronLogs.push({ t: 'LOG', m: '← ' + (typeof r === 'object' ? JSON.stringify(r) : String(r)) });
      } catch (e) {
        window.__ronLogs.push({ t: 'ERROR', m: e.message });
      }
      renderTab();
    }
    if (runBtn) runBtn.onclick = evalInput;
    if (inputEl) inputEl.onkeydown = function(e){ if (e.key === 'Enter') evalInput(); };

    renderTab();
  }

  window.__ronideMountBuiltIn = mountBuiltInEruda;

  if (window.eruda) {
    initOfficialEruda(false);
    return;
  }

  // Mount built-in Eruda after 2.5s if CDN hasn't loaded yet, while still upgrading cleanly if CDN arrives
  var fallbackTimer = setTimeout(function(){
    if (!window.eruda) mountBuiltInEruda(!!window.__ronideWantShow);
  }, 2500);

  function loadCdn(src, onFail) {
    var s = document.createElement('script');
    s.src = src;
    s.async = true;
    s.onload = function() {
      clearTimeout(fallbackTimer);
      initOfficialEruda(!!window.__ronideWantShow);
    };
    s.onerror = function() {
      s.remove();
      onFail();
    };
    (document.head || document.documentElement).appendChild(s);
  }

  loadCdn('https://cdn.jsdelivr.net/npm/eruda', function(){
    loadCdn('https://unpkg.com/eruda', function(){
      clearTimeout(fallbackTimer);
      mountBuiltInEruda(!!window.__ronideWantShow);
    });
  });
})();
""".trimIndent()

private val ERUDA_SHOW_JS = """
(function() {
  window.__ronideWantShow = true;
  if (!window.__ronideErudaBooting) {
    $ERUDA_BOOT_JS
  }
  if (window.eruda) {
    try {
      if (!window.__ronideErudaReady) {
        window.eruda.init({ defaults: { displaySize: 52, theme: 'Dark' } });
        window.__ronideErudaReady = true;
      }
      window.eruda.show();
      return;
    } catch (e) {}
  }
  if (window.__ronideShowBuiltIn) {
    window.__ronideShowBuiltIn();
  } else if (window.__ronideMountBuiltIn) {
    window.__ronideMountBuiltIn(true);
  }
})();
""".trimIndent()

private val ERUDA_HIDE_JS = """
(function() {
  window.__ronideWantShow = false;
  try {
    if (window.eruda && window.__ronideErudaReady) {
      window.eruda.hide();
    }
  } catch (e) {}
  if (window.__ronideHideBuiltIn) {
    window.__ronideHideBuiltIn();
  }
})();
""".trimIndent()
