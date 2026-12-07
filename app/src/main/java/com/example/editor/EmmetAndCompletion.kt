package com.example.editor

import com.example.data.model.CodeLanguage
import com.example.data.model.CodeSnippet
import com.example.data.model.CompletionItem
import com.example.data.model.DiagnosticIssue
import org.json.JSONArray
import org.json.JSONObject

object EmmetAndCompletion {

    val builtInSnippets: List<CodeSnippet>
        get() = LanguageCatalog.builtInSnippets

    private val VOID_HTML_TAGS = setOf(
        "img", "input", "br", "hr", "meta", "link", "source", "area", "base", "col", "embed", "track", "wbr"
    )
    private val IDENTIFIER_REGEX = Regex("""\b[a-zA-Z_][a-zA-Z0-9_-]{2,40}\b""")

    private val BRACE_LANGUAGES = setOf(
        CodeLanguage.CSS,
        CodeLanguage.SCSS,
        CodeLanguage.JAVASCRIPT,
        CodeLanguage.TYPESCRIPT,
        CodeLanguage.JSX,
        CodeLanguage.TSX,
        CodeLanguage.JAVA,
        CodeLanguage.KOTLIN,
        CodeLanguage.C,
        CodeLanguage.CPP,
        CodeLanguage.CSHARP,
        CodeLanguage.GO,
        CodeLanguage.RUST,
        CodeLanguage.SWIFT,
        CodeLanguage.DART,
        CodeLanguage.PHP,
        CodeLanguage.SCALA,
        CodeLanguage.GRAPHQL,
        CodeLanguage.POWERSHELL,
        CodeLanguage.R
    )

    private val MARKUP_LANGUAGES = setOf(
        CodeLanguage.HTML,
        CodeLanguage.XML,
        CodeLanguage.SVG,
        CodeLanguage.VUE,
        CodeLanguage.SVELTE
    )

    fun expandEmmet(abbreviation: String, language: CodeLanguage): String? {
        val abbr = abbreviation.trim()
        if (abbr.isEmpty()) return null

        if (language == CodeLanguage.CSS || language == CodeLanguage.SCSS) {
            return when (abbr) {
                "df", "flex" -> "display: flex;"
                "dg", "grid" -> "display: grid;"
                "dn" -> "display: none;"
                "db" -> "display: block;"
                "aic" -> "align-items: center;"
                "jcc" -> "justify-content: center;"
                "jcsb" -> "justify-content: space-between;"
                "fdc" -> "flex-direction: column;"
                "w100" -> "width: 100%;"
                "h100" -> "height: 100%;"
                "m0" -> "margin: 0;"
                "p0" -> "padding: 0;"
                "tac" -> "text-align: center;"
                "posr" -> "position: relative;"
                "posa" -> "position: absolute;"
                "br" -> "border-radius: 12px;"
                else -> null
            }
        }

        if (language !in setOf(CodeLanguage.HTML, CodeLanguage.JSX, CodeLanguage.TSX, CodeLanguage.XML, CodeLanguage.VUE, CodeLanguage.SVELTE)) {
            return null
        }

        when (abbr) {
            "!", "html:5" -> return builtInSnippets.first { it.prefix == "!" }.body
            "link:css" -> return """<link rel="stylesheet" href="style.css" />"""
            "script:src" -> return """<script src="main.js"></script>"""
            "a" -> return """<a href=""></a>"""
            "img" -> return """<img src="" alt="" />"""
            "btn" -> return """<button type="button"></button>"""
            "input:text" -> return """<input type="text" placeholder="" />"""
            "input:email" -> return """<input type="email" placeholder="" />"""
            "input:btn" -> return """<input type="button" value="" />"""
        }

        if (!abbr.matches(Regex("""^[a-zA-Z0-9.#>+*_-]+$"""))) return null
        if (abbr.length < 2 && abbr !in setOf("p", "a", "h1")) return null

        return runCatching { expandEmmetExpression(abbr, 0) }.getOrNull()
    }

