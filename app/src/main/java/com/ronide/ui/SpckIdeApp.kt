package com.ronide.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.DesktopWindows
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.FindReplace
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import android.view.WindowManager
import androidx.core.content.ContextCompat
import com.ronide.data.terminal.RonTerminalForegroundService
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ronide.data.git.GitHubApiClient
import com.ronide.data.model.DrawerTab
import com.ronide.data.model.EditorThemeId
import com.ronide.data.model.WorkspaceOverlay
import com.ronide.data.terminal.IdeFirstTimeSetupRunner
import com.ronide.ui.components.BottomTermuxPanel
import com.ronide.ui.components.CloneProgressDialog
import com.ronide.ui.components.CodeEditorPane
import com.ronide.ui.components.CommandPaletteDialog
import com.ronide.ui.components.CommitDiffViewerScreen
import com.ronide.ui.components.CreditsScreen
import com.ronide.ui.components.DeviceFolderPickerDialog
import com.ronide.ui.components.DiffViewerScreen
import com.ronide.ui.components.DrawerWorkspace
import com.ronide.ui.components.FileCompareScreen
import com.ronide.ui.components.FirstTimeSetupScreen
import com.ronide.ui.components.FlatLoadingBar
import com.ronide.ui.components.FullScreenTermuxScreen
import com.ronide.ui.components.GitHubHubScreen
import com.ronide.ui.components.HiddenCloneBanner
import com.ronide.ui.components.LivePreviewScreen
import com.ronide.ui.components.LocalHistoryScreen
import com.ronide.ui.components.MissingRuntimeInstallDialog
import com.ronide.ui.components.OpenTabsBar
import com.ronide.ui.components.PatchDiffViewerScreen
import com.ronide.ui.components.RevisionDiffViewerScreen
import com.ronide.ui.components.SettingsScreen
import com.ronide.ui.components.SimplePathDialog
import com.ronide.ui.components.TermuxX11DisplayScreen
import com.ronide.ui.components.WorkflowRunLogsScreen
import com.ronide.ui.theme.LocalSyntaxPalette
import com.ronide.ui.theme.SpckStudioTheme
import com.ronide.ui.viewmodel.EditorPaneSlice
import com.ronide.ui.viewmodel.IdeViewModel
import com.ronide.ui.viewmodel.TabsBarSlice
import com.ronide.ui.viewmodel.ToolbarUiSlice
import com.termux.app.RonTermuxBridge

@Stable
private class IdeChromeOverlayState {
    var isDrawerOpen by mutableStateOf(false)
    var isOverflowMenuOpen by mutableStateOf(false)
}

@Composable
fun SpckIdeApp(
    viewModel: IdeViewModel = viewModel(),
    pendingNavTarget: String? = null,
    onConsumeNavTarget: () -> Unit = {}
) {
    val context = LocalContext.current
    var needsFirstTimeSetup by remember {
        mutableStateOf(IdeFirstTimeSetupRunner.needsInitialSetup(context))
    }
    val themeId by viewModel.themeFlow.collectAsStateWithLifecycle(initialValue = EditorThemeId.SPCK_DARK)
    val keepScreenOn by remember(viewModel) {
        viewModel.uiState
    }.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val chromeState = remember { IdeChromeOverlayState() }
    var showQuickNewFileDialog by remember { mutableStateOf(false) }
    var showOpenFolderDialog by remember { mutableStateOf(false) }
    var showDefaultProjectsDirDialog by remember { mutableStateOf(false) }

    LaunchedEffect(pendingNavTarget, needsFirstTimeSetup) {
        if (needsFirstTimeSetup || pendingNavTarget.isNullOrBlank()) return@LaunchedEffect
        when (pendingNavTarget) {
            com.ronide.MainActivity.EXTRA_NAV_TERMINAL -> {
                chromeState.isDrawerOpen = false
                viewModel.openTerminal(initialTab = 0)
            }
            com.ronide.MainActivity.EXTRA_NAV_EXTENSIONS -> {
                viewModel.closeOverlay()
                viewModel.selectDrawerTab(DrawerTab.EXTENSIONS)
                chromeState.isDrawerOpen = true
            }
            com.ronide.MainActivity.EXTRA_NAV_CLONE_PROGRESS -> {
                viewModel.showCloneProgress()
            }
        }
        onConsumeNavTarget()
    }

    DisposableEffect(keepScreenOn.settings.keepScreenOn) {
        val window = (context as? Activity)?.window
        if (keepScreenOn.settings.keepScreenOn) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        viewModel.autoSaveIfEnabled()
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.onAppResumed()
    }

    val importFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri -> uri?.let { viewModel.importSingleFile(it) } }

    val importZipLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri -> uri?.let { viewModel.importProjectZip(it) } }

    val exportZipLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri -> uri?.let { viewModel.exportProjectZip(it) } }

    val openFolderTreeLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        uri?.let {
            chromeState.isDrawerOpen = false
            viewModel.openExternalFolderUri(it)
        }
    }

    val defaultProjectsDirTreeLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri -> uri?.let { viewModel.setDefaultProjectsDirFromUri(it) } }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            RonTerminalForegroundService.refreshIfRunning(context)
        }
    }

    var askedNotificationPermission by remember { mutableStateOf(false) }
    val hasActiveTerminalSession = keepScreenOn.terminal.sessions.any { it.isRunning } ||
        keepScreenOn.terminal.isBottomPanelOpen ||
        keepScreenOn.overlay is WorkspaceOverlay.Terminal
    val hasActiveClone = keepScreenOn.cloneProgress?.isActive == true
    LaunchedEffect(hasActiveTerminalSession, hasActiveClone) {
        if ((hasActiveTerminalSession || hasActiveClone) && !askedNotificationPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                askedNotificationPermission = true
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else if (hasActiveTerminalSession) {
                RonTerminalForegroundService.refreshIfRunning(context)
            }
        }
    }

    val onOpenExtensionsDrawer = remember(viewModel, chromeState) {
        {
            chromeState.isOverflowMenuOpen = false
            viewModel.closeOverlay()
            viewModel.selectDrawerTab(DrawerTab.EXTENSIONS)
            chromeState.isDrawerOpen = true
        }
    }
    val onOpenDrawer = remember(chromeState) {
        {
            chromeState.isOverflowMenuOpen = false
            chromeState.isDrawerOpen = true
        }
    }
    val onCloseDrawer = remember(chromeState) { { chromeState.isDrawerOpen = false } }
    val onOpenOverflowMenu = remember(chromeState) { { chromeState.isOverflowMenuOpen = true } }
    val onShowQuickNewFile = remember { { showQuickNewFileDialog = true } }
    val onDismissQuickNewFile = remember { { showQuickNewFileDialog = false } }
    val onOpenFolderClick = remember { { showOpenFolderDialog = true } }
    val onPickDefaultProjectsDir = remember { { showDefaultProjectsDirDialog = true } }
    val onImportFileClick = remember(importFileLauncher) { { importFileLauncher.launch(arrayOf("*/*")) } }
    val onImportZipClick = remember(importZipLauncher) {
        {
            runCatching {
                importZipLauncher.launch(
                    arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")
                )
            }.onFailure {
                runCatching { importZipLauncher.launch(arrayOf("*/*")) }
            }
            Unit
        }
    }
    val onExportZipClick = remember(viewModel, exportZipLauncher) {
        { exportZipLauncher.launch(viewModel.currentExportZipFileName()) }
    }

    SpckStudioTheme(themeId = themeId) {
        if (needsFirstTimeSetup) {
            FirstTimeSetupScreen(
                onSetupComplete = {
                    needsFirstTimeSetup = false
                    viewModel.onFirstTimeSetupFinished()
                }
            )
            return@SpckStudioTheme
        }

        StatusSnackbarBridge(viewModel = viewModel, snackbarHostState = snackbarHostState)

        WorkspaceOverlayRouter(
            viewModel = viewModel,
            snackbarHostState = snackbarHostState,
            chromeState = chromeState,
            onOpenDrawer = onOpenDrawer,
            onCloseDrawer = onCloseDrawer,
            onOpenOverflowMenu = onOpenOverflowMenu,
            onOpenExtensionsDrawer = onOpenExtensionsDrawer,
            onShowQuickNewFile = onShowQuickNewFile,
            onOpenFolderClick = onOpenFolderClick,
            onPickDefaultProjectsDir = onPickDefaultProjectsDir,
            onImportFileClick = onImportFileClick,
            onImportZipClick = onImportZipClick,
            onExportZipClick = onExportZipClick
        )

        GlobalDialogsHost(
            viewModel = viewModel,
            showQuickNewFileDialog = showQuickNewFileDialog,
            onShowQuickNewFile = onShowQuickNewFile,
            onDismissQuickNewFile = onDismissQuickNewFile,
            onOpenExtensionsDrawer = onOpenExtensionsDrawer
        )

        if (showOpenFolderDialog) {
            DeviceFolderPickerDialog(
                title = "Open Project Folder",
                confirmLabel = "Open Folder",
                initialPath = viewModel.fileRepository.getActiveProjectsRootPath(),
                onDismiss = { showOpenFolderDialog = false },
                onSelectPath = { path ->
                    showOpenFolderDialog = false
                    chromeState.isDrawerOpen = false
                    viewModel.openExternalFolder(path)
                },
                onLaunchSystemPicker = { openFolderTreeLauncher.launch(null) }
            )
        }

        if (showDefaultProjectsDirDialog) {
            DeviceFolderPickerDialog(
                title = "Default Projects Folder",
                confirmLabel = "Set Default",
                initialPath = viewModel.fileRepository.getActiveProjectsRootPath(),
                onDismiss = { showDefaultProjectsDirDialog = false },
                onSelectPath = { path ->
                    showDefaultProjectsDirDialog = false
                    viewModel.setDefaultProjectsDir(path)
                },
                onLaunchSystemPicker = { defaultProjectsDirTreeLauncher.launch(null) }
            )
        }
    }
}

