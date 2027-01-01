package com.ronide.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CompareArrows
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.automirrored.rounded.NoteAdd
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.CheckBoxOutlineBlank
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.FileCopy
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Preview
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material.icons.rounded.UnfoldLess
import androidx.compose.material.icons.rounded.Workspaces
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.painterResource
import com.ronide.R
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ronide.data.model.CodeLanguage
import com.ronide.data.model.CodeSnippet
import com.ronide.data.model.DrawerTab
import com.ronide.data.model.FileClipboardMode
import com.ronide.data.model.FileClipboardState
import com.ronide.data.model.FileNode
import com.ronide.data.model.FilePropertiesInfo
import com.ronide.data.model.GitCommit
import com.ronide.data.model.GitFileChange
import com.ronide.data.model.GitFileStatus
import com.ronide.data.model.GitHubAccount
import com.ronide.data.model.GitHubRemoteCommit
import com.ronide.data.model.GitHubWorkflowRun
import com.ronide.data.model.GitRepoState
import com.ronide.data.model.ProjectInfo
import com.ronide.data.model.ProjectTemplate
import com.ronide.data.model.SearchMatch
import com.ronide.data.templates.WorkflowTemplateItem
import com.ronide.data.terminal.RunnerRuntimeSpec
import com.ronide.data.terminal.TermuxExtensionPkg
import com.ronide.ui.theme.IdeThemes
import com.ronide.ui.theme.LocalSyntaxPalette
import com.ronide.ui.viewmodel.GitHubHubState
import com.ronide.ui.viewmodel.TerminalUiState

@Immutable
data class DrawerWorkspaceSnapshot(
    val drawerTab: DrawerTab,
    val activeProject: ProjectInfo?,
    val projects: List<ProjectInfo>,
    val fileTree: List<FileNode>,
    val expandedFolders: Set<String>,
    val activeTabPath: String?,
    val gitState: GitRepoState,
    val gitHubHub: GitHubHubState,
    val activeGitHubAccount: GitHubAccount?,
    val localRevisionCount: Int,
    val allSnippets: List<CodeSnippet>,
    val terminal: TerminalUiState,
    val globalSearchQuery: String,
    val globalReplaceQuery: String,
    val globalSearchCaseSensitive: Boolean,
    val globalSearchRegex: Boolean,
    val globalSearchWholeWord: Boolean = false,
    val globalSearchIncludeGlob: String = "",
    val globalSearchExcludeGlob: String = "",
    val globalReplacePreserveCase: Boolean = false,
    val globalSearchResults: List<SearchMatch>,
    val hasAppUpdate: Boolean = false,
    val fileClipboard: FileClipboardState? = null
)

