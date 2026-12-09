package com.ronide.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AlternateEmail
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ronide.BuildConfig
import com.ronide.data.update.AppUpdateChecker
import com.ronide.data.update.UpdateCheckState
import com.ronide.ui.theme.LocalSyntaxPalette

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreditsScreen(
    updateState: UpdateCheckState,
    onCheckForUpdates: () -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val palette = LocalSyntaxPalette.current
    val context = LocalContext.current

    LaunchedEffect(Unit) {
        if (updateState is UpdateCheckState.Idle) {
            onCheckForUpdates()
        }
    }

    Scaffold(
        containerColor = palette.editorBg,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = palette.surfaceChrome,
                    titleContentColor = palette.textPrimary
                ),
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("credits_back_btn")) {
                        Icon(
                            Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                            tint = palette.textPrimary
                        )
                    }
                },
                title = { Text("About & Credits", style = MaterialTheme.typography.titleLarge) },
                actions = {
                    IconButton(
                        onClick = onCheckForUpdates,
                        enabled = updateState !is UpdateCheckState.Checking,
                        modifier = Modifier.testTag("credits_top_check_update_btn")
                    ) {
                        Icon(
                            Icons.Rounded.Refresh,
                            contentDescription = "Check for updates",
                            tint = palette.accent
                        )
                    }
                }
            )
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 680.dp)
                    .padding(horizontal = 16.dp)
                    .navigationBarsPadding()
                    .testTag("credits_screen_list"),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item { Spacer(Modifier.height(4.dp)) }

                // Hero Card
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(20.dp))
                            .background(
                                Brush.linearGradient(
                                    colors = listOf(
                                        palette.accent.copy(alpha = 0.22f),
                                        palette.surfaceElevated,
                                        palette.keyword.copy(alpha = 0.16f)
                                    )
                                )
                            )
                            .border(1.dp, palette.accent.copy(alpha = 0.38f), RoundedCornerShape(20.dp))
                            .padding(20.dp)
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(56.dp)
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(palette.accent.copy(alpha = 0.18f))
                                        .border(1.5.dp, palette.accent, RoundedCornerShape(16.dp)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Terminal,
                                        contentDescription = "RonIDE emblem",
                                        tint = palette.accent,
                                        modifier = Modifier.size(30.dp)
                                    )
                                }
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        text = "RonIDE",
                                        style = MaterialTheme.typography.headlineSmall,
                                        color = palette.textPrimary,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = "Mobile Code Editor, Linux Terminal & GUI Workspace",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = palette.gutterText
                                    )
                                }
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = palette.accent.copy(alpha = 0.2f),
                                    modifier = Modifier.border(
                                        1.dp,
                                        palette.accent.copy(alpha = 0.45f),
                                        RoundedCornerShape(8.dp)
                                    )
                                ) {
                                    Text(
                                        text = "v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})",
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = palette.accent,
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                                    )
                                }
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = palette.runGreen.copy(alpha = 0.18f),
                                    modifier = Modifier.border(
                                        1.dp,
                                        palette.runGreen.copy(alpha = 0.4f),
                                        RoundedCornerShape(8.dp)
                                    )
                                ) {
                                    Text(
                                        text = "Made by Ron",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = palette.runGreen,
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // Live Update Checker Card
                item {
                    UpdateCheckerCard(
                        updateState = updateState,
                        onCheckForUpdates = onCheckForUpdates,
                        onOpenUrl = { url -> openExternalUrl(context, url) }
                    )
                }

                // Creator & Social Links
                item {
                    Text(
                        text = "CREATOR & LINKS",
                        style = MaterialTheme.typography.labelLarge,
                        color = palette.accent,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = 4.dp, bottom = 2.dp)
                    )
                }

                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(palette.surfaceElevated)
                            .border(1.dp, palette.borderSubtle, RoundedCornerShape(16.dp))
                    ) {
                        CreditLinkRow(
                            icon = Icons.Rounded.Person,
                            iconTint = palette.runGreen,
                            label = "Made by",
                            value = "Ron",
                            subtitle = "Creator & Lead Developer of RonIDE",
                            tag = "credit_creator_row",
                            onClick = { openExternalUrl(context, AppUpdateChecker.GITHUB_PROFILE_URL) },
                            onCopy = null
                        )
                        HorizontalDivider(color = palette.borderSubtle)
                        CreditLinkRow(
                            icon = Icons.Rounded.Hub,
                            iconTint = palette.accent,
                            label = "GitHub",
                            value = "Ron015",
                            subtitle = AppUpdateChecker.GITHUB_PROFILE_URL,
                            tag = "credit_github_row",
                            onClick = { openExternalUrl(context, AppUpdateChecker.GITHUB_PROFILE_URL) },
                            onCopy = { copyText(context, "GitHub URL", AppUpdateChecker.GITHUB_PROFILE_URL) }
                        )
                        HorizontalDivider(color = palette.borderSubtle)
                        CreditLinkRow(
                            icon = Icons.Rounded.AlternateEmail,
                            iconTint = Color(0xFFE1306C),
                            label = "Instagram",
                            value = "@Ron015_",
                            subtitle = AppUpdateChecker.INSTAGRAM_URL,
                            tag = "credit_instagram_row",
                            onClick = { openExternalUrl(context, AppUpdateChecker.INSTAGRAM_URL) },
                            onCopy = { copyText(context, "Instagram URL", AppUpdateChecker.INSTAGRAM_URL) }
                        )
                        HorizontalDivider(color = palette.borderSubtle)
                        CreditLinkRow(
                            icon = Icons.Rounded.Code,
                            iconTint = palette.keyword,
                            label = "Repository",
                            value = "Ron015/RonIDE",
                            subtitle = AppUpdateChecker.REPO_URL,
                            tag = "credit_repo_row",
                            onClick = { openExternalUrl(context, AppUpdateChecker.REPO_URL) },
                            onCopy = { copyText(context, "Repository URL", AppUpdateChecker.REPO_URL) }
                        )
                    }
                }

                // Open-Source Credits
                item {
                    Text(
                        text = "OPEN-SOURCE ACKNOWLEDGMENTS",
                        style = MaterialTheme.typography.labelLarge,
                        color = palette.accent,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = 4.dp, bottom = 2.dp)
                    )
                }

                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(palette.surfaceElevated)
                            .border(1.dp, palette.borderSubtle, RoundedCornerShape(16.dp))
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OpenSourceCreditItem(
                            name = "Termux Core & Terminal Emulator",
                            detail = "Native Linux environment, PTY shell, and APT package ecosystem"
                        )
                        HorizontalDivider(color = palette.borderSubtle)
                        OpenSourceCreditItem(
                            name = "TigerVNC (Xvnc) & RFB Protocol",
                            detail = "Embedded Linux GUI display rendering for desktop toolkits"
                        )
                        HorizontalDivider(color = palette.borderSubtle)
                        OpenSourceCreditItem(
                            name = "Jetpack Compose & Material 3",
                            detail = "Modern declarative Android UI framework"
                        )
                        HorizontalDivider(color = palette.borderSubtle)
                        OpenSourceCreditItem(
                            name = "Eruda DevTools",
                            detail = "In-app mobile browser console & inspector for HTML Web Preview"
                        )
                    }
                }

                item {
                    Text(
                        text = "Package namespace: com.ronide",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        color = palette.gutterText,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp)
                    )
                }

                item { Spacer(Modifier.height(16.dp)) }
            }
        }
    }
}