@Composable
private fun StatusSnackbarBridge(
    viewModel: IdeViewModel,
    snackbarHostState: SnackbarHostState
) {
    val statusMessage by viewModel.statusMessageFlow.collectAsStateWithLifecycle(initialValue = null)
    LaunchedEffect(statusMessage) {
        val msg = statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.consumeStatusMessage()
    }
}

@Composable
private fun WorkspaceOverlayRouter(
    viewModel: IdeViewModel,
    snackbarHostState: SnackbarHostState,
    chromeState: IdeChromeOverlayState,
    onOpenDrawer: () -> Unit,
    onCloseDrawer: () -> Unit,
    onOpenOverflowMenu: () -> Unit,
    onOpenExtensionsDrawer: () -> Unit,
    onShowQuickNewFile: () -> Unit,
    onOpenFolderClick: () -> Unit,
    onPickDefaultProjectsDir: () -> Unit,
    onImportFileClick: () -> Unit,
    onImportZipClick: () -> Unit,
    onExportZipClick: () -> Unit
) {
    val overlay by viewModel.overlayFlow.collectAsStateWithLifecycle(initialValue = WorkspaceOverlay.None)

    when (val current = overlay) {
        WorkspaceOverlay.None -> {
            // Isolate BoxWithConstraints so it only reads maxWidth and never subcomposes on UI state changes
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val isWide = maxWidth >= 840.dp
                val isMedium = maxWidth >= 600.dp
                AdaptiveWorkspaceShell(
                    isWide = isWide,
                    isMedium = isMedium,
                    viewModel = viewModel,
                    snackbarHostState = snackbarHostState,
                    chromeState = chromeState,
                    onOpenDrawer = onOpenDrawer,
                    onCloseDrawer = onCloseDrawer,
                    onOpenOverflowMenu = onOpenOverflowMenu,
                    onShowQuickNewFile = onShowQuickNewFile,
                    onOpenFolderClick = onOpenFolderClick,
                    onImportFileClick = onImportFileClick,
                    onImportZipClick = onImportZipClick,
                    onExportZipClick = onExportZipClick
                )
            }
        }

        else -> {
            ActiveOverlayScreen(
                overlay = current,
                viewModel = viewModel,
                onOpenExtensionsDrawer = onOpenExtensionsDrawer,
                onPickDefaultProjectsDir = onPickDefaultProjectsDir
            )
        }
    }
}

@Composable
private fun AdaptiveWorkspaceShell(
    isWide: Boolean,
    isMedium: Boolean,
    viewModel: IdeViewModel,
    snackbarHostState: SnackbarHostState,
    chromeState: IdeChromeOverlayState,
    onOpenDrawer: () -> Unit,
    onCloseDrawer: () -> Unit,
    onOpenOverflowMenu: () -> Unit,
    onShowQuickNewFile: () -> Unit,
    onOpenFolderClick: () -> Unit,
    onImportFileClick: () -> Unit,
    onImportZipClick: () -> Unit,
    onExportZipClick: () -> Unit
) {
    val tabletSplitMode by viewModel.tabletSplitModeFlow.collectAsStateWithLifecycle(initialValue = false)
    val usePermanentSidebar = isWide || (tabletSplitMode && isMedium)
    val palette = LocalSyntaxPalette.current

    Box(modifier = Modifier.fillMaxSize()) {
        if (usePermanentSidebar) {
            Row(modifier = Modifier.fillMaxSize()) {
                DrawerSection(
                    viewModel = viewModel,
                    usePermanentSidebar = true,
                    onCloseDrawer = onCloseDrawer,
                    onOpenFolderClick = onOpenFolderClick,
                    onImportFileClick = onImportFileClick,
                    onImportZipClick = onImportZipClick,
                    onExportZipClick = onExportZipClick,
                    modifier = Modifier.width(310.dp).fillMaxHeight()
                )
                VerticalDivider(color = palette.borderSubtle, thickness = 1.dp)
                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    MainIdeWorkspace(
                        viewModel = viewModel,
                        snackbarHostState = snackbarHostState,
                        showMenuIcon = false,
                        onMenuClick = onOpenDrawer,
                        onOpenOverflowMenu = onOpenOverflowMenu,
                        onShowQuickNewFile = onShowQuickNewFile
                    )
                }
            }
        } else {
            MainIdeWorkspace(
                viewModel = viewModel,
                snackbarHostState = snackbarHostState,
                showMenuIcon = true,
                onMenuClick = onOpenDrawer,
                onOpenOverflowMenu = onOpenOverflowMenu,
                onShowQuickNewFile = onShowQuickNewFile
            )
            // Isolated overlay host: toggling sidebar never recomposes MainIdeWorkspace or Editor
            DrawerOverlayHost(
                viewModel = viewModel,
                chromeState = chromeState,
                onCloseDrawer = onCloseDrawer,
                onOpenFolderClick = onOpenFolderClick,
                onImportFileClick = onImportFileClick,
                onImportZipClick = onImportZipClick,
                onExportZipClick = onExportZipClick
            )
        }

        // Zero-Popup-Window instant overflow menu overlay (<5ms open, no WindowManager.addView stall)
        OverflowMenuOverlayHost(
            viewModel = viewModel,
            chromeState = chromeState,
            showMenuIcon = !usePermanentSidebar,
            onOpenDrawer = onOpenDrawer,
            onOpenFolderClick = onOpenFolderClick,
            onExportZipClick = onExportZipClick
        )
    }
}

