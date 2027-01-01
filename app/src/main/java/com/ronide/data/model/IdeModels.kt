package com.ronide.data.model

import androidx.compose.runtime.Immutable
import androidx.compose.ui.text.input.TextFieldValue

enum class CodeLanguage(
    val displayName: String,
    val shortBadge: String,
    val extensions: List<String>,
    val lineComment: String = "//",
    val commentSuffix: String = ""
) {
    HTML("HTML", "HTML", listOf("html", "htm", "xhtml", "astro"), "<!--", "-->"),
    CSS("CSS", "CSS", listOf("css"), "/*", "*/"),
    SCSS("SCSS / Sass", "SCSS", listOf("scss", "sass", "less"), "//"),
    JAVASCRIPT("JavaScript", "JS", listOf("js", "mjs", "cjs"), "//"),
    TYPESCRIPT("TypeScript", "TS", listOf("ts", "mts", "cts"), "//"),
    JSX("React JSX", "JSX", listOf("jsx"), "//"),
    TSX("React TSX", "TSX", listOf("tsx"), "//"),
    VUE("Vue SFC", "VUE", listOf("vue"), "<!--", "-->"),
    SVELTE("Svelte", "SVLT", listOf("svelte"), "<!--", "-->"),
    JSON("JSON", "JSON", listOf("json", "jsonc", "geojson", "arb", "webmanifest"), "//"),
    XML("XML", "XML", listOf("xml", "plist", "xaml", "csproj", "fsproj", "vbproj", "props", "targets", "pom", "xsl", "xslt", "xsd", "manifest"), "<!--", "-->"),
    SVG("SVG", "SVG", listOf("svg"), "<!--", "-->"),
    MARKDOWN("Markdown", "MD", listOf("md", "markdown", "mdx", "mdown", "mkd"), "<!--", "-->"),
    YAML("YAML", "YAML", listOf("yml", "yaml"), "#"),
    TOML("TOML", "TOML", listOf("toml", "lock"), "#"),
    INI("INI / Config", "CONF", listOf("ini", "cfg", "conf", "properties", "env", "pro", "editorconfig", "gitconfig", "npmrc", "yarnrc"), "#"),
    PYTHON("Python", "PY", listOf("py", "pyw", "pyi", "pyx"), "#"),
    JAVA("Java", "JAVA", listOf("java", "aidl"), "//"),
    KOTLIN("Kotlin", "KT", listOf("kt", "kts"), "//"),
    GROOVY("Groovy / Gradle", "GRDL", listOf("groovy", "gradle", "gvy", "gy"), "//"),
    C("C", "C", listOf("c", "h"), "//"),
    CPP("C++", "C++", listOf("cpp", "cc", "cxx", "hpp", "hh", "hxx", "ino", "cu"), "//"),
    CSHARP("C#", "C#", listOf("cs", "csx"), "//"),
    GO("Go", "GO", listOf("go", "mod", "sum"), "//"),
    RUST("Rust", "RS", listOf("rs"), "//"),
    SWIFT("Swift", "SWFT", listOf("swift"), "//"),
    DART("Dart", "DART", listOf("dart"), "//"),
    OBJC("Objective-C", "OBJC", listOf("m", "mm"), "//"),
    PHP("PHP", "PHP", listOf("php", "phtml", "blade"), "//"),
    RUBY("Ruby", "RB", listOf("rb", "rake", "gemspec", "ru"), "#"),
    PERL("Perl", "PL", listOf("pl", "pm", "t"), "#"),
    SQL("SQL", "SQL", listOf("sql", "psql", "sqlite", "ddl", "dml"), "--"),
    GRAPHQL("GraphQL", "GQL", listOf("graphql", "gql"), "#"),
    SHELL("Shell / Bash", "SH", listOf("sh", "bash", "zsh", "fish", "ksh", "csh", "awk"), "#"),
    BATCH("Batch / CMD", "BAT", listOf("bat", "cmd"), "REM "),
    POWERSHELL("PowerShell", "PS1", listOf("ps1", "psm1", "psd1"), "#"),
    LUA("Lua", "LUA", listOf("lua"), "--"),
    R("R", "R", listOf("r", "rmd"), "#"),
    SCALA("Scala", "SCAL", listOf("scala", "sc", "sbt"), "//"),
    ELIXIR("Elixir", "EX", listOf("ex", "exs"), "#"),
    HASKELL("Haskell", "HS", listOf("hs", "lhs"), "--"),
    CLOJURE("Clojure", "CLJ", listOf("clj", "cljs", "cljc", "edn"), ";;"),
    ZIG("Zig", "ZIG", listOf("zig", "zon"), "//"),
    PROTO("Protobuf", "PROT", listOf("proto"), "//"),
    TERRAFORM("Terraform / HCL", "HCL", listOf("tf", "tfvars", "hcl"), "#"),
    CMAKE("CMake", "CMK", listOf("cmake"), "#"),
    ASM("Assembly", "ASM", listOf("asm", "s", "nasm", "inc"), ";"),
    TEX("LaTeX", "TEX", listOf("tex", "sty", "cls", "bib"), "%"),
    CSV("CSV / TSV", "CSV", listOf("csv", "tsv"), "#"),
    DOCKERFILE("Dockerfile", "DOCK", listOf("dockerfile", "containerfile"), "#"),
    MAKEFILE("Makefile", "MAKE", listOf("mk", "makefile", "just"), "#"),
    DIFF("Diff / Patch", "DIFF", listOf("diff", "patch"), "#"),
    PLAIN_TEXT("Plain Text", "TXT", listOf("txt", "log"), "#");

    companion object {
        fun fromFileName(name: String): CodeLanguage {
            val base = name.substringAfterLast('/').substringAfterLast('\\')
            val lower = base.lowercase()
            when {
                lower == "dockerfile" || lower.startsWith("dockerfile.") || lower == "containerfile" -> return DOCKERFILE
                lower == "makefile" || lower == "gnumakefile" || lower == "justfile" -> return MAKEFILE
                lower == "cmakelists.txt" -> return CMAKE
                lower == "build.gradle.kts" || lower == "settings.gradle.kts" || lower.endsWith(".gradle.kts") -> return KOTLIN
                lower == "build.gradle" || lower == "settings.gradle" || lower == "jenkinsfile" -> return GROOVY
                lower == ".gitignore" || lower == ".dockerignore" || lower == ".npmignore" ||
                    lower == ".editorconfig" || lower == ".gitattributes" || lower == ".gitconfig" ||
                    lower == ".env" || lower.startsWith(".env.") || lower == "gradle.properties" ||
                    lower == "local.properties" || lower == "proguard-rules.pro" -> return INI
                lower == ".bashrc" || lower == ".zshrc" || lower == ".profile" ||
                    lower == ".bash_profile" || lower == "gradlew" -> return SHELL
                lower == "gemfile" || lower == "rakefile" || lower == "podfile" ||
                    lower == "fastfile" || lower == "appfile" || lower == "vagrantfile" -> return RUBY
                lower == "cargo.toml" || lower == "cargo.lock" || lower == "pyproject.toml" ||
                    lower == "poetry.lock" -> return TOML
                lower == "package.json" || lower == "tsconfig.json" || lower == "composer.json" ||
                    lower == ".eslintrc" || lower == ".prettierrc" || lower == ".babelrc" -> return JSON
                lower == "build" || lower == "workspace" || lower == "build.bazel" -> return PYTHON
                lower == "procfile" -> return YAML
                lower == "readme" || lower == "changelog" || lower == "license" -> return MARKDOWN
            }
            val ext = lower.substringAfterLast('.', "")
            if (ext.isEmpty() || ext == lower) return PLAIN_TEXT
            return entries.firstOrNull { ext in it.extensions } ?: PLAIN_TEXT
        }
    }
}

