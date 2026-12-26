package com.ronide.data.git

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.zip.Deflater
import java.util.zip.Inflater

/**
 * Pure-Kotlin standard Git object, packfile (v2 + OFS/REF deltas), tree, commit,
 * ref, reflog, DIRC v2 index, and `.gitignore` implementation.
 *
 * Reads and writes 100% authentic `.git/` repositories compatible with official `git` CLI.
 */
internal class PureGitObjectStore(val workTree: File) {

    val gitDir: File = File(workTree, ".git")
    private val objectsDir: File = File(gitDir, "objects")
    private val packDir: File = File(objectsDir, "pack")

    data class GitObject(val type: String, val content: ByteArray) {
        override fun equals(other: Any?): Boolean =
            this === other || (other is GitObject && type == other.type && content.contentEquals(other.content))
        override fun hashCode(): Int = 31 * type.hashCode() + content.contentHashCode()
    }

    data class TreeEntry(val mode: Int, val name: String, val shaHex: String) {
        val isDirectory: Boolean get() = mode == MODE_TREE
        val isGitlink: Boolean get() = mode == MODE_GITLINK
    }

    data class CommitObject(
        val shaHex: String,
        val treeSha: String,
        val parents: List<String>,
        val authorName: String,
        val authorEmail: String,
        val authorTimestampMs: Long,
        val message: String
    )

    data class IndexEntry(
        val path: String,
        val mode: Int,
        val shaHex: String,
        val sizeBytes: Long,
        val mtimeSec: Long,
        val mtimeNsec: Int
    )

    private class PackIndex(val idxFile: File, val packFile: File) {
        private val fanout = IntArray(256)
        private val objectCount: Int
        private val shaOffset: Long
        private val crcOffset: Long
        private val offsetTableOffset: Long
        private val largeOffsetTableOffset: Long

        init {
            RandomAccessFile(idxFile, "r").use { raf ->
                val magic = ByteArray(4)
                raf.readFully(magic)
                val isV2 = magic[0] == 0xFF.toByte() && magic[1] == 0x74.toByte() &&
                    magic[2] == 0x4F.toByte() && magic[3] == 0x63.toByte()
                if (!isV2) error("Unsupported pack index format: ${idxFile.name}")
                val version = raf.readInt()
                if (version != 2) error("Unsupported pack index version $version")
                for (i in 0 until 256) fanout[i] = raf.readInt()
                objectCount = fanout[255]
                shaOffset = 8L + 256L * 4L
                crcOffset = shaOffset + objectCount.toLong() * 20L
                offsetTableOffset = crcOffset + objectCount.toLong() * 4L
                largeOffsetTableOffset = offsetTableOffset + objectCount.toLong() * 4L
            }
        }

        fun findOffset(shaBytes: ByteArray): Long? {
            val first = shaBytes[0].toInt() and 0xFF
            var lo = if (first == 0) 0 else fanout[first - 1]
            var hi = fanout[first] - 1
            if (lo > hi) return null
            RandomAccessFile(idxFile, "r").use { raf ->
                val entrySha = ByteArray(20)
                while (lo <= hi) {
                    val mid = (lo + hi) ushr 1
                    raf.seek(shaOffset + mid.toLong() * 20L)
                    raf.readFully(entrySha)
                    val cmp = compareUnsigned20(entrySha, shaBytes)
                    when {
                        cmp == 0 -> {
                            raf.seek(offsetTableOffset + mid.toLong() * 4L)
                            val raw = raf.readInt().toLong() and 0xFFFFFFFFL
                            return if ((raw and 0x80000000L) == 0L) {
                                raw
                            } else {
                                val largeIdx = raw and 0x7FFFFFFFL
                                raf.seek(largeOffsetTableOffset + largeIdx * 8L)
                                raf.readLong()
                            }
                        }
                        cmp < 0 -> lo = mid + 1
                        else -> hi = mid - 1
                    }
                }
            }
            return null
        }

        private fun compareUnsigned20(a: ByteArray, b: ByteArray): Int {
            for (i in 0 until 20) {
                val ai = a[i].toInt() and 0xFF
                val bi = b[i].toInt() and 0xFF
                if (ai != bi) return ai - bi
            }
            return 0
        }
    }

    private var cachedPacks: List<PackIndex>? = null

