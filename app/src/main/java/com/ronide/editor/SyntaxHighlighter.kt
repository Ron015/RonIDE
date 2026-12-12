package com.ronide.editor

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import com.ronide.data.model.CodeLanguage
import com.ronide.ui.theme.SyntaxPalette
import com.ronide.util.DevicePerformanceProfile
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

class SyntaxHighlightTransformation(
    private val language: CodeLanguage,
    private val palette: SyntaxPalette,
    private val searchHighlightQuery: String = "",
    private val searchCaseSensitive: Boolean = false
) : VisualTransformation {

    private var cachedText: String? = null
    private var cachedResult: TransformedText? = null

    override fun filter(text: AnnotatedString): TransformedText {
        val raw = text.text
        val prev = cachedResult
        if (prev != null && (cachedText === raw || (cachedText?.length == raw.length && cachedText == raw))) {
            return prev
        }
        val highlighted = SyntaxHighlighter.highlight(
            code = raw,
            language = language,
            palette = palette,
            searchQuery = searchHighlightQuery,
            caseSensitive = searchCaseSensitive
        )
        val transformed = TransformedText(highlighted, OffsetMapping.Identity)
        cachedText = raw
        cachedResult = transformed
        return transformed
    }
}

/**
 * Ultra-fast single-pass O(n) syntax highlighter using color-only SpanStyles.
 *
 * Performance properties:
 * - Zero regex passes on the UI thread during typing (1 linear character scan).
 * - Color-only spans (no Bold/Italic typeface switching) keep the entire code buffer
 *   in a single Skia/HWUI monospace glyph atlas with minimal GPU texture work.
 * - Hard span cap prevents MultiParagraph layout stalls on large source files.
 */
object SyntaxHighlighter {

    private class PaletteStyles(palette: SyntaxPalette) {
        val keyword = SpanStyle(color = palette.keyword)
        val number = SpanStyle(color = palette.number)
        val string = SpanStyle(color = palette.string)
        val attribute = SpanStyle(color = palette.attribute)
        val comment = SpanStyle(color = palette.comment)
        val tag = SpanStyle(color = palette.tag)
        val accent = SpanStyle(color = palette.accent)
        val function = SpanStyle(color = palette.function)
        val type = SpanStyle(color = palette.type)
        val heading = SpanStyle(color = palette.accent, fontWeight = FontWeight.Bold)
        val bold = SpanStyle(color = palette.tag, fontWeight = FontWeight.Bold)
        val italic = SpanStyle(color = palette.attribute, fontStyle = FontStyle.Italic)
        val quote = SpanStyle(color = palette.comment, fontStyle = FontStyle.Italic)
        val inlineCode = SpanStyle(color = palette.string, background = palette.surfaceElevated.copy(alpha = 0.72f))
        val diffAdd = SpanStyle(color = palette.diffAddText, background = palette.diffAddBg)
        val diffDel = SpanStyle(color = palette.diffRemoveText, background = palette.diffRemoveBg)
        val searchMatch = SpanStyle(background = Color(0x66FBBF24), color = palette.textPrimary)
    }

    private class FastLanguageTables(
        val keywords: Set<String>,
        val types: Set<String>,
        val caseInsensitive: Boolean
    )

    @Volatile
    private var cachedPaletteRef: SyntaxPalette? = null

    @Volatile
    private var cachedStyles: PaletteStyles? = null

    private val langTableCache = ConcurrentHashMap<CodeLanguage, FastLanguageTables>()

    private val TEMPLATE_CODE_LANGS = setOf(
        CodeLanguage.JSX, CodeLanguage.TSX, CodeLanguage.VUE, CodeLanguage.SVELTE
    )
    private val SKIP_PASCAL_TYPE_LANGS = setOf(
        CodeLanguage.CSS, CodeLanguage.SCSS, CodeLanguage.SQL,
        CodeLanguage.DOCKERFILE, CodeLanguage.SHELL, CodeLanguage.BATCH,
        CodeLanguage.ASM, CodeLanguage.CMAKE
    )
    private val JSON_KEYWORDS = setOf("true", "false", "null")
    private val YAML_KEYWORDS = setOf("true", "false", "yes", "no", "null", "TRUE", "FALSE", "NULL")

    private fun stylesFor(palette: SyntaxPalette): PaletteStyles {
        val existing = cachedStyles
        if (existing != null && cachedPaletteRef == palette) return existing
        val created = PaletteStyles(palette)
        cachedPaletteRef = palette
        cachedStyles = created
        return created
    }

    private fun tablesFor(language: CodeLanguage, spec: LanguageSyntaxSpec): FastLanguageTables {
        return langTableCache.getOrPut(language) {
            if (spec.caseInsensitiveKeywords) {
                FastLanguageTables(
                    keywords = spec.keywords.mapTo(HashSet(spec.keywords.size)) { it.lowercase(Locale.US) },
                    types = spec.builtInTypes.mapTo(HashSet(spec.builtInTypes.size)) { it.lowercase(Locale.US) },
                    caseInsensitive = true
                )
            } else {
                FastLanguageTables(
                    keywords = HashSet(spec.keywords),
                    types = HashSet(spec.builtInTypes),
                    caseInsensitive = false
                )
            }
        }
    }

    fun trimMemory() {
        langTableCache.clear()
        cachedPaletteRef = null
        cachedStyles = null
    }