enum class EditorThemeId(val displayName: String, val isDark: Boolean) {
    SPCK_DARK("RonIDE Dark", true),
    DRACULA("Dracula", true),
    MONOKAI("Monokai", true),
    ONE_DARK("One Dark Pro", true),
    AYU_DARK("Ayu Dark", true),
    OLED_BLACK("OLED Black", true),
    GITHUB_LIGHT("GitHub Light", false),
    XCODE_LIGHT("Xcode Light", false)
}

enum class EditorFontChoice(val displayName: String) {
    JETBRAINS_MONO("JetBrains Mono"),
    ROBOTO_MONO("Roboto Mono"),
    SYSTEM_MONO("System Monospace")
}

enum class DrawerTab(val label: String) {
    FILES("Files"),
    PROJECTS("Projects"),
    SEARCH("Search"),
    GIT("Git"),
    SNIPPETS("Snippets"),
    EXTENSIONS("Extensions")
}

enum class ViewportMode(
    val label: String,
    val widthDp: Int?,
    val heightDp: Int? = null,
    val category: String = "Responsive",
    val isDesktopUa: Boolean = false
) {
    FULL("Responsive", null, null, "Responsive", false),
    IPHONE_SE("iPhone SE", 375, 667, "Phone", false),
    IPHONE_15_PRO("iPhone 15 Pro", 393, 852, "Phone", false),
    PIXEL_8("Pixel 8", 412, 915, "Phone", false),
    GALAXY_S24("Galaxy S24", 360, 780, "Phone", false),
    IPAD_MINI("iPad Mini", 768, 1024, "Tablet", false),
    IPAD_PRO("iPad Pro 11\"", 834, 1194, "Tablet", false),
    LAPTOP("Laptop HD", 1280, 800, "Desktop", true),
    DESKTOP("Desktop 1440", 1440, 900, "Desktop", true);

    val dimensionLabel: String
        get() = if (widthDp != null && heightDp != null) "${widthDp}×${heightDp}" else "Auto"
}

