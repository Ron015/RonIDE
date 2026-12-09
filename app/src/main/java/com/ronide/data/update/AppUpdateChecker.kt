package com.ronide.data.update

import android.os.Build
import androidx.compose.runtime.Immutable
import com.ronide.data.terminal.TermuxAptSpeedOptimizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

@Immutable
data class AppReleaseInfo(
    val tagName: String,
    val normalizedVersion: String,
    val title: String,
    val releaseNotes: String,
    val publishedAt: String,
    val htmlUrl: String,
    val apkDownloadUrl: String?,
    val apkAssetName: String?,
    val apkSizeBytes: Long
)

@Immutable
sealed interface UpdateCheckState {
    @Immutable data object Idle : UpdateCheckState
    @Immutable data object Checking : UpdateCheckState
    @Immutable data class UpdateAvailable(
        val currentVersion: String,
        val release: AppReleaseInfo
    ) : UpdateCheckState
    @Immutable data class UpToDate(
        val currentVersion: String,
        val latestRelease: AppReleaseInfo?
    ) : UpdateCheckState
    @Immutable data class Error(val message: String) : UpdateCheckState
}

/**
 * Checks GitHub Releases (with tag fallback) for https://github.com/Ron015/RonIDE
 * and compares semantic versions against the installed app version.
 */
object AppUpdateChecker {
    const val REPO_OWNER = "Ron015"
    const val REPO_NAME = "RonIDE"
    const val REPO_URL = "https://github.com/$REPO_OWNER/$REPO_NAME"
    const val RELEASES_URL = "$REPO_URL/releases"
    const val GITHUB_PROFILE_URL = "https://github.com/$REPO_OWNER"
    const val INSTAGRAM_URL = "https://instagram.com/Ron015_"

    private const val API_LATEST_RELEASE = "https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/releases/latest"
    private const val API_ALL_RELEASES = "https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/releases?per_page=5"
    private const val API_TAGS = "https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/tags?per_page=10"

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dns(TermuxAptSpeedOptimizer.ipv4PreferredDns)
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    suspend fun checkForUpdates(
        currentVersion: String,
        deviceAbi: String = Build.SUPPORTED_ABIS.firstOrNull().orEmpty()
    ): UpdateCheckState = withContext(Dispatchers.IO) {
        try {
            val release = fetchLatestRelease(deviceAbi)
                ?: fetchNewestNonDraftRelease(deviceAbi)
                ?: fetchLatestTagAsRelease()

            if (release == null) {
                return@withContext UpdateCheckState.UpToDate(
                    currentVersion = normalizeVersion(currentVersion),
                    latestRelease = null
                )
            }

            val cmp = compareVersions(release.normalizedVersion, currentVersion)
            if (cmp > 0) {
                UpdateCheckState.UpdateAvailable(
                    currentVersion = normalizeVersion(currentVersion),
                    release = release
                )
            } else {
                UpdateCheckState.UpToDate(
                    currentVersion = normalizeVersion(currentVersion),
                    latestRelease = release
                )
            }
        } catch (e: Exception) {
            UpdateCheckState.Error(
                e.message?.takeIf { it.isNotBlank() } ?: "Could not reach GitHub Releases"
            )
        }
    }

