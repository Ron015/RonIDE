package com.example.data.terminal

import android.util.Log
import androidx.compose.runtime.Immutable
import com.termux.shared.termux.TermuxConstants
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

@Immutable
data class VncDisplaySnapshot(
    val displayNumber: Int,
    val rfbPort: Int,
    val width: Int,
    val height: Int,
    val isServerRunning: Boolean,
    val isConnected: Boolean,
    val hasVisibleGuiContent: Boolean,
    val desktopName: String = ""
) {
    val envValue: String get() = ":$displayNumber"
}

@Immutable
data class VncControllerState(
    val isTigerVncInstalled: Boolean = false,
    val isStarting: Boolean = false,
    val isInstalling: Boolean = false,
    val activeDisplayNumber: Int = RonVncServerController.DEFAULT_DISPLAY_NUMBER,
    val displays: List<VncDisplaySnapshot> = listOf(
        VncDisplaySnapshot(
            displayNumber = RonVncServerController.DEFAULT_DISPLAY_NUMBER,
            rfbPort = 5900 + RonVncServerController.DEFAULT_DISPLAY_NUMBER,
            width = RonVncServerController.DEFAULT_WIDTH,
            height = RonVncServerController.DEFAULT_HEIGHT,
            isServerRunning = false,
            isConnected = false,
            hasVisibleGuiContent = false
        )
    ),
    val statusMessage: String = "Display :1 idle"
) {
    val hasAnyGuiContent: Boolean
        get() = displays.any { it.hasVisibleGuiContent }

    val hasAnyRunningDisplay: Boolean
        get() = displays.any { it.isServerRunning || it.isConnected }
}

/**
 * Manages real native Termux `Xvnc` (`tigervnc` from `x11-repo`) X.Org servers on `DISPLAY=:1..:9`
 * and pairs each display with an embedded pure-Kotlin [RfbVncClient] so GUI apps in ANY language
 * (Python Tkinter/Pygame/PyQt/Matplotlib, C/C++ X11/GTK/SDL2/FLTK, Java Swing, Go, Rust, Ruby, etc.)
 * render directly inside RonIDE with zero external VNC app required.
 */
object RonVncServerController {

    private const val TAG = "RonVncController"
    const val DEFAULT_DISPLAY_NUMBER = 1
    const val DEFAULT_WIDTH = 1280
    const val DEFAULT_HEIGHT = 720

    private val ioExecutor = Executors.newCachedThreadPool { r ->
        Thread(r, "RonVnc-IO").apply { isDaemon = true }
    }

    private val managedProcesses = ConcurrentHashMap<Int, Process>()
    private val clients = ConcurrentHashMap<Int, RfbVncClient>()
    private val displayDimensions = ConcurrentHashMap<Int, Pair<Int, Int>>()
    private val notifiedGuiDisplays = ConcurrentHashMap<Int, Boolean>()
    private val watchingDisplays = ConcurrentHashMap<Int, AtomicBoolean>()

    private val _state = MutableStateFlow(VncControllerState())
    val state: StateFlow<VncControllerState> = _state.asStateFlow()

    @Volatile
    private var guiContentCallback: ((displayNumber: Int, desktopName: String, autoOpen: Boolean) -> Unit)? = null

    fun setGuiContentCallback(callback: ((displayNumber: Int, desktopName: String, autoOpen: Boolean) -> Unit)?) {
        guiContentCallback = callback
    }

    fun rfbPortFor(displayNumber: Int): Int = 5900 + displayNumber

    fun displayEnvFor(displayNumber: Int): String = ":$displayNumber"

    fun xvncBinaryFile(): File = File(TermuxConstants.TERMUX_BIN_PREFIX_DIR, "Xvnc")

    fun isTigerVncInstalled(): Boolean {
        val bin = xvncBinaryFile()
        return bin.exists() && bin.isFile
    }

    fun refreshInstallStatus(): Boolean {
        val installed = isTigerVncInstalled()
        _state.update { it.copy(isTigerVncInstalled = installed) }
        return installed
    }

    fun isPortListening(displayNumber: Int, timeoutMs: Int = 150): Boolean {
        val port = rfbPortFor(displayNumber)
        return runCatching {
            Socket().use { s ->
                s.connect(InetSocketAddress("127.0.0.1", port), timeoutMs)
                true
            }
        }.getOrDefault(false)
    }

