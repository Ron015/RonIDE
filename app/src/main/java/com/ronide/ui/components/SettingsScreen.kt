package com.ronide.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.ronide.data.model.EditorFontChoice
import com.ronide.data.model.EditorSettings
import com.ronide.data.model.EditorThemeId
import com.ronide.data.model.ViewportMode
import com.ronide.data.repository.ProjectFileRepository
import com.ronide.data.terminal.AptMirrorPreset
import com.ronide.data.terminal.MirrorBenchmarkResult
import com.ronide.data.terminal.TermuxAptSpeedOptimizer
import com.ronide.ui.theme.IdeThemes
import com.ronide.ui.theme.LocalSyntaxPalette
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settings: EditorSettings,
    activeProjectsRootPath: String,
    defaultHomeProjectsPath: String,
    gitHubAccountCount: Int,
    activeGitHubUsername: String?,
    hasAppUpdate: Boolean = false,
    onOpenGitHubHub: () -> Unit,
    onOpenCredits: () -> Unit,
    onPickDefaultProjectsDir: () -> Unit,
    onSetDefaultProjectsDir: (String) -> Unit,
    onUpdateSettings: ((EditorSettings) -> EditorSettings) -> Unit,
    onResetToDefaults: () -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val palette = LocalSyntaxPalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selectedMirror by remember { mutableStateOf(TermuxAptSpeedOptimizer.getSelectedMirrorPreset(context)) }
    var effectiveMirror by remember { mutableStateOf(TermuxAptSpeedOptimizer.getEffectiveMirror(context)) }
    var lastLatencyMs by remember { mutableStateOf(TermuxAptSpeedOptimizer.getLastMeasuredLatencyMs(context)) }
    var forceIpv4 by remember { mutableStateOf(TermuxAptSpeedOptimizer.isForceIpv4Enabled(context)) }
    var isBenchmarkingMirrors by remember { mutableStateOf(false) }
    var benchmarkResults by remember { mutableStateOf<List<MirrorBenchmarkResult>>(emptyList()) }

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
                    IconButton(onClick = onBack, modifier = Modifier.testTag("settings_back_btn")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = palette.textPrimary)
                    }
                },
                title = { Text("RonIDE Settings", style = MaterialTheme.typography.titleLarge) },
                actions = {
                    IconButton(
                        onClick = onResetToDefaults,
                        modifier = Modifier.testTag("settings_reset_btn")
                    ) {
                        Icon(
                            Icons.Rounded.RestartAlt,
                            contentDescription = "Reset Settings to Defaults",
                            tint = palette.gutterText
                        )
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp)
                .widthIn(max = 680.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item { Spacer(Modifier.height(4.dp)) }

            // 1. Appearance & Themes
            item {
                SectionHeader("Appearance & Color Themes")
                Spacer(Modifier.height(10.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(EditorThemeId.entries) { themeId ->
                        val bundle = IdeThemes.get(themeId)
                        val selected = settings.theme == themeId
                        Column(
                            modifier = Modifier
                                .width(126.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(bundle.syntax.editorBg)
                                .border(
                                    width = if (selected) 2.dp else 1.dp,
                                    color = if (selected) bundle.syntax.accent else bundle.syntax.borderSubtle,
                                    shape = RoundedCornerShape(14.dp)
                                )
                                .clickable { onUpdateSettings { it.copy(theme = themeId) } }
                                .padding(10.dp)
                                .testTag("theme_card_${themeId.name}"),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Box(Modifier.size(10.dp).clip(CircleShape).background(bundle.syntax.keyword))
                                    Box(Modifier.size(10.dp).clip(CircleShape).background(bundle.syntax.string))
                                    Box(Modifier.size(10.dp).clip(CircleShape).background(bundle.syntax.accent))
                                }
                                if (selected) {
                                    Icon(Icons.Rounded.Check, contentDescription = "Selected", tint = bundle.syntax.accent, modifier = Modifier.size(16.dp))
                                }
                            }
                            Text(
                                text = themeId.displayName,
                                style = MaterialTheme.typography.labelLarge,
                                color = bundle.syntax.textPrimary,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            // 2. Typography & Zoom
            item {
                HorizontalDivider(color = palette.borderSubtle)
                Spacer(Modifier.height(10.dp))
                SectionHeader("Typography & Zoom")
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    EditorFontChoice.entries.forEach { font ->
                        val chosen = settings.fontChoice == font
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (chosen) palette.accent.copy(alpha = 0.18f) else palette.surfaceElevated)
                                .border(1.dp, if (chosen) palette.accent else palette.borderSubtle, RoundedCornerShape(10.dp))
                                .clickable { onUpdateSettings { it.copy(fontChoice = font) } }
                                .padding(vertical = 10.dp, horizontal = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = font.displayName,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (chosen) palette.accent else palette.textPrimary,
                                maxLines = 1
                            )
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Editor Font Size", style = MaterialTheme.typography.bodyMedium, color = palette.textPrimary)
                    Text("${settings.fontSizeSp} sp", style = MaterialTheme.typography.labelLarge, color = palette.accent)
                }
                Slider(
                    value = settings.fontSizeSp.toFloat(),
                    onValueChange = { v -> onUpdateSettings { it.copy(fontSizeSp = v.roundToInt()) } },
                    valueRange = 8f..32f,
                    steps = 23
                )
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Line Height Spacing", style = MaterialTheme.typography.bodyMedium, color = palette.textPrimary)
                    Text(
                        String.format(Locale.US, "%.2fx", settings.lineHeightMultiplier),
                        style = MaterialTheme.typography.labelLarge,
                        color = palette.accent
                    )
                }
                Slider(
                    value = settings.lineHeightMultiplier,
                    onValueChange = { v ->
                        val snapped = (v * 20f).roundToInt() / 20f
                        onUpdateSettings { it.copy(lineHeightMultiplier = snapped) }
                    },
                    valueRange = 1.1f..2.0f,
                    steps = 17
                )
                SettingToggleRow(
                    title = "Pinch-to-Zoom in Editor",
                    subtitle = "Use two fingers inside the code editor to zoom font size (8–36 sp)",
                    checked = settings.pinchToZoom
                ) { v -> onUpdateSettings { it.copy(pinchToZoom = v) } }
            }

            // 3. Editor, Diagnostics & Touch Workspace
            item {
                HorizontalDivider(color = palette.borderSubtle)
                Spacer(Modifier.height(10.dp))
                SectionHeader("Editor, Diagnostics & Workspace")
                Spacer(Modifier.height(6.dp))
                SettingToggleRow(
                    "Code Error Highlight Underline",
                    "Draw wavy red/amber squiggles under syntax issues and gutter dots",
                    settings.showErrorUnderlines
                ) { v -> onUpdateSettings { it.copy(showErrorUnderlines = v) } }
                SettingToggleRow(
                    "Indent Guides",
                    "Show subtle vertical guide rails at each indentation level",
                    settings.showIndentGuides
                ) { v -> onUpdateSettings { it.copy(showIndentGuides = v) } }
                SettingToggleRow(
                    "Highlight Active Line",
                    "Subtle background tint on the line containing the cursor",
                    settings.highlightActiveLine
                ) { v -> onUpdateSettings { it.copy(highlightActiveLine = v) } }
                SettingToggleRow(
                    "Show Line Numbers",
                    "Display line gutter beside code",
                    settings.showLineNumbers
                ) { v -> onUpdateSettings { it.copy(showLineNumbers = v) } }
                SettingToggleRow(
                    "Word Wrap",
                    "Wrap long code lines to fit viewport",
                    settings.wordWrap
                ) { v -> onUpdateSettings { it.copy(wordWrap = v) } }
                SettingToggleRow(
                    "Auto-Indent",
                    "Preserve indentation & expand after braces",
                    settings.autoIndent
                ) { v -> onUpdateSettings { it.copy(autoIndent = v) } }
                SettingToggleRow(
                    "Auto-Close Brackets & Quotes",
                    "Automatically insert matching pairs",
                    settings.autoCloseBrackets
                ) { v -> onUpdateSettings { it.copy(autoCloseBrackets = v) } }
                SettingToggleRow(
                    "Touch Extra Keyboard Row",
                    "Coding symbols bar above soft keyboard",
                    settings.showExtraKeyboard
                ) { v -> onUpdateSettings { it.copy(showExtraKeyboard = v) } }
                SettingToggleRow(
                    "Smart Autocomplete & Emmet",
                    "Show live tag, API, and Emmet chips",
                    settings.showAutocomplete
                ) { v -> onUpdateSettings { it.copy(showAutocomplete = v) } }
                SettingToggleRow(
                    "Auto-Save Always",
                    "Automatically save open files shortly after every edit",
                    settings.autoSaveAlways
                ) { v -> onUpdateSettings { it.copy(autoSaveAlways = v) } }
                SettingToggleRow(
                    "Auto-Save Before Preview",
                    "Save dirty tabs when tapping Run",
                    settings.autoSaveOnPreview
                ) { v -> onUpdateSettings { it.copy(autoSaveOnPreview = v) } }
                SettingToggleRow(
                    "Auto-Save When Leaving App",
                    "Persist unsaved editor buffers when switching apps",
                    settings.autoSaveOnBackground
                ) { v -> onUpdateSettings { it.copy(autoSaveOnBackground = v) } }
                SettingToggleRow(
                    "Keep Screen Awake",
                    "Prevent screen timeout while coding or watching terminal builds",
                    settings.keepScreenOn
                ) { v -> onUpdateSettings { it.copy(keepScreenOn = v) } }
                SettingToggleRow(
                    "Tablet / Multi-Pane Split Mode",
                    "Keep sidebar pinned on wide screens",
                    settings.tabletSplitMode
                ) { v -> onUpdateSettings { it.copy(tabletSplitMode = v) } }

                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Tab Indentation Size", style = MaterialTheme.typography.bodyMedium, color = palette.textPrimary)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(2, 4, 8).forEach { size ->
                            val active = settings.tabSize == size
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (active) palette.accent else palette.surfaceElevated)
                                    .clickable { onUpdateSettings { it.copy(tabSize = size) } }
                                    .padding(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = "$size spc",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (active) Color(0xFF062033) else palette.textPrimary,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            }

            // 4. Workspace & Default Storage Folder
            item {
                HorizontalDivider(color = palette.borderSubtle)
                Spacer(Modifier.height(10.dp))
                SectionHeader("Projects Storage & Default Folder")
                Spacer(Modifier.height(8.dp))
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = palette.surfaceElevated,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, palette.borderSubtle, RoundedCornerShape(10.dp))
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Active Projects Directory",
                            style = MaterialTheme.typography.labelMedium,
                            color = palette.gutterText
                        )
                        Text(
                            text = activeProjectsRootPath,
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.accent,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            QuickStorageChip(
                                label = "RonIDE Home",
                                active = activeProjectsRootPath == defaultHomeProjectsPath,
                                onClick = { onSetDefaultProjectsDir(defaultHomeProjectsPath) }
                            )
                            val ba73Exists = File(ProjectFileRepository.PREFERRED_STORAGE_PATH).exists()
                            QuickStorageChip(
                                label = if (ba73Exists) "/storage/BA73-022B" else "/storage/BA73-022B (Auto)",
                                active = activeProjectsRootPath == ProjectFileRepository.PREFERRED_STORAGE_PATH || settings.defaultProjectsDir.isBlank(),
                                onClick = { onSetDefaultProjectsDir("") }
                            )
                            QuickStorageChip(
                                label = "Internal/RonIDE",
                                active = activeProjectsRootPath == "/storage/emulated/0/RonIDE",
                                onClick = { onSetDefaultProjectsDir("/storage/emulated/0/RonIDE") }
                            )
                        }
                        OutlinedButton(
                            onClick = onPickDefaultProjectsDir,
                            modifier = Modifier.fillMaxWidth().testTag("settings_pick_projects_dir_btn")
                        ) {
                            Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Choose Custom Projects Folder")
                        }
                    }
                }
            }

            // 5. Web Preview & DevTools (Eruda)
            item {
                HorizontalDivider(color = palette.borderSubtle)
                Spacer(Modifier.height(10.dp))
                SectionHeader("Web Preview & Eruda DevTools")
                Spacer(Modifier.height(6.dp))
                SettingToggleRow(
                    title = "Enable Eruda DevTools Automatically",
                    subtitle = "Inject mobile DevTools (Console, Elements, Network, Sources) on Web Preview load",
                    checked = settings.previewErudaByDefault
                ) { v -> onUpdateSettings { it.copy(previewErudaByDefault = v) } }
                Spacer(Modifier.height(6.dp))
                SettingToggleRow(
                    title = "Open HTML Preview in System Browser (localhost)",
                    subtitle = "Start local server on http://127.0.0.1:${settings.previewServerPort} and open HTML files in your default browser",
                    checked = settings.openHtmlPreviewInBrowser
                ) { v -> onUpdateSettings { it.copy(openHtmlPreviewInBrowser = v) } }
                Spacer(Modifier.height(6.dp))
                Text(
                    "Localhost Preview Port",
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.textPrimary
                )
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(8080, 3000, 5173, 5500, 9000).forEach { port ->
                        QuickStorageChip(
                            label = ":$port",
                            active = settings.previewServerPort == port,
                            onClick = { onUpdateSettings { it.copy(previewServerPort = port) } }
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text("Default Preview Device", style = MaterialTheme.typography.bodyMedium, color = palette.textPrimary)
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ViewportMode.entries.forEach { mode ->
                        val active = settings.defaultPreviewViewport == mode
                        QuickStorageChip(
                            label = mode.label,
                            active = active,
                            onClick = { onUpdateSettings { it.copy(defaultPreviewViewport = mode) } }
                        )
                    }
                }
            }

            // 6. Terminal & Multi-Language Runner
            item {
                HorizontalDivider(color = palette.borderSubtle)
                Spacer(Modifier.height(10.dp))
                SectionHeader("Terminal & Multi-Language Runner")
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Terminal Font Size", style = MaterialTheme.typography.bodyMedium, color = palette.textPrimary)
                    Text("${settings.terminalFontSizeSp} sp", style = MaterialTheme.typography.labelLarge, color = palette.accent)
                }
                Slider(
                    value = settings.terminalFontSizeSp.toFloat(),
                    onValueChange = { v -> onUpdateSettings { it.copy(terminalFontSizeSp = v.roundToInt()) } },
                    valueRange = 9f..24f,
                    steps = 14
                )
                Spacer(Modifier.height(8.dp))
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = palette.surfaceElevated,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, palette.borderSubtle, RoundedCornerShape(10.dp))
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Package Download Mirror (apt / pkg)",
                                style = MaterialTheme.typography.labelMedium,
                                color = palette.gutterText
                            )
                            Text(
                                text = buildString {
                                    append(effectiveMirror.label)
                                    lastLatencyMs?.let { append(" • ${it}ms") }
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.accent,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            AptMirrorPreset.entries.forEach { preset ->
                                QuickStorageChip(
                                    label = preset.label,
                                    active = selectedMirror == preset,
                                    onClick = {
                                        selectedMirror = preset
                                        effectiveMirror = TermuxAptSpeedOptimizer.selectMirror(context, preset)
                                    }
                                )
                            }
                        }
                        SettingToggleRow(
                            title = "Force IPv4 for APT / pkg Downloads",
                            subtitle = "Prevents mobile IPv6 stalls & enables HTTP pipelining for faster installs",
                            checked = forceIpv4,
                            onCheckedChange = { enabled ->
                                forceIpv4 = enabled
                                TermuxAptSpeedOptimizer.setForceIpv4(context, enabled)
                            }
                        )
                        OutlinedButton(
                            onClick = {
                                if (!isBenchmarkingMirrors) {
                                    isBenchmarkingMirrors = true
                                    scope.launch {
                                        selectedMirror = AptMirrorPreset.AUTO
                                        TermuxAptSpeedOptimizer.selectMirror(context, AptMirrorPreset.AUTO)
                                        val (winner, results) = TermuxAptSpeedOptimizer.benchmarkAndApplyFastest(context)
                                        effectiveMirror = winner
                                        lastLatencyMs = TermuxAptSpeedOptimizer.getLastMeasuredLatencyMs(context)
                                        benchmarkResults = results
                                        isBenchmarkingMirrors = false
                                    }
                                }
                            },
                            enabled = !isBenchmarkingMirrors,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("settings_benchmark_mirrors_btn")
                        ) {
                            if (isBenchmarkingMirrors) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = palette.accent
                                )
                                Spacer(Modifier.width(8.dp))
                                Text("Testing Mirrors...")
                            } else {
                                Icon(Icons.Rounded.Speed, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Test & Pick Fastest Mirror")
                            }
                        }
                        if (benchmarkResults.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                benchmarkResults.forEach { res ->
                                    val statusText = if (res.reachable && res.latencyMs != null) {
                                        "${res.latencyMs} ms"
                                    } else {
                                        "Unreachable"
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = res.mirror.label,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (res.mirror == effectiveMirror) palette.accent else palette.textPrimary
                                        )
                                        Text(
                                            text = statusText,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (res.reachable) palette.runGreen else palette.gutterText
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                SettingToggleRow(
                    title = "Enable Wandbox Cloud Fallback (Secondary)",
                    subtitle = "Disabled by default. Primary execution runs directly inside RonIDE Terminal via pkg/apt runtimes.",
                    checked = settings.enableCloudFallbackRunner,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(enableCloudFallbackRunner = v) } }
                )
                if (settings.enableCloudFallbackRunner) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = settings.customRunnerUrl,
                        onValueChange = { v -> onUpdateSettings { it.copy(customRunnerUrl = v) } },
                        label = { Text("Custom Cloud Runner URL (optional)") },
                        placeholder = { Text("Leave blank for default Wandbox Linux API") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("settings_custom_runner_url")
                    )
                }
            }

            // 7. Git Identity & GitHub Accounts
            item {
                HorizontalDivider(color = palette.borderSubtle)
                Spacer(Modifier.height(10.dp))
                SectionHeader("Git Identity & GitHub Accounts")
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = onOpenGitHubHub,
                    colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = Color(0xFF062033)),
                    modifier = Modifier.fillMaxWidth().testTag("settings_manage_github_accounts_btn")
                ) {
                    Icon(Icons.Rounded.Hub, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (activeGitHubUsername != null) "Manage GitHub Accounts (@$activeGitHubUsername • $gitHubAccountCount saved)"
                        else "Add / Switch GitHub Accounts ($gitHubAccountCount saved)"
                    )
                }
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = settings.gitAuthorName,
                    onValueChange = { v -> onUpdateSettings { it.copy(gitAuthorName = v) } },
                    label = { Text("Git Author Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = settings.gitAuthorEmail,
                    onValueChange = { v -> onUpdateSettings { it.copy(gitAuthorEmail = v) } },
                    label = { Text("Git Author Email") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = settings.gitToken,
                    onValueChange = { v -> onUpdateSettings { it.copy(gitToken = v) } },
                    label = { Text("GitHub Personal Access Token (optional)") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(16.dp))
                HorizontalDivider(color = palette.borderSubtle)
                Spacer(Modifier.height(10.dp))
                SectionHeader("About RonIDE & Updates")
                Spacer(Modifier.height(8.dp))
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = palette.surfaceElevated,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .border(
                            1.dp,
                            if (hasAppUpdate) palette.runGreen.copy(alpha = 0.6f) else palette.borderSubtle,
                            RoundedCornerShape(12.dp)
                        )
                        .clickable(onClick = onOpenCredits)
                        .testTag("settings_open_credits_card")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            Icons.Rounded.Info,
                            contentDescription = "About and Credits",
                            tint = if (hasAppUpdate) palette.runGreen else palette.accent,
                            modifier = Modifier.size(22.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (hasAppUpdate) "Credits & App Updates (Update Available)" else "Credits & App Updates",
                                style = MaterialTheme.typography.titleSmall,
                                color = palette.textPrimary,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Made by Ron • GitHub Ron015 • v${com.ronide.BuildConfig.VERSION_NAME}",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.gutterText
                            )
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                OutlinedButton(
                    onClick = onResetToDefaults,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.RestartAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Reset Editor & Preview Settings to Defaults")
                }
                Spacer(Modifier.height(28.dp))
            }
        }
    }
}

@Composable
private fun QuickStorageChip(
    label: String,
    active: Boolean,
    onClick: () -> Unit
) {
    val palette = LocalSyntaxPalette.current
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (active) palette.accent.copy(alpha = 0.2f) else palette.surfaceChrome)
            .border(1.dp, if (active) palette.accent else palette.borderSubtle, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (active) palette.accent else palette.textPrimary,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
        )
    }
}

@Composable
private fun SectionHeader(title: String) {
    val palette = LocalSyntaxPalette.current
    Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        color = palette.accent,
        fontWeight = FontWeight.Bold
    )
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val palette = LocalSyntaxPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = palette.textPrimary)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = palette.gutterText)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