    private fun executeGet(url: String): Pair<Int, String> {
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "RonIDE-Android-Updater")
            .build()
        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            return response.code to body
        }
    }

    private fun fetchLatestRelease(deviceAbi: String): AppReleaseInfo? {
        val (code, body) = executeGet(API_LATEST_RELEASE)
        if (code == 404) return null
        if (code == 403) throw IllegalStateException("GitHub API rate limit reached. Try again later.")
        if (code !in 200..299) throw IllegalStateException("GitHub returned HTTP $code")
        return parseReleaseJson(JSONObject(body), deviceAbi)
    }

    private fun fetchNewestNonDraftRelease(deviceAbi: String): AppReleaseInfo? {
        val (code, body) = executeGet(API_ALL_RELEASES)
        if (code == 404) return null
        if (code !in 200..299) return null
        val arr = JSONArray(body)
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            if (obj.optBoolean("draft", false)) continue
            return parseReleaseJson(obj, deviceAbi)
        }
        return null
    }

    private fun fetchLatestTagAsRelease(): AppReleaseInfo? {
        val (code, body) = executeGet(API_TAGS)
        if (code !in 200..299) return null
        val arr = JSONArray(body)
        var bestTag: String? = null
        for (i in 0 until arr.length()) {
            val name = arr.optJSONObject(i)?.optString("name").orEmpty().trim()
            if (name.isEmpty()) continue
            if (bestTag == null || compareVersions(name, bestTag) > 0) {
                bestTag = name
            }
        }
        val tag = bestTag ?: return null
        return AppReleaseInfo(
            tagName = tag,
            normalizedVersion = normalizeVersion(tag),
            title = "RonIDE $tag",
            releaseNotes = "New tag $tag published on GitHub.",
            publishedAt = "",
            htmlUrl = "$REPO_URL/releases/tag/$tag",
            apkDownloadUrl = null,
            apkAssetName = null,
            apkSizeBytes = 0L
        )
    }

    internal fun parseReleaseJson(obj: JSONObject, deviceAbi: String): AppReleaseInfo {
        val tag = obj.optString("tag_name").trim().ifEmpty { obj.optString("name").trim() }
        val title = obj.optString("name").trim().ifEmpty { "RonIDE $tag" }
        val body = obj.optString("body").trim()
        val published = obj.optString("published_at").trim().take(10)
        val rawHtmlUrl = obj.optString("html_url").trim()
        val safeHtmlUrl = if (isSafeGitHubUrl(rawHtmlUrl)) rawHtmlUrl else RELEASES_URL

        val assets = obj.optJSONArray("assets")
        val matchedApk = selectBestApkAsset(assets, deviceAbi)

        return AppReleaseInfo(
            tagName = tag.ifEmpty { "latest" },
            normalizedVersion = normalizeVersion(tag),
            title = title,
            releaseNotes = body,
            publishedAt = published,
            htmlUrl = safeHtmlUrl,
            apkDownloadUrl = matchedApk?.first,
            apkAssetName = matchedApk?.second,
            apkSizeBytes = matchedApk?.third ?: 0L
        )
    }

    private fun selectBestApkAsset(
        assets: JSONArray?,
        deviceAbi: String
    ): Triple<String, String, Long>? {
        if (assets == null || assets.length() == 0) return null
        val apkAssets = ArrayList<Triple<String, String, Long>>()
        for (i in 0 until assets.length()) {
            val asset = assets.optJSONObject(i) ?: continue
            val name = asset.optString("name").trim()
            val url = asset.optString("browser_download_url").trim()
            val size = asset.optLong("size", 0L)
            if (name.endsWith(".apk", ignoreCase = true) && isSafeGitHubUrl(url)) {
                apkAssets.add(Triple(url, name, size))
            }
        }
        if (apkAssets.isEmpty()) return null
        val normalizedAbi = deviceAbi.lowercase()
        if (normalizedAbi.isNotBlank()) {
            apkAssets.firstOrNull { it.second.lowercase().contains(normalizedAbi) }?.let { return it }
        }
        apkAssets.firstOrNull { it.second.lowercase().contains("universal") }?.let { return it }
        return apkAssets.first()
    }

    fun isSafeGitHubUrl(url: String): Boolean {
        val lower = url.lowercase()
        return lower.startsWith("https://github.com/") ||
            lower.startsWith("https://objects.githubusercontent.com/") ||
            lower.startsWith("https://release-assets.githubusercontent.com/")
    }

    fun normalizeVersion(raw: String): String {
        val trimmed = raw.trim().removePrefix("v").removePrefix("V")
        val core = trimmed.substringBefore('-').substringBefore('+').trim()
        return core.ifEmpty { raw.trim() }
    }

    /**
     * Compares two semantic version strings (e.g., "v1.0.20" vs "1.0.19").
     * Returns > 0 if [a] > [b], < 0 if [a] < [b], or 0 if equal.
     */
    fun compareVersions(a: String, b: String): Int {
        val aParts = parseVersionParts(a)
        val bParts = parseVersionParts(b)
        val maxLen = maxOf(aParts.size, bParts.size)
        for (i in 0 until maxLen) {
            val av = aParts.getOrElse(i) { 0 }
            val bv = bParts.getOrElse(i) { 0 }
            if (av != bv) return av.compareTo(bv)
        }
        return 0
    }

    private fun parseVersionParts(raw: String): List<Int> {
        val norm = normalizeVersion(raw)
        if (norm.isBlank()) return listOf(0)
        return norm.split('.').map { part ->
            part.takeWhile { it.isDigit() }.toIntOrNull() ?: 0
        }
    }

    fun formatFileSize(bytes: Long): String {
        if (bytes <= 0L) return ""
        return when {
            bytes >= 1024L * 1024L -> String.format("%.1f MB", bytes / (1024.0 * 1024.0))
            bytes >= 1024L -> String.format("%.0f KB", bytes / 1024.0)
            else -> "$bytes B"
        }
    }
}