    fun highlight(
        code: String,
        language: CodeLanguage,
        palette: SyntaxPalette,
        searchQuery: String = "",
        caseSensitive: Boolean = false,
        useRegex: Boolean = false
    ): AnnotatedString {
        if (code.isEmpty()) return AnnotatedString("")
        val maxChars = DevicePerformanceProfile.maxSyntaxHighlightChars
        val styles = stylesFor(palette)
        val builder = AnnotatedString.Builder(code)
        val maxSpans = if (DevicePerformanceProfile.isLowEndDevice) 3_500 else 8_000
        val highlightInput = if (code.length > maxChars) code.substring(0, maxChars) else code

        when (language) {
            CodeLanguage.PLAIN_TEXT -> Unit
            CodeLanguage.DIFF -> highlightDiff(builder, highlightInput, styles, maxSpans)
            CodeLanguage.MARKDOWN -> highlightMarkdown(builder, highlightInput, styles, maxSpans)
            CodeLanguage.JSON -> highlightJson(builder, highlightInput, styles, maxSpans)
            CodeLanguage.YAML -> highlightYaml(builder, highlightInput, styles, maxSpans)
            CodeLanguage.TOML, CodeLanguage.INI -> highlightIniToml(builder, highlightInput, styles, maxSpans)
            CodeLanguage.TEX -> highlightTex(builder, highlightInput, styles, maxSpans)
            CodeLanguage.CSV -> highlightCsv(builder, highlightInput, styles, maxSpans)
            else -> highlightCodeSinglePass(builder, highlightInput, language, styles, maxSpans)
        }

        if (searchQuery.isNotEmpty()) {
            var hits = 0
            if (useRegex) {
                val options = if (caseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE)
                val regex = runCatching { Regex(searchQuery, options) }.getOrNull()
                if (regex != null) {
                    for (m in regex.findAll(code)) {
                        if (m.range.last >= m.range.first) {
                            builder.addStyle(styles.searchMatch, m.range.first, m.range.last + 1)
                            hits++
                            if (hits >= 300) break
                        }
                    }
                }
            } else {
                val ignoreCase = !caseSensitive
                var idx = code.indexOf(searchQuery, 0, ignoreCase = ignoreCase)
                while (idx >= 0 && hits < 300) {
                    builder.addStyle(styles.searchMatch, idx, idx + searchQuery.length)
                    idx = code.indexOf(searchQuery, idx + searchQuery.length, ignoreCase = ignoreCase)
                    hits++
                }
            }
        }

        return builder.toAnnotatedString()
    }

    private fun highlightDiff(
        builder: AnnotatedString.Builder,
        code: String,
        styles: PaletteStyles,
        maxSpans: Int
    ) {
        val len = code.length
        var i = 0
        var spans = 0
        while (i < len && spans < maxSpans) {
            val lineEnd = code.indexOf('\n', i).let { if (it < 0) len else it }
            if (lineEnd > i) {
                when (code[i]) {
                    '+' -> { builder.addStyle(styles.diffAdd, i, lineEnd); spans++ }
                    '-' -> { builder.addStyle(styles.diffDel, i, lineEnd); spans++ }
                    '@' -> if (i + 1 < lineEnd && code[i + 1] == '@') {
                        builder.addStyle(styles.accent, i, lineEnd); spans++
                    }
                }
            }
            i = lineEnd + 1
        }
    }

    private fun resolveFenceLanguage(tag: String): CodeLanguage {
        val clean = tag.trim().lowercase(Locale.US).substringBefore(' ').substringBefore('{')
        return when (clean) {
            "kt", "kotlin", "kts" -> CodeLanguage.KOTLIN
            "java" -> CodeLanguage.JAVA
            "py", "python", "python3" -> CodeLanguage.PYTHON
            "js", "javascript", "node" -> CodeLanguage.JAVASCRIPT
            "ts", "typescript" -> CodeLanguage.TYPESCRIPT
            "jsx" -> CodeLanguage.JSX
            "tsx" -> CodeLanguage.TSX
            "sh", "bash", "zsh", "shell", "console" -> CodeLanguage.SHELL
            "json", "jsonc" -> CodeLanguage.JSON
            "yml", "yaml" -> CodeLanguage.YAML
            "toml" -> CodeLanguage.TOML
            "xml", "html", "htm" -> CodeLanguage.HTML
            "css" -> CodeLanguage.CSS
            "scss", "sass" -> CodeLanguage.SCSS
            "sql" -> CodeLanguage.SQL
            "rs", "rust" -> CodeLanguage.RUST
            "go", "golang" -> CodeLanguage.GO
            "c" -> CodeLanguage.C
            "cpp", "c++", "cc", "cxx" -> CodeLanguage.CPP
            "cs", "csharp", "c#" -> CodeLanguage.CSHARP
            "rb", "ruby" -> CodeLanguage.RUBY
            "php" -> CodeLanguage.PHP
            "swift" -> CodeLanguage.SWIFT
            "dart" -> CodeLanguage.DART
            "groovy", "gradle" -> CodeLanguage.GROOVY
            "dockerfile", "docker" -> CodeLanguage.DOCKERFILE
            "diff", "patch" -> CodeLanguage.DIFF
            "ini", "properties", "env", "conf" -> CodeLanguage.INI
            "cmake" -> CodeLanguage.CMAKE
            "proto", "protobuf" -> CodeLanguage.PROTO
            "hcl", "tf", "terraform" -> CodeLanguage.TERRAFORM
            "bat", "cmd", "dos" -> CodeLanguage.BATCH
            "ps1", "powershell" -> CodeLanguage.POWERSHELL
            "lua" -> CodeLanguage.LUA
            else -> if (clean.isNotEmpty()) CodeLanguage.fromFileName("snippet.$clean") else CodeLanguage.PLAIN_TEXT
        }
    }