    private fun packIndexes(): List<PackIndex> {
        cachedPacks?.let { return it }
        val loaded = if (packDir.isDirectory) {
            packDir.listFiles { f -> f.isFile && f.name.endsWith(".idx") }
                ?.mapNotNull { idx ->
                    val pack = File(packDir, idx.name.removeSuffix(".idx") + ".pack")
                    if (pack.isFile) runCatching { PackIndex(idx, pack) }.getOrNull() else null
                }
                .orEmpty()
        } else emptyList()
        cachedPacks = loaded
        return loaded
    }

    fun invalidateCache() {
        cachedPacks = null
    }

    fun isValidRepo(): Boolean = File(gitDir, "HEAD").isFile && objectsDir.isDirectory

    fun initRepo(defaultBranch: String = "main") {
        File(objectsDir, "info").mkdirs()
        File(objectsDir, "pack").mkdirs()
        File(gitDir, "refs/heads").mkdirs()
        File(gitDir, "refs/tags").mkdirs()
        val head = File(gitDir, "HEAD")
        if (!head.exists()) head.writeText("ref: refs/heads/$defaultBranch\n")
        val config = File(gitDir, "config")
        if (!config.exists()) {
            config.writeText(
                "[core]\n\trepositoryformatversion = 0\n\tfilemode = false\n\tbare = false\n"
            )
        }
        val desc = File(gitDir, "description")
        if (!desc.exists()) desc.writeText("Unnamed repository; managed by RonIDE.\n")
    }

    fun readCurrentBranch(): String {
        val head = File(gitDir, "HEAD")
        if (!head.isFile) return "main"
        val raw = head.readText().trim()
        return if (raw.startsWith("ref: refs/heads/")) {
            raw.removePrefix("ref: refs/heads/").trim().ifBlank { "main" }
        } else if (raw.length >= 7) {
            "HEAD@${raw.take(7)}"
        } else "main"
    }

    fun isDetachedHead(): Boolean {
        val head = File(gitDir, "HEAD")
        if (!head.isFile) return false
        return !head.readText().trim().startsWith("ref:")
    }

    fun readHeadCommitSha(): String? {
        val head = File(gitDir, "HEAD")
        if (!head.isFile) return null
        val raw = head.readText().trim()
        return if (raw.startsWith("ref:")) {
            val ref = raw.removePrefix("ref:").trim()
            resolveRef(ref)
        } else if (isValidShaHex(raw)) raw.lowercase() else null
    }