@Composable
private fun DrawerOverlayHost(
    viewModel: IdeViewModel,
    chromeState: IdeChromeOverlayState,
    onCloseDrawer: () -> Unit,
    onOpenFolderClick: () -> Unit,
    onImportFileClick: () -> Unit,
    onImportZipClick: () -> Unit,
    onExportZipClick: () -> Unit
) {
    val isOpen = chromeState.isDrawerOpen
    val palette = LocalSyntaxPalette.current
    var keepWarm by remember { mutableStateOf(false) }

    // Pre-warm DrawerSection quietly after the first workspace frame settles so even the 1st tap is <8ms
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(350L)
        keepWarm = true
    }
    if (isOpen && !keepWarm) {
        keepWarm = true
    }

    if (!keepWarm && !isOpen) return

    if (isOpen) {
        BackHandler(onBack = onCloseDrawer)
        val scrimInteraction = remember { MutableInteractionSource() }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0x99000000))
                .clickable(
                    interactionSource = scrimInteraction,
                    indication = null,
                    onClick = onCloseDrawer
                )
        )
    }

    val sheetInteraction = remember { MutableInteractionSource() }
    Row(
        modifier = Modifier
            .then(
                if (isOpen) {
                    Modifier.fillMaxHeight().width(326.dp)
                } else {
                    // Keep composition warm offscreen with zero layout/draw/touch cost when closed
                    Modifier.layout { _, _ -> layout(0, 0) {} }
                }
            )
            .background(palette.surfaceChrome)
            .clickable(
                interactionSource = sheetInteraction,
                indication = null,
                onClick = {}
            )
    ) {
        DrawerSection(
            viewModel = viewModel,
            usePermanentSidebar = false,
            onCloseDrawer = onCloseDrawer,
            onOpenFolderClick = onOpenFolderClick,
            onImportFileClick = onImportFileClick,
            onImportZipClick = onImportZipClick,
            onExportZipClick = onExportZipClick,
            modifier = Modifier.weight(1f).fillMaxHeight()
        )
        VerticalDivider(color = palette.borderSubtle, thickness = 1.dp)
    }
}

@Composable
private fun OverflowMenuOverlayHost(
    viewModel: IdeViewModel,
    chromeState: IdeChromeOverlayState,
    showMenuIcon: Boolean,
    onOpenDrawer: () -> Unit,
    onOpenFolderClick: () -> Unit,
    onExportZipClick: () -> Unit
) {
    if (!chromeState.isOverflowMenuOpen) return
    val context = LocalContext.current
    val palette = LocalSyntaxPalette.current
    val dismiss = remember(chromeState) { { chromeState.isOverflowMenuOpen = false } }
    val scrimInteraction = remember { MutableInteractionSource() }
    val cardInteraction = remember { MutableInteractionSource() }
    val activeX11DisplayNumber = viewModel.uiState.value.terminal.activeX11DisplayNumber

    BackHandler(onBack = dismiss)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clickable(
                interactionSource = scrimInteraction,
                indication = null,
                onClick = dismiss
            )
    ) {
        Surface(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 48.dp, end = 8.dp)
                .widthIn(min = 230.dp, max = 272.dp)
                .clickable(
                    interactionSource = cardInteraction,
                    indication = null,
                    onClick = {}
                ),
            shape = RoundedCornerShape(10.dp),
            color = palette.surfaceElevated,
            border = BorderStroke(1.dp, palette.borderSubtle)
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 4.dp)
            ) {
                InstantMenuRow(
                    icon = Icons.Rounded.Terminal,
                    label = "Full-Screen Terminal",
                    onClick = { dismiss(); viewModel.openTerminal(initialTab = 0) }
                )
                InstantMenuRow(
                    icon = Icons.Rounded.DesktopWindows,
                    label = "X11 GUI Display (:$activeX11DisplayNumber)",
                    onClick = { dismiss(); viewModel.openX11Display() }
                )
                InstantMenuRow(
                    icon = Icons.Rounded.Terminal,
                    label = "Launch Native Terminal Window",
                    onClick = { dismiss(); RonTermuxBridge.launchNativeTermuxActivity(context) }
                )
                InstantMenuRow(
                    icon = Icons.Rounded.Extension,
                    label = "Extensions & Languages (pkg/apt)",
                    onClick = {
                        dismiss()
                        viewModel.selectDrawerTab(DrawerTab.EXTENSIONS)
                        if (showMenuIcon) onOpenDrawer()
                    }
                )
                InstantMenuRow(
                    icon = Icons.Rounded.FolderOpen,
                    label = "Open Folder from Device",
                    onClick = { dismiss(); onOpenFolderClick() }
                )
                InstantMenuRow(
                    icon = Icons.Rounded.PlayArrow,
                    label = "Live Web Preview",
                    onClick = { dismiss(); viewModel.launchPreview() }
                )
                InstantMenuRow(
                    icon = Icons.Rounded.Save,
                    label = "Save File",
                    onClick = { dismiss(); viewModel.saveActiveFile() }
                )
                InstantMenuRow(
                    icon = Icons.Rounded.FindReplace,
                    label = "Find & Replace in File",
                    onClick = { dismiss(); viewModel.toggleFindReplace(true) }
                )
                InstantMenuRow(
                    icon = Icons.Rounded.Search,
                    label = "Command Palette",
                    onClick = { dismiss(); viewModel.setCommandPaletteVisible(true) }
                )
                InstantMenuRow(
                    icon = Icons.Rounded.AutoFixHigh,
                    label = "Format / Beautify Code",
                    onClick = { dismiss(); viewModel.formatActiveFile() }
                )
                InstantMenuRow(
                    icon = Icons.Rounded.Hub,
                    label = "GitHub Studio Hub",
                    onClick = { dismiss(); viewModel.openGitHubHub() }
                )
                InstantMenuRow(
                    icon = Icons.Rounded.History,
                    label = "Local File History",
                    onClick = { dismiss(); viewModel.openLocalHistory() }
                )
                InstantMenuRow(
                    icon = null,
                    label = "Export Project as ZIP",
                    onClick = { dismiss(); onExportZipClick() }
                )
                InstantMenuRow(
                    icon = Icons.Rounded.Settings,
                    label = "Settings",
                    onClick = { dismiss(); viewModel.openSettings() }
                )
            }
        }
    }
}

