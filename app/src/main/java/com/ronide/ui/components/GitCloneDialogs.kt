package com.ronide.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ronide.data.git.CloneStage
import com.ronide.data.git.GitCloneNotificationHelper
import com.ronide.data.model.GitHubRepoItem
import com.ronide.ui.theme.LocalSyntaxPalette
import com.ronide.ui.viewmodel.CloneProgressState
import com.ronide.ui.viewmodel.GitHubHubState

@Composable
fun CloneRepoDialog(
    gitHubHub: GitHubHubState,
    onDismiss: () -> Unit,
    onClone: (url: String, branch: String, token: String) -> Unit,
    onSelectAccount: (String) -> Unit,
    onRefreshRepos: () -> Unit,
    onAddAccount: (token: String, label: String) -> Unit,
    onOpenGitHubHub: () -> Unit
) {
    val palette = LocalSyntaxPalette.current
    // 0 = From Accounts, 1 = Manual URL
    var selectedTab by remember {
        mutableIntStateOf(if (gitHubHub.accounts.isNotEmpty()) 0 else 1)
    }
    var searchQuery by remember { mutableStateOf("") }
    var repoUrl by remember { mutableStateOf("") }
    var branch by remember { mutableStateOf("") }
    var token by remember { mutableStateOf("") }
    var showAddAccountDialog by remember { mutableStateOf(false) }

    val activeAccount = gitHubHub.activeAccount

    LaunchedEffect(selectedTab, gitHubHub.activeAccountId, gitHubHub.accounts.size) {
        if (selectedTab == 0 && activeAccount != null && gitHubHub.myRepos.isEmpty() && !gitHubHub.isLoading) {
            onRefreshRepos()
        }
    }

    val filteredRepos = remember(gitHubHub.myRepos, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) {
            gitHubHub.myRepos
        } else {
            gitHubHub.myRepos.filter { repo ->
                repo.name.contains(q, ignoreCase = true) ||
                    repo.fullName.contains(q, ignoreCase = true) ||
                    repo.description.contains(q, ignoreCase = true) ||
                    repo.language.contains(q, ignoreCase = true)
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 24.dp)
                .widthIn(max = 520.dp),
            shape = RoundedCornerShape(18.dp),
            color = palette.surfaceChrome,
            border = BorderStroke(1.dp, palette.borderSubtle),
            tonalElevation = 6.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(palette.accent.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CloudDownload,
                            contentDescription = "Clone repository",
                            tint = palette.accent,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Clone from GitHub",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.textPrimary
                        )
                        Text(
                            text = "Pick from your GitHub accounts or paste a URL",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.gutterText
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(36.dp).testTag("clone_dialog_close_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Close",
                            tint = palette.gutterText
                        )
                    }
                }

                // Segmented 2-tab selector
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(palette.gutterBg)
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    CloneModeTabButton(
                        label = "From Accounts (${gitHubHub.accounts.size})",
                        icon = Icons.Rounded.Hub,
                        selected = selectedTab == 0,
                        tag = "clone_tab_accounts",
                        modifier = Modifier.weight(1f),
                        onClick = { selectedTab = 0 }
                    )
                    CloneModeTabButton(
                        label = "Manual URL",
                        icon = Icons.Rounded.Link,
                        selected = selectedTab == 1,
                        tag = "clone_tab_url",
                        modifier = Modifier.weight(1f),
                        onClick = { selectedTab = 1 }
                    )
                }

                if (selectedTab == 0) {
                    // FROM ACCOUNTS TAB
                    if (gitHubHub.accounts.isEmpty()) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            color = palette.surfaceElevated,
                            border = BorderStroke(1.dp, palette.borderSubtle)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(18.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AccountCircle,
                                    contentDescription = null,
                                    tint = palette.accent,
                                    modifier = Modifier.size(40.dp)
                                )
                                Text(
                                    text = "No GitHub Account Signed In",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.textPrimary
                                )
                                Text(
                                    text = "Connect your GitHub account to browse and clone your public & private repositories in one tap.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = palette.gutterText
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Button(
                                        onClick = { showAddAccountDialog = true },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = palette.accent,
                                            contentColor = Color(0xFF062033)
                                        ),
                                        modifier = Modifier.weight(1f).testTag("clone_add_account_btn")
                                    ) {
                                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Add Account")
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            onDismiss()
                                            onOpenGitHubHub()
                                        },
                                        modifier = Modifier.weight(1f).testTag("clone_open_github_hub_btn")
                                    ) {
                                        Text("GitHub Hub")
                                    }
                                }
                            }
                        }
                    } else {
                        // Account Switcher Row
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            items(gitHubHub.accounts, key = { it.id }) { account ->
                                val isSelected = account.id == activeAccount?.id
                                Surface(
                                    shape = RoundedCornerShape(20.dp),
                                    color = if (isSelected) palette.accent.copy(alpha = 0.2f) else palette.surfaceElevated,
                                    border = BorderStroke(
                                        1.dp,
                                        if (isSelected) palette.accent else palette.borderSubtle
                                    ),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(20.dp))
                                        .clickable { onSelectAccount(account.id) }
                                        .testTag("clone_account_chip_${account.username}")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.AccountCircle,
                                            contentDescription = null,
                                            tint = if (isSelected) palette.accent else palette.gutterText,
                                            modifier = Modifier.size(15.dp)
                                        )
                                        Text(
                                            text = "@${account.username}",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                            color = if (isSelected) palette.accent else palette.textPrimary
                                        )
                                    }
                                }
                            }
                            item(key = "add_account_chip") {
                                Surface(
                                    shape = RoundedCornerShape(20.dp),
                                    color = palette.gutterBg,
                                    border = BorderStroke(1.dp, palette.borderSubtle),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(20.dp))
                                        .clickable { showAddAccountDialog = true }
                                        .testTag("clone_add_more_account_chip")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Add,
                                            contentDescription = "Add GitHub Account",
                                            tint = palette.gutterText,
                                            modifier = Modifier.size(15.dp)
                                        )
                                        Text(
                                            text = "Add",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = palette.gutterText
                                        )
                                    }
                                }
                            }
                        }

                        // Search + Refresh row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                placeholder = { Text("Search repositories...", fontSize = 13.sp) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.Search,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                },
                                trailingIcon = {
                                    if (searchQuery.isNotEmpty()) {
                                        IconButton(onClick = { searchQuery = "" }) {
                                            Icon(Icons.Rounded.Close, contentDescription = "Clear search", modifier = Modifier.size(16.dp))
                                        }
                                    }
                                },
                                singleLine = true,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("clone_repo_search_input")
                            )
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = palette.surfaceElevated,
                                border = BorderStroke(1.dp, palette.borderSubtle)
                            ) {
                                IconButton(
                                    onClick = onRefreshRepos,
                                    enabled = !gitHubHub.isLoading,
                                    modifier = Modifier.size(48.dp).testTag("clone_refresh_repos_btn")
                                ) {
                                    if (gitHubHub.isLoading) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(18.dp),
                                            strokeWidth = 2.dp,
                                            color = palette.accent
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Rounded.Refresh,
                                            contentDescription = "Refresh repositories",
                                            tint = palette.accent
                                        )
                                    }
                                }
                            }
                        }

                        // Repo list count
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (gitHubHub.isLoading && gitHubHub.myRepos.isEmpty()) {
                                    "Loading repositories..."
                                } else {
                                    "${filteredRepos.size} of ${gitHubHub.myRepos.size} repositories"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.gutterText
                            )
                            if (activeAccount != null) {
                                Text(
                                    text = activeAccount.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.accent
                                )
                            }
                        }

                        // Scrollable Repositories List
                        if (gitHubHub.isLoading && gitHubHub.myRepos.isEmpty()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(160.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(28.dp),
                                        color = palette.accent,
                                        strokeWidth = 2.5.dp
                                    )
                                    Text(
                                        text = "Fetching projects from @${activeAccount?.username.orEmpty()}...",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = palette.gutterText
                                    )
                                }
                            }
                        } else if (filteredRepos.isEmpty()) {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(10.dp),
                                color = palette.surfaceElevated
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = if (searchQuery.isNotBlank()) "No repositories match \"$searchQuery\"" else "No repositories found",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = palette.textPrimary
                                    )
                                    if (!gitHubHub.errorMessage.isNullOrBlank()) {
                                        Text(
                                            text = gitHubHub.errorMessage,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.error
                                        )
                                    }
                                    TextButton(onClick = onRefreshRepos) {
                                        Text("Reload")
                                    }
                                }
                            }
                        } else {
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 310.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(filteredRepos, key = { it.id }) { repo ->
                                    AccountRepoCloneRow(
                                        repo = repo,
                                        onCloneClick = {
                                            onClone(repo.htmlUrl, repo.defaultBranch, "")
                                        }
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(onClick = onDismiss) {
                            Text("Close")
                        }
                    }
                } else {
                    // MANUAL URL TAB
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = repoUrl,
                            onValueChange = { repoUrl = it },
                            label = { Text("Repository URL") },
                            placeholder = { Text("https://github.com/owner/repo") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("clone_url_input")
                        )
                        OutlinedTextField(
                            value = branch,
                            onValueChange = { branch = it },
                            label = { Text("Branch (optional)") },
                            placeholder = { Text("Auto-detect default branch") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("clone_branch_input")
                        )
                        OutlinedTextField(
                            value = token,
                            onValueChange = { token = it },
                            label = { Text("Personal Access Token (optional)") },
                            placeholder = {
                                Text(
                                    if (activeAccount != null) {
                                        "Leave blank to use @${activeAccount.username}"
                                    } else {
                                        "Required only for private repos"
                                    }
                                )
                            },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("clone_token_input")
                        )
                        if (activeAccount != null && token.isBlank()) {
                            Text(
                                text = "Signed in as @${activeAccount.username} — private repos from this account will authenticate automatically.",
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.runGreen
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(onClick = onDismiss) {
                            Text("Cancel")
                        }
                        Spacer(Modifier.width(8.dp))
                        Button(
                            onClick = {
                                if (repoUrl.isNotBlank()) {
                                    onClone(repoUrl.trim(), branch.trim(), token.trim())
                                }
                            },
                            enabled = repoUrl.isNotBlank(),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = palette.accent,
                                contentColor = Color(0xFF062033)
                            ),
                            modifier = Modifier.testTag("clone_confirm_btn")
                        ) {
                            Icon(Icons.Rounded.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Clone Repository")
                        }
                    }
                }
            }
        }
    }

    if (showAddAccountDialog) {
        InlineAddGitHubAccountDialog(
            onDismiss = { showAddAccountDialog = false },
            onConfirm = { pat, label ->
                showAddAccountDialog = false
                onAddAccount(pat, label)
                selectedTab = 0
            }
        )
    }
}