@Composable
private fun UpdateCheckerCard(
    updateState: UpdateCheckState,
    onCheckForUpdates: () -> Unit,
    onOpenUrl: (String) -> Unit
) {
    val palette = LocalSyntaxPalette.current
    val isUpdateAvailable = updateState is UpdateCheckState.UpdateAvailable
    val borderColor = when (updateState) {
        is UpdateCheckState.UpdateAvailable -> palette.runGreen.copy(alpha = 0.65f)
        is UpdateCheckState.Error -> Color(0xFFF59E0B).copy(alpha = 0.55f)
        else -> palette.borderSubtle
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(palette.surfaceElevated)
            .border(1.dp, borderColor, RoundedCornerShape(16.dp))
            .padding(16.dp)
            .testTag("credits_update_card"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(
                            if (isUpdateAvailable) palette.runGreen.copy(alpha = 0.18f)
                            else palette.accent.copy(alpha = 0.16f)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = when (updateState) {
                            is UpdateCheckState.UpdateAvailable -> Icons.Rounded.SystemUpdate
                            is UpdateCheckState.UpToDate -> Icons.Rounded.CheckCircle
                            is UpdateCheckState.Error -> Icons.Rounded.ErrorOutline
                            else -> Icons.Rounded.SystemUpdate
                        },
                        contentDescription = "Update status",
                        tint = when (updateState) {
                            is UpdateCheckState.UpdateAvailable -> palette.runGreen
                            is UpdateCheckState.UpToDate -> palette.runGreen
                            is UpdateCheckState.Error -> Color(0xFFFBBF24)
                            else -> palette.accent
                        },
                        modifier = Modifier.size(20.dp)
                    )
                }
                Column {
                    Text(
                        text = "App Update Checker",
                        style = MaterialTheme.typography.titleMedium,
                        color = palette.textPrimary,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Checks GitHub Releases (Ron015/RonIDE)",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.gutterText
                    )
                }
            }
        }

        when (updateState) {
            is UpdateCheckState.Idle -> {
                Text(
                    text = "Current version: v${BuildConfig.VERSION_NAME}",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.gutterText
                )
            }

            is UpdateCheckState.Checking -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(vertical = 4.dp)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = palette.accent
                    )
                    Text(
                        text = "Checking GitHub for the latest RonIDE release...",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textPrimary
                    )
                }
            }

            is UpdateCheckState.UpdateAvailable -> {
                val rel = updateState.release
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.runGreen.copy(alpha = 0.1f))
                        .border(1.dp, palette.runGreen.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "Update Available: ${rel.tagName}",
                        style = MaterialTheme.typography.titleSmall,
                        color = palette.runGreen,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = buildString {
                            append("Installed v${updateState.currentVersion} → New v${rel.normalizedVersion}")
                            if (rel.publishedAt.isNotBlank()) append(" • ${rel.publishedAt}")
                        },
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        color = palette.textPrimary
                    )
                    if (rel.releaseNotes.isNotBlank()) {
                        Text(
                            text = rel.releaseNotes,
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.gutterText,
                            maxLines = 6,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (!rel.apkAssetName.isNullOrBlank()) {
                        val sizeStr = AppUpdateChecker.formatFileSize(rel.apkSizeBytes)
                        Text(
                            text = "APK: ${rel.apkAssetName}" + if (sizeStr.isNotEmpty()) " ($sizeStr)" else "",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            color = palette.accent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { onOpenUrl(rel.apkDownloadUrl ?: rel.htmlUrl) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.runGreen,
                            contentColor = Color(0xFF042F1E)
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("credits_download_update_btn")
                    ) {
                        Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (rel.apkDownloadUrl != null) "Download APK" else "Get Update",
                            fontWeight = FontWeight.Bold
                        )
                    }
                    OutlinedButton(
                        onClick = { onOpenUrl(rel.htmlUrl) },
                        modifier = Modifier.testTag("credits_view_release_btn")
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Release")
                    }
                }
            }

            is UpdateCheckState.UpToDate -> {
                val latestTag = updateState.latestRelease?.tagName
                Text(
                    text = if (latestTag != null) {
                        "You're up to date! Installed v${updateState.currentVersion} (Latest on GitHub: $latestTag)."
                    } else {
                        "You're running RonIDE v${updateState.currentVersion}. No newer releases published on GitHub yet."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textPrimary
                )
            }

            is UpdateCheckState.Error -> {
                Text(
                    text = "Update check failed: ${updateState.message}",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFFFBBF24)
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = onCheckForUpdates,
                enabled = updateState !is UpdateCheckState.Checking,
                modifier = Modifier
                    .weight(1f)
                    .testTag("credits_check_updates_btn")
            ) {
                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Check for Updates")
            }
            OutlinedButton(
                onClick = { onOpenUrl(AppUpdateChecker.RELEASES_URL) },
                modifier = Modifier.testTag("credits_open_releases_btn")
            ) {
                Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(4.dp))
                Text("Releases")
            }
        }
    }
}