@Composable
fun DrawerWorkspace(
    state: DrawerWorkspaceSnapshot,
    onSelectDrawerTab: (DrawerTab) -> Unit,
    onToggleFolder: (String) -> Unit,
    onCollapseAllFolders: () -> Unit,
    onRefreshFileTree: () -> Unit,
    onOpenFile: (String, Int?) -> Unit,
    onCreateFile: (String) -> Unit,
    onCreateFolder: (String) -> Unit,
    onRenameNode: (String, String) -> Unit,
    onDuplicateFile: (String) -> Unit,
    onDeleteNode: (String) -> Unit,
    onBatchDeletePaths: (List<String>) -> Unit,
    onCopyFilePaths: (List<String>) -> Unit,
    onCutFilePaths: (List<String>) -> Unit,
    onClearFileClipboard: () -> Unit,
    onPasteClipboardTo: (String) -> Unit,
    onCopyFilePathsTo: (List<String>, String) -> Unit,
    onMoveFilePathsTo: (List<String>, String) -> Unit,
    onZipItems: (List<String>, String, String) -> Unit,
    onUnzipArchive: (String, String) -> Unit,
    onCompareFiles: (String, String) -> Unit,
    onLoadFileProperties: (String, (FilePropertiesInfo) -> Unit) -> Unit,
    onPreviewFile: (String) -> Unit,
    onImportFileClick: () -> Unit,
    onImportZipClick: () -> Unit,
    onExportZipClick: () -> Unit,
    onSwitchProject: (ProjectInfo) -> Unit,
    onCreateProject: (String, ProjectTemplate) -> Unit,
    onOpenFolderClick: () -> Unit,
    onDeleteProject: (String) -> Unit,
    onCloneRepo: (String, String, String) -> Unit,
    onGlobalSearchUpdate: (
        query: String,
        replace: String?,
        caseSensitive: Boolean?,
        useRegex: Boolean?,
        wholeWord: Boolean?,
        includeGlob: String?,
        excludeGlob: String?,
        preserveCase: Boolean?
    ) -> Unit,
    onGlobalReplaceAll: () -> Unit,
    onSelectSearchMatch: (SearchMatch) -> Unit,
    onGitInit: (String) -> Unit,
    onGitRefresh: () -> Unit,
    onGitToggleStage: (String) -> Unit,
    onGitStageAll: (Boolean) -> Unit,
    onGitCommit: (String) -> Unit,
    onGitOpenDiff: (GitFileChange) -> Unit,
    onGitOpenCommitDiff: (GitCommit) -> Unit,
    onGitOpenRemoteCommitDiff: (GitHubRemoteCommit) -> Unit,
    onGitSelectRemoteCommitBranch: (String) -> Unit,
    onGitLoadMoreRemoteCommits: () -> Unit,
    onGitDiscardChange: (GitFileChange) -> Unit,
    onGitCreateBranch: (String) -> Unit,
    onGitCheckoutBranch: (String) -> Unit,
    onGitMergeBranch: (String) -> Unit,
    onGitDeleteBranch: (String) -> Unit,
    onGitCheckoutRemoteBranch: (String) -> Unit,
    onGitSetRemote: (String) -> Unit,
    onGitCreateGitHubRepo: (String, String, Boolean, Boolean) -> Unit,
    onGitAddGitHubAccount: (String, String) -> Unit,
    onGitSelectGitHubAccount: (String) -> Unit,
    onGitRefreshMyRepos: () -> Unit,
    onGitPull: (Boolean) -> Unit,
    onGitPush: (String, Boolean) -> Unit,
    onGitStashSave: (String) -> Unit,
    onGitStashPop: (String) -> Unit,
    onGitStashDrop: (String) -> Unit,
    onGitDispatchWorkflow: (Long) -> Unit,
    onGitOpenWorkflowRunLogs: (GitHubWorkflowRun) -> Unit,
    onGitRerunWorkflow: (Long) -> Unit,
    onGitCancelWorkflow: (Long) -> Unit,
    onGitCreateWorkflowTemplate: (WorkflowTemplateItem) -> Unit,
    onInsertSnippet: (CodeSnippet) -> Unit,
    onAddSnippet: (String, String, CodeLanguage, String) -> Unit,
    onDeleteSnippet: (String) -> Unit,
    onInstallExtension: (TermuxExtensionPkg) -> Unit,
    onUninstallExtension: (TermuxExtensionPkg) -> Unit,
    onInstallCustomPackage: (String) -> Unit,
    onRunPkgUpdate: () -> Unit,
    onRefreshInstalledExtensions: () -> Unit,
    onCreateStarterFromExtension: (RunnerRuntimeSpec) -> Unit,
    onOpenGitHubHub: () -> Unit,
    onOpenGitHubReleases: () -> Unit,
    onOpenLocalHistory: () -> Unit,
    onGitFixCli: () -> Unit = {},
    onOpenTerminal: () -> Unit,
    onOpenCredits: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalSyntaxPalette.current
    var showNewFileDialog by remember { mutableStateOf(false) }
    var newFilePrefix by remember { mutableStateOf("") }
    var showNewFolderDialog by remember { mutableStateOf(false) }
    var newFolderPrefix by remember { mutableStateOf("") }
    var showNewProjectDialog by remember { mutableStateOf(false) }
    var showCloneDialog by remember { mutableStateOf(false) }
    var showNewSnippetDialog by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<FileNode?>(null) }

    Row(
        modifier = modifier
            .fillMaxHeight()
            .background(palette.surfaceChrome)
    ) {
        // Left Icon Rail (Spck / VS Code style)
        Column(
            modifier = Modifier
                .width(54.dp)
                .fillMaxHeight()
                .background(palette.gutterBg)
                .padding(vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                RailButton(
                    icon = Icons.Rounded.FolderOpen,
                    label = "Files",
                    selected = state.drawerTab == DrawerTab.FILES,
                    tag = "rail_files",
                    onClick = { onSelectDrawerTab(DrawerTab.FILES) }
                )
                RailButton(
                    icon = Icons.Rounded.Workspaces,
                    label = "Projects",
                    selected = state.drawerTab == DrawerTab.PROJECTS,
                    tag = "rail_projects",
                    onClick = { onSelectDrawerTab(DrawerTab.PROJECTS) }
                )
                RailButton(
                    icon = Icons.Rounded.Search,
                    label = "Search",
                    selected = state.drawerTab == DrawerTab.SEARCH,
                    tag = "rail_search",
                    onClick = { onSelectDrawerTab(DrawerTab.SEARCH) }
                )
                RailButton(
                    icon = Icons.Rounded.AccountTree,
                    label = "Git",
                    badgeCount = state.gitState.changes.size,
                    selected = state.drawerTab == DrawerTab.GIT,
                    tag = "rail_git",
                    onClick = { onSelectDrawerTab(DrawerTab.GIT) }
                )
                RailButton(
                    icon = Icons.Rounded.Code,
                    label = "Snippets",
                    selected = state.drawerTab == DrawerTab.SNIPPETS,
                    tag = "rail_snippets",
                    onClick = { onSelectDrawerTab(DrawerTab.SNIPPETS) }
                )
                RailButton(
                    icon = Icons.Rounded.Extension,
                    label = "Extensions & Languages",
                    badgeCount = state.terminal.installedPackageIds.size,
                    selected = state.drawerTab == DrawerTab.EXTENSIONS,
                    tag = "rail_extensions",
                    onClick = { onSelectDrawerTab(DrawerTab.EXTENSIONS) }
                )
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                RailButton(
                    icon = Icons.Rounded.Hub,
                    painter = painterResource(R.drawable.ic_github),
                    label = "GitHub Studio",
                    selected = false,
                    tag = "rail_github_hub",
                    onClick = onOpenGitHubHub
                )
                RailButton(
                    icon = Icons.Rounded.History,
                    label = "Local History",
                    selected = false,
                    tag = "rail_local_history",
                    onClick = onOpenLocalHistory
                )
                RailButton(
                    icon = Icons.Rounded.Terminal,
                    label = "Terminal",
                    selected = false,
                    tag = "rail_termux",
                    onClick = onOpenTerminal
                )
                RailButton(
                    icon = Icons.Rounded.Info,
                    label = "About & Credits",
                    badgeCount = if (state.hasAppUpdate) 1 else 0,
                    selected = false,
                    tag = "rail_credits",
                    onClick = onOpenCredits
                )
                RailButton(
                    icon = Icons.Rounded.Settings,
                    label = "Settings",
                    selected = false,
                    tag = "rail_settings",
                    onClick = onOpenSettings
                )
            }
        }

        VerticalDivider(color = palette.borderSubtle, thickness = 1.dp)

        // Active Panel Body
        Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
            when (state.drawerTab) {
                DrawerTab.FILES -> FilesExplorerPanel(
                    project = state.activeProject,
                    fileTree = state.fileTree,
                    expandedFolders = state.expandedFolders,
                    activeTabPath = state.activeTabPath,
                    fileClipboard = state.fileClipboard,
                    onToggleFolder = onToggleFolder,
                    onCollapseAllFolders = onCollapseAllFolders,
                    onRefreshFileTree = onRefreshFileTree,
                    onOpenFile = { onOpenFile(it, null) },
                    onNewFile = { parentFolder ->
                        newFilePrefix = if (parentFolder.isBlank()) "" else "$parentFolder/"
                        showNewFileDialog = true
                    },
                    onNewFolder = { parentFolder ->
                        newFolderPrefix = if (parentFolder.isBlank()) "" else "$parentFolder/"
                        showNewFolderDialog = true
                    },
                    onImportFile = onImportFileClick,
                    onExportZip = onExportZipClick,
                    onRename = { renameTarget = it },
                    onDuplicate = { onDuplicateFile(it.relativePath) },
                    onDelete = { onDeleteNode(it.relativePath) },
                    onBatchDelete = onBatchDeletePaths,
                    onCopyPaths = onCopyFilePaths,
                    onCutPaths = onCutFilePaths,
                    onClearClipboard = onClearFileClipboard,
                    onPasteClipboardTo = onPasteClipboardTo,
                    onCopyPathsTo = onCopyFilePathsTo,
                    onMovePathsTo = onMoveFilePathsTo,
                    onZipItems = onZipItems,
                    onUnzipArchive = onUnzipArchive,
                    onCompareFiles = onCompareFiles,
                    onLoadProperties = onLoadFileProperties,
                    onPreview = { onPreviewFile(it.relativePath) }
                )

                DrawerTab.PROJECTS -> ProjectsPanel(
                    projects = state.projects,
                    activeProjectId = state.activeProject?.id,
                    onSwitchProject = onSwitchProject,
                    onNewProject = { showNewProjectDialog = true },
                    onOpenFolder = onOpenFolderClick,
                    onCloneRepo = { showCloneDialog = true },
                    onImportZip = onImportZipClick,
                    onExportZip = onExportZipClick,
                    onDeleteProject = onDeleteProject
                )

                DrawerTab.SEARCH -> GlobalSearchPanel(
                    state = state,
                    onSearchUpdate = onGlobalSearchUpdate,
                    onReplaceAll = onGlobalReplaceAll,
                    onSelectMatch = onSelectSearchMatch
                )

                DrawerTab.GIT -> GitPanelContent(
                    gitState = state.gitState,
                    hubState = state.gitHubHub,
                    activeProjectName = state.activeProject?.name ?: "ronide-project",
                    activeAccount = state.activeGitHubAccount,
                    localHistoryCount = state.localRevisionCount,
                    onInitRepo = onGitInit,
                    onRefresh = onGitRefresh,
                    onToggleStage = onGitToggleStage,
                    onStageAll = onGitStageAll,
                    onCommit = onGitCommit,
                    onOpenDiff = onGitOpenDiff,
                    onOpenCommitDiff = onGitOpenCommitDiff,
                    onOpenRemoteCommitDiff = onGitOpenRemoteCommitDiff,
                    onSelectRemoteCommitBranch = onGitSelectRemoteCommitBranch,
                    onLoadMoreRemoteCommits = onGitLoadMoreRemoteCommits,
                    onDiscardChange = onGitDiscardChange,
                    onCreateBranch = onGitCreateBranch,
                    onCheckoutBranch = onGitCheckoutBranch,
                    onMergeBranch = onGitMergeBranch,
                    onDeleteBranch = onGitDeleteBranch,
                    onCheckoutRemoteBranch = onGitCheckoutRemoteBranch,
                    onSetRemote = onGitSetRemote,
                    onCreateGitHubRepo = onGitCreateGitHubRepo,
                    onAddGitHubAccount = onGitAddGitHubAccount,
                    onRefreshMyRepos = onGitRefreshMyRepos,
                    onPullRemote = onGitPull,
                    onPushRemote = onGitPush,
                    onStashSave = onGitStashSave,
                    onStashPop = onGitStashPop,
                    onStashDrop = onGitStashDrop,
                    onDispatchWorkflow = onGitDispatchWorkflow,
                    onOpenWorkflowRunLogs = onGitOpenWorkflowRunLogs,
                    onRerunWorkflow = onGitRerunWorkflow,
                    onCancelWorkflow = onGitCancelWorkflow,
                    onCreateWorkflowTemplate = onGitCreateWorkflowTemplate,
                    onOpenCloneDialog = { showCloneDialog = true },
                    onOpenGitHubHub = onOpenGitHubHub,
                    onOpenGitHubReleases = onOpenGitHubReleases,
                    onOpenLocalHistory = onOpenLocalHistory,
                    onFixGitCli = onGitFixCli
                )

                DrawerTab.SNIPPETS -> SnippetsPanel(
                    snippets = state.allSnippets,
                    onInsert = onInsertSnippet,
                    onAddClick = { showNewSnippetDialog = true },
                    onDelete = onDeleteSnippet
                )

                DrawerTab.EXTENSIONS -> ExtensionsPanel(
                    packages = state.terminal.repoPackages,
                    installedIds = state.terminal.installedPackageIds,
                    installingIds = state.terminal.installingPackageIds,
                    isLoadingRepo = state.terminal.isLoadingRepoCatalog,
                    repoSourceLabel = state.terminal.repoSourceLabel,
                    repoErrorMessage = state.terminal.repoErrorMessage,
                    onInstallPackage = onInstallExtension,
                    onUninstallPackage = onUninstallExtension,
                    onInstallCustomPackage = onInstallCustomPackage,
                    onRunPkgUpdate = onRunPkgUpdate,
                    onRefreshInstalled = onRefreshInstalledExtensions,
                    onCreateStarter = onCreateStarterFromExtension,
                    onOpenTerminal = onOpenTerminal
                )
            }
        }
    }

    if (showNewFileDialog) {
        SimplePathDialog(
            title = "New File",
            initialValue = newFilePrefix,
            placeholder = "e.g. components/app.js or style.css",
            confirmLabel = "Create File",
            onDismiss = { showNewFileDialog = false },
            onConfirm = {
                onCreateFile(it)
                showNewFileDialog = false
            }
        )
    }

    if (showNewFolderDialog) {
        SimplePathDialog(
            title = "New Folder",
            initialValue = newFolderPrefix,
            placeholder = "e.g. assets/icons",
            confirmLabel = "Create Folder",
            onDismiss = { showNewFolderDialog = false },
            onConfirm = {
                onCreateFolder(it)
                showNewFolderDialog = false
            }
        )
    }

    renameTarget?.let { target ->
        SimplePathDialog(
            title = "Rename ${target.name}",
            initialValue = target.name,
            placeholder = "New name",
            confirmLabel = "Rename",
            onDismiss = { renameTarget = null },
            onConfirm = { newName ->
                onRenameNode(target.relativePath, newName)
                renameTarget = null
            }
        )
    }

    if (showNewProjectDialog) {
        CreateProjectDialog(
            onDismiss = { showNewProjectDialog = false },
            onCreate = { name, template ->
                onCreateProject(name, template)
                showNewProjectDialog = false
            }
        )
    }

    if (showCloneDialog) {
        CloneRepoDialog(
            gitHubHub = state.gitHubHub,
            onDismiss = { showCloneDialog = false },
            onClone = { url, branch, token ->
                onCloneRepo(url, branch, token)
                showCloneDialog = false
            },
            onSelectAccount = onGitSelectGitHubAccount,
            onRefreshRepos = onGitRefreshMyRepos,
            onAddAccount = onGitAddGitHubAccount,
            onOpenGitHubHub = onOpenGitHubHub
        )
    }

    if (showNewSnippetDialog) {
        CreateSnippetDialog(
            onDismiss = { showNewSnippetDialog = false },
            onCreate = { prefix, title, lang, body ->
                onAddSnippet(prefix, title, lang, body)
                showNewSnippetDialog = false
            }
        )
    }
}