    private fun highlightMarkdown(
        builder: AnnotatedString.Builder,
        code: String,
        styles: PaletteStyles,
        maxSpans: Int
    ) {
        val len = code.length
        var i = 0
        var spans = 0
        var inFence = false
        var fenceChar = '`'
        var fenceLang = CodeLanguage.PLAIN_TEXT
        var fenceBodyStart = -1

        while (i < len && spans < maxSpans) {
            val lineEnd = code.indexOf('\n', i).let { if (it < 0) len else it }
            var lineStart = i
            while (lineStart < lineEnd && (code[lineStart] == ' ' || code[lineStart] == '\t') && (lineStart - i) < 4) {
                lineStart++
            }

            val isBacktickFence = lineEnd - lineStart >= 3 &&
                code[lineStart] == '`' && code[lineStart + 1] == '`' && code[lineStart + 2] == '`'
            val isTildeFence = lineEnd - lineStart >= 3 &&
                code[lineStart] == '~' && code[lineStart + 1] == '~' && code[lineStart + 2] == '~'

            if (!inFence && (isBacktickFence || isTildeFence)) {
                inFence = true
                fenceChar = code[lineStart]
                var fenceEnd = lineStart + 3
                while (fenceEnd < lineEnd && code[fenceEnd] == fenceChar) fenceEnd++
                builder.addStyle(styles.comment, lineStart, fenceEnd)
                spans++
                if (fenceEnd < lineEnd) {
                    val langTag = code.substring(fenceEnd, lineEnd)
                    fenceLang = resolveFenceLanguage(langTag)
                    builder.addStyle(styles.keyword, fenceEnd, lineEnd)
                    spans++
                } else {
                    fenceLang = CodeLanguage.PLAIN_TEXT
                }
                fenceBodyStart = (lineEnd + 1).coerceAtMost(len)
            } else if (inFence && ((fenceChar == '`' && isBacktickFence) || (fenceChar == '~' && isTildeFence))) {
                if (fenceBodyStart in 0 until i) {
                    spans += highlightMarkdownFenceBody(builder, code, fenceBodyStart, i, fenceLang, styles, maxSpans - spans)
                }
                builder.addStyle(styles.comment, lineStart, lineEnd)
                spans++
                inFence = false
                fenceBodyStart = -1
            } else if (!inFence && lineStart < lineEnd) {
                val first = code[lineStart]
                val trimmedLen = lineEnd - lineStart
                // Horizontal rules: ---, ***, ___
                val isRule = trimmedLen >= 3 && (first == '-' || first == '*' || first == '_') &&
                    (lineStart until lineEnd).all { code[it] == first || code[it] == ' ' }

                when {
                    first == '#' -> {
                        var hEnd = lineStart
                        while (hEnd < lineEnd && code[hEnd] == '#') hEnd++
                        if (hEnd < lineEnd && (code[hEnd] == ' ' || code[hEnd] == '\t')) {
                            builder.addStyle(styles.keyword, lineStart, hEnd)
                            builder.addStyle(styles.heading, hEnd, lineEnd)
                            spans += 2
                        } else {
                            builder.addStyle(styles.heading, lineStart, lineEnd)
                            spans++
                        }
                    }
                    isRule -> {
                        builder.addStyle(styles.comment, lineStart, lineEnd)
                        spans++
                    }
                    first == '>' -> {
                        builder.addStyle(styles.quote, lineStart, lineEnd)
                        spans++
                    }
                    else -> {
                        var j = lineStart
                        // Bullet list (- , * , + ) and task checkboxes (- [x] / - [ ])
                        if ((first == '-' || first == '*' || first == '+') && j + 1 < lineEnd && code[j + 1] == ' ') {
                            builder.addStyle(styles.keyword, j, j + 1)
                            spans++
                            j += 2
                            if (j + 2 < lineEnd && code[j] == '[' && code[j + 2] == ']' &&
                                (code[j + 1] == ' ' || code[j + 1] == 'x' || code[j + 1] == 'X')
                            ) {
                                builder.addStyle(if (code[j + 1] == ' ') styles.attribute else styles.accent, j, j + 3)
                                spans++
                                j += 3
                            }
                        } else if (first in '0'..'9') {
                            var d = j
                            while (d < lineEnd && code[d] in '0'..'9') d++
                            if (d + 1 < lineEnd && (code[d] == '.' || code[d] == ')') && code[d + 1] == ' ') {
                                builder.addStyle(styles.number, j, d + 1)
                                spans++
                                j = d + 2
                            }
                        }

                        // Inline tokens within the line
                        while (j < lineEnd && spans < maxSpans) {
                            val ch = code[j]
                            when {
                                ch == '`' -> {
                                    val close = code.indexOf('`', j + 1)
                                    if (close in (j + 1) until lineEnd) {
                                        builder.addStyle(styles.inlineCode, j, close + 1)
                                        spans++
                                        j = close + 1
                                        continue
                                    }
                                }
                                (ch == '*' && j + 1 < lineEnd && code[j + 1] == '*') ||
                                    (ch == '_' && j + 1 < lineEnd && code[j + 1] == '_') -> {
                                    val delim = if (ch == '*') "**" else "__"
                                    val close = code.indexOf(delim, j + 2)
                                    if (close in (j + 2) until lineEnd) {
                                        builder.addStyle(styles.bold, j, close + 2)
                                        spans++
                                        j = close + 2
                                        continue
                                    }
                                }
                                ch == '~' && j + 1 < lineEnd && code[j + 1] == '~' -> {
                                    val close = code.indexOf("~~", j + 2)
                                    if (close in (j + 2) until lineEnd) {
                                        builder.addStyle(styles.comment, j, close + 2)
                                        spans++
                                        j = close + 2
                                        continue
                                    }
                                }
                                (ch == '*' || ch == '_') && j + 1 < lineEnd && code[j + 1] != ' ' && code[j + 1] != ch -> {
                                    val close = code.indexOf(ch, j + 1)
                                    if (close in (j + 1) until lineEnd && code[close - 1] != ' ') {
                                        builder.addStyle(styles.italic, j, close + 1)
                                        spans++
                                        j = close + 1
                                        continue
                                    }
                                }
                                ch == '!' && j + 1 < lineEnd && code[j + 1] == '[' -> {
                                    val rb = code.indexOf("](", j + 2)
                                    if (rb in (j + 2) until lineEnd) {
                                        val rp = code.indexOf(')', rb + 2)
                                        if (rp in (rb + 2) until lineEnd) {
                                            builder.addStyle(styles.keyword, j, rb + 1)
                                            builder.addStyle(styles.string, rb + 1, rp + 1)
                                            spans += 2
                                            j = rp + 1
                                            continue
                                        }
                                    }
                                }
                                ch == '[' -> {
                                    val rb = code.indexOf("](", j + 1)
                                    if (rb in (j + 1) until lineEnd) {
                                        val rp = code.indexOf(')', rb + 2)
                                        if (rp in (rb + 2) until lineEnd) {
                                            builder.addStyle(styles.function, j, rb + 1)
                                            builder.addStyle(styles.accent, rb + 1, rp + 1)
                                            spans += 2
                                            j = rp + 1
                                            continue
                                        }
                                    }
                                }
                                ch == '<' && j + 1 < lineEnd && (isAsciiLetter(code[j + 1]) || code[j + 1] == '/' || code[j + 1] == '!') -> {
                                    val close = code.indexOf('>', j + 1)
                                    if (close in (j + 2) until lineEnd) {
                                        builder.addStyle(styles.tag, j, close + 1)
                                        spans++
                                        j = close + 1
                                        continue
                                    }
                                }
                                ch == 'h' && (code.startsWith("https://", j) || code.startsWith("http://", j)) -> {
                                    var uEnd = j
                                    while (uEnd < lineEnd && code[uEnd] != ' ' && code[uEnd] != ')' && code[uEnd] != '>' && code[uEnd] != '"' && code[uEnd] != '\'') {
                                        uEnd++
                                    }
                                    builder.addStyle(styles.accent, j, uEnd)
                                    spans++
                                    j = uEnd
                                    continue
                                }
                                ch == '|' -> {
                                    builder.addStyle(styles.comment, j, j + 1)
                                    spans++
                                }
                            }
                            j++
                        }
                    }
                }
            }
            i = lineEnd + 1
        }

        // Unclosed fence at EOF
        if (inFence && fenceBodyStart in 0 until len && spans < maxSpans) {
            highlightMarkdownFenceBody(builder, code, fenceBodyStart, len, fenceLang, styles, maxSpans - spans)
        }
    }

