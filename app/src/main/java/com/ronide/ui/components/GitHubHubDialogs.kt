package com.ronide.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.ronide.data.model.GitHubMergeMethod
import com.ronide.data.model.GitHubPullRequest
import com.ronide.data.model.GitHubRelease

@Composable
fun AddGitHubAccountDialog(
    onDismiss: () -> Unit,
    onAdd: (token: String, label: String) -> Unit
) {
    var label by remember { mutableStateOf("") }
    var token by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add GitHub Account") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Enter a GitHub Personal Access Token (classic with repo, workflow, gist scopes or fine-grained token). Your account will be verified via GitHub API.",
                    style = MaterialTheme.typography.bodySmall
                )
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("Account Label (optional)") },
                    placeholder = { Text("Personal, Work, OSS...") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("gh_account_label_input")
                )
                OutlinedTextField(
                    value = token,
                    onValueChange = { token = it },
                    label = { Text("GitHub Personal Access Token") },
                    placeholder = { Text("ghp_... or github_pat_...") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("gh_account_token_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { if (token.isNotBlank()) onAdd(token.trim(), label.trim()) },
                enabled = token.isNotBlank(),
                modifier = Modifier.testTag("gh_account_verify_btn")
            ) { Text("Verify & Add") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
fun CreateGitHubRepoDialog(
    defaultName: String,
    onDismiss: () -> Unit,
    onCreate: (name: String, description: String, isPrivate: Boolean, linkAndPush: Boolean) -> Unit
) {
    var name by remember { mutableStateOf(defaultName.replace(" ", "-").lowercase()) }
    var description by remember { mutableStateOf("") }
    var isPrivate by remember { mutableStateOf(false) }
    var linkAndPush by remember { mutableStateOf(true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Create GitHub Repository") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Repository Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("gh_new_repo_name_input")
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Description (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth().clickable { isPrivate = !isPrivate },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Private repository", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = isPrivate, onCheckedChange = { isPrivate = it })
                }
                Row(
                    modifier = Modifier.fillMaxWidth().clickable { linkAndPush = !linkAndPush },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(checked = linkAndPush, onCheckedChange = { linkAndPush = it })
                    Text("Link as origin & push active project", style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { if (name.isNotBlank()) onCreate(name.trim(), description.trim(), isPrivate, linkAndPush) },
                enabled = name.isNotBlank(),
                modifier = Modifier.testTag("gh_new_repo_confirm_btn")
            ) { Text("Create Repo") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun CreatePullRequestDialog(
    defaultHead: String,
    defaultBase: String,
    onDismiss: () -> Unit,
    onCreate: (title: String, body: String, head: String, base: String, draft: Boolean) -> Unit
) {
    var title by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    var head by remember { mutableStateOf(defaultHead) }
    var base by remember { mutableStateOf(defaultBase) }
    var draft by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Open Pull Request") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("PR Title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("gh_pr_title_input")
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = head,
                        onValueChange = { head = it },
                        label = { Text("Head (source)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = base,
                        onValueChange = { base = it },
                        label = { Text("Base (target)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                OutlinedTextField(
                    value = body,
                    onValueChange = { body = it },
                    label = { Text("Description") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth().clickable { draft = !draft },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(checked = draft, onCheckedChange = { draft = it })
                    Text("Create as Draft PR", style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { if (title.isNotBlank() && head.isNotBlank() && base.isNotBlank()) onCreate(title, body, head, base, draft) },
                enabled = title.isNotBlank() && head.isNotBlank() && base.isNotBlank(),
                modifier = Modifier.testTag("gh_pr_create_confirm_btn")
            ) { Text("Create PR") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun MergePullRequestDialog(
    pr: GitHubPullRequest,
    onDismiss: () -> Unit,
    onConfirm: (GitHubMergeMethod) -> Unit
) {
    var selected by remember { mutableStateOf(GitHubMergeMethod.MERGE) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Merge PR #${pr.number}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("${pr.headBranch} -> ${pr.baseBranch}", style = MaterialTheme.typography.bodySmall)
                GitHubMergeMethod.entries.forEach { method ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { selected = method }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = selected == method, onClick = { selected = method })
                        Text(method.label, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(selected) }) { Text("Confirm Merge") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun CreateIssueDialog(
    onDismiss: () -> Unit,
    onCreate: (title: String, body: String) -> Unit
) {
    var title by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New GitHub Issue") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Issue Title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = body,
                    onValueChange = { body = it },
                    label = { Text("Details") },
                    minLines = 3,
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { if (title.isNotBlank()) onCreate(title, body) },
                enabled = title.isNotBlank()
            ) { Text("Submit Issue") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun CommentIssueDialog(
    issueNumber: Int,
    onDismiss: () -> Unit,
    onSubmit: (String) -> Unit
) {
    var comment by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Comment on Issue #$issueNumber") },
        text = {
            OutlinedTextField(
                value = comment,
                onValueChange = { comment = it },
                label = { Text("Comment") },
                minLines = 3,
                maxLines = 5,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            Button(onClick = { if (comment.isNotBlank()) onSubmit(comment) }, enabled = comment.isNotBlank()) {
                Text("Post")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun ReleaseEditorDialog(
    editingRelease: GitHubRelease? = null,
    branches: List<String> = listOf("main"),
    defaultBranch: String = "main",
    onGenerateNotes: (tagName: String, targetBranch: String, onResult: (String, String) -> Unit) -> Unit,
    onDismiss: () -> Unit,
    onSave: (
        tag: String,
        title: String,
        notes: String,
        draft: Boolean,
        prerelease: Boolean,
        targetBranch: String
    ) -> Unit
) {
    val isEditing = editingRelease != null
    var tag by remember(editingRelease?.id) { mutableStateOf(editingRelease?.tagName ?: "v1.0.0") }
    var title by remember(editingRelease?.id) { mutableStateOf(editingRelease?.name ?: "") }
    var notes by remember(editingRelease?.id) { mutableStateOf(editingRelease?.body ?: "") }
    var draft by remember(editingRelease?.id) { mutableStateOf(editingRelease?.isDraft ?: false) }
    var prerelease by remember(editingRelease?.id) { mutableStateOf(editingRelease?.isPrerelease ?: false) }
    var targetBranch by remember(editingRelease?.id, defaultBranch) {
        mutableStateOf(editingRelease?.targetCommitish?.ifBlank { defaultBranch } ?: defaultBranch)
    }
    var isGenerating by remember { mutableStateOf(false) }
    val branchOptions = remember(branches, defaultBranch, targetBranch) {
        (listOf(targetBranch, defaultBranch) + branches).filter { it.isNotBlank() }.distinct()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isEditing) "Edit GitHub Release" else "Create GitHub Release") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = tag,
                    onValueChange = { tag = it },
                    label = { Text("Tag Name (e.g. v1.0.21)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("release_tag_input")
                )

                if (branchOptions.isNotEmpty()) {
                    Text("Target Branch", style = MaterialTheme.typography.labelSmall)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        branchOptions.forEach { br ->
                            FilterChip(
                                selected = targetBranch == br,
                                onClick = { targetBranch = br },
                                label = { Text(br, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Release Title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("release_title_input")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Release Notes (Markdown)", style = MaterialTheme.typography.labelSmall)
                    OutlinedButton(
                        onClick = {
                            if (tag.isNotBlank() && !isGenerating) {
                                isGenerating = true
                                onGenerateNotes(tag.trim(), targetBranch) { genName, genBody ->
                                    if (title.isBlank() && genName.isNotBlank()) title = genName
                                    if (genBody.isNotBlank()) notes = genBody
                                    isGenerating = false
                                }
                            }
                        },
                        enabled = tag.isNotBlank() && !isGenerating,
                        modifier = Modifier.height(30.dp).testTag("release_auto_notes_btn")
                    ) {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (isGenerating) "Generating..." else "Auto-Generate", style = MaterialTheme.typography.labelSmall)
                    }
                }

                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    placeholder = { Text("## What's Changed\n- New features and bug fixes...") },
                    minLines = 4,
                    maxLines = 7,
                    modifier = Modifier.fillMaxWidth().testTag("release_notes_input")
                )

                Row(
                    modifier = Modifier.fillMaxWidth().clickable { draft = !draft },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(checked = draft, onCheckedChange = { draft = it })
                    Text("Save as draft (unpublished)", style = MaterialTheme.typography.bodySmall)
                }
                Row(
                    modifier = Modifier.fillMaxWidth().clickable { prerelease = !prerelease },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(checked = prerelease, onCheckedChange = { prerelease = it })
                    Text("Mark as pre-release", style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (tag.isNotBlank()) {
                        onSave(tag.trim(), title.trim().ifBlank { tag.trim() }, notes, draft, prerelease, targetBranch)
                    }
                },
                enabled = tag.isNotBlank(),
                modifier = Modifier.testTag("release_save_confirm_btn")
            ) {
                Text(
                    when {
                        isEditing -> "Save Changes"
                        draft -> "Save Draft"
                        else -> "Publish Release"
                    }
                )
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun DeleteReleaseDialog(
    release: GitHubRelease,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Delete Release ${release.tagName}?") },
        text = {
            Text(
                "This deletes the GitHub release \"${release.name}\" and its ${release.assets.size} uploaded asset${if (release.assets.size == 1) "" else "s"}. The Git tag itself remains untouched on GitHub."
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                modifier = Modifier.testTag("delete_release_confirm_btn")
            ) {
                Text("Delete Release")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun CreateGistDialog(
    activeFileName: String,
    onDismiss: () -> Unit,
    onCreate: (description: String, isPublic: Boolean) -> Unit
) {
    var description by remember { mutableStateOf("Shared from RonIDE ($activeFileName)") }
    var isPublic by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Publish File as Gist") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("File: $activeFileName", style = MaterialTheme.typography.labelMedium)
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Gist Description") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth().clickable { isPublic = !isPublic },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(if (isPublic) "Public Gist" else "Secret Gist", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = isPublic, onCheckedChange = { isPublic = it })
                }
            }
        },
        confirmButton = {
            Button(onClick = { onCreate(description, isPublic) }) { Text("Publish Gist") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
