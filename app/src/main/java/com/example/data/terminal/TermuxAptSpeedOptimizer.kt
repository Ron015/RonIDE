package com.example.data.terminal

import android.content.Context
import android.system.Os
import android.util.Log
import com.termux.shared.termux.TermuxConstants
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.net.Inet4Address
import java.net.InetAddress
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

enum class AptMirrorPreset(
    val id: String,
    val label: String,
    val region: String,
    val mainUrl: String,
    val x11Url: String,
    val rootUrl: String
) {
    AUTO(
        id = "auto",
        label = "Auto (Fastest)",
        region = "Auto-detect lowest latency",
        mainUrl = "https://packages-cf.termux.dev/apt/termux-main",
        x11Url = "https://packages-cf.termux.dev/apt/termux-x11",
        rootUrl = "https://packages-cf.termux.dev/apt/termux-root"
    ),
    CLOUDFLARE(
        id = "cloudflare",
        label = "Cloudflare CDN",
        region = "Global Anycast (Fastest default)",
        mainUrl = "https://packages-cf.termux.dev/apt/termux-main",
        x11Url = "https://packages-cf.termux.dev/apt/termux-x11",
        rootUrl = "https://packages-cf.termux.dev/apt/termux-root"
    ),
    ALBONY_INDIA(
        id = "albony",
        label = "Albony India",
        region = "India / South Asia",
        mainUrl = "https://mirror.albony.in/termux/termux-main",
        x11Url = "https://mirror.albony.in/termux/termux-x11",
        rootUrl = "https://mirror.albony.in/termux/termux-root"
    ),
    ALIYUN_ASIA(
        id = "aliyun",
        label = "Aliyun Mirror",
        region = "Asia-Pacific",
        mainUrl = "https://mirrors.aliyun.com/termux/apt/termux-main",
        x11Url = "https://mirrors.aliyun.com/termux/apt/termux-x11",
        rootUrl = "https://mirrors.aliyun.com/termux/apt/termux-root"
    ),
    FCIX_GLOBAL(
        id = "fcix",
        label = "FCIX Global",
        region = "Global / North America",
        mainUrl = "https://mirror.fcix.net/termux/termux-main",
        x11Url = "https://mirror.fcix.net/termux/termux-x11",
        rootUrl = "https://mirror.fcix.net/termux/termux-root"
    ),
    GRIMLER_EU(
        id = "grimler",
        label = "Grimler Europe",
        region = "Europe",
        mainUrl = "https://grimler.se/termux/termux-main",
        x11Url = "https://grimler.se/termux/termux-x11",
        rootUrl = "https://grimler.se/termux/termux-root"
    ),
    OFFICIAL_DEFAULT(
        id = "official",
        label = "Termux Official",
        region = "Default mirror redirector",
        mainUrl = "https://packages.termux.dev/apt/termux-main",
        x11Url = "https://packages.termux.dev/apt/termux-x11",
        rootUrl = "https://packages.termux.dev/apt/termux-root"
    );

    companion object {
        fun fromId(id: String?): AptMirrorPreset =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: AUTO

        val concreteMirrors: List<AptMirrorPreset>
            get() = entries.filter { it != AUTO }
    }
}

data class MirrorBenchmarkResult(
    val mirror: AptMirrorPreset,
    val latencyMs: Long?,
    val reachable: Boolean
)

/**
 * Optimizes standard Termux `apt` & `pkg` package download speeds using clean, official
 * APT configuration (`$PREFIX/etc/apt/apt.conf.d/99ronide-speed.conf`) and fast regional/CDN
 * mirrors (`sources.list` + `$PREFIX/etc/termux/chosen_mirrors`) without shell hacks or overrides.
 */
object TermuxAptSpeedOptimizer {

    private const val TAG = "TermuxAptSpeed"
    private const val PREFS_NAME = "ronide_apt_speed_prefs"
    private const val KEY_SELECTED_MIRROR = "selected_mirror_id"
    private const val KEY_AUTO_RESOLVED_MIRROR = "auto_resolved_mirror_id"
    private const val KEY_LAST_LATENCY_MS = "last_latency_ms"
    private const val KEY_FORCE_IPV4 = "force_ipv4"

    private val autoBenchmarkStarted = AtomicBoolean(false)

