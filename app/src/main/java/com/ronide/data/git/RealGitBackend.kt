package com.ronide.data.git

import com.ronide.data.model.GitCommit
import com.ronide.data.model.GitFileChange
import com.ronide.data.model.GitFileStatus
import com.ronide.data.model.LocalCommitFileDiff
import com.ronide.data.repository.ProjectFileRepository
import com.termux.shared.termux.TermuxConstants
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Unified real Git backend operating on standard `.git/` repositories.
 *
 * - Automatically delegates to official Termux `git` CLI (`$PREFIX/bin/git`) when installed.
 * - Falls back seamlessly to [PureGitObjectStore] (genuine Git blob/tree/commit/packfile/index)
 *   so RonIDE can detect external file-manager changes and create authentic Git commits on every
 *   device even before `pkg install git` is run.
 */
internal class RealGitBackend(
    private val workTree: File,
    private val gitBinaryOverride: File? = null
) {
    val store = PureGitObjectStore(workTree)
    val gitDir: File = store.gitDir

    data class CmdResult(val exitCode: Int, val stdout: String, val stderr: String) {
        val ok: Boolean get() = exitCode == 0
    }

    data class RealRepoSnapshot(
        val branch: String,
        val branches: List<String>,
        val headSha: String,
        val remoteUrl: String,
        val changes: List<GitFileChange>,
        val commits: List<GitCommit>,
        val usedCli: Boolean
    )

    private fun stagedCacheFile(): File = File(gitDir, "ronide/staged.paths")

    @Volatile
    private var lastBrokenCliReason: String? = null

    private fun resolveRawGitBinary(): File? {
        gitBinaryOverride?.let { return if (it.isFile && it.canExecute()) it else null }
        val termuxGit = runCatching {
            File(TermuxConstants.TERMUX_BIN_PREFIX_DIR, "git")
        }.getOrNull()
        return if (termuxGit != null && termuxGit.isFile && termuxGit.canExecute()) termuxGit else null
    }

    fun resolveGitBinary(): File? {
        val candidate = resolveRawGitBinary() ?: run {
            lastBrokenCliReason = null
            return null
        }
        val libDir = runCatching { TermuxConstants.TERMUX_LIB_PREFIX_DIR }.getOrNull()
        val cacheKey = "${candidate.absolutePath}|${candidate.lastModified()}|${candidate.length()}|${libDir?.lastModified() ?: 0L}"
        val cached = cliHealthCache[cacheKey]
        if (cached != null) {
            lastBrokenCliReason = cached.errorMessage
            return if (cached.healthy) candidate else null
        }
        val probe = runGit(candidate, listOf("--version"), timeoutSeconds = 5L)
        val result = if (probe.ok) {
            CliHealthResult(healthy = true, errorMessage = null)
        } else {
            val rawErr = probe.stderr.ifBlank { probe.stdout }.ifBlank { "exit code ${probe.exitCode}" }
            val friendly = if (rawErr.contains("libcrypto", ignoreCase = true) ||
                rawErr.contains("libssl", ignoreCase = true) ||
                rawErr.contains("CANNOT LINK EXECUTABLE", ignoreCase = true)
            ) {
                "Git CLI cannot run ($rawErr). Tap Fix Git to upgrade OpenSSL & Git."
            } else {
                "Git CLI failed to start: $rawErr"
            }
            CliHealthResult(healthy = false, errorMessage = friendly)
        }
        cliHealthCache[cacheKey] = result
        lastBrokenCliReason = result.errorMessage
        return if (result.healthy) candidate else null
    }

    fun brokenCliReason(): String? {
        resolveGitBinary()
        return lastBrokenCliReason
    }

    fun isUsingCli(): Boolean = resolveGitBinary() != null

    /**
     * Lists all working-tree files eligible to be tracked by Git (respecting `.gitignore` and keeping
     * already-tracked files), with zero binary-extension or file-size exclusions.
     */
    fun listTrackableWorkingFiles(): List<String> {
        val headSha = store.readHeadCommitSha()
        val headTree = if (!headSha.isNullOrBlank()) store.flattenCommitTree(headSha) else emptyMap()
        val ignoreMatcher = store.loadIgnoreMatcher()
        val trackedDirs = buildTrackedDirSet(headTree.keys)
        val workingFiles = linkedMapOf<String, File>()
        walkWorkingTree(workTree, "", headTree.keys, trackedDirs, ignoreMatcher, workingFiles, 0)
        return workingFiles.keys.sorted()
    }

    fun isInitialized(): Boolean = store.isValidRepo()

    fun initRepo(remoteUrl: String = "", defaultBranch: String = "main") {
        val trimmedRemote = remoteUrl.trim()
        val cleanBranch = defaultBranch.trim().ifBlank { "main" }
        val cli = resolveGitBinary()
        if (cli != null) {
            val res = runGit(cli, listOf("init", "-b", cleanBranch))
            if (!res.ok) {
                val initFallback = runGit(cli, listOf("init"))
                if (initFallback.ok) {
                    runGit(cli, listOf("symbolic-ref", "HEAD", "refs/heads/$cleanBranch"))
                }
            }
        }
        // Guarantee a valid .git/ repository (HEAD + objects + config) even if Termux git CLI failed or is absent
        if (!store.isValidRepo()) {
            store.initRepo(cleanBranch)
        }
        if (trimmedRemote.isNotEmpty()) {
            setRemoteUrl(trimmedRemote)
        }
    }

    fun setRemoteUrl(remoteUrl: String) {
        val trimmed = remoteUrl.trim()
        val cli = resolveGitBinary()
        var handledByCli = false
        if (cli != null && store.isValidRepo()) {
            val res = if (trimmed.isEmpty()) {
                runGit(cli, listOf("remote", "remove", "origin"))
            } else {
                val hasOrigin = runGit(cli, listOf("remote", "get-url", "origin")).ok
                if (hasOrigin) {
                    runGit(cli, listOf("remote", "set-url", "origin", trimmed))
                } else {
                    runGit(cli, listOf("remote", "add", "origin", trimmed))
                }
            }
            val currentOrigin = store.readRemoteOriginUrl()
            handledByCli = res.ok && (
                (trimmed.isEmpty() && currentOrigin.isEmpty()) ||
                    (trimmed.isNotEmpty() && currentOrigin == trimmed)
                )
        }
        if (!handledByCli) {
            store.writeRemoteOriginUrl(trimmed)
        }
    }

    fun loadSnapshot(): RealRepoSnapshot {
        store.invalidateCache()
        val cli = resolveGitBinary()
        return if (cli != null) {
            runCatching { loadSnapshotViaCli(cli) }.getOrElse { loadSnapshotViaPure() }
        } else {
            loadSnapshotViaPure()
        }
    }

    private fun loadSnapshotViaCli(cli: File): RealRepoSnapshot {
        val statusRes = runGit(cli, listOf("status", "--porcelain=v1", "-z", "-uall"))
        if (!statusRes.ok) {
            error("git status failed (${statusRes.exitCode}): ${statusRes.stderr}")
        }

        val branchRes = runGit(cli, listOf("symbolic-ref", "--short", "-q", "HEAD"))
        val headShaRes = runGit(cli, listOf("rev-parse", "HEAD"))
        val headSha = if (headShaRes.ok) headShaRes.stdout.trim() else ""
        val branch = when {
            branchRes.ok && branchRes.stdout.isNotBlank() -> branchRes.stdout.trim()
            headSha.length >= 7 -> "HEAD@${headSha.take(7)}"
            else -> store.readCurrentBranch()
        }

        val branchesRes = runGit(cli, listOf("branch", "--format=%(refname:short)"))
        val branches = if (branchesRes.ok) {
            branchesRes.stdout.lines().map { it.trim() }.filter { it.isNotEmpty() }.distinct().sorted()
        } else emptyList()

        val remoteRes = runGit(cli, listOf("config", "--get", "remote.origin.url"))
        val remoteUrl = if (remoteRes.ok && remoteRes.stdout.isNotBlank()) remoteRes.stdout.trim() else store.readRemoteOriginUrl()

        // Use -z for exact paths with spaces/unicode, -uall to list every untracked file individually
        val changes = parsePorcelainZChanges(cli, statusRes.stdout, headSha.isNotEmpty())

        val logRes = runGit(cli, listOf("log", "-n", "60", "--format=%h\u001F%s\u001F%an\u001F%at\u001F%P"))
        val commits = if (logRes.ok) {
            logRes.stdout.lines().mapNotNull { line ->
                if (line.isBlank()) return@mapNotNull null
                val p = line.split('\u001F')
                if (p.size < 4) return@mapNotNull null
                val ts = p[3].toLongOrNull()?.times(1000L) ?: 0L
                val parent = p.getOrNull(4)?.trim()?.substringBefore(' ')?.take(7).orEmpty()
                GitCommit(
                    hash = p[0].trim(),
                    message = p[1].trim(),
                    author = p[2].trim().ifBlank { "Developer" },
                    timestamp = ts,
                    branch = branch,
                    changedFilesCount = 0,
                    parentHash = parent
                )
            }
        } else emptyList()

        return RealRepoSnapshot(
            branch = branch,
            branches = branches.ifEmpty { listOf(branch) },
            headSha = headSha,
            remoteUrl = remoteUrl,
            changes = changes,
            commits = commits,
            usedCli = true
        )
    }

    private fun parsePorcelainZChanges(cli: File, raw: String, hasHead: Boolean): List<GitFileChange> {
        if (raw.isEmpty()) return emptyList()
        val tokens = raw.split('\u0000')
        val out = mutableListOf<GitFileChange>()
        var i = 0
        var eagerCount = 0
        while (i < tokens.size) {
            val token = tokens[i++]
            if (token.length < 4) continue
            val x = token[0]
            val y = token[1]
            val path = token.substring(3)
            if ((x == 'R' || x == 'C' || y == 'R' || y == 'C') && i < tokens.size) {
                // Skip original path token for rename/copy entries in -z format
                i++
            }
            if (shouldAlwaysSkipPath(path)) continue

            val status = when {
                x == '?' && y == '?' -> GitFileStatus.ADDED
                x == 'A' || y == 'A' -> GitFileStatus.ADDED
                x == 'D' || y == 'D' -> GitFileStatus.DELETED
                else -> GitFileStatus.MODIFIED
            }
            val isStaged = x != ' ' && x != '?'
            val loadEager = eagerCount < MAX_EAGER_DIFF_FILES
            if (loadEager) eagerCount++
            val diskFile = File(workTree, path)

            val oldContent = when {
                !loadEager || status == GitFileStatus.ADDED || !hasHead -> ""
                else -> readHeadBlobTextForUi(cli, path)
            }
            val newContent = when {
                !loadEager || status == GitFileStatus.DELETED || !diskFile.isFile -> ""
                else -> readDiskFileTextForUi(diskFile)
            }
            out.add(
                GitFileChange(
                    relativePath = path.replace('\\', '/'),
                    status = status,
                    isStaged = isStaged,
                    oldContent = oldContent,
                    newContent = newContent
                )
            )
        }
        return out.sortedBy { it.relativePath }
    }

    private fun loadSnapshotViaPure(): RealRepoSnapshot {
        val branch = store.readCurrentBranch()
        val branches = store.listLocalBranches().ifEmpty { listOf(branch) }
        val headSha = store.readHeadCommitSha().orEmpty()
        val remoteUrl = store.readRemoteOriginUrl()
        val stagedPaths = readStagedSet()

        val headTree = store.flattenCommitTree(headSha.ifBlank { null })
        val ignoreMatcher = store.loadIgnoreMatcher()

        // Walk real working tree on disk (detects ALL external changes, additions, deletions, dotfiles & binaries)
        val trackedDirs = buildTrackedDirSet(headTree.keys)
        val workingFiles = linkedMapOf<String, File>()
        walkWorkingTree(workTree, "", headTree.keys, trackedDirs, ignoreMatcher, workingFiles, 0)

        val allPaths = (headTree.keys + workingFiles.keys).sorted()
        val changes = mutableListOf<GitFileChange>()
        var eagerCount = 0
        for (path in allPaths) {
            if (shouldAlwaysSkipPath(path)) continue
            val headEntry = headTree[path]
            val diskFile = workingFiles[path]
            when {
                headEntry == null && diskFile != null -> {
                    val loadEager = eagerCount++ < MAX_EAGER_DIFF_FILES
                    changes.add(
                        GitFileChange(
                            relativePath = path,
                            status = GitFileStatus.ADDED,
                            isStaged = path in stagedPaths,
                            oldContent = "",
                            newContent = if (loadEager) readDiskFileTextForUi(diskFile) else ""
                        )
                    )
                }
                headEntry != null && diskFile == null -> {
                    val loadEager = eagerCount++ < MAX_EAGER_DIFF_FILES
                    changes.add(
                        GitFileChange(
                            relativePath = path,
                            status = GitFileStatus.DELETED,
                            isStaged = path in stagedPaths,
                            oldContent = if (loadEager) readObjectTextForUi(headEntry.second) else "",
                            newContent = ""
                        )
                    )
                }
                headEntry != null && diskFile != null -> {
                    val diskSha = runCatching { store.computeFileBlobSha(diskFile) }.getOrNull()
                    if (diskSha != null && !diskSha.equals(headEntry.second, ignoreCase = true)) {
                        val loadEager = eagerCount++ < MAX_EAGER_DIFF_FILES
                        changes.add(
                            GitFileChange(
                                relativePath = path,
                                status = GitFileStatus.MODIFIED,
                                isStaged = path in stagedPaths,
                                oldContent = if (loadEager) readObjectTextForUi(headEntry.second) else "",
                                newContent = if (loadEager) readDiskFileTextForUi(diskFile) else ""
                            )
                        )
                    }
                }
            }
        }

        val commits = readPureCommitHistory(headSha, branch, limit = 60)
        return RealRepoSnapshot(
            branch = branch,
            branches = branches,
            headSha = headSha,
            remoteUrl = remoteUrl,
            changes = changes,
            commits = commits,
            usedCli = false
        )
    }

    private fun readPureCommitHistory(headSha: String, branch: String, limit: Int): List<GitCommit> {
        if (headSha.isBlank()) return emptyList()
        val out = mutableListOf<GitCommit>()
        var cursor: String? = headSha
        val visited = HashSet<String>()
        while (!cursor.isNullOrBlank() && out.size < limit && visited.add(cursor)) {
            val c = store.parseCommit(cursor) ?: break
            out.add(
                GitCommit(
                    hash = c.shaHex.take(7),
                    message = c.message.lineSequence().firstOrNull().orEmpty().ifBlank { "(no message)" },
                    author = c.authorName,
                    timestamp = c.authorTimestampMs,
                    branch = branch,
                    changedFilesCount = 0,
                    parentHash = c.parents.firstOrNull()?.take(7).orEmpty()
                )
            )
            cursor = c.parents.firstOrNull()
        }
        return out
    }

    fun loadChangeContents(change: GitFileChange): GitFileChange {
        val cli = resolveGitBinary()
        val diskFile = File(workTree, change.relativePath)
        val oldContent = if (change.status == GitFileStatus.ADDED) {
            ""
        } else if (cli != null) {
            readHeadBlobTextForUi(cli, change.relativePath)
        } else {
            val headSha = store.readHeadCommitSha()
            val blobSha = store.flattenCommitTree(headSha)[change.relativePath]?.second
            if (blobSha != null) readObjectTextForUi(blobSha) else ""
        }
        val newContent = if (change.status == GitFileStatus.DELETED || !diskFile.isFile) {
            ""
        } else {
            readDiskFileTextForUi(diskFile)
        }
        return change.copy(oldContent = oldContent, newContent = newContent)
    }

    fun toggleStage(relativePath: String) {
        val cli = resolveGitBinary()
        if (cli != null) {
            val status = runGit(cli, listOf("status", "--porcelain=v1", "-z", "--", relativePath))
            val isCurrentlyStaged = status.ok && status.stdout.isNotEmpty() &&
                status.stdout[0] != ' ' && status.stdout[0] != '?'
            if (isCurrentlyStaged) {
                val hasHead = runGit(cli, listOf("rev-parse", "--verify", "HEAD")).ok
                if (hasHead) runGit(cli, listOf("reset", "HEAD", "--", relativePath))
                else runGit(cli, listOf("rm", "--cached", "--", relativePath))
            } else {
                val file = File(workTree, relativePath)
                if (file.exists()) runGit(cli, listOf("add", "--", relativePath))
                else runGit(cli, listOf("rm", "--cached", "--", relativePath))
            }
        } else {
            val staged = readStagedSet().toMutableSet()
            if (relativePath in staged) staged.remove(relativePath) else staged.add(relativePath)
            writeStagedSet(staged)
        }
    }

    fun stageAll(stage: Boolean) {
        val cli = resolveGitBinary()
        if (cli != null) {
            if (stage) {
                runGit(cli, listOf("add", "-A"))
            } else {
                val hasHead = runGit(cli, listOf("rev-parse", "--verify", "HEAD")).ok
                if (hasHead) runGit(cli, listOf("reset", "HEAD"))
                else runGit(cli, listOf("rm", "-r", "--cached", "."))
            }
        } else {
            if (stage) {
                val snap = loadSnapshotViaPure()
                writeStagedSet(snap.changes.map { it.relativePath }.toSet())
            } else {
                writeStagedSet(emptySet())
            }
        }
    }

    fun discardChange(relativePath: String, status: GitFileStatus): Result<Unit> {
        store.invalidateCache()
        val cleanRel = relativePath.replace('\\', '/').trimStart('/')
        if (cleanRel.isEmpty() || cleanRel.split('/').any { it == ".." }) {
            return Result.failure(IllegalArgumentException("Invalid file path: $relativePath"))
        }
        val workRootCanonical = runCatching { workTree.canonicalPath }.getOrElse {
            return Result.failure(it)
        }
        val diskFile = File(workTree, cleanRel)
        val diskCanonical = runCatching { diskFile.canonicalPath }.getOrElse {
            return Result.failure(it)
        }
        if (diskCanonical != workRootCanonical && !diskCanonical.startsWith("$workRootCanonical${File.separator}")) {
            return Result.failure(IllegalArgumentException("Path outside repository: $relativePath"))
        }

        val headSha = store.readHeadCommitSha()
        val headTree = if (!headSha.isNullOrBlank()) store.flattenCommitTree(headSha) else emptyMap()
        val headBlobSha = headTree[cleanRel]?.second
        val isTrackedInHead = headBlobSha != null

        val cli = resolveGitBinary()
        var cliOk = false
        if (cli != null) {
            cliOk = if (!isTrackedInHead) {
                val hasHead = !headSha.isNullOrBlank() || runGit(cli, listOf("rev-parse", "--verify", "HEAD")).ok
                if (hasHead) runGit(cli, listOf("reset", "HEAD", "--", cleanRel))
                else runGit(cli, listOf("rm", "--cached", "-f", "--", cleanRel))
                if (diskFile.exists()) {
                    runCatching { diskFile.deleteRecursively() }
                }
                !diskFile.exists()
            } else {
                val checkoutRes = runGit(cli, listOf("checkout", "HEAD", "--", cleanRel))
                if (checkoutRes.ok) {
                    true
                } else {
                    val restoreRes = runGit(
                        cli,
                        listOf("restore", "--source=HEAD", "--staged", "--worktree", "--", cleanRel)
                    )
                    restoreRes.ok
                }
            }
            if (cliOk && isTrackedInHead) {
                val actualSha = if (diskFile.isFile) {
                    runCatching { store.computeFileBlobSha(diskFile) }.getOrNull()
                } else null
                if (actualSha == null || !actualSha.equals(headBlobSha, ignoreCase = true)) {
                    cliOk = false
                }
            }
        }

        if (!cliOk) {
            if (!isTrackedInHead) {
                if (diskFile.exists() && !runCatching { diskFile.deleteRecursively() }.getOrDefault(false)) {
                    return Result.failure(IllegalStateException("Could not delete '$cleanRel'"))
                }
            } else {
                val blobObj = store.readObject(headBlobSha)
                    ?: return Result.failure(IllegalStateException("Could not read HEAD snapshot for '$cleanRel'"))
                val writeRes = runCatching {
                    if (diskFile.isDirectory) diskFile.deleteRecursively()
                    diskFile.parentFile?.mkdirs()
                    diskFile.writeBytes(blobObj.content)
                }
                if (writeRes.isFailure) {
                    return Result.failure(
                        writeRes.exceptionOrNull() ?: IllegalStateException("Could not restore '$cleanRel'")
                    )
                }
                if (cli != null) {
                    // Keep CLI index aligned with HEAD after pure fallback restore
                    runGit(cli, listOf("reset", "HEAD", "--", cleanRel))
                }
            }
        }

        val staged = readStagedSet().toMutableSet()
        if (staged.remove(cleanRel)) {
            writeStagedSet(staged)
        }
        store.invalidateCache()
        return Result.success(Unit)
    }

    fun commit(
        message: String,
        authorName: String,
        authorEmail: String = "dev@ronide.local"
    ): Result<String> {
        val cleanMsg = message.trim()
        if (cleanMsg.isEmpty()) return Result.failure(IllegalArgumentException("Commit message cannot be empty"))
        val cleanName = authorName.trim().ifBlank { "Developer" }
        val cleanEmail = authorEmail.trim().ifBlank { "dev@ronide.local" }

        val cli = resolveGitBinary()
        if (cli != null) {
            val snap = runCatching { loadSnapshotViaCli(cli) }.getOrNull()
            if (snap != null) {
                if (snap.changes.isEmpty()) {
                    return Result.failure(IllegalStateException("No changes to commit"))
                }
                val hasStaged = snap.changes.any { it.isStaged }
                var cliAddOk = true
                if (!hasStaged) {
                    val addRes = runGit(cli, listOf("add", "-A"))
                    cliAddOk = addRes.ok
                    if (!cliAddOk && !isCliExecFailure(addRes)) {
                        return Result.failure(IllegalStateException(addRes.stderr.ifBlank { "git add failed" }))
                    }
                }
                if (cliAddOk) {
                    val env = mapOf(
                        "GIT_AUTHOR_NAME" to cleanName,
                        "GIT_AUTHOR_EMAIL" to cleanEmail,
                        "GIT_COMMITTER_NAME" to cleanName,
                        "GIT_COMMITTER_EMAIL" to cleanEmail
                    )
                    val commitRes = runGit(cli, listOf("commit", "-m", cleanMsg), extraEnv = env)
                    if (commitRes.ok) {
                        val newSha = runGit(cli, listOf("rev-parse", "HEAD")).stdout.trim()
                        return Result.success(newSha)
                    } else if (!isCliExecFailure(commitRes)) {
                        return Result.failure(IllegalStateException(commitRes.stderr.ifBlank { commitRes.stdout }.ifBlank { "git commit failed" }))
                    }
                }
            }
        }

        // Pure-Kotlin real Git commit writing genuine blob/tree/commit objects, ref, reflog & DIRC v2 index
        val snap = loadSnapshotViaPure()
        if (snap.changes.isEmpty()) {
            return Result.failure(IllegalStateException("No changes to commit"))
        }
        val toCommit = snap.changes.filter { it.isStaged }.ifEmpty { snap.changes }
        val headSha = store.readHeadCommitSha()
        val nextTree = store.flattenCommitTree(headSha).toMutableMap()

        for (change in toCommit) {
            when (change.status) {
                GitFileStatus.DELETED -> nextTree.remove(change.relativePath)
                GitFileStatus.ADDED, GitFileStatus.MODIFIED -> {
                    val file = File(workTree, change.relativePath)
                    if (file.isFile) {
                        val bytes = file.readBytes()
                        val blobSha = store.writeObject("blob", bytes)
                        val mode = nextTree[change.relativePath]?.first ?: PureGitObjectStore.MODE_BLOB
                        nextTree[change.relativePath] = mode to blobSha
                    }
                }
            }
        }

        val treeSha = store.writeTreeRecursive(nextTree)
        val parents = if (headSha.isNullOrBlank()) emptyList() else listOf(headSha)
        val newCommitSha = store.writeCommit(treeSha, parents, cleanMsg, cleanName, cleanEmail)
        val branch = store.readCurrentBranch()
        store.updateBranchRef(
            branch = branch,
            newCommitSha = newCommitSha,
            oldSha = headSha,
            authorName = cleanName,
            authorEmail = cleanEmail,
            reflogMsg = "commit: $cleanMsg"
        )
        runCatching { store.writeIndexV2(nextTree) }
        writeStagedSet(emptySet())
        return Result.success(newCommitSha)
    }

    fun getCommitDiffs(commitShortHash: String): List<LocalCommitFileDiff> {
        val cli = resolveGitBinary()
        if (cli != null) {
            val res = runGit(cli, listOf("show", "--pretty=format:", "--name-status", commitShortHash))
            if (!res.ok) return emptyList()
            val parentSha = runGit(cli, listOf("rev-parse", "--verify", "$commitShortHash^")).let {
                if (it.ok) it.stdout.trim() else ""
            }
            return res.stdout.lines().mapNotNull { line ->
                if (line.isBlank()) return@mapNotNull null
                val parts = line.split('\t')
                if (parts.size < 2) return@mapNotNull null
                val code = parts[0].trim()
                val path = parts.last().trim()
                val status = when {
                    code.startsWith("A") -> GitFileStatus.ADDED
                    code.startsWith("D") -> GitFileStatus.DELETED
                    else -> GitFileStatus.MODIFIED
                }
                val oldText = if (status == GitFileStatus.ADDED || parentSha.isBlank()) ""
                    else readGitShowTextForUi(cli, "$parentSha:$path")
                val newText = if (status == GitFileStatus.DELETED) ""
                    else readGitShowTextForUi(cli, "$commitShortHash:$path")
                LocalCommitFileDiff(path, status, oldText, newText)
            }
        }

        val fullSha = findCommitShaByPrefix(commitShortHash) ?: return emptyList()
        val commit = store.parseCommit(fullSha) ?: return emptyList()
        val parentSha = commit.parents.firstOrNull()
        val oldTree = store.flattenCommitTree(parentSha)
        val newTree = store.flattenCommitTree(fullSha)
        val allPaths = (oldTree.keys + newTree.keys).sorted()
        return buildList {
            for (path in allPaths) {
                val oldSha = oldTree[path]?.second
                val newSha = newTree[path]?.second
                when {
                    oldSha == null && newSha != null -> add(LocalCommitFileDiff(path, GitFileStatus.ADDED, "", readObjectTextForUi(newSha)))
                    oldSha != null && newSha == null -> add(LocalCommitFileDiff(path, GitFileStatus.DELETED, readObjectTextForUi(oldSha), ""))
                    oldSha != null && newSha != null && oldSha != newSha -> add(
                        LocalCommitFileDiff(path, GitFileStatus.MODIFIED, readObjectTextForUi(oldSha), readObjectTextForUi(newSha))
                    )
                }
            }
        }
    }

    fun computeAheadCount(headSha: String, baseSha: String): Int {
        if (headSha.isBlank()) return 0
        if (baseSha.isNotBlank() && shaMatchesPrefix(headSha, baseSha)) return 0
        val cli = resolveGitBinary()
        if (cli != null && baseSha.isNotBlank()) {
            val res = runGit(cli, listOf("rev-list", "--count", "$baseSha..$headSha"))
            if (res.ok) return res.stdout.trim().toIntOrNull() ?: 0
        }
        var count = 0
        var cursor: String? = headSha
        val visited = HashSet<String>()
        while (!cursor.isNullOrBlank() && visited.add(cursor) && count < 500) {
            if (baseSha.isNotBlank() && shaMatchesPrefix(cursor, baseSha)) return count
            count++
            cursor = store.parseCommit(cursor)?.parents?.firstOrNull()
        }
        return count
    }

    fun resetToCommit(targetHash: String, hard: Boolean): Result<String> {
        val cli = resolveGitBinary()
        if (cli != null) {
            val mode = if (hard) "--hard" else "--soft"
            val res = runGit(cli, listOf("reset", mode, targetHash))
            return if (res.ok) {
                Result.success(runGit(cli, listOf("rev-parse", "HEAD")).stdout.trim())
            } else {
                Result.failure(IllegalStateException(res.stderr.ifBlank { "git reset failed" }))
            }
        }
        val fullTarget = findCommitShaByPrefix(targetHash)
            ?: return Result.failure(IllegalArgumentException("Commit '$targetHash' not found"))
        val currentHead = store.readHeadCommitSha()
        val oldTree = store.flattenCommitTree(currentHead)
        val newTree = store.flattenCommitTree(fullTarget)
        val branch = store.readCurrentBranch()
        if (store.isDetachedHead()) {
            File(gitDir, "HEAD").writeText("$fullTarget\n")
        } else {
            store.updateBranchRef(
                branch = branch,
                newCommitSha = fullTarget,
                oldSha = currentHead,
                authorName = "RonIDE",
                authorEmail = "dev@ronide.local",
                reflogMsg = "reset: moving to ${fullTarget.take(7)}"
            )
        }
        if (hard) {
            syncWorkTreeToCommitTree(oldTree, newTree)
        }
        runCatching { store.writeIndexV2(newTree) }
        writeStagedSet(emptySet())
        return Result.success(fullTarget)
    }

    fun restoreHeadToWorkTree(): Boolean {
        val cli = resolveGitBinary()
        if (cli != null) {
            val res = runGit(cli, listOf("reset", "--hard", "HEAD"))
            if (res.ok) {
                runGit(cli, listOf("clean", "-fd"))
                return true
            }
        }
        val headSha = store.readHeadCommitSha() ?: return false
        val headTree = store.flattenCommitTree(headSha)
        val ignoreMatcher = store.loadIgnoreMatcher()
        val trackedDirs = buildTrackedDirSet(headTree.keys)
        val workingFiles = linkedMapOf<String, File>()
        walkWorkingTree(workTree, "", headTree.keys, trackedDirs, ignoreMatcher, workingFiles, 0)
        for ((relPath, file) in workingFiles) {
            if (relPath !in headTree) file.delete()
        }
        for ((relPath, meta) in headTree) {
            val obj = store.readObject(meta.second) ?: continue
            val out = File(workTree, relPath)
            out.parentFile?.mkdirs()
            out.writeBytes(obj.content)
        }
        runCatching { store.writeIndexV2(headTree) }
        writeStagedSet(emptySet())
        return true
    }

    fun findCommitShaByPrefix(prefix: String): String? {
        val clean = prefix.trim().lowercase()
        if (clean.isEmpty()) return null
        if (PureGitObjectStore.isValidShaHex(clean)) return clean
        val cli = resolveGitBinary()
        if (cli != null) {
            val res = runGit(cli, listOf("rev-parse", "--verify", "$clean^{commit}"))
            if (res.ok && PureGitObjectStore.isValidShaHex(res.stdout.trim())) {
                return res.stdout.trim().lowercase()
            }
        }
        var cursor: String? = store.readHeadCommitSha()
        val visited = HashSet<String>()
        while (!cursor.isNullOrBlank() && visited.add(cursor) && visited.size < 200) {
            if (cursor.startsWith(clean)) return cursor
            cursor = store.parseCommit(cursor)?.parents?.firstOrNull()
        }
        return null
    }

    private fun syncWorkTreeToCommitTree(
        oldTree: Map<String, Pair<Int, String>>,
        newTree: Map<String, Pair<Int, String>>
    ) {
        for (path in oldTree.keys) {
            if (path !in newTree) File(workTree, path).delete()
        }
        for ((path, meta) in newTree) {
            val obj = store.readObject(meta.second) ?: continue
            val out = File(workTree, path)
            out.parentFile?.mkdirs()
            out.writeBytes(obj.content)
        }
    }

    private fun shaMatchesPrefix(a: String, b: String): Boolean =
        a.equals(b, ignoreCase = true) ||
            a.startsWith(b, ignoreCase = true) ||
            b.startsWith(a, ignoreCase = true)

    fun createBranch(branchName: String, switchImmediately: Boolean): Result<Unit> {
        val clean = branchName.trim().replace(" ", "-")
        if (clean.isEmpty()) return Result.failure(IllegalArgumentException("Branch name is required"))
        val cli = resolveGitBinary()
        if (cli != null) {
            val args = if (switchImmediately) listOf("checkout", "-b", clean) else listOf("branch", clean)
            val res = runGit(cli, args)
            return if (res.ok) Result.success(Unit)
            else Result.failure(IllegalStateException(res.stderr.ifBlank { "Failed to create branch '$clean'" }))
        }
        val headSha = store.readHeadCommitSha()
        if (!headSha.isNullOrBlank()) {
            val ref = File(gitDir, "refs/heads/$clean")
            if (ref.exists()) return Result.failure(IllegalArgumentException("Branch '$clean' already exists"))
            ref.parentFile?.mkdirs()
            ref.writeText("$headSha\n")
        }
        if (switchImmediately) {
            File(gitDir, "HEAD").writeText("ref: refs/heads/$clean\n")
        }
        return Result.success(Unit)
    }

    fun checkoutBranch(targetBranch: String): Result<Unit> {
        val cli = resolveGitBinary()
        if (cli != null) {
            val res = runGit(cli, listOf("checkout", targetBranch))
            return if (res.ok) Result.success(Unit)
            else Result.failure(IllegalStateException(res.stderr.ifBlank { "Failed to checkout '$targetBranch'" }))
        }
        val targetSha = store.resolveRef("refs/heads/$targetBranch")
            ?: return Result.failure(IllegalArgumentException("Branch '$targetBranch' not found"))
        val currentSha = store.readHeadCommitSha()
        val oldTree = store.flattenCommitTree(currentSha)
        val newTree = store.flattenCommitTree(targetSha)
        // Remove tracked files that don't exist in target branch
        for (path in oldTree.keys) {
            if (path !in newTree) File(workTree, path).delete()
        }
        // Restore target branch files
        for ((path, meta) in newTree) {
            val obj = store.readObject(meta.second) ?: continue
            val out = File(workTree, path)
            out.parentFile?.mkdirs()
            out.writeBytes(obj.content)
        }
        File(gitDir, "HEAD").writeText("ref: refs/heads/$targetBranch\n")
        runCatching { store.writeIndexV2(newTree) }
        writeStagedSet(emptySet())
        return Result.success(Unit)
    }

    fun deleteBranch(targetBranch: String): Result<Unit> {
        val cur = store.readCurrentBranch()
        if (targetBranch == cur) {
            return Result.failure(IllegalArgumentException("Cannot delete the currently checked out branch"))
        }
        val cli = resolveGitBinary()
        if (cli != null) {
            val res = runGit(cli, listOf("branch", "-D", targetBranch))
            return if (res.ok) Result.success(Unit)
            else Result.failure(IllegalStateException(res.stderr.ifBlank { "Failed to delete '$targetBranch'" }))
        }
        val ref = File(gitDir, "refs/heads/$targetBranch")
        return if (ref.exists() && ref.delete()) Result.success(Unit)
        else Result.failure(IllegalArgumentException("Branch '$targetBranch' not found"))
    }

    private fun buildTrackedDirSet(trackedPaths: Set<String>): Set<String> {
        val dirs = HashSet<String>()
        for (p in trackedPaths) {
            var slash = p.indexOf('/')
            while (slash > 0) {
                dirs.add(p.substring(0, slash))
                slash = p.indexOf('/', slash + 1)
            }
        }
        return dirs
    }

    private fun walkWorkingTree(
        dir: File,
        prefix: String,
        trackedPaths: Set<String>,
        trackedDirs: Set<String>,
        ignoreMatcher: GitIgnoreMatcher,
        out: MutableMap<String, File>,
        depth: Int
    ) {
        if (depth > MAX_WALK_DEPTH || out.size >= MAX_WORKTREE_FILES) return
        val effectiveMatcher = if (prefix.isEmpty()) {
            ignoreMatcher
        } else {
            ignoreMatcher.withExtra(store.loadScopedIgnoreRules(dir, prefix))
        }
        val children = dir.listFiles() ?: return
        for (child in children) {
            if (out.size >= MAX_WORKTREE_FILES) return
            val name = child.name
            if (name in ALWAYS_IGNORED_NAMES) continue
            val relPath = if (prefix.isEmpty()) name else "$prefix/$name"
            val isDir = child.isDirectory
            if (isDir) {
                val hasTrackedInside = relPath in trackedDirs
                if (!hasTrackedInside && effectiveMatcher.isIgnored(relPath, isDirectory = true)) {
                    continue
                }
                walkWorkingTree(child, relPath, trackedPaths, trackedDirs, effectiveMatcher, out, depth + 1)
            } else {
                val isTracked = relPath in trackedPaths
                if (!isTracked && effectiveMatcher.isIgnored(relPath, isDirectory = false)) continue
                out[relPath] = child
            }
        }
    }

    private fun readHeadBlobTextForUi(cli: File, relativePath: String): String =
        readGitShowTextForUi(cli, "HEAD:$relativePath")

    private fun readGitShowTextForUi(cli: File, objectSpec: String): String {
        val res = runGitBytes(cli, listOf("show", objectSpec), maxBytes = MAX_DIFF_TEXT_BYTES)
        if (res.first != 0) return ""
        val bytes = res.second
        return if (bytes.size >= MAX_DIFF_TEXT_BYTES) {
            "[Large file: >= ${formatBytes(bytes.size.toLong())}]"
        } else if (store.isBinaryBytes(bytes)) {
            "[Binary file: ${formatBytes(bytes.size.toLong())}]"
        } else {
            String(bytes, Charsets.UTF_8)
        }
    }

    private fun readObjectTextForUi(shaHex: String): String {
        val obj = store.readObject(shaHex) ?: return ""
        if (obj.content.size > MAX_DIFF_TEXT_BYTES || store.isBinaryBytes(obj.content)) {
            return "[Binary file: ${formatBytes(obj.content.size.toLong())}]"
        }
        return String(obj.content, Charsets.UTF_8)
    }

    private fun readDiskFileTextForUi(file: File): String {
        if (!file.isFile) return ""
        val len = file.length()
        if (len > MAX_DIFF_TEXT_BYTES) {
            return "[Large file: ${formatBytes(len)}]"
        }
        return runCatching {
            val bytes = file.readBytes()
            if (store.isBinaryBytes(bytes)) "[Binary file: ${formatBytes(len)}]"
            else String(bytes, Charsets.UTF_8)
        }.getOrDefault("[Unreadable file]")
    }

    private fun readStagedSet(): Set<String> {
        val f = stagedCacheFile()
        if (!f.isFile) return emptySet()
        return runCatching {
            f.readLines(Charsets.UTF_8).filter { it.isNotEmpty() }.toSet()
        }.getOrDefault(emptySet())
    }

    private fun writeStagedSet(paths: Set<String>) {
        val f = stagedCacheFile()
        if (paths.isEmpty()) {
            if (f.exists()) f.delete()
            return
        }
        f.parentFile?.mkdirs()
        f.writeText(paths.sorted().joinToString("\n"), Charsets.UTF_8)
    }

    /**
     * Uses real Termux `git ls-remote` to query the remote branch commit SHA.
     */
    fun fetchRemoteHeadSha(branch: String, token: String): String? {
        val cli = resolveGitBinary() ?: return null
        return withAskPass(token) { env ->
            val res = runGit(
                cli,
                listOf("ls-remote", "--heads", "origin", "refs/heads/$branch"),
                extraEnv = env,
                timeoutSeconds = 30L
            )
            if (!res.ok) null
            else res.stdout.lineSequence()
                .map { it.trim() }
                .firstOrNull { it.isNotEmpty() }
                ?.substringBefore('\t')
                ?.substringBefore(' ')
                ?.takeIf { PureGitObjectStore.isValidShaHex(it) }
                ?.lowercase()
        }
    }

    /**
     * Performs a real `git push` with native Git pack protocol — handles text, binary, large files,
     * executable modes, deletions, and full commit history identically.
     */
    fun push(
        branch: String,
        token: String,
        force: Boolean,
        onProgress: (Float?, String) -> Unit = { _, _ -> }
    ): Result<String> {
        val cli = resolveGitBinary()
            ?: return Result.failure(IllegalStateException(lastBrokenCliReason ?: "Git CLI is not available"))
        return withAskPass(token) { env ->
            val args = buildList {
                add("push")
                add("--progress")
                add("-u")
                if (force) add("--force")
                add("origin")
                add("HEAD:refs/heads/$branch")
            }
            val res = runGitStreaming(
                cli,
                args,
                extraEnv = env,
                timeoutSeconds = 600L,
                onLine = { line ->
                    val frac = parseGitTransferProgress(line, isPush = true)
                    onProgress(frac, line.take(80))
                }
            )
            if (res.ok) {
                val headSha = runGit(cli, listOf("rev-parse", "HEAD")).stdout.trim()
                Result.success(headSha)
            } else {
                val detail = res.stderr.ifBlank { res.stdout }.ifBlank { "git push failed (${res.exitCode})" }
                val lower = detail.lowercase()
                val offlineMsg = formatGitNetworkError(detail)
                when {
                    offlineMsg != null -> Result.failure(IllegalStateException(offlineMsg))
                    !force && (lower.contains("non-fast-forward") || lower.contains("fetch first") || lower.contains("[rejected]")) ->
                        Result.failure(
                            IllegalStateException("Pull required first: remote '$branch' has new commits. Please Pull before pushing.")
                        )
                    else -> Result.failure(IllegalStateException(detail.lines().takeLast(3).joinToString(" ").trim()))
                }
            }
        }
    }

    /**
     * Checks whether [commitSha] is already an ancestor of (or equal to) local HEAD using real Git.
     * Returns null if Git CLI is unavailable or the commit object is not present locally.
     */
    fun isAncestorOfHead(commitSha: String): Boolean? {
        val clean = commitSha.trim()
        if (!PureGitObjectStore.isValidShaHex(clean)) return null
        val cli = resolveGitBinary() ?: return null
        val res = runGit(cli, listOf("merge-base", "--is-ancestor", clean, "HEAD"), timeoutSeconds = 10L)
        return when (res.exitCode) {
            0 -> true
            1 -> false
            else -> null
        }
    }

    /**
     * Performs a real `git fetch` + `git merge --ff-only` / `git pull --no-edit`.
     */
    fun pull(
        branch: String,
        token: String,
        fastForwardOnly: Boolean,
        authorName: String,
        authorEmail: String = "dev@ronide.local",
        onProgress: (Float?, String) -> Unit = { _, _ -> }
    ): Result<String> {
        val cli = resolveGitBinary()
            ?: return Result.failure(IllegalStateException(lastBrokenCliReason ?: "Git CLI is not available"))
        return withAskPass(token) { baseEnv ->
            val env = baseEnv + mapOf(
                "GIT_AUTHOR_NAME" to authorName.trim().ifBlank { "Developer" },
                "GIT_AUTHOR_EMAIL" to authorEmail.trim().ifBlank { "dev@ronide.local" },
                "GIT_COMMITTER_NAME" to authorName.trim().ifBlank { "Developer" },
                "GIT_COMMITTER_EMAIL" to authorEmail.trim().ifBlank { "dev@ronide.local" }
            )
            onProgress(0.05f, "Fetching origin/$branch...")
            val fetchRes = runGitStreaming(
                cli,
                listOf("fetch", "--progress", "origin", "refs/heads/$branch:refs/remotes/origin/$branch"),
                extraEnv = env,
                timeoutSeconds = 600L,
                onLine = { line ->
                    val frac = parseGitTransferProgress(line, isPush = false)
                    onProgress(frac, line.take(80))
                }
            )
            if (!fetchRes.ok) {
                val detail = fetchRes.stderr.ifBlank { fetchRes.stdout }.ifBlank { "git fetch failed (${fetchRes.exitCode})" }
                val offlineMsg = formatGitNetworkError(detail)
                return@withAskPass Result.failure(
                    IllegalStateException(offlineMsg ?: detail.lines().takeLast(3).joinToString(" ").trim())
                )
            }

            onProgress(0.85f, if (fastForwardOnly) "Fast-forwarding..." else "Merging remote changes...")
            val mergeArgs = if (fastForwardOnly) {
                listOf("merge", "--ff-only", "refs/remotes/origin/$branch")
            } else {
                listOf("merge", "--no-edit", "refs/remotes/origin/$branch")
            }
            var mergeRes = runGit(cli, mergeArgs, extraEnv = env, timeoutSeconds = 120L)
            if (!mergeRes.ok && !fastForwardOnly &&
                mergeRes.stderr.contains("refusing to merge unrelated histories", ignoreCase = true)
            ) {
                mergeRes = runGit(
                    cli,
                    listOf("merge", "--no-edit", "--allow-unrelated-histories", "refs/remotes/origin/$branch"),
                    extraEnv = env,
                    timeoutSeconds = 120L
                )
            }
            if (!mergeRes.ok) {
                val detail = mergeRes.stderr.ifBlank { mergeRes.stdout }.ifBlank { "git merge failed (${mergeRes.exitCode})" }
                return@withAskPass Result.failure(IllegalStateException(detail.lines().takeLast(3).joinToString(" ").trim()))
            }
            val remoteSha = runGit(cli, listOf("rev-parse", "refs/remotes/origin/$branch")).stdout.trim()
            onProgress(1f, "Pull complete")
            Result.success(remoteSha)
        }
    }

    private fun formatGitNetworkError(raw: String): String? {
        val lower = raw.lowercase()
        return if (
            lower.contains("could not resolve host") ||
            lower.contains("network is unreachable") ||
            lower.contains("temporary failure in name resolution") ||
            lower.contains("failed to connect") ||
            lower.contains("connection timed out") ||
            lower.contains("couldn't connect to server") ||
            lower.contains("no route to host")
        ) {
            "No internet connection. Check your network and try again."
        } else null
    }

    private fun <T> withAskPass(token: String, block: (Map<String, String>) -> T): T {
        if (token.isBlank()) {
            return block(emptyMap())
        }
        val tmpDir = runCatching {
            TermuxConstants.TERMUX_TMP_PREFIX_DIR.apply { if (!exists()) mkdirs() }
        }.getOrNull() ?: return block(emptyMap())
        val shBin = runCatching {
            File(TermuxConstants.TERMUX_BIN_PREFIX_DIR, "sh").takeIf { it.isFile && it.canExecute() }?.absolutePath
        }.getOrNull() ?: "/system/bin/sh"
        val askPass = runCatching {
            File.createTempFile("ronide_askpass_", ".sh", tmpDir).apply {
                writeText(
                    "#!$shBin\n" +
                        "case \"\$1\" in\n" +
                        "  *Username*|*username*) printf '%s\\n' 'x-access-token' ;;\n" +
                        "  *Password*|*password*) printf '%s\\n' \"\$RONIDE_GIT_TOKEN\" ;;\n" +
                        "esac\n"
                )
                setExecutable(true, true)
                setReadable(true, true)
            }
        }.getOrNull() ?: return block(emptyMap())
        return try {
            val env = mutableMapOf(
                "GIT_ASKPASS" to askPass.absolutePath,
                "RONIDE_GIT_TOKEN" to token.trim(),
                "GIT_TERMINAL_PROMPT" to "0",
                "SSH_ASKPASS" to askPass.absolutePath
            )
            runCatching {
                val caFile = File(TermuxConstants.TERMUX_ETC_PREFIX_DIR_PATH, "tls/cert.pem")
                if (caFile.isFile) env["GIT_SSL_CAINFO"] = caFile.absolutePath
            }
            block(env)
        } finally {
            runCatching { askPass.delete() }
        }
    }

    private fun parseGitTransferProgress(line: String, isPush: Boolean): Float? {
        val pct = Regex("""(\d{1,3})%""").find(line)?.groupValues?.getOrNull(1)?.toFloatOrNull() ?: return null
        val p = (pct / 100f).coerceIn(0f, 1f)
        val lower = line.lowercase()
        return if (isPush) {
            when {
                lower.contains("counting") -> 0.05f + p * 0.15f
                lower.contains("compressing") -> 0.20f + p * 0.20f
                lower.contains("writing") -> 0.40f + p * 0.50f
                else -> 0.90f
            }
        } else {
            when {
                lower.contains("counting") -> 0.05f + p * 0.10f
                lower.contains("receiving") -> 0.15f + p * 0.50f
                lower.contains("resolving") -> 0.65f + p * 0.18f
                else -> 0.85f
            }
        }
    }

    private fun runGitStreaming(
        gitBin: File,
        args: List<String>,
        extraEnv: Map<String, String> = emptyMap(),
        timeoutSeconds: Long = 600L,
        onLine: (String) -> Unit
    ): CmdResult {
        return runCatching {
            val cmd = mutableListOf(gitBin.absolutePath, "-c", "safe.directory=*", "-c", "core.quotepath=false")
            cmd.addAll(args)
            val pb = ProcessBuilder(cmd).directory(workTree)
            applyTermuxEnv(pb.environment(), extraEnv)

            val process = pb.start()
            val errBuf = StringBuilder()
            val errThread = Thread {
                runCatching {
                    val reader = process.errorStream.bufferedReader(Charsets.UTF_8)
                    val cur = StringBuilder()
                    while (true) {
                        val ch = reader.read()
                        if (ch == -1) break
                        if (ch == '\r'.code || ch == '\n'.code) {
                            val s = cur.toString().trim()
                            cur.setLength(0)
                            if (s.isNotEmpty()) {
                                synchronized(errBuf) {
                                    if (errBuf.length < 32_000) errBuf.append(s).append('\n')
                                }
                                onLine(s)
                            }
                        } else if (cur.length < 512) {
                            cur.append(ch.toChar())
                        }
                    }
                    val tail = cur.toString().trim()
                    if (tail.isNotEmpty()) {
                        synchronized(errBuf) {
                            if (errBuf.length < 32_000) errBuf.append(tail)
                        }
                        onLine(tail)
                    }
                }
            }.apply { isDaemon = true; start() }

            val stdoutBytes = process.inputStream.use { readCapped(it, 2 * 1024 * 1024) }
            val finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
                errThread.join(500)
                return CmdResult(-1, "", "git command timed out after ${timeoutSeconds}s")
            }
            errThread.join(1500)
            val errText = synchronized(errBuf) { errBuf.toString().trim() }
            CmdResult(process.exitValue(), String(stdoutBytes, Charsets.UTF_8), errText)
        }.getOrElse { err ->
            CmdResult(-1, "", err.message ?: "Failed to invoke git")
        }
    }

    private fun applyTermuxEnv(env: MutableMap<String, String>, extraEnv: Map<String, String>) {
        env["GIT_TERMINAL_PROMPT"] = "0"
        env["LC_ALL"] = "C"
        runCatching {
            val prefix = TermuxConstants.TERMUX_PREFIX_DIR_PATH
            env["PREFIX"] = prefix
            env["HOME"] = TermuxConstants.TERMUX_HOME_DIR_PATH
            env["PATH"] = "${TermuxConstants.TERMUX_BIN_PREFIX_DIR_PATH}:${env["PATH"].orEmpty()}"
            env["LD_LIBRARY_PATH"] = "$prefix/lib"
            env["TMPDIR"] = "$prefix/tmp"
        }
        extraEnv.forEach { (k, v) -> env[k] = v }
    }

    private fun runGitBytes(
        gitBin: File,
        args: List<String>,
        extraEnv: Map<String, String> = emptyMap(),
        maxBytes: Int = 2 * 1024 * 1024,
        timeoutSeconds: Long = 15L
    ): Triple<Int, ByteArray, String> {
        return runCatching {
            val cmd = mutableListOf(gitBin.absolutePath, "-c", "safe.directory=*", "-c", "core.quotepath=false")
            cmd.addAll(args)
            val pb = ProcessBuilder(cmd).directory(workTree)
            applyTermuxEnv(pb.environment(), extraEnv)

            val process = pb.start()
            var stderrText = ""
            val errThread = Thread {
                stderrText = runCatching {
                    process.errorStream.use { String(readCapped(it, 256 * 1024), Charsets.UTF_8).trim() }
                }.getOrDefault("")
            }.apply { isDaemon = true; start() }

            val stdoutBytes = process.inputStream.use { readCapped(it, maxBytes) }
            val finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
                errThread.join(500)
                return Triple(-1, ByteArray(0), "git command timed out")
            }
            errThread.join(1000)
            Triple(process.exitValue(), stdoutBytes, stderrText)
        }.getOrElse { err ->
            Triple(-1, ByteArray(0), err.message ?: "Failed to invoke git")
        }
    }

    private fun runGit(
        gitBin: File,
        args: List<String>,
        extraEnv: Map<String, String> = emptyMap(),
        maxBytes: Int = 2 * 1024 * 1024,
        timeoutSeconds: Long = 15L
    ): CmdResult {
        val (code, outBytes, errText) = runGitBytes(gitBin, args, extraEnv, maxBytes, timeoutSeconds)
        return CmdResult(code, String(outBytes, Charsets.UTF_8), errText)
    }

    private fun isCliExecFailure(res: CmdResult): Boolean {
        if (res.exitCode == -1) return true
        val err = res.stderr.lowercase()
        return err.contains("cannot link executable") ||
            err.contains("library") && err.contains("not found") ||
            err.contains("permission denied") ||
            err.contains("no such file or directory")
    }

    private fun readCapped(stream: java.io.InputStream, maxBytes: Int): ByteArray {
        val buf = ByteArray(8192)
        val out = java.io.ByteArrayOutputStream()
        var total = 0
        while (total < maxBytes) {
            val read = stream.read(buf, 0, minOf(buf.size, maxBytes - total))
            if (read <= 0) break
            out.write(buf, 0, read)
            total += read
        }
        return out.toByteArray()
    }

    private fun formatBytes(bytes: Long): String = when {
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> "%.1f KB".format(bytes / 1024.0)
        else -> "%.2f MB".format(bytes / (1024.0 * 1024.0))
    }

    companion object {
        private data class CliHealthResult(val healthy: Boolean, val errorMessage: String?)

        private val cliHealthCache = java.util.concurrent.ConcurrentHashMap<String, CliHealthResult>()

        private const val MAX_WALK_DEPTH = 16
        private const val MAX_WORKTREE_FILES = 15_000
        private const val MAX_DIFF_TEXT_BYTES = 512_000
        private const val MAX_EAGER_DIFF_FILES = 40

        private val ALWAYS_IGNORED_NAMES = setOf(
            ProjectFileRepository.GIT_DIR,
            ProjectFileRepository.HISTORY_DIR,
            ProjectFileRepository.LEGACY_GIT_DIR,
            ProjectFileRepository.LEGACY_HISTORY_DIR,
            ProjectFileRepository.META_FILE,
            "__MACOSX"
        )

        private fun shouldAlwaysSkipPath(path: String): Boolean {
            val first = path.replace('\\', '/').trimStart('/').substringBefore('/')
            return first in ALWAYS_IGNORED_NAMES
        }
    }
}
