package com.ronide

import com.ronide.data.git.PureGitObjectStore
import com.ronide.data.git.RealGitBackend
import com.ronide.data.model.GitFileStatus
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.file.Files
import java.util.concurrent.TimeUnit

class RealGitBackendTest {

    private lateinit var tempDir: File
    private val noCli = File("/nonexistent/git-binary-for-pure-mode-test")

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("ronide_real_git_test_").toFile()
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    private fun pureBackend(dir: File = tempDir): RealGitBackend =
        RealGitBackend(dir, gitBinaryOverride = noCli)

    private fun findSystemGit(): File? {
        val candidates = listOf("/usr/bin/git", "/bin/git", "/usr/local/bin/git")
        return candidates.map { File(it) }.firstOrNull { it.isFile && it.canExecute() }
    }

    private fun runCmd(dir: File, vararg cmd: String): Pair<Int, String> {
        val proc = ProcessBuilder(*cmd)
            .directory(dir)
            .redirectErrorStream(true)
            .start()
        val output = proc.inputStream.bufferedReader().readText()
        val done = proc.waitFor(15, TimeUnit.SECONDS)
        if (!done) proc.destroyForcibly()
        return (if (done) proc.exitValue() else -1) to output
    }

    @Test
    fun initRepo_createsStandardGitLayout() {
        val backend = pureBackend()
        assertFalse(backend.isInitialized())
        backend.initRepo("https://github.com/user/demo.git", "main")
        assertTrue(backend.isInitialized())
        assertTrue(File(tempDir, ".git/HEAD").isFile)
        assertTrue(File(tempDir, ".git/config").isFile)
        assertTrue(File(tempDir, ".git/objects").isDirectory)
        assertTrue(File(tempDir, ".git/refs/heads").isDirectory)
        assertEquals("ref: refs/heads/main", File(tempDir, ".git/HEAD").readText().trim())
        assertEquals("https://github.com/user/demo.git", backend.store.readRemoteOriginUrl())
    }

    @Test
    fun externalChanges_detectedByRealSha1_includingSameSizeAndBinaryAndDelete() {
        val backend = pureBackend()
        backend.initRepo(defaultBranch = "main")

        // Create files directly on disk (simulating an external file manager)
        File(tempDir, "hello.txt").writeText("abc")
        File(tempDir, "sub").mkdirs()
        File(tempDir, "sub/note.md").writeText("# Title\n")
        val binaryOrig = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x00, 0x01, 0x02, 0x03)
        File(tempDir, "icon.png").writeBytes(binaryOrig)

        val snap1 = backend.loadSnapshot()
        assertEquals(3, snap1.changes.size)
        assertTrue(snap1.changes.all { it.status == GitFileStatus.ADDED })
        assertTrue(snap1.changes.first { it.relativePath == "icon.png" }.newContent.startsWith("[Binary file:"))

        val commit1 = backend.commit("Initial commit", "Alice", "alice@example.com")
        assertTrue(commit1.isSuccess)
        val c1Sha = commit1.getOrThrow()
        assertTrue(PureGitObjectStore.isValidShaHex(c1Sha))

        // Immediately clean after commit
        val snapClean = backend.loadSnapshot()
        assertTrue(snapClean.changes.isEmpty())
        assertEquals(1, snapClean.commits.size)
        assertEquals(c1Sha.take(7), snapClean.commits[0].hash)

        // Verify authentic DIRC v2 index header & trailing SHA-1 checksum
        val indexBytes = File(tempDir, ".git/index").readBytes()
        assertEquals("DIRC", String(indexBytes, 0, 4, Charsets.US_ASCII))
        assertEquals(2, ByteBuffer.wrap(indexBytes, 4, 4).int)
        assertEquals(3, ByteBuffer.wrap(indexBytes, 8, 4).int)
        val expectedChecksum = PureGitObjectStore.sha1Bytes(indexBytes.copyOfRange(0, indexBytes.size - 20))
        val actualChecksum = indexBytes.copyOfRange(indexBytes.size - 20, indexBytes.size)
        assertArrayEquals(expectedChecksum, actualChecksum)

