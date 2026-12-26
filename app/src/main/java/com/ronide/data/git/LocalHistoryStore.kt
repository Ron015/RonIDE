package com.ronide.data.git

import com.ronide.data.model.LocalFileRevision
import com.ronide.data.repository.ProjectFileRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

class LocalHistoryStore(private val fileRepo: ProjectFileRepository) {

    private fun timelineFile(projectId: String): File {
        val projectDir = fileRepo.getProjectDir(projectId)
        val dir = File(projectDir, ProjectFileRepository.HISTORY_DIR)
        val target = File(dir, "timeline.json")
        val legacyDir = File(projectDir, ProjectFileRepository.LEGACY_HISTORY_DIR)
        val legacyFile = File(legacyDir, "timeline.json")
        if (!target.exists() && legacyFile.exists()) {
            runCatching {
                dir.mkdirs()
                legacyFile.copyTo(target, overwrite = false)
                legacyDir.deleteRecursively()
            }
        }
        if (!dir.exists()) dir.mkdirs()
        return target
    }

    suspend fun recordSnapshot(
        projectId: String,
        relativePath: String,
        content: String,
        label: String
    ): List<LocalFileRevision> = withContext(Dispatchers.IO) {
        if (content.length > MAX_SNAPSHOT_FILE_BYTES) {
            return@withContext readAllInternal(projectId)
        }
        recordSnapshotsBatch(projectId, listOf(Triple(relativePath, content, label)))
    }

    suspend fun recordSnapshotsBatch(
        projectId: String,
        items: List<Triple<String, String, String>>
    ): List<LocalFileRevision> = withContext(Dispatchers.IO) {
        if (items.isEmpty()) return@withContext readAllInternal(projectId)
        val current = readAllInternal(projectId).toMutableList()
        var changed = false
        for ((relativePath, content, label) in items) {
            if (content.length > MAX_SNAPSHOT_FILE_BYTES || content.indexOf('\u0000') >= 0) continue
            val latestForFile = current.firstOrNull { it.relativePath == relativePath }
            if (latestForFile != null && latestForFile.content == content && label != "Manual Snapshot") {
                continue
            }
            val rev = LocalFileRevision(
                id = UUID.randomUUID().toString(),
                relativePath = relativePath,
                label = label,
                timestamp = System.currentTimeMillis(),
                sizeBytes = content.toByteArray(Charsets.UTF_8).size,
                content = content
            )
            current.add(0, rev)
            changed = true
        }
        if (!changed) return@withContext current
        val trimmed = trimRevisions(current)
        writeAllInternal(projectId, trimmed)
        trimmed
    }

    suspend fun listRevisions(projectId: String, filterPath: String? = null): List<LocalFileRevision> =
        withContext(Dispatchers.IO) {
            val all = readAllInternal(projectId)
            if (filterPath.isNullOrBlank()) all else all.filter { it.relativePath == filterPath }
        }

    suspend fun deleteRevision(projectId: String, revisionId: String): List<LocalFileRevision> =
        withContext(Dispatchers.IO) {
            val updated = readAllInternal(projectId).filterNot { it.id == revisionId }
            writeAllInternal(projectId, updated)
            updated
        }

    suspend fun clearHistory(projectId: String): List<LocalFileRevision> = withContext(Dispatchers.IO) {
        writeAllInternal(projectId, emptyList())
        emptyList()
    }

    private fun trimRevisions(revisions: List<LocalFileRevision>): List<LocalFileRevision> {
        val result = ArrayList<LocalFileRevision>(minOf(revisions.size, MAX_REVISIONS_PER_PROJECT))
        var totalBytes = 0L
        for (rev in revisions) {
            if (result.size >= MAX_REVISIONS_PER_PROJECT) break
            val bytes = rev.sizeBytes.toLong().coerceAtLeast(rev.content.length.toLong())
            if (result.isNotEmpty() && totalBytes + bytes > MAX_TOTAL_TIMELINE_BYTES) break
            result.add(rev)
            totalBytes += bytes
        }
        return result
    }

    private fun readAllInternal(projectId: String): List<LocalFileRevision> {
        val file = timelineFile(projectId)
        if (!file.exists()) return emptyList()
        if (file.length() > MAX_TIMELINE_DISK_BYTES) {
            runCatching { file.delete() }
            return emptyList()
        }
        return try {
            val arr = JSONArray(file.readText())
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    add(
                        LocalFileRevision(
                            id = obj.optString("id", UUID.randomUUID().toString()),
                            relativePath = obj.optString("relativePath", ""),
                            label = obj.optString("label", "Snapshot"),
                            timestamp = obj.optLong("timestamp", 0L),
                            sizeBytes = obj.optInt("sizeBytes", 0),
                            content = obj.optString("content", "")
                        )
                    )
                }
            }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun writeAllInternal(projectId: String, revisions: List<LocalFileRevision>) {
        val target = timelineFile(projectId)
        val arr = JSONArray()
        revisions.forEach { rev ->
            arr.put(
                JSONObject().apply {
                    put("id", rev.id)
                    put("relativePath", rev.relativePath)
                    put("label", rev.label)
                    put("timestamp", rev.timestamp)
                    put("sizeBytes", rev.sizeBytes)
                    put("content", rev.content)
                }
            )
        }
        runCatching {
            val tmp = File(target.parentFile, ".tmp_timeline_${System.nanoTime()}")
            tmp.writeText(arr.toString())
            if (!tmp.renameTo(target)) {
                target.writeText(arr.toString())
                tmp.delete()
            }
        }
    }

    companion object {
        private const val MAX_REVISIONS_PER_PROJECT = 120
        const val MAX_SNAPSHOT_FILE_BYTES = 256 * 1024
        private const val MAX_TOTAL_TIMELINE_BYTES = 6L * 1024L * 1024L
        private const val MAX_TIMELINE_DISK_BYTES = 12L * 1024L * 1024L

        /**
         * Safely reads a small UTF-8 text file for local-history backup, returning null for
         * large files, binary files, or unreadable files without blocking or throwing OOM.
         */
        fun readSafeBackupText(file: File): String? {
            if (!file.isFile) return null
            val len = file.length()
            if (len <= 0L || len > MAX_SNAPSHOT_FILE_BYTES.toLong()) return null
            return try {
                val bytes = file.readBytes()
                val probe = minOf(bytes.size, 4096)
                for (i in 0 until probe) {
                    if (bytes[i] == 0.toByte()) return null
                }
                String(bytes, Charsets.UTF_8)
            } catch (_: Throwable) {
                null
            }
        }
    }
}
