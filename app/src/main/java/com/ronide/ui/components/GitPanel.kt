package com.ronide.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.NewReleases
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ronide.R
import com.ronide.data.git.GitHubApiClient
import com.ronide.data.model.GitCommit
import com.ronide.data.model.GitFileChange
import com.ronide.data.model.GitHubAccount
import com.ronide.data.model.GitHubRemoteCommit
import com.ronide.data.model.GitHubWorkflowRun
import com.ronide.data.model.GitRepoState
import com.ronide.data.templates.WorkflowTemplateItem
import com.ronide.ui.theme.LocalSyntaxPalette
import com.ronide.ui.viewmodel.GitHubHubState

@Composable
fun GitPanelContent(
    gitState: GitRepoState,
    hubState: GitHubHubState,
    activeProjectName: String,
    activeAccount: GitHubAccount?,
    localHistoryCount: Int,
    onInitRepo: (String) -> Unit,
    onRefresh: () -> Unit,
    onToggleStage: (String) -> Unit,
    onStageAll: (Boolean) -> Unit,
    onCommit: (String) -> Unit,
    onOpenDiff: (GitFileChange) -> Unit,
    onOpenCommitDiff: (GitCommit) -> Unit,
    onOpenRemoteCommitDiff: (GitHubRemoteCommit) -> Unit,
    onSelectRemoteCommitBranch: (String) -> Unit,
    onLoadMoreRemoteCommits: () -> Unit,
    onDiscardChange: (GitFileChange) -> Unit,
    onCreateBranch: (String) -> Unit,
    onCheckoutBranch: (String) -> Unit,
    onMergeBranch: (String) -> Unit,
    onDeleteBranch: (String) -> Unit,
    onCheckoutRemoteBranch: (String) -> Unit,
    onSetRemote: (String) -> Unit,
    onCreateGitHubRepo: (name: String, description: String, isPrivate: Boolean, linkAndPush: Boolean) -> Unit,
    onAddGitHubAccount: (token: String, label: String) -> Unit,
    onRefreshMyRepos: () -> Unit,
    onPullRemote: (fastForwardOnly: Boolean) -> Unit,
    onPushRemote: (message: String, force: Boolean) -> Unit,
    onStashSave: (String) -> Unit,
    onStashPop: (String) -> Unit,
    onStashDrop: (String) -> Unit,
    onDispatchWorkflow: (Long) -> Unit,
    onOpenWorkflowRunLogs: (GitHubWorkflowRun) -> Unit,
    onRerunWorkflow: (Long) -> Unit,
    onCancelWorkflow: (Long) -> Unit,
    onCreateWorkflowTemplate: (WorkflowTemplateItem) -> Unit,
    onOpenCloneDialog: () -> Unit,
    onOpenGitHubHub: () -> Unit,
    onOpenGitHubReleases: () -> Unit = onOpenGitHubHub,
    onOpenLocalHistory: () -> Unit,
    onFixGitCli: () -> Unit = {}
) {
    val palette = LocalSyntaxPalette.current
    var subTab by remember { mutableIntStateOf(0) } // 0=Changes, 1=Branches, 2=Commits, 3=Remotes, 4=Workflows, 5=Stash
    var commitMsg by remember { mutableStateOf("") }
    var showBranchDialog by remember { mutableStateOf(false) }
    var showRemoteDialog by remember { mutableStateOf(false) }
    var showCreateRepoDialog by remember { mutableStateOf(false) }
    var showAddAccountDialog by remember { mutableStateOf(false) }
    var showForcePushConfirm by remember { mutableStateOf(false) }
    var deleteBranchTarget by remember { mutableStateOf<String?>(null) }

    val parsedRemote = remember(gitState.remoteUrl) { GitHubApiClient.parseOwnerRepo(gitState.remoteUrl) }
    val hasRemote = parsedRemote != null

    Column(modifier = Modifier.fillMaxSize()) {
        // Polished Git & GitHub Integration Header Card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.gutterBg)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(if (hasRemote) palette.runGreen else Color(0xFFFBBF24))
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = parsedRemote?.let { "${it.first}/${it.second}" } ?: "Git & GitHub",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = palette.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (gitState.isInitialized) {
                                "Branch: ${gitState.currentBranch}" + if (activeAccount != null) " • @${activeAccount.username}" else ""
                            } else {
                                if (activeAccount != null) "@${activeAccount.username} • Not initialized" else "Repository not initialized"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.gutterText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (gitState.isSyncing || hubState.isLoading) {
                        FlatBusyTag(text = "SYNC", color = palette.accent)
                        Spacer(Modifier.width(4.dp))
                    }
                    IconButton(onClick = onRefresh, modifier = Modifier.size(32.dp).testTag("git_panel_refresh_btn")) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Refresh Git & GitHub", tint = palette.accent, modifier = Modifier.size(17.dp))
                    }
                    IconButton(onClick = onOpenLocalHistory, modifier = Modifier.size(32.dp).testTag("git_panel_local_history_btn")) {
                        Icon(Icons.Rounded.History, contentDescription = "Local File History ($localHistoryCount)", tint = palette.gutterText, modifier = Modifier.size(17.dp))
                    }
                    IconButton(onClick = onOpenGitHubReleases, modifier = Modifier.size(32.dp).testTag("git_panel_releases_btn")) {
                        Icon(Icons.Rounded.NewReleases, contentDescription = "GitHub Releases", tint = Color(0xFFFBBF24), modifier = Modifier.size(17.dp))
                    }
                    IconButton(onClick = onOpenGitHubHub, modifier = Modifier.size(32.dp).testTag("git_panel_github_hub_btn")) {
                        Icon(
                            painter = painterResource(R.drawable.ic_github),
                            contentDescription = "Open GitHub Studio",
                            tint = palette.textPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            // Quick account / no-remote action bar
            if (activeAccount == null || (gitState.isInitialized && !hasRemote)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (activeAccount == null) {
                        OutlinedButton(
                            onClick = { showAddAccountDialog = true },
                            modifier = Modifier.weight(1f).height(32.dp).testTag("git_panel_sign_in_btn")
                        ) {
                            Icon(Icons.Rounded.AccountCircle, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Sign in GitHub", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                        }
                    }
                    if (gitState.isInitialized && !hasRemote) {
                        Button(
                            onClick = {
                                if (activeAccount == null) showAddAccountDialog = true else showCreateRepoDialog = true
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = palette.runGreen, contentColor = Color(0xFF042F1E)),
                            modifier = Modifier.weight(1f).height(32.dp).testTag("git_panel_quick_create_repo_btn")
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Create Repo", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, maxLines = 1)
                        }
                    }
                }
            }
        }
        HorizontalDivider(color = palette.borderSubtle)

        val brokenReason = gitState.gitCliBrokenReason
        if (brokenReason != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 6.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(palette.diffRemoveBg)
                    .border(1.dp, palette.diffRemoveText.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                    .padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)
                    .testTag("git_broken_cli_banner"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Warning,
                    contentDescription = "Git CLI unavailable",
                    tint = palette.diffRemoveText,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = brokenReason,
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.diffRemoveText,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    onClick = onFixGitCli,
                    modifier = Modifier.testTag("git_fix_cli_btn")
                ) {
                    Text(
                        text = "Fix Git",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = palette.accent
                    )
                }
            }
        }

        if (!gitState.isInitialized) {
            Column(
                modifier = Modifier.fillMaxSize().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Source Control & GitHub", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = palette.textPrimary)
                Text(
                    "Initialize Git to manage local & remote branches, browse full commit history, configure remotes, create GitHub repos, and inspect Actions workflow logs.",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.gutterText
                )
                Button(
                    onClick = { onInitRepo("") },
                    colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = Color(0xFF062033)),
                    modifier = Modifier.fillMaxWidth().height(40.dp).testTag("git_init_btn")
                ) {
                    Icon(Icons.Rounded.AccountTree, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Initialize Git Repository", fontWeight = FontWeight.Bold)
                }
                Button(
                    onClick = {
                        if (activeAccount == null) showAddAccountDialog = true else showCreateRepoDialog = true
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = palette.runGreen, contentColor = Color(0xFF042F1E)),
                    modifier = Modifier.fillMaxWidth().height(40.dp).testTag("git_init_create_github_repo_btn")
                ) {
                    Icon(Icons.Rounded.CloudUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (activeAccount == null) "Sign In & Create GitHub Repo" else "Create & Push to GitHub Repo", fontWeight = FontWeight.Bold)
                }
                OutlinedButton(
                    onClick = onOpenCloneDialog,
                    modifier = Modifier.fillMaxWidth().height(38.dp).testTag("git_clone_from_panel_btn")
                ) {
                    Icon(Icons.Rounded.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Clone from GitHub URL")
                }
            }
        } else {
            // Pull / FF Pull / Push / Force Sync Strip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.surfaceChrome)
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                val canPull = hasRemote && !gitState.isSyncing
                val canPush = hasRemote && !gitState.isSyncing && !gitState.pullRequired &&
                    (gitState.aheadCount > 0 || gitState.hasUnpushedCommits || gitState.changes.isNotEmpty())
                val pushLabel = if (gitState.aheadCount > 0) "Push (${gitState.aheadCount})" else "Push"
                GitSyncChip(
                    label = "Pull",
                    icon = Icons.Rounded.CloudDownload,
                    tint = palette.accent,
                    enabled = canPull,
                    modifier = Modifier.weight(1f).testTag("git_pull_btn"),
                    onClick = { onPullRemote(false) }
                )
                GitSyncChip(
                    label = "FF Pull",
                    icon = Icons.Rounded.FastForward,
                    tint = palette.accent,
                    enabled = canPull,
                    modifier = Modifier.weight(1f).testTag("git_ff_pull_btn"),
                    onClick = { onPullRemote(true) }
                )
                GitSyncChip(
                    label = pushLabel,
                    icon = Icons.Rounded.CloudUpload,
                    tint = palette.runGreen,
                    enabled = canPush,
                    modifier = Modifier.weight(1f).testTag("git_push_btn"),
                    onClick = { onPushRemote(commitMsg, false) }
                )
                GitSyncChip(
                    label = "Force",
                    icon = Icons.Rounded.Bolt,
                    tint = palette.diffRemoveText,
                    enabled = canPull,
                    modifier = Modifier.weight(1f).testTag("git_force_push_btn"),
                    onClick = { showForcePushConfirm = true }
                )
            }

            if (hasRemote && gitState.pullRequired && !gitState.isSyncing) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp)
                        .padding(bottom = 6.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(palette.diffRemoveBg)
                        .border(1.dp, palette.diffRemoveText.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 7.dp)
                        .testTag("git_pull_required_banner"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CloudDownload,
                        contentDescription = "Pull required",
                        tint = palette.diffRemoveText,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "Remote has new commits. Pull first before pushing.",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.diffRemoveText,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f)
                    )
                    Surface(
                        color = palette.accent,
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { onPullRemote(false) }
                            .testTag("git_pull_first_btn")
                    ) {
                        Text(
                            text = "Pull Now",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimary,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                        )
                    }
                }
            }

            if (gitState.isSyncing) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.surfaceChrome)
                        .padding(horizontal = 10.dp)
                        .padding(bottom = 8.dp)
                        .testTag("git_sync_progress_container"),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    val progress = gitState.syncProgress
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = gitState.syncStatusText.ifBlank { "Syncing with remote..." },
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (progress != null) {
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "${(progress.coerceIn(0f, 1f) * 100).toInt()}%",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = palette.accent
                            )
                        }
                    }
                    if (progress != null) {
                        LinearProgressIndicator(
                            progress = { progress.coerceIn(0f, 1f) },
                            color = palette.accent,
                            trackColor = palette.surfaceElevated,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .testTag("git_sync_progress_bar")
                        )
                    } else {
                        LinearProgressIndicator(
                            color = palette.accent,
                            trackColor = palette.surfaceElevated,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .testTag("git_sync_progress_bar")
                        )
                    }
                }
            }

            // Full-Label Scrollable Section Tabs (Zero Truncated Micro-Labels)
            val tabs = listOf(
                GitTabItem("Changes", gitState.changes.size),
                GitTabItem("Branches", (gitState.branches + hubState.remoteBranches).distinct().size),
                GitTabItem("Commits", if (hasRemote) hubState.remoteCommits.size else gitState.commits.size),
                GitTabItem("Remotes", if (hasRemote) 1 else 0),
                GitTabItem("Workflows", hubState.workflowRuns.size),
                GitTabItem("Stash", gitState.stashes.size)
            )

            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.surfaceChrome)
                    .padding(horizontal = 10.dp)
                    .padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                itemsIndexed(tabs) { idx, item ->
                    val selected = subTab == idx
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(9.dp))
                            .background(if (selected) palette.accent else palette.surfaceElevated)
                            .border(1.dp, if (selected) palette.accent else palette.borderSubtle, RoundedCornerShape(9.dp))
                            .clickable { subTab = idx }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                            .testTag("git_subtab_${item.label.lowercase()}"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text(
                            text = item.label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) Color(0xFF062033) else palette.textPrimary
                        )
                        if (item.count > 0) {
                            Surface(
                                color = if (selected) Color(0xFF062033).copy(alpha = 0.22f) else palette.accent.copy(alpha = 0.16f),
                                shape = RoundedCornerShape(5.dp)
                            ) {
                                Text(
                                    text = item.count.toString(),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = if (selected) Color(0xFF062033) else palette.accent,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                )
                            }
                        }
                    }
                }
            }
            HorizontalDivider(color = palette.borderSubtle)

            when (subTab) {
                0 -> GitChangesSection(
                    gitState = gitState,
                    commitMsg = commitMsg,
                    onCommitMsgChange = { commitMsg = it },
                    onCommit = onCommit,
                    onStageAll = onStageAll,
                    onToggleStage = onToggleStage,
                    onStashSave = onStashSave,
                    onOpenDiff = onOpenDiff,
                    onDiscardChange = onDiscardChange
                )

                1 -> GitBranchesSection(
                    gitState = gitState,
                    remoteBranches = hubState.remoteBranches,
                    hasRemote = hasRemote,
                    isLoadingRemote = hubState.isLoading,
                    onNewBranchClick = { showBranchDialog = true },
                    onRefreshRemote = onRefresh,
                    onCheckoutLocal = onCheckoutBranch,
                    onMergeLocal = onMergeBranch,
                    onDeleteLocal = { deleteBranchTarget = it },
                    onCheckoutRemote = onCheckoutRemoteBranch,
                    onOpenRemotesTab = { subTab = 3 }
                )

                2 -> GitCommitsSection(
                    gitState = gitState,
                    hubState = hubState,
                    hasRemote = hasRemote,
                    onSelectCommitBranch = onSelectRemoteCommitBranch,
                    onRefreshCommits = onRefresh,
                    onLoadMoreRemoteCommits = onLoadMoreRemoteCommits,
                    onOpenRemoteCommitDiff = onOpenRemoteCommitDiff,
                    onOpenLocalCommitDiff = onOpenCommitDiff
                )

                3 -> GitRemotesSection(
                    gitState = gitState,
                    hubState = hubState,
                    activeAccount = activeAccount,
                    onEditRemoteClick = { showRemoteDialog = true },
                    onRemoveRemote = { onSetRemote("") },
                    onCreateRepoClick = {
                        if (activeAccount == null) showAddAccountDialog = true else showCreateRepoDialog = true
                    },
                    onCloneRepoClick = onOpenCloneDialog,
                    onConnectAccountClick = { showAddAccountDialog = true },
                    onSelectExistingRepo = { url -> onSetRemote(url) },
                    onRefreshMyRepos = onRefreshMyRepos
                )

                4 -> GitWorkflowsSection(
                    gitState = gitState,
                    hubState = hubState,
                    hasRemote = hasRemote,
                    onRefreshWorkflows = onRefresh,
                    onDispatchWorkflow = onDispatchWorkflow,
                    onOpenRunLogs = onOpenWorkflowRunLogs,
                    onRerunWorkflow = onRerunWorkflow,
                    onCancelWorkflow = onCancelWorkflow,
                    onCreateWorkflowTemplate = onCreateWorkflowTemplate,
                    onCreateRepoClick = {
                        if (activeAccount == null) showAddAccountDialog = true else showCreateRepoDialog = true
                    },
                    onOpenRemotesTab = { subTab = 3 }
                )

                else -> GitStashSection(
                    gitState = gitState,
                    onStashPop = onStashPop,
                    onStashDrop = onStashDrop
                )
            }
        }
    }

    if (showBranchDialog) {
        var newBranchName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showBranchDialog = false },
            title = { Text("Create New Branch") },
            text = {
                OutlinedTextField(
                    value = newBranchName,
                    onValueChange = { newBranchName = it },
                    label = { Text("Branch name") },
                    placeholder = { Text("feature/ui-update") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (newBranchName.isNotBlank()) {
                            onCreateBranch(newBranchName)
                            showBranchDialog = false
                        }
                    },
                    enabled = newBranchName.isNotBlank()
                ) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { showBranchDialog = false }) { Text("Cancel") } }
        )
    }

    if (showRemoteDialog) {
        var remoteInput by remember(gitState.remoteUrl) { mutableStateOf(gitState.remoteUrl) }
        AlertDialog(
            onDismissRequest = { showRemoteDialog = false },
            title = { Text("Remote Origin (GitHub)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Set or change the GitHub repository URL for Pull, Push, Branches, Commits, and Workflows.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = remoteInput,
                        onValueChange = { remoteInput = it },
                        label = { Text("Repository URL") },
                        placeholder = { Text("https://github.com/owner/repo") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("git_remote_url_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onSetRemote(remoteInput)
                        showRemoteDialog = false
                    },
                    modifier = Modifier.testTag("git_save_remote_btn")
                ) { Text("Save Remote") }
            },
            dismissButton = { TextButton(onClick = { showRemoteDialog = false }) { Text("Cancel") } }
        )
    }

    if (showCreateRepoDialog) {
        CreateGitHubRepoDialog(
            defaultName = activeProjectName,
            onDismiss = { showCreateRepoDialog = false },
            onCreate = { name, desc, isPriv, linkAndPush ->
                onCreateGitHubRepo(name, desc, isPriv, linkAndPush)
                showCreateRepoDialog = false
            }
        )
    }

    if (showAddAccountDialog) {
        AddGitHubAccountDialog(
            onDismiss = { showAddAccountDialog = false },
            onAdd = { token, label ->
                onAddGitHubAccount(token, label)
                showAddAccountDialog = false
            }
        )
    }

    deleteBranchTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteBranchTarget = null },
            title = { Text("Delete Branch '$target'?") },
            text = { Text("This deletes the local branch reference '$target'. Remote branches on GitHub are not affected.") },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteBranch(target)
                        deleteBranchTarget = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = palette.diffRemoveText, contentColor = Color.White)
                ) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deleteBranchTarget = null }) { Text("Cancel") } }
        )
    }

    if (showForcePushConfirm) {
        AlertDialog(
            onDismissRequest = { showForcePushConfirm = false },
            title = { Text("Force Push (--force)?") },
            text = {
                Text("This will overwrite remote branch '${gitState.currentBranch}' on GitHub even if remote commits are ahead. Are you sure?")
            },
            confirmButton = {
                Button(
                    onClick = {
                        onPushRemote(commitMsg, true)
                        showForcePushConfirm = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = palette.diffRemoveText, contentColor = Color.White)
                ) { Text("Force Push") }
            },
            dismissButton = { TextButton(onClick = { showForcePushConfirm = false }) { Text("Cancel") } }
        )
    }
}

private data class GitTabItem(val label: String, val count: Int)

@Composable
private fun GitSyncChip(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: Color,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val palette = LocalSyntaxPalette.current
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(palette.surfaceElevated)
            .border(1.dp, palette.borderSubtle, RoundedCornerShape(8.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 7.dp, horizontal = 4.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = label, tint = if (enabled) tint else palette.gutterText, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(3.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Medium, color = if (enabled) palette.textPrimary else palette.gutterText, maxLines = 1)
    }
}