        // External edits: same-size modification, binary byte flip, deletion, and new untracked file
        File(tempDir, "hello.txt").writeText("xyz")
        val binaryMod = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x00, 0x01, 0x02, 0xFF.toByte())
        File(tempDir, "icon.png").writeBytes(binaryMod)
        File(tempDir, "sub/note.md").delete()
        File(tempDir, "added.kt").writeText("fun main() {}\n")

        val snap2 = backend.loadSnapshot()
        val byPath = snap2.changes.associateBy { it.relativePath }
        assertEquals(4, byPath.size)
        assertEquals(GitFileStatus.MODIFIED, byPath["hello.txt"]?.status)
        assertEquals("abc", byPath["hello.txt"]?.oldContent)
        assertEquals("xyz", byPath["hello.txt"]?.newContent)
        assertEquals(GitFileStatus.MODIFIED, byPath["icon.png"]?.status)
        assertEquals(GitFileStatus.DELETED, byPath["sub/note.md"]?.status)
        assertEquals(GitFileStatus.ADDED, byPath["added.kt"]?.status)

        // Discarding modified binary restores exact original bytes
        backend.discardChange("icon.png", GitFileStatus.MODIFIED)
        assertArrayEquals(binaryOrig, File(tempDir, "icon.png").readBytes())

        // Discarding deleted file restores exact original bytes
        backend.discardChange("sub/note.md", GitFileStatus.DELETED)
        assertEquals("# Title\n", File(tempDir, "sub/note.md").readText())

        // Stage only hello.txt and commit
        backend.toggleStage("hello.txt")
        val commit2 = backend.commit("Update hello", "Alice", "alice@example.com")
        assertTrue(commit2.isSuccess)
        val snap3 = backend.loadSnapshot()
        assertEquals(listOf("added.kt"), snap3.changes.map { it.relativePath })
        assertEquals(2, snap3.commits.size)
        assertEquals(c1Sha.take(7), snap3.commits[0].parentHash)

        // Commit diff reflects only hello.txt change
        val diffs = backend.getCommitDiffs(snap3.commits[0].hash)
        assertEquals(1, diffs.size)
        assertEquals("hello.txt", diffs[0].relativePath)
        assertEquals(GitFileStatus.MODIFIED, diffs[0].status)
        assertEquals("abc", diffs[0].oldContent)
        assertEquals("xyz", diffs[0].newContent)
    }

    @Test
    fun gitignore_rootAndNested_andTrackedFilesStillDetected() {
        val backend = pureBackend()
        backend.initRepo()

        // First track tracked.log BEFORE ignoring *.log
        File(tempDir, "tracked.log").writeText("v1")
        backend.commit("Track tracked.log before ignore", "Dev")

        File(tempDir, ".gitignore").writeText(
            """
            build/
            *.log
            !important.log
            """.trimIndent() + "\n"
        )

        // Create ignored & un-ignored files externally
        File(tempDir, "build").mkdirs()
        File(tempDir, "build/out.dex").writeText("junk")
        File(tempDir, "debug.log").writeText("ignore me")
        File(tempDir, "important.log").writeText("keep me")
        File(tempDir, "app").mkdirs()
        File(tempDir, "app/.gitignore").writeText("local.tmp\n")
        File(tempDir, "app/local.tmp").writeText("nested ignore")
        File(tempDir, "app/keep.kt").writeText("class App\n")
        // Modify already-tracked file even though *.log is now ignored
        File(tempDir, "tracked.log").writeText("v2")

        val paths = backend.loadSnapshot().changes.map { it.relativePath }.toSet()
        assertTrue("important.log" in paths)
        assertTrue("app/.gitignore" in paths)
        assertTrue("app/keep.kt" in paths)
        assertTrue("tracked.log" in paths)
        assertFalse("debug.log" in paths)
        assertFalse("build/out.dex" in paths)
        assertFalse("app/local.tmp" in paths)
    }

    @Test
    fun branches_andReset_preserveRealGitState() {
        val backend = pureBackend()
        backend.initRepo()
        File(tempDir, "a.txt").writeText("main-v1")
        val c1 = backend.commit("c1", "Dev").getOrThrow()

        assertTrue(backend.createBranch("feature", switchImmediately = true).isSuccess)
        File(tempDir, "feature.txt").writeText("feat-data")
        File(tempDir, "a.txt").writeText("feature-v2")
        backend.commit("c2 feature", "Dev").getOrThrow()

        assertTrue(backend.checkoutBranch("main").isSuccess)
        assertEquals("main-v1", File(tempDir, "a.txt").readText())
        assertFalse(File(tempDir, "feature.txt").exists())
        assertEquals(listOf("feature", "main"), backend.loadSnapshot().branches)

        assertTrue(backend.checkoutBranch("feature").isSuccess)
        assertEquals("feature-v2", File(tempDir, "a.txt").readText())
        assertTrue(File(tempDir, "feature.txt").isFile)

        // Hard reset feature back to c1
        assertTrue(backend.resetToCommit(c1.take(7), hard = true).isSuccess)
        assertEquals("main-v1", File(tempDir, "a.txt").readText())
        assertFalse(File(tempDir, "feature.txt").exists())
        assertTrue(backend.loadSnapshot().changes.isEmpty())
    }

    @Test
    fun interoperability_withOfficialGitCli() {
        val gitBin = findSystemGit() ?: return // Skip gracefully if git isn't installed on runner

        // 1. Build a real repo purely with PureGitObjectStore (no git CLI)
        val pure = pureBackend()
        pure.initRepo("https://github.com/test/interop.git", "main")
        File(tempDir, "README.md").writeText("# Hello Git\n")
        File(tempDir, "src/main").mkdirs()
        File(tempDir, "src/main/App.kt").writeText("fun main() = println(\"ok\")\n")
        File(tempDir, "assets").mkdirs()
        File(tempDir, "assets/logo.bin").writeBytes(byteArrayOf(0, 1, 2, 3, 4, 5))
        pure.commit("Initial pure commit", "Tester", "tester@example.com").getOrThrow()

        // 2. Verify official git CLI recognizes the repo as clean and valid
        val (statusCode, statusOut) = runCmd(tempDir, gitBin.absolutePath, "status", "--porcelain")
        assertEquals("git status failed: $statusOut", 0, statusCode)
        assertTrue("Expected clean git status, got: $statusOut", statusOut.isBlank())

        val (fsckCode, fsckOut) = runCmd(tempDir, gitBin.absolutePath, "fsck", "--full")
        assertEquals("git fsck failed: $fsckOut", 0, fsckCode)

        val (logCode, logOut) = runCmd(tempDir, gitBin.absolutePath, "log", "--oneline")
        assertEquals("git log failed: $logOut", 0, logCode)
        assertTrue(logOut.contains("Initial pure commit"))

        // 3. Modify externally and verify BOTH CLI backend and Pure backend detect the exact same change
        File(tempDir, "README.md").writeText("# Updated Externally\n")
        val cliBackend = RealGitBackend(tempDir, gitBinaryOverride = gitBin)
        val cliSnap = cliBackend.loadSnapshot()
        val pureSnap = pure.loadSnapshot()
        assertEquals(1, cliSnap.changes.size)
        assertEquals(1, pureSnap.changes.size)
        assertEquals("README.md", cliSnap.changes[0].relativePath)
        assertEquals("README.md", pureSnap.changes[0].relativePath)
        assertEquals(GitFileStatus.MODIFIED, cliSnap.changes[0].status)
        assertEquals(GitFileStatus.MODIFIED, pureSnap.changes[0].status)

        // 4. Commit via CLI backend, verify Pure backend reads CLI commit cleanly with 0 changes
        val cliCommit = cliBackend.commit("CLI commit", "Tester", "tester@example.com")
        assertTrue(cliCommit.isSuccess)
        val afterSnap = pure.loadSnapshot()
        assertTrue(afterSnap.changes.isEmpty())
        assertEquals(2, afterSnap.commits.size)
        assertEquals("CLI commit", afterSnap.commits[0].message)
        assertNotNull(afterSnap.headSha)
    }

    @Test
    fun safeBackupText_skipsBinaryAndOversizedFiles() {
        val smallText = File(tempDir, "small.kt").apply { writeText("fun ok() = 1\n") }
        val binaryFile = File(tempDir, "app.apk").apply { writeBytes(byteArrayOf(0x50, 0x4B, 0x00, 0x04)) }
        val hugeFile = File(tempDir, "huge.log").apply { writeBytes(ByteArray(300 * 1024) { 'A'.code.toByte() }) }

        assertEquals("fun ok() = 1\n", com.ronide.data.git.LocalHistoryStore.readSafeBackupText(smallText))
        assertEquals(null, com.ronide.data.git.LocalHistoryStore.readSafeBackupText(binaryFile))
        assertEquals(null, com.ronide.data.git.LocalHistoryStore.readSafeBackupText(hugeFile))
    }

    @Test
    fun manyDeletedFiles_loadFastAndHydrateDiffLazily() {
        val pure = pureBackend()
        pure.initRepo()
        for (i in 1..55) {
            File(tempDir, "file_%02d.txt".format(i)).writeText("content $i\n")
        }
        pure.commit("Seed 55 files", "Dev").getOrThrow()

        // Delete all 55 files externally
        for (i in 1..55) {
            File(tempDir, "file_%02d.txt".format(i)).delete()
        }

        val snap = pure.loadSnapshot()
        assertEquals(55, snap.changes.size)
        // Only the first 40 files load diff content eagerly
        val eagerLoaded = snap.changes.count { it.oldContent.isNotEmpty() }
        assertEquals(40, eagerLoaded)

        // Any lazily skipped file hydrates cleanly on demand
        val last = snap.changes.last()
        assertEquals("", last.oldContent)
        val hydrated = pure.loadChangeContents(last)
        assertEquals("content 55\n", hydrated.oldContent)
    }

    @Test
    fun brokenGitCli_fallsBackCleanlyForInitRemoteStatusAndCommit() {
        val fakeGit = File(tempDir, "broken_git.sh").apply {
            writeText("#!/bin/sh\necho 'CANNOT LINK EXECUTABLE' >&2\nexit 127\n")
            setExecutable(true)
        }
        val repoDir = File(tempDir, "cloned_repo").apply { mkdirs() }
        val backend = RealGitBackend(repoDir, gitBinaryOverride = fakeGit)

        backend.initRepo("https://github.com/user/demo.git", defaultBranch = "master")
        assertTrue(backend.isInitialized())
        assertEquals("master", backend.store.readCurrentBranch())
        assertEquals("https://github.com/user/demo.git", backend.store.readRemoteOriginUrl())

        backend.setRemoteUrl("https://github.com/user/renamed.git")
        assertEquals("https://github.com/user/renamed.git", backend.store.readRemoteOriginUrl())

        File(repoDir, "index.html").writeText("<h1>hi</h1>\n")
        val snap = backend.loadSnapshot()
        assertEquals("master", snap.branch)
        assertEquals("https://github.com/user/renamed.git", snap.remoteUrl)
        assertEquals(1, snap.changes.size)
        assertEquals("index.html", snap.changes[0].relativePath)

        val commitRes = backend.commit("Clone user/renamed (master)", "Tester")
        assertTrue("Expected fallback commit to succeed: ${commitRes.exceptionOrNull()}", commitRes.isSuccess)
        assertTrue(backend.loadSnapshot().changes.isEmpty())
    }

    @Test
    fun discardChange_restoresModifiedDeletedAndAddedEvenWithBrokenCli() {
        val fakeGit = File(tempDir, "broken_git_discard.sh").apply {
            writeText("#!/bin/sh\necho 'CANNOT LINK EXECUTABLE' >&2\nexit 127\n")
            setExecutable(true)
        }
        val repoDir = File(tempDir, "discard_repo").apply { mkdirs() }
        val backend = RealGitBackend(repoDir, gitBinaryOverride = fakeGit)
        backend.initRepo("", defaultBranch = "main")

        File(repoDir, "mod.txt").writeText("original\n")
        File(repoDir, "del.txt").writeText("keep me\n")
        backend.commit("initial", "Tester").getOrThrow()

        // Modify one tracked file, delete another, add an untracked file (and stage it)
        File(repoDir, "mod.txt").writeText("changed externally\n")
        File(repoDir, "del.txt").delete()
        File(repoDir, "added.txt").writeText("temp\n")
        backend.toggleStage("added.txt")
        backend.toggleStage("mod.txt")

        assertEquals(3, backend.loadSnapshot().changes.size)

        assertTrue(backend.discardChange("mod.txt", GitFileStatus.MODIFIED).isSuccess)
        assertEquals("original\n", File(repoDir, "mod.txt").readText())

        assertTrue(backend.discardChange("del.txt", GitFileStatus.DELETED).isSuccess)
        assertEquals("keep me\n", File(repoDir, "del.txt").readText())

        assertTrue(backend.discardChange("added.txt", GitFileStatus.ADDED).isSuccess)
        assertFalse(File(repoDir, "added.txt").exists())

        assertTrue("Expected clean working tree after discarding all changes", backend.loadSnapshot().changes.isEmpty())
    }

    @Test
    fun brokenGitCli_reportsActionableLibcryptoMessage() {
        val fakeGit = File(tempDir, "broken_git_libcrypto.sh").apply {
            writeText(
                "#!/bin/sh\n" +
                    "echo 'CANNOT LINK EXECUTABLE \"/data/data/com.termux/files/usr/bin/git\": library \"libcrypto.so.4\" not found' >&2\n" +
                    "exit 1\n"
            )
            setExecutable(true)
        }
        val repoDir = File(tempDir, "libcrypto_repo").apply { mkdirs() }
        val backend = RealGitBackend(repoDir, gitBinaryOverride = fakeGit)

        assertFalse(backend.isUsingCli())
        val reason = backend.brokenCliReason()
        assertNotNull(reason)
        assertTrue("Expected libcrypto detail in '$reason'", reason!!.contains("libcrypto.so.4"))
        assertTrue("Expected actionable Fix Git hint in '$reason'", reason.contains("Fix Git"))
    }

    @Test
    fun listTrackableWorkingFiles_includesBinaryAndLargeFiles_respectsGitignore() {
        val backend = pureBackend()
        backend.initRepo()

        File(tempDir, ".gitignore").writeText("ignored.bin\nbuild/\n")
        File(tempDir, "src.kt").writeText("fun main() {}\n")
        File(tempDir, "app.apk").writeBytes(byteArrayOf(0x50, 0x4B, 0x00, 0x04))
        File(tempDir, "large.dat").writeBytes(ByteArray(1_200_000) { (it % 251).toByte() })
        File(tempDir, "ignored.bin").writeBytes(byteArrayOf(1, 2, 3))
        File(tempDir, "build").mkdirs()
        File(tempDir, "build/output.jar").writeBytes(byteArrayOf(4, 5, 6))

        val files = backend.listTrackableWorkingFiles().toSet()
        assertTrue(".gitignore" in files)
        assertTrue("src.kt" in files)
        assertTrue("app.apk" in files)
        assertTrue("large.dat" in files)
        assertFalse("ignored.bin" in files)
        assertFalse("build/output.jar" in files)
    }

    @Test
    fun isAncestorOfHead_distinguishesBehindVsAheadCommits() {
        val pure = pureBackend()
        pure.initRepo()
        File(tempDir, "a.txt").writeText("v1\n")
        val c1 = pure.commit("c1", "Dev").getOrThrow()
        assertEquals(null, pure.isAncestorOfHead(c1))

        val gitBin = findSystemGit() ?: return
        val cli = RealGitBackend(tempDir, gitBinaryOverride = gitBin)
        File(tempDir, "a.txt").writeText("v2\n")
        val c2 = cli.commit("c2", "Dev").getOrThrow()

        // c1 and c2 are both ancestors of (or equal to) HEAD -> no pull required
        assertEquals(true, cli.isAncestorOfHead(c1))
        assertEquals(true, cli.isAncestorOfHead(c2))

        // Create a commit on another branch that is NOT in main's HEAD -> pull required
        cli.createBranch("other", switchImmediately = true).getOrThrow()
        File(tempDir, "other.txt").writeText("remote\n")
        val cOther = cli.commit("other commit", "Dev").getOrThrow()
        cli.checkoutBranch("main").getOrThrow()
        assertEquals(false, cli.isAncestorOfHead(cOther))
    }
}
