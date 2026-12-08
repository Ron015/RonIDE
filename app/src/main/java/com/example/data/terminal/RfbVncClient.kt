package com.example.data.terminal

import android.graphics.Bitmap
import android.util.Log
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.Inflater

/**
 * Pure-Kotlin RFC 6143 (RFB 3.8 / 3.7 / 3.3) native VNC client tailored for local Termux `Xvnc`
 * (`tigervnc`) displays over `127.0.0.1:(5900 + displayNumber)`.
 *
 * Supports Raw (0), CopyRect (1), Zlib (6), DesktopSize (-223), and ExtendedDesktopSize (-308)
 * encodings, plus interactive PointerEvent, KeyEvent, Clipboard, and SetDesktopSize resizing.
 */
class RfbVncClient(
    val displayNumber: Int,
    val host: String = "127.0.0.1",
    val port: Int = 5900 + displayNumber
) {
    interface Listener {
        fun onConnected(width: Int, height: Int, desktopName: String) {}
        fun onFrameUpdated(width: Int, height: Int, hasVisibleWindowContent: Boolean) {}
        fun onDisconnected(reason: String?) {}
        fun onServerClipboard(text: String) {}
    }

    private val running = AtomicBoolean(false)
    private val connected = AtomicBoolean(false)
    private val listeners = CopyOnWriteArrayList<Listener>()
    private val writeLock = Any()
    private val frameLock = Any()

    @Volatile
    var framebufferWidth: Int = 0
        private set

    @Volatile
    var framebufferHeight: Int = 0
        private set

    @Volatile
    var desktopName: String = ""
        private set

    @Volatile
    var supportsExtendedDesktopSize: Boolean = false
        private set

    @Volatile
    var hasDetectedGuiContent: Boolean = false
        private set

    private var screenId: Int = 0
    private var screenFlags: Int = 0
    private var socket: Socket? = null
    private var outStream: DataOutputStream? = null
    private var readerThread: Thread? = null

    private var pixels: IntArray = IntArray(0)
    private var bitmap: Bitmap? = null
    private var baselineCornerPixel: Int? = null
    private var receivedInitialFrame = false

    fun addListener(listener: Listener) {
        if (!listeners.contains(listener)) {
            listeners.add(listener)
        }
    }

    fun removeListener(listener: Listener) {
        listeners.remove(listener)
    }

    fun isConnected(): Boolean = connected.get()

    fun isRunning(): Boolean = running.get()

    fun withBitmap(block: (Bitmap?) -> Unit) {
        synchronized(frameLock) {
            val bmp = bitmap
            if (bmp != null && !bmp.isRecycled) {
                block(bmp)
            } else {
                block(null)
            }
        }
    }

    /**
     * Returns a snapshot copy of raw ARGB pixels (useful for JVM unit tests without Android Bitmap).
     */
    fun copyPixels(): IntArray = synchronized(frameLock) { pixels.copyOf() }

    fun connectAsync() {
        if (!running.compareAndSet(false, true)) return
        readerThread = Thread({ runLoop() }, "RonVNC-Client-:$displayNumber").apply {
            isDaemon = true
            start()
        }
    }

    fun disconnect() {
        running.set(false)
        connected.set(false)
        val s = socket
        socket = null
        outStream = null
        runCatching { s?.close() }
    }

    fun sendPointerEvent(x: Int, y: Int, buttonMask: Int) {
        if (!connected.get()) return
        val w = framebufferWidth
        val h = framebufferHeight
        if (w <= 0 || h <= 0) return
        val cx = x.coerceIn(0, w - 1)
        val cy = y.coerceIn(0, h - 1)
        sendBytes { out ->
            out.writeByte(5) // PointerEvent
            out.writeByte(buttonMask and 0xFF)
            out.writeShort(cx)
            out.writeShort(cy)
        }
    }

    fun sendKeyEvent(keySym: Int, down: Boolean) {
        if (!connected.get() || keySym <= 0) return
        sendBytes { out ->
            out.writeByte(4) // KeyEvent
            out.writeByte(if (down) 1 else 0)
            out.writeShort(0) // padding
            out.writeInt(keySym)
        }
    }

    fun sendClientCutText(text: String) {
        if (!connected.get()) return
        val bytes = text.toByteArray(StandardCharsets.ISO_8859_1)
        sendBytes { out ->
            out.writeByte(6)
            out.writeByte(0)
            out.writeShort(0)
            out.writeInt(bytes.size)
            out.write(bytes)
        }
    }

    fun requestDesktopSize(width: Int, height: Int) {
        if (!connected.get() || !supportsExtendedDesktopSize) return
        val safeW = width.coerceIn(320, 3840)
        val safeH = height.coerceIn(240, 2160)
        if (safeW == framebufferWidth && safeH == framebufferHeight) return
        sendBytes { out ->
            out.writeByte(251) // SetDesktopSize
            out.writeByte(0)
            out.writeShort(safeW)
            out.writeShort(safeH)
            out.writeByte(1) // number of screens
            out.writeByte(0) // padding
            out.writeInt(screenId)
            out.writeShort(0) // x
            out.writeShort(0) // y
            out.writeShort(safeW)
            out.writeShort(safeH)
            out.writeInt(screenFlags)
        }
    }

    fun requestFullUpdate() {
        val w = framebufferWidth
        val h = framebufferHeight
        if (connected.get() && w > 0 && h > 0) {
            sendFramebufferUpdateRequest(incremental = false, x = 0, y = 0, w = w, h = h)
        }
    }

    private fun runLoop() {
        var disconnectReason: String? = null
        val inflater = Inflater()
        try {
            val addr = if (host == "127.0.0.1") {
                InetAddress.getByAddress("127.0.0.1", byteArrayOf(127, 0, 0, 1))
            } else {
                InetAddress.getByName(host)
            }
            val sock = Socket()
            sock.tcpNoDelay = true
            sock.soTimeout = 10_000
            sock.connect(InetSocketAddress(addr, port), 3_000)
            sock.soTimeout = 0 // Blocking reads once connected
            socket = sock

            val input = DataInputStream(BufferedInputStream(sock.getInputStream(), 65536))
            val output = DataOutputStream(BufferedOutputStream(sock.getOutputStream(), 16384))
            outStream = output

            // 1. RFB ProtocolVersion handshake
            val serverVerBytes = ByteArray(12)
            input.readFully(serverVerBytes)
            val serverVer = String(serverVerBytes, StandardCharsets.US_ASCII)
            if (!serverVer.startsWith("RFB ")) {
                throw IOException("Invalid RFB server banner: $serverVer")
            }
            val minor = serverVer.substring(8, 11).trim().toIntOrNull() ?: 8
            val clientMinor = when {
                minor >= 8 -> 8
                minor >= 7 -> 7
                else -> 3
            }
            val clientBanner = "RFB 003.00$clientMinor\n".toByteArray(StandardCharsets.US_ASCII)
            output.write(clientBanner)
            output.flush()

            // 2. Security negotiation (None = 1)
            negotiateSecurity(input, output, clientMinor)

            // 3. ClientInit (shared = 1)
            output.writeByte(1)
            output.flush()

            // 4. ServerInit
            val initW = input.readUnsignedShort()
            val initH = input.readUnsignedShort()
            val serverPixelFormat = ByteArray(16)
            input.readFully(serverPixelFormat)
            val nameLen = input.readInt().coerceIn(0, 4096)
            val nameBytes = ByteArray(nameLen)
            if (nameLen > 0) input.readFully(nameBytes)
            desktopName = String(nameBytes, StandardCharsets.UTF_8)

            allocateFramebuffer(initW, initH)

            // 5. SetPixelFormat -> 32-bit RGBX little-endian (direct ARGB_8888 mapping)
            sendSetPixelFormat(output)

            // 6. SetEncodings -> CopyRect, Zlib, Raw, DesktopSize, ExtendedDesktopSize
            sendSetEncodings(output)

            connected.set(true)
            receivedInitialFrame = false
            baselineCornerPixel = null
            hasDetectedGuiContent = false
            listeners.forEach { it.onConnected(framebufferWidth, framebufferHeight, desktopName) }

            // 7. Request full initial frame
            sendFramebufferUpdateRequest(false, 0, 0, framebufferWidth, framebufferHeight)

            // 8. Main server-to-client message loop
            while (running.get()) {
                val msgType = input.read()
                if (msgType < 0) break
                when (msgType) {
                    0 -> handleFramebufferUpdate(input, inflater)
                    1 -> handleSetColourMapEntries(input)
                    2 -> Unit // Bell
                    3 -> handleServerCutText(input)
                    else -> {
                        Log.w(TAG, "Unknown RFB message type $msgType on :$displayNumber")
                        break
                    }
                }
            }
        } catch (_: EOFException) {
            disconnectReason = "VNC server closed connection"
        } catch (e: IOException) {
            if (running.get()) {
                disconnectReason = e.message ?: "VNC I/O error"
                Log.w(TAG, "VNC client :$displayNumber disconnected: $disconnectReason")
            }
        } catch (t: Throwable) {
            if (running.get()) {
                disconnectReason = t.message ?: t.javaClass.simpleName
                Log.e(TAG, "VNC client :$displayNumber error", t)
            }
        } finally {
            inflater.end()
            val wasConnected = connected.getAndSet(false)
            running.set(false)
            runCatching { socket?.close() }
            socket = null
            outStream = null
            if (wasConnected || disconnectReason != null) {
                listeners.forEach { it.onDisconnected(disconnectReason) }
            }
        }
    }

    private fun negotiateSecurity(input: DataInputStream, output: DataOutputStream, minor: Int) {
        if (minor <= 3) {
            val secType = input.readInt()
            when (secType) {
                0 -> throw IOException(readReasonString(input))
                1 -> return // None
                else -> throw IOException("Unsupported RFB 3.3 security type: $secType")
            }
        }
        val numTypes = input.readUnsignedByte()
        if (numTypes == 0) {
            throw IOException(readReasonString(input))
        }
        val types = ByteArray(numTypes)
        input.readFully(types)
        val hasNone = types.any { (it.toInt() and 0xFF) == 1 }
        if (!hasNone) {
            throw IOException("VNC server requires authentication (restart display with SecurityTypes=None)")
        }
        output.writeByte(1) // SecurityType None
        output.flush()

        if (minor >= 8) {
            val result = input.readInt()
            if (result != 0) {
                throw IOException("VNC security rejected: ${readReasonString(input)}")
            }
        }
    }

    private fun readReasonString(input: DataInputStream): String {
        val len = input.readInt().coerceIn(0, 1024)
        val buf = ByteArray(len)
        if (len > 0) input.readFully(buf)
        return String(buf, StandardCharsets.UTF_8)
    }

    private fun sendSetPixelFormat(output: DataOutputStream) {
        synchronized(writeLock) {
            output.writeByte(0) // SetPixelFormat
            output.writeByte(0)
            output.writeShort(0)
            output.writeByte(32) // bitsPerPixel
            output.writeByte(24) // depth
            output.writeByte(0)  // bigEndian = false (little-endian)
            output.writeByte(1)  // trueColor = true
            output.writeShort(255) // redMax
            output.writeShort(255) // greenMax
            output.writeShort(255) // blueMax
            output.writeByte(16) // redShift
            output.writeByte(8)  // greenShift
            output.writeByte(0)  // blueShift
            output.writeByte(0)
            output.writeShort(0)
            output.flush()
        }
    }

    private fun sendSetEncodings(output: DataOutputStream) {
        val encodings = intArrayOf(
            ENCODING_COPY_RECT,
            ENCODING_ZLIB,
            ENCODING_RAW,
            ENCODING_DESKTOP_SIZE,
            ENCODING_EXTENDED_DESKTOP_SIZE
        )
        synchronized(writeLock) {
            output.writeByte(2) // SetEncodings
            output.writeByte(0)
            output.writeShort(encodings.size)
            for (enc in encodings) {
                output.writeInt(enc)
            }
            output.flush()
        }
    }

    private fun sendFramebufferUpdateRequest(incremental: Boolean, x: Int, y: Int, w: Int, h: Int) {
        if (w <= 0 || h <= 0) return
        sendBytes { out ->
            out.writeByte(3) // FramebufferUpdateRequest
            out.writeByte(if (incremental) 1 else 0)
            out.writeShort(x)
            out.writeShort(y)
            out.writeShort(w)
            out.writeShort(h)
        }
    }

    private fun handleFramebufferUpdate(input: DataInputStream, inflater: Inflater) {
        input.readUnsignedByte() // padding
        val rectCount = input.readUnsignedShort()
        var pixelDataChanged = false
        var resized = false
        var nonUniformPixelsFound = false

        for (i in 0 until rectCount) {
            val rx = input.readUnsignedShort()
            val ry = input.readUnsignedShort()
            val rw = input.readUnsignedShort()
            val rh = input.readUnsignedShort()
            val encoding = input.readInt()

            when (encoding) {
                ENCODING_RAW -> {
                    val byteCount = rw * rh * 4
                    val raw = ByteArray(byteCount)
                    input.readFully(raw)
                    if (applyRawRect(rx, ry, rw, rh, raw)) {
                        nonUniformPixelsFound = true
                    }
                    pixelDataChanged = true
                }

                ENCODING_COPY_RECT -> {
                    val srcX = input.readUnsignedShort()
                    val srcY = input.readUnsignedShort()
                    applyCopyRect(srcX, srcY, rx, ry, rw, rh)
                    pixelDataChanged = true
                }

                ENCODING_ZLIB -> {
                    val compLen = input.readInt()
                    val comp = ByteArray(compLen)
                    input.readFully(comp)
                    val raw = inflateExact(inflater, comp, rw * rh * 4)
                    if (applyRawRect(rx, ry, rw, rh, raw)) {
                        nonUniformPixelsFound = true
                    }
                    pixelDataChanged = true
                }

                ENCODING_DESKTOP_SIZE -> {
                    allocateFramebuffer(rw, rh)
                    resized = true
                }

                ENCODING_EXTENDED_DESKTOP_SIZE -> {
                    supportsExtendedDesktopSize = true
                    val nScreens = input.readUnsignedByte()
                    input.skipBytes(3)
                    for (s in 0 until nScreens) {
                        val sid = input.readInt()
                        input.readUnsignedShort() // x
                        input.readUnsignedShort() // y
                        input.readUnsignedShort() // w
                        input.readUnsignedShort() // h
                        val flags = input.readInt()
                        if (s == 0) {
                            screenId = sid
                            screenFlags = flags
                        }
                    }
                    if (rw > 0 && rh > 0 && (rw != framebufferWidth || rh != framebufferHeight)) {
                        allocateFramebuffer(rw, rh)
                        resized = true
                    }
                }

                else -> {
                    throw IOException("Unsupported RFB encoding: $encoding")
                }
            }
        }

        if (pixelDataChanged) {
            synchronized(frameLock) {
                syncBitmapLocked()
            }
            if (!receivedInitialFrame) {
                receivedInitialFrame = true
                if (nonUniformPixelsFound) {
                    hasDetectedGuiContent = true
                }
            } else if (nonUniformPixelsFound) {
                hasDetectedGuiContent = true
            }
        }

        if (pixelDataChanged || resized) {
            val w = framebufferWidth
            val h = framebufferHeight
            val hasGui = hasDetectedGuiContent
            listeners.forEach { it.onFrameUpdated(w, h, hasGui) }
        }

        // Immediately request next incremental frame (or full frame after resize)
        if (running.get() && framebufferWidth > 0 && framebufferHeight > 0) {
            sendFramebufferUpdateRequest(
                incremental = !resized,
                x = 0,
                y = 0,
                w = framebufferWidth,
                h = framebufferHeight
            )
        }
    }

    private fun allocateFramebuffer(width: Int, height: Int) {
        val safeW = width.coerceIn(1, 4096)
        val safeH = height.coerceIn(1, 4096)
        synchronized(frameLock) {
            framebufferWidth = safeW
            framebufferHeight = safeH
            pixels = IntArray(safeW * safeH) { 0xFF0E131D.toInt() }
            val old = bitmap
            bitmap = runCatching {
                Bitmap.createBitmap(safeW, safeH, Bitmap.Config.ARGB_8888)
            }.getOrNull()
            if (old != null && !old.isRecycled) {
                old.recycle()
            }
            syncBitmapLocked()
        }
    }

    private fun applyRawRect(rx: Int, ry: Int, rw: Int, rh: Int, raw: ByteArray): Boolean {
        var foundDistinctFromBackground = false
        synchronized(frameLock) {
            val fbW = framebufferWidth
            val fbH = framebufferHeight
            if (fbW <= 0 || fbH <= 0 || pixels.size < fbW * fbH) return false
            var base = baselineCornerPixel
            var srcOffset = 0
            for (row in 0 until rh) {
                val dy = ry + row
                if (dy !in 0 until fbH) {
                    srcOffset += rw * 4
                    continue
                }
                val dstRowStart = dy * fbW
                for (col in 0 until rw) {
                    val dx = rx + col
                    val b = raw[srcOffset].toInt() and 0xFF
                    val g = raw[srcOffset + 1].toInt() and 0xFF
                    val r = raw[srcOffset + 2].toInt() and 0xFF
                    srcOffset += 4
                    if (dx in 0 until fbW) {
                        val argb = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                        if (base == null) {
                            base = argb
                            baselineCornerPixel = argb
                        } else if (!foundDistinctFromBackground && argb != base) {
                            foundDistinctFromBackground = true
                        }
                        pixels[dstRowStart + dx] = argb
                    }
                }
            }
        }
        return foundDistinctFromBackground
    }

    private fun applyCopyRect(srcX: Int, srcY: Int, dstX: Int, dstY: Int, rw: Int, rh: Int) {
        synchronized(frameLock) {
            val fbW = framebufferWidth
            val fbH = framebufferHeight
            if (fbW <= 0 || fbH <= 0 || pixels.size < fbW * fbH) return
            val temp = IntArray(rw * rh)
            for (row in 0 until rh) {
                val sy = srcY + row
                if (sy in 0 until fbH) {
                    val srcStart = sy * fbW + srcX
                    val copyLen = rw.coerceAtMost(fbW - srcX).coerceAtLeast(0)
                    if (srcX >= 0 && copyLen > 0) {
                        System.arraycopy(pixels, srcStart, temp, row * rw, copyLen)
                    }
                }
            }
            for (row in 0 until rh) {
                val dy = dstY + row
                if (dy in 0 until fbH) {
                    val dstStart = dy * fbW + dstX
                    val copyLen = rw.coerceAtMost(fbW - dstX).coerceAtLeast(0)
                    if (dstX >= 0 && copyLen > 0) {
                        System.arraycopy(temp, row * rw, pixels, dstStart, copyLen)
                    }
                }
            }
        }
    }

    private fun inflateExact(inflater: Inflater, compressed: ByteArray, expectedBytes: Int): ByteArray {
        inflater.setInput(compressed)
        val out = ByteArray(expectedBytes)
        var offset = 0
        while (offset < expectedBytes) {
            val n = inflater.inflate(out, offset, expectedBytes - offset)
            if (n > 0) {
                offset += n
            } else {
                if (inflater.needsInput() || inflater.finished()) break
                throw IOException("Unexpected zlib stream state while decoding VNC rectangle")
            }
        }
        return out
    }

    private fun syncBitmapLocked() {
        val bmp = bitmap ?: return
        if (bmp.isRecycled) return
        if (bmp.width == framebufferWidth && bmp.height == framebufferHeight && pixels.size >= framebufferWidth * framebufferHeight) {
            bmp.setPixels(pixels, 0, framebufferWidth, 0, 0, framebufferWidth, framebufferHeight)
        }
    }

    private fun handleSetColourMapEntries(input: DataInputStream) {
        input.readUnsignedByte()
        input.readUnsignedShort()
        val count = input.readUnsignedShort()
        input.skipBytes(count * 6)
    }

    private fun handleServerCutText(input: DataInputStream) {
        input.skipBytes(3)
        val len = input.readInt().coerceIn(0, 65536)
        val buf = ByteArray(len)
        if (len > 0) input.readFully(buf)
        val text = String(buf, StandardCharsets.ISO_8859_1)
        listeners.forEach { it.onServerClipboard(text) }
    }

    private inline fun sendBytes(block: (DataOutputStream) -> Unit) {
        val out = outStream ?: return
        synchronized(writeLock) {
            runCatching {
                val baos = ByteArrayOutputStream(32)
                val tmp = DataOutputStream(baos)
                block(tmp)
                out.write(baos.toByteArray())
                out.flush()
            }
        }
    }

    companion object {
        private const val TAG = "RfbVncClient"
        const val ENCODING_RAW = 0
        const val ENCODING_COPY_RECT = 1
        const val ENCODING_ZLIB = 6
        const val ENCODING_DESKTOP_SIZE = -223
        const val ENCODING_EXTENDED_DESKTOP_SIZE = -308
    }
}