enum class ConsoleLevel(val label: String) {
    LOG("LOG"),
    INFO("INFO"),
    WARN("WARN"),
    ERROR("ERR"),
    RESULT("RET")
}

enum class GitFileStatus(val badge: String) {
    MODIFIED("M"),
    ADDED("A"),
    DELETED("D")
}

enum class DiffLineType {
    CONTEXT,
    ADDED,
    REMOVED,
    HEADER
}

enum class ProjectTemplate(
    val id: String,
    val title: String,
    val subtitle: String,
    val badge: String,
    val defaultEntryFile: String
) {
    HTML5_STARTER("html5", "HTML5 / CSS3 / JS", "Interactive modern web starter with live DOM & styling", "HTML5", "index.html"),
    REACT_APP("react", "React (JSX)", "Component-based React 18 starter with hooks & Babel", "REACT", "index.html"),
    VUE_APP("vue", "Vue 3", "Reactive Vue 3 Composition API starter app", "VUE 3", "index.html"),
    TYPESCRIPT("typescript", "TypeScript", "Typed TypeScript starter with in-browser transpiler", "TS", "index.html"),
    TAILWIND("tailwind", "Tailwind CSS", "Utility-first responsive landing page with Tailwind CDN", "TWCSS", "index.html"),
    BOOTSTRAP("bootstrap", "Bootstrap 5", "Responsive dashboard cards & navbar with Bootstrap 5", "BS 5", "index.html"),
    CANVAS_LAB("canvas", "Canvas 2D Lab", "Interactive 60fps HTML5 Canvas particle playground", "2D", "index.html"),
    MARKDOWN_DOCS("markdown", "Markdown Docs", "Structured technical README with live Markdown preview", "MD", "README.md"),
    SVG_STUDIO("svg", "SVG Vector Art", "Animated vector graphics with CSS keyframes", "SVG", "graphic.svg"),
    BLANK("blank", "Blank Project", "Minimal empty index.html ready from scratch", "EMPTY", "index.html")
}

@Immutable
data class ProjectInfo(
    val id: String,
    val name: String,
    val rootPath: String,
    val templateBadge: String,
    val fileCount: Int,
    val lastModified: Long,
    val hasGit: Boolean = false,
    val currentBranch: String = "main",
    val remoteUrl: String = "",
    val isExternal: Boolean = false
)

@Immutable
data class FileNode(
    val name: String,
    val relativePath: String,
    val absolutePath: String,
    val isDirectory: Boolean,
    val depth: Int,
    val language: CodeLanguage = CodeLanguage.fromFileName(name),
    val sizeBytes: Long = 0L,
    val children: List<FileNode> = emptyList(),
    val gitStatus: GitFileStatus? = null
)

@Immutable
data class OpenTabHeader(
    val relativePath: String,
    val name: String,
    val language: CodeLanguage,
    val isDirty: Boolean
)