    fun resolveRef(refName: String): String? {
        val refFile = File(gitDir, refName)
        if (refFile.isFile) {
            val text = refFile.readText().trim()
            if (text.startsWith("ref:")) {
                return resolveRef(text.removePrefix("ref:").trim())
            }
            if (isValidShaHex(text)) return text.lowercase()
        }
        val packed = File(gitDir, "packed-refs")
        if (packed.isFile) {
            runCatching {
                for (line in packed.readLines()) {
                    val trimmed = line.trim()
                    if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith("^")) continue
                    val parts = trimmed.split(' ', limit = 2)
                    if (parts.size == 2 && parts[1].trim() == refName && isValidShaHex(parts[0])) {
                        return parts[0].lowercase()
                    }
                }
            }
        }
        return null
    }

    fun listLocalBranches(): List<String> {
        val names = linkedSetOf<String>()
        val headsDir = File(gitDir, "refs/heads")
        if (headsDir.isDirectory) {
            headsDir.walkTopDown()
                .filter { it.isFile }
                .forEach { f ->
                    names.add(f.relativeTo(headsDir).path.replace(File.separatorChar, '/'))
                }
        }
        val packed = File(gitDir, "packed-refs")
        if (packed.isFile) {
            runCatching {
                for (line in packed.readLines()) {
                    val trimmed = line.trim()
                    if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith("^")) continue
                    val ref = trimmed.substringAfter(' ', "").trim()
                    if (ref.startsWith("refs/heads/")) {
                        names.add(ref.removePrefix("refs/heads/"))
                    }
                }
            }
        }
        if (!isDetachedHead()) {
            val cur = readCurrentBranch()
            if (cur.isNotBlank() && !cur.startsWith("HEAD@")) names.add(cur)
        }
        return names.sorted()
    }

    fun readRemoteOriginUrl(): String {
        val cfg = File(gitDir, "config")
        if (!cfg.isFile) return ""
        return runCatching {
            var inOrigin = false
            for (rawLine in cfg.readLines()) {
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

    fun writeRemoteOriginUrl(url: String) {
        val cfg = File(gitDir, "config")
        val existing = if (cfg.isFile) cfg.readLines().toMutableList() else mutableListOf(
            "[core]", "\trepositoryformatversion = 0", "\tfilemode = false", "\tbare = false"
        )
        val trimmed = url.trim()
        val out = mutableListOf<String>()
        var inOrigin = false
        var wroteOrigin = false
        var i = 0
        while (i < existing.size) {
            val line = existing[i]
            val t = line.trim()
            if (t.startsWith("[")) {
                inOrigin = t.equals("[remote \"origin\"]", ignoreCase = true)
                if (inOrigin && trimmed.isEmpty()) {
                    i++
                    while (i < existing.size && !existing[i].trim().startsWith("[")) i++
                    continue
                }
                if (inOrigin) {
                    wroteOrigin = true
                    out.add(line)
                    out.add("\turl = $trimmed")
                    out.add("\tfetch = +refs/heads/*:refs/remotes/origin/*")
                    i++
                    while (i < existing.size && !existing[i].trim().startsWith("[")) i++
                    continue
                }
            }
            out.add(line)
            i++
        }
        if (!wroteOrigin && trimmed.isNotEmpty()) {
            out.add("[remote \"origin\"]")
            out.add("\turl = $trimmed")
            out.add("\tfetch = +refs/heads/*:refs/remotes/origin/*")
        }
        cfg.writeText(out.joinToString("\n") + "\n")
    }

    fun readObject(shaHex: String): GitObject? {
        val clean = shaHex.trim().lowercase()
        if (!isValidShaHex(clean)) return null
        val loose = File(objectsDir, "${clean.substring(0, 2)}/${clean.substring(2)}")
        if (loose.isFile) {
            return runCatching {
                val raw = inflateAll(loose.readBytes())
                val nulIdx = raw.indexOf(0.toByte())
                if (nulIdx <= 0) return@runCatching null
                val header = String(raw, 0, nulIdx, Charsets.US_ASCII)
                val type = header.substringBefore(' ')
                val content = raw.copyOfRange(nulIdx + 1, raw.size)
                GitObject(type, content)
            }.getOrNull()
        }
        val shaBytes = hexToBytes(clean)
        for (packIdx in packIndexes()) {
            val off = packIdx.findOffset(shaBytes) ?: continue
            val obj = runCatching { readPackObjectAt(packIdx.packFile, off) }.getOrNull()
            if (obj != null) return obj
        }
        return null
    }

    private fun readPackObjectAt(packFile: File, offset: Long): GitObject {
        RandomAccessFile(packFile, "r").use { raf ->
            return readPackObjectFromRaf(raf, packFile, offset)
        }
    }

    private fun readPackObjectFromRaf(raf: RandomAccessFile, packFile: File, offset: Long): GitObject {
        raf.seek(offset)
        var b = raf.readUnsignedByte()
        val typeCode = (b ushr 4) and 0x07
        var expectedSize = (b and 0x0F).toLong()
        var shift = 4
        while ((b and 0x80) != 0) {
            b = raf.readUnsignedByte()
            expectedSize = expectedSize or ((b and 0x7F).toLong() shl shift)
            shift += 7
        }

        return when (typeCode) {
            1 -> GitObject("commit", inflateFromRaf(raf, expectedSize.toInt()))
            2 -> GitObject("tree", inflateFromRaf(raf, expectedSize.toInt()))
            3 -> GitObject("blob", inflateFromRaf(raf, expectedSize.toInt()))
            4 -> GitObject("tag", inflateFromRaf(raf, expectedSize.toInt()))
            6 -> {
                // OBJ_OFS_DELTA
                var neg = raf.readUnsignedByte().toLong()
                var dist = neg and 0x7FL
                while ((neg and 0x80L) != 0L) {
                    neg = raf.readUnsignedByte().toLong()
                    dist = ((dist + 1L) shl 7) or (neg and 0x7FL)
                }
                val deltaData = inflateFromRaf(raf, expectedSize.toInt())
                val baseObj = readPackObjectFromRaf(raf, packFile, offset - dist)
                GitObject(baseObj.type, applyDelta(baseObj.content, deltaData))
            }
            7 -> {
                // OBJ_REF_DELTA
                val baseShaBytes = ByteArray(20)
                raf.readFully(baseShaBytes)
                val baseShaHex = bytesToHex(baseShaBytes)
                val deltaData = inflateFromRaf(raf, expectedSize.toInt())
                val baseObj = readObject(baseShaHex) ?: error("Missing delta base $baseShaHex")
                GitObject(baseObj.type, applyDelta(baseObj.content, deltaData))
            }
            else -> error("Unsupported pack object type $typeCode")
        }
    }

    private fun inflateFromRaf(raf: RandomAccessFile, expectedSize: Int): ByteArray {
        val inflater = Inflater()
        try {
            val inBuf = ByteArray(8192)
            val outBuf = ByteArray(8192)
            val baos = ByteArrayOutputStream(expectedSize.coerceIn(64, 4 * 1024 * 1024))
            while (!inflater.finished()) {
                if (inflater.needsInput()) {
                    val read = raf.read(inBuf)
                    if (read <= 0) break
                    inflater.setInput(inBuf, 0, read)
                }
                val count = inflater.inflate(outBuf)
                if (count > 0) baos.write(outBuf, 0, count)
                else if (inflater.needsDictionary()) break
            }
            return baos.toByteArray()
        } finally {
            inflater.end()
        }
    }

    private fun applyDelta(base: ByteArray, delta: ByteArray): ByteArray {
        var pos = 0
        // Source size varint
        while (pos < delta.size && (delta[pos].toInt() and 0x80) != 0) pos++
        pos++
        // Target size varint
        var targetSize = 0
        var shift = 0
        while (pos < delta.size) {
            val byte = delta[pos++].toInt() and 0xFF
            targetSize = targetSize or ((byte and 0x7F) shl shift)
            if ((byte and 0x80) == 0) break
            shift += 7
        }
        val out = ByteArray(targetSize)
        var outPos = 0
        while (pos < delta.size) {
            val cmd = delta[pos++].toInt() and 0xFF
            if ((cmd and 0x80) != 0) {
                var copyOff = 0
                var copySize = 0
                if ((cmd and 0x01) != 0) copyOff = copyOff or (delta[pos++].toInt() and 0xFF)
                if ((cmd and 0x02) != 0) copyOff = copyOff or ((delta[pos++].toInt() and 0xFF) shl 8)
                if ((cmd and 0x04) != 0) copyOff = copyOff or ((delta[pos++].toInt() and 0xFF) shl 16)
                if ((cmd and 0x08) != 0) copyOff = copyOff or ((delta[pos++].toInt() and 0xFF) shl 24)
                if ((cmd and 0x10) != 0) copySize = copySize or (delta[pos++].toInt() and 0xFF)
                if ((cmd and 0x20) != 0) copySize = copySize or ((delta[pos++].toInt() and 0xFF) shl 8)
                if ((cmd and 0x40) != 0) copySize = copySize or ((delta[pos++].toInt() and 0xFF) shl 16)
                if (copySize == 0) copySize = 0x10000
                System.arraycopy(base, copyOff, out, outPos, copySize)
                outPos += copySize
            } else if (cmd > 0) {
                System.arraycopy(delta, pos, out, outPos, cmd)
                pos += cmd
                outPos += cmd
            }
        }
        return if (outPos == out.size) out else out.copyOf(outPos)
    }

    fun writeObject(type: String, content: ByteArray): String {
        val header = "$type ${content.size}\u0000".toByteArray(Charsets.US_ASCII)
        val full = ByteArray(header.size + content.size)
        System.arraycopy(header, 0, full, 0, header.size)
        System.arraycopy(content, 0, full, header.size, content.size)
        val shaHex = sha1Hex(full)
        val outFile = File(objectsDir, "${shaHex.substring(0, 2)}/${shaHex.substring(2)}")
        if (!outFile.exists()) {
            outFile.parentFile?.mkdirs()
            val compressed = deflateAll(full)
            val tmp = File(outFile.parentFile, ".tmp_${outFile.name}_${System.nanoTime()}")
            tmp.writeBytes(compressed)
            if (!tmp.renameTo(outFile)) {
                outFile.writeBytes(compressed)
                tmp.delete()
            }
        }
        return shaHex
    }

    fun parseTree(treeSha: String): List<TreeEntry> {
        val obj = readObject(treeSha) ?: return emptyList()
        if (obj.type != "tree") return emptyList()
        val data = obj.content
        val entries = mutableListOf<TreeEntry>()
        var pos = 0
        while (pos < data.size) {
            val sp = indexOfByte(data, ' '.code.toByte(), pos)
            if (sp < 0) break
            val modeStr = String(data, pos, sp - pos, Charsets.US_ASCII)
            val mode = modeStr.toIntOrNull(8) ?: MODE_FILE
            val nul = indexOfByte(data, 0.toByte(), sp + 1)
            if (nul < 0 || nul + 21 > data.size) break
            val name = String(data, sp + 1, nul - sp - 1, Charsets.UTF_8)
            val shaBytes = data.copyOfRange(nul + 1, nul + 21)
            entries.add(TreeEntry(mode, name, bytesToHex(shaBytes)))
            pos = nul + 21
        }
        return entries
    }

    /**
     * Flattens a commit's tree into a map of `relative/path -> (mode, blobShaHex)`.
     */
    fun flattenCommitTree(commitSha: String?): Map<String, Pair<Int, String>> {
        if (commitSha.isNullOrBlank()) return emptyMap()
        val commit = parseCommit(commitSha) ?: return emptyMap()
        val out = linkedMapOf<String, Pair<Int, String>>()
        fun walkTree(treeSha: String, prefix: String) {
            for (entry in parseTree(treeSha)) {
                if (entry.isGitlink) continue
                val path = if (prefix.isEmpty()) entry.name else "$prefix/${entry.name}"
                if (entry.isDirectory) {
                    walkTree(entry.shaHex, path)
                } else {
                    out[path] = entry.mode to entry.shaHex
                }
            }
        }
        walkTree(commit.treeSha, "")
        return out
    }

    fun writeTreeRecursive(files: Map<String, Pair<Int, String>>): String {
        val rootChildren = mutableMapOf<String, Any>() // String -> Pair(mode, sha) or MutableMap
        @Suppress("UNCHECKED_CAST")
        for ((relPath, meta) in files) {
            val parts = relPath.split('/').filter { it.isNotEmpty() }
            if (parts.isEmpty()) continue
            var node = rootChildren
            for (i in 0 until parts.size - 1) {
                val seg = parts[i]
                node = node.getOrPut(seg) { mutableMapOf<String, Any>() } as MutableMap<String, Any>
            }
            node[parts.last()] = meta
        }

        @Suppress("UNCHECKED_CAST")
        fun writeNode(node: Map<String, Any>): String {
            val sortedEntries = node.entries.sortedWith { a, b ->
                val aKey = if (a.value is Map<*, *>) "${a.key}/" else a.key
                val bKey = if (b.value is Map<*, *>) "${b.key}/" else b.key
                aKey.compareTo(bKey)
            }
            val baos = ByteArrayOutputStream()
            for ((name, value) in sortedEntries) {
                val (mode, shaHex) = if (value is Map<*, *>) {
                    MODE_TREE to writeNode(value as Map<String, Any>)
                } else {
                    value as Pair<Int, String>
                }
                val modeStr = mode.toString(8)
                baos.write("$modeStr $name\u0000".toByteArray(Charsets.UTF_8))
                baos.write(hexToBytes(shaHex))
            }
            return writeObject("tree", baos.toByteArray())
        }

        return writeNode(rootChildren)
    }

    fun parseCommit(shaHex: String): CommitObject? {
        val obj = readObject(shaHex) ?: return null
        if (obj.type != "commit") return null
        val text = String(obj.content, Charsets.UTF_8)
        val splitIdx = text.indexOf("\n\n")
        val header = if (splitIdx >= 0) text.substring(0, splitIdx) else text
        val message = if (splitIdx >= 0) text.substring(splitIdx + 2).trim() else ""
        var treeSha = ""
        val parents = mutableListOf<String>()
        var authorName = "Developer"
        var authorEmail = ""
        var authorTsMs = 0L
        for (line in header.lines()) {
            when {
                line.startsWith("tree ") -> treeSha = line.removePrefix("tree ").trim()
                line.startsWith("parent ") -> parents.add(line.removePrefix("parent ").trim())
                line.startsWith("author ") -> {
                    val rest = line.removePrefix("author ")
                    val lt = rest.indexOf('<')
                    val gt = rest.indexOf('>')
                    if (lt >= 0 && gt > lt) {
                        authorName = rest.substring(0, lt).trim().ifBlank { "Developer" }
                        authorEmail = rest.substring(lt + 1, gt).trim()
                        val tsPart = rest.substring(gt + 1).trim().substringBefore(' ').toLongOrNull()
                        if (tsPart != null) authorTsMs = tsPart * 1000L
                    }
                }
            }
        }
        return CommitObject(
            shaHex = shaHex.lowercase(),
            treeSha = treeSha,
            parents = parents,
            authorName = authorName,
            authorEmail = authorEmail,
            authorTimestampMs = authorTsMs,
            message = message
        )
    }

    fun writeCommit(
        treeSha: String,
        parentShas: List<String>,
        message: String,
        authorName: String,
        authorEmail: String
    ): String {
        val cleanName = authorName.trim().ifBlank { "Developer" }
        val cleanEmail = authorEmail.trim().ifBlank { "dev@ronide.local" }
        val sec = System.currentTimeMillis() / 1000L
        val body = buildString {
            append("tree ").append(treeSha).append('\n')
            for (p in parentShas) {
                if (isValidShaHex(p)) append("parent ").append(p.lowercase()).append('\n')
            }
            append("author ").append(cleanName).append(" <").append(cleanEmail).append("> ")
                .append(sec).append(" +0000\n")
            append("committer ").append(cleanName).append(" <").append(cleanEmail).append("> ")
                .append(sec).append(" +0000\n\n")
            append(message.trim()).append('\n')
        }
        return writeObject("commit", body.toByteArray(Charsets.UTF_8))
    }

    fun updateBranchRef(branch: String, newCommitSha: String, oldSha: String?, authorName: String, authorEmail: String, reflogMsg: String) {
        val refFile = File(gitDir, "refs/heads/$branch")
        refFile.parentFile?.mkdirs()
        refFile.writeText("$newCommitSha\n")

        val sec = System.currentTimeMillis() / 1000L
        val prev = oldSha?.takeIf { isValidShaHex(it) } ?: ZERO_SHA
        val logLine = "$prev $newCommitSha ${authorName.ifBlank { "Developer" }} <${authorEmail.ifBlank { "dev@ronide.local" }}> $sec +0000\t$reflogMsg\n"
        runCatching {
            val headLog = File(gitDir, "logs/HEAD")
            headLog.parentFile?.mkdirs()
            headLog.appendText(logLine)
            val branchLog = File(gitDir, "logs/refs/heads/$branch")
            branchLog.parentFile?.mkdirs()
            branchLog.appendText(logLine)
        }
    }

    fun writeIndexV2(entries: Map<String, Pair<Int, String>>) {
        val sorted = entries.entries.sortedBy { it.key }
        val baos = ByteArrayOutputStream()
        // Header: DIRC, version 2, entry count
        baos.write("DIRC".toByteArray(Charsets.US_ASCII))
        baos.write(intToBytes(2))
        baos.write(intToBytes(sorted.size))

        for ((path, meta) in sorted) {
            val (mode, shaHex) = meta
            val file = File(workTree, path)
            val mtimeMs = if (file.isFile) file.lastModified() else System.currentTimeMillis()
            val sec = (mtimeMs / 1000L).toInt()
            val nsec = ((mtimeMs % 1000L) * 1_000_000L).toInt()
            val size = if (file.isFile) file.length().coerceAtMost(Int.MAX_VALUE.toLong()).toInt() else 0
            val pathBytes = path.toByteArray(Charsets.UTF_8)
            val flags = pathBytes.size.coerceAtMost(0x0FFF)

            val entryStart = baos.size()
            baos.write(intToBytes(sec)) // ctime sec
            baos.write(intToBytes(nsec)) // ctime nsec
            baos.write(intToBytes(sec)) // mtime sec
            baos.write(intToBytes(nsec)) // mtime nsec
            baos.write(intToBytes(0)) // dev
            baos.write(intToBytes(0)) // ino
            baos.write(intToBytes(mode)) // mode
            baos.write(intToBytes(0)) // uid
            baos.write(intToBytes(0)) // gid
            baos.write(intToBytes(size)) // size
            baos.write(hexToBytes(shaHex)) // 20-byte sha1
            baos.write(byteArrayOf(((flags ushr 8) and 0xFF).toByte(), (flags and 0xFF).toByte()))
            baos.write(pathBytes)
            baos.write(0)
            // Pad entry to 8-byte boundary
            val entryLen = baos.size() - entryStart
            val pad = (8 - (entryLen % 8)) % 8
            for (p in 0 until pad) baos.write(0)
        }

        val body = baos.toByteArray()
        val checksum = sha1Bytes(body)
        val out = File(gitDir, "index")
        val tmp = File(gitDir, ".tmp_index_${System.nanoTime()}")
        tmp.outputStream().use {
            it.write(body)
            it.write(checksum)
        }
        if (!tmp.renameTo(out)) {
            out.writeBytes(body + checksum)
            tmp.delete()
        }
    }

    /**
     * Loads `.gitignore` rules from the repository root (plus optional `.git/info/exclude`).
     */
    fun loadIgnoreMatcher(): GitIgnoreMatcher {
        val rules = mutableListOf<GitIgnoreRule>()
        val rootIgnore = File(workTree, ".gitignore")
        if (rootIgnore.isFile) {
            runCatching { rootIgnore.readLines().forEach { GitIgnoreMatcher.parseRule(it)?.let(rules::add) } }
        }
        val infoExclude = File(gitDir, "info/exclude")
        if (infoExclude.isFile) {
            runCatching { infoExclude.readLines().forEach { GitIgnoreMatcher.parseRule(it)?.let(rules::add) } }
        }
        return GitIgnoreMatcher(rules)
    }

    fun loadScopedIgnoreRules(dir: File, dirPrefix: String): List<GitIgnoreRule> {
        val ignoreFile = File(dir, ".gitignore")
        if (!ignoreFile.isFile) return emptyList()
        val normPrefix = dirPrefix.trim('/')
        return runCatching {
            ignoreFile.readLines().mapNotNull { GitIgnoreMatcher.parseRule(it, normPrefix) }
        }.getOrDefault(emptyList())
    }

    fun computeFileBlobSha(file: File): String {
        val digest = MessageDigest.getInstance("SHA-1")
        val header = "blob ${file.length()}\u0000".toByteArray(Charsets.US_ASCII)
        digest.update(header)
        val buf = ByteArray(16 * 1024)
        file.inputStream().use { input ->
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                digest.update(buf, 0, read)
            }
        }
        return bytesToHex(digest.digest())
    }

    fun isBinaryBytes(bytes: ByteArray): Boolean {
        val limit = bytes.size.coerceAtMost(8192)
        for (i in 0 until limit) {
            if (bytes[i] == 0.toByte()) return true
        }
        return false
    }

    companion object {
        const val MODE_FILE = 33188 // 0100644 octal
        const val MODE_BLOB = 33188 // 0100644 octal
        const val MODE_EXEC = 33261 // 0100755 octal
        const val MODE_TREE = 16384 // 0040000 octal
        const val MODE_GITLINK = 57344 // 0160000 octal
        const val ZERO_SHA = "0000000000000000000000000000000000000000"

        fun isValidShaHex(value: String): Boolean =
            value.length == 40 && value.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }

        fun sha1Hex(bytes: ByteArray): String = bytesToHex(sha1Bytes(bytes))

        fun sha1Bytes(bytes: ByteArray): ByteArray =
            MessageDigest.getInstance("SHA-1").digest(bytes)

        fun bytesToHex(bytes: ByteArray): String {
            val hex = CharArray(bytes.size * 2)
            val chars = "0123456789abcdef"
            for (i in bytes.indices) {
                val v = bytes[i].toInt() and 0xFF
                hex[i * 2] = chars[v ushr 4]
                hex[i * 2 + 1] = chars[v and 0x0F]
            }
            return String(hex)
        }

        fun hexToBytes(hex: String): ByteArray {
            val len = hex.length / 2
            val out = ByteArray(len)
            for (i in 0 until len) {
                val hi = Character.digit(hex[i * 2], 16)
                val lo = Character.digit(hex[i * 2 + 1], 16)
                out[i] = ((hi shl 4) or lo).toByte()
            }
            return out
        }

        private fun intToBytes(v: Int): ByteArray = ByteBuffer.allocate(4).putInt(v).array()

        private fun indexOfByte(arr: ByteArray, target: Byte, start: Int): Int {
            for (i in start until arr.size) {
                if (arr[i] == target) return i
            }
            return -1
        }

        private fun inflateAll(compressed: ByteArray): ByteArray {
            val inflater = Inflater()
            try {
                inflater.setInput(compressed)
                val out = ByteArray(8192)
                val baos = ByteArrayOutputStream(compressed.size * 2)
                while (!inflater.finished()) {
                    val count = inflater.inflate(out)
                    if (count > 0) baos.write(out, 0, count)
                    else if (inflater.needsInput() || inflater.needsDictionary()) break
                }
                return baos.toByteArray()
            } finally {
                inflater.end()
            }
        }

        private fun deflateAll(raw: ByteArray): ByteArray {
            val deflater = Deflater(Deflater.DEFAULT_COMPRESSION)
            try {
                deflater.setInput(raw)
                deflater.finish()
                val out = ByteArray(8192)
                val baos = ByteArrayOutputStream(raw.size / 2 + 32)
                while (!deflater.finished()) {
                    val count = deflater.deflate(out)
                    if (count > 0) baos.write(out, 0, count)
                    else break
                }
                return baos.toByteArray()
            } finally {
                deflater.end()
            }
        }
    }
}

