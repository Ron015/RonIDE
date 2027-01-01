package com.ronide.ui.viewmodel

import android.content.Context
import com.ronide.data.model.CodeLanguage
import com.ronide.data.model.WorkspaceOverlay
import com.ronide.data.repository.ProjectFileRepository
import com.ronide.data.terminal.GuiCodeDetector
import com.ronide.data.terminal.MultiLanguageRunner
import com.ronide.data.terminal.RonTerminalForegroundService
import com.ronide.data.terminal.RonVncServerController
import com.ronide.data.terminal.RonX11DisplayCoordinator
import com.ronide.data.terminal.RunnerRuntimeSpec
import com.ronide.data.terminal.TermuxAptSpeedOptimizer
import com.ronide.data.terminal.TermuxExtensionPkg
import com.ronide.data.terminal.TermuxRepoCatalogService
import com.ronide.data.terminal.TermuxRuntimeRegistry
import com.ronide.data.terminal.TermuxSessionManager
import com.ronide.util.DevicePerformanceProfile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Coordinates RonIDE's unmodified upstream Termux multi-session manager ([TermuxSessionManager]),
 * Termux `pkg`/`apt` package detection & installation ([TermuxRuntimeRegistry]),
 * and secondary optional cloud runner ([MultiLanguageRunner]).
 */