    fun isUnixSocketReady(displayNumber: Int): Boolean {
        val sock = File(TermuxConstants.TERMUX_PREFIX_DIR, "tmp/.X11-unix/X$displayNumber")
        return sock.exists()
    }

    fun getClient(displayNumber: Int): RfbVncClient? = clients[displayNumber]

    fun getOrCreateClient(displayNumber: Int): RfbVncClient {
        return clients.computeIfAbsent(displayNumber) { disp ->
            val client = RfbVncClient(disp)
            client.addListener(object : RfbVncClient.Listener {
                override fun onConnected(width: Int, height: Int, desktopName: String) {
                    displayDimensions[disp] = width to height
                    publishSnapshots(status = "Connected to DISPLAY=:$disp ($width×$height)")
                }

                override fun onFrameUpdated(width: Int, height: Int, hasVisibleWindowContent: Boolean) {
                    if (hasVisibleWindowContent && notifiedGuiDisplays.putIfAbsent(disp, true) == null) {
                        publishSnapshots(status = "GUI active on DISPLAY=:$disp")
                        guiContentCallback?.invoke(disp, client.desktopName, true)
                    }
                }

                override fun onDisconnected(reason: String?) {
                    notifiedGuiDisplays.remove(disp)
                    publishSnapshots(status = reason ?: "Disconnected from :$disp")
                }
            })
            client
        }
    }

    /**
     * Ensures real Termux `Xvnc :<displayNumber>` is started and connects the built-in [RfbVncClient].
     * Returns true if `Xvnc` is running and listening on `127.0.0.1:(5900 + displayNumber)`.
     */
    @Synchronized
    fun ensureXvncStarted(
        displayNumber: Int = DEFAULT_DISPLAY_NUMBER,
        width: Int = DEFAULT_WIDTH,
        height: Int = DEFAULT_HEIGHT
    ): Boolean {
        val installed = refreshInstallStatus()
        if (!installed) {
            publishSnapshots(
                status = "TigerVNC (Xvnc) is not installed yet",
                isStarting = false
            )
            return false
        }

        if (isPortListening(displayNumber)) {
            connectClientIfNeeded(displayNumber)
            publishSnapshots(
                activeDisplay = displayNumber,
                status = "DISPLAY=:$displayNumber ready",
                isStarting = false
            )
            return true
        }

        publishSnapshots(
            activeDisplay = displayNumber,
            status = "Starting Xvnc :$displayNumber...",
            isStarting = true
        )

        val prefixDir = TermuxConstants.TERMUX_PREFIX_DIR
        val binDir = TermuxConstants.TERMUX_BIN_PREFIX_DIR
        val homeDir = TermuxConstants.TERMUX_HOME_DIR
        val tmpDir = File(prefixDir, "tmp").apply { mkdirs() }
        val x11UnixDir = File(tmpDir, ".X11-unix").apply { mkdirs() }

        // Clean stale lock/socket from any prior crashed Xvnc instance on this display
        runCatching { File(tmpDir, ".X$displayNumber-lock").delete() }
        runCatching { File(x11UnixDir, "X$displayNumber").delete() }

        val rfbPort = rfbPortFor(displayNumber)
        val xvncBin = xvncBinaryFile()
        displayDimensions[displayNumber] = width to height

        val cmd = listOf(
            xvncBin.absolutePath,
            ":$displayNumber",
            "-geometry", "${width}x${height}",
            "-depth", "24",
            "-SecurityTypes", "None",
            "-localhost",
            "-rfbport", rfbPort.toString(),
            "-AlwaysShared",
            "-AcceptSetDesktopSize",
            "-dpi", "96"
        )

        val process = runCatching {
            ProcessBuilder(cmd)
                .directory(homeDir.takeIf { it.exists() } ?: prefixDir)
                .redirectErrorStream(true)
                .apply {
                    val env = environment()
                    env["PREFIX"] = prefixDir.absolutePath
                    env["HOME"] = homeDir.absolutePath
                    env["TMPDIR"] = tmpDir.absolutePath
                    env["PATH"] = "${binDir.absolutePath}:/system/bin:/system/xbin"
                    env["LD_LIBRARY_PATH"] = File(prefixDir, "lib").absolutePath
                    env["XDG_RUNTIME_DIR"] = tmpDir.absolutePath
                    env["DISPLAY"] = ":$displayNumber"
                }
                .start()
        }.onFailure { err ->
            Log.e(TAG, "Failed to spawn Xvnc :$displayNumber", err)
        }.getOrNull()

        if (process == null) {
            publishSnapshots(
                status = "Failed to start Xvnc :$displayNumber",
                isStarting = false
            )
            return false
        }

        managedProcesses[displayNumber] = process

        // Drain Xvnc stdout/stderr in background so pipe never blocks
        ioExecutor.execute {
            runCatching {
                process.inputStream.bufferedReader().useLines { lines ->
                    lines.forEach { line ->
                        Log.d(TAG, "[Xvnc :$displayNumber] $line")
                    }
                }
            }
        }

        // Wait up to 4.5s for Xvnc to bind TCP 5900+N and Unix .X11-unix/XN
        val deadline = System.currentTimeMillis() + 4500L
        var ready = false
        while (System.currentTimeMillis() < deadline) {
            if (!process.isAlive) {
                Log.w(TAG, "Xvnc :$displayNumber exited early with code ${runCatching { process.exitValue() }.getOrNull()}")
                break
            }
            if (isPortListening(displayNumber, 120)) {
                ready = true
                break
            }
            try {
                Thread.sleep(100L)
            } catch (_: InterruptedException) {
                break
            }
        }

        if (ready) {
            maybeStartLightweightWindowManager(displayNumber)
            connectClientIfNeeded(displayNumber)
            publishSnapshots(
                activeDisplay = displayNumber,
                status = "DISPLAY=:$displayNumber ready ($width×$height)",
                isStarting = false,
                isInstalling = false
            )
        } else {
            publishSnapshots(
                status = "Xvnc :$displayNumber did not open port $rfbPort",
                isStarting = false
            )
        }
        return ready
    }

