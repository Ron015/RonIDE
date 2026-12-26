package com.ronide.data.git

import com.ronide.data.model.DiffLine
import com.ronide.data.model.DiffLineType
import com.ronide.data.model.GitCommit
import com.ronide.data.model.GitFileChange
import com.ronide.data.model.GitFileStatus
import com.ronide.data.model.GitRepoState
import com.ronide.data.model.GitStashEntry
import com.ronide.data.model.LocalCommitFileDiff
import com.ronide.data.repository.ProjectFileRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.zip.ZipFile

enum class CloneStage {
    CONNECTING,
    DOWNLOADING,
    EXTRACTING,
    FINALIZING,
    COMPLETED,
    FAILED
}

data class CloneProgressUpdate(
    val stage: CloneStage,
    val stageLabel: String,
    val percent: Int,
    val indeterminate: Boolean = false,
    val bytesDownloaded: Long = 0L,
    val totalBytes: Long = -1L,
    val extractedFiles: Int = 0,
    val totalFiles: Int = 0,
    val currentFile: String = ""
)

data class CloneResult(
    val projectId: String,
    val repoName: String,
    val branch: String,
    val fileCount: Int
)

class GitEngine(
    private val fileRepo: ProjectFileRepository,
    val apiClient: GitHubApiClient = GitHubApiClient()
) {

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(25, TimeUnit.SECONDS)
            .readTimeout(90, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .build()
    }

    private val noRedirectClient: OkHttpClient by lazy {
        httpClient.newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }

    private fun gitRootDir(projectId: String): File =
        File(fileRepo.getProjectDir(projectId), ProjectFileRepository.GIT_DIR)

    private fun gitDir(projectId: String): File =
        File(gitRootDir(projectId), "ronide")

    private fun headFile(projectId: String): File = File(gitDir(projectId), "HEAD.json")
    private fun commitsFile(projectId: String): File = File(gitDir(projectId), "commits.json")
    private fun branchesFile(projectId: String): File = File(gitDir(projectId), "branches.json")
    private fun stagedFile(projectId: String): File = File(gitDir(projectId), "staged.json")
    private fun stashesFile(projectId: String): File = File(gitDir(projectId), "stashes.json")
    private fun stashTreeFile(projectId: String, stashId: String): File =
        File(File(gitDir(projectId), "stashes").apply { mkdirs() }, "$stashId.json")

    private fun snapshotDir(projectId: String, commitHash: String): File =
        File(File(gitDir(projectId), "snapshots"), commitHash)

    private fun migrateLegacyGitIfNeeded(projectId: String) {
        val projectDir = fileRepo.getProjectDir(projectId)
        val ronideDir = gitDir(projectId)
        val targetHead = headFile(projectId)

        // 1. Migrate legacy .spck_git -> .git/ronide
        val legacyDir = File(projectDir, ProjectFileRepository.LEGACY_GIT_DIR)
        if (!targetHead.exists() && legacyDir.exists() && legacyDir.isDirectory) {
            runCatching {
                ronideDir.mkdirs()
                legacyDir.copyRecursively(ronideDir, overwrite = false)
                legacyDir.deleteRecursively()
            }
        }

        // 2. If official .git exists from an external Git client without RonIDE metadata, seed it from .git/HEAD & .git/config
        val gRoot = gitRootDir(projectId)
        if (!targetHead.exists() && gRoot.exists() && gRoot.isDirectory) {
            val stdHead = File(gRoot, "HEAD")
            val stdConfig = File(gRoot, "config")
            if (stdHead.exists() || stdConfig.exists()) {
                runCatching {
                    val branch = if (stdHead.exists()) {
                        val raw = stdHead.readText().trim()
                        if (raw.startsWith("ref: refs/heads/")) raw.removePrefix("ref: refs/heads/").trim()
                        else "main"
                    } else "main"
                    val remoteUrl = parseOriginUrlFromGitConfig(stdConfig)
                    ronideDir.mkdirs()
                    File(ronideDir, "snapshots").mkdirs()
                    targetHead.writeText(
                        JSONObject().apply {
                            put("branch", branch.ifBlank { "main" })
                            put("remoteUrl", remoteUrl)
                            put("lastSyncedRemoteSha", "")
                            put("lastPushedCommitHash", "")
                        }.toString()
                    )
                    if (!branchesFile(projectId).exists()) {
                        branchesFile(projectId).writeText(JSONObject().apply { put(branch.ifBlank { "main" }, "") }.toString())
                    }
                    if (!commitsFile(projectId).exists()) commitsFile(projectId).writeText("[]")
                    if (!stagedFile(projectId).exists()) stagedFile(projectId).writeText("[]")
                    if (!stashesFile(projectId).exists()) stashesFile(projectId).writeText("[]")
                }
            }
        }
    }

    private fun parseOriginUrlFromGitConfig(configFile: File): String {
        if (!configFile.exists()) return ""
        return runCatching {
            var inOrigin = false
            for (rawLine in configFile.readLines()) {
                val line = rawLine.trim()
                if (line.startsWith("[")) {
                    inOrigin = line.equals("[remote \"origin\"]", ignoreCase = true)
                    continue
                }
                if (inOrigin && line.startsWith("url", ignoreCase = true) && line.contains("=")) {
                    return@runCatching line.substringAfter("=").trim()
                }
            }
            ""
        }.getOrDefault("")
    }

    private fun computeAheadCount(
        headCommitHash: String,
        lastPushedCommitHash: String,
        commits: List<GitCommit>,
        currentBranch: String
    ): Int {
        if (headCommitHash.isBlank()) return 0
        if (headCommitHash == lastPushedCommitHash) return 0
        val byHash = commits.associateBy { it.hash }
        var count = 0
        var cursor = headCommitHash
        val visited = HashSet<String>()
        while (cursor.isNotBlank() && cursor != lastPushedCommitHash && visited.add(cursor)) {
            count++
            val c = byHash[cursor] ?: break
            cursor = c.parentHash
        }
        if (count == 0 && commits.any { it.branch == currentBranch }) return 1
        return count
    }

    suspend fun loadRepoState(projectId: String): GitRepoState = withContext(Dispatchers.IO) {
        migrateLegacyGitIfNeeded(projectId)
        val gDir = gitDir(projectId)
        if (!gDir.exists() || !headFile(projectId).exists()) {
            return@withContext GitRepoState(isInitialized = false)
        }

        val headJson = runCatching { JSONObject(headFile(projectId).readText()) }.getOrNull()
            ?: return@withContext GitRepoState(isInitialized = false)
        val currentBranch = headJson.optString("branch", "main").ifBlank { "main" }
        var remoteUrl = headJson.optString("remoteUrl", "")
        if (remoteUrl.isBlank()) {
            val discovered = parseOriginUrlFromGitConfig(File(gitRootDir(projectId), "config"))
            if (discovered.isNotBlank()) {
                remoteUrl = discovered
                headJson.put("remoteUrl", discovered)
                runCatching { headFile(projectId).writeText(headJson.toString()) }
            }
        }
        val lastSyncedSha = headJson.optString("lastSyncedRemoteSha", "")
        val lastPushedCommitHash = headJson.optString("lastPushedCommitHash", "")

        val branchesJson = if (branchesFile(projectId).exists()) {
            runCatching { JSONObject(branchesFile(projectId).readText()) }.getOrDefault(JSONObject())
        } else JSONObject().apply { put(currentBranch, "") }

        val branchNames = branchesJson.keys().asSequence().toList().sorted()
        val headCommitHash = branchesJson.optString(currentBranch, "")

        val stagedPaths = readStagedSet(projectId)
        val commits = readCommits(projectId)
        val stashes = readStashes(projectId)
        val changes = computeChanges(projectId, headCommitHash, stagedPaths)
        val aheadCount = computeAheadCount(headCommitHash, lastPushedCommitHash, commits, currentBranch)

        GitRepoState(
            isInitialized = true,
            currentBranch = currentBranch,
            branches = branchNames.ifEmpty { listOf(currentBranch) },
            remoteUrl = remoteUrl,
            lastSyncedRemoteSha = lastSyncedSha,
            aheadCount = aheadCount,
            hasUnpushedCommits = aheadCount > 0,
            changes = changes,
            commits = commits,
            stashes = stashes
        )
    }

    suspend fun initRepo(projectId: String, remoteUrl: String = ""): GitRepoState = withContext(Dispatchers.IO) {
        val gDir = gitDir(projectId)
        gDir.mkdirs()
        File(gDir, "snapshots").mkdirs()

        val headJson = JSONObject().apply {
            put("branch", "main")
            put("remoteUrl", remoteUrl.trim())
            put("lastSyncedRemoteSha", "")
            put("lastPushedCommitHash", "")
        }
        headFile(projectId).writeText(headJson.toString())

        if (!branchesFile(projectId).exists()) {
            branchesFile(projectId).writeText(JSONObject().apply { put("main", "") }.toString())
        }
        if (!commitsFile(projectId).exists()) commitsFile(projectId).writeText("[]")
        if (!stagedFile(projectId).exists()) stagedFile(projectId).writeText("[]")
        if (!stashesFile(projectId).exists()) stashesFile(projectId).writeText("[]")
        loadRepoState(projectId)
    }

    suspend fun setRemoteUrl(projectId: String, remoteUrl: String, remoteSha: String? = null): GitRepoState =
        withContext(Dispatchers.IO) {
            val trimmed = remoteUrl.trim()
            if (!headFile(projectId).exists()) initRepo(projectId, trimmed)
            val headJson = JSONObject(headFile(projectId).readText())
            val previousUrl = headJson.optString("remoteUrl", "")
            headJson.put("remoteUrl", trimmed)
            if (remoteSha != null) {
                headJson.put("lastSyncedRemoteSha", remoteSha)
            } else if (!previousUrl.equals(trimmed, ignoreCase = true)) {
                headJson.put("lastSyncedRemoteSha", "")
                headJson.put("lastPushedCommitHash", "")
            }
            headFile(projectId).writeText(headJson.toString())
            loadRepoState(projectId)
        }

    private fun saveLastSyncedState(projectId: String, sha: String?, pushedCommitHash: String?) {
        if (!headFile(projectId).exists()) return
        val headJson = JSONObject(headFile(projectId).readText())
        if (sha != null && sha.isNotBlank()) {
            headJson.put("lastSyncedRemoteSha", sha)
        }
        if (pushedCommitHash != null) {
            headJson.put("lastPushedCommitHash", pushedCommitHash)
        }
        headFile(projectId).writeText(headJson.toString())
    }

    private fun currentHeadCommitHash(projectId: String): String {
        if (!headFile(projectId).exists() || !branchesFile(projectId).exists()) return ""
        return runCatching {
            val branch = JSONObject(headFile(projectId).readText()).optString("branch", "main")
            JSONObject(branchesFile(projectId).readText()).optString(branch, "")
        }.getOrDefault("")
    }

    private fun readLastPushedCommitHash(projectId: String): String {
        if (!headFile(projectId).exists()) return ""
        return runCatching {
            JSONObject(headFile(projectId).readText()).optString("lastPushedCommitHash", "")
        }.getOrDefault("")
    }

    suspend fun toggleStage(projectId: String, relativePath: String): GitRepoState = withContext(Dispatchers.IO) {
        val staged = readStagedSet(projectId).toMutableSet()
        if (relativePath in staged) staged.remove(relativePath) else staged.add(relativePath)
        writeStagedSet(projectId, staged)
        loadRepoState(projectId)
    }

    suspend fun stageAll(projectId: String, stage: Boolean): GitRepoState = withContext(Dispatchers.IO) {
        val currentState = loadRepoState(projectId)
        val staged = if (stage) currentState.changes.map { it.relativePath }.toSet() else emptySet()
        writeStagedSet(projectId, staged)
        loadRepoState(projectId)
    }

    suspend fun discardChange(projectId: String, change: GitFileChange): GitRepoState = withContext(Dispatchers.IO) {
        when (change.status) {
            GitFileStatus.ADDED -> fileRepo.deleteFileOrFolder(projectId, change.relativePath)
            GitFileStatus.MODIFIED, GitFileStatus.DELETED -> fileRepo.writeFile(projectId, change.relativePath, change.oldContent)
        }
        val staged = readStagedSet(projectId).toMutableSet()
        staged.remove(change.relativePath)
        writeStagedSet(projectId, staged)
        loadRepoState(projectId)
    }

    suspend fun commit(
        projectId: String,
        message: String,
        authorName: String
    ): Result<GitRepoState> = withContext(Dispatchers.IO) {
        val trimmed = message.trim()
        if (trimmed.isEmpty()) return@withContext Result.failure(IllegalArgumentException("Commit message cannot be empty"))

        val state = loadRepoState(projectId)
        if (!state.isInitialized) return@withContext Result.failure(IllegalStateException("Repository not initialized"))

        val toCommit = state.changes.filter { it.isStaged }.ifEmpty { state.changes }
        if (toCommit.isEmpty()) return@withContext Result.failure(IllegalStateException("No changes to commit"))

        val branchesJson = JSONObject(branchesFile(projectId).readText())
        val parentHash = branchesJson.optString(state.currentBranch, "")
        val baseSnapshot = readSnapshotMap(projectId, parentHash).toMutableMap()

        for (change in toCommit) {
            when (change.status) {
                GitFileStatus.DELETED -> baseSnapshot.remove(change.relativePath)
                GitFileStatus.ADDED, GitFileStatus.MODIFIED -> baseSnapshot[change.relativePath] = change.newContent
            }
        }

        val timestamp = System.currentTimeMillis()
        val hash = sha1Short("$parentHash|$trimmed|$authorName|$timestamp|${baseSnapshot.size}")
        writeSnapshotMap(projectId, hash, baseSnapshot)

        branchesJson.put(state.currentBranch, hash)
        branchesFile(projectId).writeText(branchesJson.toString())

        val commit = GitCommit(
            hash = hash,
            message = trimmed,
            author = authorName.ifBlank { "Developer" },
            timestamp = timestamp,
            branch = state.currentBranch,
            changedFilesCount = toCommit.size,
            parentHash = parentHash
        )
        val commits = readCommits(projectId).toMutableList()
        commits.add(0, commit)
        writeCommits(projectId, commits)
        writeStagedSet(projectId, emptySet())

        Result.success(loadRepoState(projectId))
    }

    suspend fun getCommitFileDiffs(projectId: String, commit: GitCommit): List<LocalCommitFileDiff> =
        withContext(Dispatchers.IO) {
            val parentMap = readSnapshotMap(projectId, commit.parentHash)
            val commitMap = readSnapshotMap(projectId, commit.hash)
            val allPaths = (parentMap.keys + commitMap.keys).sorted()
            buildList {
                for (path in allPaths) {
                    val oldVal = parentMap[path]
                    val newVal = commitMap[path]
                    when {
                        oldVal == null && newVal != null -> add(LocalCommitFileDiff(path, GitFileStatus.ADDED, "", newVal))
                        oldVal != null && newVal == null -> add(LocalCommitFileDiff(path, GitFileStatus.DELETED, oldVal, ""))
                        oldVal != null && newVal != null && oldVal != newVal -> add(LocalCommitFileDiff(path, GitFileStatus.MODIFIED, oldVal, newVal))
                    }
                }
            }
        }

    suspend fun resetToCommit(projectId: String, targetHash: String, hard: Boolean): Result<GitRepoState> =
        withContext(Dispatchers.IO) {
            val targetMap = readSnapshotMap(projectId, targetHash)
            if (targetMap.isEmpty() && !File(snapshotDir(projectId, targetHash), "tree.json").exists()) {
                return@withContext Result.failure(IllegalArgumentException("Commit snapshot not found"))
            }
            val headJson = JSONObject(headFile(projectId).readText())
            val currentBranch = headJson.optString("branch", "main")
            val branchesJson = JSONObject(branchesFile(projectId).readText())
            branchesJson.put(currentBranch, targetHash)
            branchesFile(projectId).writeText(branchesJson.toString())

            if (hard) {
                applySnapshotToWorkingTree(projectId, targetMap)
            }
            writeStagedSet(projectId, emptySet())
            Result.success(loadRepoState(projectId))
        }

    suspend fun revertCommit(projectId: String, commit: GitCommit, authorName: String): Result<GitRepoState> =
        withContext(Dispatchers.IO) {
            val diffs = getCommitFileDiffs(projectId, commit)
            if (diffs.isEmpty()) {
                return@withContext Result.failure(IllegalStateException("Nothing to revert in ${commit.hash}"))
            }
            for (d in diffs) {
                when (d.status) {
                    GitFileStatus.ADDED -> fileRepo.deleteFileOrFolder(projectId, d.relativePath)
                    GitFileStatus.MODIFIED, GitFileStatus.DELETED -> fileRepo.writeFile(projectId, d.relativePath, d.oldContent)
                }
            }
            commit(projectId, "Revert \"${commit.message}\" (${commit.hash})", authorName)
        }

    // Local Stash
    suspend fun stashSave(projectId: String, message: String): Result<GitRepoState> = withContext(Dispatchers.IO) {
        val state = loadRepoState(projectId)
        if (!state.isInitialized) return@withContext Result.failure(IllegalStateException("Git not initialized"))
        if (state.changes.isEmpty()) return@withContext Result.failure(IllegalStateException("No uncommitted changes to stash"))

        val workingFiles = fileRepo.listAllRelativeFiles(projectId).associateWith { fileRepo.readFile(projectId, it) }
        val stashId = UUID.randomUUID().toString().take(8)
        val treeJson = JSONObject().apply { workingFiles.forEach { (k, v) -> put(k, v) } }
        stashTreeFile(projectId, stashId).writeText(treeJson.toString())

        val entry = GitStashEntry(
            id = stashId,
            message = message.trim().ifEmpty { "WIP on ${state.currentBranch}" },
            branch = state.currentBranch,
            timestamp = System.currentTimeMillis(),
            fileCount = state.changes.size
        )
        val stashes = readStashes(projectId).toMutableList()
        stashes.add(0, entry)
        writeStashes(projectId, stashes)

        val branchesJson = JSONObject(branchesFile(projectId).readText())
        val headHash = branchesJson.optString(state.currentBranch, "")
        if (headHash.isNotEmpty()) {
            applySnapshotToWorkingTree(projectId, readSnapshotMap(projectId, headHash))
        }
        writeStagedSet(projectId, emptySet())
        Result.success(loadRepoState(projectId))
    }

    suspend fun stashPop(projectId: String, stashId: String): Result<GitRepoState> = withContext(Dispatchers.IO) {
        val treeFile = stashTreeFile(projectId, stashId)
        if (!treeFile.exists()) return@withContext Result.failure(IllegalArgumentException("Stash not found"))
        val json = JSONObject(treeFile.readText())
        val map = linkedMapOf<String, String>()
        json.keys().forEach { key -> map[key] = json.optString(key, "") }
        applySnapshotToWorkingTree(projectId, map)
        treeFile.delete()
        val remaining = readStashes(projectId).filterNot { it.id == stashId }
        writeStashes(projectId, remaining)
        Result.success(loadRepoState(projectId))
    }

    suspend fun stashDrop(projectId: String, stashId: String): GitRepoState = withContext(Dispatchers.IO) {
        stashTreeFile(projectId, stashId).delete()
        val remaining = readStashes(projectId).filterNot { it.id == stashId }
        writeStashes(projectId, remaining)
        loadRepoState(projectId)
    }

    suspend fun createBranch(projectId: String, branchName: String, switchImmediately: Boolean = true): Result<GitRepoState> =
        withContext(Dispatchers.IO) {
            val clean = branchName.trim().replace(" ", "-")
            if (clean.isEmpty()) return@withContext Result.failure(IllegalArgumentException("Branch name is required"))
            val headJson = JSONObject(headFile(projectId).readText())
            val currentBranch = headJson.optString("branch", "main")
            val branchesJson = JSONObject(branchesFile(projectId).readText())
            if (branchesJson.has(clean)) {
                return@withContext Result.failure(IllegalArgumentException("Branch '$clean' already exists"))
            }
            val currentHash = branchesJson.optString(currentBranch, "")
            branchesJson.put(clean, currentHash)
            branchesFile(projectId).writeText(branchesJson.toString())
            if (switchImmediately) {
                headJson.put("branch", clean)
                headFile(projectId).writeText(headJson.toString())
            }
            Result.success(loadRepoState(projectId))
        }

    suspend fun checkoutBranch(projectId: String, targetBranch: String): Result<GitRepoState> = withContext(Dispatchers.IO) {
        val branchesJson = JSONObject(branchesFile(projectId).readText())
        if (!branchesJson.has(targetBranch)) {
            return@withContext Result.failure(IllegalArgumentException("Branch not found"))
        }
        val targetHash = branchesJson.optString(targetBranch, "")
        if (targetHash.isNotEmpty()) {
            applySnapshotToWorkingTree(projectId, readSnapshotMap(projectId, targetHash))
        }
        val headJson = JSONObject(headFile(projectId).readText())
        headJson.put("branch", targetBranch)
        headFile(projectId).writeText(headJson.toString())
        writeStagedSet(projectId, emptySet())
        Result.success(loadRepoState(projectId))
    }

    suspend fun mergeBranch(projectId: String, sourceBranch: String, authorName: String): Result<GitRepoState> =
        withContext(Dispatchers.IO) {
            val headJson = JSONObject(headFile(projectId).readText())
            val currentBranch = headJson.optString("branch", "main")
            if (sourceBranch == currentBranch) {
                return@withContext Result.failure(IllegalArgumentException("Cannot merge a branch into itself"))
            }
            val branchesJson = JSONObject(branchesFile(projectId).readText())
            val sourceHash = branchesJson.optString(sourceBranch, "")
            if (sourceHash.isEmpty()) {
                return@withContext Result.failure(IllegalStateException("Source branch has no commits"))
            }
            val sourceFiles = readSnapshotMap(projectId, sourceHash)
            for ((path, content) in sourceFiles) {
                fileRepo.writeFile(projectId, path, content)
            }
            commit(projectId, "Merge branch '$sourceBranch' into $currentBranch", authorName)
        }

    suspend fun deleteBranch(projectId: String, targetBranch: String): Result<GitRepoState> = withContext(Dispatchers.IO) {
        val headJson = JSONObject(headFile(projectId).readText())
        val currentBranch = headJson.optString("branch", "main")
        if (targetBranch == currentBranch) {
            return@withContext Result.failure(IllegalArgumentException("Cannot delete the currently checked out branch"))
        }
        val branchesJson = JSONObject(branchesFile(projectId).readText())
        if (!branchesJson.has(targetBranch)) {
            return@withContext Result.failure(IllegalArgumentException("Branch '$targetBranch' not found"))
        }
        branchesJson.remove(targetBranch)
        branchesFile(projectId).writeText(branchesJson.toString())
        Result.success(loadRepoState(projectId))
    }

    suspend fun checkoutRemoteBranch(
        projectId: String,
        remoteBranch: String,
        token: String,
        authorName: String
    ): Result<GitRepoState> = withContext(Dispatchers.IO) {
        val clean = remoteBranch.trim()
        if (clean.isEmpty()) return@withContext Result.failure(IllegalArgumentException("Branch name is required"))
        if (!headFile(projectId).exists()) initRepo(projectId)
        val branchesJson = JSONObject(branchesFile(projectId).readText())
        val headJson = JSONObject(headFile(projectId).readText())
        if (!branchesJson.has(clean)) {
            val currentBranch = headJson.optString("branch", "main")
            val currentHash = branchesJson.optString(currentBranch, "")
            branchesJson.put(clean, currentHash)
            branchesFile(projectId).writeText(branchesJson.toString())
        }
        headJson.put("branch", clean)
        headJson.put("lastSyncedRemoteSha", "")
        headFile(projectId).writeText(headJson.toString())
        writeStagedSet(projectId, emptySet())
        pullFromRemote(projectId, token, authorName, fastForwardOnly = false)
    }

    suspend fun cloneRemoteRepository(
        repoUrl: String,
        branch: String,
        token: String,
        authorName: String,
        onProgress: (CloneProgressUpdate) -> Unit = {}
    ): Result<CloneResult> = withContext(Dispatchers.IO) {
        var tempZip: File? = null
        var createdProjectId: String? = null
        try {
            currentCoroutineContext().ensureActive()
            val parsed = GitHubApiClient.parseOwnerRepo(repoUrl)
                ?: return@withContext Result.failure(
                    IllegalArgumentException("Enter a valid GitHub URL (e.g. https://github.com/owner/repo)")
                )
            val (owner, repo) = parsed

            onProgress(
                CloneProgressUpdate(
                    stage = CloneStage.CONNECTING,
                    stageLabel = "Connecting to $owner/$repo...",
                    percent = 2,
                    indeterminate = true
                )
            )

            val requestedBranch = branch.trim()
            val targetBranch = requestedBranch.ifEmpty {
                fetchGitHubDefaultBranch(owner, repo, token) ?: "main"
            }
            currentCoroutineContext().ensureActive()

            val remoteHeadSha = runCatching {
                apiClient.fetchBranchHeadSha(owner, repo, targetBranch, token).orEmpty()
            }.getOrDefault("")

            val cacheDir = fileRepo.getTempCacheDir()
            tempZip = File.createTempFile("clone_${repo.take(24)}_", ".zip", cacheDir)

            onProgress(
                CloneProgressUpdate(
                    stage = CloneStage.DOWNLOADING,
                    stageLabel = "Downloading archive ($targetBranch)...",
                    percent = 6,
                    indeterminate = true
                )
            )

            val resolvedBranch = downloadGitHubArchiveWithFallback(
                owner = owner,
                repo = repo,
                preferredBranch = targetBranch,
                allowMasterFallback = requestedBranch.isEmpty() && targetBranch == "main",
                token = token,
                destFile = tempZip
            ) { downloadedBytes, totalBytes ->
                val pct = if (totalBytes > 0L) {
                    (6 + ((downloadedBytes.toDouble() / totalBytes.toDouble()) * 44.0).toInt()).coerceIn(6, 50)
                } else {
                    // Smooth logarithmic estimate when server uses chunked encoding without Content-Length
                    val mb = downloadedBytes / (1024.0 * 1024.0)
                    (8 + (40.0 * (1.0 - kotlin.math.exp(-mb / 4.0))).toInt()).coerceIn(8, 48)
                }
                onProgress(
                    CloneProgressUpdate(
                        stage = CloneStage.DOWNLOADING,
                        stageLabel = "Downloading archive...",
                        percent = pct,
                        indeterminate = false,
                        bytesDownloaded = downloadedBytes,
                        totalBytes = totalBytes
                    )
                )
            }

            currentCoroutineContext().ensureActive()

            val project = fileRepo.createEmptyProject(name = repo, badge = "GIT")
            createdProjectId = project.id
            val projectDir = fileRepo.getProjectDir(project.id)

            onProgress(
                CloneProgressUpdate(
                    stage = CloneStage.EXTRACTING,
                    stageLabel = "Inspecting archive...",
                    percent = 52,
                    indeterminate = false
                )
            )

            val extractedCount = extractGitHubZipArchive(
                zipFile = tempZip,
                targetDir = projectDir,
                checkActive = {
                    if (Thread.currentThread().isInterrupted) throw CancellationException("Clone cancelled")
                },
                onFileProgress = { extracted, total, relPath ->
                    val pct = if (total > 0) {
                        (52 + ((extracted.toDouble() / total.toDouble()) * 40.0).toInt()).coerceIn(52, 92)
                    } else 70
                    onProgress(
                        CloneProgressUpdate(
                            stage = CloneStage.EXTRACTING,
                            stageLabel = "Extracting files...",
                            percent = pct,
                            indeterminate = false,
                            extractedFiles = extracted,
                            totalFiles = total,
                            currentFile = relPath
                        )
                    )
                }
            )

            if (extractedCount == 0) {
                fileRepo.deleteProject(project.id)
                createdProjectId = null
                return@withContext Result.failure(
                    IllegalStateException("Repository archive was empty for $owner/$repo ($resolvedBranch)")
                )
            }

            currentCoroutineContext().ensureActive()
            onProgress(
                CloneProgressUpdate(
                    stage = CloneStage.FINALIZING,
                    stageLabel = "Initializing Git metadata ($extractedCount files)...",
                    percent = 95,
                    indeterminate = false,
                    extractedFiles = extractedCount,
                    totalFiles = extractedCount
                )
            )

            initRepo(project.id, repoUrl.trim())
            branchesFile(project.id).writeText(JSONObject().apply { put(resolvedBranch, "") }.toString())
            headFile(project.id).writeText(
                JSONObject().apply {
                    put("branch", resolvedBranch)
                    put("remoteUrl", repoUrl.trim())
                    put("lastSyncedRemoteSha", remoteHeadSha)
                    put("lastPushedCommitHash", "")
                }.toString()
            )
            // Initial text-file commit snapshot (ignore if repo contains only binary files)
            runCatching { commit(project.id, "Clone $owner/$repo ($resolvedBranch)", authorName) }
            saveLastSyncedState(project.id, remoteHeadSha, currentHeadCommitHash(project.id))

            onProgress(
                CloneProgressUpdate(
                    stage = CloneStage.COMPLETED,
                    stageLabel = "Cloned $extractedCount files!",
                    percent = 100,
                    indeterminate = false,
                    extractedFiles = extractedCount,
                    totalFiles = extractedCount
                )
            )

            Result.success(
                CloneResult(
                    projectId = project.id,
                    repoName = repo,
                    branch = resolvedBranch,
                    fileCount = extractedCount
                )
            )
        } catch (ce: CancellationException) {
            createdProjectId?.let { runCatching { fileRepo.deleteProject(it) } }
            throw ce
        } catch (e: Exception) {
            createdProjectId?.let { runCatching { fileRepo.deleteProject(it) } }
            Result.failure(e)
        } finally {
            runCatching { tempZip?.delete() }
        }
    }

    suspend fun pullFromRemote(
        projectId: String,
        token: String,
        authorName: String,
        fastForwardOnly: Boolean = false,
        onProgress: (Float?, String) -> Unit = { _, _ -> }
    ): Result<GitRepoState> = withContext(Dispatchers.IO) {
        var tempZip: File? = null
        try {
            onProgress(null, "Connecting to remote...")
            val state = loadRepoState(projectId)
            val parsed = GitHubApiClient.parseOwnerRepo(state.remoteUrl)
                ?: return@withContext Result.failure(IllegalArgumentException("Configure a GitHub remote URL first"))
            val (owner, repo) = parsed
            val branch = state.currentBranch

            if (fastForwardOnly && state.changes.isNotEmpty()) {
                return@withContext Result.failure(
                    IllegalStateException("Fast-Forward aborted: working tree has ${state.changes.size} uncommitted change(s). Commit or Stash first.")
                )
            }

            val remoteHeadSha = runCatching {
                apiClient.fetchBranchHeadSha(owner, repo, branch, token).orEmpty()
            }.getOrDefault("")

            val cacheDir = fileRepo.getTempCacheDir()
            tempZip = File.createTempFile("pull_${repo.take(24)}_", ".zip", cacheDir)
            onProgress(0.05f, "Downloading $owner/$repo ($branch)...")
            downloadGitHubArchiveWithFallback(
                owner = owner,
                repo = repo,
                preferredBranch = branch,
                allowMasterFallback = false,
                token = token,
                destFile = tempZip,
                onDownloadProgress = { downloaded, total ->
                    val pct = if (total > 0L) {
                        (0.05f + (downloaded.toFloat() / total.toFloat()) * 0.50f).coerceIn(0.05f, 0.55f)
                    } else null
                    val mb = "%.1f MB".format(downloaded / (1024f * 1024f))
                    onProgress(pct, "Downloading archive ($mb)...")
                }
            )

            onProgress(0.58f, "Extracting files...")
            val projectDir = fileRepo.getProjectDir(projectId)
            val extractedPaths = LinkedHashSet<String>()
            val updated = extractGitHubZipArchive(
                zipFile = tempZip,
                targetDir = projectDir,
                checkActive = {},
                onFileProgress = { extracted, total, relPath ->
                    extractedPaths.add(relPath)
                    if (total > 0 && (extracted % 5 == 0 || extracted == total)) {
                        val pct = (0.58f + (extracted.toFloat() / total.toFloat()) * 0.32f).coerceIn(0.58f, 0.90f)
                        onProgress(pct, "Extracting $extracted/$total files...")
                    }
                }
            )

            if (fastForwardOnly) {
                val currentFiles = fileRepo.listAllRelativeFiles(projectId)
                for (existing in currentFiles) {
                    if (existing !in extractedPaths) {
                        fileRepo.deleteFileOrFolder(projectId, existing)
                    }
                }
            }

            onProgress(0.94f, "Updating repository state...")
            val next = loadRepoState(projectId)
            val label = if (fastForwardOnly) "Fast-forward origin/$branch (${remoteHeadSha.take(7)})" else "Pull latest from origin/$branch"
            if (next.changes.isNotEmpty()) {
                val commitRes = commit(projectId, label, authorName)
                if (commitRes.isSuccess) {
                    saveLastSyncedState(projectId, remoteHeadSha.ifBlank { null }, currentHeadCommitHash(projectId))
                }
                onProgress(1f, "Pull complete")
                commitRes.map {
                    it.copy(
                        aheadCount = 0,
                        hasUnpushedCommits = false,
                        lastSyncMessage = if (fastForwardOnly) "Fast-forwarded $branch ($updated files)" else "Pulled $updated files from $branch"
                    )
                }
            } else {
                saveLastSyncedState(projectId, remoteHeadSha.ifBlank { null }, currentHeadCommitHash(projectId))
                onProgress(1f, "Already up to date")
                val refreshed = loadRepoState(projectId)
                Result.success(refreshed.copy(lastSyncMessage = "Already up to date ($updated files checked)"))
            }
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            runCatching { tempZip?.delete() }
        }
    }

    suspend fun pushToRemote(
        projectId: String,
        token: String,
        commitMessage: String,
        force: Boolean = false,
        onProgress: (Float?, String) -> Unit = { _, _ -> }
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            if (token.isBlank()) {
                return@withContext Result.failure(IllegalArgumentException("Add and select a GitHub account in GitHub Studio to push"))
            }
            onProgress(0.05f, "Scanning workspace changes...")
            val state = loadRepoState(projectId)
            val parsed = GitHubApiClient.parseOwnerRepo(state.remoteUrl)
                ?: return@withContext Result.failure(IllegalArgumentException("Configure a valid GitHub remote URL first"))
            val (owner, repo) = parsed
            val branch = state.currentBranch

            val allWorkingPaths = fileRepo.listAllRelativeFiles(projectId)
                .filter { isTextTrackedFile(projectId, it) }
            val workingMap = allWorkingPaths.associateWith { fileRepo.readFile(projectId, it) }

            val lastPushedHash = readLastPushedCommitHash(projectId)
            val canUseIncremental = !force && lastPushedHash.isNotBlank() && state.lastSyncedRemoteSha.isNotBlank()
            val filesToUpload: Map<String, String>
            val deletedPaths: Set<String>
            val useBaseTree: Boolean

            if (canUseIncremental) {
                val baseSnapshot = readSnapshotMap(projectId, lastPushedHash)
                if (baseSnapshot.isNotEmpty()) {
                    val changed = linkedMapOf<String, String>()
                    for ((path, content) in workingMap) {
                        if (baseSnapshot[path] != content) {
                            changed[path] = content
                        }
                    }
                    val removed = baseSnapshot.keys.filter { it !in workingMap }.toSet()
                    if (changed.isEmpty() && removed.isEmpty() && state.aheadCount == 0 && state.changes.isEmpty()) {
                        return@withContext Result.failure(IllegalStateException("Nothing to push — branch '$branch' is already up to date."))
                    }
                    filesToUpload = if (changed.isNotEmpty() || removed.isNotEmpty()) changed else workingMap
                    deletedPaths = removed
                    useBaseTree = changed.isNotEmpty() || removed.isNotEmpty()
                } else {
                    filesToUpload = workingMap
                    deletedPaths = emptySet()
                    useBaseTree = false
                }
            } else {
                filesToUpload = workingMap
                deletedPaths = emptySet()
                useBaseTree = false
            }

            val pushCount = filesToUpload.size + deletedPaths.size
            val effectiveMessage = commitMessage.trim().ifBlank {
                state.commits.firstOrNull { it.branch == branch }?.message
                    ?: if (force) "Force push from RonIDE" else "Push from RonIDE"
            }

            val pushResult = apiClient.pushTreeAtomic(
                owner = owner,
                repo = repo,
                branch = branch,
                files = filesToUpload,
                commitMessage = effectiveMessage,
                expectedParentSha = state.lastSyncedRemoteSha,
                force = force,
                token = token,
                deletedPaths = deletedPaths,
                useBaseTree = useBaseTree,
                onProgress = onProgress
            )
            pushResult.map { newSha ->
                // Record a local commit if user pushed uncommitted external changes directly
                if (state.changes.isNotEmpty()) {
                    runCatching { commit(projectId, effectiveMessage, "Developer") }
                }
                if (newSha.isNotBlank()) {
                    saveLastSyncedState(projectId, newSha, currentHeadCommitHash(projectId))
                }
                val prefix = if (force) "Force pushed" else "Pushed"
                "$prefix $pushCount change(s) to $owner/$repo ($branch @ ${newSha.take(7)})"
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private suspend fun downloadGitHubArchiveWithFallback(
        owner: String,
        repo: String,
        preferredBranch: String,
        allowMasterFallback: Boolean,
        token: String,
        destFile: File,
        onDownloadProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
    ): String {
        val branchesToTry = buildList {
            add(preferredBranch)
            if (allowMasterFallback && !preferredBranch.equals("master", ignoreCase = true)) {
                add("master")
            }
        }

        var lastError: Exception? = null
        for (branchCandidate in branchesToTry) {
            currentCoroutineContext().ensureActive()
            try {
                downloadGitHubZipball(
                    owner = owner,
                    repo = repo,
                    branch = branchCandidate,
                    token = token,
                    destFile = destFile,
                    onDownloadProgress = onDownloadProgress
                )
                return branchCandidate
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw lastError ?: IllegalStateException("Unable to download repository archive for $owner/$repo")
    }

    private suspend fun downloadGitHubZipball(
        owner: String,
        repo: String,
        branch: String,
        token: String,
        destFile: File,
        onDownloadProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
    ) {
        val encodedBranch = URLEncoder.encode(branch, "UTF-8").replace("%2F", "/")
        val cleanToken = token.trim()

        if (cleanToken.isNotEmpty()) {
            // Authenticated path supports both private and public repositories.
            // Resolve 302 Location without forwarding the GitHub Authorization header to codeload.github.com.
            val apiUrl = "https://api.github.com/repos/$owner/$repo/zipball/$encodedBranch"
            val initReq = Request.Builder()
                .url(apiUrl)
                .header("Accept", "application/vnd.github+json")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .header("User-Agent", "RonIDE-Android")
                .header("Authorization", "Bearer $cleanToken")
                .get()
                .build()

            noRedirectClient.newCall(initReq).execute().use { resp ->
                when (resp.code) {
                    in 300..399 -> {
                        val location = resp.header("Location")
                            ?: error("GitHub archive redirect missing Location header")
                        streamUrlToFile(location, destFile, onDownloadProgress)
                    }
                    in 200..299 -> {
                        val body = resp.body ?: error("Empty archive response from GitHub")
                        streamBodyToFile(body.byteStream(), body.contentLength(), destFile, onDownloadProgress)
                    }
                    401, 403 -> error("Authentication failed (HTTP ${resp.code}). Check your GitHub account token permissions.")
                    404 -> error("Repository or branch '$branch' not found ($owner/$repo).")
                    else -> error("GitHub archive download failed (HTTP ${resp.code}).")
                }
            }
        } else {
            // Unauthenticated public path: codeload.github.com has no REST API rate limit!
            val candidates = listOf(
                "https://codeload.github.com/$owner/$repo/zip/refs/heads/$encodedBranch",
                "https://codeload.github.com/$owner/$repo/zip/$encodedBranch"
            )
            var lastCode = 0
            for (url in candidates) {
                currentCoroutineContext().ensureActive()
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", "RonIDE-Android")
                    .get()
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    lastCode = resp.code
                    if (resp.isSuccessful) {
                        val body = resp.body ?: error("Empty archive response")
                        streamBodyToFile(body.byteStream(), body.contentLength(), destFile, onDownloadProgress)
                        return
                    }
                }
            }
            if (lastCode == 404) {
                error("Repository or branch '$branch' not found ($owner/$repo). If this is a private repository, sign in to your GitHub account or provide a token.")
            } else {
                error("Failed to download $owner/$repo ($branch) (HTTP $lastCode).")
            }
        }
    }

    private suspend fun streamUrlToFile(
        url: String,
        destFile: File,
        onDownloadProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
    ) {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "RonIDE-Android")
            .get()
            .build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                error("Archive download failed (HTTP ${resp.code})")
            }
            val body = resp.body ?: error("Empty archive stream")
            streamBodyToFile(body.byteStream(), body.contentLength(), destFile, onDownloadProgress)
        }
    }

    private suspend fun streamBodyToFile(
        inputStream: java.io.InputStream,
        contentLength: Long,
        destFile: File,
        onDownloadProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
    ) {
        val buffer = ByteArray(16 * 1024)
        var downloaded = 0L
        BufferedInputStream(inputStream, 32 * 1024).use { input ->
            BufferedOutputStream(FileOutputStream(destFile), 32 * 1024).use { output ->
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val read = input.read(buffer)
                    if (read == -1) break
                    output.write(buffer, 0, read)
                    downloaded += read
                    onDownloadProgress(downloaded, contentLength)
                }
                output.flush()
            }
        }
    }

    private fun fetchGitHubDefaultBranch(owner: String, repo: String, token: String): String? {
        val json = executeGitHubGet("https://api.github.com/repos/$owner/$repo", token) ?: return null
        return json.optString("default_branch", "main").ifBlank { "main" }
    }

    private fun executeGitHubGet(url: String, token: String): JSONObject? {
        val builder = Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "RonIDE-Android")
        if (token.isNotBlank()) builder.header("Authorization", "Bearer ${token.trim()}")
        return httpClient.newCall(builder.build()).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val body = resp.body?.string() ?: return null
            runCatching { JSONObject(body) }.getOrNull()
        }
    }

    private fun isLikelyBinary(path: String): Boolean {
        val ext = path.substringAfterLast('.', "").lowercase()
        return ext in setOf(
            "png", "jpg", "jpeg", "gif", "webp", "ico", "bmp", "heic", "avif",
            "woff", "woff2", "ttf", "otf", "eot",
            "mp4", "mkv", "webm", "mov", "avi", "mp3", "wav", "ogg", "flac", "m4a",
            "pdf", "zip", "tar", "gz", "7z", "rar", "bz2", "xz",
            "jar", "apk", "aab", "so", "dll", "exe", "bin", "class", "dex", "o", "a",
            "db", "sqlite", "sqlite3", "keystore", "jks", "p12", "wasm"
        )
    }

    private fun isTextTrackedFile(projectId: String, relativePath: String): Boolean {
        if (isLikelyBinary(relativePath)) return false
        val file = fileRepo.resolveProjectFile(projectId, relativePath) ?: return false
        return file.isFile && file.length() <= MAX_TRACKED_TEXT_BYTES
    }

    private suspend fun computeChanges(
        projectId: String,
        headCommitHash: String,
        stagedPaths: Set<String>
    ): List<GitFileChange> {
        val headSnapshot = readSnapshotMap(projectId, headCommitHash)
        val workingFiles = fileRepo.listAllRelativeFiles(projectId)
            .filter { isTextTrackedFile(projectId, it) }
        val workingMap = workingFiles.associateWith { fileRepo.readFile(projectId, it) }

        val allPaths = (headSnapshot.keys + workingMap.keys).sorted()
        val changes = mutableListOf<GitFileChange>()

        for (path in allPaths) {
            val oldText = headSnapshot[path]
            val newText = workingMap[path]
            when {
                oldText == null && newText != null -> changes.add(GitFileChange(path, GitFileStatus.ADDED, path in stagedPaths, "", newText))
                oldText != null && newText == null -> changes.add(GitFileChange(path, GitFileStatus.DELETED, path in stagedPaths, oldText, ""))
                oldText != null && newText != null && oldText != newText -> changes.add(GitFileChange(path, GitFileStatus.MODIFIED, path in stagedPaths, oldText, newText))
            }
        }
        return changes
    }

    private suspend fun applySnapshotToWorkingTree(projectId: String, targetFiles: Map<String, String>) {
        val currentFiles = fileRepo.listAllRelativeFiles(projectId)
            .filter { isTextTrackedFile(projectId, it) }
        for (existing in currentFiles) {
            if (existing !in targetFiles) fileRepo.deleteFileOrFolder(projectId, existing)
        }
        for ((path, content) in targetFiles) {
            fileRepo.writeFile(projectId, path, content)
        }
    }

    private fun readSnapshotMap(projectId: String, hash: String): Map<String, String> {
        if (hash.isBlank()) return emptyMap()
        val snapFile = File(snapshotDir(projectId, hash), "tree.json")
        if (!snapFile.exists()) return emptyMap()
        val json = JSONObject(snapFile.readText())
        val map = linkedMapOf<String, String>()
        json.keys().forEach { key -> map[key] = json.optString(key, "") }
        return map
    }

    private fun writeSnapshotMap(projectId: String, hash: String, files: Map<String, String>) {
        val dir = snapshotDir(projectId, hash).apply { mkdirs() }
        val json = JSONObject()
        files.forEach { (k, v) -> json.put(k, v) }
        File(dir, "tree.json").writeText(json.toString())
    }

    private fun readCommits(projectId: String): List<GitCommit> {
        val f = commitsFile(projectId)
        if (!f.exists()) return emptyList()
        val arr = runCatching { JSONArray(f.readText()) }.getOrDefault(JSONArray())
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                add(
                    GitCommit(
                        hash = obj.getString("hash"),
                        message = obj.getString("message"),
                        author = obj.optString("author", "Developer"),
                        timestamp = obj.optLong("timestamp", 0L),
                        branch = obj.optString("branch", "main"),
                        changedFilesCount = obj.optInt("changedFilesCount", 0),
                        parentHash = obj.optString("parentHash", "")
                    )
                )
            }
        }
    }

    private fun writeCommits(projectId: String, commits: List<GitCommit>) {
        val arr = JSONArray()
        commits.forEach { c ->
            arr.put(
                JSONObject().apply {
                    put("hash", c.hash)
                    put("message", c.message)
                    put("author", c.author)
                    put("timestamp", c.timestamp)
                    put("branch", c.branch)
                    put("changedFilesCount", c.changedFilesCount)
                    put("parentHash", c.parentHash)
                }
            )
        }
        commitsFile(projectId).writeText(arr.toString())
    }

    private fun readStashes(projectId: String): List<GitStashEntry> {
        val f = stashesFile(projectId)
        if (!f.exists()) return emptyList()
        val arr = runCatching { JSONArray(f.readText()) }.getOrDefault(JSONArray())
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                add(
                    GitStashEntry(
                        id = obj.getString("id"),
                        message = obj.optString("message", "WIP"),
                        branch = obj.optString("branch", "main"),
                        timestamp = obj.optLong("timestamp", 0L),
                        fileCount = obj.optInt("fileCount", 0)
                    )
                )
            }
        }
    }

    private fun writeStashes(projectId: String, stashes: List<GitStashEntry>) {
        val arr = JSONArray()
        stashes.forEach { s ->
            arr.put(
                JSONObject().apply {
                    put("id", s.id)
                    put("message", s.message)
                    put("branch", s.branch)
                    put("timestamp", s.timestamp)
                    put("fileCount", s.fileCount)
                }
            )
        }
        stashesFile(projectId).writeText(arr.toString())
    }

    private fun readStagedSet(projectId: String): Set<String> {
        val f = stagedFile(projectId)
        if (!f.exists()) return emptySet()
        val arr = runCatching { JSONArray(f.readText()) }.getOrDefault(JSONArray())
        return buildSet {
            for (i in 0 until arr.length()) add(arr.getString(i))
        }
    }

    private fun writeStagedSet(projectId: String, staged: Set<String>) {
        val arr = JSONArray()
        staged.forEach { arr.put(it) }
        stagedFile(projectId).writeText(arr.toString())
    }

    private fun sha1Short(input: String): String {
        val digest = MessageDigest.getInstance("SHA-1").digest(input.toByteArray())
        return digest.joinToString("") { "%02x".format(it) }.take(7)
    }

    companion object {
        private const val MAX_TRACKED_TEXT_BYTES = 512_000L

        /**
         * Extracts all files (source + binary, no file-count limit) from a GitHub zipball archive
         * into [targetDir], stripping the common single root folder GitHub wraps zipballs in,
         * enforcing Zip Slip canonical-path validation, and reporting exact file progress.
         */
        fun extractGitHubZipArchive(
            zipFile: File,
            targetDir: File,
            checkActive: () -> Unit = {},
            onFileProgress: (extracted: Int, total: Int, relativePath: String) -> Unit = { _, _, _ -> }
        ): Int {
            if (!targetDir.exists()) targetDir.mkdirs()
            val canonicalRoot = targetDir.canonicalPath
            val canonicalRootWithSep = if (canonicalRoot.endsWith(File.separator)) canonicalRoot else "$canonicalRoot${File.separator}"

            ZipFile(zipFile).use { zip ->
                val allEntries = zip.entries().asSequence().toList()
                val fileEntries = allEntries.filter { entry ->
                    if (entry.isDirectory) return@filter false
                    val norm = entry.name.replace('\\', '/').trimStart('/')
                    norm.isNotEmpty() && !norm.startsWith("__MACOSX/")
                }
                if (fileEntries.isEmpty()) return 0

                // GitHub zipballs always wrap all files inside a single root folder: "<owner>-<repo>-<sha>/..."
                val topSegments = fileEntries
                    .map { it.name.replace('\\', '/').trimStart('/').substringBefore('/', "") }
                    .toSet()
                val stripPrefix = if (topSegments.size == 1 && topSegments.first().isNotEmpty() &&
                    fileEntries.all { it.name.replace('\\', '/').trimStart('/').contains('/') }
                ) {
                    topSegments.first() + "/"
                } else {
                    ""
                }

                val validEntries = fileEntries.mapNotNull { entry ->
                    val raw = entry.name.replace('\\', '/').trimStart('/')
                    val stripped = if (stripPrefix.isNotEmpty() && raw.startsWith(stripPrefix)) {
                        raw.removePrefix(stripPrefix)
                    } else raw
                    // Reject any traversal segment ("..") or internal .git/ metadata inside archive
                    val segments = stripped.split('/').filter { it.isNotEmpty() && it != "." }
                    if (segments.isEmpty() || segments.any { it == ".." }) return@mapNotNull null
                    val firstSeg = segments.first()
                    if (firstSeg == ".git" ||
                        firstSeg == ProjectFileRepository.GIT_DIR ||
                        firstSeg == ProjectFileRepository.LEGACY_GIT_DIR ||
                        firstSeg == ProjectFileRepository.HISTORY_DIR ||
                        firstSeg == ProjectFileRepository.LEGACY_HISTORY_DIR
                    ) return@mapNotNull null
                    val cleanRel = segments.joinToString("/")
                    entry to cleanRel
                }

                val totalFiles = validEntries.size
                if (totalFiles == 0) return 0

                val buffer = ByteArray(16 * 1024)
                var extracted = 0
                for ((entry, cleanRel) in validEntries) {
                    checkActive()
                    val outFile = File(targetDir, cleanRel)
                    val outCanonical = outFile.canonicalPath
                    if (!outCanonical.startsWith(canonicalRootWithSep)) {
                        continue
                    }
                    outFile.parentFile?.mkdirs()
                    zip.getInputStream(entry).use { input ->
                        BufferedOutputStream(FileOutputStream(outFile), 16 * 1024).use { output ->
                            while (true) {
                                val read = input.read(buffer)
                                if (read == -1) break
                                output.write(buffer, 0, read)
                            }
                        }
                    }
                    extracted++
                    onFileProgress(extracted, totalFiles, cleanRel)
                }
                return extracted
            }
        }

        fun computeLineDiff(oldText: String, newText: String): List<DiffLine> {
            val oldLines = if (oldText.isEmpty()) emptyList() else oldText.lines()
            val newLines = if (newText.isEmpty()) emptyList() else newText.lines()
            val m = oldLines.size
            val n = newLines.size

            if (m * n > 250_000) {
                val out = mutableListOf<DiffLine>()
                oldLines.forEachIndexed { idx, line -> out.add(DiffLine(DiffLineType.REMOVED, idx + 1, null, line)) }
                newLines.forEachIndexed { idx, line -> out.add(DiffLine(DiffLineType.ADDED, null, idx + 1, line)) }
                return out
            }

            val dp = Array(m + 1) { IntArray(n + 1) }
            for (i in m - 1 downTo 0) {
                for (j in n - 1 downTo 0) {
                    dp[i][j] = if (oldLines[i] == newLines[j]) dp[i + 1][j + 1] + 1 else maxOf(dp[i + 1][j], dp[i][j + 1])
                }
            }

            val result = mutableListOf<DiffLine>()
            var i = 0
            var j = 0
            while (i < m && j < n) {
                when {
                    oldLines[i] == newLines[j] -> {
                        result.add(DiffLine(DiffLineType.CONTEXT, i + 1, j + 1, oldLines[i]))
                        i++; j++
                    }
                    dp[i + 1][j] >= dp[i][j + 1] -> {
                        result.add(DiffLine(DiffLineType.REMOVED, i + 1, null, oldLines[i]))
                        i++
                    }
                    else -> {
                        result.add(DiffLine(DiffLineType.ADDED, null, j + 1, newLines[j]))
                        j++
                    }
                }
            }
            while (i < m) { result.add(DiffLine(DiffLineType.REMOVED, i + 1, null, oldLines[i])); i++ }
            while (j < n) { result.add(DiffLine(DiffLineType.ADDED, null, j + 1, newLines[j])); j++ }
            return result
        }
    }
}
