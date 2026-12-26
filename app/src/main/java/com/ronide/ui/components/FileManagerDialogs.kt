package com.ronide.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CompareArrows
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ronide.data.model.FilePropertiesInfo
import com.ronide.ui.theme.LocalSyntaxPalette
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun FolderPickerDialog(
    title: String,
    subtitle: String,
    confirmLabel: String,
    folders: List<String>,
    initialTarget: String = "",
    onDismiss: () -> Unit,
    onConfirm: (targetFolderPath: String) -> Unit
) {
    val palette = LocalSyntaxPalette.current
    var search by remember { mutableStateOf("") }
    var selectedFolder by remember { mutableStateOf(initialTarget) }

    val filteredFolders = remember(folders, search) {
        val q = search.trim()
        if (q.isEmpty()) folders else folders.filter { it.contains(q, ignoreCase = true) }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text(title, fontWeight = FontWeight.Bold)
                Text(subtitle, style = MaterialTheme.typography.labelSmall, color = palette.gutterText)
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    placeholder = { Text("Filter folders...") },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("folder_picker_search")
                )
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .border(1.dp, palette.borderSubtle, RoundedCornerShape(10.dp))
                ) {
                    item(key = "__root__") {
                        val isSelected = selectedFolder.isEmpty()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(if (isSelected) palette.accent.copy(alpha = 0.16f) else Color.Transparent)
                                .clickable { selectedFolder = "" }
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                                .testTag("folder_picker_root"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.Home, contentDescription = null, tint = palette.accent, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "/ (Project Root)",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (isSelected) palette.accent else palette.textPrimary,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                            )
                        }
                        HorizontalDivider(color = palette.borderSubtle)
                    }
                    items(filteredFolders, key = { it }) { folder ->
                        val isSelected = selectedFolder == folder
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(if (isSelected) palette.accent.copy(alpha = 0.16f) else Color.Transparent)
                                .clickable { selectedFolder = folder }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.Folder, contentDescription = null, tint = Color(0xFFF59E0B), modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = folder,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (isSelected) palette.accent else palette.textPrimary,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(selectedFolder) },
                modifier = Modifier.testTag("folder_picker_confirm_btn")
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
fun ZipItemsDialog(
    itemCount: Int,
    defaultArchiveName: String,
    targetFolderPath: String,
    onDismiss: () -> Unit,
    onConfirm: (archiveName: String) -> Unit
) {
    val palette = LocalSyntaxPalette.current
    var archiveName by remember { mutableStateOf(defaultArchiveName) }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.Archive, contentDescription = null, tint = palette.accent) },
        title = { Text("Create ZIP Archive") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Compress $itemCount selected item${if (itemCount == 1) "" else "s"} into ${if (targetFolderPath.isBlank()) "project root" else targetFolderPath}.",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.gutterText
                )
                OutlinedTextField(
                    value = archiveName,
                    onValueChange = { archiveName = it },
                    label = { Text("Archive Name (.zip)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("zip_archive_name_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { if (archiveName.isNotBlank()) onConfirm(archiveName.trim()) },
                enabled = archiveName.isNotBlank(),
                modifier = Modifier.testTag("zip_archive_confirm_btn")
            ) {
                Text("Compress")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
fun CompareFilePickerDialog(
    baseFilePath: String,
    candidateFiles: List<String>,
    onDismiss: () -> Unit,
    onSelectSecondFile: (String) -> Unit
) {
    val palette = LocalSyntaxPalette.current
    var query by remember { mutableStateOf("") }
    val filtered = remember(candidateFiles, baseFilePath, query) {
        val q = query.trim()
        candidateFiles
            .filter { it != baseFilePath }
            .filter { q.isEmpty() || it.contains(q, ignoreCase = true) }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.AutoMirrored.Rounded.CompareArrows, contentDescription = null, tint = palette.accent) },
        title = {
            Column {
                Text("Compare File", fontWeight = FontWeight.Bold)
                Text(
                    text = "Base: $baseFilePath",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Search second file to compare...") },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("compare_file_search")
                )
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .border(1.dp, palette.borderSubtle, RoundedCornerShape(10.dp))
                ) {
                    if (filtered.isEmpty()) {
                        item {
                            Text(
                                text = "No other files match your search.",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.gutterText,
                                modifier = Modifier.padding(14.dp)
                            )
                        }
                    } else {
                        items(filtered, key = { it }) { path ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onSelectSecondFile(path) }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Rounded.Description, contentDescription = null, tint = palette.accent, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = path,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = palette.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            HorizontalDivider(color = palette.borderSubtle.copy(alpha = 0.5f))
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

@Composable
fun FilePropertiesDialog(
    info: FilePropertiesInfo,
    onDismiss: () -> Unit
) {
    val palette = LocalSyntaxPalette.current
    val clipboard = LocalClipboardManager.current
    val formattedDate = remember(info.lastModifiedMs) {
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(info.lastModifiedMs))
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = info.name,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                PropertyLine("Type", if (info.isDirectory) "Directory" else info.languageLabel)
                PropertyLine("Relative Path", info.relativePath)
                PropertyLine("Full Path", info.absolutePath)
                PropertyLine("Size", formatFileByteSize(info.sizeBytes))
                if (info.isDirectory) {
                    PropertyLine("Contents", "${info.itemCount} item${if (info.itemCount == 1) "" else "s"}")
                } else {
                    PropertyLine("Lines", "${info.lineCount}")
                }
                PropertyLine("Modified", formattedDate)
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    clipboard.setText(AnnotatedString(info.relativePath))
                    onDismiss()
                }
            ) {
                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(4.dp))
                Text("Copy Path")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

@Composable
private fun PropertyLine(label: String, value: String) {
    val palette = LocalSyntaxPalette.current
    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = palette.gutterText)
        Text(value, style = MaterialTheme.typography.bodySmall, color = palette.textPrimary)
    }
}

@Composable
fun ConfirmBatchDeleteDialog(
    paths: List<String>,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Delete ${paths.size} item${if (paths.size == 1) "" else "s"}?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("This permanently deletes the selected files/folders from disk:")
                paths.take(6).forEach { path ->
                    Text("• $path", style = MaterialTheme.typography.labelSmall)
                }
                if (paths.size > 6) {
                    Text("…and ${paths.size - 6} more", style = MaterialTheme.typography.labelSmall)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                modifier = Modifier.testTag("batch_delete_confirm_btn")
            ) {
                Text("Delete")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

fun formatFileByteSize(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return String.format(Locale.US, "%.2f MB", mb)
    val gb = mb / 1024.0
    return String.format(Locale.US, "%.2f GB", gb)
}