class TerminalController(
    private val appContext: Context,
    private val fileRepo: ProjectFileRepository,
    private val uiState: MutableStateFlow<IdeUiState>,
    private val scope: CoroutineScope,
    private val onRefreshWorkspace: suspend () -> Unit,
    private val onOpenFile: (String) -> Unit,
    private val onToast: (String) -> Unit
) {
    val sessionManager = TermuxSessionManager(
        appContext = appContext,
        onSessionOutputSettled = {
            scope.launch {
                refreshInstalledRuntimes()
                onRefreshWorkspace()
            }
        },
        onToast = onToast
    )

    private val codeRunner = MultiLanguageRunner()

    private data class SessionStateSlice(
        val sessions: List<com.ronide.data.model.TermuxSessionMeta>,
        val activeSessionId: String?,
        val ctrlSticky: Boolean,
        val altSticky: Boolean,
        val fontSizeSp: Int
    )

    init {
        RonX11DisplayCoordinator.init(appContext)
        RonX11DisplayCoordinator.setGuiCommandRunner { displayNumber, command ->
            val projectId = uiState.value.activeProject?.id ?: return@setGuiCommandRunner
            runCommandOnX11Display(displayNumber, command, projectId)
        }
        RonX11DisplayCoordinator.setInstallTigerVncRunner {
            val projectId = uiState.value.activeProject?.id ?: return@setInstallTigerVncRunner
            installTigerVncInTermux(projectId)
        }
        RonTerminalForegroundService.setOnExitAllSessionsListener {
            scope.launch(Dispatchers.Main.immediate) {
                sessionManager.destroyAll()
                uiState.update { s ->
                    s.copy(
                        overlay = if (s.overlay is WorkspaceOverlay.Terminal) WorkspaceOverlay.None else s.overlay,
                        terminal = s.terminal.copy(isBottomPanelOpen = false)
                    )
                }
                onToast("Terminal sessions exited")
            }
        }
        scope.launch {
            launch {
                combine(
                    sessionManager.sessionList,
                    sessionManager.activeSessionId,
                    sessionManager.ctrlSticky,
                    sessionManager.altSticky,
                    sessionManager.terminalFontSizeSp
                ) { sessions, activeId, ctrlSticky, altSticky, fontSizeSp ->
                    SessionStateSlice(sessions, activeId, ctrlSticky, altSticky, fontSizeSp)
                }
                    .distinctUntilChanged()
                    .flowOn(Dispatchers.Default)
                    .collect { slice ->
                        val cur = uiState.value.terminal
                        if (cur.sessions == slice.sessions &&
                            cur.activeSessionId == slice.activeSessionId &&
                            cur.ctrlSticky == slice.ctrlSticky &&
                            cur.altSticky == slice.altSticky &&
                            cur.fontSizeSp == slice.fontSizeSp
                        ) {
                            return@collect
                        }
                        uiState.update { s ->
                            s.copy(
                                terminal = s.terminal.copy(
                                    sessions = slice.sessions,
                                    activeSessionId = slice.activeSessionId,
                                    ctrlSticky = slice.ctrlSticky,
                                    altSticky = slice.altSticky,
                                    fontSizeSp = slice.fontSizeSp
                                )
                            )
                        }
                    }
            }
            launch {
                RonVncServerController.state.collect { vnc ->
                    val hasGui = vnc.hasAnyGuiContent || vnc.hasAnyRunningDisplay
                    uiState.update { s ->
                        val updatedOverlay = when (val cur = s.overlay) {
                            is WorkspaceOverlay.X11Display ->
                                if (vnc.displays.any { it.displayNumber == cur.displayNumber }) cur
                                else WorkspaceOverlay.X11Display(vnc.activeDisplayNumber)
                            else -> cur
                        }
                        s.copy(
                            overlay = updatedOverlay,
                            terminal = s.terminal.copy(
                                vncState = vnc,
                                activeX11DisplayNumber = vnc.activeDisplayNumber,
                                hasActiveX11Gui = hasGui
                            )
                        )
                    }
                }
            }
            launch(Dispatchers.IO) {
                if (RonVncServerController.refreshInstallStatus()) {
                    RonVncServerController.ensureXvncStarted(
                        displayNumber = RonVncServerController.DEFAULT_DISPLAY_NUMBER,
                        width = DevicePerformanceProfile.x11DefaultWidth,
                        height = DevicePerformanceProfile.x11DefaultHeight
                    )
                }
            }
            launch(Dispatchers.IO) {
                // Defer shell/catalog background startup until first-time setup completes
                if (com.ronide.data.terminal.IdeFirstTimeSetupRunner.needsInitialSetup(appContext)) {
                    return@launch
                }
                // Keep startup frames completely uncontended before background shell/package setup
                delay(700)
                initializePostSetupServices()
            }
        }
    }

    @Volatile
    private var hasLoadedCatalogIntoState = false

    fun onFirstTimeSetupFinished() {
        scope.launch(Dispatchers.IO) {
            initializePostSetupServices()
        }
    }

    private suspend fun initializePostSetupServices() {
        sessionManager.prewarmShellProbe()
        if (RonVncServerController.refreshInstallStatus()) {
            RonVncServerController.ensureXvncStarted(
                displayNumber = RonVncServerController.DEFAULT_DISPLAY_NUMBER,
                width = DevicePerformanceProfile.x11DefaultWidth,
                height = DevicePerformanceProfile.x11DefaultHeight
            )
        }

        // 1. Instantly hydrate Packages UI from previously saved internal storage (0 network)
        val savedCatalog = TermuxRepoCatalogService.loadSavedInternalCatalog(appContext)
        if (savedCatalog != null) {
            applyCatalogResult(savedCatalog)
        } else {
            refreshInstalledRuntimes()
        }

        // 2. Auto-benchmark fastest APT mirror in background (once per launch when Auto is selected)
        scope.launch(Dispatchers.IO) {
            TermuxAptSpeedOptimizer.autoBenchmarkIfNeeded(appContext)
        }

        // 3. Search/sync package repositories ONCE per app start in background & save internally
        syncOnceOnAppStartInternal()
    }

    private suspend fun syncOnceOnAppStartInternal() {
        val synced = TermuxRepoCatalogService.syncOnceOnAppStart(appContext)
        applyCatalogResult(synced)
    }

    private suspend fun applyCatalogResult(result: com.ronide.data.terminal.TermuxRepoSyncResult) {
        val entries = result.installedDpkgEntries.ifEmpty {
            TermuxRepoCatalogService.readInstalledDpkgEntries()
        }
        val mergedPackages = TermuxRepoCatalogService.mergeInstalledDpkgEntries(result.packages, entries)
        val installedDpkgNames = if (entries.isNotEmpty()) {
            entries.mapTo(HashSet()) { it.name }
        } else {
            result.installedDpkgNames
        }
        val detected = TermuxRuntimeRegistry.detectInstalledIds(
            appFilesDir = appContext.filesDir,
            packages = mergedPackages,
            installedDpkgNames = installedDpkgNames
        )
        hasLoadedCatalogIntoState = true
        uiState.update { s ->
            s.copy(
                terminal = s.terminal.copy(
                    repoPackages = mergedPackages,
                    isLoadingRepoCatalog = false,
                    repoSourceLabel = result.sourceLabel,
                    repoErrorMessage = result.errorMessage,
                    installedPackageIds = detected,
                    installingPackageIds = s.terminal.installingPackageIds - detected
                )
            )
        }
    }

    /**
     * Never re-searches or re-downloads when opening the Packages panel;
     * uses the internally saved data synced once on app start.
     */
    fun ensureRepoCatalogLoaded() {
        if (hasLoadedCatalogIntoState || uiState.value.terminal.isLoadingRepoCatalog) return
        scope.launch(Dispatchers.IO) {
            val saved = TermuxRepoCatalogService.loadSavedInternalCatalog(appContext)
            if (saved != null) {
                applyCatalogResult(saved)
            }
        }
    }

    fun syncTermuxRepoCatalog(forceRefresh: Boolean = false) {
        if (uiState.value.terminal.isLoadingRepoCatalog) return
        scope.launch {
            uiState.update { s ->
                s.copy(
                    terminal = s.terminal.copy(
                        isLoadingRepoCatalog = true,
                        repoErrorMessage = null
                    )
                )
            }
            val result = TermuxRepoCatalogService.loadCatalog(appContext, forceRefresh = forceRefresh)
            withContext(Dispatchers.IO) {
                applyCatalogResult(result)
            }
            if (forceRefresh) {
                if (result.fromNetwork) {
                    onToast("Synced ${result.totalRepoCount} Linux packages (${result.arch})")
                } else if (result.errorMessage != null) {
                    onToast("Offline: using ${result.sourceLabel}")
                }
            }
        }
    }

    fun refreshInstalledRuntimes() {
        scope.launch(Dispatchers.IO) {
            val currentPackages = uiState.value.terminal.repoPackages
            val dpkgEntries = TermuxRepoCatalogService.readInstalledDpkgEntries()
            val dpkgInstalled = dpkgEntries.mapTo(HashSet()) { it.name }
            val mergedPackages = TermuxRepoCatalogService.mergeInstalledDpkgEntries(currentPackages, dpkgEntries)
            val detected = TermuxRuntimeRegistry.detectInstalledIds(
                appFilesDir = appContext.filesDir,
                packages = mergedPackages,
                installedDpkgNames = dpkgInstalled
            )
            val cur = uiState.value.terminal
            val nextInstalling = cur.installingPackageIds - detected
            val packagesChanged = mergedPackages.size != cur.repoPackages.size
            if (!packagesChanged && cur.installedPackageIds == detected && cur.installingPackageIds == nextInstalling) {
                return@launch
            }
            uiState.update { s ->
                s.copy(
                    terminal = s.terminal.copy(
                        repoPackages = if (packagesChanged) mergedPackages else s.terminal.repoPackages,
                        installedPackageIds = detected,
                        installingPackageIds = s.terminal.installingPackageIds - detected
                    )
                )
            }
        }
    }

    fun ensureDefaultSession(projectId: String) {
        sessionManager.ensureDefaultSession(fileRepo.getProjectDir(projectId))
    }

    fun createSession(projectId: String) {
        sessionManager.createSession(fileRepo.getProjectDir(projectId))
    }

    fun selectSession(sessionId: String) {
        sessionManager.selectSession(sessionId)
    }

    fun restartActiveSession(projectId: String) {
        sessionManager.restartActiveSession(fileRepo.getProjectDir(projectId))
    }

    fun closeSession(sessionId: String, activeProjectId: String?) {
        val dir = activeProjectId?.let { fileRepo.getProjectDir(it) }
        sessionManager.closeSession(sessionId, dir)
    }

    fun runFirstOpenAptUpgradeIfNeeded(projectId: String) {
        sessionManager.runFirstOpenAptUpgradeIfNeeded(fileRepo.getProjectDir(projectId))
    }

    fun toggleBottomPanel(projectId: String, forceOpen: Boolean? = null, paneTab: Int? = null) {
        val currentOpen = uiState.value.terminal.isBottomPanelOpen
        val nextOpen = forceOpen ?: !currentOpen
        if (nextOpen) {
            ensureDefaultSession(projectId)
            runFirstOpenAptUpgradeIfNeeded(projectId)
        }
        uiState.update { s ->
            s.copy(
                terminal = s.terminal.copy(
                    isBottomPanelOpen = nextOpen,
                    activePaneTab = paneTab ?: s.terminal.activePaneTab
                )
            )
        }
    }

    fun setBottomPanelHeight(heightDp: Float) {
        uiState.update { s ->
            s.copy(terminal = s.terminal.copy(bottomPanelHeightDp = heightDp.coerceIn(170f, 520f)))
        }
    }

    fun setActivePaneTab(tab: Int) {
        uiState.update { s -> s.copy(terminal = s.terminal.copy(activePaneTab = tab.coerceIn(0, 1))) }
    }

    fun updateRunnerStdin(stdin: String) {
        uiState.update { s -> s.copy(terminal = s.terminal.copy(runnerStdin = stdin)) }
    }

    fun dismissMissingRuntimePrompt() {
        uiState.update { s -> s.copy(terminal = s.terminal.copy(missingRuntimePrompt = null)) }
    }

    /**
     * Primary Termux-first execution flow:
     * Checks if the language runtime is installed in Termux; if installed, executes directly inside
     * the live Termux PTY session. If not installed, prompts the user to install it via pkg/apt.
     */
    fun runFileInTermuxOrPrompt(
        language: CodeLanguage,
        fileName: String,
        relativePath: String,
        projectId: String
    ) {
        scope.launch {
            val pkg = TermuxRuntimeRegistry.packageForLanguage(language)
            if (pkg == null) {
                onToast("${language.displayName} is not directly runnable in Terminal")
                return@launch
            }

            val isInstalled = withContext(Dispatchers.IO) {
                val dpkgInstalled = TermuxRepoCatalogService.readInstalledDpkgPackages()
                TermuxRuntimeRegistry.isPackageInstalled(pkg, appContext.filesDir, dpkgInstalled)
            }

            if (isInstalled) {
                executeFileInTermuxSession(pkg, relativePath, projectId)
            } else {
                uiState.update { s ->
                    s.copy(
                        terminal = s.terminal.copy(
                            missingRuntimePrompt = MissingRuntimePrompt(
                                pkg = pkg,
                                fileName = fileName,
                                relativePath = relativePath,
                                language = language
                            )
                        )
                    )
                }
            }
        }
    }

    fun executeFileInTermuxSession(
        pkg: TermuxExtensionPkg,
        relativePath: String,
        projectId: String
    ) {
        val projectDir = fileRepo.getProjectDir(projectId)
        val targetFile = fileRepo.resolveProjectFile(projectId, relativePath) ?: File(projectDir, relativePath)
        val runCmd = TermuxRuntimeRegistry.buildRunCommand(pkg, targetFile) ?: return

        ensureDefaultSession(projectId)
        val isFullScreen = uiState.value.overlay is com.ronide.data.model.WorkspaceOverlay.Terminal
        if (!isFullScreen) {
            toggleBottomPanel(projectId, forceOpen = true, paneTab = 0)
        } else {
            setActivePaneTab(0)
        }
        scope.launch {
            val usesGui = withContext(Dispatchers.IO) {
                GuiCodeDetector.usesGuiToolkit(targetFile, pkg.language)
            }
            if (!usesGui) {
                // Non-GUI scripts run directly with a clean, simple command (DISPLAY=:1 is already in session env).
                sessionManager.runCommandInActiveSession(runCmd, projectDir)
                return@launch
            }

            val displayNum = RonVncServerController.state.value.activeDisplayNumber
                .takeIf { it > 0 } ?: RonVncServerController.DEFAULT_DISPLAY_NUMBER
            val displayEnv = RonVncServerController.displayEnvFor(displayNum)
            val width = DevicePerformanceProfile.x11DefaultWidth
            val height = DevicePerformanceProfile.x11DefaultHeight

            val tigerVncInstalled = withContext(Dispatchers.IO) {
                RonVncServerController.refreshInstallStatus()
            }

            if (tigerVncInstalled) {
                val started = withContext(Dispatchers.IO) {
                    RonVncServerController.ensureXvncStarted(displayNum, width, height)
                }
                val runWithDisplay = if (displayNum != RonVncServerController.DEFAULT_DISPLAY_NUMBER) {
                    "(export DISPLAY='$displayEnv'; $runCmd)"
                } else {
                    "{ $runCmd; }"
                }
                val effectiveCmd = when {
                    !started ->
                        "${RonVncServerController.buildEnsureXvncShellSnippet(displayNum, width, height)} && $runWithDisplay"
                    displayNum != RonVncServerController.DEFAULT_DISPLAY_NUMBER ->
                        runWithDisplay
                    else -> runCmd
                }
                if (!started) {
                    RonVncServerController.watchForServerAndConnect(displayNum, autoOpenOnConnect = true)
                }
                sessionManager.runCommandInActiveSession(effectiveCmd, projectDir)
                RonVncServerController.markGuiStartedManually(displayNum, targetFile.name)
            } else {
                // One-time automatic TigerVNC setup in Terminal, then start Xvnc :1 + launch the GUI app.
                onToast("Installing TigerVNC display server once, then launching GUI...")
                RonVncServerController.watchForServerAndConnect(
                    displayNumber = displayNum,
                    autoOpenOnConnect = true,
                    timeoutMs = 180_000L,
                    markInstalling = true
                )
                val fullGuiBootstrapCmd = "(${RonVncServerController.buildInstallTigerVncCommand()}) && " +
                    "${RonVncServerController.buildEnsureXvncShellSnippet(displayNum, width, height)} && " +
                    "{ $runCmd; }"
                sessionManager.runCommandInActiveSession(fullGuiBootstrapCmd, projectDir)
            }
        }
    }

    /**
     * Installs a language runtime or developer tool inside the live Termux PTY session using `pkg`/`apt`.
     * Optionally chains executing [runAfterRelativePath] automatically once installation finishes.
     */
    fun installPackageInTermux(
        pkg: TermuxExtensionPkg,
        projectId: String,
        openPanel: Boolean = true,
        runAfterRelativePath: String? = null
    ) {
        val projectDir = fileRepo.getProjectDir(projectId)
        ensureDefaultSession(projectId)
        dismissMissingRuntimePrompt()

        uiState.update { s ->
            s.copy(
                terminal = s.terminal.copy(
                    installingPackageIds = s.terminal.installingPackageIds + pkg.id
                )
            )
        }

        val isFullScreen = uiState.value.overlay is com.ronide.data.model.WorkspaceOverlay.Terminal
        if (openPanel && !isFullScreen) {
            toggleBottomPanel(projectId, forceOpen = true, paneTab = 0)
        } else if (isFullScreen) {
            setActivePaneTab(0)
        }

        val fullCmd = if (runAfterRelativePath != null) {
            val targetFile = fileRepo.resolveProjectFile(projectId, runAfterRelativePath) ?: File(projectDir, runAfterRelativePath)
            val runCmd = TermuxRuntimeRegistry.buildRunCommand(pkg, targetFile)
            if (runCmd != null) "(${pkg.installCommand}) && ($runCmd)" else pkg.installCommand
        } else {
            pkg.installCommand
        }

        sessionManager.runCommandInActiveSession(fullCmd, projectDir)
        onToast("Running in Terminal: ${pkg.pkgName}")

        // Poll periodically in background to detect when the binary lands in $PREFIX/bin
        scope.launch {
            repeat(8) {
                delay(3500)
                refreshInstalledRuntimes()
            }
            uiState.update { s ->
                s.copy(terminal = s.terminal.copy(installingPackageIds = s.terminal.installingPackageIds - pkg.id))
            }
        }
    }

    fun uninstallPackageInTermux(pkg: TermuxExtensionPkg, projectId: String) {
        val projectDir = fileRepo.getProjectDir(projectId)
        ensureDefaultSession(projectId)
        val isFullScreen = uiState.value.overlay is com.ronide.data.model.WorkspaceOverlay.Terminal
        if (!isFullScreen) {
            toggleBottomPanel(projectId, forceOpen = true, paneTab = 0)
        }
        sessionManager.runCommandInActiveSession(pkg.uninstallCommand, projectDir)
        onToast("Uninstalling ${pkg.pkgName} in Terminal")
        scope.launch {
            delay(3000)
            refreshInstalledRuntimes()
        }
    }

    fun installCustomPackageInTermux(rawPackageNames: String, projectId: String) {
        val cleaned = rawPackageNames.trim()
        if (!Regex("^[a-zA-Z0-9._+-]+(\\s+[a-zA-Z0-9._+-]+)*$").matches(cleaned)) {
            onToast("Enter valid package names (e.g. python nodejs clang)")
            return
        }
        val projectDir = fileRepo.getProjectDir(projectId)
        ensureDefaultSession(projectId)
        val isFullScreen = uiState.value.overlay is com.ronide.data.model.WorkspaceOverlay.Terminal
        if (!isFullScreen) {
            toggleBottomPanel(projectId, forceOpen = true, paneTab = 0)
        }
        sessionManager.runCommandInActiveSession("apt install -y $cleaned || pkg install -y $cleaned", projectDir)
        onToast("Installing '$cleaned' in Terminal")
        scope.launch {
            repeat(6) {
                delay(4000)
                refreshInstalledRuntimes()
            }
        }
    }

    fun runPkgUpdateInTermux(projectId: String) {
        val projectDir = fileRepo.getProjectDir(projectId)
        ensureDefaultSession(projectId)
        val isFullScreen = uiState.value.overlay is com.ronide.data.model.WorkspaceOverlay.Terminal
        if (!isFullScreen) {
            toggleBottomPanel(projectId, forceOpen = true, paneTab = 0)
        }
        sessionManager.runCommandInActiveSession("apt update && apt upgrade -y", projectDir)
        onToast("Updating Linux package repositories")
    }

    fun runGitRepairInTermux(projectId: String) {
        val projectDir = fileRepo.getProjectDir(projectId)
        ensureDefaultSession(projectId)
        val isFullScreen = uiState.value.overlay is com.ronide.data.model.WorkspaceOverlay.Terminal
        if (!isFullScreen) {
            toggleBottomPanel(projectId, forceOpen = true, paneTab = 0)
        }
        sessionManager.runCommandInActiveSession(
            "pkg update && pkg upgrade -y && pkg install -y openssl libcurl git || (apt update && apt upgrade -y && apt install -y openssl libcurl git)",
            projectDir
        )
        onToast("Repairing Git & OpenSSL in Terminal...")
    }

    /**
     * Secondary optional Wandbox / Cloud Fallback Runner (disabled by default in Settings).
     */
    fun runCodeFileInCloudFallback(
        language: CodeLanguage,
        fileName: String,
        code: String,
        projectId: String
    ) {
        if (!uiState.value.settings.enableCloudFallbackRunner) {
            onToast("Wandbox cloud runner is disabled by default. Enable it in Settings or install via Terminal.")
            return
        }
        scope.launch {
            dismissMissingRuntimePrompt()
            val isFullScreen = uiState.value.overlay is com.ronide.data.model.WorkspaceOverlay.Terminal
            if (!isFullScreen) {
                toggleBottomPanel(projectId, forceOpen = true, paneTab = 1)
            } else {
                setActivePaneTab(1)
            }
            uiState.update { s ->
                s.copy(
                    terminal = s.terminal.copy(
                        isCodeRunning = true,
                        activePaneTab = 1
                    )
                )
            }
            val dir = fileRepo.getProjectDir(projectId)
            val customUrl = uiState.value.settings.customRunnerUrl
            val result = codeRunner.runCode(
                language = language,
                fileName = fileName,
                code = code,
                stdin = uiState.value.terminal.runnerStdin,
                workingDir = dir,
                customPistonUrl = customUrl
            )
            uiState.update { s ->
                s.copy(
                    terminal = s.terminal.copy(
                        isCodeRunning = false,
                        lastCodeRunResult = result
                    )
                )
            }
            onRefreshWorkspace()
        }
    }

    fun createStarterScript(projectId: String, spec: RunnerRuntimeSpec) {
        scope.launch {
            val baseName = spec.defaultFileName
            val existing = fileRepo.listAllRelativeFiles(projectId)
            val finalPath = if (baseName !in existing) baseName else {
                val stem = baseName.substringBeforeLast('.')
                val ext = baseName.substringAfterLast('.', "")
                var idx = 2
                var candidate = "${stem}_$idx.$ext"
                while (candidate in existing) {
                    idx++
                    candidate = "${stem}_$idx.$ext"
                }
                candidate
            }
            fileRepo.writeFile(projectId, finalPath, spec.starterCode)
            onRefreshWorkspace()
            onOpenFile(finalPath)
            onToast("Created $finalPath (${spec.label})")
        }
    }

    fun openX11Display(displayNumber: Int? = null) {
        scope.launch(Dispatchers.IO) {
            val target = displayNumber
                ?: RonVncServerController.state.value.activeDisplayNumber.takeIf { it > 0 }
                ?: RonVncServerController.DEFAULT_DISPLAY_NUMBER
            if (RonVncServerController.refreshInstallStatus()) {
                RonVncServerController.ensureXvncStarted(
                    displayNumber = target,
                    width = DevicePerformanceProfile.x11DefaultWidth,
                    height = DevicePerformanceProfile.x11DefaultHeight
                )
            }
            uiState.update { s ->
                s.copy(
                    terminal = s.terminal.copy(activeX11DisplayNumber = target)
                )
            }
            withContext(Dispatchers.Main) {
                RonX11DisplayCoordinator.openDisplayActivity(appContext, target)
            }
        }
    }

    fun installTigerVncInTermux(projectId: String) {
        val projectDir = fileRepo.getProjectDir(projectId)
        val displayNum = RonVncServerController.DEFAULT_DISPLAY_NUMBER
        val w = DevicePerformanceProfile.x11DefaultWidth
        val h = DevicePerformanceProfile.x11DefaultHeight
        ensureDefaultSession(projectId)
        val isFullScreen = uiState.value.overlay is WorkspaceOverlay.Terminal
        if (!isFullScreen) {
            toggleBottomPanel(projectId, forceOpen = true, paneTab = 0)
        } else {
            setActivePaneTab(0)
        }
        RonVncServerController.watchForServerAndConnect(
            displayNumber = displayNum,
            autoOpenOnConnect = true,
            timeoutMs = 180_000L,
            markInstalling = true
        )
        val cmd = "(${RonVncServerController.buildInstallTigerVncCommand()}) && " +
            RonVncServerController.buildEnsureXvncShellSnippet(displayNum, w, h)
        sessionManager.runCommandInActiveSession(cmd, projectDir)
        onToast("Installing TigerVNC (Xvnc) display server...")
    }

    fun reconnectX11Display(displayNumber: Int) {
        scope.launch(Dispatchers.IO) {
            val ok = RonVncServerController.ensureXvncStarted(
                displayNumber = displayNumber,
                width = DevicePerformanceProfile.x11DefaultWidth,
                height = DevicePerformanceProfile.x11DefaultHeight
            )
            if (!ok && !RonVncServerController.isTigerVncInstalled()) {
                onToast("Install TigerVNC first to start Display :$displayNumber")
            }
        }
    }

    fun createNewX11Display() {
        scope.launch(Dispatchers.IO) {
            if (!RonVncServerController.refreshInstallStatus()) {
                onToast("Install TigerVNC first to start GUI displays")
                return@launch
            }
            val created = RonVncServerController.createNextDisplay(
                width = DevicePerformanceProfile.x11DefaultWidth,
                height = DevicePerformanceProfile.x11DefaultHeight
            )
            if (created == null) {
                onToast("Unable to start another GUI display")
                return@launch
            }
            uiState.update { s ->
                s.copy(
                    terminal = s.terminal.copy(activeX11DisplayNumber = created)
                )
            }
            withContext(Dispatchers.Main) {
                RonX11DisplayCoordinator.openDisplayActivity(appContext, created)
            }
            onToast("Started GUI Display :$created (DISPLAY=:$created)")
        }
    }

    fun selectX11Display(displayNumber: Int) {
        RonVncServerController.selectDisplay(displayNumber)
        uiState.update { s ->
            s.copy(
                overlay = if (s.overlay is WorkspaceOverlay.X11Display) {
                    WorkspaceOverlay.X11Display(displayNumber)
                } else s.overlay,
                terminal = s.terminal.copy(activeX11DisplayNumber = displayNumber)
            )
        }
    }

    fun closeX11Display(displayNumber: Int) {
        scope.launch(Dispatchers.IO) {
            RonVncServerController.stopDisplay(displayNumber)
            onToast("Closed GUI Display :$displayNumber")
        }
    }

    fun resizeX11Display(displayNumber: Int, width: Int, height: Int) {
        scope.launch(Dispatchers.IO) {
            RonVncServerController.resizeDisplay(displayNumber, width, height)
        }
    }

    fun runCommandOnX11Display(displayNumber: Int, command: String, projectId: String) {
        val projectDir = fileRepo.getProjectDir(projectId)
        ensureDefaultSession(projectId)
        val displayEnv = RonVncServerController.displayEnvFor(displayNumber)
        scope.launch {
            val w = DevicePerformanceProfile.x11DefaultWidth
            val h = DevicePerformanceProfile.x11DefaultHeight
            val installed = withContext(Dispatchers.IO) { RonVncServerController.refreshInstallStatus() }
            val cmd = if (installed) {
                withContext(Dispatchers.IO) {
                    RonVncServerController.ensureXvncStarted(displayNumber, w, h)
                }
                "export DISPLAY='$displayEnv' && ($command) &"
            } else {
                RonVncServerController.watchForServerAndConnect(displayNumber, autoOpenOnConnect = true, markInstalling = true)
                "(${RonVncServerController.buildInstallTigerVncCommand()}) && " +
                    "${RonVncServerController.buildEnsureXvncShellSnippet(displayNumber, w, h)} && " +
                    "export DISPLAY='$displayEnv' && ($command) &"
            }
            sessionManager.runCommandInActiveSession(cmd, projectDir)
            onToast("Launched on DISPLAY=$displayEnv")
        }
    }

    fun onCleared() {
        RonTerminalForegroundService.setOnExitAllSessionsListener(null)
        RonX11DisplayCoordinator.setGuiCommandRunner(null)
        RonX11DisplayCoordinator.setInstallTigerVncRunner(null)
        sessionManager.destroyAll()
    }
}