@Composable
private fun InstantMenuRow(
    icon: ImageVector?,
    label: String,
    onClick: () -> Unit
) {
    val palette = LocalSyntaxPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = palette.textPrimary,
                modifier = Modifier.size(18.dp)
            )
        } else {
            Spacer(modifier = Modifier.width(18.dp))
        }
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = palette.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun MainIdeWorkspace(
    viewModel: IdeViewModel,
    snackbarHostState: SnackbarHostState,
    showMenuIcon: Boolean,
    onMenuClick: () -> Unit,
    onOpenOverflowMenu: () -> Unit,
    onShowQuickNewFile: () -> Unit
) {
    val palette = LocalSyntaxPalette.current
    Scaffold(
        containerColor = palette.gutterBg,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            ToolbarSection(
                viewModel = viewModel,
                showMenuIcon = showMenuIcon,
                onMenuClick = onMenuClick,
                onOpenOverflowMenu = onOpenOverflowMenu
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(palette.gutterBg)
        ) {
            BusyBarSection(viewModel = viewModel)
            TabsBarSection(viewModel = viewModel, onNewFileClick = onShowQuickNewFile)
            EditorSection(
                viewModel = viewModel,
                onOpenDrawer = onMenuClick,
                onNewFile = onShowQuickNewFile,
                modifier = Modifier.weight(1f)
            )
            BottomTerminalSection(
                viewModel = viewModel,
                showMenuIcon = showMenuIcon,
                onOpenDrawer = onMenuClick
            )
        }
    }
}

@Composable
private fun ToolbarSection(
    viewModel: IdeViewModel,
    showMenuIcon: Boolean,
    onMenuClick: () -> Unit,
    onOpenOverflowMenu: () -> Unit
) {
    val slice by viewModel.toolbarSliceFlow.collectAsStateWithLifecycle(initialValue = ToolbarUiSlice())
    val onSmartRun = remember(viewModel) { { viewModel.smartRunActiveFile() } }
    val onToggleBottomTerminal = remember(viewModel) { { viewModel.toggleBottomTerminal() } }
    val onOpenX11Display = remember(viewModel) { { viewModel.openX11Display() } }
    val onOpenCommandPalette = remember(viewModel) { { viewModel.setCommandPaletteVisible(true) } }
    val onToggleFindInFile = remember(viewModel) { { viewModel.toggleFindReplace() } }

    IdeTopToolbar(
        projectName = slice.projectName,
        branchName = slice.branchName,
        canUndo = slice.canUndo,
        canRedo = slice.canRedo,
        isBottomTerminalOpen = slice.isBottomTerminalOpen,
        showX11Pill = slice.showX11Pill,
        activeX11DisplayNumber = slice.activeX11DisplayNumber,
        x11WindowCount = slice.x11WindowCount,
        showMenuIcon = showMenuIcon,
        onMenuClick = onMenuClick,
        onSmartRun = onSmartRun,
        onToggleBottomTerminal = onToggleBottomTerminal,
        onOpenX11Display = onOpenX11Display,
        onUndo = viewModel::undo,
        onRedo = viewModel::redo,
        onToggleFindInFile = onToggleFindInFile,
        onOpenCommandPalette = onOpenCommandPalette,
        onOpenOverflowMenu = onOpenOverflowMenu
    )
}

@Composable
private fun BusyBarSection(viewModel: IdeViewModel) {
    val isBusy by viewModel.isBusyFlow.collectAsStateWithLifecycle(initialValue = false)
    if (isBusy) {
        FlatLoadingBar(color = LocalSyntaxPalette.current.accent)
    }
}

@Composable
private fun TabsBarSection(
    viewModel: IdeViewModel,
    onNewFileClick: () -> Unit
) {
    val slice by viewModel.tabsSliceFlow.collectAsStateWithLifecycle(initialValue = TabsBarSlice())
    OpenTabsBar(
        tabs = slice.tabs,
        activeTabPath = slice.activeTabPath,
        onSelectTab = viewModel::selectTab,
        onCloseTab = viewModel::closeTab,
        onCloseOtherTabs = viewModel::closeOtherTabs,
        onCloseTabsToRight = viewModel::closeTabsToRight,
        onCloseTabsToLeft = viewModel::closeTabsToLeft,
        onCloseSavedTabs = viewModel::closeSavedTabs,
        onCloseAllTabs = viewModel::closeAllTabs,
        onNewFileClick = onNewFileClick
    )
}

@Composable
private fun EditorSection(
    viewModel: IdeViewModel,
    onOpenDrawer: () -> Unit,
    onNewFile: () -> Unit,
    modifier: Modifier = Modifier
) {
    val slice by viewModel.editorSliceFlow.collectAsStateWithLifecycle(initialValue = EditorPaneSlice())
    val onCloseFind = remember(viewModel) { { viewModel.toggleFindReplace(false) } }
    val onToggleFind = remember(viewModel) { { viewModel.toggleFindReplace() } }
    val onZoomFontSizeChanged = remember(viewModel) {
        { newSizeSp: Int -> viewModel.updateSettings { it.copy(fontSizeSp = newSizeSp) } }
    }

    CodeEditorPane(
        activeTab = slice.activeTab,
        settings = slice.settings,
        completions = slice.completions,
        diagnostics = slice.diagnostics,
        showFindReplace = slice.showFindReplace,
        findQuery = slice.findQuery,
        replaceQuery = slice.replaceQuery,
        findCaseSensitive = slice.findCaseSensitive,
        findUseRegex = slice.findUseRegex,
        onValueChange = viewModel::onEditorValueChange,
        onApplyCompletion = viewModel::applyCompletion,
        onEmmetExpand = viewModel::triggerEmmetExpand,
        onInsertSymbol = viewModel::insertSymbol,
        onMoveCursor = viewModel::moveCursorBy,
        onToggleComment = viewModel::toggleLineComment,
        onDuplicateLine = viewModel::duplicateCurrentLine,
        onFormatCode = viewModel::formatActiveFile,
        onSave = viewModel::saveActiveFile,
        onChangeLanguage = viewModel::changeActiveLanguage,
        onJumpToLine = viewModel::moveCursorToLine,
        onZoomFontSizeChanged = onZoomFontSizeChanged,
        onToggleFindReplace = onToggleFind,
        onUpdateFindQuery = viewModel::updateFindQuery,
        onUpdateReplaceQuery = viewModel::updateReplaceQuery,
        onToggleFindCase = viewModel::toggleFindCaseSensitive,
        onToggleFindRegex = viewModel::toggleFindRegex,
        onFindPrev = viewModel::findPreviousMatch,
        onFindNext = viewModel::findNextMatch,
        onReplaceOne = viewModel::replaceCurrentMatch,
        onReplaceAll = viewModel::replaceAllInActiveFile,
        onCloseFindReplace = onCloseFind,
        onOpenDrawer = onOpenDrawer,
        onNewFile = onNewFile,
        onExtractZip = { zipRelPath ->
            val parent = zipRelPath.substringBeforeLast('/', "")
            viewModel.unzipProjectArchive(zipRelPath, parent)
        },
        modifier = modifier
    )
}

@Composable
private fun BottomTerminalSection(
    viewModel: IdeViewModel,
    showMenuIcon: Boolean,
    onOpenDrawer: () -> Unit
) {
    val isOpen by viewModel.bottomTerminalOpenFlow.collectAsStateWithLifecycle(initialValue = false)
    if (!isOpen) return

    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val palette = LocalSyntaxPalette.current
    HorizontalDivider(color = palette.borderSubtle, thickness = 1.dp)
    BottomTermuxPanel(
        terminalState = state.terminal,
        sessionManager = viewModel.termuxSessionManager,
        activeTab = state.activeTab,
        settings = state.settings,
        onResizeByDp = viewModel::resizeBottomTerminalBy,
        onSelectPaneTab = viewModel::setTerminalPaneTab,
        onSelectSession = viewModel::selectTerminalSession,
        onNewSession = viewModel::createTerminalSession,
        onCloseSession = viewModel::closeTerminalSession,
        onRestartSession = viewModel::restartActiveTerminalSession,
        onClearScreen = viewModel::clearTerminalSession,
        onRunActiveFile = { viewModel.runActiveCodeFile() },
        onRunCloudFallback = { viewModel.runActiveFileInCloudFallback(enableSettingFirst = false) },
        onOpenExtensions = {
            viewModel.selectDrawerTab(DrawerTab.EXTENSIONS)
            if (showMenuIcon) onOpenDrawer()
        },
        onStdinChange = viewModel::updateRunnerStdin,
        onCreateStarter = viewModel::createStarterCodeFile,
        onExpandFullScreen = { viewModel.openTerminal(state.terminal.activePaneTab) },
        onClosePanel = { viewModel.toggleBottomTerminal(forceOpen = false) }
    )
}

