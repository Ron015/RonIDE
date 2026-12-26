package com.ronide.preview

import java.io.BufferedOutputStream
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.URLDecoder
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Lightweight embedded static HTTP server strictly bound to loopback (127.0.0.1)
 * for serving HTML/CSS/JS/SVG previews directly in the system browser.
 */
object LocalPreviewServer {

    private val lock = Any()
    private var serverSocket: ServerSocket? = null
    private var acceptThread: Thread? = null
    private val workerPool = Executors.newCachedThreadPool { r ->
        Thread(r, "ronide-preview-worker").apply { isDaemon = true }
    }
    private val running = AtomicBoolean(false)

    @Volatile
    private var currentRootDir: File? = null

    @Volatile
    private var currentPort: Int = 0

    val activePort: Int get() = if (running.get()) currentPort else 0
    val isRunning: Boolean get() = running.get()

    /**
     * Starts (or reuses/re-roots) the loopback server for [rootDir] on [preferredPort].
     * Falls back to an available ephemeral port if [preferredPort] is occupied.
     * Returns the full `http://127.0.0.1:<port>/<entryRelativePath>` URL.
     */
    fun startAndBuildUrl(
        rootDir: File,
        entryRelativePath: String,
        preferredPort: Int = 8080
    ): String {
        val canonicalRoot = rootDir.canonicalFile
        val safePort = if (preferredPort == 0) 0 else preferredPort.coerceIn(1024, 65535)

        synchronized(lock) {
            val needRestart = !running.get() ||
                serverSocket == null ||
                serverSocket?.isClosed == true ||
                (currentPort != safePort && safePort != 0)

            currentRootDir = canonicalRoot

            if (needRestart) {
                stopLocked()
                val loopback = InetAddress.getByName("127.0.0.1")
                val socket = try {
                    ServerSocket(safePort, 32, loopback)
                } catch (_: Exception) {
                    ServerSocket(0, 32, loopback)
                }
                socket.reuseAddress = true
                serverSocket = socket
                currentPort = socket.localPort
                running.set(true)

                acceptThread = Thread({
                    while (running.get()) {
                        val client = try {
                            socket.accept()
                        } catch (_: SocketException) {
                            break
                        } catch (_: Exception) {
                            if (!running.get()) break
                            continue
                        }
                        workerPool.execute { handleClient(client) }
                    }
                }, "ronide-preview-accept").apply {
                    isDaemon = true
                    start()
                }
            }
        }

        val cleanEntry = entryRelativePath.replace('\\', '/').trimStart('/')
        return "http://127.0.0.1:$currentPort/$cleanEntry"
    }

    fun stop() {
        synchronized(lock) {
            stopLocked()
        }
    }

    private fun stopLocked() {
        running.set(false)
        runCatching { serverSocket?.close() }
        serverSocket = null
        acceptThread = null
        currentPort = 0
    }

