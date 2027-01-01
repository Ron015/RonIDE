package com.ronide.ui.viewmodel

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.Immutable
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.ronide.BuildConfig
import com.ronide.data.git.CloneStage
import com.ronide.data.git.GitCloneNotificationHelper
import com.ronide.data.git.GitEngine
import com.ronide.data.git.GitHubApiClient
import com.ronide.data.git.LocalHistoryStore
import com.ronide.data.model.BinaryFileType
import com.ronide.data.update.AppUpdateChecker
import com.ronide.data.update.UpdateCheckState
import com.ronide.preview.LocalPreviewServer
import com.ronide.data.model.CodeLanguage
import com.ronide.data.model.CodeSnippet
import com.ronide.data.model.CompletionItem
import com.ronide.data.model.ConsoleEntry
import com.ronide.data.model.ConsoleLevel
import com.ronide.data.model.DiagnosticIssue
import com.ronide.data.model.DrawerTab
import com.ronide.data.model.EditorSettings
import com.ronide.data.model.EditorThemeId
import com.ronide.data.model.FileClipboardMode
import com.ronide.data.model.FileClipboardState
import com.ronide.data.model.FileNode
import com.ronide.data.model.FilePropertiesInfo
import com.ronide.data.model.GitCommit
import com.ronide.data.model.GitFileChange
import com.ronide.data.model.GitFileStatus
import com.ronide.data.model.GitHubIssue
import com.ronide.data.model.GitHubMergeMethod
import com.ronide.data.model.GitHubPullRequest
import com.ronide.data.model.GitHubRelease
import com.ronide.data.model.GitHubRemoteCommit
import com.ronide.data.model.GitHubWorkflowRun
import com.ronide.data.model.GitRepoState
import com.ronide.data.model.LocalFileRevision
import com.ronide.data.model.OpenTab
import com.ronide.data.model.OpenTabHeader
import com.ronide.data.model.ProjectInfo
import com.ronide.data.model.ProjectTemplate
import com.ronide.data.model.SearchMatch
import com.ronide.data.model.WorkspaceOverlay
import com.ronide.data.repository.ProjectFileRepository
import com.ronide.data.repository.SettingsRepository
import com.ronide.data.templates.WorkflowTemplateItem
import com.ronide.data.terminal.MultiLanguageRunner
import com.ronide.data.terminal.RunnerRuntimeSpec
import com.ronide.data.terminal.TermuxExtensionPkg
import com.ronide.data.terminal.TermuxRuntimeRegistry
import com.ronide.editor.AutoBlockCompleter
import com.ronide.editor.EmmetAndCompletion
import com.ronide.ui.components.DrawerWorkspaceSnapshot
import com.ronide.util.DevicePerformanceProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

@Immutable
data class ToolbarUiSlice(
    val projectName: String = "RonIDE",
    val branchName: String? = null,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val isBottomTerminalOpen: Boolean = false,
    val showX11Pill: Boolean = false,
    val activeX11DisplayNumber: Int = 0,
    val x11WindowCount: Int = 0
)

@Immutable
data class TabsBarSlice(
    val tabs: List<OpenTabHeader> = emptyList(),
    val activeTabPath: String? = null
)

@Immutable
data class EditorPaneSlice(
    val activeTab: OpenTab? = null,
    val settings: EditorSettings = EditorSettings(),
    val completions: List<CompletionItem> = emptyList(),
    val diagnostics: List<DiagnosticIssue> = emptyList(),
    val showFindReplace: Boolean = false,
    val findQuery: String = "",
    val replaceQuery: String = "",
    val findCaseSensitive: Boolean = false,
    val findUseRegex: Boolean = false
)

@Immutable
data class CloneProgressState(
    val isActive: Boolean = false,
    val isHidden: Boolean = false,
    val repoName: String = "",
    val repoUrl: String = "",
    val branch: String = "",
    val tokenOverride: String = "",
    val stage: CloneStage = CloneStage.CONNECTING,
    val stageLabel: String = "Preparing...",
    val percent: Int = 0,
    val indeterminate: Boolean = true,
    val bytesDownloaded: Long = 0L,
    val totalBytes: Long = -1L,
    val extractedFiles: Int = 0,
    val totalFiles: Int = 0,
    val currentFile: String = "",
    val errorMessage: String? = null
)

@Immutable
data class IdeUiState(
    val projects: List<ProjectInfo> = emptyList(),
    val activeProject: ProjectInfo? = null,
    val fileTree: List<FileNode> = emptyList(),
    val expandedFolders: Set<String> = setOf("css", "js", "src"),
    val openTabs: List<OpenTab> = emptyList(),
    val activeTabPath: String? = null,
    val drawerTab: DrawerTab = DrawerTab.FILES,
    val settings: EditorSettings = EditorSettings(),
    val customSnippets: List<CodeSnippet> = emptyList(),
    val gitState: GitRepoState = GitRepoState(),
    val completions: List<CompletionItem> = emptyList(),
    val diagnostics: List<DiagnosticIssue> = emptyList(),
    val showFindReplace: Boolean = false,
    val findQuery: String = "",
    val replaceQuery: String = "",
    val findCaseSensitive: Boolean = false,
    val findUseRegex: Boolean = false,
    val globalSearchQuery: String = "",
    val globalReplaceQuery: String = "",
    val globalSearchCaseSensitive: Boolean = false,
    val globalSearchRegex: Boolean = false,
    val globalSearchWholeWord: Boolean = false,
    val globalSearchIncludeGlob: String = "",
    val globalSearchExcludeGlob: String = "",
    val globalReplacePreserveCase: Boolean = false,
    val globalSearchResults: List<SearchMatch> = emptyList(),
    val fileClipboard: FileClipboardState? = null,
    val showCommandPalette: Boolean = false,
    val overlay: WorkspaceOverlay = WorkspaceOverlay.None,
    val consoleLogs: List<ConsoleEntry> = emptyList(),
    val statusMessage: String? = null,
    val isBusy: Boolean = false,
    val localRevisions: List<LocalFileRevision> = emptyList(),
    val gitHubHub: GitHubHubState = GitHubHubState(),
    val terminal: TerminalUiState = TerminalUiState(),
    val appUpdateState: UpdateCheckState = UpdateCheckState.Idle,
    val cloneProgress: CloneProgressState? = null
) {
    val activeTab: OpenTab? get() = openTabs.firstOrNull { it.relativePath == activeTabPath }
    val allSnippets: List<CodeSnippet> get() = customSnippets + EmmetAndCompletion.builtInSnippets
}

@androidx.compose.runtime.Stable
class IdeViewModel(application: Application) : AndroidViewModel(application) {

    val fileRepository = ProjectFileRepository(application)
    private val settingsRepository = SettingsRepository(application)
    private val gitHubApi = GitHubApiClient()
    private val gitEngine = GitEngine(fileRepository, gitHubApi)
    private val localHistoryStore = LocalHistoryStore(fileRepository)

    private val _uiState = MutableStateFlow(IdeUiState())
    val uiState: StateFlow<IdeUiState> = _uiState.asStateFlow()

    // Isolated UI slices so each Compose subtree only recomposes when its own data changes
    val themeFlow: Flow<EditorThemeId> = _uiState.map { it.settings.theme }.distinctUntilChanged()
    val tabletSplitModeFlow: Flow<Boolean> = _uiState.map { it.settings.tabletSplitMode }.distinctUntilChanged()
    val statusMessageFlow: Flow<String?> = _uiState.map { it.statusMessage }.distinctUntilChanged()
    val overlayFlow: Flow<WorkspaceOverlay> = _uiState.map { it.overlay }.distinctUntilChanged()
    val isBusyFlow: Flow<Boolean> = _uiState.map { it.isBusy }.distinctUntilChanged()
    val showCommandPaletteFlow: Flow<Boolean> = _uiState.map { it.showCommandPalette }.distinctUntilChanged()
    val missingRuntimePromptFlow: Flow<MissingRuntimePrompt?> = _uiState.map { it.terminal.missingRuntimePrompt }.distinctUntilChanged()
    val bottomTerminalOpenFlow: Flow<Boolean> = _uiState.map { it.terminal.isBottomPanelOpen }.distinctUntilChanged()
    val cloneProgressFlow: Flow<CloneProgressState?> = _uiState.map { it.cloneProgress }.distinctUntilChanged()

    val toolbarSliceFlow: Flow<ToolbarUiSlice> = _uiState.map { s ->
        val active = s.activeTab
        ToolbarUiSlice(
            projectName = s.activeProject?.name ?: "RonIDE",
            branchName = if (s.gitState.isInitialized) s.gitState.currentBranch else null,
            canUndo = active?.undoStack?.isNotEmpty() == true,
            canRedo = active?.redoStack?.isNotEmpty() == true,
            isBottomTerminalOpen = s.terminal.isBottomPanelOpen,
            showX11Pill = s.terminal.shouldShowX11Indicator,
            activeX11DisplayNumber = s.terminal.activeX11DisplayNumber,
            x11WindowCount = s.terminal.vncState.displays.count { it.isConnected || it.hasVisibleGuiContent }
        )
    }.distinctUntilChanged()

    val tabsSliceFlow: Flow<TabsBarSlice> = _uiState.map { s ->
        TabsBarSlice(
            tabs = s.openTabs.map { it.toHeader() },
            activeTabPath = s.activeTabPath
        )
    }.distinctUntilChanged()

    val editorSliceFlow: Flow<EditorPaneSlice> = _uiState.map { s ->
        EditorPaneSlice(
            activeTab = s.activeTab,
            settings = s.settings,
            completions = s.completions,
            diagnostics = s.diagnostics,
            showFindReplace = s.showFindReplace,
            findQuery = s.findQuery,
            replaceQuery = s.replaceQuery,
            findCaseSensitive = s.findCaseSensitive,
            findUseRegex = s.findUseRegex
        )
    }.distinctUntilChanged()

    val drawerSnapshotFlow: Flow<DrawerWorkspaceSnapshot> = _uiState.map { s ->
        DrawerWorkspaceSnapshot(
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
            hasAppUpdate = s.appUpdateState is UpdateCheckState.UpdateAvailable,
            fileClipboard = s.fileClipboard
        )
    }.distinctUntilChanged()

    fun currentExportZipFileName(): String =
        "${_uiState.value.activeProject?.name?.replace(" ", "_") ?: "project"}.zip"

    private val terminalController = TerminalController(
        appContext = application,
        fileRepo = fileRepository,
        uiState = _uiState,
        scope = viewModelScope,
        onRefreshWorkspace = {
            reloadOpenTabsFromDisk()
            refreshTreeAndGit()
        },
        onOpenFile = { path -> openFile(path) },
        onToast = { msg -> showToast(msg) }
    )

    val termuxSessionManager get() = terminalController.sessionManager

    private var diagnosticsJob: Job? = null
    private var completionsJob: Job? = null
    private var globalSearchJob: Job? = null
    private var activeCloneJob: Job? = null
    private var autoSaveJob: Job? = null
    private val lastAutoHistoryByPath = mutableMapOf<String, Long>()
    private var lastUndoSnapshotMs: Long = 0L
    private var consoleIdSeq = 1L

    init {
        viewModelScope.launch {
            launch {
                settingsRepository.preferencesSnapshotFlow.collect { snap ->
                    fileRepository.customProjectsRootPath = snap.settings.defaultProjectsDir
                    termuxSessionManager.setFontSize(snap.settings.terminalFontSizeSp)
                    val cur = _uiState.value
                    if (cur.settings == snap.settings &&
                        cur.customSnippets == snap.customSnippets &&
                        cur.gitHubHub.accounts == snap.gitHubAccounts &&
                        cur.gitHubHub.activeAccountId == snap.activeGitHubAccountId
                    ) {
                        return@collect
                    }
                    _uiState.update { s ->
                        s.copy(
                            settings = snap.settings,
                            customSnippets = snap.customSnippets,
                            gitHubHub = s.gitHubHub.copy(
                                accounts = snap.gitHubAccounts,
                                activeAccountId = snap.activeGitHubAccountId
                            )
                        )
                    }
                }
            }
            launch(Dispatchers.IO) {
                val initialSettings = settingsRepository.settingsFlow.first()
                fileRepository.customProjectsRootPath = initialSettings.defaultProjectsDir
                termuxSessionManager.setFontSize(initialSettings.terminalFontSizeSp)
                bootstrapWorkspace()
            }
            launch(Dispatchers.IO) {
                // Silent check once on app launch so the Credits icon badge lights up if a new release is out
                val result = AppUpdateChecker.checkForUpdates(BuildConfig.VERSION_NAME)
                if (result !is UpdateCheckState.Error) {
                    _uiState.update { it.copy(appUpdateState = result) }
                }
            }
        }
    }

    private fun effectiveGitHubToken(override: String = ""): String {
        if (override.isNotBlank()) return override.trim()
        return _uiState.value.gitHubHub.activeAccount?.token?.ifBlank { null }
            ?: _uiState.value.settings.gitToken
    }

    private fun effectiveAuthorName(): String {
        val acc = _uiState.value.gitHubHub.activeAccount
        return acc?.displayName?.ifBlank { acc.username } ?: _uiState.value.settings.gitAuthorName
    }

    private suspend fun bootstrapWorkspace() = withContext(Dispatchers.IO) {
        val defaultProject = fileRepository.ensureDefaultProject()
        val lastId = settingsRepository.lastProjectIdFlow.first()
        val projects = fileRepository.listProjects()
        val chosen = projects.firstOrNull { it.id == lastId } ?: defaultProject
        openProjectInternal(chosen)
    }

    fun onFirstTimeSetupFinished() {
        terminalController.onFirstTimeSetupFinished()
    }

    fun selectDrawerTab(tab: DrawerTab) {
        _uiState.update { it.copy(drawerTab = tab) }
        if (tab == DrawerTab.GIT) refreshGit()
        if (tab == DrawerTab.EXTENSIONS) {
            terminalController.ensureRepoCatalogLoaded()
            terminalController.refreshInstalledRuntimes()
        }
    }

    fun toggleFolderExpanded(relativePath: String) {
        _uiState.update { state ->
            val next = state.expandedFolders.toMutableSet()
            if (relativePath in next) next.remove(relativePath) else next.add(relativePath)
            state.copy(expandedFolders = next)
        }
    }

    fun collapseAllFolders() {
        _uiState.update { it.copy(expandedFolders = emptySet()) }
    }

    fun refreshFileTree() {
        viewModelScope.launch {
            refreshTreeAndGit()
        }
    }

    fun switchProject(project: ProjectInfo) {
        viewModelScope.launch {
            saveAllOpenTabs()
            openProjectInternal(project)
        }
    }

    private suspend fun openProjectInternal(project: ProjectInfo) = withContext(Dispatchers.IO) {
        settingsRepository.saveLastProjectId(project.id)
        val projects = fileRepository.listProjects()
        val gitState = gitEngine.loadRepoState(project.id)
        val statusMap = gitState.changes.associate { it.relativePath to it.status }
        val tree = fileRepository.buildFileTree(project.id, statusMap)
        val allFiles = fileRepository.listAllRelativeFiles(project.id)
        val entryFile = allFiles.firstOrNull { it.equals("index.html", ignoreCase = true) }
            ?: allFiles.firstOrNull { it.endsWith(".md", ignoreCase = true) || it.endsWith(".svg", ignoreCase = true) }
            ?: allFiles.firstOrNull()

        val revisions = localHistoryStore.listRevisions(project.id)
        val initialTab = if (entryFile != null) {
            val fileName = entryFile.substringAfterLast('/')
            val binaryType = BinaryFileType.fromFileName(fileName)
            val resolvedFile = fileRepository.resolveProjectFile(project.id, entryFile)
            if (binaryType != BinaryFileType.NONE && resolvedFile != null) {
                OpenTab(
                    relativePath = entryFile,
                    name = fileName,
                    language = CodeLanguage.PLAIN_TEXT,
                    content = TextFieldValue(""),
                    savedContent = "",
                    absolutePath = resolvedFile.absolutePath,
                    binaryType = binaryType,
                    fileSizeBytes = resolvedFile.length()
                )
            } else if (resolvedFile != null && resolvedFile.length() > 4_000_000L) {
                null
            } else {
                val content = fileRepository.readFile(project.id, entryFile)
                OpenTab(
                    relativePath = entryFile,
                    name = fileName,
                    language = CodeLanguage.fromFileName(fileName),
                    content = TextFieldValue(content, TextRange(0)),
                    savedContent = content,
                    absolutePath = resolvedFile?.absolutePath.orEmpty(),
                    fileSizeBytes = resolvedFile?.length() ?: 0L
                )
            }
        } else null

        _uiState.update {
            it.copy(
                projects = projects,
                activeProject = project,
                fileTree = tree,
                gitState = gitState,
                localRevisions = revisions,
                openTabs = if (initialTab != null) listOf(initialTab) else emptyList(),
                activeTabPath = initialTab?.relativePath,
                completions = emptyList(),
                globalSearchResults = emptyList(),
                overlay = WorkspaceOverlay.None,
                gitHubHub = it.gitHubHub.copy(
                    remoteBranches = emptyList(),
                    selectedCommitBranch = gitState.currentBranch,
                    remoteCommits = emptyList(),
                    remoteCommitsPage = 1,
                    hasMoreRemoteCommits = false,
                    workflows = emptyList(),
                    workflowRuns = emptyList(),
                    activeRunJobs = emptyList(),
                    activeJobLogs = emptyMap(),
                    loadingJobLogIds = emptySet(),
                    runLogsError = null
                )
            )
        }

        if (initialTab != null) {
            scheduleDiagnostics(initialTab.content.text, initialTab.language)
        }
        if (gitState.remoteUrl.isNotBlank()) {
            refreshGitPanelRemoteData()
        }
    }

    fun createProject(name: String, template: ProjectTemplate) {
        viewModelScope.launch {
            saveAllOpenTabs()
            val created = fileRepository.createProject(name, template)
            openProjectInternal(created)
            showToast("Created '${created.name}' (${template.badge})")
        }
    }

