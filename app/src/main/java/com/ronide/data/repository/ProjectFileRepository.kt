package com.ronide.data.repository

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import com.ronide.data.model.CodeLanguage
import com.ronide.data.model.FileNode
import com.ronide.data.model.GitFileStatus
import com.ronide.data.model.ProjectInfo
import com.ronide.data.model.ProjectTemplate
import com.ronide.data.model.SearchMatch
import com.ronide.data.templates.ProjectTemplates
import com.termux.shared.termux.TermuxConstants
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class ProjectFileRepository(private val context: Context) {

    @Volatile
    var customProjectsRootPath: String = ""

    private val linkedProjectsFile: File
        get() = File(context.filesDir, "linked_projects.json")

    private val legacyProjectsRoot: File
        get() = File(context.filesDir, "spck_projects")

    val termuxHomeProjectsDir: File
        get() = File(TermuxConstants.TERMUX_HOME_DIR, "projects").apply {
            if (!exists()) runCatching { mkdirs() }
        }

    val projectsRoot: File
        get() {
            val custom = customProjectsRootPath.trim()
            if (custom.isNotEmpty()) {
                val customDir = File(custom)
                if ((customDir.exists() || customDir.mkdirs()) && customDir.isDirectory && customDir.canWrite()) {
                    return customDir
                }
            }
            val preferredStorage = File(PREFERRED_STORAGE_PATH)
            if (preferredStorage.exists() && preferredStorage.isDirectory && preferredStorage.canWrite()) {
                return preferredStorage
            }
            val homeProjects = termuxHomeProjectsDir
            if (homeProjects.exists() && homeProjects.isDirectory && homeProjects.canWrite()) {
                return homeProjects
            }
            return legacyProjectsRoot.apply { if (!exists()) mkdirs() }
        }

    fun getActiveProjectsRootPath(): String = projectsRoot.absolutePath

    fun getDefaultHomeProjectsPath(): String = termuxHomeProjectsDir.absolutePath

    companion object {
        const val PREFERRED_STORAGE_PATH = "/storage/BA73-022B"
        const val META_FILE = ".spck_project.json"
        const val GIT_DIR = ".spck_git"
        const val HISTORY_DIR = ".spck_history"
        private val IGNORED_NAMES = setOf(META_FILE, GIT_DIR, HISTORY_DIR, ".git", "__MACOSX")
        private val SYSTEM_STORAGE_SKIP_DIRS = setOf(
            "Android", "LOST.DIR", ".android_secure", "DCIM", "Pictures",
            "Movies", "Music", "Alarms", "Notifications", "Ringtones",
            "Podcasts", "Audiobooks", "System Volume Information", "\$RECYCLE.BIN"
        )
        private val HEAVY_SKIP_DIRS = setOf(
            "node_modules", ".gradle", "build", "dist", ".next", ".nuxt",
            "__pycache__", ".venv", "venv", "target", ".idea", ".cache", "Pods"
        )
        private const val MAX_TREE_NODES = 5000
        private const val MAX_TREE_DEPTH = 12
        private const val MAX_COUNT_FILES = 10000
    }

    private fun readLinkedProjects(): MutableMap<String, String> {
        val file = linkedProjectsFile
        if (!file.exists()) return linkedMapOf()
        return runCatching {
            val json = JSONObject(file.readText())
            val map = linkedMapOf<String, String>()
            val keys = json.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val value = json.optString(key, "")
                if (value.isNotBlank()) map[key] = value
            }
            map
        }.getOrDefault(linkedMapOf())
    }

    private fun writeLinkedProjects(map: Map<String, String>) {
        val json = JSONObject()
        map.forEach { (k, v) -> json.put(k, v) }
        runCatching { linkedProjectsFile.writeText(json.toString()) }
    }

    fun isExternalProject(projectId: String): Boolean = readLinkedProjects().containsKey(projectId)

    suspend fun ensureDefaultProject(): ProjectInfo = withContext(Dispatchers.IO) {
        val existing = listProjects()
        if (existing.isNotEmpty()) return@withContext existing.first()
        createProject(
            name = "Starter Web App",
            template = ProjectTemplate.HTML5_STARTER
        )
    }

    suspend fun listProjects(): List<ProjectInfo> = withContext(Dispatchers.IO) {
        val seenCanonicalPaths = HashSet<String>()
        val results = mutableListOf<ProjectInfo>()

        // 1. Linked external folders from anywhere on device
        val linked = readLinkedProjects()
        var linkedChanged = false
        val linkedIter = linked.entries.iterator()
        while (linkedIter.hasNext()) {
            val (id, path) = linkedIter.next()
            val dir = File(path)
            if (dir.exists() && dir.isDirectory && dir.canRead()) {
                val canonical = runCatching { dir.canonicalPath }.getOrDefault(dir.absolutePath)
                if (seenCanonicalPaths.add(canonical)) {
                    results.add(buildProjectInfo(dir, idOverride = id, isExternal = true))
                }
            } else {
                linkedIter.remove()
                linkedChanged = true
            }
        }
        if (linkedChanged) writeLinkedProjects(linked)

        // 2. Active projects root + RonIDE Home projects + legacy projects (preserving existing projects)
        val rootsToScan = linkedSetOf<File>().apply {
            add(projectsRoot)
            if (termuxHomeProjectsDir.exists()) add(termuxHomeProjectsDir)
            if (legacyProjectsRoot.exists()) add(legacyProjectsRoot)
        }

        val activeRootCanonical = runCatching { projectsRoot.canonicalPath }.getOrDefault(projectsRoot.absolutePath)
        for (root in rootsToScan) {
            val rootCanonical = runCatching { root.canonicalPath }.getOrDefault(root.absolutePath)
            val isSharedVolumeRoot = rootCanonical == PREFERRED_STORAGE_PATH ||
                rootCanonical == "/storage/emulated/0" ||
                rootCanonical == TermuxConstants.TERMUX_HOME_DIR_PATH
            val dirs = root.listFiles()?.filter { dir ->
                if (!dir.isDirectory) return@filter false
                if (dir.name.startsWith(".")) return@filter false
                if (isSharedVolumeRoot && dir.name in SYSTEM_STORAGE_SKIP_DIRS && !File(dir, META_FILE).exists()) {
                    return@filter false
                }
                true
            } ?: continue

            for (dir in dirs) {
                val canonical = runCatching { dir.canonicalPath }.getOrDefault(dir.absolutePath)
                if (seenCanonicalPaths.add(canonical)) {
                    val isManagedInActiveRoot = rootCanonical == activeRootCanonical
                    results.add(
                        buildProjectInfo(
                            dir = dir,
                            idOverride = dir.name,
                            isExternal = !isManagedInActiveRoot && rootCanonical != runCatching { legacyProjectsRoot.canonicalPath }.getOrDefault("")
                        )
                    )
                }
            }
        }

        results.sortedByDescending { it.lastModified }
    }

    suspend fun linkExternalFolder(dir: File): ProjectInfo? = withContext(Dispatchers.IO) {
        if (!dir.exists() || !dir.isDirectory || !dir.canRead()) return@withContext null
        val targetCanonical = runCatching { dir.canonicalPath }.getOrDefault(dir.absolutePath)

        // Reuse existing project entry if already present
        val existing = listProjects().firstOrNull { proj ->
            val pCanonical = runCatching { File(proj.rootPath).canonicalPath }.getOrDefault(proj.rootPath)
            pCanonical == targetCanonical
        }
        if (existing != null) return@withContext existing

        val linked = readLinkedProjects()
        val slug = dir.name.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').ifEmpty { "folder" }
        val hash = (targetCanonical.hashCode().toUInt().toString(16)).take(6)
        val projectId = "ext_${slug}_$hash"
        linked[projectId] = dir.absolutePath
        writeLinkedProjects(linked)
        buildProjectInfo(dir, idOverride = projectId, isExternal = true)
    }

    fun resolveTreeUriToPath(treeUri: Uri): String? {
        val docId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull() ?: return null
        val authority = treeUri.authority ?: return null
        return when (authority) {
            "com.termux.documents" -> docId
            "com.android.externalstorage.documents" -> {
                val parts = docId.split(":", limit = 2)
                val volume = parts.getOrNull(0).orEmpty()
                val rel = parts.getOrNull(1).orEmpty().trimStart('/')
                if (volume.equals("primary", ignoreCase = true)) {
                    val base = Environment.getExternalStorageDirectory().absolutePath
                    if (rel.isEmpty()) base else "$base/$rel"
                } else if (volume.equals("home", ignoreCase = true)) {
                    val base = File(Environment.getExternalStorageDirectory(), "Documents").absolutePath
                    if (rel.isEmpty()) base else "$base/$rel"
                } else if (volume.isNotBlank()) {
                    if (rel.isEmpty()) "/storage/$volume" else "/storage/$volume/$rel"
                } else null
            }
            else -> {
                if (docId.startsWith("/")) docId else null
            }
        }
    }

    suspend fun openDocumentTreeUri(treeUri: Uri): ProjectInfo? = withContext(Dispatchers.IO) {
        runCatching {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            context.contentResolver.takePersistableUriPermission(treeUri, flags)
        }

        // 1. Prefer direct native File access (works for RonIDE Home, internal storage, and SD cards)
        val resolvedPath = resolveTreeUriToPath(treeUri)
        if (!resolvedPath.isNullOrBlank()) {
            val dir = File(resolvedPath)
            if (dir.exists() && dir.isDirectory && dir.canRead()) {
                return@withContext linkExternalFolder(dir)
            }
        }

        // 2. Fallback: copy SAF document tree into managed projects root so user can still edit it
        importSafTreeToManagedProject(treeUri)
    }

    private fun importSafTreeToManagedProject(treeUri: Uri): ProjectInfo? {
        val rootDocId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull() ?: return null
        val rootDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootDocId)
        val folderName = resolveUriFileName(rootDocUri)
            ?.substringAfterLast('/')
            ?.substringAfterLast(':')
            ?.ifBlank { "Imported Folder" }
            ?: "Imported Folder"

        val folderId = generateUniqueFolderId(folderName)
        val projectDir = File(projectsRoot, folderId).apply { mkdirs() }
        var copiedFiles = 0

        fun copyTreeRecursive(parentDocId: String, targetDir: File, depth: Int) {
            if (depth > 8 || copiedFiles >= 1200) return
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE
            )
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                while (cursor.moveToNext() && copiedFiles < 1200) {
                    val childId = if (idIdx >= 0) cursor.getString(idIdx) else continue
                    val childName = if (nameIdx >= 0) cursor.getString(nameIdx) else continue
                    val childMime = if (mimeIdx >= 0) cursor.getString(mimeIdx) else ""
                    if (childName.isNullOrBlank() || childName in HEAVY_SKIP_DIRS || childName in IGNORED_NAMES) continue
                    val safeName = childName.replace("/", "_").replace("\\", "_")
                    if (childMime == DocumentsContract.Document.MIME_TYPE_DIR) {
                        val subDir = File(targetDir, safeName).apply { mkdirs() }
                        copyTreeRecursive(childId, subDir, depth + 1)
                    } else {
                        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childId)
                        val outFile = File(targetDir, safeName)
                        runCatching {
                            context.contentResolver.openInputStream(docUri)?.use { input ->
                                outFile.outputStream().use { output -> input.copyTo(output) }
                                copiedFiles++
                            }
                        }
                    }
                }
            }
        }

        copyTreeRecursive(rootDocId, projectDir, 0)
        writeProjectMeta(projectDir, folderName, "DIR")
        return buildProjectInfo(projectDir)
    }

    suspend fun createProject(name: String, template: ProjectTemplate): ProjectInfo = withContext(Dispatchers.IO) {
        val cleanName = name.trim().ifEmpty { "Untitled Project" }
        val folderId = generateUniqueFolderId(cleanName)
        val projectDir = File(projectsRoot, folderId).apply { mkdirs() }

        val files = ProjectTemplates.generateFiles(template, cleanName)
        files.forEach { (relPath, content) ->
            val target = File(projectDir, relPath)
            target.parentFile?.mkdirs()
            target.writeText(content)
        }

        writeProjectMeta(projectDir, cleanName, template.badge)
        buildProjectInfo(projectDir)
    }

    suspend fun createProjectFromMap(
        name: String,
        badge: String,
        files: Map<String, String>
    ): ProjectInfo = withContext(Dispatchers.IO) {
        val cleanName = name.trim().ifEmpty { "Imported Project" }
        val folderId = generateUniqueFolderId(cleanName)
        val projectDir = File(projectsRoot, folderId).apply { mkdirs() }

        files.forEach { (relPath, content) ->
            val safePath = sanitizeRelativePath(relPath)
            if (safePath.isNotEmpty()) {
                val target = File(projectDir, safePath)
                target.parentFile?.mkdirs()
                target.writeText(content)
            }
        }
        writeProjectMeta(projectDir, cleanName, badge)
        buildProjectInfo(projectDir)
    }

    suspend fun createEmptyProject(
        name: String,
        badge: String
    ): ProjectInfo = withContext(Dispatchers.IO) {
        val cleanName = name.trim().ifEmpty { "Cloned Project" }
        val folderId = generateUniqueFolderId(cleanName)
        val projectDir = File(projectsRoot, folderId).apply { mkdirs() }
        writeProjectMeta(projectDir, cleanName, badge)
        buildProjectInfo(projectDir)
    }

    fun getTempCacheDir(): File = File(context.cacheDir, "ronide_git_tmp").apply {
        if (!exists()) runCatching { mkdirs() }
    }

    suspend fun deleteProject(projectId: String): Boolean = withContext(Dispatchers.IO) {
        val linked = readLinkedProjects()
        if (linked.containsKey(projectId)) {
            // Never delete an external device folder from disk — only unlink it from RonIDE
            linked.remove(projectId)
            writeLinkedProjects(linked)
            return@withContext true
        }
        val dir = getProjectDir(projectId)
        val allowedParents = setOfNotNull(
            runCatching { projectsRoot.canonicalPath }.getOrNull(),
            runCatching { termuxHomeProjectsDir.canonicalPath }.getOrNull(),
            runCatching { legacyProjectsRoot.canonicalPath }.getOrNull()
        )
        val parentCanonical = runCatching { dir.parentFile?.canonicalPath }.getOrNull()
        if (dir.exists() && parentCanonical != null && parentCanonical in allowedParents) {
            dir.deleteRecursively()
        }
        false
    }

    suspend fun renameProject(projectId: String, newName: String): ProjectInfo? = withContext(Dispatchers.IO) {
        val dir = getProjectDir(projectId)
        if (!dir.exists()) return@withContext null
        val meta = readProjectMeta(dir)
        val isExt = isExternalProject(projectId)
        writeProjectMeta(dir, newName.trim().ifEmpty { dir.name }, meta.optString("badge", if (isExt) "DIR" else "WEB"))
        buildProjectInfo(dir, idOverride = projectId, isExternal = isExt)
    }

    suspend fun buildFileTree(
        projectId: String,
        gitStatusMap: Map<String, GitFileStatus> = emptyMap()
    ): List<FileNode> = withContext(Dispatchers.IO) {
        val root = getProjectDir(projectId)
        if (!root.exists()) return@withContext emptyList()
        val counter = intArrayOf(0)
        buildNodesRecursive(root, root, 0, gitStatusMap, counter)
    }

    private fun buildNodesRecursive(
        root: File,
        current: File,
        depth: Int,
        gitStatusMap: Map<String, GitFileStatus>,
        counter: IntArray
    ): List<FileNode> {
        if (depth > MAX_TREE_DEPTH || counter[0] >= MAX_TREE_NODES) return emptyList()
        val children = current.listFiles()
            ?.filter { it.name !in IGNORED_NAMES }
            ?.sortedWith(compareBy<File> { !it.isDirectory }.thenBy { it.name.lowercase() })
            ?: return emptyList()

        val result = ArrayList<FileNode>(children.size.coerceAtMost(256))
        for (file in children) {
            if (counter[0] >= MAX_TREE_NODES) break
            counter[0]++
            val relPath = file.relativeTo(root).path.replace(File.separatorChar, '/')
            if (file.isDirectory) {
                val subChildren = if (file.name in HEAVY_SKIP_DIRS) {
                    emptyList()
                } else {
                    buildNodesRecursive(root, file, depth + 1, gitStatusMap, counter)
                }
                result.add(
                    FileNode(
                        name = file.name,
                        relativePath = relPath,
                        absolutePath = file.absolutePath,
                        isDirectory = true,
                        depth = depth,
                        children = subChildren
                    )
                )
            } else {
                result.add(
                    FileNode(
                        name = file.name,
                        relativePath = relPath,
                        absolutePath = file.absolutePath,
                        isDirectory = false,
                        depth = depth,
                        language = CodeLanguage.fromFileName(file.name),
                        sizeBytes = file.length(),
                        gitStatus = gitStatusMap[relPath]
                    )
                )
            }
        }
        return result
    }

    suspend fun readFile(projectId: String, relativePath: String): String = withContext(Dispatchers.IO) {
        val target = resolveProjectFile(projectId, relativePath) ?: return@withContext ""
        if (target.exists() && target.isFile) runCatching { target.readText() }.getOrDefault("") else ""
    }

    suspend fun writeFile(projectId: String, relativePath: String, content: String): Boolean = withContext(Dispatchers.IO) {
        val target = resolveProjectFile(projectId, relativePath) ?: return@withContext false
        runCatching {
            target.parentFile?.mkdirs()
            target.writeText(content)
            true
        }.getOrDefault(false)
    }

    suspend fun createFile(projectId: String, relativePath: String, initialContent: String = ""): Boolean = withContext(Dispatchers.IO) {
        val target = resolveProjectFile(projectId, relativePath) ?: return@withContext false
        if (target.exists()) return@withContext false
        runCatching {
            target.parentFile?.mkdirs()
            target.writeText(initialContent)
            true
        }.getOrDefault(false)
    }

    suspend fun createFolder(projectId: String, relativePath: String): Boolean = withContext(Dispatchers.IO) {
        val target = resolveProjectFile(projectId, relativePath) ?: return@withContext false
        target.mkdirs()
    }

    suspend fun renameFileOrFolder(projectId: String, oldRelativePath: String, newName: String): String? = withContext(Dispatchers.IO) {
        val source = resolveProjectFile(projectId, oldRelativePath) ?: return@withContext null
        val sanitized = newName.trim().replace("/", "").replace("\\", "")
        if (sanitized.isEmpty() || !source.exists()) return@withContext null
        val dest = File(source.parentFile, sanitized)
        if (dest.exists()) return@withContext null
        if (!source.renameTo(dest)) return@withContext null
        val root = getProjectDir(projectId)
        dest.relativeTo(root).path.replace(File.separatorChar, '/')
    }

    suspend fun duplicateFile(projectId: String, relativePath: String): String? = withContext(Dispatchers.IO) {
        val source = resolveProjectFile(projectId, relativePath) ?: return@withContext null
        if (!source.exists() || !source.isFile) return@withContext null
        val base = source.nameWithoutExtension
        val ext = source.extension
        var idx = 1
        var dest: File
        do {
            val candidate = if (ext.isNotEmpty()) "${base}_copy$idx.$ext" else "${base}_copy$idx"
            dest = File(source.parentFile, candidate)
            idx++
        } while (dest.exists())
        source.copyTo(dest)
        val root = getProjectDir(projectId)
        dest.relativeTo(root).path.replace(File.separatorChar, '/')
    }

    suspend fun deleteFileOrFolder(projectId: String, relativePath: String): Boolean = withContext(Dispatchers.IO) {
        val target = resolveProjectFile(projectId, relativePath) ?: return@withContext false
        if (!target.exists()) return@withContext false
        target.deleteRecursively()
    }

    suspend fun listAllRelativeFiles(projectId: String): List<String> = withContext(Dispatchers.IO) {
        val root = getProjectDir(projectId)
        if (!root.exists()) return@withContext emptyList()
        val result = ArrayList<String>(256)
        fun walk(dir: File, depth: Int) {
            if (depth > MAX_TREE_DEPTH || result.size >= MAX_TREE_NODES) return
            dir.listFiles()?.forEach { f ->
                if (result.size >= MAX_TREE_NODES) return
                if (f.name in IGNORED_NAMES) return@forEach
                if (f.isDirectory) {
                    if (f.name !in HEAVY_SKIP_DIRS) walk(f, depth + 1)
                } else {
                    result.add(f.relativeTo(root).path.replace(File.separatorChar, '/'))
                }
            }
        }
        walk(root, 0)
        result.sorted()
    }

    suspend fun searchInProject(
        projectId: String,
        query: String,
        caseSensitive: Boolean,
        useRegex: Boolean
    ): List<SearchMatch> = withContext(Dispatchers.IO) {
        if (query.isBlank()) return@withContext emptyList()
        val files = listAllRelativeFiles(projectId)
        val regex = try {
            val options = if (caseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE)
            if (useRegex) Regex(query, options) else Regex(Regex.escape(query), options)
        } catch (_: Exception) {
            return@withContext emptyList()
        }

        val matches = mutableListOf<SearchMatch>()
        for (relPath in files) {
            val file = resolveProjectFile(projectId, relPath) ?: continue
            if (file.length() > 512_000) continue
            val lines = runCatching { file.readLines() }.getOrNull() ?: continue
            lines.forEachIndexed { index, line ->
                val found = regex.find(line)
                if (found != null) {
                    matches.add(
                        SearchMatch(
                            relativePath = relPath,
                            fileName = file.name,
                            lineNumber = index + 1,
                            lineText = line.trim().take(120),
                            matchStart = found.range.first,
                            matchEnd = found.range.last + 1
                        )
                    )
                }
            }
            if (matches.size >= 300) break
        }
        matches
    }

    suspend fun replaceInProject(
        projectId: String,
        query: String,
        replacement: String,
        caseSensitive: Boolean,
        useRegex: Boolean
    ): Int = withContext(Dispatchers.IO) {
        if (query.isBlank()) return@withContext 0
        val regex = try {
            val options = if (caseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE)
            if (useRegex) Regex(query, options) else Regex(Regex.escape(query), options)
        } catch (_: Exception) {
            return@withContext 0
        }

        var count = 0
        for (relPath in listAllRelativeFiles(projectId)) {
            val file = resolveProjectFile(projectId, relPath) ?: continue
            if (file.length() > 512_000) continue
            val text = runCatching { file.readText() }.getOrNull() ?: continue
            val foundCount = regex.findAll(text).count()
            if (foundCount > 0) {
                file.writeText(regex.replace(text, replacement))
                count += foundCount
            }
        }
        count
    }

    suspend fun importSingleFile(projectId: String, uri: Uri, targetFolder: String = ""): String? = withContext(Dispatchers.IO) {
        val displayName = resolveUriFileName(uri) ?: "imported_${System.currentTimeMillis()}.txt"
        val relPath = if (targetFolder.isBlank()) displayName else "$targetFolder/$displayName"
        val target = resolveProjectFile(projectId, relPath) ?: return@withContext null
        target.parentFile?.mkdirs()
        context.contentResolver.openInputStream(uri)?.use { input ->
            target.outputStream().use { output -> input.copyTo(output) }
        } ?: return@withContext null
        relPath
    }

    suspend fun importProjectZip(uri: Uri): ProjectInfo? = withContext(Dispatchers.IO) {
        val zipName = resolveUriFileName(uri)?.removeSuffix(".zip") ?: "Imported ZIP"
        val folderId = generateUniqueFolderId(zipName)
        val projectDir = File(projectsRoot, folderId).apply { mkdirs() }
        val canonicalRoot = projectDir.canonicalPath

        var extractedCount = 0
        context.contentResolver.openInputStream(uri)?.use { rawIn ->
            ZipInputStream(BufferedInputStream(rawIn)).use { zis ->
                var entry: ZipEntry? = zis.nextEntry
                while (entry != null) {
                    val entryName = sanitizeRelativePath(entry.name)
                    if (entryName.isNotEmpty() && !entryName.startsWith("__MACOSX")) {
                        val outFile = File(projectDir, entryName)
                        if (outFile.canonicalPath.startsWith(canonicalRoot)) {
                            if (entry.isDirectory) {
                                outFile.mkdirs()
                            } else {
                                outFile.parentFile?.mkdirs()
                                outFile.outputStream().use { out -> zis.copyTo(out) }
                                extractedCount++
                            }
                        }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
        }

        if (extractedCount == 0) {
            projectDir.deleteRecursively()
            return@withContext null
        }

        writeProjectMeta(projectDir, zipName, "ZIP")
        buildProjectInfo(projectDir)
    }

    suspend fun exportProjectZip(projectId: String, destinationUri: Uri): Boolean = withContext(Dispatchers.IO) {
        val root = getProjectDir(projectId)
        if (!root.exists()) return@withContext false
        val files = listAllRelativeFiles(projectId)
        context.contentResolver.openOutputStream(destinationUri)?.use { rawOut ->
            ZipOutputStream(BufferedOutputStream(rawOut)).use { zos ->
                for (relPath in files) {
                    val file = File(root, relPath)
                    if (file.isFile) {
                        zos.putNextEntry(ZipEntry(relPath))
                        file.inputStream().use { input -> input.copyTo(zos) }
                        zos.closeEntry()
                    }
                }
            }
        } ?: return@withContext false
        true
    }

    fun resolveProjectFile(projectId: String, relativePath: String): File? {
        val root = getProjectDir(projectId)
        val safePath = sanitizeRelativePath(relativePath)
        if (safePath.isEmpty()) return null
        val target = File(root, safePath)
        return if (target.canonicalPath.startsWith(root.canonicalPath)) target else null
    }

    fun getProjectDir(projectId: String): File {
        val linkedPath = readLinkedProjects()[projectId]
        if (!linkedPath.isNullOrBlank()) {
            return File(linkedPath)
        }
        val activeCandidate = File(projectsRoot, projectId)
        if (activeCandidate.exists()) return activeCandidate
        val homeCandidate = File(termuxHomeProjectsDir, projectId)
        if (homeCandidate.exists()) return homeCandidate
        val legacyCandidate = File(legacyProjectsRoot, projectId)
        if (legacyCandidate.exists()) return legacyCandidate
        return activeCandidate
    }

    private fun resolveUriFileName(uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else null
            }
        }.getOrNull()
    }

    private fun buildProjectInfo(
        dir: File,
        idOverride: String? = null,
        isExternal: Boolean = false
    ): ProjectInfo {
        val meta = readProjectMeta(dir)
        val gitDir = File(dir, GIT_DIR)
        val realGitDir = File(dir, ".git")
        var branch = "main"
        var remote = ""
        if (gitDir.exists()) {
            val headFile = File(gitDir, "HEAD.json")
            if (headFile.exists()) {
                runCatching {
                    val json = JSONObject(headFile.readText())
                    branch = json.optString("branch", "main")
                    remote = json.optString("remoteUrl", "")
                }
            }
        }

        var count = 0
        var latest = dir.lastModified()
        fun countFiles(d: File, depth: Int) {
            if (depth > MAX_TREE_DEPTH || count >= MAX_COUNT_FILES) return
            d.listFiles()?.forEach { f ->
                if (count >= MAX_COUNT_FILES) return
                if (f.name in IGNORED_NAMES) return@forEach
                if (f.isDirectory) {
                    if (f.name !in HEAVY_SKIP_DIRS) countFiles(f, depth + 1)
                } else {
                    count++
                    if (f.lastModified() > latest) latest = f.lastModified()
                }
            }
        }
        countFiles(dir, 0)

        return ProjectInfo(
            id = idOverride ?: dir.name,
            name = meta.optString("name", dir.name).ifBlank { dir.name },
            rootPath = dir.absolutePath,
            templateBadge = meta.optString("badge", if (isExternal) "DIR" else "WEB"),
            fileCount = count,
            lastModified = latest,
            hasGit = gitDir.exists() || realGitDir.exists(),
            currentBranch = branch,
            remoteUrl = remote,
            isExternal = isExternal
        )
    }

    private fun readProjectMeta(dir: File): JSONObject {
        val file = File(dir, META_FILE)
        return if (file.exists()) {
            runCatching { JSONObject(file.readText()) }.getOrDefault(JSONObject())
        } else JSONObject()
    }

    private fun writeProjectMeta(dir: File, name: String, badge: String) {
        val json = JSONObject().apply {
            put("name", name)
            put("badge", badge)
        }
        runCatching { File(dir, META_FILE).writeText(json.toString()) }
    }

    private fun generateUniqueFolderId(name: String): String {
        val slug = name.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').ifEmpty { "project" }
        var candidate = slug
        var idx = 1
        while (File(projectsRoot, candidate).exists()) {
            candidate = "$slug-$idx"
            idx++
        }
        return candidate
    }

    private fun sanitizeRelativePath(path: String): String {
        return path.replace('\\', '/')
            .split('/')
            .filter { it.isNotBlank() && it != "." && it != ".." }
            .joinToString("/")
    }
}