    private fun highlightMarkdownFenceBody(
        builder: AnnotatedString.Builder,
        fullCode: String,
        start: Int,
        end: Int,
        lang: CodeLanguage,
        styles: PaletteStyles,
        budget: Int
    ): Int {
        if (budget <= 0 || end <= start) return 0
        if (lang == CodeLanguage.PLAIN_TEXT || lang == CodeLanguage.MARKDOWN) {
            builder.addStyle(styles.string, start, end)
            return 1
        }
        val slice = fullCode.substring(start, end)
        return when (lang) {
            CodeLanguage.JSON -> {
                val sub = AnnotatedString.Builder(slice)
                highlightJson(sub, slice, styles, budget)
                copySpansWithOffset(sub.toAnnotatedString(), builder, start)
            }
            CodeLanguage.YAML -> {
                val sub = AnnotatedString.Builder(slice)
                highlightYaml(sub, slice, styles, budget)
                copySpansWithOffset(sub.toAnnotatedString(), builder, start)
            }
            CodeLanguage.TOML, CodeLanguage.INI -> {
                val sub = AnnotatedString.Builder(slice)
                highlightIniToml(sub, slice, styles, budget)
                copySpansWithOffset(sub.toAnnotatedString(), builder, start)
            }
            CodeLanguage.DIFF -> {
                val sub = AnnotatedString.Builder(slice)
                highlightDiff(sub, slice, styles, budget)
                copySpansWithOffset(sub.toAnnotatedString(), builder, start)
            }
            else -> {
                val sub = AnnotatedString.Builder(slice)
                highlightCodeSinglePass(sub, slice, lang, styles, budget)
                copySpansWithOffset(sub.toAnnotatedString(), builder, start)
            }
        }
    }

