package com.ronide.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FindReplace
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.KeyboardTab
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Search
import androidx.compose.ui.window.Dialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ronide.data.model.CodeLanguage
import com.ronide.data.model.CompletionItem
import com.ronide.data.model.DiagnosticIssue
import com.ronide.data.model.EditorSettings
import com.ronide.data.model.OpenTab
import com.ronide.data.model.OpenTabHeader
import com.ronide.editor.SyntaxHighlightTransformation
import com.ronide.ui.theme.IdeThemes
import com.ronide.ui.theme.LocalSyntaxPalette
import com.ronide.ui.theme.toFontFamily
import com.ronide.util.DevicePerformanceProfile

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun OpenTabsBar(
    tabs: List<OpenTabHeader>,
    activeTabPath: String?,
    onSelectTab: (String) -> Unit,
    onCloseTab: (String) -> Unit,
    onCloseOtherTabs: (String) -> Unit,
    onCloseTabsToRight: (String) -> Unit,
    onCloseTabsToLeft: (String) -> Unit,
    onCloseSavedTabs: () -> Unit,
    onCloseAllTabs: () -> Unit,
    onNewFileClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalSyntaxPalette.current
    var showBarMenu by remember { mutableStateOf(false) }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(40.dp)
            .background(palette.surfaceChrome),
        verticalAlignment = Alignment.CenterVertically
    ) {
        LazyRow(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            items(tabs, key = { it.relativePath }) { tab ->
                val isActive = tab.relativePath == activeTabPath
                val badgeColor = IdeThemes.languageBadgeColor(tab.language)
                val tabShape = RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp)
                val tabIndex = tabs.indexOfFirst { it.relativePath == tab.relativePath }
                var showTabMenu by remember(tab.relativePath) { mutableStateOf(false) }

                Box {
                    Row(
                        modifier = Modifier
                            .height(38.dp)
                            .padding(horizontal = 2.dp)
                            .background(if (isActive) palette.editorBg else Color.Transparent, tabShape)
                            .then(
                                if (isActive) Modifier.border(1.dp, palette.borderSubtle, tabShape)
                                else Modifier
                            )
                            .combinedClickable(
                                onClick = { onSelectTab(tab.relativePath) },
                                onLongClick = { showTabMenu = true }
                            )
                            .padding(start = 10.dp, end = 4.dp)
                            .testTag("tab_${tab.name}"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .background(badgeColor, CircleShape)
                        )
                        Text(
                            text = tab.name,
                            style = MaterialTheme.typography.labelLarge,
                            color = if (isActive) palette.textPrimary else palette.gutterText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 136.dp)
                        )
                        if (tab.isDirty) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .background(palette.accent, CircleShape)
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clickable { onCloseTab(tab.relativePath) },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Close ${tab.name}",
                                tint = palette.gutterText,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }

                    DropdownMenu(
                        expanded = showTabMenu,
                        onDismissRequest = { showTabMenu = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("Close This Tab") },
                            onClick = { showTabMenu = false; onCloseTab(tab.relativePath) }
                        )
                        if (tabs.size > 1) {
                            DropdownMenuItem(
                                text = { Text("Close Others") },
                                onClick = { showTabMenu = false; onCloseOtherTabs(tab.relativePath) }
                            )
                        }
                        if (tabIndex in 0 until tabs.lastIndex) {
                            DropdownMenuItem(
                                text = { Text("Close Tabs to the Right") },
                                onClick = { showTabMenu = false; onCloseTabsToRight(tab.relativePath) }
                            )
                        }
                        if (tabIndex > 0) {
                            DropdownMenuItem(
                                text = { Text("Close Tabs to the Left") },
                                onClick = { showTabMenu = false; onCloseTabsToLeft(tab.relativePath) }
                            )
                        }
                        if (tabs.any { !it.isDirty }) {
                            DropdownMenuItem(
                                text = { Text("Close Saved Tabs") },
                                onClick = { showTabMenu = false; onCloseSavedTabs() }
                            )
                        }
                        HorizontalDivider(color = palette.borderSubtle)
                        DropdownMenuItem(
                            text = { Text("Close All Tabs", color = MaterialTheme.colorScheme.error) },
                            onClick = { showTabMenu = false; onCloseAllTabs() }
                        )
                    }
                }
            }
        }

        if (tabs.isNotEmpty()) {
            Box {
                IconButton(
                    onClick = { showBarMenu = true },
                    modifier = Modifier
                        .size(36.dp)
                        .testTag("tabs_close_menu_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = "Tab close options",
                        tint = palette.gutterText,
                        modifier = Modifier.size(18.dp)
                    )
                }
                DropdownMenu(
                    expanded = showBarMenu,
                    onDismissRequest = { showBarMenu = false }
                ) {
                    activeTabPath?.let { active ->
                        DropdownMenuItem(
                            text = { Text("Close Active Tab") },
                            onClick = { showBarMenu = false; onCloseTab(active) }
                        )
                        if (tabs.size > 1) {
                            DropdownMenuItem(
                                text = { Text("Close All Except Active") },
                                onClick = { showBarMenu = false; onCloseOtherTabs(active) }
                            )
                            val activeIdx = tabs.indexOfFirst { it.relativePath == active }
                            if (activeIdx in 0 until tabs.lastIndex) {
                                DropdownMenuItem(
                                    text = { Text("Close Tabs to the Right") },
                                    onClick = { showBarMenu = false; onCloseTabsToRight(active) }
                                )
                            }
                            if (activeIdx > 0) {
                                DropdownMenuItem(
                                    text = { Text("Close Tabs to the Left") },
                                    onClick = { showBarMenu = false; onCloseTabsToLeft(active) }
                                )
                            }
                        }
                    }
                    if (tabs.any { !it.isDirty }) {
                        DropdownMenuItem(
                            text = { Text("Close Saved Tabs") },
                            onClick = { showBarMenu = false; onCloseSavedTabs() }
                        )
                    }
                    HorizontalDivider(color = palette.borderSubtle)
                    DropdownMenuItem(
                        text = { Text("Close All Tabs (${tabs.size})", color = MaterialTheme.colorScheme.error) },
                        onClick = { showBarMenu = false; onCloseAllTabs() }
                    )
                }
            }
        }

        IconButton(
            onClick = onNewFileClick,
            modifier = Modifier
                .size(40.dp)
                .testTag("new_file_tab_button")
        ) {
            Icon(
                imageVector = Icons.Rounded.Add,
                contentDescription = "New File",
                tint = palette.accent,
                modifier = Modifier.size(20.dp)
            )
        }
    }
    HorizontalDivider(color = palette.borderSubtle, thickness = 1.dp)
}

