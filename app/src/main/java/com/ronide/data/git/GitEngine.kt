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

    private fun backend(projectId: String): RealGitBackend =
        RealGitBackend(fileRepo.getProjectDir(projectId))

    private fun gitRootDir(projectId: String): File =
        File(fileRepo.getProjectDir(projectId), ProjectFileRepository.GIT_DIR)

    private fun gitDir(projectId: String): File =
        File(gitRootDir(projectId), "ronide")

    private fun headFile(projectId: String): File = File(gitDir(projectId), "HEAD.json")
    private fun stashesFile(projectId: String): File = File(gitDir(projectId), "stashes.json")
    private fun stashTreeFile(projectId: String, stashId: String): File =
        File(File(gitDir(projectId), "stashes").apply { mkdirs() }, "$stashId.json")

    private fun migrateLegacyGitIfNeeded(projectId: String) {
        val projectDir = fileRepo.getProjectDir(projectId)
        val ronideDir = gitDir(projectId)
        val targetHead = headFile(projectId)
        val repoBackend = backend(projectId)

        // 1. Migrate legacy .spck_git -> .git/ronide
        val legacyDir = File(projectDir, ProjectFileRepository.LEGACY_GIT_DIR)
        if (!targetHead.exists() && legacyDir.exists() && legacyDir.isDirectory) {
            runCatching {
                ronideDir.mkdirs()
                legacyDir.copyRecursively(ronideDir, overwrite = false)
                legacyDir.deleteRecursively()
            }
        }

        // 2. If legacy RonIDE metadata exists without a real .git/HEAD repo, upgrade to real .git
        if (targetHead.exists() && !repoBackend.isInitialized()) {
            runCatching {
                val meta = JSONObject(targetHead.readText())
                val branch = meta.optString("branch", "main").ifBlank { "main" }
                val remoteUrl = meta.optString("remoteUrl", "")
                repoBackend.initRepo(remoteUrl = remoteUrl, defaultBranch = branch)
            }
        }

        // 3. If official .git exists from an external Git client without RonIDE metadata, seed only sync metadata
        if (!targetHead.exists() && repoBackend.isInitialized()) {
            runCatching {
                val branch = repoBackend.store.readCurrentBranch()
                val remoteUrl = repoBackend.store.readRemoteOriginUrl()
                val remoteTrackingSha = repoBackend.store.resolveRef("refs/remotes/origin/$branch").orEmpty()
                ronideDir.mkdirs()
                targetHead.writeText(
                    JSONObject().apply {
                        put("branch", branch.ifBlank { "main" })
                        put("remoteUrl", remoteUrl)
                        put("lastSyncedRemoteSha", remoteTrackingSha)
                        put("lastPushedCommitHash", remoteTrackingSha)
                    }.toString()
                )
                if (!stashesFile(projectId).exists()) stashesFile(projectId).writeText("[]")
            }
        }
    }

    private fun readMetaJson(projectId: String): JSONObject {
        val f = headFile(projectId)
        return if (f.isFile) runCatching { JSONObject(f.readText()) }.getOrDefault(JSONObject())
        else JSONObject()
    }

    private fun writeMetaJson(projectId: String, json: JSONObject) {
        val f = headFile(projectId)
        f.parentFile?.mkdirs()
        f.writeText(json.toString())
    }

    private fun currentHeadCommitHash(projectId: String): String {
        val repoBackend = backend(projectId)
        if (!repoBackend.isInitialized()) return ""
        return repoBackend.loadSnapshot().headSha
    }

    private fun readLastPushedCommitHash(projectId: String): String =
        readMetaJson(projectId).optString("lastPushedCommitHash", "")

    private fun readLastSyncedSha(headJson: JSONObject, branch: String): String {
        val byBranch = headJson.optJSONObject("lastSyncedRemoteShaByBranch")
        val branchSha = byBranch?.optString(branch, "").orEmpty()
        if (branchSha.isNotBlank()) return branchSha
        val savedBranch = headJson.optString("lastSyncedBranch", "")
        return if (savedBranch.isBlank() || savedBranch == branch) {
            headJson.optString("lastSyncedRemoteSha", "")
        } else {
            ""
        }
    }

    private fun saveLastSyncedState(
        projectId: String,
        sha: String?,
        pushedCommitHash: String?,
        branch: String? = null
    ) {
        val headJson = readMetaJson(projectId)
        val resolvedBranch = branch?.takeIf { it.isNotBlank() }
            ?: runCatching { backend(projectId).store.readCurrentBranch() }.getOrDefault("")
            .ifBlank { headJson.optString("branch", "main") }
        if (sha != null && sha.isNotBlank()) {
            headJson.put("lastSyncedRemoteSha", sha)
            headJson.put("lastSyncedBranch", resolvedBranch)
            val byBranch = headJson.optJSONObject("lastSyncedRemoteShaByBranch") ?: JSONObject()
            byBranch.put(resolvedBranch, sha)
            headJson.put("lastSyncedRemoteShaByBranch", byBranch)
        }
        if (pushedCommitHash != null) {
            headJson.put("lastPushedCommitHash", pushedCommitHash)
        }
        writeMetaJson(projectId, headJson)
    }

    suspend fun loadRepoState(projectId: String): GitRepoState = withContext(Dispatchers.IO) {
        migrateLegacyGitIfNeeded(projectId)
        val repoBackend = backend(projectId)
        if (!repoBackend.isInitialized()) {
            return@withContext GitRepoState(
                isInitialized = false,
                gitCliBrokenReason = repoBackend.brokenCliReason()
            )
        }

        val snap = repoBackend.loadSnapshot()
        val headJson = readMetaJson(projectId)
        val savedRemoteUrl = headJson.optString("remoteUrl", "")
        val remoteUrl = snap.remoteUrl.ifBlank { savedRemoteUrl }

        // Keep lightweight metadata synchronized with real .git config
        if (snap.remoteUrl.isNotBlank() && snap.remoteUrl != savedRemoteUrl) {
            headJson.put("remoteUrl", snap.remoteUrl)
            headJson.put("branch", snap.branch)
            writeMetaJson(projectId, headJson)
        } else if (snap.remoteUrl.isBlank() && savedRemoteUrl.isNotBlank()) {
            // Heal missing remote.origin.url in .git/config from saved metadata
            runCatching { repoBackend.setRemoteUrl(savedRemoteUrl) }
        }

        val remoteTrackingSha = repoBackend.store.resolveRef("refs/remotes/origin/${snap.branch}").orEmpty()
        val lastSyncedSha = if (snap.usedCli && remoteTrackingSha.isNotBlank()) {
            remoteTrackingSha
        } else {
            readLastSyncedSha(headJson, snap.branch).ifBlank { remoteTrackingSha }
        }
        val lastPushedCommitHash = if (snap.usedCli && remoteTrackingSha.isNotBlank()) {
            remoteTrackingSha
        } else {
            headJson.optString("lastPushedCommitHash", "").ifBlank { remoteTrackingSha }
        }
        val aheadCount = when {
            snap.headSha.isBlank() -> 0
            lastPushedCommitHash.isNotBlank() -> repoBackend.computeAheadCount(snap.headSha, lastPushedCommitHash)
            remoteUrl.isNotBlank() -> repoBackend.computeAheadCount(snap.headSha, "")
            else -> 0
        }

        GitRepoState(
            isInitialized = true,
            currentBranch = snap.branch,
            branches = snap.branches.ifEmpty { listOf(snap.branch) },
            remoteUrl = remoteUrl,
            lastSyncedRemoteSha = lastSyncedSha,
            aheadCount = aheadCount,
            hasUnpushedCommits = aheadCount > 0,
            changes = snap.changes,
            commits = snap.commits,
            stashes = readStashes(projectId),
            gitCliBrokenReason = repoBackend.brokenCliReason()
        )
    }

    suspend fun isPullRequired(projectId: String, remoteHeadSha: String): Boolean = withContext(Dispatchers.IO) {
        val cleanRemote = remoteHeadSha.trim()
        if (cleanRemote.isBlank()) return@withContext false
        val repoBackend = backend(projectId)
        if (!repoBackend.isInitialized()) return@withContext false
        val state = loadRepoState(projectId)
        if (state.lastSyncedRemoteSha.equals(cleanRemote, ignoreCase = true)) {
            return@withContext false
        }
        if (repoBackend.isUsingCli()) {
            when (repoBackend.isAncestorOfHead(cleanRemote)) {
                true -> return@withContext false
                false -> return@withContext true
                null -> Unit
            }
        }
        state.lastSyncedRemoteSha.isNotBlank() &&
            !state.lastSyncedRemoteSha.equals(cleanRemote, ignoreCase = true)
    }

    suspend fun fetchRemoteHeadSha(projectId: String, token: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            val repoBackend = backend(projectId)
            val state = loadRepoState(projectId)
            val branch = state.currentBranch
            if (repoBackend.isInitialized() && repoBackend.isUsingCli() && state.remoteUrl.isNotBlank()) {
                repoBackend.fetchRemoteHeadSha(branch, token)?.let { return@runCatching it }
            }
            val parsed = GitHubApiClient.parseOwnerRepo(state.remoteUrl) ?: return@runCatching null
            apiClient.fetchBranchHeadSha(parsed.first, parsed.second, branch, token)
        }.getOrNull()
    }

    suspend fun initRepo(
        projectId: String,
        remoteUrl: String = "",
        defaultBranch: String = "main"
    ): GitRepoState = withContext(Dispatchers.IO) {
        val repoBackend = backend(projectId)
        val trimmedRemote = remoteUrl.trim()
        val cleanBranch = defaultBranch.trim().ifBlank { "main" }
        repoBackend.initRepo(remoteUrl = trimmedRemote, defaultBranch = cleanBranch)
        if (!repoBackend.isInitialized()) {
            repoBackend.store.initRepo(cleanBranch)
        }
        if (trimmedRemote.isNotEmpty() && repoBackend.store.readRemoteOriginUrl().isBlank()) {
            repoBackend.store.writeRemoteOriginUrl(trimmedRemote)
        }
        val gDir = gitDir(projectId)
        gDir.mkdirs()

        writeMetaJson(
            projectId,
            JSONObject().apply {
                put("branch", repoBackend.store.readCurrentBranch())
                put("remoteUrl", trimmedRemote)
                put("lastSyncedRemoteSha", "")
                put("lastPushedCommitHash", "")
            }
        )
        if (!stashesFile(projectId).exists()) stashesFile(projectId).writeText("[]")
        loadRepoState(projectId)
    }

    suspend fun setRemoteUrl(projectId: String, remoteUrl: String, remoteSha: String? = null): GitRepoState =
        withContext(Dispatchers.IO) {
            val trimmed = remoteUrl.trim()
            val repoBackend = backend(projectId)
            if (!repoBackend.isInitialized()) initRepo(projectId, trimmed)
            else repoBackend.setRemoteUrl(trimmed)

            val headJson = readMetaJson(projectId)
            val previousUrl = headJson.optString("remoteUrl", "")
            headJson.put("remoteUrl", trimmed)
            if (remoteSha != null) {
                headJson.put("lastSyncedRemoteSha", remoteSha)
            } else if (!previousUrl.equals(trimmed, ignoreCase = true)) {
                headJson.put("lastSyncedRemoteSha", "")
                headJson.put("lastPushedCommitHash", "")
            }
            writeMetaJson(projectId, headJson)
            loadRepoState(projectId)
        }

    suspend fun toggleStage(projectId: String, relativePath: String): GitRepoState = withContext(Dispatchers.IO) {
        backend(projectId).toggleStage(relativePath)
        loadRepoState(projectId)
    }

    suspend fun stageAll(projectId: String, stage: Boolean): GitRepoState = withContext(Dispatchers.IO) {
        backend(projectId).stageAll(stage)
        loadRepoState(projectId)
    }

    suspend fun discardChange(projectId: String, change: GitFileChange): Result<GitRepoState> = withContext(Dispatchers.IO) {
        backend(projectId).discardChange(change.relativePath, change.status)
            .map { loadRepoState(projectId) }
    }

    suspend fun commit(
        projectId: String,
        message: String,
        authorName: String
    ): Result<GitRepoState> = withContext(Dispatchers.IO) {
        val repoBackend = backend(projectId)
        if (!repoBackend.isInitialized()) {
            return@withContext Result.failure(IllegalStateException("Repository not initialized"))
        }
        val commitRes = repoBackend.commit(message, authorName)
        commitRes.map { loadRepoState(projectId) }
    }

    suspend fun loadChangeContents(projectId: String, change: GitFileChange): GitFileChange =
        withContext(Dispatchers.IO) {
            backend(projectId).loadChangeContents(change)
        }

    suspend fun getCommitFileDiffs(projectId: String, commit: GitCommit): List<LocalCommitFileDiff> =
        withContext(Dispatchers.IO) {
            backend(projectId).getCommitDiffs(commit.hash)
        }

    suspend fun resetToCommit(projectId: String, targetHash: String, hard: Boolean): Result<GitRepoState> =
        withContext(Dispatchers.IO) {
            val res = backend(projectId).resetToCommit(targetHash, hard)
            res.map { loadRepoState(projectId) }
        }

    suspend fun revertCommit(projectId: String, commit: GitCommit, authorName: String): Result<GitRepoState> =
        withContext(Dispatchers.IO) {
            val repoBackend = backend(projectId)
            val fullSha = repoBackend.findCommitShaByPrefix(commit.hash)
                ?: return@withContext Result.failure(IllegalArgumentException("Commit '${commit.hash}' not found"))
            val parsedCommit = repoBackend.store.parseCommit(fullSha)
            val parentSha = parsedCommit?.parents?.firstOrNull()
            val oldTree = repoBackend.store.flattenCommitTree(parentSha)
            val newTree = repoBackend.store.flattenCommitTree(fullSha)
            val allPaths = (oldTree.keys + newTree.keys).sorted()
            var touched = 0
            val workTree = fileRepo.getProjectDir(projectId)
            for (path in allPaths) {
                val oldEntry = oldTree[path]
                val newEntry = newTree[path]
                if (oldEntry?.second == newEntry?.second) continue
                touched++
                val file = File(workTree, path)
                when {
                    oldEntry == null && newEntry != null -> file.delete()
                    oldEntry != null -> {
                        val obj = repoBackend.store.readObject(oldEntry.second) ?: continue
                        file.parentFile?.mkdirs()
                        file.writeBytes(obj.content)
                    }
                }
            }
            if (touched == 0) {
                return@withContext Result.failure(IllegalStateException("Nothing to revert in ${commit.hash}"))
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

        backend(projectId).restoreHeadToWorkTree()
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
            val res = backend(projectId).createBranch(branchName, switchImmediately)
            res.map { loadRepoState(projectId) }
        }

    suspend fun checkoutBranch(projectId: String, targetBranch: String): Result<GitRepoState> = withContext(Dispatchers.IO) {
        val res = backend(projectId).checkoutBranch(targetBranch)
        res.map { loadRepoState(projectId) }
    }

    suspend fun mergeBranch(projectId: String, sourceBranch: String, authorName: String): Result<GitRepoState> =
        withContext(Dispatchers.IO) {
            val repoBackend = backend(projectId)
            val currentBranch = repoBackend.store.readCurrentBranch()
            if (sourceBranch == currentBranch) {
                return@withContext Result.failure(IllegalArgumentException("Cannot merge a branch into itself"))
            }
            val sourceSha = repoBackend.store.resolveRef("refs/heads/$sourceBranch")
                ?: return@withContext Result.failure(IllegalStateException("Source branch '$sourceBranch' has no commits"))
            val sourceTree = repoBackend.store.flattenCommitTree(sourceSha)
            val workTree = fileRepo.getProjectDir(projectId)
            for ((path, meta) in sourceTree) {
                val obj = repoBackend.store.readObject(meta.second) ?: continue
                val out = File(workTree, path)
                out.parentFile?.mkdirs()
                out.writeBytes(obj.content)
            }
            commit(projectId, "Merge branch '$sourceBranch' into $currentBranch", authorName)
        }

    suspend fun deleteBranch(projectId: String, targetBranch: String): Result<GitRepoState> = withContext(Dispatchers.IO) {
        val res = backend(projectId).deleteBranch(targetBranch)
        res.map { loadRepoState(projectId) }
    }

    suspend fun checkoutRemoteBranch(
        projectId: String,
        remoteBranch: String,
        token: String,
        authorName: String
    ): Result<GitRepoState> = withContext(Dispatchers.IO) {
        val clean = remoteBranch.trim()
        if (clean.isEmpty()) return@withContext Result.failure(IllegalArgumentException("Branch name is required"))
        val repoBackend = backend(projectId)
        if (!repoBackend.isInitialized()) initRepo(projectId)
        if (repoBackend.store.resolveRef("refs/heads/$clean") != null) {
            repoBackend.checkoutBranch(clean)
        } else {
            repoBackend.createBranch(clean, switchImmediately = true)
        }
        val headJson = readMetaJson(projectId)
        headJson.put("branch", clean)
        headJson.put("lastSyncedRemoteSha", "")
        headJson.put("lastPushedCommitHash", "")
        writeMetaJson(projectId, headJson)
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

            val canonicalRemote = repoUrl.trim()
            initRepo(project.id, canonicalRemote, defaultBranch = resolvedBranch)
            val repoBackend = backend(project.id)
            if (repoBackend.store.readHeadCommitSha() == null) {
                File(gitRootDir(project.id), "HEAD").writeText("ref: refs/heads/$resolvedBranch\n")
            }
            if (repoBackend.store.readRemoteOriginUrl().isBlank()) {
                repoBackend.store.writeRemoteOriginUrl(canonicalRemote)
            }
            val resolvedRemoteHeadSha = if (resolvedBranch != targetBranch || remoteHeadSha.isBlank()) {
                runCatching {
                    apiClient.fetchBranchHeadSha(owner, repo, resolvedBranch, token).orEmpty()
                }.getOrDefault(remoteHeadSha)
            } else {
                remoteHeadSha
            }
            writeMetaJson(
                project.id,
                JSONObject().apply {
                    put("branch", resolvedBranch)
                    put("remoteUrl", canonicalRemote)
                    put("lastSyncedRemoteSha", resolvedRemoteHeadSha)
                    put("lastSyncedBranch", resolvedBranch)
                    if (resolvedRemoteHeadSha.isNotBlank()) {
                        put("lastSyncedRemoteShaByBranch", JSONObject().put(resolvedBranch, resolvedRemoteHeadSha))
                    }
                    put("lastPushedCommitHash", "")
                }
            )
            // Initial real Git commit (tracks both text and binary files)
            runCatching { commit(project.id, "Clone $owner/$repo ($resolvedBranch)", authorName) }
            saveLastSyncedState(project.id, resolvedRemoteHeadSha, currentHeadCommitHash(project.id), resolvedBranch)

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

            val repoBackend = backend(projectId)
            if (repoBackend.isInitialized() && repoBackend.isUsingCli()) {
                val cliPull = repoBackend.pull(
                    branch = branch,
                    token = token,
                    fastForwardOnly = fastForwardOnly,
                    authorName = authorName,
                    onProgress = onProgress
                )
                return@withContext cliPull.map { remoteSha ->
                    saveLastSyncedState(projectId, remoteSha.ifBlank { null }, currentHeadCommitHash(projectId), branch)
                    val refreshed = loadRepoState(projectId)
                    refreshed.copy(
                        lastSyncMessage = if (fastForwardOnly) {
                            "Fast-forwarded $branch via git (${remoteSha.take(7)})"
                        } else {
                            "Pulled $branch via git (${remoteSha.take(7)})"
                        }
                    )
                }
            }

            var remoteHeadSha = runCatching {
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

            if (remoteHeadSha.isBlank()) {
                remoteHeadSha = runCatching {
                    apiClient.fetchBranchHeadSha(owner, repo, branch, token).orEmpty()
                }.getOrDefault("")
            }

            onProgress(0.94f, "Updating repository state...")
            val next = loadRepoState(projectId)
            val label = if (fastForwardOnly) "Fast-forward origin/$branch (${remoteHeadSha.take(7)})" else "Pull latest from origin/$branch"
            if (next.changes.isNotEmpty()) {
                val commitRes = commit(projectId, label, authorName)
                if (commitRes.isFailure) {
                    return@withContext commitRes
                }
                saveLastSyncedState(projectId, remoteHeadSha.ifBlank { null }, currentHeadCommitHash(projectId), branch)
                onProgress(1f, "Pull complete")
                val refreshed = loadRepoState(projectId)
                Result.success(
                    refreshed.copy(
                        aheadCount = 0,
                        hasUnpushedCommits = false,
                        lastSyncMessage = if (fastForwardOnly) "Fast-forwarded $branch ($updated files)" else "Pulled $updated files from $branch"
                    )
                )
            } else {
                saveLastSyncedState(projectId, remoteHeadSha.ifBlank { null }, currentHeadCommitHash(projectId), branch)
                onProgress(1f, "Already up to date")
                val refreshed = loadRepoState(projectId)
                Result.success(refreshed.copy(lastSyncMessage = "Already up to date ($updated files checked)"))
            }
        } catch (e: Exception) {
            Result.failure(friendlyNetworkException(e))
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

            val repoBackend = backend(projectId)
            val effectiveMessage = commitMessage.trim().ifBlank {
                state.commits.firstOrNull { it.branch == branch }?.message
                    ?: if (force) "Force push from RonIDE" else "Push from RonIDE"
            }

            if (repoBackend.isInitialized() && repoBackend.isUsingCli()) {
                if (state.changes.isNotEmpty()) {
                    onProgress(0.08f, "Committing ${state.changes.size} change(s)...")
                    val commitRes = commit(projectId, effectiveMessage, "Developer")
                    if (commitRes.isFailure) {
                        return@withContext Result.failure(
                            commitRes.exceptionOrNull() ?: IllegalStateException("Failed to commit changes before push")
                        )
                    }
                }
                val pushRes = repoBackend.push(
                    branch = branch,
                    token = token,
                    force = force,
                    onProgress = onProgress
                )
                return@withContext pushRes.map { newSha ->
                    if (newSha.isNotBlank()) {
                        saveLastSyncedState(projectId, newSha, newSha, branch)
                    }
                    val prefix = if (force) "Force pushed" else "Pushed"
                    "$prefix to $owner/$repo ($branch @ ${newSha.take(7)})"
                }
            }

            if (!force && state.lastSyncedRemoteSha.isNotBlank()) {
                onProgress(0.08f, "Checking remote branch '$branch'...")
                val remoteHeadNow = apiClient.fetchBranchHeadSha(owner, repo, branch, token).orEmpty()
                if (remoteHeadNow.isNotBlank() && !remoteHeadNow.equals(state.lastSyncedRemoteSha, ignoreCase = true)) {
                    return@withContext Result.failure(
                        IllegalStateException(
                            "Pull required first: remote '$branch' has new commits (${remoteHeadNow.take(7)}). Please Pull before pushing."
                        )
                    )
                }
            }

            val allWorkingPaths = repoBackend.listTrackableWorkingFiles()
            val workingSet = allWorkingPaths.toSet()

            fun collectWorkingEntries(paths: Iterable<String>): Result<Pair<Map<String, String>, Map<String, ByteArray>>> {
                val texts = linkedMapOf<String, String>()
                val binaries = linkedMapOf<String, ByteArray>()
                for (path in paths) {
                    val diskFile = fileRepo.resolveProjectFile(projectId, path) ?: continue
                    if (!diskFile.isFile) continue
                    val len = diskFile.length()
                    if (len > MAX_GITHUB_BLOB_BYTES) {
                        val sizeMb = "%.1f MB".format(len / (1024.0 * 1024.0))
                        return Result.failure(
                            IllegalStateException(
                                "'$path' ($sizeMb) exceeds GitHub's 100 MB file limit."
                            )
                        )
                    }
                    val rawBytes = runCatching { diskFile.readBytes() }.getOrElse { err ->
                        return Result.failure(IllegalStateException("Failed to read '$path': ${err.message}"))
                    }
                    if (len <= REST_INLINE_TEXT_WIRE_BYTES && !repoBackend.store.isBinaryBytes(rawBytes)) {
                        texts[path] = rawBytes.toString(Charsets.UTF_8)
                    } else {
                        binaries[path] = rawBytes
                    }
                }
                return Result.success(texts to binaries)
            }

            val lastPushedHash = readLastPushedCommitHash(projectId)
            val canUseIncremental = !force && lastPushedHash.isNotBlank() && state.lastSyncedRemoteSha.isNotBlank()
            val textFilesToUpload: Map<String, String>
            val binaryFilesToUpload: Map<String, ByteArray>
            val deletedPaths: Set<String>
            val useBaseTree: Boolean

            if (canUseIncremental) {
                val baseTree = repoBackend.store.flattenCommitTree(repoBackend.findCommitShaByPrefix(lastPushedHash))
                if (baseTree.isNotEmpty()) {
                    val changedPaths = mutableListOf<String>()
                    for (path in allWorkingPaths) {
                        val diskFile = fileRepo.resolveProjectFile(projectId, path) ?: continue
                        val baseEntry = baseTree[path]
                        val diskSha = runCatching { repoBackend.store.computeFileBlobSha(diskFile) }.getOrNull()
                        if (baseEntry == null || diskSha == null || !diskSha.equals(baseEntry.second, ignoreCase = true)) {
                            changedPaths.add(path)
                        }
                    }
                    val removed = baseTree.keys.filter { it !in workingSet }.toSet()
                    if (changedPaths.isEmpty() && removed.isEmpty() && state.aheadCount == 0 && state.changes.isEmpty()) {
                        return@withContext Result.failure(IllegalStateException("Nothing to push — branch '$branch' is already up to date."))
                    }
                    val collected = if (changedPaths.isNotEmpty() || removed.isNotEmpty()) {
                        collectWorkingEntries(changedPaths)
                    } else {
                        collectWorkingEntries(allWorkingPaths)
                    }.getOrElse { return@withContext Result.failure(it) }
                    textFilesToUpload = collected.first
                    binaryFilesToUpload = collected.second
                    deletedPaths = if (changedPaths.isNotEmpty() || removed.isNotEmpty()) removed else emptySet()
                    useBaseTree = changedPaths.isNotEmpty() || removed.isNotEmpty()
                } else {
                    val collected = collectWorkingEntries(allWorkingPaths).getOrElse { return@withContext Result.failure(it) }
                    textFilesToUpload = collected.first
                    binaryFilesToUpload = collected.second
                    deletedPaths = emptySet()
                    useBaseTree = false
                }
            } else {
                val collected = collectWorkingEntries(allWorkingPaths).getOrElse { return@withContext Result.failure(it) }
                textFilesToUpload = collected.first
                binaryFilesToUpload = collected.second
                deletedPaths = emptySet()
                useBaseTree = false
            }

            val pushCount = textFilesToUpload.size + binaryFilesToUpload.size + deletedPaths.size

            val pushResult = apiClient.pushTreeAtomic(
                owner = owner,
                repo = repo,
                branch = branch,
                files = textFilesToUpload,
                commitMessage = effectiveMessage,
                expectedParentSha = state.lastSyncedRemoteSha,
                force = force,
                token = token,
                deletedPaths = deletedPaths,
                useBaseTree = useBaseTree,
                binaryFiles = binaryFilesToUpload,
                onProgress = onProgress
            )
            pushResult.fold(
                onSuccess = { newSha ->
                    // Record a local commit if user pushed uncommitted external changes directly
                    if (state.changes.isNotEmpty()) {
                        runCatching { commit(projectId, effectiveMessage, "Developer") }
                    }
                    if (newSha.isNotBlank()) {
                        saveLastSyncedState(projectId, newSha, currentHeadCommitHash(projectId), branch)
                    }
                    val prefix = if (force) "Force pushed" else "Pushed"
                    Result.success("$prefix $pushCount change(s) to $owner/$repo ($branch @ ${newSha.take(7)})")
                },
                onFailure = { err ->
                    Result.failure(friendlyNetworkException(err))
                }
            )
        } catch (e: Exception) {
            Result.failure(friendlyNetworkException(e))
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
        return runCatching {
            val builder = Request.Builder()
                .url(url)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "RonIDE-Android")
            if (token.isNotBlank()) builder.header("Authorization", "Bearer ${token.trim()}")
            httpClient.newCall(builder.build()).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                val body = resp.body?.string() ?: return@runCatching null
                JSONObject(body)
            }
        }.getOrNull()
    }

    private fun friendlyNetworkException(err: Throwable): Throwable = when (err) {
        is java.net.UnknownHostException,
        is java.net.ConnectException,
        is java.net.NoRouteToHostException,
        is java.net.SocketTimeoutException ->
            IllegalStateException("No internet connection. Check your network and try again.", err)
        else -> {
            val msg = err.message.orEmpty().lowercase()
            if (msg.contains("unable to resolve host") ||
                msg.contains("network is unreachable") ||
                msg.contains("failed to connect") ||
                msg.contains("timeout")
            ) {
                IllegalStateException("No internet connection. Check your network and try again.", err)
            } else {
                err
            }
        }
    }

    private suspend fun applySnapshotToWorkingTree(projectId: String, targetFiles: Map<String, String>) {
        val currentFiles = fileRepo.listAllRelativeFiles(projectId)
        for (existing in currentFiles) {
            if (existing !in targetFiles) fileRepo.deleteFileOrFolder(projectId, existing)
        }
        for ((path, content) in targetFiles) {
            fileRepo.writeFile(projectId, path, content)
        }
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

    companion object {
        private const val REST_INLINE_TEXT_WIRE_BYTES = 1_000_000L
        private const val MAX_GITHUB_BLOB_BYTES = 100_000_000L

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