internal data class GitIgnoreRule(
    val negated: Boolean,
    val dirOnly: Boolean,
    val regex: Regex
)

internal class GitIgnoreMatcher(private val rules: List<GitIgnoreRule>) {
    fun withExtra(extra: List<GitIgnoreRule>): GitIgnoreMatcher =
        if (extra.isEmpty()) this else GitIgnoreMatcher(rules + extra)

    fun isIgnored(relPath: String, isDirectory: Boolean): Boolean {
        val norm = relPath.replace('\\', '/').trimStart('/').trimEnd('/')
        if (norm.isEmpty()) return false
        var ignored = false
        for (rule in rules) {
            if (rule.dirOnly && !isDirectory) continue
            if (rule.regex.matches(norm)) {
                ignored = !rule.negated
            }
        }
        return ignored
    }

    companion object {
        fun parseRule(rawLine: String, dirPrefix: String = ""): GitIgnoreRule? {
            var line = rawLine.trimEnd('\r')
            if (line.isBlank() || line.startsWith("#")) return null
            if (line.startsWith("\\#") || line.startsWith("\\!")) line = line.substring(1)
            val negated = line.startsWith("!")
            if (negated) line = line.substring(1)
            val dirOnly = line.endsWith("/")
            if (dirOnly) line = line.trimEnd('/')
            if (line.isEmpty()) return null
            val anchored = line.startsWith("/") || line.contains("/")
            if (line.startsWith("/")) line = line.substring(1)

            val sb = StringBuilder("^")
            if (dirPrefix.isNotEmpty()) {
                sb.append(Regex.escape(dirPrefix)).append('/')
            }
            if (!anchored) sb.append("(?:.*/)?")
            var i = 0
            while (i < line.length) {
                when (val c = line[i]) {
                    '*' -> {
                        if (i + 1 < line.length && line[i + 1] == '*') {
                            if (i + 2 < line.length && line[i + 2] == '/') {
                                sb.append("(?:.*/)?")
                                i += 2
                            } else {
                                sb.append(".*")
                                i += 1
                            }
                        } else {
                            sb.append("[^/]*")
                        }
                    }
                    '?' -> sb.append("[^/]")
                    '.', '(', ')', '+', '|', '^', '$', '@', '%', '{', '}', '\\' -> sb.append('\\').append(c)
                    else -> sb.append(c)
                }
                i++
            }
            if (dirOnly) sb.append("(?:/.*)?")
            sb.append("$")
            return runCatching { GitIgnoreRule(negated, dirOnly, Regex(sb.toString())) }.getOrNull()
        }
    }
}