    private fun copySpansWithOffset(
        source: AnnotatedString,
        target: AnnotatedString.Builder,
        offset: Int
    ): Int {
        var added = 0
        for (span in source.spanStyles) {
            target.addStyle(span.item, span.start + offset, span.end + offset)
            added++
        }
        return added
    }

    private fun highlightTex(
        builder: AnnotatedString.Builder,
        code: String,
        styles: PaletteStyles,
        maxSpans: Int
    ) {
        val len = code.length
        var i = 0
        var spans = 0
        while (i < len && spans < maxSpans) {
            val ch = code[i]
            when {
                ch == '%' -> {
                    val end = code.indexOf('\n', i + 1).let { if (it < 0) len else it }
                    builder.addStyle(styles.comment, i, end)
                    spans++
                    i = end
                }
                ch == '\\' && i + 1 < len -> {
                    var end = i + 1
                    if (isAsciiLetter(code[end])) {
                        while (end < len && isAsciiLetter(code[end])) end++
                    } else {
                        end++
                    }
                    builder.addStyle(styles.keyword, i, end)
                    spans++
                    i = end
                }
                ch == '$' -> {
                    val isDouble = i + 1 < len && code[i + 1] == '$'
                    val close = if (isDouble) code.indexOf("$$", i + 2) else code.indexOf('$', i + 1)
                    val end = if (close > i) close + (if (isDouble) 2 else 1) else i + 1
                    builder.addStyle(styles.string, i, end)
                    spans++
                    i = end
                }
                ch == '{' || ch == '}' || ch == '[' || ch == ']' -> {
                    builder.addStyle(styles.accent, i, i + 1)
                    spans++
                    i++
                }
                else -> i++
            }
        }
    }

    private fun highlightCsv(
        builder: AnnotatedString.Builder,
        code: String,
        styles: PaletteStyles,
        maxSpans: Int
    ) {
        val colStyles = arrayOf(styles.accent, styles.string, styles.attribute, styles.function, styles.type, styles.number)
        val len = code.length
        var i = 0
        var lineIdx = 0
        var spans = 0
        while (i < len && spans < maxSpans) {
            val lineEnd = code.indexOf('\n', i).let { if (it < 0) len else it }
            if (lineIdx == 0 && lineEnd > i) {
                builder.addStyle(styles.heading, i, lineEnd)
                spans++
            } else {
                var col = 0
                var cellStart = i
                var j = i
                var inQuote = false
                while (j <= lineEnd && spans < maxSpans) {
                    val ch = if (j < lineEnd) code[j] else '\n'
                    if (ch == '"') {
                        inQuote = !inQuote
                    } else if (!inQuote && (ch == ',' || ch == '\t' || j == lineEnd)) {
                        if (j > cellStart) {
                            builder.addStyle(colStyles[col % colStyles.size], cellStart, j)
                            spans++
                        }
                        col++
                        cellStart = j + 1
                    }
                    j++
                }
            }
            lineIdx++
            i = lineEnd + 1
        }
    }

    private fun highlightJson(
        builder: AnnotatedString.Builder,
        code: String,
        styles: PaletteStyles,
        maxSpans: Int
    ) {
        val len = code.length
        var i = 0
        var spans = 0
        while (i < len && spans < maxSpans) {
            val ch = code[i]
            when {
                ch == '"' -> {
                    val end = scanQuotedString(code, i, '"', multiline = false)
                    var k = end
                    while (k < len && (code[k] == ' ' || code[k] == '\t')) k++
                    val style = if (k < len && code[k] == ':') styles.attribute else styles.string
                    builder.addStyle(style, i, end)
                    spans++
                    i = end
                }
                ch == '/' && i + 1 < len && code[i + 1] == '/' -> {
                    val end = code.indexOf('\n', i + 2).let { if (it < 0) len else it }
                    builder.addStyle(styles.comment, i, end)
                    spans++
                    i = end
                }
                ch in '0'..'9' || (ch == '-' && i + 1 < len && code[i + 1] in '0'..'9') -> {
                    val end = scanNumber(code, i)
                    builder.addStyle(styles.number, i, end)
                    spans++
                    i = end
                }
                ch in 'a'..'z' -> {
                    val end = scanWord(code, i)
                    if (code.substring(i, end) in JSON_KEYWORDS) {
                        builder.addStyle(styles.keyword, i, end)
                        spans++
                    }
                    i = end
                }
                else -> i++
            }
        }
    }