@Composable
private fun DrawerSection(
    viewModel: IdeViewModel,
    usePermanentSidebar: Boolean,
    onCloseDrawer: () -> Unit,
    onOpenFolderClick: () -> Unit,
    onImportFileClick: () -> Unit,
    onImportZipClick: () -> Unit,
    onExportZipClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val initialSnapshot = remember(viewModel) {
        val s = viewModel.uiState.value
        com.ronide.ui.components.DrawerWorkspaceSnapshot(
            drawerTab = s.drawerTab,
            activeProject = s.activeProject,
            projects = s.projects,
            fileTree = s.fileTree,
            expandedFolders = s.expandedFolders,
            activeTabPath = s.activeTabPath,
            gitState = s.gitState,
            gitHubHub = s.gitHubHub,
            activeGitHubAccount = s.gitHubHub.activeAccount,
            localRevisionCount = s.localRevisions.size,
            allSnippets = s.allSnippets,
            terminal = s.terminal,
            globalSearchQuery = s.globalSearchQuery,
            globalReplaceQuery = s.globalReplaceQuery,
            globalSearchCaseSensitive = s.globalSearchCaseSensitive,
            globalSearchRegex = s.globalSearchRegex,
            globalSearchWholeWord = s.globalSearchWholeWord,
            globalSearchIncludeGlob = s.globalSearchIncludeGlob,
            globalSearchExcludeGlob = s.globalSearchExcludeGlob,
            globalReplacePreserveCase = s.globalReplacePreserveCase,
            globalSearchResults = s.globalSearchResults,
            hasAppUpdate = s.appUpdateState is com.ronide.data.update.UpdateCheckState.UpdateAvailable,
            fileClipboard = s.fileClipboard
        )
    }
    val drawerSnapshot by viewModel.drawerSnapshotFlow.collectAsStateWithLifecycle(initialValue = initialSnapshot)

    DrawerWorkspace(
        state = drawerSnapshot,
        onSelectDrawerTab = viewModel::selectDrawerTab,
        onToggleFolder = viewModel::toggleFolderExpanded,
        onCollapseAllFolders = viewModel::collapseAllFolders,
        onRefreshFileTree = viewModel::refreshFileTree,
        onOpenFile = { path, line ->
            viewModel.openFile(path, line)
            if (!usePermanentSidebar) onCloseDrawer()
        },
        onCreateFile = {
            viewModel.createNewFile(it)
            if (!usePermanentSidebar) onCloseDrawer()
        },
        onCreateFolder = viewModel::createNewFolder,
        onRenameNode = viewModel::renameFileOrFolder,
        onDuplicateFile = viewModel::duplicateFile,
        onDeleteNode = viewModel::deleteFileOrFolder,
        onBatchDeletePaths = viewModel::batchDeletePaths,
        onCopyFilePaths = viewModel::copyFilePaths,
        onCutFilePaths = viewModel::cutFilePaths,
        onClearFileClipboard = viewModel::clearFileClipboard,
        onPasteClipboardTo = viewModel::pasteFileClipboardTo,
        onCopyFilePathsTo = viewModel::copyFilePathsTo,
        onMoveFilePathsTo = viewModel::moveFilePathsTo,
        onZipItems = viewModel::zipFileItems,
        onUnzipArchive = viewModel::unzipProjectArchive,
        onCompareFiles = { left, right ->
            if (!usePermanentSidebar) onCloseDrawer()
            viewModel.compareTwoFiles(left, right)
        },
        onLoadFileProperties = viewModel::loadFileProperties,
        onPreviewFile = {
            if (!usePermanentSidebar) onCloseDrawer()
            viewModel.launchPreview(it)
        },
        onImportFileClick = onImportFileClick,
        onImportZipClick = onImportZipClick,
        onExportZipClick = onExportZipClick,
        onSwitchProject = {
            viewModel.switchProject(it)
            if (!usePermanentSidebar) onCloseDrawer()
        },
        onCreateProject = { name, tpl ->
            viewModel.createProject(name, tpl)
            if (!usePermanentSidebar) onCloseDrawer()
        },
        onOpenFolderClick = onOpenFolderClick,
        onDeleteProject = viewModel::deleteProject,
        onCloneRepo = { url, branch, token ->
            viewModel.gitCloneRepository(url, branch, token)
            if (!usePermanentSidebar) onCloseDrawer()
        },
        onGlobalSearchUpdate = viewModel::updateGlobalSearch,
        onGlobalReplaceAll = viewModel::runGlobalReplace,
        onSelectSearchMatch = { match ->
            viewModel.openSearchMatch(match)
            if (!usePermanentSidebar) onCloseDrawer()
        },
        onGitInit = viewModel::gitInitRepo,
        onGitRefresh = viewModel::refreshGit,
        onGitToggleStage = viewModel::gitToggleStage,
        onGitStageAll = viewModel::gitStageAll,
        onGitCommit = viewModel::gitCommit,
        onGitOpenDiff = { change ->
            if (!usePermanentSidebar) onCloseDrawer()
            viewModel.openDiffViewer(change)
        },
        onGitOpenCommitDiff = { commit ->
            if (!usePermanentSidebar) onCloseDrawer()
            viewModel.openLocalCommitDiff(commit)
        },
        onGitOpenRemoteCommitDiff = { commit ->
            if (!usePermanentSidebar) onCloseDrawer()
            viewModel.openRemoteCommitDiff(commit, returnToHub = false)
        },
        onGitSelectRemoteCommitBranch = { br -> viewModel.loadRemoteCommits(br) },
        onGitLoadMoreRemoteCommits = viewModel::loadMoreRemoteCommits,
        onGitDiscardChange = viewModel::gitDiscardChange,
        onGitCreateBranch = viewModel::gitCreateBranch,
        onGitCheckoutBranch = viewModel::gitCheckoutBranch,
        onGitMergeBranch = viewModel::gitMergeBranch,
        onGitDeleteBranch = viewModel::gitDeleteBranch,
        onGitCheckoutRemoteBranch = viewModel::gitCheckoutRemoteBranch,
        onGitSetRemote = viewModel::gitSetRemote,
        onGitCreateGitHubRepo = viewModel::createGitHubRepo,
        onGitAddGitHubAccount = viewModel::addGitHubAccount,
        onGitSelectGitHubAccount = viewModel::selectGitHubAccount,
        onGitRefreshMyRepos = viewModel::loadMyGitHubRepos,
        onGitPull = { ff -> viewModel.gitPullRemote(ff) },
        onGitPush = { msg, force -> viewModel.gitPushRemote(msg, force) },
        onGitStashSave = viewModel::gitStashSave,
        onGitStashPop = viewModel::gitStashPop,
        onGitStashDrop = viewModel::gitStashDrop,
        onGitDispatchWorkflow = viewModel::dispatchWorkflow,
        onGitOpenWorkflowRunLogs = { run ->
            if (!usePermanentSidebar) onCloseDrawer()
            viewModel.openWorkflowRunLogs(run, returnToHub = false)
        },
        onGitRerunWorkflow = viewModel::rerunWorkflow,
        onGitCancelWorkflow = viewModel::cancelWorkflow,
        onGitCreateWorkflowTemplate = { tpl ->
            viewModel.createWorkflowTemplateFile(tpl)
            if (!usePermanentSidebar) onCloseDrawer()
        },
        onGitFixCli = {
            if (!usePermanentSidebar) onCloseDrawer()
            viewModel.fixGitCliInTerminal()
        },
        onInsertSnippet = { snippet ->
            viewModel.insertSnippet(snippet)
            if (!usePermanentSidebar) onCloseDrawer()
        },
        onAddSnippet = viewModel::addCustomSnippet,
        onDeleteSnippet = viewModel::deleteCustomSnippet,
        onInstallExtension = { pkg ->
            if (!usePermanentSidebar) onCloseDrawer()
            viewModel.installTermuxPackage(pkg, openPanel = true, runAfterRelativePath = null)
        },
        onUninstallExtension = { pkg ->
            if (!usePermanentSidebar) onCloseDrawer()
            viewModel.uninstallTermuxPackage(pkg)
        },
        onInstallCustomPackage = { raw ->
            if (!usePermanentSidebar) onCloseDrawer()
            viewModel.installCustomTermuxPackage(raw)
        },
        onRunPkgUpdate = {
            if (!usePermanentSidebar) onCloseDrawer()
            viewModel.runTermuxPkgUpdate()
        },
        onRefreshInstalledExtensions = viewModel::refreshInstalledTermuxPackages,
        onCreateStarterFromExtension = { spec ->
            viewModel.createStarterCodeFile(spec)
            if (!usePermanentSidebar) onCloseDrawer()
        },
        onOpenGitHubHub = {
            if (!usePermanentSidebar) onCloseDrawer()
            viewModel.openGitHubHub()
        },
        onOpenGitHubReleases = {
            if (!usePermanentSidebar) onCloseDrawer()
            viewModel.openGitHubReleases()
        },
        onOpenLocalHistory = {
            if (!usePermanentSidebar) onCloseDrawer()
            viewModel.openLocalHistory()
        },
        onOpenTerminal = {
            if (!usePermanentSidebar) onCloseDrawer()
            viewModel.openTerminal(initialTab = 0)
        },
        onOpenCredits = {
            if (!usePermanentSidebar) onCloseDrawer()
            viewModel.openCredits()
        },
        onOpenSettings = {
            if (!usePermanentSidebar) onCloseDrawer()
            viewModel.openSettings()
        },
        modifier = modifier
    )
}