    private fun maybeStartLightweightWindowManager(displayNumber: Int) {
        val binDir = TermuxConstants.TERMUX_BIN_PREFIX_DIR
        val wmBin = listOf("openbox", "fluxbox").map { File(binDir, it) }.firstOrNull { it.exists() && it.isFile }
            ?: return
        ioExecutor.execute {
            runCatching {
                val prefixDir = TermuxConstants.TERMUX_PREFIX_DIR
                val homeDir = TermuxConstants.TERMUX_HOME_DIR
                val tmpDir = File(prefixDir, "tmp")
                ProcessBuilder(listOf(wmBin.absolutePath))
                    .directory(homeDir.takeIf { it.exists() } ?: prefixDir)
                    .redirectErrorStream(true)
                    .apply {
                        val env = environment()
                        env["PREFIX"] = prefixDir.absolutePath
                        env["HOME"] = homeDir.absolutePath
                        env["TMPDIR"] = tmpDir.absolutePath
                        env["PATH"] = "${binDir.absolutePath}:/system/bin:/system/xbin"
                        env["LD_LIBRARY_PATH"] = File(prefixDir, "lib").absolutePath
                        env["DISPLAY"] = ":$displayNumber"
                    }
                    .start()
            }
        }
    }

    fun connectClientIfNeeded(displayNumber: Int) {
        val client = getOrCreateClient(displayNumber)
        if (!client.isConnected()) {
            client.connectAsync()
        }
    }

    fun selectDisplay(displayNumber: Int) {
        _state.update { it.copy(activeDisplayNumber = displayNumber) }
        ioExecutor.execute {
            if (isPortListening(displayNumber)) {
                connectClientIfNeeded(displayNumber)
            }
            publishSnapshots(activeDisplay = displayNumber)
        }
    }

    fun createNextDisplay(width: Int = DEFAULT_WIDTH, height: Int = DEFAULT_HEIGHT): Int? {
        val used = (managedProcesses.keys + clients.keys + _state.value.displays.map { it.displayNumber }).toSet()
        val next = (1..9).firstOrNull { it !in used } ?: return null
        val ok = ensureXvncStarted(next, width, height)
        return if (ok) next else null
    }