    private fun highlightYaml(
        builder: AnnotatedString.Builder,
        code: String,
        styles: PaletteStyles,
        maxSpans: Int
    ) {
        val len = code.length
        var i = 0
        var spans = 0
        while (i < len && spans < maxSpans) {
            val lineEnd = code.indexOf('\n', i).let { if (it < 0) len else it }
            var j = i
            while (j < lineEnd && (code[j] == ' ' || code[j] == '\t' || code[j] == '-')) j++
            if (j < lineEnd && code[j] == '#') {
                builder.addStyle(styles.comment, j, lineEnd)
                spans++
            } else {
                val colon = code.indexOf(':', j)
                if (colon in (j + 1) until lineEnd && (colon + 1 == lineEnd || code[colon + 1] == ' ' || code[colon + 1] == '\t')) {
                    builder.addStyle(styles.attribute, j, colon)
                    spans++
                    j = colon + 1
                }
                while (j < lineEnd && spans < maxSpans) {
                    val ch = code[j]
                    when {
                        ch == '#' -> {
                            builder.addStyle(styles.comment, j, lineEnd)
                            spans++
                            j = lineEnd
                        }
                        ch == '"' || ch == '\'' -> {
                            val end = scanQuotedString(code, j, ch, multiline = false).coerceAtMost(lineEnd)
                            builder.addStyle(styles.string, j, end)
                            spans++
                            j = end
                        }
                        ch in '0'..'9' -> {
                            val end = scanNumber(code, j).coerceAtMost(lineEnd)
                            builder.addStyle(styles.number, j, end)
                            spans++
                            j = end
                        }
                        isIdentStart(ch) -> {
                            val end = scanWord(code, j).coerceAtMost(lineEnd)
                            if (code.substring(j, end) in YAML_KEYWORDS) {
                                builder.addStyle(styles.keyword, j, end)
                                spans++
                            }
                            j = end
                        }
                        else -> j++
                    }
                }
            }
            i = lineEnd + 1
        }
    }

    private fun highlightIniToml(
        builder: AnnotatedString.Builder,
        code: String,
        styles: PaletteStyles,
        maxSpans: Int
    ) {
        val len = code.length
        var i = 0
        var spans = 0
        while (i < len && spans < maxSpans) {
            val lineEnd = code.indexOf('\n', i).let { if (it < 0) len else it }
            var j = i
            while (j < lineEnd && (code[j] == ' ' || code[j] == '\t')) j++
            if (j < lineEnd) {
                when (code[j]) {
                    '#', ';' -> { builder.addStyle(styles.comment, j, lineEnd); spans++ }
                    '[' -> { builder.addStyle(styles.tag, j, lineEnd); spans++ }
                    else -> {
                        val eq = code.indexOf('=', j)
                        if (eq in (j + 1) until lineEnd) {
                            builder.addStyle(styles.attribute, j, eq)
                            spans++
                            j = eq + 1
                        }
                        while (j < lineEnd && spans < maxSpans) {
                            val ch = code[j]
                            when {
                                ch == '#' -> { builder.addStyle(styles.comment, j, lineEnd); spans++; j = lineEnd }
                                ch == '"' || ch == '\'' -> {
                                    val end = scanQuotedString(code, j, ch, multiline = false).coerceAtMost(lineEnd)
                                    builder.addStyle(styles.string, j, end); spans++; j = end
                                }
                                ch in '0'..'9' -> {
                                    val end = scanNumber(code, j).coerceAtMost(lineEnd)
                                    builder.addStyle(styles.number, j, end); spans++; j = end
                                }
                                else -> j++
                            }
                        }
                    }
                }
            }
            i = lineEnd + 1
        }
    }