    private fun expandEmmetExpression(expr: String, indentLevel: Int): String {
        val indent = "  ".repeat(indentLevel)
        val childIdx = expr.indexOf('>')
        if (childIdx > 0) {
            val parentSpec = expr.substring(0, childIdx)
            val childExpr = expr.substring(childIdx + 1)
            val (tag, attrs, count) = parseSingleNode(parentSpec)
            val inner = expandEmmetExpression(childExpr, indentLevel + 1)
            return (1..count).joinToString("\n") {
                "$indent<$tag$attrs>\n$inner\n$indent</$tag>"
            }
        }

        if ('+' in expr) {
            return expr.split('+').filter { it.isNotBlank() }
                .joinToString("\n") { expandEmmetExpression(it, indentLevel) }
        }

        val (tag, attrs, count) = parseSingleNode(expr)
        return (1..count).joinToString("\n") {
            if (tag in VOID_HTML_TAGS) {
                "$indent<$tag$attrs />"
            } else {
                "$indent<$tag$attrs></$tag>"
            }
        }
    }

    private fun parseSingleNode(spec: String): Triple<String, String, Int> {
        val multParts = spec.split('*')
        val base = multParts[0]
        val count = multParts.getOrNull(1)?.toIntOrNull()?.coerceIn(1, 20) ?: 1

        val idRegex = Regex("""#([a-zA-Z0-9_-]+)""")
        val classRegex = Regex("""\.([a-zA-Z0-9_-]+)""")
        val tag = base.substringBefore('#').substringBefore('.').ifEmpty { "div" }
        val id = idRegex.find(base)?.groupValues?.get(1)
        val classes = classRegex.findAll(base).map { it.groupValues[1] }.toList()

        val attrs = buildString {
            if (!id.isNullOrEmpty()) append(""" id="$id"""")
            if (classes.isNotEmpty()) append(""" class="${classes.joinToString(" ")}"""")
        }
        return Triple(tag, attrs, count)
    }

    fun extractTokenRange(text: String, cursorPos: Int): Pair<Int, String> {
        val safeCursor = cursorPos.coerceIn(0, text.length)
        val beforeCursor = text.substring(0, safeCursor)
        val token = beforeCursor.takeLastWhile {
            it.isLetterOrDigit() || it in setOf('-', '_', '.', '#', ':', '!', '>', '+', '*', '@', '$', '<', '?')
        }
        return (safeCursor - token.length).coerceAtLeast(0) to token
    }

    fun getCompletions(
        text: String,
        cursorPos: Int,
        language: CodeLanguage,
        customSnippets: List<CodeSnippet>
    ): List<CompletionItem> {
        val safeCursor = cursorPos.coerceIn(0, text.length)
        val (_, rawToken) = extractTokenRange(text, safeCursor)
        if (rawToken.isEmpty()) return emptyList()

        val isHtmlTagPrefix = rawToken.startsWith("<") && language in setOf(
            CodeLanguage.HTML, CodeLanguage.JSX, CodeLanguage.TSX, CodeLanguage.XML, CodeLanguage.SVG, CodeLanguage.VUE, CodeLanguage.SVELTE
        )
        val token = if (isHtmlTagPrefix) rawToken.removePrefix("<") else rawToken
        if (token.isEmpty()) {
            // User just typed '<' in markup -> offer common HTML tags immediately
            return listOf("div", "span", "p", "a", "button", "input", "section", "header", "main", "script", "style", "ul", "li", "img")
                .map { tag ->
                    if (tag in VOID_HTML_TAGS) {
                        CompletionItem(label = "<$tag />", insertText = "<$tag />", detail = "HTML tag", kind = "TAG", cursorOffsetFromEnd = 3)
                    } else {
                        CompletionItem(label = "<$tag>", insertText = "<$tag></$tag>", detail = "HTML tag", kind = "TAG", cursorOffsetFromEnd = tag.length + 3)
                    }
                }
        }

        // For member access like `items.forE`, also match suffix after last '.'
        val memberSuffix = if ('.' in token && !token.startsWith('.')) token.substringAfterLast('.') else ""
        val results = mutableListOf<CompletionItem>()

        // 1. Live Emmet expansion suggestion
        if (!isHtmlTagPrefix) {
            val emmetExpanded = expandEmmet(token, language)
            if (emmetExpanded != null) {
                results.add(
                    CompletionItem(
                        label = "⚡ $token",
                        insertText = emmetExpanded,
                        detail = "Emmet Expand",
                        kind = "EMMET"
                    )
                )
            }
        }

        // 2. Custom & built-in snippets for this language
        (customSnippets + builtInSnippets)
            .filter {
                (it.language == language || (language == CodeLanguage.TSX && it.language == CodeLanguage.JSX)) &&
                    it.prefix.startsWith(token, ignoreCase = true)
            }
            .forEach { snippet ->
                results.add(
                    CompletionItem(
                        label = snippet.prefix,
                        insertText = snippet.body,
                        detail = snippet.title,
                        kind = "SNIP"
                    )
                )
            }

        // 3. Language block templates (auto-complete full indented blocks from suggestions)
        blockCompletionsFor(language, token).forEach { results.add(it) }

        // 4. Curated language APIs & idioms (prefix match first, then contains match for >=2 chars)
        val pool = LanguageCatalog.completionsFor(language)
        val poolPrefixMatches = pool.filter { item ->
            val cmp = item.label.removePrefix("<")
            cmp.startsWith(token, ignoreCase = true) ||
                item.label.startsWith(rawToken, ignoreCase = true) ||
                (memberSuffix.isNotEmpty() && cmp.startsWith(memberSuffix, ignoreCase = true))
        }
        poolPrefixMatches.take(10).forEach { results.add(it) }

        if (results.size < 8 && token.length >= 2) {
            pool.filter { item ->
                item !in poolPrefixMatches && item.label.contains(token, ignoreCase = true)
            }.take(6).forEach { results.add(it) }
        }

        // 5. Language keywords & built-in types from LanguageCatalog spec
        val spec = LanguageCatalog.specFor(language)
        spec.keywords
            .filter { it.startsWith(token, ignoreCase = true) && !it.equals(token, ignoreCase = true) }
            .sorted()
            .take(6)
            .forEach { kw ->
                results.add(CompletionItem(label = kw, insertText = kw, detail = "${language.shortBadge} keyword", kind = "KW"))
            }
        spec.builtInTypes
            .filter { it.startsWith(token, ignoreCase = true) && !it.equals(token, ignoreCase = true) }
            .sorted()
            .take(6)
            .forEach { tp ->
                results.add(CompletionItem(label = tp, insertText = tp, detail = "${language.shortBadge} built-in", kind = "TYPE"))
            }

        // 6. Live document symbol harvesting (variables, functions, classes already in current file)
        val symPrefix = memberSuffix.ifEmpty { token }
        if (symPrefix.length >= 1 && text.length <= 40_000) {
            val docSymbols = harvestDocumentIdentifiers(text, symPrefix)
            docSymbols.take(6).forEach { sym ->
                val insert = if (memberSuffix.isNotEmpty()) token.substringBeforeLast('.') + "." + sym else sym
                results.add(
                    CompletionItem(
                        label = sym,
                        insertText = insert,
                        detail = "In-file symbol",
                        kind = "SYM"
                    )
                )
            }
        }

        return results.distinctBy { "${it.kind}_${it.label}" }.take(16)
    }

    private fun blockCompletionsFor(language: CodeLanguage, token: String): List<CompletionItem> {
        val candidates = when (language) {
            CodeLanguage.JAVASCRIPT, CodeLanguage.TYPESCRIPT, CodeLanguage.JSX, CodeLanguage.TSX -> listOf(
                CompletionItem("if (...) { }", "if () {\n  \n}", "If block", "BLK", cursorOffsetFromEnd = 6),
                CompletionItem("for (...) { }", "for (let i = 0; i < len; i++) {\n  \n}", "For loop block", "BLK", cursorOffsetFromEnd = 2),
                CompletionItem("function name() { }", "function name() {\n  \n}", "Function block", "BLK", cursorOffsetFromEnd = 2),
                CompletionItem("try { } catch { }", "try {\n  \n} catch (err) {\n  console.error(err);\n}", "Try/Catch block", "BLK", cursorOffsetFromEnd = 38),
                CompletionItem("while (...) { }", "while () {\n  \n}", "While loop block", "BLK", cursorOffsetFromEnd = 6),
                CompletionItem("class Name { }", "class Name {\n  constructor() {\n    \n  }\n}", "Class block", "BLK", cursorOffsetFromEnd = 6),
                CompletionItem("switch (...) { }", "switch () {\n  case :\n    break;\n  default:\n    break;\n}", "Switch block", "BLK", cursorOffsetFromEnd = 47)
            )
            CodeLanguage.PYTHON -> listOf(
                CompletionItem("def func():", "def func():\n  pass", "Function block", "BLK", cursorOffsetFromEnd = 4),
                CompletionItem("if cond:", "if :\n  ", "If block", "BLK", cursorOffsetFromEnd = 4),
                CompletionItem("for item in ...:", "for item in items:\n  ", "For loop block", "BLK", cursorOffsetFromEnd = 0),
                CompletionItem("class Name:", "class Name:\n  def __init__(self):\n    pass", "Class block", "BLK", cursorOffsetFromEnd = 4),
                CompletionItem("try / except", "try:\n  \nexcept Exception as e:\n  print(e)", "Try/Except block", "BLK", cursorOffsetFromEnd = 33)
            )
            CodeLanguage.KOTLIN -> listOf(
                CompletionItem("fun name() { }", "fun name() {\n  \n}", "Function block", "BLK", cursorOffsetFromEnd = 2),
                CompletionItem("if (...) { }", "if () {\n  \n}", "If block", "BLK", cursorOffsetFromEnd = 6),
                CompletionItem("when (...) { }", "when () {\n  else -> \n}", "When block", "BLK", cursorOffsetFromEnd = 13),
                CompletionItem("for (item in ...) { }", "for (item in items) {\n  \n}", "For loop block", "BLK", cursorOffsetFromEnd = 2),
                CompletionItem("class Name { }", "class Name {\n  \n}", "Class block", "BLK", cursorOffsetFromEnd = 2),
                CompletionItem("try { } catch { }", "try {\n  \n} catch (e: Exception) {\n  \n}", "Try/Catch block", "BLK", cursorOffsetFromEnd = 30)
            )
            CodeLanguage.JAVA, CodeLanguage.CSHARP, CodeLanguage.CPP, CodeLanguage.C, CodeLanguage.DART -> listOf(
                CompletionItem("if (...) { }", "if () {\n  \n}", "If block", "BLK", cursorOffsetFromEnd = 6),
                CompletionItem("for (...) { }", "for (int i = 0; i < n; i++) {\n  \n}", "For loop block", "BLK", cursorOffsetFromEnd = 2),
                CompletionItem("while (...) { }", "while () {\n  \n}", "While block", "BLK", cursorOffsetFromEnd = 6),
                CompletionItem("class Name { }", "class Name {\n  \n}", "Class block", "BLK", cursorOffsetFromEnd = 2)
            )
            CodeLanguage.GO -> listOf(
                CompletionItem("func name() { }", "func name() {\n  \n}", "Function block", "BLK", cursorOffsetFromEnd = 2),
                CompletionItem("if err != nil { }", "if err != nil {\n  return err\n}", "Error check block", "BLK", cursorOffsetFromEnd = 2),
                CompletionItem("for ... { }", "for i := 0; i < n; i++ {\n  \n}", "For loop block", "BLK", cursorOffsetFromEnd = 2)
            )
            CodeLanguage.RUST -> listOf(
                CompletionItem("fn name() { }", "fn name() {\n  \n}", "Function block", "BLK", cursorOffsetFromEnd = 2),
                CompletionItem("match ... { }", "match val {\n  _ => {},\n}", "Match block", "BLK", cursorOffsetFromEnd = 5),
                CompletionItem("if ... { }", "if cond {\n  \n}", "If block", "BLK", cursorOffsetFromEnd = 2)
            )
            else -> emptyList()
        }
        return candidates.filter { it.label.startsWith(token, ignoreCase = true) }
    }

    private fun harvestDocumentIdentifiers(text: String, prefix: String): List<String> {
        val seen = LinkedHashSet<String>()
        IDENTIFIER_REGEX.findAll(text).forEach { match ->
            val word = match.value
            if (word.length > prefix.length && word.startsWith(prefix, ignoreCase = true)) {
                seen.add(word)
                if (seen.size >= 12) return seen.toList()
            }
        }
        return seen.toList()
    }

    fun formatCode(code: String, language: CodeLanguage, tabSize: Int): String {
        val indentUnit = " ".repeat(tabSize.coerceIn(2, 4))
        return when {
            language == CodeLanguage.JSON -> formatJson(code, tabSize)
            language in MARKUP_LANGUAGES -> formatHtmlLike(code, indentUnit)
            language in BRACE_LANGUAGES -> formatBraceLanguage(code, indentUnit)
            else -> code.lines().joinToString("\n") { it.trimEnd() }
        }
    }

    private fun formatJson(code: String, tabSize: Int): String {
        val trimmed = code.trim()
        return runCatching {
            when {
                trimmed.startsWith("{") -> JSONObject(trimmed).toString(tabSize)
                trimmed.startsWith("[") -> JSONArray(trimmed).toString(tabSize)
                else -> code
            }
        }.getOrDefault(code)
    }

    private fun formatBraceLanguage(code: String, indentUnit: String): String {
        val out = StringBuilder()
        var level = 0
        code.lines().forEachIndexed { idx, rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty()) {
                if (idx > 0) out.append('\n')
                return@forEachIndexed
            }
            if (line.startsWith("}") || line.startsWith("]") || line.startsWith(")")) {
                level = (level - 1).coerceAtLeast(0)
            }
            if (idx > 0) out.append('\n')
            out.append(indentUnit.repeat(level)).append(line)
            val opens = line.count { it == '{' }
            val closes = line.count { it == '}' }
            val net = opens - closes
            if (net > 0) {
                level += net
            } else if (net < 0 && !line.startsWith("}")) {
                level = (level + net).coerceAtLeast(0)
            }
        }
        return out.toString()
    }

    private fun formatHtmlLike(code: String, indentUnit: String): String {
        val out = StringBuilder()
        var level = 0
        code.lines().forEachIndexed { idx, rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty()) {
                if (idx > 0) out.append('\n')
                return@forEachIndexed
            }
            val isClosing = line.startsWith("</")
            if (isClosing) level = (level - 1).coerceAtLeast(0)
            if (idx > 0) out.append('\n')
            out.append(indentUnit.repeat(level)).append(line)

            val isOpeningTag = line.startsWith("<") &&
                !line.startsWith("</") &&
                !line.startsWith("<!") &&
                !line.endsWith("/>") &&
                !line.contains("</")
            val tagName = Regex("""^<([a-zA-Z0-9:-]+)""").find(line)?.groupValues?.get(1)?.lowercase()
            if (isOpeningTag && tagName != null && tagName !in VOID_HTML_TAGS) {
                level++
            }
        }
        return out.toString()
    }