    /**
     * IPv4-preferred DNS resolver to prevent slow dual-stack IPv6 connection stalls on mobile networks.
     */
    val ipv4PreferredDns: Dns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val all = Dns.SYSTEM.lookup(hostname)
            val ipv4 = all.filterIsInstance<Inet4Address>()
            return if (ipv4.isNotEmpty()) ipv4 + all.filterNot { it is Inet4Address } else all
        }
    }

    private val probeClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dns(ipv4PreferredDns)
            .connectTimeout(3500, TimeUnit.MILLISECONDS)
            .readTimeout(3500, TimeUnit.MILLISECONDS)
            .followRedirects(true)
            .build()
    }

    fun getSelectedMirrorPreset(context: Context): AptMirrorPreset {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return AptMirrorPreset.fromId(prefs.getString(KEY_SELECTED_MIRROR, AptMirrorPreset.AUTO.id))
    }

    fun getEffectiveMirror(context: Context): AptMirrorPreset {
        val selected = getSelectedMirrorPreset(context)
        if (selected != AptMirrorPreset.AUTO) return selected
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val resolvedId = prefs.getString(KEY_AUTO_RESOLVED_MIRROR, null)
        val resolved = AptMirrorPreset.concreteMirrors.firstOrNull { it.id == resolvedId }
        return resolved ?: AptMirrorPreset.CLOUDFLARE
    }

    fun getLastMeasuredLatencyMs(context: Context): Long? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val v = prefs.getLong(KEY_LAST_LATENCY_MS, -1L)
        return if (v > 0L) v else null
    }

    fun isForceIpv4Enabled(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_FORCE_IPV4, true)
    }

    fun setForceIpv4(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_FORCE_IPV4, enabled)
            .apply()
        writeAptSpeedConf(TermuxConstants.TERMUX_PREFIX_DIR, enabled)
    }

    fun selectMirror(context: Context, preset: AptMirrorPreset): AptMirrorPreset {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_SELECTED_MIRROR, preset.id)
            .apply()
        val effective = if (preset == AptMirrorPreset.AUTO) getEffectiveMirror(context) else preset
        applyToPrefix(TermuxConstants.TERMUX_PREFIX_DIR, effective, isForceIpv4Enabled(context))
        return effective
    }

    /**
     * Immediately writes `$PREFIX/etc/apt/apt.conf.d/99ronide-speed.conf` and ensures `sources.list`
     * + `chosen_mirrors` point to the active fast mirror (defaulting to Cloudflare Anycast CDN).
     */
    fun ensureOptimizedAptConfig(context: Context) {
        val prefixDir = TermuxConstants.TERMUX_PREFIX_DIR
        if (!prefixDir.exists() || !prefixDir.isDirectory) return
        val forceIpv4 = isForceIpv4Enabled(context)
        val effective = getEffectiveMirror(context)
        applyToPrefix(prefixDir, effective, forceIpv4)
    }

    /**
     * Benchmarks all mirrors in parallel once per app start (if `AUTO` is selected) or on-demand
     * from Settings, picks the lowest-latency healthy mirror, and applies it to APT & `pkg`.
     */
    suspend fun autoBenchmarkIfNeeded(context: Context) {
        if (getSelectedMirrorPreset(context) != AptMirrorPreset.AUTO) return
        if (!autoBenchmarkStarted.compareAndSet(false, true)) return
        benchmarkAndApplyFastest(context)
    }

    suspend fun benchmarkAndApplyFastest(context: Context): Pair<AptMirrorPreset, List<MirrorBenchmarkResult>> =
        withContext(Dispatchers.IO) {
            val results = coroutineScope {
                AptMirrorPreset.concreteMirrors.map { mirror ->
                    async { probeMirror(mirror) }
                }.awaitAll()
            }
            val fastest = results
                .filter { it.reachable && it.latencyMs != null }
                .minByOrNull { it.latencyMs!! }

            val winner = fastest?.mirror ?: AptMirrorPreset.CLOUDFLARE
            val latencyMs = fastest?.latencyMs ?: -1L

            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_AUTO_RESOLVED_MIRROR, winner.id)
                .putLong(KEY_LAST_LATENCY_MS, latencyMs)
                .apply()

            if (getSelectedMirrorPreset(context) == AptMirrorPreset.AUTO) {
                applyToPrefix(TermuxConstants.TERMUX_PREFIX_DIR, winner, isForceIpv4Enabled(context))
            }
            winner to results.sortedBy { it.latencyMs ?: Long.MAX_VALUE }
        }

    private fun probeMirror(mirror: AptMirrorPreset): MirrorBenchmarkResult {
        val url = "${mirror.mainUrl.trimEnd('/')}/dists/stable/Release"
        val startNs = System.nanoTime()
        return try {
            val req = Request.Builder()
                .url(url)
                .head()
                .header("User-Agent", "RonIDE-AptProbe/1.0")
                .build()
            probeClient.newCall(req).execute().use { resp ->
                val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                if (resp.isSuccessful) {
                    MirrorBenchmarkResult(mirror, elapsedMs, true)
                } else {
                    // Some mirrors disallow HEAD; try tiny Range GET
                    val rangeReq = Request.Builder()
                        .url(url)
                        .header("Range", "bytes=0-63")
                        .header("User-Agent", "RonIDE-AptProbe/1.0")
                        .build()
                    val t2 = System.nanoTime()
                    probeClient.newCall(rangeReq).execute().use { r2 ->
                        val ms2 = ((System.nanoTime() - t2) / 1_000_000L).coerceAtLeast(1L)
                        MirrorBenchmarkResult(mirror, if (r2.isSuccessful) ms2 else null, r2.isSuccessful)
                    }
                }
            }
        } catch (_: Exception) {
            MirrorBenchmarkResult(mirror, null, false)
        }
    }

    private fun applyToPrefix(prefixDir: File, mirror: AptMirrorPreset, forceIpv4: Boolean) {
        if (!prefixDir.exists() || !prefixDir.isDirectory) return
        writeAptSpeedConf(prefixDir, forceIpv4)
        writeMirrorConfigs(prefixDir, mirror)
    }

    private fun writeAptSpeedConf(prefixDir: File, forceIpv4: Boolean) {
        runCatching {
            val confDir = File(prefixDir, "etc/apt/apt.conf.d").apply { mkdirs() }
            val confFile = File(confDir, "99ronide-speed.conf")
            val content = buildString {
                appendLine("// Managed by RonIDE — standard APT download speed optimizations")
                if (forceIpv4) {
                    appendLine("Acquire::ForceIPv4 \"true\";")
                }
                appendLine("Acquire::Retries \"3\";")
                appendLine("Acquire::http::Timeout \"15\";")
                appendLine("Acquire::https::Timeout \"15\";")
                appendLine("Acquire::http::Pipeline-Depth \"5\";")
                appendLine("Acquire::https::Pipeline-Depth \"5\";")
                appendLine("Acquire::Queue-Mode \"access\";")
                appendLine("Acquire::Languages \"none\";")
            }
            if (!confFile.exists() || confFile.readText() != content) {
                confFile.writeText(content)
            }
        }.onFailure { e ->
            Log.w(TAG, "Unable to write 99ronide-speed.conf: ${e.message}")
        }
    }

    private fun writeMirrorConfigs(prefixDir: File, mirror: AptMirrorPreset) {
        runCatching {
            val aptDir = File(prefixDir, "etc/apt").apply { mkdirs() }
            val sourcesList = File(aptDir, "sources.list")
            val sourcesContent = """
                |# The main termux repository (configured by RonIDE: ${mirror.label}):
                |deb ${mirror.mainUrl} stable main
                |""".trimMargin()
            if (!sourcesList.exists() || sourcesList.readText() != sourcesContent) {
                sourcesList.writeText(sourcesContent)
            }

            // Update x11.list / root.list only if they are already installed
            val sourcesD = File(aptDir, "sources.list.d")
            val x11List = File(sourcesD, "x11.list")
            if (x11List.exists()) {
                val x11Content = "deb ${mirror.x11Url} x11 main\n"
                if (x11List.readText() != x11Content) x11List.writeText(x11Content)
            }
            val rootList = File(sourcesD, "root.list")
            if (rootList.exists()) {
                val rootContent = "deb ${mirror.rootUrl} root stable\n"
                if (rootList.readText() != rootContent) rootList.writeText(rootContent)
            }

            // Also pin `$PREFIX/etc/termux/chosen_mirrors` so `pkg` uses this fast mirror
            // instead of rotating to random slow mirrors when running `pkg install`!
            val mirrorsDir = File(prefixDir, "etc/termux/mirrors").apply { mkdirs() }
            val ronMirrorFile = File(mirrorsDir, "ronide-fast")
            val mirrorFileContent = """
                |# Managed by RonIDE (${mirror.label})
                |WEIGHT=1
                |MAIN="${mirror.mainUrl}"
                |ROOT="${mirror.rootUrl}"
                |X11="${mirror.x11Url}"
                |""".trimMargin()
            if (!ronMirrorFile.exists() || ronMirrorFile.readText() != mirrorFileContent) {
                ronMirrorFile.writeText(mirrorFileContent)
            }

            val chosenMirrors = File(prefixDir, "etc/termux/chosen_mirrors")
            val isSymlink = runCatching {
                chosenMirrors.absoluteFile.canonicalPath != chosenMirrors.absolutePath
            }.getOrDefault(false)
            val alreadyPointsToRon = runCatching {
                isSymlink && chosenMirrors.canonicalFile == ronMirrorFile.canonicalFile
            }.getOrDefault(false)

            if (!alreadyPointsToRon) {
                if (isSymlink || chosenMirrors.isFile) {
                    chosenMirrors.delete()
                }
                if (!chosenMirrors.exists()) {
                    val symlinked = runCatching {
                        Os.symlink(ronMirrorFile.absolutePath, chosenMirrors.absolutePath)
                        true
                    }.getOrDefault(false)
                    if (!symlinked) {
                        ronMirrorFile.copyTo(chosenMirrors, overwrite = true)
                    }
                }
            }
        }.onFailure { e ->
            Log.w(TAG, "Unable to update mirror config: ${e.message}")
        }
    }
}