enum class BinaryFileType(val label: String) {
    NONE("Text"),
    IMAGE("Image"),
    VIDEO("Video"),
    AUDIO("Audio"),
    APK("Android Package (APK)"),
    ARCHIVE("Archive"),
    PDF("PDF Document"),
    FONT("Font File"),
    OTHER("Binary File");

    companion object {
        private val IMAGE_EXTS = setOf("png", "jpg", "jpeg", "webp", "gif", "bmp", "ico", "heic", "avif")
        private val VIDEO_EXTS = setOf("mp4", "mkv", "webm", "mov", "3gp", "avi", "m4v")
        private val AUDIO_EXTS = setOf("mp3", "wav", "ogg", "m4a", "flac", "aac", "opus")
        private val ARCHIVE_EXTS = setOf("zip", "tar", "gz", "tgz", "bz2", "xz", "7z", "rar", "jar", "aab", "war")
        private val FONT_EXTS = setOf("ttf", "otf", "woff", "woff2", "eot")
        private val OTHER_BINARY_EXTS = setOf(
            "so", "dll", "exe", "bin", "class", "dex", "o", "a",
            "db", "sqlite", "sqlite3", "keystore", "jks", "p12", "wasm", "doc", "docx", "xls", "xlsx", "ppt", "pptx"
        )

        fun fromFileName(fileName: String): BinaryFileType {
            val ext = fileName.substringAfterLast('.', "").lowercase()
            return when {
                ext == "apk" -> APK
                ext == "pdf" -> PDF
                ext in IMAGE_EXTS -> IMAGE
                ext in VIDEO_EXTS -> VIDEO
                ext in AUDIO_EXTS -> AUDIO
                ext in ARCHIVE_EXTS -> ARCHIVE
                ext in FONT_EXTS -> FONT
                ext in OTHER_BINARY_EXTS -> OTHER
                else -> NONE
            }
        }
    }
}

@Immutable
data class OpenTab(
    val relativePath: String,
    val name: String,
    val language: CodeLanguage,
    val content: TextFieldValue,
    val savedContent: String,
    val undoStack: List<TextFieldValue> = emptyList(),
    val redoStack: List<TextFieldValue> = emptyList(),
    val absolutePath: String = "",
    val binaryType: BinaryFileType = BinaryFileType.NONE,
    val fileSizeBytes: Long = 0L
) {
    val isBinary: Boolean get() = binaryType != BinaryFileType.NONE
    val isDirty: Boolean get() = !isBinary && content.text != savedContent

    fun toHeader(): OpenTabHeader = OpenTabHeader(
        relativePath = relativePath,
        name = name,
        language = language,
        isDirty = isDirty
    )
}

@Immutable
data class SearchMatch(
    val relativePath: String,
    val fileName: String,
    val lineNumber: Int,
    val lineText: String,
    val matchStart: Int,
    val matchEnd: Int,
    val previewMatchStart: Int = 0,
    val previewMatchEnd: Int = 0
)

@Immutable
data class DiagnosticIssue(
    val line: Int,
    val message: String,
    val isError: Boolean,
    val column: Int = 1,
    val length: Int = 0
)

@Immutable
data class ConsoleEntry(
    val id: Long,
    val level: ConsoleLevel,
    val message: String,
    val timestamp: String
)

@Immutable
data class CodeSnippet(
    val id: String,
    val prefix: String,
    val title: String,
    val language: CodeLanguage,
    val body: String,
    val isCustom: Boolean = false
)

@Immutable
data class CompletionItem(
    val label: String,
    val insertText: String,
    val detail: String,
    val kind: String,
    val cursorOffsetFromEnd: Int = 0
)

@Immutable
data class GitFileChange(
    val relativePath: String,
    val status: GitFileStatus,
    val isStaged: Boolean,
    val oldContent: String,
    val newContent: String
)

@Immutable
data class GitCommit(
    val hash: String,
    val message: String,
    val author: String,
    val timestamp: Long,
    val branch: String,
    val changedFilesCount: Int,
    val parentHash: String = ""
)

@Immutable
data class GitStashEntry(
    val id: String,
    val message: String,
    val branch: String,
    val timestamp: Long,
    val fileCount: Int
)

@Immutable
data class LocalCommitFileDiff(
    val relativePath: String,
    val status: GitFileStatus,
    val oldContent: String,
    val newContent: String
)