@Composable
private fun CreditLinkRow(
    icon: ImageVector,
    iconTint: Color,
    label: String,
    value: String,
    subtitle: String,
    tag: String,
    onClick: () -> Unit,
    onCopy: (() -> Unit)?
) {
    val palette = LocalSyntaxPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(iconTint.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = iconTint,
                modifier = Modifier.size(20.dp)
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.gutterText
                )
                Text(
                    text = value,
                    style = MaterialTheme.typography.titleSmall,
                    color = palette.textPrimary,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = palette.accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (onCopy != null) {
            IconButton(
                onClick = onCopy,
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    Icons.Rounded.ContentCopy,
                    contentDescription = "Copy $label link",
                    tint = palette.gutterText,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
        Icon(
            Icons.AutoMirrored.Rounded.OpenInNew,
            contentDescription = "Open $label",
            tint = palette.gutterText,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun OpenSourceCreditItem(
    name: String,
    detail: String
) {
    val palette = LocalSyntaxPalette.current
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = name,
            style = MaterialTheme.typography.labelLarge,
            color = palette.textPrimary,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            text = detail,
            style = MaterialTheme.typography.bodySmall,
            color = palette.gutterText
        )
    }
}

private fun openExternalUrl(context: Context, url: String) {
    runCatching {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }.onFailure {
        Toast.makeText(context, "Unable to open link", Toast.LENGTH_SHORT).show()
    }
}

private fun copyText(context: Context, label: String, text: String) {
    runCatching {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText(label, text))
        Toast.makeText(context, "$label copied", Toast.LENGTH_SHORT).show()
    }
}