    fun analyzeDiagnostics(code: String, language: CodeLanguage): List<DiagnosticIssue> {
        if (code.isBlank()) return emptyList()
        val issues = mutableListOf<DiagnosticIssue>()

        if (language == CodeLanguage.JSON) {
            val trimmed = code.trim()
            val error = runCatching {
                if (trimmed.startsWith("[")) JSONArray(trimmed) else JSONObject(trimmed)
                null
            }.getOrElse { it.message }
            if (error != null) {
                val charIdx = Regex("""character\s+(\d+)""").find(error)?.groupValues?.get(1)?.toIntOrNull()
                var errLine = 1
                var errCol = 1
                if (charIdx != null && charIdx in 0..code.length) {
                    val safeIdx = charIdx.coerceAtMost(code.length)
                    for (i in 0 until safeIdx) {
                        if (code[i] == '\n') {
                            errLine++
                            errCol = 1
                        } else {
                            errCol++
                        }
                    }
                }
                issues.add(DiagnosticIssue(errLine, "Invalid JSON: $error", isError = true, column = errCol, length = 3))
            }
            return issues
        }

        if (language in setOf(CodeLanguage.HTML, CodeLanguage.XML, CodeLanguage.SVG)) {
            val tagStack = ArrayDeque<Triple<String, Int, Int>>()
            val tagRegex = Regex("""<(/?)([a-zA-Z][a-zA-Z0-9:-]*)\b([^>]*)>""")
            val cleaned = code.replace(Regex("""<!--[\s\S]*?-->""")) { m ->
                m.value.map { if (it == '\n') '\n' else ' ' }.joinToString("")
            }
            for (match in tagRegex.findAll(cleaned)) {
                val isClose = match.groupValues[1] == "/"
                val tagName = match.groupValues[2].lowercase()
                val attrs = match.groupValues[3]
                val isSelfClosing = attrs.trimEnd().endsWith("/") || (language == CodeLanguage.HTML && tagName in VOID_HTML_TAGS)
                if (isSelfClosing) continue

                val offset = match.range.first
                var ln = 1
                var col = 1
                for (i in 0 until offset) {
                    if (cleaned[i] == '\n') { ln++; col = 1 } else col++
                }
                if (!isClose) {
                    tagStack.addLast(Triple(tagName, ln, col))
                } else {
                    if (tagStack.isEmpty()) {
                        issues.add(DiagnosticIssue(ln, "Unexpected closing tag </$tagName>", isError = true, column = col, length = tagName.length + 3))
                    } else if (tagStack.last().first != tagName) {
                        val expected = tagStack.last().first
                        val matchIdx = tagStack.indexOfLast { it.first == tagName }
                        if (matchIdx >= 0) {
                            while (tagStack.size > matchIdx + 1) {
                                val (unclosed, uLn, uCol) = tagStack.removeLast()
                                issues.add(DiagnosticIssue(uLn, "Unclosed tag <$unclosed>", isError = true, column = uCol, length = unclosed.length + 2))
                            }
                            tagStack.removeLast()
                        } else {
                            issues.add(DiagnosticIssue(ln, "Mismatched closing tag </$tagName>, expected </$expected>", isError = true, column = col, length = tagName.length + 3))
                        }
                    } else {
                        tagStack.removeLast()
                    }
                }
                if (issues.size >= 8) break
            }
            while (tagStack.isNotEmpty() && issues.size < 8) {
                val (unclosed, uLn, uCol) = tagStack.removeLast()
                issues.add(DiagnosticIssue(uLn, "Unclosed tag <$unclosed>", isError = true, column = uCol, length = unclosed.length + 2))
            }
            return issues
        }

        if (language in BRACE_LANGUAGES || language in setOf(CodeLanguage.PYTHON, CodeLanguage.RUBY, CodeLanguage.LUA, CodeLanguage.ELIXIR)) {
            val stack = ArrayDeque<Triple<Char, Int, Int>>()
            var inSingle = false
            var inDouble = false
            var inTemplate = false
            var inLineComment = false
            var inBlockComment = false
            var strStartLine = 1
            var strStartCol = 1
            var line = 1
            var col = 0
            var i = 0
            val len = code.length

            while (i < len) {
                val ch = code[i]
                val next = if (i + 1 < len) code[i + 1] else '\u0000'
                val prev = if (i > 0) code[i - 1] else ' '

                if (ch == '\n') {
                    if (inSingle || inDouble) {
                        issues.add(DiagnosticIssue(strStartLine, "Unterminated string literal", isError = true, column = strStartCol, length = 4))
                        inSingle = false
                        inDouble = false
                    }
                    inLineComment = false
                    line++
                    col = 0
                    i++
                    continue
                }
                col++

                if (inLineComment) {
                    i++
                    continue
                }
                if (inBlockComment) {
                    if (ch == '*' && next == '/') {
                        inBlockComment = false
                        i += 2
                        col++
                        continue
                    }
                    i++
                    continue
                }

                if (!inSingle && !inDouble && !inTemplate) {
                    if (ch == '/' && next == '/') {
                        inLineComment = true
                        i += 2
                        col++
                        continue
                    }
                    if (ch == '/' && next == '*') {
                        inBlockComment = true
                        i += 2
                        col++
                        continue
                    }
                    if (ch == '#' && language in setOf(CodeLanguage.PYTHON, CodeLanguage.RUBY, CodeLanguage.SHELL, CodeLanguage.YAML, CodeLanguage.TOML, CodeLanguage.ELIXIR)) {
                        inLineComment = true
                        i++
                        continue
                    }
                }

                if (!inDouble && !inTemplate && ch == '\'' && prev != '\\') {
                    inSingle = !inSingle
                    if (inSingle) { strStartLine = line; strStartCol = col }
                } else if (!inSingle && !inTemplate && ch == '"' && prev != '\\') {
                    inDouble = !inDouble
                    if (inDouble) { strStartLine = line; strStartCol = col }
                } else if (!inSingle && !inDouble && ch == '`' && prev != '\\' && language in setOf(CodeLanguage.JAVASCRIPT, CodeLanguage.TYPESCRIPT, CodeLanguage.JSX, CodeLanguage.TSX, CodeLanguage.GO)) {
                    inTemplate = !inTemplate
                    if (inTemplate) { strStartLine = line; strStartCol = col }
                } else if (!inSingle && !inDouble && !inTemplate) {
                    when (ch) {
                        '{', '(', '[' -> stack.addLast(Triple(ch, line, col))
                        '}', ')', ']' -> {
                            val expected = when (ch) {
                                '}' -> '{'
                                ')' -> '('
                                else -> '['
                            }
                            if (stack.isEmpty() || stack.last().first != expected) {
                                issues.add(DiagnosticIssue(line, "Unexpected closing '$ch'", isError = true, column = col, length = 1))
                            } else {
                                stack.removeLast()
                            }
                        }
                    }
                }
                if (issues.size >= 8) break
                i++
            }
            if (inTemplate && issues.size < 8) {
                issues.add(DiagnosticIssue(strStartLine, "Unterminated template literal", isError = true, column = strStartCol, length = 3))
            }
            if (stack.isNotEmpty() && issues.size < 8) {
                val (openCh, openLine, openCol) = stack.last()
                issues.add(DiagnosticIssue(openLine, "Unclosed '$openCh' opened on line $openLine", isError = true, column = openCol, length = 1))
            }
        }
        return issues
    }
}