    private fun highlightCodeSinglePass(
        builder: AnnotatedString.Builder,
        code: String,
        language: CodeLanguage,
        styles: PaletteStyles,
        maxSpans: Int
    ) {
        val spec = LanguageCatalog.specFor(language)
        val tables = tablesFor(language, spec)
        val allowPascalTypes = (!spec.supportsHtmlTags || language in TEMPLATE_CODE_LANGS) &&
            language !in SKIP_PASCAL_TYPE_LANGS
        val allowFunctionCalls = !spec.supportsHtmlTags || language in TEMPLATE_CODE_LANGS
        val len = code.length
        var i = 0
        var spans = 0
        var atLineStart = true
        var insideHtmlTag = false

        while (i < len && spans < maxSpans) {
            val ch = code[i]
            if (ch == '\n') {
                atLineStart = true
                i++
                continue
            }
            if (ch == ' ' || ch == '\t' || ch == '\r') {
                i++
                continue
            }

            // Comments first (highest priority, skips everything inside)
            if (spec.supportsHtmlTags && ch == '<' && i + 3 < len &&
                code[i + 1] == '!' && code[i + 2] == '-' && code[i + 3] == '-'
            ) {
                val end = code.indexOf("-->", i + 4).let { if (it < 0) len else it + 3 }
                builder.addStyle(styles.comment, i, end)
                spans++
                i = end
                atLineStart = false
                continue
            }
            if (spec.supportsSlashComments && ch == '/' && i + 1 < len && code[i + 1] == '/') {
                val end = code.indexOf('\n', i + 2).let { if (it < 0) len else it }
                builder.addStyle(styles.comment, i, end)
                spans++
                i = end
                atLineStart = false
                continue
            }
            if (spec.supportsBlockComments && ch == '/' && i + 1 < len && code[i + 1] == '*') {
                val end = code.indexOf("*/", i + 2).let { if (it < 0) len else it + 2 }
                builder.addStyle(styles.comment, i, end)
                spans++
                i = end
                atLineStart = false
                continue
            }
            if (spec.supportsDashComments && ch == '-' && i + 1 < len && code[i + 1] == '-') {
                val end = code.indexOf('\n', i + 2).let { if (it < 0) len else it }
                builder.addStyle(styles.comment, i, end)
                spans++
                i = end
                atLineStart = false
                continue
            }
            if (spec.supportsSemicolonComments && ch == ';') {
                val end = code.indexOf('\n', i + 1).let { if (it < 0) len else it }
                builder.addStyle(styles.comment, i, end)
                spans++
                i = end
                atLineStart = false
                continue
            }
            if (language == CodeLanguage.BATCH && atLineStart &&
                ((ch == ':' && i + 1 < len && code[i + 1] == ':') ||
                    (code.regionMatches(i, "REM", 0, 3, ignoreCase = true) && (i + 3 >= len || code[i + 3] == ' ' || code[i + 3] == '\t')))
            ) {
                val end = code.indexOf('\n', i + 2).let { if (it < 0) len else it }
                builder.addStyle(styles.comment, i, end)
                spans++
                i = end
                atLineStart = false
                continue
            }
            if (ch == '#') {
                if (spec.supportsPreprocessor && atLineStart) {
                    val end = code.indexOf('\n', i + 1).let { if (it < 0) len else it }
                    builder.addStyle(styles.keyword, i, end)
                    spans++
                    i = end
                    atLineStart = false
                    continue
                }
                if (spec.supportsHashComments) {
                    val end = code.indexOf('\n', i + 1).let { if (it < 0) len else it }
                    builder.addStyle(styles.comment, i, end)
                    spans++
                    i = end
                    atLineStart = false
                    continue
                }
                if (spec.supportsCssRules) {
                    val end = scanHexOrIdent(code, i + 1)
                    if (end > i + 1) {
                        builder.addStyle(styles.type, i, end)
                        spans++
                        i = end
                        atLineStart = false
                        continue
                    }
                }
            }

            atLineStart = false

            // Batch %VAR% expansion
            if (language == CodeLanguage.BATCH && ch == '%' && i + 1 < len) {
                val close = code.indexOf('%', i + 1)
                val nl = code.indexOf('\n', i + 1).let { if (it < 0) len else it }
                if (close in (i + 1) until nl) {
                    builder.addStyle(styles.attribute, i, close + 1)
                    spans++
                    i = close + 1
                    continue
                }
            }

            // Triple-quoted strings ("""...""" / '''...''')
            if (spec.supportsTripleQuotes && (ch == '"' || ch == '\'') &&
                i + 2 < len && code[i + 1] == ch && code[i + 2] == ch
            ) {
                val delim = if (ch == '"') "\"\"\"" else "'''"
                val close = code.indexOf(delim, i + 3)
                val end = if (close >= 0) close + 3 else len
                builder.addStyle(styles.string, i, end)
                spans++
                if (spec.supportsStringInterpolation && ch == '"') {
                    spans += highlightStringInterpolations(builder, code, i + 3, (end - 3).coerceAtLeast(i + 3), styles, maxSpans - spans)
                }
                i = end
                continue
            }

            // Strings
            if (ch == '"' || ch == '\'' || ch == '`') {
                val end = scanQuotedString(code, i, ch, multiline = (ch == '`'))
                builder.addStyle(styles.string, i, end)
                spans++
                val shouldInterpolate = (ch == '`') || (ch == '"' && spec.supportsStringInterpolation)
                if (shouldInterpolate && end > i + 2) {
                    spans += highlightStringInterpolations(builder, code, i + 1, end - 1, styles, maxSpans - spans)
                }
                i = end
                continue
            }

            // HTML / XML / JSX tags
            if (spec.supportsHtmlTags && ch == '<') {
                if (i + 1 < len && (code[i + 1] == '!' || code[i + 1] == '?')) {
                    val close = code.indexOf('>', i + 2).let { if (it < 0) len else it + 1 }
                    builder.addStyle(styles.keyword, i, close)
                    spans++
                    i = close
                    continue
                }
                val nextIdx = if (i + 1 < len && code[i + 1] == '/') i + 2 else i + 1
                if (nextIdx < len && isAsciiLetter(code[nextIdx])) {
                    var end = nextIdx + 1
                    while (end < len && isTagNameChar(code[end])) end++
                    builder.addStyle(styles.tag, i, end)
                    spans++
                    insideHtmlTag = true
                    i = end
                    continue
                }
            }
            if (insideHtmlTag && ch == '/' && i + 1 < len && code[i + 1] == '>') {
                builder.addStyle(styles.tag, i, i + 2)
                spans++
                insideHtmlTag = false
                i += 2
                continue
            }
            if (insideHtmlTag && ch == '>') {
                builder.addStyle(styles.tag, i, i + 1)
                spans++
                insideHtmlTag = false
                i++
                continue
            }

            // Annotations / CSS at-rules
            if (ch == '@' && (spec.supportsAnnotations || spec.supportsCssRules)) {
                var end = i + 1
                while (end < len && (isIdentPart(code[end]) || code[end] == '-' || code[end] == '.')) end++
                if (end > i + 1) {
                    builder.addStyle(if (spec.supportsCssRules) styles.tag else styles.attribute, i, end)
                    spans++
                    i = end
                    continue
                }
            }

            // Dollar variables ($HOME, ${var}, $price)
            if (ch == '$' && spec.supportsDollarVars) {
                var end = i + 1
                if (end < len && code[end] == '{') {
                    val close = code.indexOf('}', end + 1)
                    end = if (close > end) close + 1 else end + 1
                } else {
                    while (end < len && isIdentPart(code[end])) end++
                }
                if (end > i + 1) {
                    builder.addStyle(styles.attribute, i, end)
                    spans++
                    i = end
                    continue
                }
            }

            // Numbers
            if (ch in '0'..'9') {
                val end = scanNumber(code, i)
                builder.addStyle(styles.number, i, end)
                spans++
                i = end
                continue
            }

            // Identifiers, keywords, types, function calls, HTML attributes, CSS properties
            if (isIdentStart(ch)) {
                val end = scanWord(code, i)
                val word = code.substring(i, end)
                val lookup = if (tables.caseInsensitive) word.lowercase(Locale.US) else word

                if (insideHtmlTag) {
                    var k = end
                    while (k < len && (code[k] == ' ' || code[k] == '\t')) k++
                    if (k < len && code[k] == '=') {
                        builder.addStyle(styles.attribute, i, end)
                        spans++
                        i = end
                        continue
                    }
                }

                if (spec.supportsCssRules) {
                    var k = end
                    while (k < len && code[k] == '-') {
                        k = scanWord(code, k + 1)
                    }
                    val fullEnd = k
                    var after = fullEnd
                    while (after < len && (code[after] == ' ' || code[after] == '\t')) after++
                    if (after < len && code[after] == ':') {
                        builder.addStyle(styles.attribute, i, fullEnd)
                        spans++
                        i = fullEnd
                        continue
                    }
                }

                val style = when {
                    spec.supportsRustMacros && end < len && code[end] == '!' -> styles.function
                    lookup in tables.keywords -> styles.keyword
                    lookup in tables.types -> styles.type
                    allowFunctionCalls && isFollowedByParen(code, end) -> styles.function
                    allowPascalTypes && ch in 'A'..'Z' -> styles.type
                    else -> null
                }
                if (style != null) {
                    val spanEnd = if (spec.supportsRustMacros && end < len && code[end] == '!') end + 1 else end
                    builder.addStyle(style, i, spanEnd)
                    spans++
                    i = spanEnd
                } else {
                    i = end
                }
                continue
            }

            i++
        }
    }