@Immutable
data class LocalFileRevision(
    val id: String,
    val relativePath: String,
    val label: String,
    val timestamp: Long,
    val sizeBytes: Int,
    val content: String
)

@Immutable
data class GitHubAccount(
    val id: String,
    val label: String,
    val username: String,
    val displayName: String,
    val email: String,
    val avatarUrl: String,
    val token: String,
    val addedAt: Long
)

@Immutable
data class GitHubRepoItem(
    val id: Long,
    val name: String,
    val fullName: String,
    val owner: String,
    val description: String,
    val htmlUrl: String,
    val defaultBranch: String,
    val isPrivate: Boolean,
    val isFork: Boolean,
    val stars: Int,
    val language: String,
    val updatedAt: String
)

enum class GitHubMergeMethod(val apiValue: String, val label: String) {
    MERGE("merge", "Merge Commit"),
    SQUASH("squash", "Squash & Merge"),
    REBASE("rebase", "Rebase & Merge")
}

@Immutable
data class GitHubPullRequest(
    val number: Int,
    val title: String,
    val body: String,
    val state: String,
    val isDraft: Boolean,
    val isMerged: Boolean,
    val author: String,
    val headBranch: String,
    val baseBranch: String,
    val htmlUrl: String,
    val updatedAt: String
)

@Immutable
data class GitHubRemoteCommit(
    val sha: String,
    val shortSha: String,
    val message: String,
    val author: String,
    val date: String,
    val htmlUrl: String
)

@Immutable
data class GitHubPatchFile(
    val filename: String,
    val status: String,
    val additions: Int,
    val deletions: Int,
    val patch: String
)

@Immutable
data class GitHubWorkflow(
    val id: Long,
    val name: String,
    val path: String,
    val state: String,
    val htmlUrl: String
)

@Immutable
data class GitHubWorkflowRun(
    val id: Long,
    val name: String,
    val workflowId: Long,
    val branch: String,
    val event: String,
    val status: String,
    val conclusion: String,
    val runNumber: Int,
    val createdAt: String,
    val htmlUrl: String
)

@Immutable
data class GitHubWorkflowStep(
    val number: Int,
    val name: String,
    val status: String,
    val conclusion: String,
    val startedAt: String,
    val completedAt: String
)

@Immutable
data class GitHubWorkflowJob(
    val id: Long,
    val name: String,
    val status: String,
    val conclusion: String,
    val runnerName: String,
    val startedAt: String,
    val completedAt: String,
    val steps: List<GitHubWorkflowStep> = emptyList()
)

@Immutable
data class GitHubIssue(
    val number: Int,
    val title: String,
    val body: String,
    val state: String,
    val author: String,
    val labels: List<String>,
    val commentsCount: Int,
    val updatedAt: String,
    val htmlUrl: String
)

@Immutable
data class GitHubReleaseAsset(
    val id: Long,
    val name: String,
    val sizeBytes: Long,
    val downloadCount: Int,
    val contentType: String,
    val downloadUrl: String,
    val updatedAt: String
)

@Immutable
data class GitHubRelease(
    val id: Long,
    val tagName: String,
    val name: String,
    val body: String,
    val isPrerelease: Boolean,
    val isDraft: Boolean,
    val author: String,
    val publishedAt: String,
    val htmlUrl: String,
    val targetCommitish: String = "",
    val uploadUrl: String = "",
    val createdAt: String = "",
    val assets: List<GitHubReleaseAsset> = emptyList()
)

enum class FileClipboardMode {
    COPY,
    MOVE
}

@Immutable
data class FileClipboardState(
    val mode: FileClipboardMode,
    val paths: List<String>
)

@Immutable
data class FilePropertiesInfo(
    val relativePath: String,
    val absolutePath: String,
    val name: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val itemCount: Int,
    val lineCount: Int,
    val lastModifiedMs: Long,
    val languageLabel: String
)

@Immutable
data class GitHubGist(
    val id: String,
    val description: String,
    val isPublic: Boolean,
    val files: List<String>,
    val updatedAt: String,
    val htmlUrl: String
)

@Immutable
data class DiffLine(
    val type: DiffLineType,
    val oldLineNumber: Int?,
    val newLineNumber: Int?,
    val content: String
)

