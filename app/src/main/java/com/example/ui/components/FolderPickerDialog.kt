package com.example.ui.components

import android.Manifest
import android.content.pm.PackageManager
import android.os.Environment
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.data.repository.ProjectFileRepository
import com.example.ui.theme.LocalSyntaxPalette
import com.termux.shared.termux.TermuxConstants
import java.io.File

@Composable
fun DeviceFolderPickerDialog(
    title: String,
    confirmLabel: String,
    initialPath: String,
    onDismiss: () -> Unit,
    onSelectPath: (String) -> Unit,
    onLaunchSystemPicker: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val palette = LocalSyntaxPalette.current

    var hasStoragePerm by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        )
    }
    var refreshTick by remember { mutableIntStateOf(0) }

    val permLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        hasStoragePerm = result.values.all { it }
        refreshTick++
    }

    val startPath = remember(initialPath) {
        val candidate = File(initialPath)
        when {
            initialPath.isNotBlank() && candidate.exists() && candidate.isDirectory -> candidate.absolutePath
            File(ProjectFileRepository.PREFERRED_STORAGE_PATH).exists() -> ProjectFileRepository.PREFERRED_STORAGE_PATH
            TermuxConstants.TERMUX_HOME_DIR.exists() -> TermuxConstants.TERMUX_HOME_DIR_PATH
            else -> Environment.getExternalStorageDirectory().absolutePath
        }
    }

    var currentPath by remember { mutableStateOf(startPath) }
    var pathInput by remember { mutableStateOf(startPath) }
    var showCreateSubfolder by remember { mutableStateOf(false) }

    val quickRoots = remember(refreshTick) {
        buildList {
            add("RonIDE Home" to TermuxConstants.TERMUX_HOME_DIR_PATH)
            val homeProjects = File(TermuxConstants.TERMUX_HOME_DIR, "projects")
            add("Home/projects" to homeProjects.absolutePath)
            val preferred = File(ProjectFileRepository.PREFERRED_STORAGE_PATH)
            if (preferred.exists()) {
                add("BA73-022B" to preferred.absolutePath)
            }
            val emulated = Environment.getExternalStorageDirectory().absolutePath
            add("Internal" to emulated)
            // Discover any other mounted storage volumes (SD cards / USB OTG)
            File("/storage").listFiles()?.forEach { vol ->
                if (vol.isDirectory &&
                    vol.name != "emulated" &&
                    vol.name != "self" &&
                    vol.absolutePath != ProjectFileRepository.PREFERRED_STORAGE_PATH &&
                    vol.canRead()
                ) {
                    add(vol.name to vol.absolutePath)
                }
            }
        }
    }

    val currentDir = remember(currentPath, refreshTick) { File(currentPath) }
    val subDirs = remember(currentPath, refreshTick) {
        if (currentDir.exists() && currentDir.isDirectory && currentDir.canRead()) {
            currentDir.listFiles()
                ?.filter { it.isDirectory && !it.name.startsWith(".") }
                ?.sortedBy { it.name.lowercase() }
                ?: emptyList()
        } else {
            emptyList()
        }
    }
    val isReadable = currentDir.exists() && currentDir.isDirectory && currentDir.canRead()

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surfaceElevated,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, color = palette.textPrimary, style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "Browse any folder on your device or use Android Files",
                    color = palette.gutterText,
                    style = MaterialTheme.typography.labelSmall
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (onLaunchSystemPicker != null) {
                    Button(
                        onClick = {
                            onDismiss()
                            onLaunchSystemPicker()
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.accent,
                            contentColor = Color(0xFF062033)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(40.dp)
                            .testTag("folder_picker_system_btn")
                    ) {
                        Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Open Android System Folder Picker", style = MaterialTheme.typography.labelLarge)
                    }
                }

                if (!hasStoragePerm) {
                    OutlinedButton(
                        onClick = {
                            permLauncher.launch(
                                arrayOf(
                                    Manifest.permission.READ_EXTERNAL_STORAGE,
                                    Manifest.permission.WRITE_EXTERNAL_STORAGE
                                )
                            )
                        },
                        modifier = Modifier.fillMaxWidth().height(36.dp)
                    ) {
                        Icon(Icons.Rounded.LockOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Grant Direct Storage Access", style = MaterialTheme.typography.labelMedium)
                    }
                }

                // Quick storage roots bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    quickRoots.forEach { (label, path) ->
                        val active = currentPath == path
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (active) palette.accent.copy(alpha = 0.2f) else palette.surfaceChrome,
                            modifier = Modifier
                                .border(
                                    width = 1.dp,
                                    color = if (active) palette.accent else palette.borderSubtle,
                                    shape = RoundedCornerShape(8.dp)
                                )
                                .clickable {
                                    currentPath = path
                                    pathInput = path
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.SdStorage,
                                    contentDescription = null,
                                    tint = if (active) palette.accent else palette.gutterText,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (active) palette.accent else palette.textPrimary,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                                )
                            }
                        }
                    }
                }

                // Manual path input
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedTextField(
                        value = pathInput,
                        onValueChange = { pathInput = it },
                        singleLine = true,
                        label = { Text("Folder Path") },
                        textStyle = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f).testTag("folder_picker_path_input")
                    )
                    TextButton(
                        onClick = {
                            val trimmed = pathInput.trim()
                            if (trimmed.isNotEmpty()) {
                                currentPath = trimmed
                                refreshTick++
                            }
                        }
                    ) {
                        Text("Go")
                    }
                }

                // Directory header bar (Up + New Subfolder)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(palette.surfaceChrome)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = {
                            val parent = currentDir.parentFile
                            if (parent != null) {
                                currentPath = parent.absolutePath
                                pathInput = parent.absolutePath
                            }
                        },
                        enabled = currentDir.parentFile != null,
                        modifier = Modifier.size(30.dp)
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Parent folder",
                            tint = palette.textPrimary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    Text(
                        text = currentPath,
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.accent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(horizontal = 4.dp)
                    )
                    IconButton(
                        onClick = { showCreateSubfolder = true },
                        modifier = Modifier.size(30.dp)
                    ) {
                        Icon(
                            Icons.Rounded.CreateNewFolder,
                            contentDescription = "Create subfolder",
                            tint = palette.accent,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                }

                // Subfolders list
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 140.dp, max = 230.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(palette.editorBg)
                        .border(1.dp, palette.borderSubtle, RoundedCornerShape(8.dp))
                ) {
                    if (!isReadable) {
                        Text(
                            text = "Cannot read this folder directly. Grant storage permission or tap Open Android System Folder Picker above.",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.gutterText,
                            modifier = Modifier.padding(12.dp)
                        )
                    } else if (subDirs.isEmpty()) {
                        Text(
                            text = "No subfolders here. Tap \"$confirmLabel\" to use this directory.",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.gutterText,
                            modifier = Modifier.padding(12.dp)
                        )
                    } else {
                        LazyColumn(modifier = Modifier.fillMaxWidth()) {
                            items(subDirs, key = { it.absolutePath }) { dir ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            currentPath = dir.absolutePath
                                            pathInput = dir.absolutePath
                                        }
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.Folder,
                                        contentDescription = null,
                                        tint = Color(0xFFF59E0B),
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = dir.name,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = palette.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                HorizontalDivider(color = palette.borderSubtle.copy(alpha = 0.35f))
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val chosen = pathInput.trim().ifEmpty { currentPath }
                    onSelectPath(chosen)
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = palette.accent,
                    contentColor = Color(0xFF062033)
                ),
                modifier = Modifier.testTag("folder_picker_confirm_btn")
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )

    if (showCreateSubfolder) {
        SimplePathDialog(
            title = "New Subfolder",
            placeholder = "e.g. my-project",
            confirmLabel = "Create",
            onDismiss = { showCreateSubfolder = false },
            onConfirm = { name ->
                val clean = name.trim().replace("/", "").replace("\\", "")
                if (clean.isNotEmpty()) {
                    val created = File(currentPath, clean)
                    if (created.mkdirs() || created.exists()) {
                        currentPath = created.absolutePath
                        pathInput = created.absolutePath
                        refreshTick++
                    }
                }
                showCreateSubfolder = false
            }
        )
    }
}