    fun renameProject(projectId: String, newName: String) {
        viewModelScope.launch {
            val updated = fileRepository.renameProject(projectId, newName) ?: return@launch
            val projects = fileRepository.listProjects()
            _uiState.update { state ->
                state.copy(
                    projects = projects,
                    activeProject = if (state.activeProject?.id == projectId) updated else state.activeProject
                )
            }
            showToast("Renamed project to '${updated.name}'")
        }
    }

    fun deleteProject(projectId: String) {
        viewModelScope.launch {
            val wasExternal = fileRepository.deleteProject(projectId)
            val remaining = fileRepository.listProjects()
            if (remaining.isEmpty()) {
                val fresh = fileRepository.ensureDefaultProject()
                openProjectInternal(fresh)
            } else if (_uiState.value.activeProject?.id == projectId) {
                openProjectInternal(remaining.first())
            } else {
                _uiState.update { it.copy(projects = remaining) }
            }
            showToast(if (wasExternal) "Folder unlinked (files kept on device)" else "Project deleted")
        }
    }

    fun openExternalFolder(path: String) {
        val clean = path.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true) }
            saveAllOpenTabs()
            val dir = java.io.File(clean)
            if (!dir.exists()) {
                runCatching { dir.mkdirs() }
            }
            val linked = fileRepository.linkExternalFolder(dir)
            _uiState.update { it.copy(isBusy = false) }
            if (linked != null) {
                openProjectInternal(linked)
                showToast("Opened folder '${linked.name}'")
            } else {
                showToast("Cannot open folder: $clean (check storage permission)")
            }
        }
    }

    fun openExternalFolderUri(uri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true) }
            saveAllOpenTabs()
            val opened = fileRepository.openDocumentTreeUri(uri)
            _uiState.update { it.copy(isBusy = false) }
            if (opened != null) {
                openProjectInternal(opened)
                showToast("Opened folder '${opened.name}'")
            } else {
                showToast("Could not open selected folder")
            }
        }
    }

    fun setDefaultProjectsDir(path: String) {
        val clean = path.trim()
        viewModelScope.launch {
            if (clean.isNotEmpty()) {
                val dir = java.io.File(clean)
                if (!dir.exists()) runCatching { dir.mkdirs() }
            }
            fileRepository.customProjectsRootPath = clean
            settingsRepository.updateSettings { it.copy(defaultProjectsDir = clean) }
            val refreshed = fileRepository.listProjects()
            _uiState.update { it.copy(projects = refreshed) }
            showToast("Default projects folder: ${fileRepository.getActiveProjectsRootPath()}")
        }
    }

    fun setDefaultProjectsDirFromUri(uri: Uri) {
        val resolved = fileRepository.resolveTreeUriToPath(uri)
        if (!resolved.isNullOrBlank()) {
            setDefaultProjectsDir(resolved)
        } else {
            showToast("Selected URI does not map to a direct path; try the direct folder browser.")
        }
    }

    fun openFile(relativePath: String, jumpToLine: Int? = null) {
        val projectId = _uiState.value.activeProject?.id ?: return
        val existing = _uiState.value.openTabs.firstOrNull { it.relativePath == relativePath }
        if (existing != null) {
            _uiState.update { it.copy(activeTabPath = relativePath, overlay = WorkspaceOverlay.None) }
            if (!existing.isBinary) {
                if (jumpToLine != null) moveCursorToLine(jumpToLine)
                scheduleDiagnostics(existing.content.text, existing.language)
            } else {
                _uiState.update { it.copy(completions = emptyList(), diagnostics = emptyList()) }
            }
            return
        }

        viewModelScope.launch {
            val fileName = relativePath.substringAfterLast('/')
            val binaryType = BinaryFileType.fromFileName(fileName)
            val resolvedFile = fileRepository.resolveProjectFile(projectId, relativePath)
            val newTab = if (binaryType != BinaryFileType.NONE && resolvedFile != null) {
                OpenTab(
                    relativePath = relativePath,
                    name = fileName,
                    language = CodeLanguage.PLAIN_TEXT,
                    content = TextFieldValue(""),
                    savedContent = "",
                    absolutePath = resolvedFile.absolutePath,
                    binaryType = binaryType,
                    fileSizeBytes = resolvedFile.length()
                )
            } else {
                val content = fileRepository.readFile(projectId, relativePath)
                val lang = CodeLanguage.fromFileName(fileName)
                val initialCursor = if (jumpToLine != null) lineOffset(content, jumpToLine) else 0
                OpenTab(
                    relativePath = relativePath,
                    name = fileName,
                    language = lang,
                    content = TextFieldValue(content, TextRange(initialCursor)),
                    savedContent = content,
                    absolutePath = resolvedFile?.absolutePath.orEmpty(),
                    fileSizeBytes = resolvedFile?.length() ?: 0L
                )
            }
            _uiState.update { state ->
                state.copy(
                    openTabs = state.openTabs + newTab,
                    activeTabPath = relativePath,
                    overlay = WorkspaceOverlay.None,
                    completions = emptyList(),
                    diagnostics = if (newTab.isBinary) emptyList() else state.diagnostics
                )
            }
            if (!newTab.isBinary) {
                scheduleDiagnostics(newTab.content.text, newTab.language)
            }
        }
    }

    fun openSearchMatch(match: SearchMatch) {
        val projectId = _uiState.value.activeProject?.id ?: return
        val existing = _uiState.value.openTabs.firstOrNull { it.relativePath == match.relativePath }
        if (existing != null) {
            val range = computeMatchTextRange(existing.content.text, match)
            _uiState.update { state ->
                state.copy(
                    openTabs = state.openTabs.map { tab ->
                        if (tab.relativePath == match.relativePath) {
                            tab.copy(content = tab.content.copy(selection = range))
                        } else tab
                    },
                    activeTabPath = match.relativePath,
                    overlay = WorkspaceOverlay.None,
                    completions = emptyList()
                )
            }
            scheduleDiagnostics(existing.content.text, existing.language)
            return
        }

        viewModelScope.launch {
            val content = fileRepository.readFile(projectId, match.relativePath)
            val fileName = match.relativePath.substringAfterLast('/')
            val lang = CodeLanguage.fromFileName(fileName)
            val range = computeMatchTextRange(content, match)
            val newTab = OpenTab(
                relativePath = match.relativePath,
                name = fileName,
                language = lang,
                content = TextFieldValue(content, range),
                savedContent = content
            )
            _uiState.update { state ->
                state.copy(
                    openTabs = state.openTabs + newTab,
                    activeTabPath = match.relativePath,
                    overlay = WorkspaceOverlay.None,
                    completions = emptyList()
                )
            }
            scheduleDiagnostics(content, lang)
        }
    }

    private fun computeMatchTextRange(content: String, match: SearchMatch): TextRange {
        val lineStart = lineOffset(content, match.lineNumber)
        val lineEnd = content.indexOf('\n', lineStart).let { if (it < 0) content.length else it }
        val absStart = (lineStart + match.matchStart).coerceIn(lineStart, lineEnd)
        val absEnd = (lineStart + match.matchEnd).coerceIn(absStart, lineEnd)
        return TextRange(absStart, absEnd)
    }

    fun selectTab(relativePath: String) {
        val tab = _uiState.value.openTabs.firstOrNull { it.relativePath == relativePath } ?: return
        _uiState.update { it.copy(activeTabPath = relativePath, completions = emptyList()) }
        scheduleDiagnostics(tab.content.text, tab.language)
    }

    fun closeTab(relativePath: String) {
        closeTabSet(setOf(relativePath))
    }

    fun closeOtherTabs(keepPath: String) {
        val toClose = _uiState.value.openTabs
            .map { it.relativePath }
            .filter { it != keepPath }
            .toSet()
        if (toClose.isEmpty()) return
        closeTabSet(toClose, preferredActivePath = keepPath)
    }

    fun closeTabsToRight(anchorPath: String) {
        val tabs = _uiState.value.openTabs
        val idx = tabs.indexOfFirst { it.relativePath == anchorPath }
        if (idx < 0 || idx >= tabs.lastIndex) return
        val toClose = tabs.subList(idx + 1, tabs.size).map { it.relativePath }.toSet()
        closeTabSet(toClose, preferredActivePath = anchorPath)
    }

    fun closeTabsToLeft(anchorPath: String) {
        val tabs = _uiState.value.openTabs
        val idx = tabs.indexOfFirst { it.relativePath == anchorPath }
        if (idx <= 0) return
        val toClose = tabs.subList(0, idx).map { it.relativePath }.toSet()
        closeTabSet(toClose, preferredActivePath = anchorPath)
    }

    fun closeSavedTabs() {
        val toClose = _uiState.value.openTabs
            .filter { !it.isDirty }
            .map { it.relativePath }
            .toSet()
        if (toClose.isEmpty()) {
            showToast("All open tabs have unsaved changes")
            return
        }
        closeTabSet(toClose)
    }

    fun closeAllTabs() {
        val toClose = _uiState.value.openTabs.map { it.relativePath }.toSet()
        if (toClose.isEmpty()) return
        closeTabSet(toClose)
    }

    private fun closeTabSet(pathsToClose: Set<String>, preferredActivePath: String? = null) {
        if (pathsToClose.isEmpty()) return
        viewModelScope.launch {
            val state = _uiState.value
            val projectId = state.activeProject?.id
            if (projectId != null) {
                state.openTabs.forEach { tab ->
                    if (tab.relativePath in pathsToClose && tab.isDirty) {
                        fileRepository.writeFile(projectId, tab.relativePath, tab.content.text)
                    }
                }
            }
            val remaining = state.openTabs.filterNot { it.relativePath in pathsToClose }
            val nextActive = when {
                preferredActivePath != null && remaining.any { it.relativePath == preferredActivePath } -> preferredActivePath
                state.activeTabPath != null && remaining.any { it.relativePath == state.activeTabPath } -> state.activeTabPath
                else -> remaining.lastOrNull()?.relativePath
            }
            _uiState.update {
                it.copy(
                    openTabs = remaining,
                    activeTabPath = nextActive,
                    completions = emptyList()
                )
            }
            refreshTreeAndGit()
        }
    }

    fun onEditorValueChange(newValue: TextFieldValue) {
        val state = _uiState.value
        val active = state.activeTab ?: return
        val oldText = active.content.text
        val adjustedValue = AutoBlockCompleter.processEdit(
            oldValue = active.content,
            newValue = newValue,
            language = active.language,
            settings = state.settings
        )

        val textChanged = adjustedValue.text != oldText
        val selectionChanged = adjustedValue.selection != active.content.selection
        val now = System.currentTimeMillis()
        val maxUndo = if (adjustedValue.text.length > 40_000) {
            DevicePerformanceProfile.maxUndoHistory.coerceAtMost(10)
        } else {
            DevicePerformanceProfile.maxUndoHistory
        }
        val shouldRecordUndo = textChanged && (
            active.undoStack.isEmpty() ||
                kotlin.math.abs(adjustedValue.text.length - oldText.length) > 1 ||
                (now - lastUndoSnapshotMs) > 400L
            )
        if (shouldRecordUndo) {
            lastUndoSnapshotMs = now
        }
        val updatedUndo = if (shouldRecordUndo) {
            (active.undoStack + active.content).takeLast(maxUndo)
        } else active.undoStack

        val updatedTab = active.copy(
            content = adjustedValue,
            undoStack = updatedUndo,
            redoStack = if (textChanged) emptyList() else active.redoStack
        )

        val currentToken = if (state.settings.showAutocomplete && adjustedValue.selection.collapsed) {
            EmmetAndCompletion.extractTokenRange(adjustedValue.text, adjustedValue.selection.start).second
        } else ""

        _uiState.update { s ->
            s.copy(
                openTabs = s.openTabs.map { if (it.relativePath == active.relativePath) updatedTab else it },
                completions = if (!state.settings.showAutocomplete || currentToken.isEmpty()) emptyList() else s.completions
            )
        }

        if (textChanged) {
            scheduleDiagnostics(adjustedValue.text, active.language)
            scheduleAutoSave()
        }

        if (state.settings.showAutocomplete && adjustedValue.selection.collapsed && currentToken.isNotEmpty()) {
            if (textChanged || selectionChanged) {
                scheduleCompletions(
                    text = adjustedValue.text,
                    cursorPos = adjustedValue.selection.start,
                    language = active.language,
                    customSnippets = state.customSnippets
                )
            }
        } else {
            completionsJob?.cancel()
        }
    }

    fun applyCompletion(item: CompletionItem) {
        val active = _uiState.value.activeTab ?: return
        val text = active.content.text
        val cursor = active.content.selection.start.coerceIn(0, text.length)
        val (tokenStart, rawToken) = EmmetAndCompletion.extractTokenRange(text, cursor)

        // Preserve current line indentation for multi-line block/snippet insertions
        val lineStart = text.lastIndexOf('\n', (tokenStart - 1).coerceAtLeast(0)) + 1
        val lineIndent = if (lineStart <= tokenStart) {
            text.substring(lineStart, tokenStart).takeWhile { it == ' ' || it == '\t' }
        } else ""
        val indentedInsert = if ('\n' in item.insertText && lineIndent.isNotEmpty()) {
            item.insertText.replace("\n", "\n$lineIndent")
        } else {
            item.insertText
        }

        // If user typed `arr.forE` and selected a method `forEach(...)`, replace only `forE` after the dot
        val replaceStart = if ('.' in rawToken && !indentedInsert.contains('.') && !item.label.contains('.')) {
            val dotPos = text.lastIndexOf('.', (cursor - 1).coerceAtLeast(0))
            if (dotPos >= tokenStart) dotPos + 1 else tokenStart
        } else {
            tokenStart
        }

        val updatedText = text.substring(0, replaceStart) + indentedInsert + text.substring(cursor)
        val adjustedOffset = if ('\n' in item.insertText && lineIndent.isNotEmpty() && item.cursorOffsetFromEnd > 0) {
            val trailingLinesAfterCursor = item.insertText.takeLast(item.cursorOffsetFromEnd).count { it == '\n' }
            item.cursorOffsetFromEnd + trailingLinesAfterCursor * lineIndent.length
        } else {
            item.cursorOffsetFromEnd
        }
        val targetCursor = (replaceStart + indentedInsert.length - adjustedOffset).coerceIn(0, updatedText.length)
        replaceActiveTabValue(TextFieldValue(updatedText, TextRange(targetCursor), composition = null))
    }

    fun triggerEmmetExpand() {
        val active = _uiState.value.activeTab ?: return
        val text = active.content.text
        val cursor = active.content.selection.start.coerceIn(0, text.length)
        val before = text.substring(0, cursor)
        val token = before.takeLastWhile { !it.isWhitespace() && it != '<' && it != ';' }
        val expanded = EmmetAndCompletion.expandEmmet(token, active.language)
        if (expanded != null) {
            val start = cursor - token.length
            val updatedText = text.substring(0, start) + expanded + text.substring(cursor)
            val newPos = (start + expanded.length).coerceIn(0, updatedText.length)
            replaceActiveTabValue(TextFieldValue(updatedText, TextRange(newPos), composition = null))
            showToast("Emmet expanded '$token'")
        } else {
            // Fall back to inserting a tab indent
            insertSymbol(" ".repeat(_uiState.value.settings.tabSize))
        }
    }

    fun insertSymbol(symbol: String, cursorBackOffset: Int = 0) {
        val state = _uiState.value
        val active = state.activeTab ?: return
        val sel = active.content.selection
        val text = active.content.text
        val start = sel.min.coerceIn(0, text.length)
        val end = sel.max.coerceIn(0, text.length)
        val nextText = text.substring(0, start) + symbol + text.substring(end)
        val nextCursor = (start + symbol.length - cursorBackOffset).coerceIn(0, nextText.length)
        replaceActiveTabValue(TextFieldValue(nextText, TextRange(nextCursor), composition = null))
        if (state.settings.showAutocomplete) {
            scheduleCompletions(nextText, nextCursor, active.language, state.customSnippets)
        }
    }

    fun moveCursorBy(delta: Int) {
        val active = _uiState.value.activeTab ?: return
        val next = (active.content.selection.start + delta).coerceIn(0, active.content.text.length)
        _uiState.update { state ->
            state.copy(
                openTabs = state.openTabs.map {
                    if (it.relativePath == active.relativePath) {
                        it.copy(content = it.content.copy(selection = TextRange(next)))
                    } else it
                }
            )
        }
    }

    fun toggleLineComment() {
        val active = _uiState.value.activeTab ?: return
        val text = active.content.text
        val cursor = active.content.selection.start.coerceIn(0, text.length)
        val lineStart = text.lastIndexOf('\n', (cursor - 1).coerceAtLeast(0)) + 1
        val lineEnd = text.indexOf('\n', cursor).let { if (it == -1) text.length else it }
        val line = text.substring(lineStart, lineEnd)

        val prefix = "${active.language.lineComment} "
        val suffix = if (active.language.commentSuffix.isNotEmpty()) " ${active.language.commentSuffix}" else ""
        val trimmed = line.trimStart()
        val leadingSpaces = line.takeWhile { it == ' ' || it == '\t' }

        val replacedLine = if (trimmed.startsWith(prefix.trim()) && (suffix.isEmpty() || trimmed.endsWith(suffix.trim()))) {
            val withoutPrefix = trimmed.removePrefix(prefix).removePrefix(prefix.trim())
            val withoutSuffix = if (suffix.isNotEmpty()) withoutPrefix.removeSuffix(suffix).removeSuffix(suffix.trim()) else withoutPrefix
            leadingSpaces + withoutSuffix
        } else {
            "$leadingSpaces$prefix$trimmed$suffix"
        }

        val nextText = text.substring(0, lineStart) + replacedLine + text.substring(lineEnd)
        replaceActiveTabValue(TextFieldValue(nextText, TextRange((lineStart + replacedLine.length).coerceAtMost(nextText.length))))
    }

    fun duplicateCurrentLine() {
        val active = _uiState.value.activeTab ?: return
        val text = active.content.text
        val cursor = active.content.selection.start.coerceIn(0, text.length)
        val lineStart = text.lastIndexOf('\n', (cursor - 1).coerceAtLeast(0)) + 1
        val lineEnd = text.indexOf('\n', cursor).let { if (it == -1) text.length else it }
        val line = text.substring(lineStart, lineEnd)
        val nextText = text.substring(0, lineEnd) + "\n" + line + text.substring(lineEnd)
        val nextCursor = (lineEnd + 1 + line.length).coerceAtMost(nextText.length)
        replaceActiveTabValue(TextFieldValue(nextText, TextRange(nextCursor)))
    }

    fun undo() {
        val active = _uiState.value.activeTab ?: return
        if (active.undoStack.isEmpty()) return
        val previous = active.undoStack.last()
        val updated = active.copy(
            content = previous,
            undoStack = active.undoStack.dropLast(1),
            redoStack = (active.redoStack + active.content).takeLast(DevicePerformanceProfile.maxUndoHistory)
        )
        _uiState.update { state ->
            state.copy(openTabs = state.openTabs.map { if (it.relativePath == active.relativePath) updated else it })
        }
        scheduleDiagnostics(previous.text, active.language)
        scheduleAutoSave()
    }

    fun redo() {
        val active = _uiState.value.activeTab ?: return
        if (active.redoStack.isEmpty()) return
        val nextVal = active.redoStack.last()
        val updated = active.copy(
            content = nextVal,
            undoStack = (active.undoStack + active.content).takeLast(DevicePerformanceProfile.maxUndoHistory),
            redoStack = active.redoStack.dropLast(1)
        )
        _uiState.update { state ->
            state.copy(openTabs = state.openTabs.map { if (it.relativePath == active.relativePath) updated else it })
        }
        scheduleDiagnostics(nextVal.text, active.language)
        scheduleAutoSave()
    }

    fun formatActiveFile() {
        val projectId = _uiState.value.activeProject?.id
        val active = _uiState.value.activeTab ?: return
        val tabSize = _uiState.value.settings.tabSize
        viewModelScope.launch {
            val formatted = withContext(Dispatchers.Default) {
                EmmetAndCompletion.formatCode(
                    code = active.content.text,
                    language = active.language,
                    tabSize = tabSize
                )
            }
            if (projectId != null) {
                launch(Dispatchers.IO) {
                    val revs = localHistoryStore.recordSnapshot(projectId, active.relativePath, active.content.text, "Pre-Format")
                    _uiState.update { it.copy(localRevisions = revs) }
                }
            }
            replaceActiveTabValue(TextFieldValue(formatted, TextRange(formatted.length.coerceAtMost(active.content.selection.start))))
            showToast("Formatted ${active.name}")
        }
    }

    fun changeActiveLanguage(language: CodeLanguage) {
        val active = _uiState.value.activeTab ?: return
        _uiState.update { state ->
            state.copy(
                openTabs = state.openTabs.map {
                    if (it.relativePath == active.relativePath) it.copy(language = language) else it
                }
            )
        }
        scheduleDiagnostics(active.content.text, language)
    }

    fun saveActiveFile() {
        val projectId = _uiState.value.activeProject?.id ?: return
        val active = _uiState.value.activeTab ?: return
        if (active.isBinary) return
        autoSaveJob?.cancel()
        viewModelScope.launch {
            val writtenText = active.content.text
            fileRepository.writeFile(projectId, active.relativePath, writtenText)
            val revs = localHistoryStore.recordSnapshot(projectId, active.relativePath, writtenText, "Manual Save")
            lastAutoHistoryByPath[active.relativePath] = System.currentTimeMillis()
            _uiState.update { state ->
                state.copy(
                    localRevisions = revs,
                    openTabs = state.openTabs.map {
                        if (it.relativePath == active.relativePath && it.content.text == writtenText) {
                            it.copy(savedContent = writtenText)
                        } else it
                    }
                )
            }
            refreshTreeAndGit()
            showToast("Saved ${active.name}")
        }
    }

    suspend fun saveAllOpenTabs() {
        autoSaveJob?.cancel()
        val projectId = _uiState.value.activeProject?.id ?: return
        val dirtyTabs = _uiState.value.openTabs.filter { it.isDirty && !it.isBinary }
        if (dirtyTabs.isEmpty()) return
        var latestRevs = _uiState.value.localRevisions
        val savedMap = mutableMapOf<String, String>()
        val now = System.currentTimeMillis()
        dirtyTabs.forEach { tab ->
            val text = tab.content.text
            fileRepository.writeFile(projectId, tab.relativePath, text)
            latestRevs = localHistoryStore.recordSnapshot(projectId, tab.relativePath, text, "Auto-Save")
            savedMap[tab.relativePath] = text
            lastAutoHistoryByPath[tab.relativePath] = now
        }
        _uiState.update { state ->
            state.copy(
                localRevisions = latestRevs,
                openTabs = state.openTabs.map { tab ->
                    val written = savedMap[tab.relativePath]
                    if (written != null && tab.content.text == written) {
                        tab.copy(savedContent = written)
                    } else tab
                }
            )
        }
        refreshTreeAndGit()
    }

    fun createNewFile(relativePath: String) {
        val projectId = _uiState.value.activeProject?.id ?: return
        val clean = relativePath.trim().trimStart('/')
        if (clean.isEmpty()) return
        viewModelScope.launch {
            val ok = fileRepository.createFile(projectId, clean)
            if (ok) {
                refreshTreeAndGit()
                openFile(clean)
                showToast("Created $clean")
            } else {
                showToast("File already exists or invalid path")
            }
        }
    }

    fun createNewFolder(relativePath: String) {
        val projectId = _uiState.value.activeProject?.id ?: return
        val clean = relativePath.trim().trimStart('/')
        if (clean.isEmpty()) return
        viewModelScope.launch {
            fileRepository.createFolder(projectId, clean)
            _uiState.update { it.copy(expandedFolders = it.expandedFolders + clean) }
            refreshTreeAndGit()
            showToast("Created folder '$clean'")
        }
    }

    fun renameFileOrFolder(oldRelativePath: String, newName: String) {
        val projectId = _uiState.value.activeProject?.id ?: return
        viewModelScope.launch {
            val newRelPath = fileRepository.renameFileOrFolder(projectId, oldRelativePath, newName)
            if (newRelPath != null) {
                _uiState.update { state ->
                    val updatedTabs = state.openTabs.map { tab ->
                        if (tab.relativePath == oldRelativePath) {
                            val name = newRelPath.substringAfterLast('/')
                            tab.copy(relativePath = newRelPath, name = name, language = CodeLanguage.fromFileName(name))
                        } else tab
                    }
                    state.copy(
                        openTabs = updatedTabs,
                        activeTabPath = if (state.activeTabPath == oldRelativePath) newRelPath else state.activeTabPath
                    )
                }
                refreshTreeAndGit()
                showToast("Renamed to $newName")
            }
        }
    }

    fun duplicateFile(relativePath: String) {
        val projectId = _uiState.value.activeProject?.id ?: return
        viewModelScope.launch {
            saveAllOpenTabs()
            val copyPath = fileRepository.duplicateFile(projectId, relativePath)
            if (copyPath != null) {
                refreshTreeAndGit()
                val copied = fileRepository.resolveProjectFile(projectId, copyPath)
                if (copied != null && copied.isFile) {
                    openFile(copyPath)
                }
                showToast("Duplicated to $copyPath")
            }
        }
    }

    fun deleteFileOrFolder(relativePath: String) {
        val projectId = _uiState.value.activeProject?.id ?: return
        val targets = setOf(relativePath)
        // Optimistically remove immediately so the UI responds instantaneously with zero freeze
        _uiState.update { state ->
            val remaining = state.openTabs.filterNot {
                it.relativePath == relativePath || it.relativePath.startsWith("$relativePath/")
            }
            state.copy(
                fileTree = pruneTreeNodes(state.fileTree, targets),
                openTabs = remaining,
                activeTabPath = if (state.activeTabPath == relativePath || state.activeTabPath?.startsWith("$relativePath/") == true) {
                    remaining.lastOrNull()?.relativePath
                } else state.activeTabPath,
                fileClipboard = state.fileClipboard?.let { clip ->
                    val kept = clip.paths.filterNot { it == relativePath || it.startsWith("$relativePath/") }
                    if (kept.isEmpty()) null else clip.copy(paths = kept)
                }
            )
        }
        viewModelScope.launch {
            val (deleted, updatedRevs) = withContext(Dispatchers.IO) {
                var revs: List<LocalFileRevision>? = null
                val fileObj = fileRepository.resolveProjectFile(projectId, relativePath)
                if (fileObj != null && fileObj.isFile) {
                    val backup = LocalHistoryStore.readSafeBackupText(fileObj)
                    if (backup != null) {
                        revs = localHistoryStore.recordSnapshot(projectId, relativePath, backup, "Pre-Delete")
                    }
                }
                val ok = fileRepository.deleteFileOrFolder(projectId, relativePath)
                ok to revs
            }
            if (updatedRevs != null) {
                _uiState.update { it.copy(localRevisions = updatedRevs) }
            }
            refreshTreeAndGit()
            showToast(if (deleted) "Deleted $relativePath" else "Could not delete $relativePath")
        }
    }

    // File Management System: Copy, Cut/Move, Paste, Multi-Select Batch Delete, Zip, Unzip, Compare, Properties
    fun copyFilePaths(paths: List<String>) {
        val cleaned = paths.distinct().filter { it.isNotBlank() }
        if (cleaned.isEmpty()) return
        _uiState.update { it.copy(fileClipboard = FileClipboardState(FileClipboardMode.COPY, cleaned)) }
        showToast("Copied ${cleaned.size} item${if (cleaned.size == 1) "" else "s"} — tap Paste in any folder")
    }

    fun cutFilePaths(paths: List<String>) {
        val cleaned = paths.distinct().filter { it.isNotBlank() }
        if (cleaned.isEmpty()) return
        _uiState.update { it.copy(fileClipboard = FileClipboardState(FileClipboardMode.MOVE, cleaned)) }
        showToast("Cut ${cleaned.size} item${if (cleaned.size == 1) "" else "s"} — tap Paste in destination folder")
    }

    fun clearFileClipboard() {
        _uiState.update { it.copy(fileClipboard = null) }
    }

    fun pasteFileClipboardTo(targetFolderPath: String) {
        val clip = _uiState.value.fileClipboard ?: return
        when (clip.mode) {
            FileClipboardMode.COPY -> copyFilePathsTo(clip.paths, targetFolderPath)
            FileClipboardMode.MOVE -> {
                moveFilePathsTo(clip.paths, targetFolderPath)
                _uiState.update { it.copy(fileClipboard = null) }
            }
        }
    }

    fun copyFilePathsTo(paths: List<String>, targetFolderPath: String) {
        val projectId = _uiState.value.activeProject?.id ?: return
        if (paths.isEmpty()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true) }
            saveAllOpenTabs()
            val created = fileRepository.copyFilesOrFolders(projectId, paths, targetFolderPath)
            if (targetFolderPath.isNotBlank()) {
                _uiState.update { it.copy(expandedFolders = it.expandedFolders + targetFolderPath) }
            }
            refreshTreeAndGit()
            _uiState.update { it.copy(isBusy = false) }
            showToast(
                if (created.isNotEmpty()) "Copied ${created.size} item${if (created.size == 1) "" else "s"}"
                else "Nothing copied (check destination folder)"
            )
        }
    }

    fun moveFilePathsTo(paths: List<String>, targetFolderPath: String) {
        val projectId = _uiState.value.activeProject?.id ?: return
        if (paths.isEmpty()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true) }
            saveAllOpenTabs()
            val movedPairs = fileRepository.moveFilesOrFolders(projectId, paths, targetFolderPath)
            if (movedPairs.isNotEmpty()) {
                _uiState.update { state ->
                    var nextActive = state.activeTabPath
                    val updatedTabs = state.openTabs.map { tab ->
                        var updatedPath = tab.relativePath
                        for ((oldRel, newRel) in movedPairs) {
                            if (updatedPath == oldRel) {
                                updatedPath = newRel
                                break
                            } else if (updatedPath.startsWith("$oldRel/")) {
                                updatedPath = newRel + updatedPath.removePrefix(oldRel)
                                break
                            }
                        }
                        if (updatedPath != tab.relativePath) {
                            if (nextActive == tab.relativePath) nextActive = updatedPath
                            val newName = updatedPath.substringAfterLast('/')
                            tab.copy(
                                relativePath = updatedPath,
                                name = newName,
                                language = CodeLanguage.fromFileName(newName)
                            )
                        } else tab
                    }
                    state.copy(
                        openTabs = updatedTabs,
                        activeTabPath = nextActive,
                        expandedFolders = if (targetFolderPath.isNotBlank()) {
                            state.expandedFolders + targetFolderPath
                        } else state.expandedFolders
                    )
                }
            }
            refreshTreeAndGit()
            _uiState.update { it.copy(isBusy = false) }
            showToast(
                if (movedPairs.isNotEmpty()) "Moved ${movedPairs.size} item${if (movedPairs.size == 1) "" else "s"}"
                else "Nothing moved (already in destination or invalid target)"
            )
        }
    }

    fun batchDeletePaths(paths: List<String>) {
        val projectId = _uiState.value.activeProject?.id ?: return
        val pruned = fileRepository.pruneNestedPaths(paths)
        if (pruned.isEmpty()) return
        val prunedSet = pruned.toHashSet()

        // Optimistically remove all selected entries immediately so UI never appears frozen
        _uiState.update { state ->
            val remaining = state.openTabs.filterNot { tab ->
                pruned.any { del -> tab.relativePath == del || tab.relativePath.startsWith("$del/") }
            }
            val activeStillPresent = remaining.any { it.relativePath == state.activeTabPath }
            state.copy(
                isBusy = true,
                fileTree = pruneTreeNodes(state.fileTree, prunedSet),
                openTabs = remaining,
                activeTabPath = if (activeStillPresent) state.activeTabPath else remaining.lastOrNull()?.relativePath,
                fileClipboard = state.fileClipboard?.let { clip ->
                    val kept = clip.paths.filterNot { p ->
                        pruned.any { del -> p == del || p.startsWith("$del/") }
                    }
                    if (kept.isEmpty()) null else clip.copy(paths = kept)
                }
            )
        }

        viewModelScope.launch {
            try {
                val (deletedSet, latestRevs) = withContext(Dispatchers.IO) {
                    // Safely back up only a bounded number of small non-binary text files in ONE single JSON write
                    val backupItems = ArrayList<Triple<String, String, String>>()
                    for (rel in pruned) {
                        if (backupItems.size >= MAX_BATCH_DELETE_BACKUPS) break
                        val fileObj = fileRepository.resolveProjectFile(projectId, rel) ?: continue
                        if (fileObj.isFile) {
                            val text = LocalHistoryStore.readSafeBackupText(fileObj) ?: continue
                            backupItems.add(Triple(rel, text, "Pre-Delete"))
                        }
                    }
                    val revs = if (backupItems.isNotEmpty()) {
                        runCatching { localHistoryStore.recordSnapshotsBatch(projectId, backupItems) }.getOrNull()
                    } else null

                    val deleted = fileRepository.deleteFilesOrFolders(projectId, pruned)
                    deleted to revs
                }

                if (latestRevs != null) {
                    _uiState.update { it.copy(localRevisions = latestRevs) }
                }
                refreshTreeAndGit()
                val count = deletedSet.size
                showToast(
                    if (count > 0) "Deleted $count item${if (count == 1) "" else "s"}"
                    else "Could not delete selected items"
                )
            } catch (e: Exception) {
                refreshTreeAndGit()
                showToast("Delete failed: ${e.message ?: "unknown error"}")
            } finally {
                _uiState.update { it.copy(isBusy = false) }
            }
        }
    }

    private fun pruneTreeNodes(nodes: List<FileNode>, deletedPaths: Set<String>): List<FileNode> {
        if (deletedPaths.isEmpty() || nodes.isEmpty()) return nodes
        val out = ArrayList<FileNode>(nodes.size)
        for (node in nodes) {
            if (node.relativePath in deletedPaths) continue
            if (node.isDirectory && node.children.isNotEmpty()) {
                val nextChildren = pruneTreeNodes(node.children, deletedPaths)
                out.add(if (nextChildren === node.children) node else node.copy(children = nextChildren))
            } else {
                out.add(node)
            }
        }
        return out
    }

    fun zipFileItems(paths: List<String>, targetFolderPath: String, archiveName: String) {
        val projectId = _uiState.value.activeProject?.id ?: return
        if (paths.isEmpty()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true) }
            saveAllOpenTabs()
            val zipRel = fileRepository.zipItemsToArchive(projectId, paths, targetFolderPath, archiveName)
            if (targetFolderPath.isNotBlank()) {
                _uiState.update { it.copy(expandedFolders = it.expandedFolders + targetFolderPath) }
            }
            refreshTreeAndGit()
            _uiState.update { it.copy(isBusy = false) }
            showToast(if (zipRel != null) "Created archive $zipRel" else "Could not create ZIP archive")
        }
    }

    fun unzipProjectArchive(zipRelativePath: String, targetFolderPath: String) {
        val projectId = _uiState.value.activeProject?.id ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true) }
            val count = fileRepository.unzipArchive(projectId, zipRelativePath, targetFolderPath)
            if (targetFolderPath.isNotBlank()) {
                _uiState.update { it.copy(expandedFolders = it.expandedFolders + targetFolderPath) }
            }
            refreshTreeAndGit()
            _uiState.update { it.copy(isBusy = false) }
            showToast(
                if (count > 0) "Extracted $count file${if (count == 1) "" else "s"}"
                else "No files extracted from archive"
            )
        }
    }

    fun compareTwoFiles(leftPath: String, rightPath: String) {
        val projectId = _uiState.value.activeProject?.id ?: return
        viewModelScope.launch {
            val openMap = _uiState.value.openTabs.associateBy { it.relativePath }
            val leftText = openMap[leftPath]?.content?.text ?: fileRepository.readFile(projectId, leftPath)
            val rightText = openMap[rightPath]?.content?.text ?: fileRepository.readFile(projectId, rightPath)
            _uiState.update {
                it.copy(
                    overlay = WorkspaceOverlay.FileCompare(
                        leftPath = leftPath,
                        leftContent = leftText,
                        rightPath = rightPath,
                        rightContent = rightText
                    )
                )
            }
        }
    }

    fun loadFileProperties(relativePath: String, onLoaded: (FilePropertiesInfo) -> Unit) {
        val projectId = _uiState.value.activeProject?.id ?: return
        viewModelScope.launch {
            val info = fileRepository.getFileProperties(projectId, relativePath)
            if (info != null) {
                onLoaded(info)
            } else {
                showToast("Could not inspect properties for $relativePath")
            }
        }
    }

    fun importSingleFile(uri: Uri) {
        val projectId = _uiState.value.activeProject?.id ?: return
        viewModelScope.launch {
            val relPath = fileRepository.importSingleFile(projectId, uri)
            if (relPath != null) {
                refreshTreeAndGit()
                openFile(relPath)
                showToast("Imported $relPath")
            } else {
                showToast("Could not import selected file")
            }
        }
    }

    fun importProjectZip(uri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true) }
            try {
                saveAllOpenTabs()
                fileRepository.importProjectZip(uri)
                    .onSuccess { imported ->
                        openProjectInternal(imported)
                        showToast("Imported ZIP project '${imported.name}'")
                    }
                    .onFailure { err ->
                        showToast(err.message ?: "No valid files found in ZIP archive")
                    }
            } catch (ce: kotlinx.coroutines.CancellationException) {
                throw ce
            } catch (t: Throwable) {
                showToast(t.message?.takeIf { it.isNotBlank() } ?: "Failed to import ZIP archive")
            } finally {
                _uiState.update { it.copy(isBusy = false) }
            }
        }
    }

    fun exportProjectZip(uri: Uri) {
        val projectId = _uiState.value.activeProject?.id ?: return
        viewModelScope.launch {
            saveAllOpenTabs()
            val ok = fileRepository.exportProjectZip(projectId, uri)
            showToast(if (ok) "Exported project ZIP successfully" else "ZIP export failed")
        }
    }

    // In-file Find & Replace
    fun toggleFindReplace(show: Boolean? = null) {
        _uiState.update { it.copy(showFindReplace = show ?: !it.showFindReplace) }
    }

    fun updateFindQuery(q: String) = _uiState.update { it.copy(findQuery = q) }
    fun updateReplaceQuery(q: String) = _uiState.update { it.copy(replaceQuery = q) }
    fun toggleFindCaseSensitive() = _uiState.update { it.copy(findCaseSensitive = !it.findCaseSensitive) }
    fun toggleFindRegex() = _uiState.update { it.copy(findUseRegex = !it.findUseRegex) }

    private fun buildInFileFindRegex(state: IdeUiState): Regex? {
        if (state.findQuery.isEmpty()) return null
        val options = if (state.findCaseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE)
        return try {
            if (state.findUseRegex) Regex(state.findQuery, options)
            else Regex(Regex.escape(state.findQuery), options)
        } catch (_: Exception) {
            null
        }
    }

    fun findNextMatch() {
        val state = _uiState.value
        val active = state.activeTab ?: return
        if (state.findQuery.isEmpty()) return
        val regex = buildInFileFindRegex(state) ?: run {
            showToast("Invalid regex pattern")
            return
        }
        val text = active.content.text
        val startFrom = active.content.selection.max.coerceIn(0, text.length)
        val match = regex.find(text, startIndex = startFrom) ?: regex.find(text, startIndex = 0)
        if (match != null && match.range.first <= match.range.last) {
            selectRangeInActiveTab(TextRange(match.range.first, match.range.last + 1))
        } else {
            showToast("No match for '${state.findQuery}'")
        }
    }

    fun findPreviousMatch() {
        val state = _uiState.value
        val active = state.activeTab ?: return
        if (state.findQuery.isEmpty()) return
        val regex = buildInFileFindRegex(state) ?: run {
            showToast("Invalid regex pattern")
            return
        }
        val text = active.content.text
        val cursorMin = active.content.selection.min.coerceIn(0, text.length)
        val allMatches = regex.findAll(text)
            .filter { it.range.first <= it.range.last }
            .toList()
        if (allMatches.isEmpty()) {
            showToast("No match for '${state.findQuery}'")
            return
        }
        val prev = allMatches.lastOrNull { it.range.first < cursorMin } ?: allMatches.last()
        selectRangeInActiveTab(TextRange(prev.range.first, prev.range.last + 1))
    }

    fun replaceCurrentMatch() {
        val state = _uiState.value
        val active = state.activeTab ?: return
        if (state.findQuery.isEmpty()) return
        val regex = buildInFileFindRegex(state) ?: run {
            showToast("Invalid regex pattern")
            return
        }
        val text = active.content.text
        val sel = active.content.selection
        val start = sel.min.coerceIn(0, text.length)
        val end = sel.max.coerceIn(start, text.length)
        val selectedText = text.substring(start, end)
        val isExactMatch = if (state.findUseRegex) {
            val m = regex.matchEntire(selectedText)
            m != null
        } else {
            selectedText.equals(state.findQuery, ignoreCase = !state.findCaseSensitive)
        }
        if (isExactMatch) {
            val replacement = if (state.findUseRegex) {
                runCatching { regex.replace(selectedText, state.replaceQuery) }.getOrDefault(state.replaceQuery)
            } else {
                state.replaceQuery
            }
            val next = text.substring(0, start) + replacement + text.substring(end)
            val newCursor = start + replacement.length
            replaceActiveTabValue(TextFieldValue(next, TextRange(newCursor)))
            findNextMatch()
        } else {
            findNextMatch()
        }
    }

    fun replaceAllInActiveFile() {
        val state = _uiState.value
        val active = state.activeTab ?: return
        if (state.findQuery.isEmpty()) return
        val regex = buildInFileFindRegex(state) ?: run {
            showToast("Invalid regex pattern")
            return
        }
        val count = regex.findAll(active.content.text).count()
        if (count == 0) {
            showToast("No occurrences found")
            return
        }
        val replaced = if (state.findUseRegex) {
            runCatching { regex.replace(active.content.text, state.replaceQuery) }
                .getOrElse { regex.replace(active.content.text, Regex.escapeReplacement(state.replaceQuery)) }
        } else {
            regex.replace(active.content.text, Regex.escapeReplacement(state.replaceQuery))
        }
        replaceActiveTabValue(TextFieldValue(replaced, TextRange(0)))
        showToast("Replaced $count occurrences")
    }

    // Global Project Search & Replace
    fun updateGlobalSearch(
        query: String,
        replace: String? = null,
        caseSensitive: Boolean? = null,
        regex: Boolean? = null,
        wholeWord: Boolean? = null,
        includeGlob: String? = null,
        excludeGlob: String? = null,
        preserveCase: Boolean? = null
    ) {
        _uiState.update { state ->
            state.copy(
                globalSearchQuery = query,
                globalReplaceQuery = replace ?: state.globalReplaceQuery,
                globalSearchCaseSensitive = caseSensitive ?: state.globalSearchCaseSensitive,
                globalSearchRegex = regex ?: state.globalSearchRegex,
                globalSearchWholeWord = wholeWord ?: state.globalSearchWholeWord,
                globalSearchIncludeGlob = includeGlob ?: state.globalSearchIncludeGlob,
                globalSearchExcludeGlob = excludeGlob ?: state.globalSearchExcludeGlob,
                globalReplacePreserveCase = preserveCase ?: state.globalReplacePreserveCase
            )
        }
        runGlobalSearch()
    }

    fun runGlobalSearch() {
        val state = _uiState.value
        val projectId = state.activeProject?.id ?: return
        globalSearchJob?.cancel()
        if (state.globalSearchQuery.isBlank()) {
            _uiState.update { it.copy(globalSearchResults = emptyList()) }
            return
        }
        globalSearchJob = viewModelScope.launch {
            delay(110L)
            val latest = _uiState.value
            saveAllOpenTabs()
            val results = fileRepository.searchInProject(
                projectId = projectId,
                query = latest.globalSearchQuery,
                caseSensitive = latest.globalSearchCaseSensitive,
                useRegex = latest.globalSearchRegex,
                wholeWord = latest.globalSearchWholeWord,
                includeGlob = latest.globalSearchIncludeGlob,
                excludeGlob = latest.globalSearchExcludeGlob
            )
            _uiState.update { it.copy(globalSearchResults = results) }
        }
    }

    fun runGlobalReplace() {
        val state = _uiState.value
        val projectId = state.activeProject?.id ?: return
        viewModelScope.launch {
            saveAllOpenTabs()
            val count = fileRepository.replaceInProject(
                projectId = projectId,
                query = state.globalSearchQuery,
                replacement = state.globalReplaceQuery,
                caseSensitive = state.globalSearchCaseSensitive,
                useRegex = state.globalSearchRegex,
                wholeWord = state.globalSearchWholeWord,
                includeGlob = state.globalSearchIncludeGlob,
                excludeGlob = state.globalSearchExcludeGlob,
                preserveCase = state.globalReplacePreserveCase
            )
            reloadOpenTabsFromDisk()
            runGlobalSearch()
            refreshTreeAndGit()
            showToast("Replaced $count matches across project")
        }
    }

    // Git Operations
    fun refreshGit() {
        val projectId = _uiState.value.activeProject?.id ?: return
        viewModelScope.launch {
            saveAllOpenTabs()
            reloadOpenTabsFromDisk()
            val gitState = gitEngine.loadRepoState(projectId)
            val statusMap = gitState.changes.associate { it.relativePath to it.status }
            val tree = fileRepository.buildFileTree(projectId, statusMap)
            _uiState.update { state ->
                state.copy(
                    gitState = mergeRemoteSyncState(gitState, state.gitState),
                    fileTree = tree
                )
            }
            refreshGitPanelRemoteData()
        }
    }

    /**
     * Called on Lifecycle ON_RESUME so edits, additions, or deletions performed
     * from external file managers are immediately reflected in the explorer, editor tabs, and Git status.
     */
    fun onAppResumed() {
        if (_uiState.value.activeProject == null) return
        viewModelScope.launch {
            reloadOpenTabsFromDisk(preserveDirty = true)
            refreshTreeAndGit()
        }
    }

    fun refreshGitPanelRemoteData() {
        val token = effectiveGitHubToken()
        val gitState = _uiState.value.gitState
        val parsed = GitHubApiClient.parseOwnerRepo(gitState.remoteUrl)
        val branch = _uiState.value.gitHubHub.selectedCommitBranch.ifBlank { gitState.currentBranch }
        viewModelScope.launch {
            try {
                if (token.isNotBlank() && _uiState.value.gitHubHub.myRepos.isEmpty()) {
                    launch { runCatching { loadMyGitHubReposInternal(token) } }
                }
                if (parsed == null) return@launch
                val (owner, repo) = parsed
                _uiState.update { it.copy(gitHubHub = it.gitHubHub.copy(isLoading = true, errorMessage = null)) }
                val currentBranch = gitState.currentBranch
                val branchesJob = launch {
                    runCatching {
                        gitHubApi.listRemoteBranches(owner, repo, token).onSuccess { branches ->
                            _uiState.update { it.copy(gitHubHub = it.gitHubHub.copy(remoteBranches = branches)) }
                        }
                    }
                }
                val activeProjectId = _uiState.value.activeProject?.id
                val remoteHeadJob = launch {
                    runCatching {
                        val remoteSha = if (activeProjectId != null) {
                            gitEngine.fetchRemoteHeadSha(activeProjectId, token).orEmpty()
                        } else {
                            gitHubApi.fetchBranchHeadSha(owner, repo, currentBranch, token).orEmpty()
                        }
                        if (remoteSha.isNotBlank()) {
                            val needsPull = if (activeProjectId != null) {
                                gitEngine.isPullRequired(activeProjectId, remoteSha)
                            } else {
                                val cur = _uiState.value.gitState
                                cur.lastSyncedRemoteSha.isNotBlank() &&
                                    !remoteSha.equals(cur.lastSyncedRemoteSha, ignoreCase = true)
                            }
                            _uiState.update { state ->
                                val cur = state.gitState
                                if (cur.remoteUrl != gitState.remoteUrl || cur.currentBranch != currentBranch) {
                                    return@update state
                                }
                                state.copy(
                                    gitState = cur.copy(
                                        remoteHeadSha = remoteSha,
                                        pullRequired = needsPull
                                    )
                                )
                            }
                        }
                    }
                }
                val commitsJob = launch { runCatching { loadRemoteCommitsInternal(owner, repo, branch, token, page = 1, append = false) } }
                val workflowsJob = launch { runCatching { loadWorkflowsAndRunsInternal(owner, repo, token) } }
                branchesJob.join()
                remoteHeadJob.join()
                commitsJob.join()
                workflowsJob.join()
            } catch (ce: kotlinx.coroutines.CancellationException) {
                throw ce
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        gitHubHub = it.gitHubHub.copy(
                            errorMessage = e.message ?: "Unable to reach GitHub. Check your internet connection."
                        )
                    )
                }
            } finally {
                _uiState.update { it.copy(gitHubHub = it.gitHubHub.copy(isLoading = false)) }
            }
        }
    }

    fun fixGitCliInTerminal() {
        val projectId = _uiState.value.activeProject?.id ?: return
        terminalController.runGitRepairInTermux(projectId)
    }

    fun gitInitRepo(remoteUrl: String = "") {
        val projectId = _uiState.value.activeProject?.id ?: return
        viewModelScope.launch {
            saveAllOpenTabs()
            val gitState = gitEngine.initRepo(projectId, remoteUrl)
            _uiState.update { it.copy(gitState = gitState) }
            refreshTreeAndGit()
            if (remoteUrl.isNotBlank()) refreshGitPanelRemoteData()
            showToast("Initialized Git repository")
        }
    }

    fun gitSetRemote(remoteUrl: String) {
        val projectId = _uiState.value.activeProject?.id ?: return
        val cleaned = remoteUrl.trim()
        viewModelScope.launch {
            val gitState = gitEngine.setRemoteUrl(projectId, cleaned)
            _uiState.update {
                it.copy(
                    gitState = gitState,
                    gitHubHub = it.gitHubHub.copy(
                        remoteBranches = emptyList(),
                        selectedCommitBranch = gitState.currentBranch,
                        remoteCommits = emptyList(),
                        remoteCommitsPage = 1,
                        hasMoreRemoteCommits = false,
                        workflows = emptyList(),
                        workflowRuns = emptyList(),
                        activeRunJobs = emptyList(),
                        activeJobLogs = emptyMap(),
                        runLogsError = null
                    )
                )
            }
            refreshTreeAndGit()
            if (cleaned.isBlank()) {
                showToast("Removed remote origin URL")
            } else {
                showToast("Updated remote origin URL")
                refreshGitPanelRemoteData()
            }
        }
    }

    fun gitToggleStage(relativePath: String) {
        val projectId = _uiState.value.activeProject?.id ?: return
        viewModelScope.launch {
            val gitState = gitEngine.toggleStage(projectId, relativePath)
            _uiState.update { it.copy(gitState = mergeRemoteSyncState(gitState, it.gitState)) }
        }
    }

    fun gitStageAll(stage: Boolean) {
        val projectId = _uiState.value.activeProject?.id ?: return
        viewModelScope.launch {
            val gitState = gitEngine.stageAll(projectId, stage)
            _uiState.update { it.copy(gitState = mergeRemoteSyncState(gitState, it.gitState)) }
        }
    }

    fun gitDiscardChange(change: GitFileChange) {
        val projectId = _uiState.value.activeProject?.id ?: return
        autoSaveJob?.cancel()
        lastAutoHistoryByPath.remove(change.relativePath)
        viewModelScope.launch {
            if (change.newContent.isNotEmpty()) {
                val revs = localHistoryStore.recordSnapshot(projectId, change.relativePath, change.newContent, "Pre-Discard")
                _uiState.update { it.copy(localRevisions = revs) }
            }
            gitEngine.discardChange(projectId, change)
                .onSuccess { gitState ->
                    autoSaveJob?.cancel()
                    reloadOpenTabsFromDisk(preserveDirty = false)
                    _uiState.update { it.copy(gitState = mergeRemoteSyncState(gitState, it.gitState), overlay = WorkspaceOverlay.None) }
                    refreshTreeAndGit()
                    showToast("Discarded changes in ${change.relativePath}")
                }
                .onFailure { err ->
                    showToast(err.message ?: "Could not discard changes in ${change.relativePath}")
                }
        }
    }

    fun gitCommit(message: String) {
        val projectId = _uiState.value.activeProject?.id ?: return
        val author = effectiveAuthorName()
        viewModelScope.launch {
            saveAllOpenTabs()
            gitEngine.commit(projectId, message, author)
                .onSuccess { gitState ->
                    _uiState.update { it.copy(gitState = mergeRemoteSyncState(gitState, it.gitState)) }
                    refreshTreeAndGit()
                    showToast("Committed to ${gitState.currentBranch}")
                }
                .onFailure { showToast(it.message ?: "Commit failed") }
        }
    }

    fun openLocalCommitDiff(commit: GitCommit) {
        val projectId = _uiState.value.activeProject?.id ?: return
        viewModelScope.launch {
            val diffs = gitEngine.getCommitFileDiffs(projectId, commit)
            _uiState.update { it.copy(overlay = WorkspaceOverlay.CommitDiff(commit, diffs)) }
        }
    }

    fun gitRevertCommit(commit: GitCommit) {
        val projectId = _uiState.value.activeProject?.id ?: return
        val author = effectiveAuthorName()
        viewModelScope.launch {
            saveAllOpenTabs()
            gitEngine.revertCommit(projectId, commit, author)
                .onSuccess { gitState ->
                    reloadOpenTabsFromDisk()
                    _uiState.update { it.copy(gitState = mergeRemoteSyncState(gitState, it.gitState), overlay = WorkspaceOverlay.None) }
                    refreshTreeAndGit()
                    showToast("Reverted commit ${commit.hash}")
                }
                .onFailure { showToast(it.message ?: "Revert failed") }
        }
    }

    fun gitResetToCommit(commitHash: String, hard: Boolean) {
        val projectId = _uiState.value.activeProject?.id ?: return
        viewModelScope.launch {
            saveAllOpenTabs()
            gitEngine.resetToCommit(projectId, commitHash, hard)
                .onSuccess { gitState ->
                    if (hard) reloadOpenTabsFromDisk()
                    _uiState.update { it.copy(gitState = mergeRemoteSyncState(gitState, it.gitState), overlay = WorkspaceOverlay.None) }
                    refreshTreeAndGit()
                    showToast(if (hard) "Hard reset to $commitHash" else "Soft reset to $commitHash")
                }
                .onFailure { showToast(it.message ?: "Reset failed") }
        }
    }

    fun gitStashSave(message: String = "") {
        val projectId = _uiState.value.activeProject?.id ?: return
        viewModelScope.launch {
            saveAllOpenTabs()
            gitEngine.stashSave(projectId, message)
                .onSuccess { gitState ->
                    reloadOpenTabsFromDisk()
                    _uiState.update { it.copy(gitState = mergeRemoteSyncState(gitState, it.gitState)) }
                    refreshTreeAndGit()
                    showToast("Stashed working changes")
                }
                .onFailure { showToast(it.message ?: "Stash failed") }
        }
    }

    fun gitStashPop(stashId: String) {
        val projectId = _uiState.value.activeProject?.id ?: return
        viewModelScope.launch {
            gitEngine.stashPop(projectId, stashId)
                .onSuccess { gitState ->
                    reloadOpenTabsFromDisk()
                    _uiState.update { it.copy(gitState = mergeRemoteSyncState(gitState, it.gitState)) }
                    refreshTreeAndGit()
                    showToast("Applied & popped stash")
                }
                .onFailure { showToast(it.message ?: "Stash pop failed") }
        }
    }

    fun gitStashDrop(stashId: String) {
        val projectId = _uiState.value.activeProject?.id ?: return
        viewModelScope.launch {
            val gitState = gitEngine.stashDrop(projectId, stashId)
            _uiState.update { it.copy(gitState = mergeRemoteSyncState(gitState, it.gitState)) }
            showToast("Dropped stash")
        }
    }

    fun gitCreateBranch(branchName: String) {
        val projectId = _uiState.value.activeProject?.id ?: return
        viewModelScope.launch {
            gitEngine.createBranch(projectId, branchName)
                .onSuccess { gitState ->
                    _uiState.update { it.copy(gitState = gitState) }
                    showToast("Switched to new branch '${gitState.currentBranch}'")
                }
                .onFailure { showToast(it.message ?: "Could not create branch") }
        }
    }

    fun gitCheckoutBranch(branchName: String) {
        val projectId = _uiState.value.activeProject?.id ?: return
        viewModelScope.launch {
            saveAllOpenTabs()
            gitEngine.checkoutBranch(projectId, branchName)
                .onSuccess { gitState ->
                    reloadOpenTabsFromDisk()
                    _uiState.update { it.copy(gitState = gitState) }
                    refreshTreeAndGit()
                    refreshGitPanelRemoteData()
                    showToast("Checked out '$branchName'")
                }
                .onFailure { showToast(it.message ?: "Checkout failed") }
        }
    }

    fun gitMergeBranch(sourceBranch: String) {
        val projectId = _uiState.value.activeProject?.id ?: return
        val author = effectiveAuthorName()
        viewModelScope.launch {
            saveAllOpenTabs()
            gitEngine.mergeBranch(projectId, sourceBranch, author)
                .onSuccess { gitState ->
                    reloadOpenTabsFromDisk()
                    _uiState.update { it.copy(gitState = mergeRemoteSyncState(gitState, it.gitState)) }
                    refreshTreeAndGit()
                    showToast("Merged '$sourceBranch' into ${gitState.currentBranch}")
                }
                .onFailure { showToast(it.message ?: "Merge failed") }
        }
    }

    fun gitDeleteBranch(branchName: String) {
        val projectId = _uiState.value.activeProject?.id ?: return
        viewModelScope.launch {
            gitEngine.deleteBranch(projectId, branchName)
                .onSuccess { gitState ->
                    _uiState.update { it.copy(gitState = mergeRemoteSyncState(gitState, it.gitState)) }
                    refreshTreeAndGit()
                    showToast("Deleted branch '$branchName'")
                }
                .onFailure { showToast(it.message ?: "Delete branch failed") }
        }
    }

    fun gitCheckoutRemoteBranch(remoteBranch: String) {
        val projectId = _uiState.value.activeProject?.id ?: return
        val token = effectiveGitHubToken()
        val author = effectiveAuthorName()
        viewModelScope.launch {
            saveAllOpenTabs()
            _uiState.update { it.copy(gitState = it.gitState.copy(isSyncing = true)) }
            gitEngine.checkoutRemoteBranch(projectId, remoteBranch, token, author)
                .onSuccess { gitState ->
                    reloadOpenTabsFromDisk()
                    _uiState.update {
                        it.copy(
                            gitState = gitState.copy(isSyncing = false),
                            gitHubHub = it.gitHubHub.copy(selectedCommitBranch = remoteBranch)
                        )
                    }
                    refreshTreeAndGit()
                    loadRemoteCommits(remoteBranch)
                    showToast("Checked out origin/$remoteBranch")
                }
                .onFailure { err ->
                    _uiState.update { it.copy(gitState = it.gitState.copy(isSyncing = false)) }
                    showToast(err.message ?: "Failed to checkout origin/$remoteBranch")
                }
        }
    }

    fun gitCloneRepository(repoUrl: String, branch: String, tokenOverride: String = "") {
        val current = _uiState.value.cloneProgress
        if (current != null && current.isActive && activeCloneJob?.isActive == true) {
            _uiState.update { it.copy(cloneProgress = it.cloneProgress?.copy(isHidden = false)) }
            showToast("Already cloning ${current.repoName}")
            return
        }

        val appCtx = getApplication<Application>()
        val parsed = GitHubApiClient.parseOwnerRepo(repoUrl)
        val displayRepo = parsed?.let { "${it.first}/${it.second}" }
            ?: repoUrl.trim().substringAfterLast('/').removeSuffix(".git").ifBlank { "Repository" }
        val displayBranch = branch.trim().ifBlank { "default" }
        val effectiveToken = effectiveGitHubToken(tokenOverride)
        val author = effectiveAuthorName()

        val initialState = CloneProgressState(
            isActive = true,
            isHidden = false,
            repoName = displayRepo,
            repoUrl = repoUrl.trim(),
            branch = displayBranch,
            tokenOverride = tokenOverride,
            stage = CloneStage.CONNECTING,
            stageLabel = "Connecting to $displayRepo...",
            percent = 2,
            indeterminate = true
        )
        _uiState.update { it.copy(cloneProgress = initialState) }
        GitCloneNotificationHelper.showProgress(
            context = appCtx,
            repoName = displayRepo,
            branch = displayBranch,
            stageLabel = initialState.stageLabel,
            percent = 2,
            indeterminate = true,
            bytesDownloaded = 0L,
            totalBytes = -1L,
            extractedFiles = 0,
            totalFiles = 0
        )

        activeCloneJob = viewModelScope.launch {
            var lastEmitMs = 0L
            var lastStage = CloneStage.CONNECTING
            try {
                val result = gitEngine.cloneRemoteRepository(
                    repoUrl = repoUrl,
                    branch = branch,
                    token = effectiveToken,
                    authorName = author
                ) { update ->
                    val now = System.currentTimeMillis()
                    val isImportant = update.stage != lastStage || update.percent >= 100
                    if (!isImportant && now - lastEmitMs < 110L) return@cloneRemoteRepository
                    lastEmitMs = now
                    lastStage = update.stage

                    _uiState.update { state ->
                        val prev = state.cloneProgress ?: initialState
                        state.copy(
                            cloneProgress = prev.copy(
                                isActive = update.stage != CloneStage.COMPLETED && update.stage != CloneStage.FAILED,
                                stage = update.stage,
                                stageLabel = update.stageLabel,
                                percent = update.percent,
                                indeterminate = update.indeterminate,
                                bytesDownloaded = if (update.bytesDownloaded > 0L) update.bytesDownloaded else prev.bytesDownloaded,
                                totalBytes = if (update.totalBytes > 0L) update.totalBytes else prev.totalBytes,
                                extractedFiles = update.extractedFiles,
                                totalFiles = update.totalFiles,
                                currentFile = update.currentFile,
                                errorMessage = null
                            )
                        )
                    }

                    if (update.stage != CloneStage.COMPLETED && update.stage != CloneStage.FAILED) {
                        val snap = _uiState.value.cloneProgress
                        GitCloneNotificationHelper.showProgress(
                            context = appCtx,
                            repoName = displayRepo,
                            branch = snap?.branch ?: displayBranch,
                            stageLabel = update.stageLabel,
                            percent = update.percent,
                            indeterminate = update.indeterminate,
                            bytesDownloaded = snap?.bytesDownloaded ?: update.bytesDownloaded,
                            totalBytes = snap?.totalBytes ?: update.totalBytes,
                            extractedFiles = update.extractedFiles,
                            totalFiles = update.totalFiles
                        )
                    }
                }

                result
                    .onSuccess { cloneResult ->
                        val projects = fileRepository.listProjects()
                        val cloned = projects.firstOrNull { it.id == cloneResult.projectId }
                            ?: fileRepository.getProjectInfo(cloneResult.projectId)
                        if (cloned != null) openProjectInternal(cloned)

                        GitCloneNotificationHelper.showCompleted(
                            context = appCtx,
                            repoName = cloneResult.repoName,
                            branch = cloneResult.branch,
                            fileCount = cloneResult.fileCount
                        )

                        val wasHidden = _uiState.value.cloneProgress?.isHidden == true
                        if (wasHidden) {
                            _uiState.update { it.copy(cloneProgress = null) }
                        } else {
                            _uiState.update { state ->
                                val prev = state.cloneProgress ?: initialState
                                state.copy(
                                    cloneProgress = prev.copy(
                                        isActive = false,
                                        branch = cloneResult.branch,
                                        stage = CloneStage.COMPLETED,
                                        stageLabel = "Cloned ${cloneResult.fileCount} files from ${cloneResult.branch}",
                                        percent = 100,
                                        indeterminate = false,
                                        extractedFiles = cloneResult.fileCount,
                                        totalFiles = cloneResult.fileCount,
                                        currentFile = "",
                                        errorMessage = null
                                    )
                                )
                            }
                        }
                        showToast("Cloned ${cloneResult.repoName} (${cloneResult.fileCount} files)")
                    }
                    .onFailure { err ->
                        val msg = err.message ?: "Clone failed"
                        GitCloneNotificationHelper.showFailed(appCtx, displayRepo, msg)
                        val wasHidden = _uiState.value.cloneProgress?.isHidden == true
                        _uiState.update { state ->
                            val prev = state.cloneProgress ?: initialState
                            state.copy(
                                cloneProgress = if (wasHidden) null else prev.copy(
                                    isActive = false,
                                    stage = CloneStage.FAILED,
                                    stageLabel = "Clone failed",
                                    indeterminate = false,
                                    errorMessage = msg
                                )
                            )
                        }
                        showToast(msg)
                    }
            } catch (_: kotlinx.coroutines.CancellationException) {
                GitCloneNotificationHelper.cancel(appCtx)
                _uiState.update { it.copy(cloneProgress = null) }
                showToast("Clone cancelled")
            } finally {
                activeCloneJob = null
            }
        }
    }

    fun hideCloneProgress() {
        val cur = _uiState.value.cloneProgress ?: return
        if (!cur.isActive) {
            _uiState.update { it.copy(cloneProgress = null) }
            return
        }
        _uiState.update { it.copy(cloneProgress = cur.copy(isHidden = true)) }
        GitCloneNotificationHelper.showProgress(
            context = getApplication(),
            repoName = cur.repoName,
            branch = cur.branch,
            stageLabel = cur.stageLabel,
            percent = cur.percent,
            indeterminate = cur.indeterminate,
            bytesDownloaded = cur.bytesDownloaded,
            totalBytes = cur.totalBytes,
            extractedFiles = cur.extractedFiles,
            totalFiles = cur.totalFiles
        )
        showToast("Cloning in background — check notification bar")
    }

    fun showCloneProgress() {
        val cur = _uiState.value.cloneProgress ?: return
        _uiState.update { it.copy(cloneProgress = cur.copy(isHidden = false)) }
    }

    fun cancelClone() {
        activeCloneJob?.cancel()
        activeCloneJob = null
        GitCloneNotificationHelper.cancel(getApplication())
        _uiState.update { it.copy(cloneProgress = null) }
    }

    fun dismissCloneProgress() {
        val cur = _uiState.value.cloneProgress ?: return
        if (cur.isActive) {
            hideCloneProgress()
        } else {
            _uiState.update { it.copy(cloneProgress = null) }
        }
    }

    fun retryFailedClone() {
        val cur = _uiState.value.cloneProgress ?: return
        val url = cur.repoUrl
        val branch = if (cur.branch == "default") "" else cur.branch
        val tokenOverride = cur.tokenOverride
        _uiState.update { it.copy(cloneProgress = null) }
        gitCloneRepository(url, branch, tokenOverride)
    }

    fun gitPullRemote(fastForwardOnly: Boolean = false) {
        val projectId = _uiState.value.activeProject?.id ?: return
        val token = effectiveGitHubToken()
        val author = effectiveAuthorName()
        viewModelScope.launch {
            saveAllOpenTabs()
            _uiState.update {
                it.copy(
                    gitState = it.gitState.copy(
                        isSyncing = true,
                        syncProgress = null,
                        syncStatusText = "Connecting to remote..."
                    )
                )
            }
            gitEngine.pullFromRemote(
                projectId = projectId,
                token = token,
                authorName = author,
                fastForwardOnly = fastForwardOnly,
                onProgress = { progress, status ->
                    _uiState.update {
                        it.copy(
                            gitState = it.gitState.copy(
                                isSyncing = true,
                                syncProgress = progress,
                                syncStatusText = status
                            )
                        )
                    }
                }
            )
                .onSuccess { gitState ->
                    reloadOpenTabsFromDisk()
                    _uiState.update {
                        it.copy(
                            gitState = gitState.copy(
                                isSyncing = false,
                                syncProgress = null,
                                syncStatusText = "",
                                remoteHeadSha = gitState.lastSyncedRemoteSha,
                                pullRequired = false
                            )
                        )
                    }
                    refreshTreeAndGit()
                    showToast(gitState.lastSyncMessage ?: if (fastForwardOnly) "Fast-forwarded" else "Pulled latest changes")
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            gitState = it.gitState.copy(
                                isSyncing = false,
                                syncProgress = null,
                                syncStatusText = ""
                            )
                        )
                    }
                    showToast(err.message ?: "Pull failed")
                }
        }
    }

    fun gitPushRemote(commitMessage: String = "Push from RonIDE", force: Boolean = false) {
        val projectId = _uiState.value.activeProject?.id ?: return
        val token = effectiveGitHubToken()
        viewModelScope.launch {
            saveAllOpenTabs()
            _uiState.update {
                it.copy(
                    gitState = it.gitState.copy(
                        isSyncing = true,
                        syncProgress = 0.02f,
                        syncStatusText = "Preparing push..."
                    )
                )
            }
            gitEngine.pushToRemote(
                projectId = projectId,
                token = token,
                commitMessage = commitMessage,
                force = force,
                onProgress = { progress, status ->
                    _uiState.update {
                        it.copy(
                            gitState = it.gitState.copy(
                                isSyncing = true,
                                syncProgress = progress,
                                syncStatusText = status
                            )
                        )
                    }
                }
            )
                .onSuccess { msg ->
                    val refreshed = gitEngine.loadRepoState(projectId)
                    _uiState.update {
                        it.copy(
                            gitState = refreshed.copy(
                                isSyncing = false,
                                syncProgress = null,
                                syncStatusText = "",
                                lastSyncMessage = msg,
                                remoteHeadSha = refreshed.lastSyncedRemoteSha,
                                pullRequired = false
                            )
                        )
                    }
                    showToast(msg)
                }
                .onFailure { err ->
                    val msg = err.message ?: "Push failed"
                    val needsPull = msg.contains("pull required", ignoreCase = true) ||
                        msg.contains("non-fast-forward", ignoreCase = true)
                    _uiState.update {
                        it.copy(
                            gitState = it.gitState.copy(
                                isSyncing = false,
                                syncProgress = null,
                                syncStatusText = "",
                                pullRequired = needsPull
                            )
                        )
                    }
                    showToast(msg)
                }
        }
    }

    // Multiple GitHub Accounts & GitHub Studio Hub
    fun openGitHubHub() {
        openGitHubHubTab(-1)
    }

    fun openGitHubReleases() {
        openGitHubHubTab(6)
    }

    fun openGitHubHubTab(initialTab: Int) {
        _uiState.update {
            it.copy(
                gitHubHub = it.gitHubHub.copy(initialTab = initialTab),
                overlay = WorkspaceOverlay.GitHubHub
            )
        }
        refreshGitHubHubAll()
    }

    fun addGitHubAccount(token: String, label: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(gitHubHub = it.gitHubHub.copy(isLoading = true, errorMessage = null)) }
            gitHubApi.verifyAccount(token, label)
                .onSuccess { account ->
                    val existing = _uiState.value.gitHubHub.accounts.filterNot {
                        it.username.equals(account.username, ignoreCase = true)
                    }
                    val updated = listOf(account) + existing
                    settingsRepository.saveGitHubAccounts(updated)
                    settingsRepository.setActiveGitHubAccountId(account.id)
                    settingsRepository.updateSettings {
                        it.copy(gitAuthorName = account.displayName, gitAuthorEmail = account.email)
                    }
                    _uiState.update {
                        it.copy(gitHubHub = it.gitHubHub.copy(accounts = updated, activeAccountId = account.id, isLoading = false))
                    }
                    showToast("Signed in as @${account.username}")
                    refreshGitHubHubAll()
                }
                .onFailure { err ->
                    _uiState.update { it.copy(gitHubHub = it.gitHubHub.copy(isLoading = false, errorMessage = err.message)) }
                    showToast(err.message ?: "Account verification failed")
                }
        }
    }

    fun selectGitHubAccount(accountId: String) {
        viewModelScope.launch {
            val acc = _uiState.value.gitHubHub.accounts.firstOrNull { it.id == accountId } ?: return@launch
            settingsRepository.setActiveGitHubAccountId(accountId)
            settingsRepository.updateSettings {
                it.copy(gitAuthorName = acc.displayName, gitAuthorEmail = acc.email)
            }
            _uiState.update { it.copy(gitHubHub = it.gitHubHub.copy(activeAccountId = accountId)) }
            showToast("Switched active GitHub account to @${acc.username}")
            refreshGitHubHubAll()
        }
    }

    fun removeGitHubAccount(accountId: String) {
        viewModelScope.launch {
            val remaining = _uiState.value.gitHubHub.accounts.filterNot { it.id == accountId }
            settingsRepository.saveGitHubAccounts(remaining)
            val nextActive = if (_uiState.value.gitHubHub.activeAccountId == accountId) remaining.firstOrNull()?.id else _uiState.value.gitHubHub.activeAccountId
            settingsRepository.setActiveGitHubAccountId(nextActive)
            _uiState.update { it.copy(gitHubHub = it.gitHubHub.copy(accounts = remaining, activeAccountId = nextActive)) }
            showToast("Removed GitHub account")
        }
    }

    fun refreshGitHubHubAll() {
        val token = effectiveGitHubToken()
        val parsed = GitHubApiClient.parseOwnerRepo(_uiState.value.gitState.remoteUrl)
        val branch = _uiState.value.gitHubHub.selectedCommitBranch.ifBlank { _uiState.value.gitState.currentBranch }
        viewModelScope.launch {
            _uiState.update { it.copy(gitHubHub = it.gitHubHub.copy(isLoading = true, errorMessage = null)) }
            if (token.isNotBlank()) {
                launch { loadMyGitHubReposInternal(token) }
                launch { loadGistsInternal(token) }
            }
            if (parsed != null) {
                val (owner, repo) = parsed
                launch {
                    gitHubApi.listRemoteBranches(owner, repo, token).onSuccess { branches ->
                        _uiState.update { it.copy(gitHubHub = it.gitHubHub.copy(remoteBranches = branches)) }
                    }
                }
                launch { loadRemoteCommitsInternal(owner, repo, branch, token) }
                launch { loadPullRequestsInternal(owner, repo, _uiState.value.gitHubHub.prFilter, token) }
                launch { loadWorkflowsAndRunsInternal(owner, repo, token) }
                launch { loadIssuesInternal(owner, repo, _uiState.value.gitHubHub.issueFilter, token) }
                launch { loadReleasesInternal(owner, repo, token) }
            }
            delay(350)
            _uiState.update { it.copy(gitHubHub = it.gitHubHub.copy(isLoading = false)) }
        }
    }

    private suspend fun loadMyGitHubReposInternal(token: String) {
        gitHubApi.listMyRepos(token)
            .onSuccess { repos -> _uiState.update { it.copy(gitHubHub = it.gitHubHub.copy(myRepos = repos)) } }
            .onFailure { err -> _uiState.update { it.copy(gitHubHub = it.gitHubHub.copy(errorMessage = err.message)) } }
    }

    private suspend fun loadRemoteCommitsInternal(
        owner: String,
        repo: String,
        branch: String,
        token: String,
        page: Int = 1,
        append: Boolean = false
    ) {
        val perPage = 50
        gitHubApi.listRemoteCommits(owner, repo, branch, token, page = page, perPage = perPage)
            .onSuccess { commits ->
                _uiState.update { state ->
                    val merged = if (append) {
                        (state.gitHubHub.remoteCommits + commits).distinctBy { it.sha }
                    } else {
                        commits
                    }
                    state.copy(
                        gitHubHub = state.gitHubHub.copy(
                            remoteCommits = merged,
                            selectedCommitBranch = branch,
                            remoteCommitsPage = page,
                            hasMoreRemoteCommits = commits.size >= perPage
                        )
                    )
                }
            }
            .onFailure { err ->
                _uiState.update { it.copy(gitHubHub = it.gitHubHub.copy(errorMessage = err.message)) }
            }
    }

    private suspend fun loadPullRequestsInternal(owner: String, repo: String, state: String, token: String) {
        gitHubApi.listPullRequests(owner, repo, state, token)
            .onSuccess { prs -> _uiState.update { it.copy(gitHubHub = it.gitHubHub.copy(pullRequests = prs, prFilter = state)) } }
    }

    private suspend fun loadWorkflowsAndRunsInternal(owner: String, repo: String, token: String) {
        gitHubApi.listWorkflows(owner, repo, token).onSuccess { wfs ->
            _uiState.update { it.copy(gitHubHub = it.gitHubHub.copy(workflows = wfs)) }
        }
        gitHubApi.listWorkflowRuns(owner, repo, token).onSuccess { runs ->
            _uiState.update { it.copy(gitHubHub = it.gitHubHub.copy(workflowRuns = runs)) }
        }
    }

    private suspend fun loadIssuesInternal(owner: String, repo: String, state: String, token: String) {
        gitHubApi.listIssues(owner, repo, state, token).onSuccess { list ->
            _uiState.update { it.copy(gitHubHub = it.gitHubHub.copy(issues = list, issueFilter = state)) }
        }
    }

    private suspend fun loadReleasesInternal(owner: String, repo: String, token: String) {
        gitHubApi.listReleases(owner, repo, token).onSuccess { list ->
            _uiState.update { it.copy(gitHubHub = it.gitHubHub.copy(releases = list)) }
        }
    }

    private suspend fun loadGistsInternal(token: String) {
        gitHubApi.listGists(token).onSuccess { list ->
            _uiState.update { it.copy(gitHubHub = it.gitHubHub.copy(gists = list)) }
        }
    }

    fun loadMyGitHubRepos() {
        val token = effectiveGitHubToken()
        viewModelScope.launch {
            _uiState.update { it.copy(gitHubHub = it.gitHubHub.copy(isLoading = true)) }
            loadMyGitHubReposInternal(token)
            _uiState.update { it.copy(gitHubHub = it.gitHubHub.copy(isLoading = false)) }
        }
    }

    fun createGitHubRepo(name: String, description: String, isPrivate: Boolean, linkAndPush: Boolean) {
        val token = effectiveGitHubToken()
        val projectId = _uiState.value.activeProject?.id
        viewModelScope.launch {
            _uiState.update { it.copy(gitHubHub = it.gitHubHub.copy(isLoading = true)) }
            gitHubApi.createRepository(token, name, description, isPrivate, autoInit = !linkAndPush)
                .onSuccess { created ->
                    showToast("Created GitHub repo ${created.fullName}")
                    loadMyGitHubReposInternal(token)
                    if (linkAndPush && projectId != null) {
                        saveAllOpenTabs()
                        val state = gitEngine.setRemoteUrl(projectId, created.htmlUrl, "")
                        _uiState.update { it.copy(gitState = state) }
                        gitEngine.pushToRemote(projectId, token, "Initial push from RonIDE", force = false)
                            .onSuccess { msg -> showToast(msg) }
                            .onFailure { err -> showToast(err.message ?: "Repo created, push failed") }
                        refreshTreeAndGit()
                        refreshGitPanelRemoteData()
                    }
                }
                .onFailure { err -> showToast(err.message ?: "Create repository failed") }
            _uiState.update { it.copy(gitHubHub = it.gitHubHub.copy(isLoading = false)) }
        }
    }

    fun forkCurrentRemoteRepo() {
        val token = effectiveGitHubToken()
        val parsed = GitHubApiClient.parseOwnerRepo(_uiState.value.gitState.remoteUrl)
        if (parsed == null) {
            showToast("Link a GitHub remote repository first")
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(gitHubHub = it.gitHubHub.copy(isLoading = true)) }
            gitHubApi.forkRepository(token, parsed.first, parsed.second)
                .onSuccess { forked ->
                    showToast("Forked to ${forked.fullName}")
                    loadMyGitHubReposInternal(token)
                }
                .onFailure { err -> showToast(err.message ?: "Fork failed") }
            _uiState.update { it.copy(gitHubHub = it.gitHubHub.copy(isLoading = false)) }
        }
    }

    fun loadPullRequests(state: String) {
        val parsed = GitHubApiClient.parseOwnerRepo(_uiState.value.gitState.remoteUrl) ?: return
        val token = effectiveGitHubToken()
        viewModelScope.launch {
            _uiState.update { it.copy(gitHubHub = it.gitHubHub.copy(isLoading = true, prFilter = state)) }
            loadPullRequestsInternal(parsed.first, parsed.second, state, token)
            _uiState.update { it.copy(gitHubHub = it.gitHubHub.copy(isLoading = false)) }
        }
    }

    fun createPullRequest(title: String, body: String, head: String, base: String, draft: Boolean) {
        val parsed = GitHubApiClient.parseOwnerRepo(_uiState.value.gitState.remoteUrl)
        if (parsed == null) {
            showToast("Link a GitHub remote repository first")
            return
        }
        val token = effectiveGitHubToken()
        viewModelScope.launch {
            _uiState.update { it.copy(gitHubHub = it.gitHubHub.copy(isLoading = true)) }
            gitHubApi.createPullRequest(parsed.first, parsed.second, title, body, head, base, draft, token)
                .onSuccess { pr ->
                    showToast("Created PR #${pr.number}: ${pr.title}")
                    loadPullRequestsInternal(parsed.first, parsed.second, _uiState.value.gitHubHub.prFilter, token)
                }
                .onFailure { err -> showToast(err.message ?: "Failed to create PR") }
            _uiState.update { it.copy(gitHubHub = it.gitHubHub.copy(isLoading = false)) }
        }
    }

    fun openPullRequestDiff(pr: GitHubPullRequest) {
        val parsed = GitHubApiClient.parseOwnerRepo(_uiState.value.gitState.remoteUrl) ?: return
        val token = effectiveGitHubToken()
        viewModelScope.launch {
            _uiState.update { it.copy(gitHubHub = it.gitHubHub.copy(isLoading = true)) }
            gitHubApi.getPullRequestFiles(parsed.first, parsed.second, pr.number, token)
                .onSuccess { files ->
                    _uiState.update {
                        it.copy(
                            gitHubHub = it.gitHubHub.copy(isLoading = false),
                            overlay = WorkspaceOverlay.PatchDiff(
                                title = "PR #${pr.number}: ${pr.title}",
                                subtitle = "${pr.headBranch} -> ${pr.baseBranch} • ${files.size} file(s)",
                                files = files,
                                returnToHub = true
                            )
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(gitHubHub = it.gitHubHub.copy(isLoading = false)) }
                    showToast(err.message ?: "Could not fetch PR diff")
                }
        }
    }

    fun mergePullRequest(pr: GitHubPullRequest, method: GitHubMergeMethod) {
        val parsed = GitHubApiClient.parseOwnerRepo(_uiState.value.gitState.remoteUrl) ?: return
        val token = effectiveGitHubToken()
        viewModelScope.launch {
            _uiState.update { it.copy(gitHubHub = it.gitHubHub.copy(isLoading = true)) }
            gitHubApi.mergePullRequest(parsed.first, parsed.second, pr.number, method, pr.title, token)
                .onSuccess { msg ->
                    showToast(msg)
                    loadPullRequestsInternal(parsed.first, parsed.second, _uiState.value.gitHubHub.prFilter, token)
                }
                .onFailure { err -> showToast(err.message ?: "Merge failed") }
            _uiState.update { it.copy(gitHubHub = it.gitHubHub.copy(isLoading = false)) }
        }
    }

    fun togglePullRequestState(pr: GitHubPullRequest) {
        val parsed = GitHubApiClient.parseOwnerRepo(_uiState.value.gitState.remoteUrl) ?: return
        val token = effectiveGitHubToken()
        val nextState = if (pr.state == "open") "closed" else "open"
        viewModelScope.launch {
            _uiState.update { it.copy(gitHubHub = it.gitHubHub.copy(isLoading = true)) }
            gitHubApi.updatePullRequestState(parsed.first, parsed.second, pr.number, nextState, token)
                .onSuccess {
                    showToast("PR #${pr.number} marked $nextState")
                    loadPullRequestsInternal(parsed.first, parsed.second, _uiState.value.gitHubHub.prFilter, token)
                }
                .onFailure { err -> showToast(err.message ?: "Failed to update PR") }
            _uiState.update { it.copy(gitHubHub = it.gitHubHub.copy(isLoading = false)) }
        }
    }

    fun loadRemoteCommits(branch: String? = null) {
        val parsed = GitHubApiClient.parseOwnerRepo(_uiState.value.gitState.remoteUrl) ?: return
        val token = effectiveGitHubToken()
        val targetBranch = branch ?: _uiState.value.gitHubHub.selectedCommitBranch.ifBlank { _uiState.value.gitState.currentBranch }
        viewModelScope.launch {
            _uiState.update { it.copy(gitHubHub = it.gitHubHub.copy(isLoading = true)) }
            loadRemoteCommitsInternal(parsed.first, parsed.second, targetBranch, token, page = 1, append = false)
            _uiState.update { it.copy(gitHubHub = it.gitHubHub.copy(isLoading = false)) }
        }
    }

    fun loadMoreRemoteCommits() {
        val parsed = GitHubApiClient.parseOwnerRepo(_uiState.value.gitState.remoteUrl) ?: return
        val hub = _uiState.value.gitHubHub
        if (hub.isLoadingMoreCommits || !hub.hasMoreRemoteCommits) return
        val token = effectiveGitHubToken()
        val targetBranch = hub.selectedCommitBranch.ifBlank { _uiState.value.gitState.currentBranch }
        val nextPage = hub.remoteCommitsPage + 1
        viewModelScope.launch {
            _uiState.update { it.copy(gitHubHub = it.gitHubHub.copy(isLoadingMoreCommits = true)) }
            loadRemoteCommitsInternal(parsed.first, parsed.second, targetBranch, token, page = nextPage, append = true)
            _uiState.update { it.copy(gitHubHub = it.gitHubHub.copy(isLoadingMoreCommits = false)) }
        }
    }

    fun openRemoteCommitDiff(commit: GitHubRemoteCommit, returnToHub: Boolean = false) {
        val parsed = GitHubApiClient.parseOwnerRepo(_uiState.value.gitState.remoteUrl) ?: return
        val token = effectiveGitHubToken()
        viewModelScope.launch {
            _uiState.update { it.copy(gitHubHub = it.gitHubHub.copy(isLoading = true)) }
            gitHubApi.getRemoteCommitFiles(parsed.first, parsed.second, commit.sha, token)
                .onSuccess { files ->
                    _uiState.update {
                        it.copy(
                            gitHubHub = it.gitHubHub.copy(isLoading = false),
                            overlay = WorkspaceOverlay.PatchDiff(
                                title = "${commit.shortSha}: ${commit.message}",
                                subtitle = "${commit.author} • ${commit.date} • ${files.size} file(s)",
                                files = files,
                                returnToHub = returnToHub
                            )
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(gitHubHub = it.gitHubHub.copy(isLoading = false)) }
                    showToast(err.message ?: "Could not load commit diff")
                }
        }
    }

    fun loadWorkflowsAndRuns() {
        val parsed = GitHubApiClient.parseOwnerRepo(_uiState.value.gitState.remoteUrl) ?: return
        val token = effectiveGitHubToken()
        viewModelScope.launch {
            _uiState.update { it.copy(gitHubHub = it.gitHubHub.copy(isLoading = true)) }
            loadWorkflowsAndRunsInternal(parsed.first, parsed.second, token)
            _uiState.update { it.copy(gitHubHub = it.gitHubHub.copy(isLoading = false)) }
        }
    }

    fun openWorkflowRunLogs(run: GitHubWorkflowRun, returnToHub: Boolean = false) {
        _uiState.update {
            it.copy(
                overlay = WorkspaceOverlay.WorkflowRunLogs(run = run, returnToHub = returnToHub),
                gitHubHub = it.gitHubHub.copy(
                    activeRunJobs = emptyList(),
                    activeJobLogs = emptyMap(),
                    loadingJobLogIds = emptySet(),
                    isLoadingRunJobs = true,
                    runLogsError = null
                )
            )
        }
        refreshWorkflowRunJobs(run.id)
    }

    fun refreshWorkflowRunJobs(runId: Long) {
        val parsed = GitHubApiClient.parseOwnerRepo(_uiState.value.gitState.remoteUrl) ?: return
        val token = effectiveGitHubToken()
        viewModelScope.launch {
            _uiState.update { it.copy(gitHubHub = it.gitHubHub.copy(isLoadingRunJobs = true, runLogsError = null)) }
            gitHubApi.listWorkflowRunJobs(parsed.first, parsed.second, runId, token)
                .onSuccess { jobs ->
                    _uiState.update {
                        it.copy(
                            gitHubHub = it.gitHubHub.copy(
                                activeRunJobs = jobs,
                                isLoadingRunJobs = false,
                                runLogsError = null
                            )
                        )
                    }
                    // Prioritize failed job logs first, else first job
                    val autoJob = jobs.firstOrNull { it.conclusion == "failure" } ?: jobs.firstOrNull()
                    if (autoJob != null) {
                        loadWorkflowJobLogs(autoJob.id, force = false)
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            gitHubHub = it.gitHubHub.copy(
                                isLoadingRunJobs = false,
                                runLogsError = err.message ?: "Failed to load workflow jobs"
                            )
                        )
                    }
                }
        }
    }

    fun loadWorkflowJobLogs(jobId: Long, force: Boolean = false) {
        val parsed = GitHubApiClient.parseOwnerRepo(_uiState.value.gitState.remoteUrl) ?: return
        val hub = _uiState.value.gitHubHub
        if (!force && (jobId in hub.activeJobLogs || jobId in hub.loadingJobLogIds)) return
        val token = effectiveGitHubToken()
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    gitHubHub = it.gitHubHub.copy(
                        loadingJobLogIds = it.gitHubHub.loadingJobLogIds + jobId,
                        runLogsError = null
                    )
                )
            }
            gitHubApi.getWorkflowJobLogs(parsed.first, parsed.second, jobId, token)
                .onSuccess { logText ->
                    _uiState.update {
                        it.copy(
                            gitHubHub = it.gitHubHub.copy(
                                activeJobLogs = it.gitHubHub.activeJobLogs + (jobId to logText),
                                loadingJobLogIds = it.gitHubHub.loadingJobLogIds - jobId
                            )
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            gitHubHub = it.gitHubHub.copy(
                                activeJobLogs = it.gitHubHub.activeJobLogs + (jobId to "Error loading logs: ${err.message ?: "Unknown error"}"),
                                loadingJobLogIds = it.gitHubHub.loadingJobLogIds - jobId
                            )
                        )
                    }
                }
        }
    }

    fun dispatchWorkflow(workflowId: Long) {
        val parsed = GitHubApiClient.parseOwnerRepo(_uiState.value.gitState.remoteUrl) ?: return
        val token = effectiveGitHubToken()
        val ref = _uiState.value.gitState.currentBranch
        viewModelScope.launch {
            _uiState.update { it.copy(gitHubHub = it.gitHubHub.copy(isLoading = true)) }
            gitHubApi.dispatchWorkflow(parsed.first, parsed.second, workflowId, ref, token)
                .onSuccess { msg ->
                    showToast(msg)
                    delay(900)
                    loadWorkflowsAndRunsInternal(parsed.first, parsed.second, token)
                }
                .onFailure { err -> showToast(err.message ?: "Workflow dispatch failed") }
            _uiState.update { it.copy(gitHubHub = it.gitHubHub.copy(isLoading = false)) }
        }
    }

    fun rerunWorkflow(runId: Long) {
        val parsed = GitHubApiClient.parseOwnerRepo(_uiState.value.gitState.remoteUrl) ?: return
        val token = effectiveGitHubToken()
        viewModelScope.launch {
            gitHubApi.rerunWorkflowRun(parsed.first, parsed.second, runId, token)
                .onSuccess { msg ->
                    showToast(msg)
                    loadWorkflowsAndRunsInternal(parsed.first, parsed.second, token)
                }
                .onFailure { err -> showToast(err.message ?: "Re-run failed") }
        }
    }

    fun cancelWorkflow(runId: Long) {
        val parsed = GitHubApiClient.parseOwnerRepo(_uiState.value.gitState.remoteUrl) ?: return
        val token = effectiveGitHubToken()
        viewModelScope.launch {
            gitHubApi.cancelWorkflowRun(parsed.first, parsed.second, runId, token)
                .onSuccess { msg ->
                    showToast(msg)
                    loadWorkflowsAndRunsInternal(parsed.first, parsed.second, token)
                }
                .onFailure { err -> showToast(err.message ?: "Cancel failed") }
        }
    }

    fun createWorkflowTemplateFile(template: WorkflowTemplateItem) {
        val projectId = _uiState.value.activeProject?.id ?: return
        viewModelScope.launch {
            fileRepository.writeFile(projectId, template.filePath, template.yamlContent)
            val revs = localHistoryStore.recordSnapshot(projectId, template.filePath, template.yamlContent, "Workflow Created")
            _uiState.update { it.copy(localRevisions = revs, expandedFolders = it.expandedFolders + ".github" + ".github/workflows") }
            refreshTreeAndGit()
            openFile(template.filePath)
            showToast("Created ${template.filePath}")
        }
    }

    fun loadIssues(state: String) {
        val parsed = GitHubApiClient.parseOwnerRepo(_uiState.value.gitState.remoteUrl) ?: return
        val token = effectiveGitHubToken()
        viewModelScope.launch {
            _uiState.update { it.copy(gitHubHub = it.gitHubHub.copy(isLoading = true, issueFilter = state)) }
            loadIssuesInternal(parsed.first, parsed.second, state, token)
            _uiState.update { it.copy(gitHubHub = it.gitHubHub.copy(isLoading = false)) }
        }
    }

    fun createIssue(title: String, body: String) {
        val parsed = GitHubApiClient.parseOwnerRepo(_uiState.value.gitState.remoteUrl) ?: return
        val token = effectiveGitHubToken()
        viewModelScope.launch {
            _uiState.update { it.copy(gitHubHub = it.gitHubHub.copy(isLoading = true)) }
            gitHubApi.createIssue(parsed.first, parsed.second, title, body, token)
                .onSuccess { issue ->
                    showToast("Created Issue #${issue.number}")
                    loadIssuesInternal(parsed.first, parsed.second, _uiState.value.gitHubHub.issueFilter, token)
                }
                .onFailure { err -> showToast(err.message ?: "Failed to create issue") }
            _uiState.update { it.copy(gitHubHub = it.gitHubHub.copy(isLoading = false)) }
        }
    }

    fun toggleIssueState(issue: GitHubIssue) {
        val parsed = GitHubApiClient.parseOwnerRepo(_uiState.value.gitState.remoteUrl) ?: return
        val token = effectiveGitHubToken()
        val next = if (issue.state == "open") "closed" else "open"
        viewModelScope.launch {
            gitHubApi.updateIssueState(parsed.first, parsed.second, issue.number, next, token)
                .onSuccess {
                    showToast("Issue #${issue.number} marked $next")
                    loadIssuesInternal(parsed.first, parsed.second, _uiState.value.gitHubHub.issueFilter, token)
                }
                .onFailure { err -> showToast(err.message ?: "Failed to update issue") }
        }
    }

    fun commentOnIssue(issueNumber: Int, comment: String) {
        val parsed = GitHubApiClient.parseOwnerRepo(_uiState.value.gitState.remoteUrl) ?: return
        val token = effectiveGitHubToken()
        viewModelScope.launch {
            gitHubApi.commentOnIssue(parsed.first, parsed.second, issueNumber, comment, token)
                .onSuccess {
                    showToast("Posted comment on #$issueNumber")
                    loadIssuesInternal(parsed.first, parsed.second, _uiState.value.gitHubHub.issueFilter, token)
                }
                .onFailure { err -> showToast(err.message ?: "Comment failed") }
        }
    }

    fun loadReleases() {
        val parsed = GitHubApiClient.parseOwnerRepo(_uiState.value.gitState.remoteUrl) ?: return
        val token = effectiveGitHubToken()
        viewModelScope.launch {
            _uiState.update { it.copy(gitHubHub = it.gitHubHub.copy(isLoading = true)) }
            loadReleasesInternal(parsed.first, parsed.second, token)
            _uiState.update { it.copy(gitHubHub = it.gitHubHub.copy(isLoading = false)) }
        }
    }

    fun createRelease(
        tag: String,
        title: String,
        notes: String,
        draft: Boolean,
        prerelease: Boolean,
        targetBranch: String
    ) {
        val parsed = GitHubApiClient.parseOwnerRepo(_uiState.value.gitState.remoteUrl) ?: return
        val token = effectiveGitHubToken()
        val branch = targetBranch.ifBlank { _uiState.value.gitState.currentBranch }
        viewModelScope.launch {
            _uiState.update { it.copy(gitHubHub = it.gitHubHub.copy(isLoading = true)) }
            gitHubApi.createRelease(
                owner = parsed.first,
                repo = parsed.second,
                tagName = tag,
                name = title,
                body = notes,
                draft = draft,
                prerelease = prerelease,
                targetBranch = branch,
                generateReleaseNotes = false,
                token = token
            )
                .onSuccess { rel ->
                    val verb = if (rel.isDraft) "Saved draft release" else "Published release"
                    showToast("$verb ${rel.tagName}")
                    loadReleasesInternal(parsed.first, parsed.second, token)
                }
                .onFailure { err -> showToast(err.message ?: "Release creation failed") }
            _uiState.update { it.copy(gitHubHub = it.gitHubHub.copy(isLoading = false)) }
        }
    }

    fun updateRelease(
        releaseId: Long,
        tag: String,
        title: String,
        notes: String,
        draft: Boolean,
        prerelease: Boolean,
        targetBranch: String
    ) {
        val parsed = GitHubApiClient.parseOwnerRepo(_uiState.value.gitState.remoteUrl) ?: return
        val token = effectiveGitHubToken()
        viewModelScope.launch {
            _uiState.update { it.copy(gitHubHub = it.gitHubHub.copy(isLoading = true)) }
            gitHubApi.updateRelease(
                owner = parsed.first,
                repo = parsed.second,
                releaseId = releaseId,
                tagName = tag,
                name = title,
                body = notes,
                draft = draft,
                prerelease = prerelease,
                targetBranch = targetBranch,
                token = token
            )
                .onSuccess { rel ->
                    showToast("Updated release ${rel.tagName}")
                    loadReleasesInternal(parsed.first, parsed.second, token)
                }
                .onFailure { err -> showToast(err.message ?: "Failed to update release") }
            _uiState.update { it.copy(gitHubHub = it.gitHubHub.copy(isLoading = false)) }
        }
    }

    fun publishDraftRelease(release: GitHubRelease) {
        updateRelease(
            releaseId = release.id,
            tag = release.tagName,
            title = release.name,
            notes = release.body,
            draft = false,
            prerelease = release.isPrerelease,
            targetBranch = release.targetCommitish.ifBlank { _uiState.value.gitState.currentBranch }
        )
    }

    fun deleteRelease(releaseId: Long) {
        val parsed = GitHubApiClient.parseOwnerRepo(_uiState.value.gitState.remoteUrl) ?: return
        val token = effectiveGitHubToken()
        viewModelScope.launch {
            _uiState.update { it.copy(gitHubHub = it.gitHubHub.copy(isLoading = true)) }
            gitHubApi.deleteRelease(parsed.first, parsed.second, releaseId, token)
                .onSuccess {
                    showToast("Deleted GitHub release")
                    loadReleasesInternal(parsed.first, parsed.second, token)
                }
                .onFailure { err -> showToast(err.message ?: "Delete release failed") }
            _uiState.update { it.copy(gitHubHub = it.gitHubHub.copy(isLoading = false)) }
        }
    }

    fun generateReleaseNotes(
        tagName: String,
        targetBranch: String,
        onResult: (String, String) -> Unit
    ) {
        val parsed = GitHubApiClient.parseOwnerRepo(_uiState.value.gitState.remoteUrl)
        if (parsed == null) {
            onResult("", "")
            showToast("Link a GitHub repository first")
            return
        }
        val token = effectiveGitHubToken()
        viewModelScope.launch {
            gitHubApi.generateReleaseNotes(parsed.first, parsed.second, tagName, targetBranch, token)
                .onSuccess { (genName, genBody) ->
                    onResult(genName, genBody)
                    showToast("Generated release notes for $tagName")
                }
                .onFailure { err ->
                    onResult("", "")
                    showToast(err.message ?: "Could not auto-generate release notes")
                }
        }
    }

    fun uploadReleaseAsset(release: GitHubRelease, uri: Uri) {
        val parsed = GitHubApiClient.parseOwnerRepo(_uiState.value.gitState.remoteUrl) ?: return
        val token = effectiveGitHubToken()
        val resolver = getApplication<Application>().contentResolver
        viewModelScope.launch {
            _uiState.update { it.copy(gitHubHub = it.gitHubHub.copy(uploadingReleaseId = release.id)) }
            val prepared = withContext(Dispatchers.IO) {
                runCatching {
                    var fileName = "release-asset.bin"
                    var fileSize = -1L
                    resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                            val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                            if (nameIdx >= 0 && !cursor.isNull(nameIdx)) {
                                fileName = cursor.getString(nameIdx).ifBlank { fileName }
                            }
                            if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                                fileSize = cursor.getLong(sizeIdx)
                            }
                        }
                    }
                    if (fileSize > 60L * 1024L * 1024L) {
                        error("Asset exceeds 60 MB upload limit")
                    }
                    val mime = resolver.getType(uri).orEmpty().ifBlank { "application/octet-stream" }
                    val bytes = resolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: error("Could not read selected file")
                    if (bytes.size > 60 * 1024 * 1024) {
                        error("Asset exceeds 60 MB upload limit")
                    }
                    Triple(fileName, mime, bytes)
                }
            }
            prepared
                .onSuccess { (fileName, mime, bytes) ->
                    gitHubApi.uploadReleaseAsset(release.uploadUrl, fileName, mime, bytes, token)
                        .onSuccess { asset ->
                            showToast("Uploaded ${asset.name}")
                            loadReleasesInternal(parsed.first, parsed.second, token)
                        }
                        .onFailure { err -> showToast(err.message ?: "Asset upload failed") }
                }
                .onFailure { err ->
                    showToast(err.message ?: "Failed to read file for upload")
                }
            _uiState.update { it.copy(gitHubHub = it.gitHubHub.copy(uploadingReleaseId = null)) }
        }
    }

    fun deleteReleaseAsset(assetId: Long) {
        val parsed = GitHubApiClient.parseOwnerRepo(_uiState.value.gitState.remoteUrl) ?: return
        val token = effectiveGitHubToken()
        viewModelScope.launch {
            _uiState.update { it.copy(gitHubHub = it.gitHubHub.copy(isLoading = true)) }
            gitHubApi.deleteReleaseAsset(parsed.first, parsed.second, assetId, token)
                .onSuccess {
                    showToast("Deleted release asset")
                    loadReleasesInternal(parsed.first, parsed.second, token)
                }
                .onFailure { err -> showToast(err.message ?: "Failed to delete asset") }
            _uiState.update { it.copy(gitHubHub = it.gitHubHub.copy(isLoading = false)) }
        }
    }

    fun loadGists() {
        val token = effectiveGitHubToken()
        viewModelScope.launch {
            _uiState.update { it.copy(gitHubHub = it.gitHubHub.copy(isLoading = true)) }
            loadGistsInternal(token)
            _uiState.update { it.copy(gitHubHub = it.gitHubHub.copy(isLoading = false)) }
        }
    }

    fun publishActiveFileAsGist(description: String, isPublic: Boolean) {
        val active = _uiState.value.activeTab
        if (active == null) {
            showToast("Open a file in the editor first to publish as Gist")
            return
        }
        val token = effectiveGitHubToken()
        viewModelScope.launch {
            _uiState.update { it.copy(gitHubHub = it.gitHubHub.copy(isLoading = true)) }
            gitHubApi.createGist(token, description, active.name, active.content.text, isPublic)
                .onSuccess { gist ->
                    showToast("Published ${if (gist.isPublic) "Public" else "Secret"} Gist for ${active.name}")
                    loadGistsInternal(token)
                }
                .onFailure { err -> showToast(err.message ?: "Gist creation failed") }
            _uiState.update { it.copy(gitHubHub = it.gitHubHub.copy(isLoading = false)) }
        }
    }

    // Local File History System
    fun openLocalHistory() {
        val projectId = _uiState.value.activeProject?.id ?: return
        viewModelScope.launch {
            val revs = localHistoryStore.listRevisions(projectId)
            _uiState.update { it.copy(localRevisions = revs, overlay = WorkspaceOverlay.LocalHistory) }
        }
    }

    fun createManualSnapshot(label: String = "Manual Snapshot") {
        val projectId = _uiState.value.activeProject?.id ?: return
        val active = _uiState.value.activeTab
        if (active == null) {
            showToast("Open a file to save a snapshot")
            return
        }
        viewModelScope.launch {
            val revs = localHistoryStore.recordSnapshot(projectId, active.relativePath, active.content.text, label.ifBlank { "Manual Snapshot" })
            _uiState.update { it.copy(localRevisions = revs) }
            showToast("Saved local snapshot for ${active.name}")
        }
    }

    fun inspectLocalRevisionDiff(revision: LocalFileRevision) {
        val projectId = _uiState.value.activeProject?.id ?: return
        viewModelScope.launch {
            val currentTab = _uiState.value.openTabs.firstOrNull { it.relativePath == revision.relativePath }
            val currentContent = currentTab?.content?.text ?: fileRepository.readFile(projectId, revision.relativePath)
            _uiState.update { it.copy(overlay = WorkspaceOverlay.RevisionDiff(revision, currentContent)) }
        }
    }

    fun restoreLocalRevision(revision: LocalFileRevision) {
        val projectId = _uiState.value.activeProject?.id ?: return
        viewModelScope.launch {
            val currentContent = fileRepository.readFile(projectId, revision.relativePath)
            if (currentContent.isNotEmpty() && currentContent != revision.content) {
                localHistoryStore.recordSnapshot(projectId, revision.relativePath, currentContent, "Pre-Restore Backup")
            }
            fileRepository.writeFile(projectId, revision.relativePath, revision.content)
            reloadOpenTabsFromDisk()
            val revs = localHistoryStore.listRevisions(projectId)
            _uiState.update { it.copy(localRevisions = revs, overlay = WorkspaceOverlay.None) }
            openFile(revision.relativePath)
            refreshTreeAndGit()
            showToast("Restored ${revision.relativePath} from '${revision.label}'")
        }
    }

    fun deleteLocalRevision(revisionId: String) {
        val projectId = _uiState.value.activeProject?.id ?: return
        viewModelScope.launch {
            val revs = localHistoryStore.deleteRevision(projectId, revisionId)
            _uiState.update { it.copy(localRevisions = revs) }
            showToast("Deleted history snapshot")
        }
    }

    fun clearLocalHistory() {
        val projectId = _uiState.value.activeProject?.id ?: return
        viewModelScope.launch {
            val revs = localHistoryStore.clearHistory(projectId)
            _uiState.update { it.copy(localRevisions = revs) }
            showToast("Cleared local file history")
        }
    }

    // Snippets
    fun addCustomSnippet(prefix: String, title: String, language: CodeLanguage, body: String) {
        viewModelScope.launch {
            val snippet = CodeSnippet(
                id = UUID.randomUUID().toString(),
                prefix = prefix.trim(),
                title = title.trim().ifEmpty { prefix.trim() },
                language = language,
                body = body,
                isCustom = true
            )
            val updated = listOf(snippet) + _uiState.value.customSnippets
            settingsRepository.saveCustomSnippets(updated)
            showToast("Saved snippet '${snippet.prefix}'")
        }
    }

    fun deleteCustomSnippet(snippetId: String) {
        viewModelScope.launch {
            val updated = _uiState.value.customSnippets.filterNot { it.id == snippetId }
            settingsRepository.saveCustomSnippets(updated)
            showToast("Deleted snippet")
        }
    }

    fun insertSnippet(snippet: CodeSnippet) {
        insertSymbol(snippet.body)
        showToast("Inserted '${snippet.title}'")
    }

    // Preview, Console, Diff, Settings, Command Palette
    fun launchPreview(specificRelativePath: String? = null) {
        val state = _uiState.value
        val projectId = state.activeProject?.id ?: return
        viewModelScope.launch {
            if (state.settings.autoSaveOnPreview) saveAllOpenTabs()
            val allFiles = fileRepository.listAllRelativeFiles(projectId)
            val activePath = specificRelativePath ?: state.activeTabPath
            val entry = when {
                activePath != null && (activePath.endsWith(".html", true) || activePath.endsWith(".htm", true) ||
                    activePath.endsWith(".md", true) || activePath.endsWith(".svg", true)) -> activePath
                allFiles.any { it.equals("index.html", true) } -> allFiles.first { it.equals("index.html", true) }
                allFiles.any { it.endsWith(".html", true) } -> allFiles.first { it.endsWith(".html", true) }
                activePath != null -> activePath
                else -> allFiles.firstOrNull() ?: "index.html"
            }

            val isHtmlOrWeb = entry.endsWith(".html", true) || entry.endsWith(".htm", true) || entry.endsWith(".svg", true)
            if (state.settings.openHtmlPreviewInBrowser && isHtmlOrWeb) {
                runCatching {
                    val projectDir = fileRepository.getProjectDir(projectId)
                    val url = withContext(Dispatchers.IO) {
                        LocalPreviewServer.startAndBuildUrl(
                            rootDir = projectDir,
                            entryRelativePath = entry,
                            preferredPort = state.settings.previewServerPort
                        )
                    }
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    getApplication<Application>().startActivity(intent)
                    showToast("Serving preview at $url")
                }.onFailure { err ->
                    showToast("Failed to open browser preview: ${err.message}")
                    _uiState.update { it.copy(overlay = WorkspaceOverlay.Preview(entry), consoleLogs = emptyList()) }
                }
                return@launch
            }

            _uiState.update { it.copy(overlay = WorkspaceOverlay.Preview(entry), consoleLogs = emptyList()) }
        }
    }

    fun smartRunActiveFile() {
        val active = _uiState.value.activeTab
        if (active != null && TermuxRuntimeRegistry.isDirectlyRunnableInTermux(active.language)) {
            runActiveCodeFile()
        } else {
            launchPreview()
        }
    }

    fun toggleBottomTerminal(forceOpen: Boolean? = null, paneTab: Int? = null) {
        val projectId = _uiState.value.activeProject?.id ?: return
        terminalController.toggleBottomPanel(projectId, forceOpen, paneTab)
    }

    fun resizeBottomTerminalBy(deltaDp: Float) {
        val next = _uiState.value.terminal.bottomPanelHeightDp + deltaDp
        terminalController.setBottomPanelHeight(next)
    }

    fun setTerminalPaneTab(tab: Int) = terminalController.setActivePaneTab(tab)

    fun openTerminal(initialTab: Int = 0, autoRunActiveFile: Boolean = false) {
        val projectId = _uiState.value.activeProject?.id ?: return
        viewModelScope.launch {
            if (_uiState.value.settings.autoSaveOnPreview) saveAllOpenTabs()
            terminalController.ensureDefaultSession(projectId)
            terminalController.runFirstOpenAptUpgradeIfNeeded(projectId)
            val safeTab = if (initialTab == 1 && !_uiState.value.settings.enableCloudFallbackRunner) 0 else initialTab
            terminalController.setActivePaneTab(safeTab)
            _uiState.update {
                it.copy(
                    overlay = WorkspaceOverlay.Terminal(safeTab, autoRunActiveFile),
                    terminal = it.terminal.copy(isBottomPanelOpen = false)
                )
            }
            if (autoRunActiveFile) {
                runActiveCodeFile()
            }
        }
    }

    fun switchTerminalToBottomSplit() {
        val projectId = _uiState.value.activeProject?.id ?: return
        val tab = _uiState.value.terminal.activePaneTab
        _uiState.update { it.copy(overlay = WorkspaceOverlay.None) }
        terminalController.toggleBottomPanel(projectId, forceOpen = true, paneTab = tab)
    }

    fun createTerminalSession() {
        val projectId = _uiState.value.activeProject?.id ?: return
        terminalController.createSession(projectId)
    }

    fun selectTerminalSession(sessionId: String) = terminalController.selectSession(sessionId)

    fun restartActiveTerminalSession() {
        val projectId = _uiState.value.activeProject?.id ?: return
        terminalController.restartActiveSession(projectId)
    }

    fun closeTerminalSession(sessionId: String) =
        terminalController.closeSession(sessionId, _uiState.value.activeProject?.id)

    fun clearTerminalSession() = terminalController.sessionManager.clearActiveScreen()
    fun updateRunnerStdin(stdin: String) = terminalController.updateRunnerStdin(stdin)

    fun refreshInstalledTermuxPackages() = terminalController.syncTermuxRepoCatalog(forceRefresh = true)

    fun dismissMissingRuntimePrompt() = terminalController.dismissMissingRuntimePrompt()

    fun installTermuxPackage(
        pkg: TermuxExtensionPkg,
        openPanel: Boolean = true,
        runAfterRelativePath: String? = null
    ) {
        val projectId = _uiState.value.activeProject?.id ?: return
        terminalController.installPackageInTermux(pkg, projectId, openPanel, runAfterRelativePath)
    }

    fun uninstallTermuxPackage(pkg: TermuxExtensionPkg) {
        val projectId = _uiState.value.activeProject?.id ?: return
        terminalController.uninstallPackageInTermux(pkg, projectId)
    }

    fun installCustomTermuxPackage(rawPackageNames: String) {
        val projectId = _uiState.value.activeProject?.id ?: return
        terminalController.installCustomPackageInTermux(rawPackageNames, projectId)
    }

    fun runTermuxPkgUpdate() {
        val projectId = _uiState.value.activeProject?.id ?: return
        terminalController.runPkgUpdateInTermux(projectId)
    }

    fun runActiveCodeFile(languageOverride: CodeLanguage? = null) {
        val projectId = _uiState.value.activeProject?.id ?: return
        val active = _uiState.value.activeTab
        if (active == null) {
            showToast("Open a code file first, or install a language in Extensions")
            return
        }
        viewModelScope.launch {
            saveAllOpenTabs()
            terminalController.runFileInTermuxOrPrompt(
                language = languageOverride ?: active.language,
                fileName = active.name,
                relativePath = active.relativePath,
                projectId = projectId
            )
        }
    }

    fun runActiveFileInCloudFallback(enableSettingFirst: Boolean = false) {
        val projectId = _uiState.value.activeProject?.id ?: return
        val active = _uiState.value.activeTab ?: return
        viewModelScope.launch {
            saveAllOpenTabs()
            if (enableSettingFirst && !_uiState.value.settings.enableCloudFallbackRunner) {
                settingsRepository.updateSettings { it.copy(enableCloudFallbackRunner = true) }
                _uiState.update { it.copy(settings = it.settings.copy(enableCloudFallbackRunner = true)) }
            }
            terminalController.runCodeFileInCloudFallback(
                language = active.language,
                fileName = active.name,
                code = active.content.text,
                projectId = projectId
            )
        }
    }

    fun createStarterCodeFile(spec: RunnerRuntimeSpec) {
        val projectId = _uiState.value.activeProject?.id ?: return
        terminalController.createStarterScript(projectId, spec)
    }

    fun openX11Display(displayNumber: Int? = null) {
        terminalController.openX11Display(displayNumber)
    }

    fun createNewX11Display() {
        terminalController.createNewX11Display()
    }

    fun selectX11Display(displayNumber: Int) {
        terminalController.selectX11Display(displayNumber)
    }

    fun closeX11Display(displayNumber: Int) {
        terminalController.closeX11Display(displayNumber)
    }

    fun resizeX11Display(displayNumber: Int, width: Int, height: Int) {
        terminalController.resizeX11Display(displayNumber, width, height)
    }

    fun installTigerVnc() {
        val projectId = _uiState.value.activeProject?.id ?: return
        terminalController.installTigerVncInTermux(projectId)
    }

    fun reconnectX11Display(displayNumber: Int) {
        terminalController.reconnectX11Display(displayNumber)
    }

    fun runCommandOnX11Display(displayNumber: Int, command: String) {
        val projectId = _uiState.value.activeProject?.id ?: return
        terminalController.runCommandOnX11Display(displayNumber, command, projectId)
    }

    override fun onCleared() {
        super.onCleared()
        terminalController.onCleared()
    }

    fun openDiffViewer(change: GitFileChange) {
        val projectId = _uiState.value.activeProject?.id
        val needsLoad = projectId != null &&
            ((change.status != GitFileStatus.ADDED && change.oldContent.isEmpty()) ||
                (change.status != GitFileStatus.DELETED && change.newContent.isEmpty()))
        _uiState.update { it.copy(overlay = WorkspaceOverlay.DiffViewer(change)) }
        if (needsLoad) {
            viewModelScope.launch {
                val hydrated = gitEngine.loadChangeContents(projectId, change)
                _uiState.update { state ->
                    val current = state.overlay as? WorkspaceOverlay.DiffViewer
                    if (current != null && current.change.relativePath == change.relativePath) {
                        state.copy(overlay = WorkspaceOverlay.DiffViewer(hydrated))
                    } else state
                }
            }
        }
    }

    fun openSettings() {
        _uiState.update { it.copy(overlay = WorkspaceOverlay.Settings) }
    }

    fun openCredits() {
        _uiState.update { it.copy(overlay = WorkspaceOverlay.Credits) }
    }

    fun checkForAppUpdates() {
        if (_uiState.value.appUpdateState is UpdateCheckState.Checking) return
        _uiState.update { it.copy(appUpdateState = UpdateCheckState.Checking) }
        viewModelScope.launch {
            val result = AppUpdateChecker.checkForUpdates(BuildConfig.VERSION_NAME)
            _uiState.update { it.copy(appUpdateState = result) }
        }
    }

    fun closeOverlay() {
        _uiState.update { it.copy(overlay = WorkspaceOverlay.None) }
    }

    fun setCommandPaletteVisible(visible: Boolean) {
        _uiState.update { it.copy(showCommandPalette = visible) }
    }

    fun appendConsoleLog(level: ConsoleLevel, message: String) {
        val time = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        val entry = ConsoleEntry(consoleIdSeq++, level, message, time)
        _uiState.update { state ->
            state.copy(consoleLogs = (state.consoleLogs + entry).takeLast(200))
        }
    }

    fun clearConsoleLogs() {
        _uiState.update { it.copy(consoleLogs = emptyList()) }
    }

    fun updateSettings(transform: (EditorSettings) -> EditorSettings) {
        viewModelScope.launch { settingsRepository.updateSettings(transform) }
    }

    fun resetSettingsToDefaults() {
        viewModelScope.launch {
            settingsRepository.resetSettingsToDefaults()
            showToast("Settings restored to defaults")
        }
    }

    fun autoSaveIfEnabled() {
        if (_uiState.value.settings.autoSaveOnBackground) {
            viewModelScope.launch { saveAllOpenTabs() }
        }
    }

    fun moveCursorToLine(lineNumber: Int) {
        val active = _uiState.value.activeTab ?: return
        val offset = lineOffset(active.content.text, lineNumber)
        selectRangeInActiveTab(TextRange(offset))
    }

    fun consumeStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    private fun showToast(message: String) {
        _uiState.update { it.copy(statusMessage = message) }
    }

    private fun replaceActiveTabValue(value: TextFieldValue) {
        val active = _uiState.value.activeTab ?: return
        val updatedTab = active.copy(
            content = value,
            undoStack = (active.undoStack + active.content).takeLast(DevicePerformanceProfile.maxUndoHistory),
            redoStack = emptyList()
        )
        _uiState.update { state ->
            state.copy(
                openTabs = state.openTabs.map { if (it.relativePath == active.relativePath) updatedTab else it },
                completions = emptyList()
            )
        }
        scheduleDiagnostics(value.text, active.language)
        scheduleAutoSave()
    }

    private fun selectRangeInActiveTab(range: TextRange) {
        val active = _uiState.value.activeTab ?: return
        _uiState.update { state ->
            state.copy(
                openTabs = state.openTabs.map {
                    if (it.relativePath == active.relativePath) it.copy(content = it.content.copy(selection = range))
                    else it
                }
            )
        }
    }

    private suspend fun reloadOpenTabsFromDisk(preserveDirty: Boolean = false) {
        val projectId = _uiState.value.activeProject?.id ?: return
        val currentTabs = _uiState.value.openTabs
        val updatedTabs = withContext(Dispatchers.IO) {
            currentTabs.mapNotNull { tab ->
                val file = fileRepository.resolveProjectFile(projectId, tab.relativePath)
                if (file != null && file.exists()) {
                    if (tab.isBinary) {
                        tab.copy(absolutePath = file.absolutePath, fileSizeBytes = file.length())
                    } else if (preserveDirty && tab.isDirty) {
                        tab
                    } else {
                        val diskText = runCatching { file.readText() }.getOrNull() ?: return@mapNotNull null
                        if (diskText == tab.savedContent && !tab.isDirty) {
                            tab
                        } else {
                            tab.copy(
                                content = TextFieldValue(diskText, TextRange(0)),
                                savedContent = diskText,
                                undoStack = emptyList(),
                                redoStack = emptyList()
                            )
                        }
                    }
                } else null
            }
        }
        _uiState.update { state ->
            state.copy(
                openTabs = updatedTabs,
                activeTabPath = if (updatedTabs.any { it.relativePath == state.activeTabPath }) state.activeTabPath else updatedTabs.lastOrNull()?.relativePath
            )
        }
    }

    private fun mergeRemoteSyncState(fresh: GitRepoState, previous: GitRepoState): GitRepoState {
        if (fresh.remoteUrl.isBlank() || fresh.remoteUrl != previous.remoteUrl || fresh.currentBranch != previous.currentBranch) {
            return fresh
        }
        val remoteSha = previous.remoteHeadSha
        val pullReq = when {
            remoteSha.isBlank() -> false
            fresh.lastSyncedRemoteSha.isBlank() -> false
            remoteSha.equals(fresh.lastSyncedRemoteSha, ignoreCase = true) -> false
            else -> previous.pullRequired
        }
        return fresh.copy(remoteHeadSha = remoteSha, pullRequired = pullReq)
    }

    private fun scheduleAutoSave() {
        if (!_uiState.value.settings.autoSaveAlways) return
        autoSaveJob?.cancel()
        autoSaveJob = viewModelScope.launch {
            delay(900L)
            if (!_uiState.value.settings.autoSaveAlways) return@launch
            val projectId = _uiState.value.activeProject?.id ?: return@launch
            val dirtyTabs = _uiState.value.openTabs.filter { it.isDirty && !it.isBinary }
            if (dirtyTabs.isEmpty()) return@launch
            val savedMap = mutableMapOf<String, String>()
            var latestRevs = _uiState.value.localRevisions
            var revsUpdated = false
            val now = System.currentTimeMillis()
            withContext(Dispatchers.IO) {
                for (tab in dirtyTabs) {
                    val text = tab.content.text
                    fileRepository.writeFile(projectId, tab.relativePath, text)
                    savedMap[tab.relativePath] = text
                    val lastHist = lastAutoHistoryByPath[tab.relativePath] ?: 0L
                    if (now - lastHist >= 30_000L) {
                        latestRevs = localHistoryStore.recordSnapshot(projectId, tab.relativePath, text, "Auto-Save")
                        lastAutoHistoryByPath[tab.relativePath] = now
                        revsUpdated = true
                    }
                }
            }
            if (savedMap.isNotEmpty()) {
                _uiState.update { state ->
                    if (state.activeProject?.id != projectId) return@update state
                    state.copy(
                        localRevisions = if (revsUpdated) latestRevs else state.localRevisions,
                        openTabs = state.openTabs.map { tab ->
                            val written = savedMap[tab.relativePath]
                            if (written != null && tab.content.text == written) {
                                tab.copy(savedContent = written)
                            } else tab
                        }
                    )
                }
                refreshTreeAndGit()
            }
        }
    }

    private suspend fun refreshTreeAndGit() {
        val projectId = _uiState.value.activeProject?.id ?: return
        val gitState = gitEngine.loadRepoState(projectId)
        val statusMap = gitState.changes.associate { it.relativePath to it.status }
        val tree = fileRepository.buildFileTree(projectId, statusMap)
        val projects = fileRepository.listProjects()
        _uiState.update { state ->
            state.copy(
                projects = projects,
                activeProject = projects.firstOrNull { it.id == projectId } ?: state.activeProject,
                fileTree = tree,
                gitState = mergeRemoteSyncState(gitState, state.gitState)
            )
        }
    }

    private fun scheduleCompletions(
        text: String,
        cursorPos: Int,
        language: CodeLanguage,
        customSnippets: List<CodeSnippet>
    ) {
        completionsJob?.cancel()
        if (text.length > DevicePerformanceProfile.maxDiagnosticsChars) {
            _uiState.update { if (it.completions.isEmpty()) it else it.copy(completions = emptyList()) }
            return
        }
        completionsJob = viewModelScope.launch {
            delay(if (DevicePerformanceProfile.isLowEndDevice) 55L else 30L)
            val items = withContext(Dispatchers.Default) {
                EmmetAndCompletion.getCompletions(
                    text = text,
                    cursorPos = cursorPos,
                    language = language,
                    customSnippets = customSnippets
                )
            }
            _uiState.update { it.copy(completions = items) }
        }
    }

    private fun scheduleDiagnostics(code: String, language: CodeLanguage) {
        diagnosticsJob?.cancel()
        if (code.length > DevicePerformanceProfile.maxDiagnosticsChars) {
            _uiState.update { if (it.diagnostics.isEmpty()) it else it.copy(diagnostics = emptyList()) }
            return
        }
        diagnosticsJob = viewModelScope.launch {
            delay(DevicePerformanceProfile.diagnosticsDebounceMs)
            val issues = withContext(Dispatchers.Default) {
                EmmetAndCompletion.analyzeDiagnostics(code, language)
            }
            _uiState.update { it.copy(diagnostics = issues) }
        }
    }

    private fun lineOffset(text: String, targetLine: Int): Int {
        if (targetLine <= 1) return 0
        var line = 1
        text.forEachIndexed { idx, c ->
            if (c == '\n') {
                line++
                if (line == targetLine) return (idx + 1).coerceAtMost(text.length)
            }
        }
        return text.length
    }

    companion object {
        private const val MAX_BATCH_DELETE_BACKUPS = 25
    }
}