@Immutable
data class GitRepoState(
    val isInitialized: Boolean = false,
    val currentBranch: String = "main",
    val branches: List<String> = listOf("main"),
    val remoteUrl: String = "",
    val lastSyncedRemoteSha: String = "",
    val remoteHeadSha: String = "",
    val pullRequired: Boolean = false,
    val aheadCount: Int = 0,
    val hasUnpushedCommits: Boolean = false,
    val changes: List<GitFileChange> = emptyList(),
    val commits: List<GitCommit> = emptyList(),
    val stashes: List<GitStashEntry> = emptyList(),
    val isSyncing: Boolean = false,
    val syncProgress: Float? = null,
    val syncStatusText: String = "",
    val lastSyncMessage: String? = null,
    val gitCliBrokenReason: String? = null
)

@Immutable
data class EditorSettings(
    val theme: EditorThemeId = EditorThemeId.SPCK_DARK,
    val fontChoice: EditorFontChoice = EditorFontChoice.JETBRAINS_MONO,
    val fontSizeSp: Int = 14,
    val lineHeightMultiplier: Float = 1.48f,
    val tabSize: Int = 2,
    val showLineNumbers: Boolean = true,
    val showErrorUnderlines: Boolean = true,
    val showIndentGuides: Boolean = true,
    val pinchToZoom: Boolean = true,
    val wordWrap: Boolean = false,
    val autoIndent: Boolean = true,
    val autoCloseBrackets: Boolean = true,
    val highlightActiveLine: Boolean = true,
    val showExtraKeyboard: Boolean = true,
    val showAutocomplete: Boolean = true,
    val autoSaveAlways: Boolean = true,
    val autoSaveOnPreview: Boolean = true,
    val autoSaveOnBackground: Boolean = true,
    val keepScreenOn: Boolean = false,
    val tabletSplitMode: Boolean = false,
    val defaultProjectsDir: String = "",
    val previewErudaByDefault: Boolean = true,
    val openHtmlPreviewInBrowser: Boolean = false,
    val previewServerPort: Int = 8080,
    val defaultPreviewViewport: ViewportMode = ViewportMode.FULL,
    val terminalFontSizeSp: Int = 13,
    val gitAuthorName: String = "Developer",
    val gitAuthorEmail: String = "dev@ronide.local",
    val gitToken: String = "",
    val enableCloudFallbackRunner: Boolean = false,
    val customRunnerUrl: String = ""
)

@Immutable
data class TermuxSessionMeta(
    val id: String,
    val title: String,
    val workingDirPath: String,
    val isRunning: Boolean = true,
    val exitStatus: Int? = null
)

@Immutable
data class CodeRunResult(
    val languageName: String,
    val runtimeLabel: String,
    val stdout: String,
    val stderr: String,
    val exitCode: Int,
    val durationMs: Long,
    val executedLocally: Boolean
)

@Immutable
sealed interface WorkspaceOverlay {
    @Immutable data object None : WorkspaceOverlay
    @Immutable data class Preview(val entryRelativePath: String) : WorkspaceOverlay
    @Immutable data class Terminal(val initialTab: Int = 0, val autoRunActiveFile: Boolean = false) : WorkspaceOverlay
    @Immutable data class DiffViewer(val change: GitFileChange) : WorkspaceOverlay
    @Immutable data class CommitDiff(val commit: GitCommit, val diffs: List<LocalCommitFileDiff>) : WorkspaceOverlay
    @Immutable data class PatchDiff(
        val title: String,
        val subtitle: String,
        val files: List<GitHubPatchFile>,
        val returnToHub: Boolean = false
    ) : WorkspaceOverlay
    @Immutable data class WorkflowRunLogs(
        val run: GitHubWorkflowRun,
        val returnToHub: Boolean = false
    ) : WorkspaceOverlay
    @Immutable data class RevisionDiff(val revision: LocalFileRevision, val currentContent: String) : WorkspaceOverlay
    @Immutable data class FileCompare(
        val leftPath: String,
        val leftContent: String,
        val rightPath: String,
        val rightContent: String
    ) : WorkspaceOverlay
    @Immutable data object LocalHistory : WorkspaceOverlay
    @Immutable data object GitHubHub : WorkspaceOverlay
    @Immutable data object Settings : WorkspaceOverlay
    @Immutable data object Credits : WorkspaceOverlay
    @Immutable data class X11Display(val displayNumber: Int = 0) : WorkspaceOverlay
}
