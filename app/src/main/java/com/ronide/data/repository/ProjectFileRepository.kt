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
import java.nio.charset.Charset
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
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
        const val GIT_DIR = ".git"
        const val HISTORY_DIR = ".ronide_history"
        const val LEGACY_GIT_DIR = ".spck_git"
        const val LEGACY_HISTORY_DIR = ".spck_history"
        private val IGNORED_NAMES = setOf(
            META_FILE, GIT_DIR, HISTORY_DIR, LEGACY_GIT_DIR, LEGACY_HISTORY_DIR, "__MACOSX"
        )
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
        private const val MAX_ZIP_ENTRIES = 25_000
        private const val MAX_IMPORT_ZIP_BYTES = 500L * 1024L * 1024L
        private const val MAX_EXTRACTED_BYTES = 500L * 1024L * 1024L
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
        if (!source.exists()) return@withContext null
        val parent = source.parentFile ?: return@withContext null
        val dest = generateNonCollidingDest(parent, source.name, isDirectory = source.isDirectory)
        if (source.isDirectory) {
            source.copyRecursively(dest, overwrite = false)
        } else {
            source.copyTo(dest)
        }
        val root = getProjectDir(projectId)
        dest.relativeTo(root).path.replace(File.separatorChar, '/')
    }

    suspend fun copyFilesOrFolders(
        projectId: String,
        sourcePaths: List<String>,
        targetFolderPath: String
    ): List<String> = withContext(Dispatchers.IO) {
        val root = getProjectDir(projectId)
        val targetDir = resolveTargetDirectory(projectId, targetFolderPath) ?: return@withContext emptyList()
        val targetCanonical = targetDir.canonicalPath
        val createdPaths = mutableListOf<String>()
        val filteredSources = pruneNestedSelectionPaths(sourcePaths)

        for (rel in filteredSources) {
            val source = resolveProjectFile(projectId, rel) ?: continue
            if (!source.exists()) continue
            val srcCanonical = source.canonicalPath
            if (source.isDirectory && (targetCanonical == srcCanonical || targetCanonical.startsWith("$srcCanonical${File.separator}"))) {
                continue
            }
            val dest = generateNonCollidingDest(targetDir, source.name, isDirectory = source.isDirectory)
            val ok = runCatching {
                if (source.isDirectory) {
                    source.copyRecursively(dest, overwrite = false)
                } else {
                    source.copyTo(dest, overwrite = false)
                    true
                }
            }.getOrDefault(false)
            if (ok) {
                createdPaths.add(dest.relativeTo(root).path.replace(File.separatorChar, '/'))
            }
        }
        createdPaths
    }

    suspend fun moveFilesOrFolders(
        projectId: String,
        sourcePaths: List<String>,
        targetFolderPath: String
    ): List<Pair<String, String>> = withContext(Dispatchers.IO) {
        val root = getProjectDir(projectId)
        val targetDir = resolveTargetDirectory(projectId, targetFolderPath) ?: return@withContext emptyList()
        val targetCanonical = targetDir.canonicalPath
        val movedPairs = mutableListOf<Pair<String, String>>()
        val filteredSources = pruneNestedSelectionPaths(sourcePaths)

        for (rel in filteredSources) {
            val source = resolveProjectFile(projectId, rel) ?: continue
            if (!source.exists()) continue
            val srcCanonical = source.canonicalPath
            val srcParentCanonical = source.parentFile?.canonicalPath.orEmpty()
            if (srcParentCanonical == targetCanonical) continue
            if (source.isDirectory && (targetCanonical == srcCanonical || targetCanonical.startsWith("$srcCanonical${File.separator}"))) {
                continue
            }
            val dest = generateNonCollidingDest(targetDir, source.name, isDirectory = source.isDirectory)
            val moved = source.renameTo(dest) || runCatching {
                val copied = if (source.isDirectory) {
                    source.copyRecursively(dest, overwrite = false)
                } else {
                    source.copyTo(dest, overwrite = false)
                    true
                }
                if (copied) source.deleteRecursively() else false
            }.getOrDefault(false)
            if (moved) {
                val newRel = dest.relativeTo(root).path.replace(File.separatorChar, '/')
                movedPairs.add(rel to newRel)
            }
        }
        movedPairs
    }

    suspend fun zipItemsToArchive(
        projectId: String,
        sourcePaths: List<String>,
        targetFolderPath: String,
        archiveFileName: String
    ): String? = withContext(Dispatchers.IO) {
        val root = getProjectDir(projectId)
        val targetDir = resolveTargetDirectory(projectId, targetFolderPath) ?: return@withContext null
        val safeName = archiveFileName.trim()
            .replace('/', '_')
            .replace('\\', '_')
            .ifBlank { "archive.zip" }
            .let { if (it.lowercase().endsWith(".zip")) it else "$it.zip" }
        val destZip = generateNonCollidingDest(targetDir, safeName, isDirectory = false)
        val destCanonical = destZip.canonicalPath
        val filteredSources = pruneNestedSelectionPaths(sourcePaths)
        if (filteredSources.isEmpty()) return@withContext null

        var entriesAdded = 0
        runCatching {
            ZipOutputStream(BufferedOutputStream(destZip.outputStream())).use { zos ->
                val seenEntries = HashSet<String>()
                fun addFileToZip(file: File, entryPath: String) {
                    if (file.canonicalPath == destCanonical) return
                    val normalized = entryPath.replace(File.separatorChar, '/').trimStart('/')
                    if (normalized.isEmpty()) return
                    if (file.isDirectory) {
                        val dirEntry = if (normalized.endsWith("/")) normalized else "$normalized/"
                        if (seenEntries.add(dirEntry)) {
                            zos.putNextEntry(ZipEntry(dirEntry))
                            zos.closeEntry()
                        }
                        file.listFiles()?.forEach { child ->
                            if (child.name !in IGNORED_NAMES) {
                                addFileToZip(child, "$normalized/${child.name}")
                            }
                        }
                    } else if (file.isFile) {
                        if (seenEntries.add(normalized)) {
                            zos.putNextEntry(ZipEntry(normalized))
                            file.inputStream().use { input -> input.copyTo(zos) }
                            zos.closeEntry()
                            entriesAdded++
                        }
                    }
                }

                for (rel in filteredSources) {
                    val src = resolveProjectFile(projectId, rel) ?: continue
                    if (!src.exists()) continue
                    addFileToZip(src, src.name)
                }
            }
        }.onFailure {
            destZip.delete()
            return@withContext null
        }

        if (entriesAdded == 0 && !destZip.exists()) return@withContext null
        destZip.relativeTo(root).path.replace(File.separatorChar, '/')
    }

    suspend fun unzipArchive(
        projectId: String,
        zipRelativePath: String,
        targetFolderPath: String
    ): Int = withContext(Dispatchers.IO) {
        val zipFile = resolveProjectFile(projectId, zipRelativePath) ?: return@withContext 0
        if (!zipFile.exists() || !zipFile.isFile) return@withContext 0
        val targetDir = resolveTargetDirectory(projectId, targetFolderPath) ?: return@withContext 0
        runCatching {
            extractZipFileSafely(
                zipFile = zipFile,
                targetDir = targetDir,
                stripSingleWrapper = false
            )
        }.getOrDefault(0)
    }

    private fun extractZipFileSafely(
        zipFile: File,
        targetDir: File,
        stripSingleWrapper: Boolean
    ): Int {
        if (!targetDir.exists()) targetDir.mkdirs()
        val canonicalRoot = targetDir.canonicalPath
        val canonicalRootWithSep = if (canonicalRoot.endsWith(File.separator)) canonicalRoot else "$canonicalRoot${File.separator}"

        // Prefer ZipFile (reads Central Directory properly); retry with ISO-8859-1 if entry names aren't valid UTF-8
        val zipCharsets = listOf(Charsets.UTF_8, Charsets.ISO_8859_1)
        for (cs in zipCharsets) {
            val attempt = runCatching {
                extractWithZipFile(zipFile, targetDir, canonicalRootWithSep, stripSingleWrapper, cs)
            }
            if (attempt.isSuccess) return attempt.getOrThrow()
            val err = attempt.exceptionOrNull()
            if (err !is IllegalArgumentException && cs == Charsets.UTF_8) {
                break
            }
        }

        // Fallback to streaming ZipInputStream for unusual/header-only ZIP files
        for (cs in zipCharsets) {
            val attempt = runCatching {
                extractWithZipStream(zipFile, targetDir, canonicalRootWithSep, cs)
            }
            if (attempt.isSuccess) return attempt.getOrThrow()
        }
        return 0
    }

    private fun cleanZipEntryPath(rawName: String): String {
        val normalized = rawName.replace('\\', '/')
            .filter { it.code >= 32 && it != '\u007F' }
        return normalized
            .split('/')
            .filter { it.isNotBlank() && it != "." && it != ".." }
            .joinToString("/")
    }

    private fun extractWithZipFile(
        zipFile: File,
        targetDir: File,
        canonicalRootWithSep: String,
        stripSingleWrapper: Boolean,
        charset: Charset
    ): Int {
        ZipFile(zipFile, charset).use { zip ->
            val rawEntries = mutableListOf<Pair<ZipEntry, String>>()
            val iter = zip.entries()
            while (iter.hasMoreElements() && rawEntries.size < MAX_ZIP_ENTRIES) {
                val entry = iter.nextElement()
                val cleaned = cleanZipEntryPath(entry.name)
                if (cleaned.isEmpty() || cleaned == "__MACOSX" || cleaned.startsWith("__MACOSX/")) continue
                rawEntries.add(entry to cleaned)
            }
            if (rawEntries.isEmpty()) return 0

            val fileEntries = rawEntries.filter { !it.first.isDirectory }
            val stripPrefix = if (stripSingleWrapper && fileEntries.isNotEmpty()) {
                val topSegments = fileEntries.map { it.second.substringBefore('/', "") }.toSet()
                if (topSegments.size == 1 && topSegments.first().isNotEmpty() &&
                    fileEntries.all { it.second.contains('/') }
                ) {
                    topSegments.first() + "/"
                } else ""
            } else ""

            val buf = ByteArray(16 * 1024)
            var extracted = 0
            var totalBytes = 0L
            for ((entry, cleaned) in rawEntries) {
                if (totalBytes >= MAX_EXTRACTED_BYTES || extracted >= MAX_ZIP_ENTRIES) break
                val rel = if (stripPrefix.isNotEmpty() && cleaned.startsWith(stripPrefix)) {
                    cleaned.removePrefix(stripPrefix)
                } else cleaned
                if (rel.isEmpty() || rel == "__MACOSX" || rel.startsWith("__MACOSX/")) continue

                runCatching {
                    val outFile = File(targetDir, rel)
                    val outCanonical = outFile.canonicalPath
                    if (!outCanonical.startsWith(canonicalRootWithSep)) return@runCatching
                    if (entry.isDirectory) {
                        if (!outFile.isFile) outFile.mkdirs()
                    } else {
                        if (outFile.isDirectory) return@runCatching
                        val parent = outFile.parentFile
                        if (parent != null) {
                            if (parent.isFile) return@runCatching
                            if (!parent.exists() && !parent.mkdirs()) return@runCatching
                        }
                        zip.getInputStream(entry).use { input ->
                            BufferedOutputStream(outFile.outputStream(), 16 * 1024).use { output ->
                                while (totalBytes < MAX_EXTRACTED_BYTES) {
                                    val read = input.read(buf)
                                    if (read <= 0) break
                                    output.write(buf, 0, read)
                                    totalBytes += read
                                }
                            }
                        }
                        extracted++
                    }
                }
            }
            return extracted
        }
    }

    private fun extractWithZipStream(
        zipFile: File,
        targetDir: File,
        canonicalRootWithSep: String,
        charset: Charset
    ): Int {
        val buf = ByteArray(16 * 1024)
        var extracted = 0
        var entriesSeen = 0
        var totalBytes = 0L
        ZipInputStream(BufferedInputStream(zipFile.inputStream(), 16 * 1024), charset).use { zis ->
            while (entriesSeen < MAX_ZIP_ENTRIES && totalBytes < MAX_EXTRACTED_BYTES) {
                val entry = zis.nextEntry ?: break
                entriesSeen++
                val cleaned = cleanZipEntryPath(entry.name)
                if (cleaned.isNotEmpty() && cleaned != "__MACOSX" && !cleaned.startsWith("__MACOSX/")) {
                    runCatching {
                        val outFile = File(targetDir, cleaned)
                        val outCanonical = outFile.canonicalPath
                        if (outCanonical.startsWith(canonicalRootWithSep)) {
                            if (entry.isDirectory) {
                                if (!outFile.isFile) outFile.mkdirs()
                            } else if (!outFile.isDirectory) {
                                val parent = outFile.parentFile
                                if (parent != null && !parent.isFile && (parent.exists() || parent.mkdirs())) {
                                    BufferedOutputStream(outFile.outputStream(), 16 * 1024).use { output ->
                                        while (totalBytes < MAX_EXTRACTED_BYTES) {
                                            val read = zis.read(buf)
                                            if (read <= 0) break
                                            output.write(buf, 0, read)
                                            totalBytes += read
                                        }
                                    }
                                    extracted++
                                }
                            }
                        }
                    }
                }
                runCatching { zis.closeEntry() }
            }
        }
        return extracted
    }

    suspend fun listAllFolderPaths(projectId: String): List<String> = withContext(Dispatchers.IO) {
        val root = getProjectDir(projectId)
        if (!root.exists()) return@withContext emptyList()
        val folders = ArrayList<String>(64)
        fun walk(dir: File, depth: Int) {
            if (depth > MAX_TREE_DEPTH || folders.size >= 1000) return
            dir.listFiles()?.forEach { f ->
                if (f.isDirectory && f.name !in IGNORED_NAMES && f.name !in HEAVY_SKIP_DIRS) {
                    folders.add(f.relativeTo(root).path.replace(File.separatorChar, '/'))
                    walk(f, depth + 1)
                }
            }
        }
        walk(root, 0)
        folders.sorted()
    }

    suspend fun getFileProperties(
        projectId: String,
        relativePath: String
    ): com.ronide.data.model.FilePropertiesInfo? = withContext(Dispatchers.IO) {
        val target = resolveProjectFile(projectId, relativePath) ?: return@withContext null
        if (!target.exists()) return@withContext null
        var totalSize = 0L
        var count = 0
        var lines = 0
        if (target.isDirectory) {
            fun measure(dir: File, depth: Int) {
                if (depth > MAX_TREE_DEPTH || count > 20_000) return
                dir.listFiles()?.forEach { child ->
                    if (child.name in IGNORED_NAMES) return@forEach
                    count++
                    if (child.isDirectory) {
                        measure(child, depth + 1)
                    } else {
                        totalSize += child.length()
                    }
                }
            }
            measure(target, 0)
        } else {
            totalSize = target.length()
            count = 1
            if (totalSize <= 2_000_000L) {
                lines = runCatching {
                    target.bufferedReader().useLines { seq -> seq.count() }
                }.getOrDefault(0)
            }
        }
        com.ronide.data.model.FilePropertiesInfo(
            relativePath = relativePath,
            absolutePath = target.absolutePath,
            name = target.name,
            isDirectory = target.isDirectory,
            sizeBytes = totalSize,
            itemCount = count,
            lineCount = lines,
            lastModifiedMs = target.lastModified(),
            languageLabel = if (target.isDirectory) "Folder" else CodeLanguage.fromFileName(target.name).displayName
        )
    }

    private fun resolveTargetDirectory(projectId: String, targetFolderPath: String): File? {
        val root = getProjectDir(projectId)
        val clean = sanitizeRelativePath(targetFolderPath)
        val dir = if (clean.isEmpty()) root else File(root, clean)
        if (!dir.canonicalPath.startsWith(root.canonicalPath)) return null
        if (!dir.exists()) dir.mkdirs()
        return if (dir.isDirectory) dir else null
    }

    private fun generateNonCollidingDest(parent: File, originalName: String, isDirectory: Boolean): File {
        val direct = File(parent, originalName)
        if (!direct.exists()) return direct
        val base = if (isDirectory) originalName else originalName.substringBeforeLast('.', originalName)
        val ext = if (!isDirectory && originalName.contains('.')) originalName.substringAfterLast('.') else ""
        var idx = 1
        while (true) {
            val suffix = if (idx == 1) "_copy" else "_copy$idx"
            val candidate = if (ext.isNotEmpty()) "$base$suffix.$ext" else "$base$suffix"
            val f = File(parent, candidate)
            if (!f.exists()) return f
            idx++
        }
    }

    private fun pruneNestedSelectionPaths(paths: List<String>): List<String> {
        val normalized = paths.map { sanitizeRelativePath(it) }.filter { it.isNotEmpty() }.distinct().sortedBy { it.length }
        val result = mutableListOf<String>()
        for (p in normalized) {
            if (result.none { parent -> p.startsWith("$parent/") }) {
                result.add(p)
            }
        }
        return result
    }

    fun pruneNestedPaths(paths: List<String>): List<String> = pruneNestedSelectionPaths(paths)

    suspend fun deleteFileOrFolder(projectId: String, relativePath: String): Boolean = withContext(Dispatchers.IO) {
        val target = resolveProjectFile(projectId, relativePath) ?: return@withContext false
        if (!target.exists() && !isSymbolicLinkCompat(target)) return@withContext false
        deleteEntrySafely(target)
    }

    suspend fun deleteFilesOrFolders(projectId: String, relativePaths: List<String>): Set<String> =
        withContext(Dispatchers.IO) {
            val pruned = pruneNestedSelectionPaths(relativePaths)
            if (pruned.isEmpty()) return@withContext emptySet()
            val deleted = linkedSetOf<String>()
            for (rel in pruned) {
                val target = resolveProjectFile(projectId, rel) ?: continue
                if (!target.exists() && !isSymbolicLinkCompat(target)) continue
                if (deleteEntrySafely(target)) {
                    deleted.add(rel)
                }
            }
            deleted
        }

    private fun isSymbolicLinkCompat(file: File): Boolean = runCatching {
        if (file.parentFile == null) return@runCatching false
        val canonicalParent = file.parentFile!!.canonicalFile
        val canonicalWithName = File(canonicalParent, file.name)
        canonicalWithName.canonicalPath != canonicalWithName.absolutePath
    }.getOrDefault(false)

    private fun deleteEntrySafely(root: File): Boolean = runCatching {
        if (!root.isDirectory || isSymbolicLinkCompat(root)) {
            return@runCatching root.delete()
        }
        // Iterative post-order traversal avoids stack overflow on deeply nested folders
        val stack = ArrayDeque<File>()
        val postOrder = ArrayList<File>()
        stack.addLast(root)
        while (stack.isNotEmpty()) {
            val current = stack.removeLast()
            postOrder.add(current)
            if (current.isDirectory && !isSymbolicLinkCompat(current)) {
                val children = current.listFiles() ?: continue
                for (child in children) {
                    if (child.isDirectory && !isSymbolicLinkCompat(child)) {
                        stack.addLast(child)
                    } else {
                        runCatching { child.delete() }
                    }
                }
            }
        }
        for (i in postOrder.indices.reversed()) {
            runCatching { postOrder[i].delete() }
        }
        !root.exists()
    }.getOrDefault(false)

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
        useRegex: Boolean,
        wholeWord: Boolean = false,
        includeGlob: String = "",
        excludeGlob: String = ""
    ): List<SearchMatch> = withContext(Dispatchers.IO) {
        if (query.isBlank()) return@withContext emptyList()
        val files = listAllRelativeFiles(projectId)
        val regex = buildSearchRegex(query, caseSensitive, useRegex, wholeWord) ?: return@withContext emptyList()
        val includeMatchers = parseGlobPatterns(includeGlob)
        val excludeMatchers = parseGlobPatterns(excludeGlob)

        val matches = mutableListOf<SearchMatch>()
        for (relPath in files) {
            if (!matchesPathFilters(relPath, includeMatchers, excludeMatchers)) continue
            val file = resolveProjectFile(projectId, relPath) ?: continue
            if (file.length() > 512_000) continue
            val lines = runCatching { file.readLines() }.getOrNull() ?: continue
            lines.forEachIndexed { index, line ->
                for (found in regex.findAll(line)) {
                    val rawStart = found.range.first
                    val rawEnd = found.range.last + 1
                    if (rawEnd <= rawStart) continue

                    // Build a readable preview snippet centered around the match so long lines still show the match
                    val leadingTrim = line.indexOfFirst { !it.isWhitespace() }.let { if (it < 0) 0 else it }
                    val windowStart = if (rawStart - leadingTrim <= 80) {
                        leadingTrim
                    } else {
                        (rawStart - 28).coerceAtLeast(leadingTrim)
                    }
                    val windowEnd = (windowStart + 120).coerceAtMost(line.length)
                    val prefixEllipsis = if (windowStart > leadingTrim) "…" else ""
                    val previewText = prefixEllipsis + line.substring(windowStart, windowEnd)
                    val pStart = (rawStart - windowStart + prefixEllipsis.length).coerceIn(0, previewText.length)
                    val pEnd = (rawEnd - windowStart + prefixEllipsis.length).coerceIn(pStart, previewText.length)

                    matches.add(
                        SearchMatch(
                            relativePath = relPath,
                            fileName = file.name,
                            lineNumber = index + 1,
                            lineText = previewText,
                            matchStart = rawStart,
                            matchEnd = rawEnd,
                            previewMatchStart = pStart,
                            previewMatchEnd = pEnd
                        )
                    )
                    if (matches.size >= 500) break
                }
                if (matches.size >= 500) return@forEachIndexed
            }
            if (matches.size >= 500) break
        }
        matches
    }

    suspend fun replaceInProject(
        projectId: String,
        query: String,
        replacement: String,
        caseSensitive: Boolean,
        useRegex: Boolean,
        wholeWord: Boolean = false,
        includeGlob: String = "",
        excludeGlob: String = "",
        preserveCase: Boolean = false
    ): Int = withContext(Dispatchers.IO) {
        if (query.isBlank()) return@withContext 0
        val regex = buildSearchRegex(query, caseSensitive, useRegex, wholeWord) ?: return@withContext 0
        val includeMatchers = parseGlobPatterns(includeGlob)
        val excludeMatchers = parseGlobPatterns(excludeGlob)

        var count = 0
        for (relPath in listAllRelativeFiles(projectId)) {
            if (!matchesPathFilters(relPath, includeMatchers, excludeMatchers)) continue
            val file = resolveProjectFile(projectId, relPath) ?: continue
            if (file.length() > 512_000) continue
            val text = runCatching { file.readText() }.getOrNull() ?: continue
            var fileHits = 0
            val replaced = regex.replace(text) { m ->
                fileHits++
                if (preserveCase) applyPreservedCase(m.value, replacement) else replacement
            }
            if (fileHits > 0) {
                file.writeText(replaced)
                count += fileHits
            }
        }
        count
    }

    private fun buildSearchRegex(
        query: String,
        caseSensitive: Boolean,
        useRegex: Boolean,
        wholeWord: Boolean
    ): Regex? {
        return try {
            val options = if (caseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE)
            val base = if (useRegex) query else Regex.escape(query)
            val pattern = if (wholeWord) "\\b(?:$base)\\b" else base
            Regex(pattern, options)
        } catch (_: Exception) {
            null
        }
    }

    private fun parseGlobPatterns(raw: String): List<Regex> {
        if (raw.isBlank()) return emptyList()
        return raw.split(',', ';')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .mapNotNull { glob ->
                runCatching {
                    val sb = StringBuilder("^")
                    if (!glob.contains('/')) sb.append("(?:.*/)?")
                    var i = 0
                    while (i < glob.length) {
                        when (val c = glob[i]) {
                            '*' -> {
                                if (i + 1 < glob.length && glob[i + 1] == '*') {
                                    sb.append(".*")
                                    i++
                                } else {
                                    sb.append("[^/]*")
                                }
                            }
                            '?' -> sb.append("[^/]")
                            '.', '(', ')', '+', '|', '^', '$', '@', '%', '[', ']', '{', '}', '\\' -> {
                                sb.append('\\').append(c)
                            }
                            else -> sb.append(c)
                        }
                        i++
                    }
                    sb.append("$")
                    Regex(sb.toString(), RegexOption.IGNORE_CASE)
                }.getOrNull()
            }
    }

    private fun matchesPathFilters(
        relPath: String,
        includeMatchers: List<Regex>,
        excludeMatchers: List<Regex>
    ): Boolean {
        if (includeMatchers.isNotEmpty() && includeMatchers.none { it.matches(relPath) }) {
            return false
        }
        if (excludeMatchers.isNotEmpty() && excludeMatchers.any { it.matches(relPath) }) {
            return false
        }
        return true
    }

    private fun applyPreservedCase(matched: String, replacement: String): String {
        if (matched.isEmpty() || replacement.isEmpty()) return replacement
        return when {
            matched.all { !it.isLetter() || it.isUpperCase() } && matched.any { it.isLetter() } -> replacement.uppercase()
            matched.all { !it.isLetter() || it.isLowerCase() } && matched.any { it.isLetter() } -> replacement.lowercase()
            matched.first().isUpperCase() -> replacement.replaceFirstChar { it.uppercase() }
            else -> replacement
        }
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

    suspend fun importProjectZip(uri: Uri): Result<ProjectInfo> = withContext(Dispatchers.IO) {
        var tempZip: File? = null
        var projectDir: File? = null
        try {
            val rawName = resolveUriFileName(uri).orEmpty()
            val zipName = rawName.replace(Regex("\\.zip$", RegexOption.IGNORE_CASE), "").trim().ifBlank { "Imported ZIP" }

            // Stage URI stream into cacheDir so ZipFile can read the Central Directory reliably
            val staged = File.createTempFile("ronide_import_", ".zip", context.cacheDir)
            tempZip = staged
            val rawStream = context.contentResolver.openInputStream(uri)
                ?: return@withContext Result.failure(IllegalStateException("Could not open selected ZIP file"))
            var copiedBytes = 0L
            val buf = ByteArray(16 * 1024)
            rawStream.use { input ->
                BufferedOutputStream(staged.outputStream(), 16 * 1024).use { output ->
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        copiedBytes += read
                        if (copiedBytes > MAX_IMPORT_ZIP_BYTES) {
                            return@withContext Result.failure(
                                IllegalStateException("ZIP archive is too large (max ${MAX_IMPORT_ZIP_BYTES / (1024 * 1024)} MB)")
                            )
                        }
                        output.write(buf, 0, read)
                    }
                }
            }
            if (copiedBytes == 0L) {
                return@withContext Result.failure(IllegalStateException("Selected ZIP file is empty"))
            }

            // Pick a writable destination directory, falling back to internal storage if needed
            val primaryRoot = projectsRoot
            val primaryId = generateUniqueFolderId(zipName, primaryRoot)
            val primaryDir = File(primaryRoot, primaryId)
            val targetDir = if (runCatching { (primaryDir.exists() || primaryDir.mkdirs()) && primaryDir.isDirectory && primaryDir.canWrite() }.getOrDefault(false)) {
                primaryDir
            } else {
                val fallbackRoot = legacyProjectsRoot.apply { if (!exists()) mkdirs() }
                val fallbackId = generateUniqueFolderId(zipName, fallbackRoot)
                File(fallbackRoot, fallbackId).apply { mkdirs() }
            }
            projectDir = targetDir

            val extractedCount = extractZipFileSafely(
                zipFile = staged,
                targetDir = targetDir,
                stripSingleWrapper = true
            )
            if (extractedCount == 0) {
                targetDir.deleteRecursively()
                return@withContext Result.failure(IllegalStateException("No valid files found in ZIP archive (file may be corrupted or encrypted)"))
            }

            writeProjectMeta(targetDir, zipName, "ZIP")
            Result.success(buildProjectInfo(targetDir))
        } catch (t: Throwable) {
            projectDir?.let { runCatching { it.deleteRecursively() } }
            Result.failure(
                if (t is OutOfMemoryError) IllegalStateException("ZIP archive ran out of memory while extracting")
                else IllegalStateException(t.message?.takeIf { it.isNotBlank() } ?: "Failed to import ZIP archive", t)
            )
        } finally {
            tempZip?.let { runCatching { it.delete() } }
        }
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

    fun getProjectInfo(projectId: String): ProjectInfo? {
        val dir = getProjectDir(projectId)
        if (!dir.exists() || !dir.isDirectory) return null
        return buildProjectInfo(
            dir = dir,
            idOverride = projectId,
            isExternal = isExternalProject(projectId)
        )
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
        val realGitDir = File(dir, GIT_DIR)
        val legacyGitDir = File(dir, LEGACY_GIT_DIR)
        val headFile = File(realGitDir, "HEAD")
        val objectsDir = File(realGitDir, "objects")
        val configFile = File(realGitDir, "config")
        val ronideHeadJson = File(realGitDir, "ronide/HEAD.json").takeIf { it.isFile }
            ?: File(realGitDir, "HEAD.json").takeIf { it.isFile }
            ?: File(legacyGitDir, "HEAD.json").takeIf { it.isFile }

        var branch = "main"
        var remote = ""
        if (headFile.isFile) {
            runCatching {
                val raw = headFile.readText().trim()
                if (raw.startsWith("ref: refs/heads/")) {
                    branch = raw.removePrefix("ref: refs/heads/").trim().ifBlank { "main" }
                } else if (raw.length >= 7) {
                    branch = "HEAD@${raw.take(7)}"
                }
            }
        }
        if (configFile.isFile) {
            runCatching {
                var inOrigin = false
                for (rawLine in configFile.readLines()) {
                    val line = rawLine.trim()
                    if (line.startsWith("[")) {
                        inOrigin = line.equals("[remote \"origin\"]", ignoreCase = true)
                        continue
                    }
                    if (inOrigin && line.startsWith("url", ignoreCase = true) && line.contains("=")) {
                        remote = line.substringAfter("=").trim()
                        break
                    }
                }
            }
        }
        if (ronideHeadJson != null) {
            runCatching {
                val json = JSONObject(ronideHeadJson.readText())
                if (remote.isBlank()) remote = json.optString("remoteUrl", "")
                if (!headFile.isFile) branch = json.optString("branch", branch).ifBlank { branch }
            }
        }
        val hasValidGit = (headFile.isFile && objectsDir.isDirectory) || ronideHeadJson != null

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
            hasGit = hasValidGit,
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

    private fun generateUniqueFolderId(name: String, root: File = projectsRoot): String {
        val slug = name.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').ifEmpty { "project" }
        var candidate = slug
        var idx = 1
        while (File(root, candidate).exists()) {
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