@Composable
private fun CloneModeTabButton(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    tag: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val palette = LocalSyntaxPalette.current
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) palette.surfaceElevated else Color.Transparent)
            .border(
                width = if (selected) 1.dp else 0.dp,
                color = if (selected) palette.accent.copy(alpha = 0.55f) else Color.Transparent,
                shape = RoundedCornerShape(8.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 9.dp)
            .testTag(tag),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (selected) palette.accent else palette.gutterText,
            modifier = Modifier.size(15.dp)
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) palette.textPrimary else palette.gutterText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun AccountRepoCloneRow(
    repo: GitHubRepoItem,
    onCloneClick: () -> Unit
) {
    val palette = LocalSyntaxPalette.current
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = palette.surfaceElevated,
        border = BorderStroke(1.dp, palette.borderSubtle)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = repo.name,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Surface(
                        shape = RoundedCornerShape(5.dp),
                        color = if (repo.isPrivate) {
                            Color(0xFFF59E0B).copy(alpha = 0.18f)
                        } else {
                            palette.runGreen.copy(alpha = 0.16f)
                        }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Icon(
                                imageVector = if (repo.isPrivate) Icons.Rounded.Lock else Icons.Rounded.Public,
                                contentDescription = null,
                                tint = if (repo.isPrivate) Color(0xFFF59E0B) else palette.runGreen,
                                modifier = Modifier.size(10.dp)
                            )
                            Text(
                                text = if (repo.isPrivate) "Private" else "Public",
                                style = MaterialTheme.typography.labelSmall,
                                fontSize = 10.sp,
                                color = if (repo.isPrivate) Color(0xFFF59E0B) else palette.runGreen
                            )
                        }
                    }
                }

                if (repo.description.isNotBlank()) {
                    Text(
                        text = repo.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.gutterText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AccountTree,
                            contentDescription = null,
                            tint = palette.gutterText,
                            modifier = Modifier.size(12.dp)
                        )
                        Text(
                            text = repo.defaultBranch.ifBlank { "main" },
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.gutterText
                        )
                    }
                    if (repo.language.isNotBlank()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(palette.accent)
                            )
                            Text(
                                text = repo.language,
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.gutterText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    if (repo.stars > 0) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Star,
                                contentDescription = null,
                                tint = Color(0xFFFBBF24),
                                modifier = Modifier.size(12.dp)
                            )
                            Text(
                                text = repo.stars.toString(),
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.gutterText
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.width(8.dp))

            Button(
                onClick = onCloneClick,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = palette.accent,
                    contentColor = Color(0xFF062033)
                ),
                modifier = Modifier
                    .height(36.dp)
                    .testTag("clone_account_repo_btn_${repo.name}")
            ) {
                Icon(Icons.Rounded.CloudDownload, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(4.dp))
                Text("Clone", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun InlineAddGitHubAccountDialog(
    onDismiss: () -> Unit,
    onConfirm: (token: String, label: String) -> Unit
) {
    var label by remember { mutableStateOf("") }
    var pat by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add GitHub Account") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Enter a GitHub Personal Access Token (classic 'repo' scope or fine-grained repository read/write access).",
                    style = MaterialTheme.typography.bodySmall
                )
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("Account Label (optional)") },
                    placeholder = { Text("Personal / Work") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = pat,
                    onValueChange = { pat = it },
                    label = { Text("Personal Access Token") },
                    placeholder = { Text("ghp_... or github_pat_...") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("inline_add_account_token_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { if (pat.isNotBlank()) onConfirm(pat.trim(), label.trim()) },
                enabled = pat.isNotBlank(),
                modifier = Modifier.testTag("inline_add_account_confirm_btn")
            ) {
                Text("Sign In")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
fun CloneProgressDialog(
    state: CloneProgressState,
    onHideToBackground: () -> Unit,
    onCancel: () -> Unit,
    onDismiss: () -> Unit,
    onRetry: () -> Unit
) {
    val palette = LocalSyntaxPalette.current
    val animatedProgress by animateFloatAsState(
        targetValue = (state.percent.coerceIn(0, 100) / 100f),
        label = "clone_progress_anim"
    )
    val isCompleted = state.stage == CloneStage.COMPLETED
    val isFailed = state.stage == CloneStage.FAILED
    val accentTint = when {
        isCompleted -> palette.runGreen
        isFailed -> MaterialTheme.colorScheme.error
        else -> palette.accent
    }

    Dialog(
        onDismissRequest = {
            if (state.isActive) onHideToBackground() else onDismiss()
        },
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = !state.isActive,
            usePlatformDefaultWidth = false
        )
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .widthIn(max = 460.dp)
                .testTag("clone_progress_dialog"),
            shape = RoundedCornerShape(18.dp),
            color = palette.surfaceChrome,
            border = BorderStroke(1.dp, palette.borderSubtle),
            tonalElevation = 8.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(accentTint.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = when {
                                isCompleted -> Icons.Rounded.CheckCircle
                                isFailed -> Icons.Rounded.ErrorOutline
                                else -> Icons.Rounded.CloudDownload
                            },
                            contentDescription = null,
                            tint = accentTint,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = when {
                                isCompleted -> "Repository Cloned"
                                isFailed -> "Clone Failed"
                                else -> "Cloning Repository"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.textPrimary
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = state.repoName,
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.gutterText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            if (state.branch.isNotBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(4.dp),
                                    color = palette.surfaceElevated
                                ) {
                                    Text(
                                        text = state.branch,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = palette.accent,
                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                    )
                                }
                            }
                        }
                    }
                    Text(
                        text = "${state.percent.coerceIn(0, 100)}%",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = accentTint,
                        modifier = Modifier.testTag("clone_progress_percent")
                    )
                }

                // Stage label + Progress Bar
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = state.stageLabel,
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.textPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )

                    if (state.indeterminate && state.isActive) {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(4.dp)),
                            color = accentTint,
                            trackColor = palette.gutterBg,
                            strokeCap = StrokeCap.Round
                        )
                    } else {
                        LinearProgressIndicator(
                            progress = { animatedProgress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(4.dp)),
                            color = accentTint,
                            trackColor = palette.gutterBg,
                            strokeCap = StrokeCap.Round
                        )
                    }
                }

                // Live Stats Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val downloadStat = when {
                        state.bytesDownloaded > 0L && state.totalBytes > 0L ->
                            "${GitCloneNotificationHelper.formatBytes(state.bytesDownloaded)} / ${GitCloneNotificationHelper.formatBytes(state.totalBytes)}"
                        state.bytesDownloaded > 0L ->
                            GitCloneNotificationHelper.formatBytes(state.bytesDownloaded)
                        else -> "Waiting..."
                    }
                    val filesStat = when {
                        state.totalFiles > 0 -> "${state.extractedFiles} / ${state.totalFiles} files"
                        state.extractedFiles > 0 -> "${state.extractedFiles} files"
                        else -> "Pending..."
                    }
                    CloneStatTile(
                        label = "Downloaded",
                        value = downloadStat,
                        modifier = Modifier.weight(1f)
                    )
                    CloneStatTile(
                        label = "Files",
                        value = filesStat,
                        modifier = Modifier.weight(1f)
                    )
                }

                // Current file pill
                if (state.currentFile.isNotBlank() && state.isActive) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(8.dp),
                        color = palette.gutterBg,
                        border = BorderStroke(1.dp, palette.borderSubtle)
                    ) {
                        Text(
                            text = state.currentFile,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = palette.gutterText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                        )
                    }
                }

                // Error details
                if (isFailed && !state.errorMessage.isNullOrBlank()) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.error.copy(alpha = 0.12f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.4f))
                    ) {
                        Text(
                            text = state.errorMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }

                if (state.isActive) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.NotificationsActive,
                            contentDescription = null,
                            tint = palette.gutterText,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "Hide to keep coding — live progress stays in your notification bar.",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.gutterText
                        )
                    }
                }

                HorizontalDivider(color = palette.borderSubtle)

                // Footer Buttons
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    when {
                        state.isActive -> {
                            TextButton(
                                onClick = onCancel,
                                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                modifier = Modifier.testTag("clone_cancel_btn")
                            ) {
                                Text("Cancel")
                            }
                            Spacer(Modifier.width(8.dp))
                            Button(
                                onClick = onHideToBackground,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = palette.accent,
                                    contentColor = Color(0xFF062033)
                                ),
                                modifier = Modifier.testTag("clone_hide_btn")
                            ) {
                                Icon(Icons.Rounded.VisibilityOff, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Hide")
                            }
                        }

                        isCompleted -> {
                            Button(
                                onClick = onDismiss,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = palette.runGreen,
                                    contentColor = Color(0xFF052414)
                                ),
                                modifier = Modifier.testTag("clone_done_btn")
                            ) {
                                Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Done")
                            }
                        }

                        else -> {
                            TextButton(
                                onClick = onDismiss,
                                modifier = Modifier.testTag("clone_error_close_btn")
                            ) {
                                Text("Close")
                            }
                            Spacer(Modifier.width(8.dp))
                            Button(
                                onClick = onRetry,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = palette.accent,
                                    contentColor = Color(0xFF062033)
                                ),
                                modifier = Modifier.testTag("clone_retry_btn")
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Retry")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CloneStatTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    val palette = LocalSyntaxPalette.current
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = palette.surfaceElevated,
        border = BorderStroke(1.dp, palette.borderSubtle)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = palette.gutterText
            )
            Text(
                text = value,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold,
                color = palette.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun HiddenCloneBanner(
    state: CloneProgressState,
    onExpand: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalSyntaxPalette.current
    val animatedProgress by animateFloatAsState(
        targetValue = (state.percent.coerceIn(0, 100) / 100f),
        label = "hidden_clone_banner_anim"
    )

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .widthIn(max = 460.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onExpand)
            .testTag("hidden_clone_banner"),
        shape = RoundedCornerShape(14.dp),
        color = palette.surfaceElevated,
        border = BorderStroke(1.dp, palette.accent.copy(alpha = 0.55f)),
        shadowElevation = 6.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.CloudDownload,
                    contentDescription = "Cloning in background",
                    tint = palette.accent,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Cloning ${state.repoName}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val subtitle = when {
                        state.totalFiles > 0 -> "${state.extractedFiles}/${state.totalFiles} files · Tap to show"
                        state.bytesDownloaded > 0L -> "${GitCloneNotificationHelper.formatBytes(state.bytesDownloaded)} · Tap to show"
                        else -> "${state.stageLabel} · Tap to show"
                    }
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.gutterText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = "${state.percent.coerceIn(0, 100)}%",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = palette.accent
                )
                Spacer(Modifier.width(4.dp))
                IconButton(
                    onClick = onCancel,
                    modifier = Modifier.size(32.dp).testTag("hidden_clone_cancel_btn")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Cancel clone",
                        tint = palette.gutterText,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            if (state.indeterminate) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp)),
                    color = palette.accent,
                    trackColor = palette.gutterBg
                )
            } else {
                LinearProgressIndicator(
                    progress = { animatedProgress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp)),
                    color = palette.accent,
                    trackColor = palette.gutterBg
                )
            }
        }
    }
}