@Composable
private fun ActiveOverlayScreen(
    overlay: WorkspaceOverlay,
    viewModel: IdeViewModel,
    onOpenExtensionsDrawer: () -> Unit,
    onPickDefaultProjectsDir: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    when (overlay) {
        WorkspaceOverlay.None -> Unit

        is WorkspaceOverlay.Preview -> {
            val projectId = state.activeProject?.id
            if (projectId != null) {
                LivePreviewScreen(
                    projectDir = viewModel.fileRepository.getProjectDir(projectId),
                    entryRelativePath = overlay.entryRelativePath,
                    consoleLogs = state.consoleLogs,
                    defaultViewport = state.settings.defaultPreviewViewport,
                    erudaEnabledByDefault = state.settings.previewErudaByDefault,
                    previewServerPort = state.settings.previewServerPort,
                    onAppendLog = viewModel::appendConsoleLog,
                    onClearLogs = viewModel::clearConsoleLogs,
                    onBack = viewModel::closeOverlay
                )
            }
        }

        is WorkspaceOverlay.Terminal -> {
            FullScreenTermuxScreen(
                terminalState = state.terminal,
                sessionManager = viewModel.termuxSessionManager,
                activeTab = state.activeTab,
                projectName = state.activeProject?.name ?: "RonIDE",
                settings = state.settings,
                onSelectPaneTab = viewModel::setTerminalPaneTab,
                onSelectSession = viewModel::selectTerminalSession,
                onNewSession = viewModel::createTerminalSession,
                onCloseSession = viewModel::closeTerminalSession,
                onRestartSession = viewModel::restartActiveTerminalSession,
                onClearScreen = viewModel::clearTerminalSession,
                onRunActiveFile = { viewModel.runActiveCodeFile() },
                onRunCloudFallback = { viewModel.runActiveFileInCloudFallback(enableSettingFirst = false) },
                onOpenExtensions = onOpenExtensionsDrawer,
                onStdinChange = viewModel::updateRunnerStdin,
                onCreateStarter = viewModel::createStarterCodeFile,
                onSwitchToBottomSplit = viewModel::switchTerminalToBottomSplit,
                onBack = viewModel::closeOverlay
            )
        }

        is WorkspaceOverlay.DiffViewer -> {
            DiffViewerScreen(
                change = overlay.change,
                settings = state.settings,
                onBack = viewModel::closeOverlay,
                onToggleStage = { viewModel.gitToggleStage(overlay.change.relativePath) },
                onDiscard = { viewModel.gitDiscardChange(overlay.change) }
            )
        }

        is WorkspaceOverlay.FileCompare -> {
            FileCompareScreen(
                leftPath = overlay.leftPath,
                leftContent = overlay.leftContent,
                rightPath = overlay.rightPath,
                rightContent = overlay.rightContent,
                settings = state.settings,
                onOpenFile = { path -> viewModel.openFile(path) },
                onBack = viewModel::closeOverlay
            )
        }

        is WorkspaceOverlay.CommitDiff -> {
            CommitDiffViewerScreen(
                commit = overlay.commit,
                diffs = overlay.diffs,
                settings = state.settings,
                onBack = viewModel::closeOverlay,
                onRevert = { viewModel.gitRevertCommit(overlay.commit) },
                onResetSoft = { viewModel.gitResetToCommit(overlay.commit.hash, hard = false) },
                onResetHard = { viewModel.gitResetToCommit(overlay.commit.hash, hard = true) }
            )
        }

        is WorkspaceOverlay.PatchDiff -> {
            PatchDiffViewerScreen(
                title = overlay.title,
                subtitle = overlay.subtitle,
                files = overlay.files,
                settings = state.settings,
                onBack = {
                    if (overlay.returnToHub) viewModel.openGitHubHub() else viewModel.closeOverlay()
                }
            )
        }

        is WorkspaceOverlay.WorkflowRunLogs -> {
            val parsed = GitHubApiClient.parseOwnerRepo(state.gitState.remoteUrl)
            val repoLabel = parsed?.let { "${it.first}/${it.second}" } ?: state.activeProject?.name ?: "Repository"
            WorkflowRunLogsScreen(
                run = overlay.run,
                repoFullName = repoLabel,
                jobs = state.gitHubHub.activeRunJobs,
                jobLogs = state.gitHubHub.activeJobLogs,
                loadingJobLogIds = state.gitHubHub.loadingJobLogIds,
                isLoadingJobs = state.gitHubHub.isLoadingRunJobs,
                errorMessage = state.gitHubHub.runLogsError,
                settings = state.settings,
                onBack = {
                    if (overlay.returnToHub) viewModel.openGitHubHub() else viewModel.closeOverlay()
                },
                onRefreshJobs = { viewModel.refreshWorkflowRunJobs(overlay.run.id) },
                onLoadJobLogs = viewModel::loadWorkflowJobLogs,
                onRerun = { viewModel.rerunWorkflow(overlay.run.id) },
                onCancel = { viewModel.cancelWorkflow(overlay.run.id) }
            )
        }

        is WorkspaceOverlay.RevisionDiff -> {
            RevisionDiffViewerScreen(
                revision = overlay.revision,
                currentContent = overlay.currentContent,
                settings = state.settings,
                onRestore = { viewModel.restoreLocalRevision(overlay.revision) },
                onBack = viewModel::openLocalHistory
            )
        }

        is WorkspaceOverlay.LocalHistory -> {
            LocalHistoryScreen(
                revisions = state.localRevisions,
                activeFilePath = state.activeTabPath,
                onBack = viewModel::closeOverlay,
                onCreateManualSnapshot = viewModel::createManualSnapshot,
                onInspectDiff = viewModel::inspectLocalRevisionDiff,
                onRestoreRevision = viewModel::restoreLocalRevision,
                onDeleteRevision = viewModel::deleteLocalRevision,
                onClearHistory = viewModel::clearLocalHistory
            )
        }

        is WorkspaceOverlay.GitHubHub -> {
            GitHubHubScreen(
                hubState = state.gitHubHub,
                gitState = state.gitState,
                activeProjectName = state.activeProject?.name ?: "ronide-project",
                activeFileName = state.activeTab?.name,
                onBack = viewModel::closeOverlay,
                onRefreshAll = viewModel::refreshGitHubHubAll,
                onAddAccount = viewModel::addGitHubAccount,
                onSelectAccount = viewModel::selectGitHubAccount,
                onRemoveAccount = viewModel::removeGitHubAccount,
                onCreateRepo = viewModel::createGitHubRepo,
                onCloneRepo = { url, branch -> viewModel.gitCloneRepository(url, branch) },
                onLinkRemote = { url ->
                    viewModel.gitSetRemote(url)
                    viewModel.refreshGitHubHubAll()
                },
                onForkCurrentRemote = viewModel::forkCurrentRemoteRepo,
                onLoadPrs = viewModel::loadPullRequests,
                onCreatePr = viewModel::createPullRequest,
                onOpenPrDiff = viewModel::openPullRequestDiff,
                onMergePr = viewModel::mergePullRequest,
                onTogglePrState = viewModel::togglePullRequestState,
                onLoadRemoteCommits = viewModel::loadRemoteCommits,
                onOpenRemoteCommitDiff = { commit -> viewModel.openRemoteCommitDiff(commit, returnToHub = true) },
                onDispatchWorkflow = viewModel::dispatchWorkflow,
                onOpenWorkflowRunLogs = { run -> viewModel.openWorkflowRunLogs(run, returnToHub = true) },
                onRerunWorkflow = viewModel::rerunWorkflow,
                onCancelWorkflow = viewModel::cancelWorkflow,
                onCreateWorkflowTemplate = viewModel::createWorkflowTemplateFile,
                onLoadIssues = viewModel::loadIssues,
                onCreateIssue = viewModel::createIssue,
                onToggleIssueState = viewModel::toggleIssueState,
                onCommentIssue = viewModel::commentOnIssue,
                onCreateRelease = viewModel::createRelease,
                onUpdateRelease = viewModel::updateRelease,
                onPublishDraftRelease = viewModel::publishDraftRelease,
                onDeleteRelease = viewModel::deleteRelease,
                onGenerateReleaseNotes = viewModel::generateReleaseNotes,
                onUploadReleaseAsset = viewModel::uploadReleaseAsset,
                onDeleteReleaseAsset = viewModel::deleteReleaseAsset,
                onPublishActiveFileAsGist = viewModel::publishActiveFileAsGist
            )
        }

        is WorkspaceOverlay.Settings -> {
            SettingsScreen(
                settings = state.settings,
                activeProjectsRootPath = viewModel.fileRepository.getActiveProjectsRootPath(),
                defaultHomeProjectsPath = viewModel.fileRepository.getDefaultHomeProjectsPath(),
                gitHubAccountCount = state.gitHubHub.accounts.size,
                activeGitHubUsername = state.gitHubHub.activeAccount?.username,
                hasAppUpdate = state.appUpdateState is com.ronide.data.update.UpdateCheckState.UpdateAvailable,
                onOpenGitHubHub = viewModel::openGitHubHub,
                onOpenCredits = viewModel::openCredits,
                onPickDefaultProjectsDir = onPickDefaultProjectsDir,
                onSetDefaultProjectsDir = viewModel::setDefaultProjectsDir,
                onUpdateSettings = viewModel::updateSettings,
                onResetToDefaults = viewModel::resetSettingsToDefaults,
                onBack = viewModel::closeOverlay
            )
        }

        is WorkspaceOverlay.Credits -> {
            CreditsScreen(
                updateState = state.appUpdateState,
                onCheckForUpdates = viewModel::checkForAppUpdates,
                onBack = viewModel::closeOverlay
            )
        }

        is WorkspaceOverlay.X11Display -> {
            TermuxX11DisplayScreen(
                vncState = state.terminal.vncState,
                activeDisplayNumber = overlay.displayNumber,
                onSelectDisplay = viewModel::selectX11Display,
                onCreateNewDisplay = viewModel::createNewX11Display,
                onCloseDisplay = viewModel::closeX11Display,
                onResizeDisplay = viewModel::resizeX11Display,
                onInstallTigerVnc = {
                    viewModel.installTigerVnc()
                    viewModel.openTerminal(initialTab = 0)
                },
                onReconnectDisplay = viewModel::reconnectX11Display,
                onLaunchGuiCommand = viewModel::runCommandOnX11Display,
                onOpenTerminal = { viewModel.openTerminal(initialTab = 0) },
                onOpenExtensions = onOpenExtensionsDrawer,
                onBack = viewModel::closeOverlay
            )
        }
    }
}

