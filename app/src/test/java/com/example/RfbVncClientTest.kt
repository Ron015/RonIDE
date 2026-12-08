package com.example

import com.example.data.model.CodeLanguage
import com.example.data.terminal.GuiCodeDetector
import com.example.data.terminal.RfbVncClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import java.util.zip.Deflater

class RfbVncClientTest {

    @Test
    fun rfb38HandshakeDecodesRawCopyRectZlibDesktopSizeAndSendsInput() {
        val serverSocket = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))
        val port = serverSocket.localPort
        val displayNum = port - 5900

        val receivedKeyEvent = AtomicReference<Pair<Boolean, Int>?>(null)
        val receivedPointerEvent = AtomicReference<Triple<Int, Int, Int>?>(null)
        val inputReceivedLatch = CountDownLatch(2)
        val serverError = AtomicReference<Throwable?>(null)

        val serverThread = Thread {
            try {
                serverSocket.accept().use { sock ->
                    sock.soTimeout = 5000
                    val inp = DataInputStream(sock.getInputStream())
                    val out = DataOutputStream(sock.getOutputStream())

                    // 1. ProtocolVersion handshake (RFB 3.8)
                    out.write("RFB 003.008\n".toByteArray(Charsets.US_ASCII))
                    out.flush()
                    val clientVer = ByteArray(12)
                    inp.readFully(clientVer)
                    assertEquals("RFB 003.008\n", String(clientVer, Charsets.US_ASCII))

                    // 2. Security types: 1 -> None (1)
                    out.writeByte(1)
                    out.writeByte(1)
                    out.flush()
                    val selectedSec = inp.readUnsignedByte()
                    assertEquals(1, selectedSec)
                    // SecurityResult = OK (0)
                    out.writeInt(0)
                    out.flush()

                    // 3. ClientInit
                    val sharedFlag = inp.readUnsignedByte()
                    assertEquals(1, sharedFlag)

                    // 4. ServerInit (8x4 framebuffer, desktopName="RonXvnc")
                    out.writeShort(8)
                    out.writeShort(4)
                    // 16-byte server pixel format
                    out.write(ByteArray(16))
                    val nameBytes = "RonXvnc".toByteArray(Charsets.UTF_8)
                    out.writeInt(nameBytes.size)
                    out.write(nameBytes)
                    out.flush()

                    // Wait for SetPixelFormat (0), SetEncodings (2), and first FramebufferUpdateRequest (3)
                    var gotFirstFbuReq = false
                    while (!gotFirstFbuReq) {
                        val msgType = inp.readUnsignedByte()
                        when (msgType) {
                            0 -> inp.readFully(ByteArray(19)) // SetPixelFormat
                            2 -> {
                                inp.readUnsignedByte() // pad
                                val count = inp.readUnsignedShort()
                                inp.readFully(ByteArray(count * 4))
                            }
                            3 -> {
                                inp.readFully(ByteArray(9)) // incremental + x,y,w,h
                                gotFirstFbuReq = true
                            }
                        }
                    }

                    // 5. Send FramebufferUpdate with 3 rectangles:
                    //    - Rect 1 (Raw): 2x1 at (0,0) = Red (#FF0000), Green (#00FF00)
                    //    - Rect 2 (CopyRect): 2x1 at (2,0) copied from (0,0)
                    //    - Rect 3 (Zlib): 1x1 at (4,0) = Blue (#0000FF)
                    out.writeByte(0) // FramebufferUpdate
                    out.writeByte(0) // padding
                    out.writeShort(3) // 3 rects

                    // Rect 1: Raw (little-endian BGRX per client SetPixelFormat: B=byte0, G=byte1, R=byte2, pad=byte3)
                    out.writeShort(0); out.writeShort(0); out.writeShort(2); out.writeShort(1)
                    out.writeInt(0) // Raw
                    out.write(byteArrayOf(0x00, 0x00, 0xFF.toByte(), 0x00, 0x00, 0xFF.toByte(), 0x00, 0x00))

                    // Rect 2: CopyRect from (0,0) to (2,0)
                    out.writeShort(2); out.writeShort(0); out.writeShort(2); out.writeShort(1)
                    out.writeInt(1) // CopyRect
                    out.writeShort(0); out.writeShort(0)

                    // Rect 3: Zlib (6) 1x1 Blue at (4,0) -> B=0xFF, G=0x00, R=0x00, pad=0x00
                    val bluePixel = byteArrayOf(0xFF.toByte(), 0x00, 0x00, 0x00)
                    val deflater = Deflater()
                    deflater.setInput(bluePixel)
                    val zBuf = ByteArray(128)
                    val zLen = deflater.deflate(zBuf, 0, zBuf.size, Deflater.SYNC_FLUSH)
                    deflater.end()

                    out.writeShort(4); out.writeShort(0); out.writeShort(1); out.writeShort(1)
                    out.writeInt(6) // Zlib
                    out.writeInt(zLen)
                    out.write(zBuf, 0, zLen)
                    out.flush()

                    // Read client KeyEvent (4) & PointerEvent (5)
                    while (inputReceivedLatch.count > 0) {
                        val msgType = inp.readUnsignedByte()
                        when (msgType) {
                            3 -> inp.readFully(ByteArray(9))
                            4 -> {
                                val down = inp.readUnsignedByte() != 0
                                inp.readUnsignedShort()
                                val keySym = inp.readInt()
                                receivedKeyEvent.set(down to keySym)
                                inputReceivedLatch.countDown()
                            }
                            5 -> {
                                val mask = inp.readUnsignedByte()
                                val x = inp.readUnsignedShort()
                                val y = inp.readUnsignedShort()
                                receivedPointerEvent.set(Triple(x, y, mask))
                                inputReceivedLatch.countDown()
                            }
                            else -> break
                        }
                    }
                }
            } catch (t: Throwable) {
                serverError.set(t)
            } finally {
                runCatching { serverSocket.close() }
            }
        }
        serverThread.start()

        val connectedLatch = CountDownLatch(1)
        val frameLatch = CountDownLatch(1)
        val detectedGui = AtomicBoolean(false)

        val client = RfbVncClient(displayNumber = displayNum)
        client.addListener(object : RfbVncClient.Listener {
            override fun onConnected(width: Int, height: Int, desktopName: String) {
                connectedLatch.countDown()
            }

            override fun onFrameUpdated(width: Int, height: Int, hasVisibleWindowContent: Boolean) {
                if (hasVisibleWindowContent) detectedGui.set(true)
                frameLatch.countDown()
            }
        })

        try {
            client.connectAsync()
            assertTrue("Client should complete RFB 3.8 handshake", connectedLatch.await(4, TimeUnit.SECONDS))
            assertEquals(8, client.framebufferWidth)
            assertEquals(4, client.framebufferHeight)
            assertEquals("RonXvnc", client.desktopName)

            assertTrue("Client should decode initial framebuffer update", frameLatch.await(4, TimeUnit.SECONDS))
            assertTrue("Non-uniform GUI pixels should trigger GUI detection", detectedGui.get())

            val pixels = client.copyPixels()
            assertEquals(8 * 4, pixels.size)
            assertEquals(0xFFFF0000.toInt(), pixels[0]) // Raw Red
            assertEquals(0xFF00FF00.toInt(), pixels[1]) // Raw Green
            assertEquals(0xFFFF0000.toInt(), pixels[2]) // CopyRect Red
            assertEquals(0xFF00FF00.toInt(), pixels[3]) // CopyRect Green
            assertEquals(0xFF0000FF.toInt(), pixels[4]) // Zlib Blue

            // Send KeyEvent & PointerEvent to server
            client.sendKeyEvent(0x0061, true)
            client.sendPointerEvent(5, 2, 1)
            assertTrue("Server should receive KeyEvent and PointerEvent", inputReceivedLatch.await(4, TimeUnit.SECONDS))
            assertEquals(true to 0x0061, receivedKeyEvent.get())
            assertEquals(Triple(5, 2, 1), receivedPointerEvent.get())
        } finally {
            client.disconnect()
            serverThread.join(2000)
        }

        if (serverError.get() != null) {
            throw AssertionError("Mock RFB server failed", serverError.get())
        }
    }

    @Test
    fun guiCodeDetectorIdentifiesGuiToolkitsAcrossAllLanguages() {
        // Python GUI vs CLI
        assertTrue(GuiCodeDetector.usesGuiToolkit("import tkinter as tk\nroot = tk.Tk()", CodeLanguage.PYTHON))
        assertTrue(GuiCodeDetector.usesGuiToolkit("import pygame\npygame.init()", CodeLanguage.PYTHON))
        assertTrue(GuiCodeDetector.usesGuiToolkit("import matplotlib.pyplot as plt\nplt.show()", CodeLanguage.PYTHON))
        assertFalse(GuiCodeDetector.usesGuiToolkit("print('hello world')", CodeLanguage.PYTHON))

        // C / C++ GUI vs CLI
        assertTrue(GuiCodeDetector.usesGuiToolkit("#include <X11/Xlib.h>\nint main(){}", CodeLanguage.C))
        assertTrue(GuiCodeDetector.usesGuiToolkit("#include <gtk/gtk.h>\nint main(){}", CodeLanguage.C))
        assertTrue(GuiCodeDetector.usesGuiToolkit("#include <SDL2/SDL.h>\nint main(){}", CodeLanguage.CPP))
        assertFalse(GuiCodeDetector.usesGuiToolkit("#include <stdio.h>\nint main(){ puts(\"hi\"); }", CodeLanguage.C))

        // Java / Kotlin / Go / Rust / Ruby / Shell
        assertTrue(GuiCodeDetector.usesGuiToolkit("import javax.swing.JFrame;\nclass App {}", CodeLanguage.JAVA))
        assertFalse(GuiCodeDetector.usesGuiToolkit("class App { public static void main(String[] a){} }", CodeLanguage.JAVA))
        assertTrue(GuiCodeDetector.usesGuiToolkit("import \"fyne.io/fyne/v2/app\"", CodeLanguage.GO))
        assertTrue(GuiCodeDetector.usesGuiToolkit("use eframe::egui;", CodeLanguage.RUST))
        assertTrue(GuiCodeDetector.usesGuiToolkit("require 'tk'\nTkRoot.new", CodeLanguage.RUBY))
        assertTrue(GuiCodeDetector.usesGuiToolkit("xclock &", CodeLanguage.SHELL))
    }
}