    fun resizeDisplay(displayNumber: Int, width: Int, height: Int) {
        val safeW = width.coerceIn(320, 3840)
        val safeH = height.coerceIn(240, 2160)
        displayDimensions[displayNumber] = safeW to safeH
        val client = clients[displayNumber]
        if (client != null && client.isConnected()) {
            client.requestDesktopSize(safeW, safeH)
            publishSnapshots(status = "Requested ${safeW}×${safeH} on :$displayNumber")
        } else {
            ioExecutor.execute {
                stopDisplay(displayNumber)
                ensureXvncStarted(displayNumber, safeW, safeH)
            }
        }
    }

    fun stopDisplay(displayNumber: Int) {
        notifiedGuiDisplays.remove(displayNumber)
        watchingDisplays.remove(displayNumber)?.set(false)
        clients.remove(displayNumber)?.disconnect()
        managedProcesses.remove(displayNumber)?.let { proc ->
            runCatching { proc.destroy() }
            runCatching {
                if (proc.isAlive) proc.destroyForcibly()
            }
        }
        // Also cleanly terminate any Xvnc started from the user's shell on this display
        runCatching {
            val binDir = TermuxConstants.TERMUX_BIN_PREFIX_DIR
            val pkill = File(binDir, "pkill")
            if (pkill.exists()) {
                ProcessBuilder(pkill.absolutePath, "-f", "Xvnc :$displayNumber").start().waitFor()
            }
        }
        val tmpDir = File(TermuxConstants.TERMUX_PREFIX_DIR, "tmp")
        runCatching { File(tmpDir, ".X$displayNumber-lock").delete() }
        runCatching { File(tmpDir, ".X11-unix/X$displayNumber").delete() }

        val remainingActive = managedProcesses.keys.sorted().firstOrNull() ?: DEFAULT_DISPLAY_NUMBER
        publishSnapshots(activeDisplay = remainingActive, status = "Closed Display :$displayNumber")
    }

    fun shutdownAll() {
        val allDisplays = (managedProcesses.keys + clients.keys + watchingDisplays.keys).toSet()
        allDisplays.forEach { stopDisplay(it) }
    }

    /**
     * Watches in background for `Xvnc :<displayNumber>` to come online (e.g. during one-time
     * `tigervnc` installation or shell `vncserver`/`Xvnc` start), then connects [RfbVncClient]
     * and optionally triggers auto-open + notification.
     */
    fun watchForServerAndConnect(
        displayNumber: Int = DEFAULT_DISPLAY_NUMBER,
        autoOpenOnConnect: Boolean = true,
        timeoutMs: Long = 120_000L,
        markInstalling: Boolean = false
    ) {
        if (markInstalling) {
            _state.update {
                it.copy(
                    isInstalling = true,
                    statusMessage = "Installing TigerVNC display server in Terminal..."
                )
            }
        }
        val activeFlag = AtomicBoolean(true)
        watchingDisplays.put(displayNumber, activeFlag)?.set(false)

        ioExecutor.execute {
            val deadline = System.currentTimeMillis() + timeoutMs
            while (activeFlag.get() && System.currentTimeMillis() < deadline) {
                val installedNow = isTigerVncInstalled()
                if (installedNow && !_state.value.isTigerVncInstalled) {
                    _state.update { it.copy(isTigerVncInstalled = true) }
                }
                if (isPortListening(displayNumber, 150)) {
                    connectClientIfNeeded(displayNumber)
                    _state.update {
                        it.copy(
                            isTigerVncInstalled = true,
                            isInstalling = false,
                            isStarting = false,
                            activeDisplayNumber = displayNumber,
                            statusMessage = "Connected to DISPLAY=:$displayNumber"
                        )
                    }
                    publishSnapshots(activeDisplay = displayNumber, isInstalling = false, isStarting = false)
                    if (autoOpenOnConnect) {
                        guiContentCallback?.invoke(displayNumber, "Display :$displayNumber", true)
                    }
                    return@execute
                }
                try {
                    Thread.sleep(600L)
                } catch (_: InterruptedException) {
                    return@execute
                }
            }
            if (activeFlag.get()) {
                _state.update {
                    it.copy(
                        isTigerVncInstalled = isTigerVncInstalled(),
                        isInstalling = false,
                        isStarting = false
                    )
                }
            }
        }
    }