@Composable
fun CodeEditorPane(
    activeTab: OpenTab?,
    settings: EditorSettings,
    completions: List<CompletionItem>,
    diagnostics: List<DiagnosticIssue>,
    showFindReplace: Boolean,
    findQuery: String,
    replaceQuery: String,
    findCaseSensitive: Boolean,
    findUseRegex: Boolean = false,
    onValueChange: (TextFieldValue) -> Unit,
    onZoomFontSizeChanged: (Int) -> Unit = {},
    onApplyCompletion: (CompletionItem) -> Unit,
    onEmmetExpand: () -> Unit,
    onInsertSymbol: (String, Int) -> Unit,
    onMoveCursor: (Int) -> Unit,
    onToggleComment: () -> Unit,
    onDuplicateLine: () -> Unit,
    onFormatCode: () -> Unit,
    onSave: () -> Unit,
    onChangeLanguage: (CodeLanguage) -> Unit,
    onJumpToLine: (Int) -> Unit,
    onToggleFindReplace: () -> Unit = {},
    onUpdateFindQuery: (String) -> Unit,
    onUpdateReplaceQuery: (String) -> Unit,
    onToggleFindCase: () -> Unit,
    onToggleFindRegex: () -> Unit = {},
    onFindPrev: () -> Unit = {},
    onFindNext: () -> Unit,
    onReplaceOne: () -> Unit,
    onReplaceAll: () -> Unit,
    onCloseFindReplace: () -> Unit,
    onOpenDrawer: () -> Unit,
    onNewFile: () -> Unit,
    onExtractZip: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val palette = LocalSyntaxPalette.current

    if (activeTab == null) {
        EmptyWorkspaceHero(
            onOpenFiles = onOpenDrawer,
            onNewFile = onNewFile,
            modifier = modifier
        )
        return
    }

    if (activeTab.isBinary) {
        BinaryFilePreviewPane(
            tab = activeTab,
            onExtractZip = onExtractZip,
            modifier = modifier
        )
        return
    }

    val codeFontFamily = settings.fontChoice.toFontFamily()
    val text = activeTab.content.text
    val cursor = activeTab.content.selection.start.coerceIn(0, text.length)
    val lineCount = remember(text) {
        var count = 1
        for (i in 0 until text.length) {
            if (text[i] == '\n') count++
        }
        count
    }
    val currentLine = remember(text, cursor) {
        var count = 1
        for (i in 0 until cursor) {
            if (text[i] == '\n') count++
        }
        count
    }
    val currentCol = remember(text, cursor) {
        val lastNl = text.lastIndexOf('\n', (cursor - 1).coerceAtLeast(0))
        cursor - lastNl
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(palette.editorBg)
    ) {
        // In-File Search & Replace Overlay Bar
        if (showFindReplace) {
            val matchInfo = remember(text, findQuery, findCaseSensitive, findUseRegex, activeTab.content.selection) {
                if (findQuery.isEmpty()) 0 to 0
                else {
                    val ranges = computeFileSearchMatches(text, findQuery, findCaseSensitive, findUseRegex)
                    if (ranges.isEmpty()) 0 to 0
                    else {
                        val selStart = activeTab.content.selection.min
                        val idx = ranges.indexOfFirst { it.first == selStart }.let { found ->
                            if (found >= 0) found + 1
                            else (ranges.indexOfFirst { it.first > selStart }.takeIf { it >= 0 } ?: 0)
                        }
                        idx to ranges.size
                    }
                }
            }
            FindReplaceBar(
                findQuery = findQuery,
                replaceQuery = replaceQuery,
                caseSensitive = findCaseSensitive,
                useRegex = findUseRegex,
                currentMatchIndex = matchInfo.first,
                totalMatches = matchInfo.second,
                onFindChange = onUpdateFindQuery,
                onReplaceChange = onUpdateReplaceQuery,
                onToggleCase = onToggleFindCase,
                onToggleRegex = onToggleFindRegex,
                onFindPrev = onFindPrev,
                onFindNext = onFindNext,
                onReplaceOne = onReplaceOne,
                onReplaceAll = onReplaceAll,
                onClose = onCloseFindReplace
            )
        }

        // Real-time Diagnostics Strip
        val firstIssue = diagnostics.firstOrNull()
        if (firstIssue != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.diffRemoveBg)
                    .clickable { onJumpToLine(firstIssue.line) }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.ErrorOutline,
                    contentDescription = "Syntax issue",
                    tint = palette.diffRemoveText,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = "Ln ${firstIssue.line}: ${firstIssue.message}",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.diffRemoveText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (diagnostics.size > 1) {
                    Text(
                        text = "+${diagnostics.size - 1}",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.diffRemoveText
                    )
                }
            }
        }

        // Native AOT Android Code Editor + Sticky Canvas Line Gutter + Error Underlines + Pinch Zoom
        NativeCodeEditorSurface(
            fileKey = activeTab.relativePath,
            value = activeTab.content,
            language = activeTab.language,
            settings = settings,
            palette = palette,
            diagnostics = diagnostics,
            searchHighlightQuery = if (showFindReplace) findQuery else "",
            searchCaseSensitive = findCaseSensitive,
            searchUseRegex = findUseRegex,
            onValueChange = onValueChange,
            onZoomFontSizeChanged = onZoomFontSizeChanged,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .testTag("code_editor_input")
        )

        // Autocomplete, Block & Emmet Suggestion Strip
        if (settings.showAutocomplete && completions.isNotEmpty()) {
            HorizontalDivider(color = palette.borderSubtle, thickness = 1.dp)
            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.surfaceElevated)
                    .padding(vertical = 6.dp),
                contentPadding = PaddingValues(horizontal = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(completions, key = { "${it.kind}_${it.label}_${it.detail}" }) { item ->
                    val kindColor = when (item.kind) {
                        "EMMET", "BLK" -> palette.runGreen
                        "SYM" -> palette.type
                        "SNIP", "TAG" -> palette.keyword
                        else -> palette.accent
                    }
                    Row(
                        modifier = Modifier
                            .background(palette.surfaceChrome, RoundedCornerShape(8.dp))
                            .border(1.dp, kindColor.copy(alpha = 0.4f), RoundedCornerShape(8.dp))
                            .clickable { onApplyCompletion(item) }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                            .testTag("completion_${item.label}"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .background(kindColor.copy(alpha = 0.16f), RoundedCornerShape(4.dp))
                                .padding(horizontal = 4.dp, vertical = 1.dp)
                        ) {
                            Text(
                                text = item.kind,
                                style = MaterialTheme.typography.labelSmall,
                                color = kindColor,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Column {
                            Text(
                                text = item.label,
                                style = TextStyle(
                                    fontFamily = codeFontFamily,
                                    fontSize = 12.sp,
                                    color = palette.textPrimary,
                                    fontWeight = FontWeight.SemiBold
                                ),
                                maxLines = 1
                            )
                            Text(
                                text = item.detail,
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.gutterText,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }

        // Spck Signature Touch Extra Keyboard Row
        if (settings.showExtraKeyboard) {
            TouchExtraKeyboardRow(
                tabSize = settings.tabSize,
                onEmmetExpand = onEmmetExpand,
                onInsertSymbol = onInsertSymbol,
                onMoveCursor = onMoveCursor,
                onToggleComment = onToggleComment,
                onDuplicateLine = onDuplicateLine,
                onFormatCode = onFormatCode,
                onSearchInFile = onToggleFindReplace,
                onSave = onSave
            )
        }

        // Bottom IDE Status Bar
        EditorStatusFooter(
            line = currentLine,
            col = currentCol,
            language = activeTab.language,
            tabSize = settings.tabSize,
            isDirty = activeTab.isDirty,
            issuesCount = diagnostics.size,
            onChangeLanguage = onChangeLanguage
        )
    }
}

@Composable
private fun TouchExtraKeyboardRow(
    tabSize: Int,
    onEmmetExpand: () -> Unit,
    onInsertSymbol: (String, Int) -> Unit,
    onMoveCursor: (Int) -> Unit,
    onToggleComment: () -> Unit,
    onDuplicateLine: () -> Unit,
    onFormatCode: () -> Unit,
    onSearchInFile: () -> Unit,
    onSave: () -> Unit
) {
    val palette = LocalSyntaxPalette.current
    val symbols = remember(tabSize) {
        listOf(
            "<" to 0,
            ">" to 0,
            "/" to 0,
            "=" to 0,
            "\"\"" to 1,
            "''" to 1,
            "{}" to 1,
            "()" to 1,
            "[]" to 1,
            ";" to 0,
            ":" to 0,
            "." to 0,
            "$" to 0,
            "=>" to 0,
            "&&" to 0,
            "||" to 0,
            "!" to 0,
            "`" to 0
        )
    }

    val tabSpaces = remember(tabSize) { " ".repeat(tabSize) }
    val keyShape = remember { RoundedCornerShape(6.dp) }

    HorizontalDivider(color = palette.borderSubtle, thickness = 1.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp)
            .background(palette.surfaceChrome)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        AccessoryIconKey(
            icon = Icons.AutoMirrored.Rounded.KeyboardTab,
            description = "Tab indent",
            tint = palette.accent,
            shape = keyShape,
            onClick = { onInsertSymbol(tabSpaces, 0) }
        )
        AccessoryTextKey(
            label = "⚡",
            tint = palette.runGreen,
            tag = "key_emmet",
            shape = keyShape,
            onClick = onEmmetExpand
        )
        AccessoryIconKey(
            icon = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
            description = "Cursor left",
            shape = keyShape,
            onClick = { onMoveCursor(-1) }
        )
        AccessoryIconKey(
            icon = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            description = "Cursor right",
            shape = keyShape,
            onClick = { onMoveCursor(1) }
        )
        symbols.forEach { (sym, backOffset) ->
            AccessoryTextKey(
                label = sym,
                shape = keyShape,
                onClick = { onInsertSymbol(sym, backOffset) }
            )
        }
        AccessoryTextKey(label = "//", tint = palette.accent, shape = keyShape, onClick = onToggleComment)
        AccessoryIconKey(
            icon = Icons.Rounded.ContentCopy,
            description = "Duplicate line",
            shape = keyShape,
            onClick = onDuplicateLine
        )
        AccessoryIconKey(
            icon = Icons.Rounded.Search,
            description = "Search in file",
            tint = palette.accent,
            shape = keyShape,
            onClick = onSearchInFile
        )
        AccessoryIconKey(
            icon = Icons.Rounded.AutoFixHigh,
            description = "Format code",
            tint = palette.accent,
            shape = keyShape,
            onClick = onFormatCode
        )
        AccessoryIconKey(
            icon = Icons.Rounded.Save,
            description = "Save file",
            tint = palette.runGreen,
            shape = keyShape,
            onClick = onSave
        )
    }
}

@Composable
private fun AccessoryTextKey(
    label: String,
    tint: Color? = null,
    tag: String? = null,
    shape: RoundedCornerShape = RoundedCornerShape(6.dp),
    onClick: () -> Unit
) {
    val palette = LocalSyntaxPalette.current
    Box(
        modifier = Modifier
            .height(34.dp)
            .widthIn(min = 36.dp)
            .background(palette.surfaceElevated, shape)
            .clickable(onClick = onClick)
            .then(if (tag != null) Modifier.testTag(tag) else Modifier)
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = tint ?: palette.textPrimary,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun AccessoryIconKey(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    tint: Color? = null,
    shape: RoundedCornerShape = RoundedCornerShape(6.dp),
    onClick: () -> Unit
) {
    val palette = LocalSyntaxPalette.current
    Box(
        modifier = Modifier
            .size(36.dp, 34.dp)
            .background(palette.surfaceElevated, shape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            tint = tint ?: palette.textPrimary,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun EditorStatusFooter(
    line: Int,
    col: Int,
    language: CodeLanguage,
    tabSize: Int,
    isDirty: Boolean,
    issuesCount: Int,
    onChangeLanguage: (CodeLanguage) -> Unit
) {
    val palette = LocalSyntaxPalette.current
    var showLangMenu by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(26.dp)
            .background(palette.gutterBg)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Ln $line, Col $col",
                style = MaterialTheme.typography.labelSmall,
                color = palette.gutterText
            )
            Text(
                text = if (isDirty) "Modified" else "Saved",
                style = MaterialTheme.typography.labelSmall,
                color = if (isDirty) palette.accent else palette.runGreen
            )
            if (issuesCount > 0) {
                Text(
                    text = "$issuesCount issue${if (issuesCount > 1) "s" else ""}",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.diffRemoveText
                )
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Spaces: $tabSize",
                style = MaterialTheme.typography.labelSmall,
                color = palette.gutterText
            )
            Box {
                Row(
                    modifier = Modifier
                        .clickable { showLangMenu = true }
                        .padding(horizontal = 4.dp)
                        .testTag("status_language_picker_btn"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = language.displayName,
                        style = MaterialTheme.typography.labelSmall,
                        color = IdeThemes.languageBadgeColor(language),
                        fontWeight = FontWeight.Bold
                    )
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = "Change syntax language",
                        tint = palette.gutterText,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }
    }

    if (showLangMenu) {
        LanguagePickerDialog(
            currentLanguage = language,
            onSelect = { chosen ->
                showLangMenu = false
                onChangeLanguage(chosen)
            },
            onDismiss = { showLangMenu = false }
        )
    }
}

@Composable
private fun LanguagePickerDialog(
    currentLanguage: CodeLanguage,
    onSelect: (CodeLanguage) -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalSyntaxPalette.current
    var query by remember { mutableStateOf("") }
    val filtered = remember(query) {
        if (query.isBlank()) CodeLanguage.entries
        else CodeLanguage.entries.filter { lang ->
            lang.displayName.contains(query, ignoreCase = true) ||
                lang.shortBadge.contains(query, ignoreCase = true) ||
                lang.extensions.any { it.contains(query.trimStart('.'), ignoreCase = true) }
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = palette.surfaceChrome,
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, palette.borderSubtle, RoundedCornerShape(16.dp))
                .testTag("language_picker_dialog")
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Text(
                    text = "Syntax Language (${CodeLanguage.entries.size})",
                    style = MaterialTheme.typography.titleMedium,
                    color = palette.textPrimary
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Rounded.Search, contentDescription = null, tint = palette.accent, modifier = Modifier.size(18.dp))
                    CompactIdeInput(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = "Search language or extension (e.g. py, rs, sql)...",
                        modifier = Modifier.weight(1f).testTag("language_search_input")
                    )
                }
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = palette.borderSubtle)
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                ) {
                    items(filtered, key = { it.name }) { lang ->
                        val selected = lang == currentLanguage
                        val badgeColor = IdeThemes.languageBadgeColor(lang)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    if (selected) palette.accent.copy(alpha = 0.14f) else Color.Transparent,
                                    RoundedCornerShape(8.dp)
                                )
                                .clickable { onSelect(lang) }
                                .padding(horizontal = 8.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .background(badgeColor.copy(alpha = 0.2f), RoundedCornerShape(6.dp))
                                    .padding(horizontal = 6.dp, vertical = 3.dp)
                            ) {
                                Text(
                                    text = lang.shortBadge,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = badgeColor,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = lang.displayName,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = palette.textPrimary,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                                )
                                Text(
                                    text = lang.extensions.take(4).joinToString("  ") { ".$it" },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.gutterText
                                )
                            }
                            if (selected) {
                                Icon(Icons.Rounded.Check, contentDescription = "Selected", tint = palette.accent, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun computeFileSearchMatches(
    text: String,
    query: String,
    caseSensitive: Boolean,
    useRegex: Boolean
): List<IntRange> {
    if (query.isEmpty() || text.isEmpty()) return emptyList()
    val results = ArrayList<IntRange>(32)
    if (useRegex) {
        val options = if (caseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE)
        val regex = runCatching { Regex(query, options) }.getOrNull() ?: return emptyList()
        for (m in regex.findAll(text)) {
            if (m.range.last >= m.range.first) {
                results.add(m.range)
                if (results.size >= 500) break
            }
        }
    } else {
        val ignoreCase = !caseSensitive
        var idx = text.indexOf(query, 0, ignoreCase = ignoreCase)
        while (idx >= 0 && results.size < 500) {
            results.add(idx until (idx + query.length))
            idx = text.indexOf(query, idx + query.length, ignoreCase = ignoreCase)
        }
    }
    return results
}

@Composable
private fun FindReplaceBar(
    findQuery: String,
    replaceQuery: String,
    caseSensitive: Boolean,
    useRegex: Boolean,
    currentMatchIndex: Int,
    totalMatches: Int,
    onFindChange: (String) -> Unit,
    onReplaceChange: (String) -> Unit,
    onToggleCase: () -> Unit,
    onToggleRegex: () -> Unit,
    onFindPrev: () -> Unit,
    onFindNext: () -> Unit,
    onReplaceOne: () -> Unit,
    onReplaceAll: () -> Unit,
    onClose: () -> Unit
) {
    val palette = LocalSyntaxPalette.current
    var showReplaceRow by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.surfaceElevated)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            IconButton(
                onClick = { showReplaceRow = !showReplaceRow },
                modifier = Modifier.size(30.dp).testTag("toggle_replace_row_btn")
            ) {
                Icon(
                    imageVector = if (showReplaceRow) Icons.Rounded.KeyboardArrowDown else Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = "Toggle Replace",
                    tint = palette.accent,
                    modifier = Modifier.size(18.dp)
                )
            }
            CompactIdeInput(
                value = findQuery,
                onValueChange = onFindChange,
                placeholder = "Search in current file...",
                modifier = Modifier
                    .weight(1f)
                    .testTag("find_input")
            )
            if (findQuery.isNotEmpty()) {
                Text(
                    text = if (totalMatches == 0) "0/0" else "${currentMatchIndex.coerceAtLeast(1)}/$totalMatches",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (totalMatches == 0) palette.diffRemoveText else palette.accent,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 2.dp)
                )
            }
            Box(
                modifier = Modifier
                    .background(
                        if (caseSensitive) palette.accent else palette.surfaceChrome,
                        RoundedCornerShape(6.dp)
                    )
                    .clickable(onClick = onToggleCase)
                    .padding(horizontal = 7.dp, vertical = 6.dp)
                    .testTag("find_case_toggle")
            ) {
                Text(
                    text = "Aa",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (caseSensitive) Color(0xFF062033) else palette.textPrimary,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Box(
                modifier = Modifier
                    .background(
                        if (useRegex) palette.accent else palette.surfaceChrome,
                        RoundedCornerShape(6.dp)
                    )
                    .clickable(onClick = onToggleRegex)
                    .padding(horizontal = 7.dp, vertical = 6.dp)
                    .testTag("find_regex_toggle")
            ) {
                Text(
                    text = ".*",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (useRegex) Color(0xFF062033) else palette.textPrimary,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .background(palette.surfaceChrome, RoundedCornerShape(6.dp))
                    .clickable(onClick = onFindPrev)
                    .testTag("find_prev_btn"),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = "Previous match", tint = palette.textPrimary, modifier = Modifier.size(18.dp))
            }
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .background(palette.surfaceChrome, RoundedCornerShape(6.dp))
                    .clickable(onClick = onFindNext)
                    .testTag("find_next_btn"),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Next match", tint = palette.textPrimary, modifier = Modifier.size(18.dp))
            }
            IconButton(onClick = onClose, modifier = Modifier.size(30.dp).testTag("find_close_btn")) {
                Icon(Icons.Rounded.Close, contentDescription = "Close search bar", tint = palette.gutterText, modifier = Modifier.size(18.dp))
            }
        }

        if (showReplaceRow) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Spacer(modifier = Modifier.width(30.dp))
                CompactIdeInput(
                    value = replaceQuery,
                    onValueChange = onReplaceChange,
                    placeholder = "Replace with...",
                    modifier = Modifier
                        .weight(1f)
                        .testTag("replace_input")
                )
                Box(
                    modifier = Modifier
                        .background(palette.surfaceChrome, RoundedCornerShape(6.dp))
                        .clickable(onClick = onReplaceOne)
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                        .testTag("replace_one_btn")
                ) {
                    Text(
                        text = "Replace",
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.accent
                    )
                }
                Box(
                    modifier = Modifier
                        .background(palette.surfaceChrome, RoundedCornerShape(6.dp))
                        .clickable(onClick = onReplaceAll)
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                        .testTag("replace_all_btn")
                ) {
                    Text(
                        text = "All",
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.runGreen
                    )
                }
            }
        }
    }
    HorizontalDivider(color = palette.borderSubtle)
}

@Composable
fun CompactIdeInput(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier
) {
    val palette = LocalSyntaxPalette.current
    val inputShape = RoundedCornerShape(8.dp)
    Box(
        modifier = modifier
            .heightIn(min = 34.dp)
            .background(palette.surfaceChrome, inputShape)
            .border(1.dp, palette.borderSubtle, inputShape)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        if (value.isEmpty()) {
            Text(
                text = placeholder,
                style = MaterialTheme.typography.bodySmall,
                color = palette.gutterText
            )
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = TextStyle(
                color = palette.textPrimary,
                fontSize = 13.sp
            ),
            cursorBrush = SolidColor(palette.accent),
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun EmptyWorkspaceHero(
    onOpenFiles: () -> Unit,
    onNewFile: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalSyntaxPalette.current
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(palette.editorBg)
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        val cardShape = RoundedCornerShape(16.dp)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 460.dp)
                .background(palette.surfaceChrome, cardShape)
                .border(1.dp, palette.borderSubtle, cardShape)
                .padding(20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .background(palette.accent.copy(alpha = 0.15f), RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Code,
                    contentDescription = "RonIDE",
                    tint = palette.accent,
                    modifier = Modifier.size(28.dp)
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "RonIDE",
                    style = MaterialTheme.typography.titleLarge,
                    color = palette.textPrimary
                )
                Text(
                    text = "Code Editor, Git, Linux Terminal & X11 Workspace",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.gutterText
                )
            }
        }

        Spacer(modifier = Modifier.height(20.dp))
        Text(
            text = "No file currently open",
            style = MaterialTheme.typography.titleMedium,
            color = palette.textPrimary
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "Open a file from the workspace sidebar or create a new source file to start coding.",
            style = MaterialTheme.typography.bodyMedium,
            color = palette.gutterText
        )
        Spacer(modifier = Modifier.height(20.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = onOpenFiles,
                colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = Color(0xFF062033)),
                modifier = Modifier.testTag("empty_open_files_btn")
            ) {
                Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Browse Files")
            }
            OutlinedButton(
                onClick = onNewFile,
                modifier = Modifier.testTag("empty_new_file_btn")
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("New File")
            }
        }
    }
}