    private fun handleClient(socket: Socket) {
        socket.use { sock ->
            runCatching {
                sock.soTimeout = 10_000
                val reader = BufferedReader(InputStreamReader(sock.getInputStream(), Charsets.UTF_8))
                val requestLine = reader.readLine() ?: return
                // Drain headers
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.isEmpty()) break
                }

                val parts = requestLine.split(' ')
                if (parts.size < 2) {
                    sendSimpleResponse(sock, 400, "Bad Request", "Invalid HTTP request")
                    return
                }
                val method = parts[0].uppercase()
                if (method != "GET" && method != "HEAD") {
                    sendSimpleResponse(sock, 405, "Method Not Allowed", "Only GET/HEAD supported")
                    return
                }

                val rawPath = parts[1].substringBefore('?').substringBefore('#')
                val decoded = runCatching { URLDecoder.decode(rawPath, "UTF-8") }.getOrDefault(rawPath)
                val normalized = decoded.replace('\\', '/').trimStart('/')

                val root = currentRootDir ?: run {
                    sendSimpleResponse(sock, 503, "Service Unavailable", "No active project")
                    return
                }

                val target = resolveSafeFile(root, normalized) ?: run {
                    sendSimpleResponse(sock, 403, "Forbidden", "Access denied")
                    return
                }

                val fileToServe = when {
                    target.isFile -> target
                    target.isDirectory -> {
                        val index = File(target, "index.html")
                        if (index.isFile) index else File(target, "index.htm")
                    }
                    else -> target
                }

                if (!fileToServe.exists() || !fileToServe.isFile) {
                    sendSimpleResponse(sock, 404, "Not Found", "File not found: /$normalized")
                    return
                }

                val mime = mimeTypeFor(fileToServe.name)
                val contentLength = fileToServe.length()
                val header = buildString {
                    append("HTTP/1.1 200 OK\r\n")
                    append("Content-Type: $mime\r\n")
                    append("Content-Length: $contentLength\r\n")
                    append("Cache-Control: no-store\r\n")
                    append("X-Content-Type-Options: nosniff\r\n")
                    append("Connection: close\r\n\r\n")
                }

                val out = BufferedOutputStream(sock.getOutputStream())
                out.write(header.toByteArray(Charsets.US_ASCII))
                if (method == "GET") {
                    fileToServe.inputStream().use { input ->
                        val buf = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(buf)
                            if (read <= 0) break
                            out.write(buf, 0, read)
                        }
                    }
                }
                out.flush()
            }
        }
    }

    internal fun resolveSafeFile(canonicalRoot: File, relativePath: String): File? {
        val rootPath = canonicalRoot.canonicalPath
        val rootPrefix = if (rootPath.endsWith(File.separator)) rootPath else "$rootPath${File.separator}"
        val clean = relativePath.trimStart('/')
        val candidate = if (clean.isEmpty()) File(canonicalRoot, "index.html") else File(canonicalRoot, clean)
        val canonicalCandidate = runCatching { candidate.canonicalFile }.getOrNull() ?: return null
        val candidatePath = canonicalCandidate.path
        return if (candidatePath == rootPath || candidatePath.startsWith(rootPrefix)) {
            canonicalCandidate
        } else {
            null
        }
    }

    private fun sendSimpleResponse(socket: Socket, code: Int, reason: String, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val header = buildString {
            append("HTTP/1.1 $code $reason\r\n")
            append("Content-Type: text/plain; charset=utf-8\r\n")
            append("Content-Length: ${bytes.size}\r\n")
            append("Cache-Control: no-store\r\n")
            append("Connection: close\r\n\r\n")
        }
        val out = BufferedOutputStream(socket.getOutputStream())
        out.write(header.toByteArray(Charsets.US_ASCII))
        out.write(bytes)
        out.flush()
    }

    fun mimeTypeFor(fileName: String): String {
        return when (fileName.substringAfterLast('.', "").lowercase()) {
            "html", "htm" -> "text/html; charset=utf-8"
            "css" -> "text/css; charset=utf-8"
            "js", "mjs", "cjs" -> "application/javascript; charset=utf-8"
            "json", "map" -> "application/json; charset=utf-8"
            "svg" -> "image/svg+xml"
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            "ico" -> "image/x-icon"
            "bmp" -> "image/bmp"
            "woff" -> "font/woff"
            "woff2" -> "font/woff2"
            "ttf" -> "font/ttf"
            "otf" -> "font/otf"
            "mp4" -> "video/mp4"
            "webm" -> "video/webm"
            "mp3" -> "audio/mpeg"
            "wav" -> "audio/wav"
            "ogg" -> "audio/ogg"
            "wasm" -> "application/wasm"
            "pdf" -> "application/pdf"
            "txt", "md", "log" -> "text/plain; charset=utf-8"
            "xml" -> "application/xml; charset=utf-8"
            else -> "application/octet-stream"
        }
    }
}