@Composable
private fun RailButton(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    tag: String,
    badgeCount: Int = 0,
    painter: Painter? = null,
    onClick: () -> Unit
) {
    val palette = LocalSyntaxPalette.current
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) palette.accent.copy(alpha = 0.18f) else Color.Transparent)
            .clickable(onClick = onClick)
            .testTag(tag),
        contentAlignment = Alignment.Center
    ) {
        if (painter != null) {
            Icon(
                painter = painter,
                contentDescription = label,
                tint = if (selected) palette.accent else palette.textPrimary,
                modifier = Modifier.size(21.dp)
            )
        } else {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (selected) palette.accent else palette.gutterText,
                modifier = Modifier.size(22.dp)
            )
        }
        if (badgeCount > 0) {
            val badgeText = if (badgeCount > 999) "999+" else badgeCount.toString()
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 2.dp, end = 1.dp)
                    .defaultMinSize(minWidth = 17.dp, minHeight = 16.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(palette.accent)
                    .padding(horizontal = 4.dp)
                    .testTag("${tag}_badge"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = badgeText,
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 9.sp,
                    lineHeight = 10.sp,
                    color = Color(0xFF062033),
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

private enum class FolderPickAction {
    MOVE,
    COPY,
    EXTRACT_ZIP
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FilesExplorerPanel(
    project: ProjectInfo?,
    fileTree: List<FileNode>,
    expandedFolders: Set<String>,
    activeTabPath: String?,
    fileClipboard: FileClipboardState?,
    onToggleFolder: (String) -> Unit,
    onCollapseAllFolders: () -> Unit,
    onRefreshFileTree: () -> Unit,
    onOpenFile: (String) -> Unit,
    onNewFile: (parentFolder: String) -> Unit,
    onNewFolder: (parentFolder: String) -> Unit,
    onImportFile: () -> Unit,
    onExportZip: () -> Unit,
    onRename: (FileNode) -> Unit,
    onDuplicate: (FileNode) -> Unit,
    onDelete: (FileNode) -> Unit,
    onBatchDelete: (List<String>) -> Unit,
    onCopyPaths: (List<String>) -> Unit,
    onCutPaths: (List<String>) -> Unit,
    onClearClipboard: () -> Unit,
    onPasteClipboardTo: (String) -> Unit,
    onCopyPathsTo: (List<String>, String) -> Unit,
    onMovePathsTo: (List<String>, String) -> Unit,
    onZipItems: (List<String>, String, String) -> Unit,
    onUnzipArchive: (String, String) -> Unit,
    onCompareFiles: (String, String) -> Unit,
    onLoadProperties: (String, (FilePropertiesInfo) -> Unit) -> Unit,
    onPreview: (FileNode) -> Unit
) {
    val palette = LocalSyntaxPalette.current
    val clipboardManager = LocalClipboardManager.current

    val flattened = remember(fileTree, expandedFolders) {
        buildList {
            fun walk(nodes: List<FileNode>) {
                nodes.forEach { node ->
                    add(node)
                    if (node.isDirectory && node.relativePath in expandedFolders) {
                        walk(node.children)
                    }
                }
            }
            walk(fileTree)
        }
    }

    val allProjectFolders = remember(fileTree) {
        buildList {
            fun collectFolders(nodes: List<FileNode>) {
                nodes.forEach { n ->
                    if (n.isDirectory) {
                        add(n.relativePath)
                        collectFolders(n.children)
                    }
                }
            }
            collectFolders(fileTree)
        }.sorted()
    }

    val allProjectFiles = remember(fileTree) {
        buildList {
            fun collectFiles(nodes: List<FileNode>) {
                nodes.forEach { n ->
                    if (n.isDirectory) collectFiles(n.children) else add(n.relativePath)
                }
            }
            collectFiles(fileTree)
        }.sorted()
    }

    var actionMenuNode by remember { mutableStateOf<FileNode?>(null) }
    var isSelectionMode by remember { mutableStateOf(false) }
    var selectedPaths by remember(project?.id) { mutableStateOf(emptySet<String>()) }
    var compareBaseFilePath by remember(project?.id) { mutableStateOf<String?>(null) }

    var folderPickAction by remember { mutableStateOf<FolderPickAction?>(null) }
    var folderPickSourcePaths by remember { mutableStateOf<List<String>>(emptyList()) }
    var folderPickInitialTarget by remember { mutableStateOf("") }

    var zipDialogPaths by remember { mutableStateOf<List<String>?>(null) }
    var zipDialogTargetFolder by remember { mutableStateOf("") }
    var zipDialogDefaultName by remember { mutableStateOf("archive.zip") }

    var comparePickerBasePath by remember { mutableStateOf<String?>(null) }
    var propertiesDialogInfo by remember { mutableStateOf<FilePropertiesInfo?>(null) }
    var confirmBatchDeletePaths by remember { mutableStateOf<List<String>?>(null) }
    var showOverflowMenu by remember { mutableStateOf(false) }

    val selectedFilePaths = remember(selectedPaths, allProjectFiles) {
        val fileSet = allProjectFiles.toHashSet()
        selectedPaths.filter { it in fileSet }
    }

    fun exitSelectionMode() {
        isSelectionMode = false
        selectedPaths = emptySet()
    }

    fun parentDirOf(path: String): String =
        if (path.contains('/')) path.substringBeforeLast('/') else ""

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top Explorer Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = project?.name ?: "Workspace",
                        style = MaterialTheme.typography.titleSmall,
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${project?.fileCount ?: 0} files",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.gutterText
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = { onNewFile("") },
                        modifier = Modifier.size(32.dp).testTag("explorer_new_file")
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.NoteAdd, contentDescription = "New File", tint = palette.accent, modifier = Modifier.size(17.dp))
                    }
                    IconButton(
                        onClick = { onNewFolder("") },
                        modifier = Modifier.size(32.dp).testTag("explorer_new_folder")
                    ) {
                        Icon(Icons.Rounded.CreateNewFolder, contentDescription = "New Folder", tint = palette.accent, modifier = Modifier.size(17.dp))
                    }
                    IconButton(
                        onClick = {
                            if (isSelectionMode) exitSelectionMode() else isSelectionMode = true
                        },
                        modifier = Modifier.size(32.dp).testTag("explorer_select_mode_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Checklist,
                            contentDescription = "Select Files",
                            tint = if (isSelectionMode) palette.accent else palette.gutterText,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(
                        onClick = onCollapseAllFolders,
                        modifier = Modifier.size(32.dp).testTag("explorer_collapse_all_btn")
                    ) {
                        Icon(Icons.Rounded.UnfoldLess, contentDescription = "Collapse All Folders", tint = palette.gutterText, modifier = Modifier.size(17.dp))
                    }
                    Box {
                        IconButton(
                            onClick = { showOverflowMenu = true },
                            modifier = Modifier.size(30.dp).testTag("explorer_more_btn")
                        ) {
                            Icon(Icons.Rounded.MoreVert, contentDescription = "Explorer actions", tint = palette.gutterText, modifier = Modifier.size(17.dp))
                        }
                        DropdownMenu(
                            expanded = showOverflowMenu,
                            onDismissRequest = { showOverflowMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("Import File") },
                                leadingIcon = { Icon(Icons.Rounded.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                onClick = { showOverflowMenu = false; onImportFile() }
                            )
                            DropdownMenuItem(
                                text = { Text("Export Project ZIP") },
                                leadingIcon = { Icon(Icons.Rounded.Archive, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                onClick = { showOverflowMenu = false; onExportZip() }
                            )
                            DropdownMenuItem(
                                text = { Text("Refresh Tree") },
                                leadingIcon = { Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                onClick = { showOverflowMenu = false; onRefreshFileTree() }
                            )
                        }
                    }
                }
            }

            // Multi-Select Bulk Operations Bar
            if (isSelectionMode) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.accent.copy(alpha = 0.12f))
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "${selectedPaths.size} selected",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = palette.accent
                        )
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            IconButton(
                                onClick = {
                                    val allVisible = flattened.map { it.relativePath }.toSet()
                                    selectedPaths = if (selectedPaths.size == allVisible.size) emptySet() else allVisible
                                },
                                modifier = Modifier.size(30.dp).testTag("explorer_select_all_btn")
                            ) {
                                Icon(Icons.Rounded.SelectAll, contentDescription = "Select All", tint = palette.textPrimary, modifier = Modifier.size(17.dp))
                            }
                            IconButton(
                                onClick = { exitSelectionMode() },
                                modifier = Modifier.size(30.dp).testTag("explorer_exit_select_btn")
                            ) {
                                Icon(Icons.Rounded.Close, contentDescription = "Exit selection", tint = palette.gutterText, modifier = Modifier.size(17.dp))
                            }
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val hasSelection = selectedPaths.isNotEmpty()
                        SelectionActionChip(
                            label = "Copy",
                            icon = Icons.Rounded.ContentCopy,
                            enabled = hasSelection,
                            tint = palette.accent,
                            tag = "explorer_bulk_copy"
                        ) {
                            onCopyPaths(selectedPaths.toList())
                            exitSelectionMode()
                        }
                        SelectionActionChip(
                            label = "Move",
                            icon = Icons.AutoMirrored.Rounded.DriveFileMove,
                            enabled = hasSelection,
                            tint = palette.accent,
                            tag = "explorer_bulk_move"
                        ) {
                            folderPickSourcePaths = selectedPaths.toList()
                            folderPickInitialTarget = ""
                            folderPickAction = FolderPickAction.MOVE
                        }
                        SelectionActionChip(
                            label = "Zip",
                            icon = Icons.Rounded.FolderZip,
                            enabled = hasSelection,
                            tint = Color(0xFFFBBF24),
                            tag = "explorer_bulk_zip"
                        ) {
                            val list = selectedPaths.toList()
                            zipDialogPaths = list
                            zipDialogTargetFolder = if (list.size == 1) parentDirOf(list.first()) else ""
                            zipDialogDefaultName = if (list.size == 1) "${list.first().substringAfterLast('/')}.zip" else "archive.zip"
                        }
                        SelectionActionChip(
                            label = "Compare",
                            icon = Icons.AutoMirrored.Rounded.CompareArrows,
                            enabled = selectedFilePaths.size == 2,
                            tint = palette.runGreen,
                            tag = "explorer_bulk_compare"
                        ) {
                            onCompareFiles(selectedFilePaths[0], selectedFilePaths[1])
                            exitSelectionMode()
                        }
                        SelectionActionChip(
                            label = "Delete",
                            icon = Icons.Rounded.Delete,
                            enabled = hasSelection,
                            tint = MaterialTheme.colorScheme.error,
                            tag = "explorer_bulk_delete"
                        ) {
                            confirmBatchDeletePaths = selectedPaths.toList()
                        }
                    }
                }
            }

            // Active Clipboard (Copy / Cut) Banner
            fileClipboard?.let { clip ->
                val modeLabel = if (clip.mode == FileClipboardMode.COPY) "Copied" else "Cut"
                val desc = if (clip.paths.size == 1) clip.paths.first().substringAfterLast('/') else "${clip.paths.size} items"
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.surfaceElevated)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = if (clip.mode == FileClipboardMode.COPY) Icons.Rounded.ContentCopy else Icons.Rounded.ContentCut,
                        contentDescription = null,
                        tint = palette.accent,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = "$modeLabel: $desc",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "Paste Root",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = palette.runGreen,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { onPasteClipboardTo("") }
                            .padding(horizontal = 6.dp, vertical = 3.dp)
                            .testTag("explorer_paste_root_btn")
                    )
                    IconButton(onClick = onClearClipboard, modifier = Modifier.size(24.dp)) {
                        Icon(Icons.Rounded.Close, contentDescription = "Clear clipboard", tint = palette.gutterText, modifier = Modifier.size(14.dp))
                    }
                }
            }

            // Pending Compare Banner (VS Code "Select for Compare" workflow)
            compareBaseFilePath?.let { base ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.runGreen.copy(alpha = 0.14f))
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.AutoMirrored.Rounded.CompareArrows, contentDescription = null, tint = palette.runGreen, modifier = Modifier.size(14.dp))
                    Text(
                        text = "Compare: ${base.substringAfterLast('/')}",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = { compareBaseFilePath = null }, modifier = Modifier.size(22.dp)) {
                        Icon(Icons.Rounded.Close, contentDescription = "Cancel compare", tint = palette.gutterText, modifier = Modifier.size(14.dp))
                    }
                }
            }

            HorizontalDivider(color = palette.borderSubtle)

            // Horizontally scrollable file tree so deeply nested folders NEVER collapse on the right edge
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val hScrollState = rememberScrollState()
                val indentStepDp = 14.dp
                val treeWidthDp = remember(flattened, maxWidth, isSelectionMode) {
                    var needed = maxWidth.value
                    val extraWidth = if (isSelectionMode) 128f else 112f
                    for (node in flattened) {
                        val rowEstimate = 10f + node.depth * 14f + node.name.length * 8.6f + extraWidth
                        if (rowEstimate > needed) needed = rowEstimate
                    }
                    needed.dp
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .horizontalScroll(hScrollState)
                ) {
                    val cutPathsSet = remember(fileClipboard) {
                        if (fileClipboard?.mode == FileClipboardMode.MOVE) fileClipboard.paths.toHashSet() else emptySet()
                    }
                    LazyColumn(
                        modifier = Modifier
                            .width(treeWidthDp)
                            .fillMaxHeight()
                            .testTag("explorer_file_tree")
                    ) {
                        items(flattened, key = { it.relativePath }) { node ->
                            val isActiveFile = !node.isDirectory && node.relativePath == activeTabPath
                            val isChecked = node.relativePath in selectedPaths
                            val isCutDimmed = node.relativePath in cutPathsSet
                            val guideColor = palette.borderSubtle.copy(alpha = 0.65f)

                            Row(
                                modifier = Modifier
                                    .width(treeWidthDp)
                                    .background(
                                        when {
                                            isChecked -> palette.accent.copy(alpha = 0.22f)
                                            isActiveFile -> palette.accent.copy(alpha = 0.14f)
                                            else -> Color.Transparent
                                        }
                                    )
                                    .drawBehind {
                                        if (node.depth > 0) {
                                            val stepPx = indentStepDp.toPx()
                                            val baseX = 16.dp.toPx()
                                            for (lvl in 0 until node.depth) {
                                                val x = baseX + lvl * stepPx
                                                drawLine(
                                                    color = guideColor,
                                                    start = Offset(x, 0f),
                                                    end = Offset(x, size.height),
                                                    strokeWidth = 1.dp.toPx()
                                                )
                                            }
                                        }
                                    }
                                    .combinedClickable(
                                        onClick = {
                                            if (isSelectionMode) {
                                                selectedPaths = if (isChecked) selectedPaths - node.relativePath else selectedPaths + node.relativePath
                                            } else if (node.isDirectory) {
                                                onToggleFolder(node.relativePath)
                                            } else {
                                                onOpenFile(node.relativePath)
                                            }
                                        },
                                        onLongClick = {
                                            isSelectionMode = true
                                            selectedPaths = selectedPaths + node.relativePath
                                        }
                                    )
                                    .padding(start = (10 + node.depth * 14).dp, end = 4.dp, top = 7.dp, bottom = 7.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (isSelectionMode) {
                                    Icon(
                                        imageVector = if (isChecked) Icons.Rounded.CheckBox else Icons.Rounded.CheckBoxOutlineBlank,
                                        contentDescription = if (isChecked) "Selected" else "Not selected",
                                        tint = if (isChecked) palette.accent else palette.gutterText,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                }

                                if (node.isDirectory) {
                                    val expanded = node.relativePath in expandedFolders
                                    Icon(
                                        imageVector = if (expanded) Icons.Rounded.ExpandMore else Icons.Rounded.ChevronRight,
                                        contentDescription = null,
                                        tint = palette.gutterText,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Icon(
                                        imageVector = if (expanded) Icons.Rounded.FolderOpen else Icons.Rounded.Folder,
                                        contentDescription = null,
                                        tint = Color(0xFFFBBF24).copy(alpha = if (isCutDimmed) 0.45f else 1f),
                                        modifier = Modifier.size(17.dp)
                                    )
                                } else {
                                    val isZip = node.name.lowercase().endsWith(".zip")
                                    Spacer(Modifier.width(4.dp))
                                    Box(
                                        modifier = Modifier
                                            .size(18.dp)
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(
                                                (if (isZip) Color(0xFFF59E0B) else IdeThemes.languageBadgeColor(node.language))
                                                    .copy(alpha = if (isCutDimmed) 0.1f else 0.2f)
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = if (isZip) Icons.Rounded.FolderZip else Icons.Rounded.Description,
                                            contentDescription = null,
                                            tint = (if (isZip) Color(0xFFF59E0B) else IdeThemes.languageBadgeColor(node.language))
                                                .copy(alpha = if (isCutDimmed) 0.45f else 1f),
                                            modifier = Modifier.size(13.dp)
                                        )
                                    }
                                }

                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = node.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = (if (isActiveFile) palette.accent else palette.textPrimary)
                                        .copy(alpha = if (isCutDimmed) 0.5f else 1f),
                                    fontWeight = if (isActiveFile) FontWeight.SemiBold else FontWeight.Normal,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.weight(1f)
                                )

                                node.gitStatus?.let { st ->
                                    Text(
                                        text = st.badge,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = when (st) {
                                            GitFileStatus.ADDED -> palette.runGreen
                                            GitFileStatus.MODIFIED -> Color(0xFFFBBF24)
                                            GitFileStatus.DELETED -> palette.diffRemoveText
                                        },
                                        modifier = Modifier.padding(horizontal = 4.dp)
                                    )
                                }

                                if (!isSelectionMode) {
                                    IconButton(onClick = { actionMenuNode = node }, modifier = Modifier.size(30.dp)) {
                                        Icon(Icons.Rounded.MoreVert, contentDescription = "File options", tint = palette.gutterText, modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Rich instant in-tree File Manager Action Sheet
        actionMenuNode?.let { node ->
            val isZipFile = !node.isDirectory && node.name.lowercase().endsWith(".zip")
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0x66000000))
                    .clickable { actionMenuNode = null },
                contentAlignment = Alignment.BottomCenter
            ) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(10.dp)
                        .heightIn(max = 460.dp)
                        .clickable(enabled = false) {},
                    shape = RoundedCornerShape(12.dp),
                    color = palette.surfaceElevated,
                    border = androidx.compose.foundation.BorderStroke(1.dp, palette.borderSubtle)
                ) {
                    Column(
                        modifier = Modifier
                            .verticalScroll(rememberScrollState())
                            .padding(vertical = 6.dp)
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) {
                            Text(
                                text = node.name,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = palette.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = node.relativePath,
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.gutterText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        HorizontalDivider(color = palette.borderSubtle)

                        if (node.isDirectory) {
                            FileActionRow(label = "New File Here", icon = Icons.AutoMirrored.Rounded.NoteAdd, color = palette.accent) {
                                actionMenuNode = null
                                onNewFile(node.relativePath)
                            }
                            FileActionRow(label = "New Folder Here", icon = Icons.Rounded.CreateNewFolder, color = palette.accent) {
                                actionMenuNode = null
                                onNewFolder(node.relativePath)
                            }
                            if (fileClipboard != null) {
                                val pasteCount = fileClipboard.paths.size
                                FileActionRow(
                                    label = "Paste Here ($pasteCount ${if (pasteCount == 1) "item" else "items"})",
                                    icon = Icons.Rounded.ContentPaste,
                                    color = palette.runGreen
                                ) {
                                    actionMenuNode = null
                                    onPasteClipboardTo(node.relativePath)
                                }
                            }
                        } else {
                            FileActionRow(label = "Preview File", icon = Icons.Rounded.Preview, color = palette.textPrimary) {
                                actionMenuNode = null
                                onPreview(node)
                            }
                        }

                        FileActionRow(label = "Select / Multi-Select", icon = Icons.Rounded.Checklist, color = palette.textPrimary) {
                            actionMenuNode = null
                            isSelectionMode = true
                            selectedPaths = selectedPaths + node.relativePath
                        }
                        FileActionRow(label = "Copy", icon = Icons.Rounded.ContentCopy, color = palette.textPrimary) {
                            actionMenuNode = null
                            onCopyPaths(listOf(node.relativePath))
                        }
                        FileActionRow(label = "Cut", icon = Icons.Rounded.ContentCut, color = palette.textPrimary) {
                            actionMenuNode = null
                            onCutPaths(listOf(node.relativePath))
                        }
                        FileActionRow(label = "Move to Folder...", icon = Icons.AutoMirrored.Rounded.DriveFileMove, color = palette.textPrimary) {
                            actionMenuNode = null
                            folderPickSourcePaths = listOf(node.relativePath)
                            folderPickInitialTarget = parentDirOf(node.relativePath)
                            folderPickAction = FolderPickAction.MOVE
                        }
                        FileActionRow(label = "Copy to Folder...", icon = Icons.Rounded.FileCopy, color = palette.textPrimary) {
                            actionMenuNode = null
                            folderPickSourcePaths = listOf(node.relativePath)
                            folderPickInitialTarget = parentDirOf(node.relativePath)
                            folderPickAction = FolderPickAction.COPY
                        }
                        FileActionRow(label = "Duplicate", icon = Icons.Rounded.Add, color = palette.textPrimary) {
                            actionMenuNode = null
                            onDuplicate(node)
                        }
                        FileActionRow(
                            label = if (node.isDirectory) "Zip Folder" else "Zip File",
                            icon = Icons.Rounded.FolderZip,
                            color = Color(0xFFFBBF24)
                        ) {
                            actionMenuNode = null
                            zipDialogPaths = listOf(node.relativePath)
                            zipDialogTargetFolder = parentDirOf(node.relativePath)
                            zipDialogDefaultName = "${node.name}.zip"
                        }

                        if (isZipFile) {
                            FileActionRow(label = "Extract Here", icon = Icons.Rounded.Unarchive, color = palette.runGreen) {
                                actionMenuNode = null
                                onUnzipArchive(node.relativePath, parentDirOf(node.relativePath))
                            }
                            FileActionRow(label = "Extract to Folder...", icon = Icons.Rounded.FolderOpen, color = palette.runGreen) {
                                actionMenuNode = null
                                folderPickSourcePaths = listOf(node.relativePath)
                                folderPickInitialTarget = parentDirOf(node.relativePath)
                                folderPickAction = FolderPickAction.EXTRACT_ZIP
                            }
                        }

                        if (!node.isDirectory) {
                            val pendingBase = compareBaseFilePath
                            if (pendingBase != null && pendingBase != node.relativePath) {
                                FileActionRow(
                                    label = "Compare with ${pendingBase.substringAfterLast('/')}",
                                    icon = Icons.AutoMirrored.Rounded.CompareArrows,
                                    color = palette.runGreen
                                ) {
                                    actionMenuNode = null
                                    compareBaseFilePath = null
                                    onCompareFiles(pendingBase, node.relativePath)
                                }
                            }
                            FileActionRow(label = "Select for Compare", icon = Icons.AutoMirrored.Rounded.CompareArrows, color = palette.accent) {
                                actionMenuNode = null
                                compareBaseFilePath = node.relativePath
                            }
                            FileActionRow(label = "Compare with...", icon = Icons.Rounded.Search, color = palette.textPrimary) {
                                actionMenuNode = null
                                comparePickerBasePath = node.relativePath
                            }
                        }

                        HorizontalDivider(color = palette.borderSubtle, modifier = Modifier.padding(vertical = 2.dp))

                        FileActionRow(label = "Copy Relative Path", icon = Icons.Rounded.ContentCopy, color = palette.gutterText) {
                            actionMenuNode = null
                            clipboardManager.setText(AnnotatedString(node.relativePath))
                        }
                        FileActionRow(label = "Properties", icon = Icons.Rounded.Info, color = palette.gutterText) {
                            actionMenuNode = null
                            onLoadProperties(node.relativePath) { info -> propertiesDialogInfo = info }
                        }
                        FileActionRow(label = "Rename", icon = Icons.Rounded.Edit, color = palette.textPrimary) {
                            actionMenuNode = null
                            onRename(node)
                        }
                        FileActionRow(label = "Delete", icon = Icons.Rounded.Delete, color = MaterialTheme.colorScheme.error) {
                            actionMenuNode = null
                            onDelete(node)
                        }
                    }
                }
            }
        }
    }

    // Move / Copy / Extract Folder Picker Dialog
    folderPickAction?.let { action ->
        val (title, confirmLabel) = when (action) {
            FolderPickAction.MOVE -> "Move to Folder" to "Move Here"
            FolderPickAction.COPY -> "Copy to Folder" to "Copy Here"
            FolderPickAction.EXTRACT_ZIP -> "Extract ZIP to Folder" to "Extract Here"
        }
        val subtitle = if (folderPickSourcePaths.size == 1) {
            folderPickSourcePaths.first()
        } else {
            "${folderPickSourcePaths.size} selected items"
        }
        FolderPickerDialog(
            title = title,
            subtitle = subtitle,
            confirmLabel = confirmLabel,
            folders = allProjectFolders,
            initialTarget = folderPickInitialTarget,
            onDismiss = { folderPickAction = null },
            onConfirm = { destFolder ->
                when (action) {
                    FolderPickAction.MOVE -> {
                        onMovePathsTo(folderPickSourcePaths, destFolder)
                        exitSelectionMode()
                    }
                    FolderPickAction.COPY -> {
                        onCopyPathsTo(folderPickSourcePaths, destFolder)
                        exitSelectionMode()
                    }
                    FolderPickAction.EXTRACT_ZIP -> {
                        folderPickSourcePaths.firstOrNull()?.let { zipPath ->
                            onUnzipArchive(zipPath, destFolder)
                        }
                    }
                }
                folderPickAction = null
            }
        )
    }

    // Create ZIP Dialog
    zipDialogPaths?.let { paths ->
        ZipItemsDialog(
            itemCount = paths.size,
            defaultArchiveName = zipDialogDefaultName,
            targetFolderPath = zipDialogTargetFolder,
            onDismiss = { zipDialogPaths = null },
            onConfirm = { archiveName ->
                onZipItems(paths, zipDialogTargetFolder, archiveName)
                zipDialogPaths = null
                exitSelectionMode()
            }
        )
    }

    // Compare With File Picker Dialog
    comparePickerBasePath?.let { base ->
        CompareFilePickerDialog(
            baseFilePath = base,
            candidateFiles = allProjectFiles,
            onDismiss = { comparePickerBasePath = null },
            onSelectSecondFile = { second ->
                comparePickerBasePath = null
                onCompareFiles(base, second)
            }
        )
    }

    // Properties Dialog
    propertiesDialogInfo?.let { info ->
        FilePropertiesDialog(
            info = info,
            onDismiss = { propertiesDialogInfo = null }
        )
    }

    // Batch Delete Confirmation Dialog
    confirmBatchDeletePaths?.let { paths ->
        ConfirmBatchDeleteDialog(
            paths = paths,
            onDismiss = { confirmBatchDeletePaths = null },
            onConfirm = {
                onBatchDelete(paths)
                confirmBatchDeletePaths = null
                exitSelectionMode()
            }
        )
    }
}

@Composable
private fun SelectionActionChip(
    label: String,
    icon: ImageVector,
    enabled: Boolean,
    tint: Color,
    tag: String,
    onClick: () -> Unit
) {
    val palette = LocalSyntaxPalette.current
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (enabled) palette.surfaceElevated else palette.surfaceElevated.copy(alpha = 0.45f))
            .border(1.dp, if (enabled) tint.copy(alpha = 0.45f) else palette.borderSubtle, RoundedCornerShape(8.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 5.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (enabled) tint else palette.gutterText.copy(alpha = 0.5f),
            modifier = Modifier.size(14.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = if (enabled) palette.textPrimary else palette.gutterText.copy(alpha = 0.5f)
        )
    }
}

@Composable
private fun FileActionRow(
    label: String,
    icon: ImageVector,
    color: Color,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = color, modifier = Modifier.size(17.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = color
        )
    }
}

@Composable
private fun ProjectsPanel(
    projects: List<ProjectInfo>,
    activeProjectId: String?,
    onSwitchProject: (ProjectInfo) -> Unit,
    onNewProject: () -> Unit,
    onOpenFolder: () -> Unit,
    onCloneRepo: () -> Unit,
    onImportZip: () -> Unit,
    onExportZip: () -> Unit,
    onDeleteProject: (String) -> Unit
) {
    val palette = LocalSyntaxPalette.current
    Column(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("Projects", style = MaterialTheme.typography.titleSmall, color = palette.textPrimary)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(
                    onClick = onNewProject,
                    colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = Color(0xFF062033)),
                    modifier = Modifier.weight(1f).height(36.dp).testTag("new_project_btn")
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("New", style = MaterialTheme.typography.labelLarge)
                }
                OutlinedButton(
                    onClick = onCloneRepo,
                    modifier = Modifier.weight(1f).height(36.dp).testTag("clone_repo_btn")
                ) {
                    Icon(Icons.Rounded.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Clone", style = MaterialTheme.typography.labelLarge)
                }
            }
            OutlinedButton(
                onClick = onOpenFolder,
                modifier = Modifier.fillMaxWidth().height(36.dp).testTag("open_external_folder_btn")
            ) {
                Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp), tint = palette.accent)
                Spacer(Modifier.width(6.dp))
                Text("Open Folder from Device", style = MaterialTheme.typography.labelMedium, color = palette.textPrimary)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = onImportZip, modifier = Modifier.weight(1f).height(34.dp)) {
                    Icon(Icons.Rounded.FolderZip, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Import ZIP", style = MaterialTheme.typography.labelSmall)
                }
                OutlinedButton(onClick = onExportZip, modifier = Modifier.weight(1f).height(34.dp)) {
                    Icon(Icons.Rounded.Archive, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Export ZIP", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        HorizontalDivider(color = palette.borderSubtle)

        LazyColumn(modifier = Modifier.fillMaxSize()) {
            items(projects, key = { it.id }) { proj ->
                val isActive = proj.id == activeProjectId
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(if (isActive) palette.accent.copy(alpha = 0.14f) else Color.Transparent)
                        .clickable { onSwitchProject(proj) }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = palette.surfaceElevated,
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = if (proj.isExternal) "DIR" else proj.templateBadge,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (proj.isExternal) palette.runGreen else palette.accent,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = proj.name,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                            color = palette.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${proj.fileCount} files" + if (proj.hasGit) " • ${proj.currentBranch}" else "",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.gutterText
                        )
                        if (proj.isExternal) {
                            Text(
                                text = proj.rootPath,
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.gutterText.copy(alpha = 0.8f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    if (projects.size > 1) {
                        IconButton(onClick = { onDeleteProject(proj.id) }, modifier = Modifier.size(32.dp)) {
                            Icon(
                                imageVector = if (proj.isExternal) Icons.Rounded.LinkOff else Icons.Rounded.Delete,
                                contentDescription = if (proj.isExternal) "Unlink folder" else "Delete project",
                                tint = palette.gutterText,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
                HorizontalDivider(color = palette.borderSubtle.copy(alpha = 0.4f))
            }
        }
    }
}

@Composable
private fun GlobalSearchPanel(
    state: DrawerWorkspaceSnapshot,
    onSearchUpdate: (
        query: String,
        replace: String?,
        caseSensitive: Boolean?,
        useRegex: Boolean?,
        wholeWord: Boolean?,
        includeGlob: String?,
        excludeGlob: String?,
        preserveCase: Boolean?
    ) -> Unit,
    onReplaceAll: () -> Unit,
    onSelectMatch: (SearchMatch) -> Unit
) {
    val palette = LocalSyntaxPalette.current
    var showFileFilters by remember { mutableStateOf(false) }
    val matchedFileCount = remember(state.globalSearchResults) {
        state.globalSearchResults.mapTo(HashSet()) { it.relativePath }.size
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Search Across Project", style = MaterialTheme.typography.titleSmall, color = palette.textPrimary)
                Text(
                    text = if (showFileFilters) "Hide Filters" else "Files Filter",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (showFileFilters || state.globalSearchIncludeGlob.isNotBlank() || state.globalSearchExcludeGlob.isNotBlank()) palette.accent else palette.gutterText,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { showFileFilters = !showFileFilters }
                        .padding(horizontal = 6.dp, vertical = 3.dp)
                        .testTag("global_search_filters_toggle")
                )
            }

            CompactIdeInput(
                value = state.globalSearchQuery,
                onValueChange = { onSearchUpdate(it, null, null, null, null, null, null, null) },
                placeholder = "Search text, whole word, or regex...",
                modifier = Modifier.fillMaxWidth().testTag("global_search_input")
            )
            CompactIdeInput(
                value = state.globalReplaceQuery,
                onValueChange = { onSearchUpdate(state.globalSearchQuery, it, null, null, null, null, null, null) },
                placeholder = "Replace across matched files...",
                modifier = Modifier.fillMaxWidth()
            )

            if (showFileFilters) {
                CompactIdeInput(
                    value = state.globalSearchIncludeGlob,
                    onValueChange = { onSearchUpdate(state.globalSearchQuery, null, null, null, null, it, null, null) },
                    placeholder = "Files to include (e.g. *.kt, *.md, src/*)",
                    modifier = Modifier.fillMaxWidth().testTag("global_search_include_input")
                )
                CompactIdeInput(
                    value = state.globalSearchExcludeGlob,
                    onValueChange = { onSearchUpdate(state.globalSearchQuery, null, null, null, null, null, it, null) },
                    placeholder = "Files to exclude (e.g. *.json, build/*)",
                    modifier = Modifier.fillMaxWidth().testTag("global_search_exclude_input")
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ToggleChipSmall("Aa", state.globalSearchCaseSensitive) {
                    onSearchUpdate(state.globalSearchQuery, null, !state.globalSearchCaseSensitive, null, null, null, null, null)
                }
                ToggleChipSmall("ab", state.globalSearchWholeWord) {
                    onSearchUpdate(state.globalSearchQuery, null, null, null, !state.globalSearchWholeWord, null, null, null)
                }
                ToggleChipSmall(".*", state.globalSearchRegex) {
                    onSearchUpdate(state.globalSearchQuery, null, null, !state.globalSearchRegex, null, null, null, null)
                }
                ToggleChipSmall("AB", state.globalReplacePreserveCase) {
                    onSearchUpdate(state.globalSearchQuery, null, null, null, null, null, null, !state.globalReplacePreserveCase)
                }
                Spacer(Modifier.weight(1f))
                Button(
                    onClick = onReplaceAll,
                    enabled = state.globalSearchQuery.isNotBlank() && state.globalSearchResults.isNotEmpty(),
                    colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = Color(0xFF062033)),
                    modifier = Modifier.height(30.dp)
                ) {
                    Text("Replace", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                }
            }
            Text(
                text = if (state.globalSearchResults.isEmpty()) {
                    "0 results"
                } else {
                    "${state.globalSearchResults.size} matches in $matchedFileCount file${if (matchedFileCount == 1) "" else "s"}"
                },
                style = MaterialTheme.typography.labelSmall,
                color = palette.gutterText
            )
        }
        HorizontalDivider(color = palette.borderSubtle)

        LazyColumn(modifier = Modifier.fillMaxSize()) {
            items(state.globalSearchResults) { match ->
                val parentPath = remember(match.relativePath) {
                    if (match.relativePath.contains('/')) match.relativePath.substringBeforeLast('/') else ""
                }
                val fileLang = remember(match.fileName) { CodeLanguage.fromFileName(match.fileName) }
                val highlightedPreview = remember(match.lineText, match.previewMatchStart, match.previewMatchEnd, palette) {
                    androidx.compose.ui.text.buildAnnotatedString {
                        append(match.lineText)
                        val s = match.previewMatchStart.coerceIn(0, match.lineText.length)
                        val e = match.previewMatchEnd.coerceIn(s, match.lineText.length)
                        if (e > s) {
                            addStyle(
                                androidx.compose.ui.text.SpanStyle(
                                    background = Color(0x66FBBF24),
                                    color = palette.textPrimary,
                                    fontWeight = FontWeight.Bold
                                ),
                                s,
                                e
                            )
                        }
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectMatch(match) }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .background(IdeThemes.languageBadgeColor(fileLang), CircleShape)
                        )
                        Text(
                            text = match.fileName,
                            style = MaterialTheme.typography.labelLarge,
                            color = palette.textPrimary,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = ":${match.lineNumber}",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.accent,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    if (parentPath.isNotEmpty()) {
                        Text(
                            text = parentPath,
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.gutterText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = highlightedPreview,
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textPrimary.copy(alpha = 0.9f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                HorizontalDivider(color = palette.borderSubtle.copy(alpha = 0.4f))
            }
        }
    }
}

@Composable
private fun ToggleChipSmall(label: String, active: Boolean, onClick: () -> Unit) {
    val palette = LocalSyntaxPalette.current
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(if (active) palette.accent else palette.surfaceElevated)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (active) Color(0xFF062033) else palette.textPrimary,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun SnippetsPanel(
    snippets: List<CodeSnippet>,
    onInsert: (CodeSnippet) -> Unit,
    onAddClick: () -> Unit,
    onDelete: (String) -> Unit
) {
    val palette = LocalSyntaxPalette.current
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("Snippets & Emmet", style = MaterialTheme.typography.titleSmall, color = palette.textPrimary)
            IconButton(onClick = onAddClick, modifier = Modifier.size(34.dp).testTag("add_snippet_btn")) {
                Icon(Icons.Rounded.Add, contentDescription = "Add Snippet", tint = palette.accent)
            }
        }
        HorizontalDivider(color = palette.borderSubtle)

        LazyColumn(modifier = Modifier.fillMaxSize()) {
            items(snippets, key = { it.id }) { snippet ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onInsert(snippet) }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = snippet.prefix,
                                style = MaterialTheme.typography.labelLarge,
                                color = palette.accent,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = snippet.language.shortBadge,
                                style = MaterialTheme.typography.labelSmall,
                                color = IdeThemes.languageBadgeColor(snippet.language)
                            )
                        }
                        Text(
                            text = snippet.title,
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (snippet.isCustom) {
                        IconButton(onClick = { onDelete(snippet.id) }, modifier = Modifier.size(30.dp)) {
                            Icon(Icons.Rounded.Delete, contentDescription = "Delete snippet", tint = palette.gutterText, modifier = Modifier.size(16.dp))
                        }
                    }
                }
                HorizontalDivider(color = palette.borderSubtle.copy(alpha = 0.4f))
            }
        }
    }
}

@Composable
fun SimplePathDialog(
    title: String,
    initialValue: String = "",
    placeholder: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var text by remember { mutableStateOf(initialValue) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                placeholder = { Text(placeholder) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("dialog_path_input")
            )
        },
        confirmButton = {
            Button(
                onClick = { if (text.isNotBlank()) onConfirm(text.trim()) },
                modifier = Modifier.testTag("dialog_confirm_btn")
            ) { Text(confirmLabel) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
fun CreateProjectDialog(
    onDismiss: () -> Unit,
    onCreate: (String, ProjectTemplate) -> Unit
) {
    val palette = LocalSyntaxPalette.current
    var name by remember { mutableStateOf("My Web App") }
    var selected by remember { mutableStateOf(ProjectTemplate.HTML5_STARTER) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Create New Project") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Project Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("new_project_name_input")
                )
                Text("Select Template", style = MaterialTheme.typography.labelLarge)
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(ProjectTemplate.entries) { tpl ->
                        val isChosen = tpl == selected
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (isChosen) palette.accent.copy(alpha = 0.16f) else palette.surfaceElevated)
                                .border(
                                    1.dp,
                                    if (isChosen) palette.accent else palette.borderSubtle,
                                    RoundedCornerShape(10.dp)
                                )
                                .clickable { selected = tpl }
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Surface(color = palette.surfaceChrome, shape = RoundedCornerShape(6.dp)) {
                                Text(
                                    text = tpl.badge,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.accent,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(tpl.title, style = MaterialTheme.typography.labelLarge, color = palette.textPrimary)
                                Text(tpl.subtitle, style = MaterialTheme.typography.bodySmall, color = palette.gutterText, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onCreate(name.ifBlank { selected.title }, selected) },
                modifier = Modifier.testTag("create_project_confirm_btn")
            ) { Text("Create") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun CreateSnippetDialog(
    onDismiss: () -> Unit,
    onCreate: (String, String, CodeLanguage, String) -> Unit
) {
    var prefix by remember { mutableStateOf("") }
    var title by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    var language by remember { mutableStateOf(CodeLanguage.JAVASCRIPT) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New Custom Snippet") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = prefix,
                    onValueChange = { prefix = it },
                    label = { Text("Trigger Prefix (e.g. clog)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(CodeLanguage.entries, key = { it.name }) { lang ->
                        ToggleChipSmall(lang.shortBadge, language == lang) { language = lang }
                    }
                }
                OutlinedTextField(
                    value = body,
                    onValueChange = { body = it },
                    label = { Text("Code Body") },
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(onClick = {
                if (prefix.isNotBlank() && body.isNotBlank()) {
                    onCreate(prefix, title, language, body)
                }
            }) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