@Composable
private fun GlobalDialogsHost(
    viewModel: IdeViewModel,
    showQuickNewFileDialog: Boolean,
    onShowQuickNewFile: () -> Unit,
    onDismissQuickNewFile: () -> Unit,
    onOpenExtensionsDrawer: () -> Unit
) {
    val showCommandPalette by viewModel.showCommandPaletteFlow.collectAsStateWithLifecycle(initialValue = false)
    val missingRuntimePrompt by viewModel.missingRuntimePromptFlow.collectAsStateWithLifecycle(initialValue = null)
    val cloneProgress by viewModel.cloneProgressFlow.collectAsStateWithLifecycle(initialValue = null)

    if (showCommandPalette) {
        val fileTree = remember(showCommandPalette) { viewModel.uiState.value.fileTree }
        CommandPaletteDialog(
            fileTree = fileTree,
            onDismiss = { viewModel.setCommandPaletteVisible(false) },
            onOpenFile = { viewModel.openFile(it) },
            onRunPreview = { viewModel.launchPreview() },
            onSmartRun = { viewModel.smartRunActiveFile() },
            onToggleBottomTerminal = { viewModel.toggleBottomTerminal() },
            onOpenFullTerminal = { viewModel.openTerminal(initialTab = 0) },
            onOpenExtensions = onOpenExtensionsDrawer,
            onFormatCode = viewModel::formatActiveFile,
            onSaveFile = viewModel::saveActiveFile,
            onToggleFind = { viewModel.toggleFindReplace(true) },
            onToggleWordWrap = { viewModel.updateSettings { it.copy(wordWrap = !it.wordWrap) } },
            onExpandEmmet = viewModel::triggerEmmetExpand,
            onOpenGitHubHub = viewModel::openGitHubHub,
            onOpenLocalHistory = viewModel::openLocalHistory,
            onSaveSnapshot = { viewModel.createManualSnapshot() },
            onGitFastForwardPull = { viewModel.gitPullRemote(fastForwardOnly = true) },
            onGitStashChanges = { viewModel.gitStashSave() },
            onOpenSettings = viewModel::openSettings,
            onSelectTheme = { theme -> viewModel.updateSettings { it.copy(theme = theme) } },
            onNewFile = onShowQuickNewFile
        )
    }

    if (showQuickNewFileDialog) {
        SimplePathDialog(
            title = "New File",
            placeholder = "e.g. app.js, styles/main.css",
            confirmLabel = "Create",
            onDismiss = onDismissQuickNewFile,
            onConfirm = {
                viewModel.createNewFile(it)
                onDismissQuickNewFile()
            }
        )
    }

    missingRuntimePrompt?.let { prompt ->
        val cloudFallback = viewModel.uiState.value.settings.enableCloudFallbackRunner
        MissingRuntimeInstallDialog(
            prompt = prompt,
            cloudFallbackEnabled = cloudFallback,
            onInstallAndRun = {
                viewModel.installTermuxPackage(
                    pkg = prompt.pkg,
                    openPanel = true,
                    runAfterRelativePath = prompt.relativePath
                )
            },
            onInstallOnly = {
                viewModel.installTermuxPackage(
                    pkg = prompt.pkg,
                    openPanel = true,
                    runAfterRelativePath = null
                )
            },
            onOpenExtensions = {
                viewModel.dismissMissingRuntimePrompt()
                onOpenExtensionsDrawer()
            },
            onRunCloudFallback = { enableFirst ->
                viewModel.runActiveFileInCloudFallback(enableSettingFirst = enableFirst)
            },
            onDismiss = viewModel::dismissMissingRuntimePrompt
        )
    }

    cloneProgress?.let { progress ->
        if (!progress.isHidden) {
            CloneProgressDialog(
                state = progress,
                onHideToBackground = viewModel::hideCloneProgress,
                onCancel = viewModel::cancelClone,
                onDismiss = viewModel::dismissCloneProgress,
                onRetry = viewModel::retryFailedClone
            )
        } else if (progress.isActive) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 14.dp, vertical = 56.dp),
                contentAlignment = Alignment.BottomCenter
            ) {
                HiddenCloneBanner(
                    state = progress,
                    onExpand = viewModel::showCloneProgress,
                    onCancel = viewModel::cancelClone
                )
            }
        }
    }
}