    private fun highlightStringInterpolations(
        builder: AnnotatedString.Builder,
        code: String,
        start: Int,
        end: Int,
        styles: PaletteStyles,
        budget: Int
    ): Int {
        if (budget <= 0 || end <= start) return 0
        var i = start
        var added = 0
        while (i < end && added < budget) {
            val c = code[i]
            if (c == '\\') {
                i += 2
                continue
            }
            if (c == '$' && i + 1 < end) {
                val next = code[i + 1]
                if (next == '{') {
                    var depth = 1
                    var k = i + 2
                    while (k < end && depth > 0) {
                        when (code[k]) {
                            '{' -> depth++
                            '}' -> depth--
                        }
                        k++
                    }
                    builder.addStyle(styles.attribute, i, k)
                    added++
                    i = k
                    continue
                } else if (isIdentStart(next)) {
                    var k = i + 2
                    while (k < end && isIdentPart(code[k])) k++
                    builder.addStyle(styles.attribute, i, k)
                    added++
                    i = k
                    continue
                }
            }
            i++
        }
        return added
    }

    private fun scanQuotedString(code: String, start: Int, quote: Char, multiline: Boolean): Int {
        val len = code.length
        var i = start + 1
        while (i < len) {
            val c = code[i]
            if (c == '\\') {
                i += 2
                continue
            }
            if (c == quote) return i + 1
            if (!multiline && c == '\n') return i
            i++
        }
        return len
    }

    private fun scanNumber(code: String, start: Int): Int {
        val len = code.length
        var i = start
        if (code[i] == '-') i++
        if (i + 1 < len && code[i] == '0' && (code[i + 1] == 'x' || code[i + 1] == 'X' || code[i + 1] == 'b' || code[i + 1] == 'B')) {
            i += 2
            while (i < len && (code[i] in '0'..'9' || code[i] in 'a'..'f' || code[i] in 'A'..'F' || code[i] == '_')) i++
            return i
        }
        while (i < len && (code[i] in '0'..'9' || code[i] == '_' || code[i] == '.')) i++
        if (i < len && (code[i] == 'e' || code[i] == 'E')) {
            i++
            if (i < len && (code[i] == '+' || code[i] == '-')) i++
            while (i < len && code[i] in '0'..'9') i++
        }
        while (i < len && (code[i] in 'a'..'z' || code[i] in 'A'..'Z' || code[i] == '%')) i++
        return i
    }

    private fun scanWord(code: String, start: Int): Int {
        val len = code.length
        var i = start
        while (i < len && isIdentPart(code[i])) i++
        return i
    }

    private fun scanHexOrIdent(code: String, start: Int): Int {
        val len = code.length
        var i = start
        while (i < len && (isIdentPart(code[i]) || code[i] == '-')) i++
        return i
    }

    private fun isFollowedByParen(code: String, start: Int): Boolean {
        val len = code.length
        var i = start
        while (i < len && (code[i] == ' ' || code[i] == '\t')) i++
        return i < len && code[i] == '('
    }

    private fun isAsciiLetter(c: Char): Boolean = (c in 'a'..'z') || (c in 'A'..'Z')
    private fun isIdentStart(c: Char): Boolean = isAsciiLetter(c) || c == '_'
    private fun isIdentPart(c: Char): Boolean = isAsciiLetter(c) || (c in '0'..'9') || c == '_'
    private fun isTagNameChar(c: Char): Boolean = isIdentPart(c) || c == '-' || c == ':' || c == '.'
}
