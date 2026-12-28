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

    fun resolveGitBinary(): File? {
        gitBinaryOverride?.let { return if (it.isFile && it.canExecute()) it else null }
        val termuxGit = runCatching {
            File(TermuxConstants.TERMUX_BIN_PREFIX_DIR, "git")
        }.getOrNull()
        return if (termuxGit != null && termuxGit.isFile && termuxGit.canExecute()) termuxGit else null
    }

    fun isUsingCli(): Boolean = resolveGitBinary() != null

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

    fun discardChange(relativePath: String, status: GitFileStatus) {
        val cli = resolveGitBinary()
        if (cli != null) {
            if (status == GitFileStatus.ADDED) {
                val hasHead = runGit(cli, listOf("rev-parse", "--verify", "HEAD")).ok
                if (hasHead) runGit(cli, listOf("reset", "HEAD", "--", relativePath))
                else runGit(cli, listOf("rm", "--cached", "-f", "--", relativePath))
                File(workTree, relativePath).delete()
            } else {
                runGit(cli, listOf("checkout", "HEAD", "--", relativePath))
            }
            return
        }

        val diskFile = File(workTree, relativePath)
        if (status == GitFileStatus.ADDED) {
            diskFile.delete()
        } else {
            val headSha = store.readHeadCommitSha()
            val tree = store.flattenCommitTree(headSha)
            val blobSha = tree[relativePath]?.second
            val blobObj = blobSha?.let { store.readObject(it) }
            if (blobObj != null) {
                diskFile.parentFile?.mkdirs()
                diskFile.writeBytes(blobObj.content)
            }
        }
        val staged = readStagedSet().toMutableSet()
        staged.remove(relativePath)
        writeStagedSet(staged)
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

    private fun runGitBytes(
        gitBin: File,
        args: List<String>,
        extraEnv: Map<String, String> = emptyMap(),
        maxBytes: Int = 2 * 1024 * 1024
    ): Triple<Int, ByteArray, String> {
        return runCatching {
            val cmd = mutableListOf(gitBin.absolutePath, "-c", "safe.directory=*", "-c", "core.quotepath=false")
            cmd.addAll(args)
            val pb = ProcessBuilder(cmd).directory(workTree)
            val env = pb.environment()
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

            val process = pb.start()
            var stderrText = ""
            val errThread = Thread {
                stderrText = runCatching {
                    process.errorStream.use { String(readCapped(it, 256 * 1024), Charsets.UTF_8).trim() }
                }.getOrDefault("")
            }.apply { isDaemon = true; start() }

            val stdoutBytes = process.inputStream.use { readCapped(it, maxBytes) }
            val finished = process.waitFor(15, TimeUnit.SECONDS)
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
        maxBytes: Int = 2 * 1024 * 1024
    ): CmdResult {
        val (code, outBytes, errText) = runGitBytes(gitBin, args, extraEnv, maxBytes)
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