    /**
     * One-time install command for real Termux `tigervnc` (`Xvnc`) from `x11-repo`.
     */
    fun buildInstallTigerVncCommand(): String {
        return "apt update && apt install -y x11-repo && apt update && apt install -y tigervnc"
    }

    /**
     * Shell snippet that ensures `Xvnc :<displayNumber>` is running in background and waits
     * until `$PREFIX/tmp/.X11-unix/X<displayNumber>` is accepting X11 connections.
     */
    fun buildEnsureXvncShellSnippet(
        displayNumber: Int = DEFAULT_DISPLAY_NUMBER,
        width: Int = DEFAULT_WIDTH,
        height: Int = DEFAULT_HEIGHT
    ): String {
        val port = rfbPortFor(displayNumber)
        return "(" +
            "if ! [ -S \"\$PREFIX/tmp/.X11-unix/X$displayNumber\" ]; then " +
            "rm -f \"\$PREFIX/tmp/.X$displayNumber-lock\" \"\$PREFIX/tmp/.X11-unix/X$displayNumber\"; " +
            "mkdir -p \"\$PREFIX/tmp/.X11-unix\"; " +
            "Xvnc :$displayNumber -geometry ${width}x${height} -depth 24 -SecurityTypes None -localhost -rfbport $port -AlwaysShared -AcceptSetDesktopSize -dpi 96 >/dev/null 2>&1 & " +
            "for _i in 1 2 3 4 5 6 7 8 9 10 11 12 13 14 15 16 17 18 19 20; do " +
            "[ -S \"\$PREFIX/tmp/.X11-unix/X$displayNumber\" ] && break; sleep 0.2; done; " +
            "(command -v openbox >/dev/null 2>&1 && DISPLAY=:$displayNumber openbox >/dev/null 2>&1 &) || true; " +
            "fi" +
            ")"
    }

    fun markGuiStartedManually(displayNumber: Int, label: String = "") {
        notifiedGuiDisplays[displayNumber] = true
        publishSnapshots(activeDisplay = displayNumber, status = "Running GUI on DISPLAY=:$displayNumber")
        guiContentCallback?.invoke(displayNumber, label.ifBlank { "Display :$displayNumber" }, true)
    }

    private fun publishSnapshots(
        activeDisplay: Int? = null,
        status: String? = null,
        isStarting: Boolean? = null,
        isInstalling: Boolean? = null
    ) {
        val allNums = (managedProcesses.keys + clients.keys + setOf(DEFAULT_DISPLAY_NUMBER))
            .distinct()
            .sorted()

        val snapshots = allNums.map { num ->
            val client = clients[num]
            val dims = displayDimensions[num]
            val connected = client?.isConnected() == true
            val procAlive = managedProcesses[num]?.isAlive == true
            val running = connected || procAlive || isUnixSocketReady(num)
            VncDisplaySnapshot(
                displayNumber = num,
                rfbPort = rfbPortFor(num),
                width = client?.framebufferWidth?.takeIf { it > 0 } ?: dims?.first ?: DEFAULT_WIDTH,
                height = client?.framebufferHeight?.takeIf { it > 0 } ?: dims?.second ?: DEFAULT_HEIGHT,
                isServerRunning = running,
                isConnected = connected,
                hasVisibleGuiContent = (client?.hasDetectedGuiContent == true) || (notifiedGuiDisplays[num] == true),
                desktopName = client?.desktopName.orEmpty()
            )
        }

        _state.update { cur ->
            val resolvedActive = activeDisplay
                ?: if (snapshots.any { it.displayNumber == cur.activeDisplayNumber }) cur.activeDisplayNumber
                else snapshots.first().displayNumber
            cur.copy(
                isTigerVncInstalled = isTigerVncInstalled(),
                isStarting = isStarting ?: cur.isStarting,
                isInstalling = isInstalling ?: cur.isInstalling,
                activeDisplayNumber = resolvedActive,
                displays = snapshots,
                statusMessage = status ?: cur.statusMessage
            )
        }
    }
}