@Composable
private fun IdeTopToolbar(
    projectName: String,
    branchName: String?,
    canUndo: Boolean,
    canRedo: Boolean,
    isBottomTerminalOpen: Boolean,
    showX11Pill: Boolean,
    activeX11DisplayNumber: Int,
    x11WindowCount: Int,
    showMenuIcon: Boolean,
    onMenuClick: () -> Unit,
    onSmartRun: () -> Unit,
    onToggleBottomTerminal: () -> Unit,
    onOpenX11Display: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onToggleFindInFile: () -> Unit,
    onOpenCommandPalette: () -> Unit,
    onOpenOverflowMenu: () -> Unit
) {
    val palette = LocalSyntaxPalette.current

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.surfaceChrome)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (showMenuIcon) {
                IconButton(
                    onClick = onMenuClick,
                    modifier = Modifier.testTag("drawer_menu_btn")
                ) {
                    Icon(Icons.Rounded.Menu, contentDescription = "Open Workspace Drawer", tint = palette.textPrimary)
                }
            } else {
                Spacer(Modifier.width(10.dp))
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .clickable(onClick = onOpenCommandPalette)
                    .padding(horizontal = 4.dp)
            ) {
                Text(
                    text = projectName,
                    style = MaterialTheme.typography.titleSmall,
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (branchName != null) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        Icon(Icons.Rounded.AccountTree, contentDescription = null, tint = palette.accent, modifier = Modifier.size(11.dp))
                        Text(
                            text = branchName,
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.accent,
                            maxLines = 1
                        )
                    }
                }
            }

            IconButton(
                onClick = onUndo,
                enabled = canUndo,
                modifier = Modifier.size(38.dp).testTag("toolbar_undo_btn")
            ) {
                Icon(
                    Icons.AutoMirrored.Rounded.Undo,
                    contentDescription = "Undo",
                    tint = if (canUndo) palette.textPrimary else palette.gutterText.copy(alpha = 0.4f),
                    modifier = Modifier.size(19.dp)
                )
            }
            IconButton(
                onClick = onRedo,
                enabled = canRedo,
                modifier = Modifier.size(38.dp).testTag("toolbar_redo_btn")
            ) {
                Icon(
                    Icons.AutoMirrored.Rounded.Redo,
                    contentDescription = "Redo",
                    tint = if (canRedo) palette.textPrimary else palette.gutterText.copy(alpha = 0.4f),
                    modifier = Modifier.size(19.dp)
                )
            }
            IconButton(
                onClick = onToggleBottomTerminal,
                modifier = Modifier.size(38.dp).testTag("toolbar_terminal_btn")
            ) {
                Icon(
                    Icons.Rounded.Terminal,
                    contentDescription = "Toggle Bottom Terminal",
                    tint = if (isBottomTerminalOpen) palette.accent else palette.textPrimary,
                    modifier = Modifier.size(20.dp)
                )
            }
            IconButton(
                onClick = onToggleFindInFile,
                modifier = Modifier.size(38.dp).testTag("toolbar_find_in_file_btn")
            ) {
                Icon(Icons.Rounded.Search, contentDescription = "Find in Active File", tint = palette.textPrimary, modifier = Modifier.size(19.dp))
            }

            if (showX11Pill) {
                Row(
                    modifier = Modifier
                        .padding(horizontal = 2.dp)
                        .background(palette.accent.copy(alpha = 0.2f), RoundedCornerShape(9.dp))
                        .clickable(onClick = onOpenX11Display)
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                        .testTag("toolbar_x11_display_pill"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DesktopWindows,
                        contentDescription = "Open X11 GUI Display",
                        tint = palette.accent,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = if (x11WindowCount > 0) "X11 :$activeX11DisplayNumber ($x11WindowCount)" else "X11 :$activeX11DisplayNumber",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.accent,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Row(
                modifier = Modifier
                    .padding(horizontal = 2.dp)
                    .background(palette.runGreen, RoundedCornerShape(10.dp))
                    .clickable(onClick = onSmartRun)
                    .padding(horizontal = 10.dp, vertical = 7.dp)
                    .testTag("toolbar_run_preview_btn"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = "Run Active File",
                    tint = Color(0xFF042F1E),
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "Run",
                    style = MaterialTheme.typography.labelLarge,
                    color = Color(0xFF042F1E),
                    fontWeight = FontWeight.Bold
                )
            }

            IconButton(
                onClick = onOpenOverflowMenu,
                modifier = Modifier.size(38.dp).testTag("toolbar_more_btn")
            ) {
                Icon(Icons.Rounded.MoreVert, contentDescription = "More actions", tint = palette.textPrimary)
            }
        }
        HorizontalDivider(color = palette.borderSubtle, thickness = 1.dp)
    }
}
