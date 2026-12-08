package com.example

import com.termux.x11.X11ProtocolTypes
import com.termux.x11.X11ServerEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.DataInputStream
import java.io.OutputStream
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class X11ServerProtocolTest {

    @Test
    fun x11HandshakeTkinterFlowAndCleanRestart() {
        val displayNum = 12 // port 6012 to avoid colliding with host services
        val engine = X11ServerEngine(displayNum, 800, 600)
        assertTrue("X11ServerEngine should bind 127.0.0.1:${engine.port}", engine.start())

        val mappedLatch = CountDownLatch(1)
        engine.addListener(object : X11ServerEngine.Listener {
            override fun onFrameDirty(displayNumber: Int) = Unit
            override fun onDisplayStateChanged(
                snapshot: X11ProtocolTypes.DisplaySnapshot,
                newlyMappedWindow: Boolean
            ) {
                if (newlyMappedWindow && snapshot.mappedWindows >= 1) {
                    mappedLatch.countDown()
                }
            }
        })

        try {
            Socket("127.0.0.1", engine.port).use { socket ->
                socket.soTimeout = 3000
                val out = socket.getOutputStream()
                val input = DataInputStream(socket.getInputStream())

                // 1. Send X11 Setup request with MIT-MAGIC-COOKIE-1 auth payload
                val authName = "MIT-MAGIC-COOKIE-1".toByteArray(StandardCharsets.US_ASCII)
                val authData = ByteArray(16) { it.toByte() }
                val authNamePad = (4 - (authName.size and 3)) and 3
                val setupReq = ByteBuffer.allocate(12 + authName.size + authNamePad + authData.size)
                    .order(ByteOrder.LITTLE_ENDIAN)
                setupReq.put('l'.code.toByte()) // LSB first
                setupReq.put(0)
                setupReq.putShort(11)
                setupReq.putShort(0)
                setupReq.putShort(authName.size.toShort())
                setupReq.putShort(authData.size.toShort())
                setupReq.putShort(0)
                setupReq.put(authName)
                setupReq.put(ByteArray(authNamePad))
                setupReq.put(authData)
                out.write(setupReq.array())
                out.flush()

                // Read 8-byte Setup header
                val header = ByteArray(8)
                input.readFully(header)
                val hbb = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
                assertEquals(1, hbb.get().toInt() and 0xFF) // Success
                hbb.get()
                assertEquals(11, hbb.short.toInt() and 0xFFFF) // X11
                assertEquals(0, hbb.short.toInt() and 0xFFFF)
                val additionalWords = hbb.short.toInt() and 0xFFFF
                val body = ByteArray(additionalWords * 4)
                input.readFully(body)

                val bbb = ByteBuffer.wrap(body).order(ByteOrder.LITTLE_ENDIAN)
                bbb.int // release
                val ridBase = bbb.int
                val ridMask = bbb.int
                assertEquals("Top 3 bits of resource-id-base must be 0", 0, ridBase and -0x20000000)
                assertEquals(0x001FFFFF, ridMask)
                bbb.int // motion buffer
                val vendorLen = bbb.short.toInt() and 0xFFFF
                bbb.short // max request length
                val numRoots = bbb.get().toInt() and 0xFF
                val numFormats = bbb.get().toInt() and 0xFF
                assertEquals(1, numRoots)
                assertEquals(3, numFormats)
                bbb.position(bbb.position() + 10) // byte/bitmap/keycode/unused
                val vendorPad = (4 - (vendorLen and 3)) and 3
                bbb.position(bbb.position() + vendorLen + vendorPad)
                // 3 pixmap formats (8 bytes each)
                val formatDepths = mutableListOf<Int>()
                repeat(numFormats) {
                    formatDepths += (bbb.get().toInt() and 0xFF)
                    bbb.position(bbb.position() + 7)
                }
                assertEquals(listOf(1, 24, 32), formatDepths)
                // Screen (40 bytes)
                val rootWinId = bbb.int
                assertEquals(X11ProtocolTypes.ROOT_WINDOW_ID, rootWinId)
                bbb.position(bbb.position() + 35)
                val allowedDepthsCount = bbb.get().toInt() and 0xFF
                assertEquals(3, allowedDepthsCount)
                val allowedDepths = mutableListOf<Int>()
                repeat(allowedDepthsCount) {
                    val d = bbb.get().toInt() and 0xFF
                    allowedDepths += d
                    bbb.get() // pad
                    val visualsLen = bbb.short.toInt() and 0xFFFF
                    bbb.int // pad
                    bbb.position(bbb.position() + visualsLen * 24)
                }
                assertEquals(listOf(1, 24, 32), allowedDepths)
                assertEquals("Setup reply must end on exact byte boundary", 0, bbb.remaining())

                // 2. QueryExtension("BIG-REQUESTS") -> opcode 98
                sendQueryExtension(out, "BIG-REQUESTS")
                val extReply = readReply32(input)
                assertEquals(1, extReply[0].toInt() and 0xFF)
                assertEquals(1, extReply[8].toInt() and 0xFF) // present
                assertEquals(133, extReply[9].toInt() and 0xFF) // majorOpcode

                // 3. BigRequestsEnable -> opcode 133
                out.write(byteArrayOf(133.toByte(), 0, 1, 0))
                out.flush()
                val bigReply = readReply32(input)
                assertEquals(1, bigReply[0].toInt() and 0xFF)

                // 4. ListFontsWithInfo (opcode 50) -> must return 32-byte sentinel without hanging
                val lfwi = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
                lfwi.put(50.toByte()).put(0).putShort(2).putShort(10).putShort(0)
                out.write(lfwi.array())
                out.flush()
                val lfwiReply = readReply32(input)
                assertEquals(1, lfwiReply[0].toInt() and 0xFF)
                assertEquals(0, lfwiReply[1].toInt() and 0xFF) // nameLen == 0 sentinel

                // 5. CreateWindow + ChangeProperty(WM_NAME) + GetProperty(longLength = 0xFFFFFFFF)
                val wid = ridBase or 1
                val createWin = ByteBuffer.allocate(32).order(ByteOrder.LITTLE_ENDIAN)
                createWin.put(1.toByte()).put(24.toByte()).putShort(8)
                createWin.putInt(wid)
                createWin.putInt(rootWinId)
                createWin.putShort(0).putShort(0)
                createWin.putShort(320).putShort(240)
                createWin.putShort(0).putShort(1) // InputOutput
                createWin.putInt(0) // CopyFromParent visual
                createWin.putInt(0) // valueMask = 0
                out.write(createWin.array())

                val titleBytes = "Tkinter Demo".toByteArray(StandardCharsets.UTF_8)
                val titlePad = (4 - (titleBytes.size and 3)) and 3
                val changePropLen = 24 + titleBytes.size + titlePad
                val changeProp = ByteBuffer.allocate(changePropLen).order(ByteOrder.LITTLE_ENDIAN)
                changeProp.put(18.toByte()).put(0).putShort((changePropLen / 4).toShort())
                changeProp.putInt(wid)
                changeProp.putInt(39) // WM_NAME predefined atom
                changeProp.putInt(31) // STRING predefined atom
                changeProp.put(8.toByte()).put(0).put(0).put(0)
                changeProp.putInt(titleBytes.size)
                changeProp.put(titleBytes)
                changeProp.put(ByteArray(titlePad))
                out.write(changeProp.array())

                val getProp = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
                getProp.put(20.toByte()).put(0).putShort(6)
                getProp.putInt(wid)
                getProp.putInt(39) // WM_NAME
                getProp.putInt(0) // AnyPropertyType
                getProp.putInt(0) // offset 0
                getProp.putInt(-1) // 0xFFFFFFFF unsigned!
                out.write(getProp.array())
                out.flush()

                val gpHead = readReply32(input)
                val gpBb = ByteBuffer.wrap(gpHead).order(ByteOrder.LITTLE_ENDIAN)
                assertEquals(1, gpBb.get().toInt() and 0xFF)
                assertEquals(8, gpBb.get().toInt() and 0xFF) // format 8
                gpBb.short // seq
                val extraWords = gpBb.int
                val propType = gpBb.int
                val bytesAfter = gpBb.int
                val valueLen = gpBb.int
                assertEquals(31, propType)
                assertEquals(0, bytesAfter)
                assertEquals(titleBytes.size, valueLen)
                val gpData = ByteArray(extraWords * 4)
                input.readFully(gpData)
                assertEquals("Tkinter Demo", String(gpData, 0, valueLen, StandardCharsets.UTF_8))

                // 6. MapWindow -> triggers newlyMappedWindow callback and ConfigureNotify+MapNotify+Expose
                val mapWin = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
                mapWin.put(8.toByte()).put(0).putShort(2).putInt(wid)
                out.write(mapWin.array())
                out.flush()

                assertTrue("MapWindow should trigger GUI display notification", mappedLatch.await(2, TimeUnit.SECONDS))
                val ev1 = readReply32(input)
                val ev2 = readReply32(input)
                val ev3 = readReply32(input)
                assertEquals(22, ev1[0].toInt() and 0xFF) // ConfigureNotify
                assertEquals(19, ev2[0].toInt() and 0xFF) // MapNotify
                assertEquals(12, ev3[0].toInt() and 0xFF) // Expose
            }
        } finally {
            engine.stop()
        }

        // 7. Immediate rebind on same port must succeed (setReuseAddress before bind)
        val restarted = X11ServerEngine(displayNum, 800, 600)
        try {
            assertTrue("Rebinding same X11 port immediately after stop must succeed", restarted.start())
        } finally {
            restarted.stop()
        }
    }

    @Test
    fun displaySnapshotPrefersUnixSocketDisplayWhenAvailable() {
        val withUnix = X11ProtocolTypes.DisplaySnapshot(
            0, 6000, 1280, 720, true, 1, 1, "Tk", true, true
        )
        assertEquals(":0", withUnix.envValue)
        assertTrue(withUnix.transportSummary.contains("Unix :0"))

        val tcpOnly = X11ProtocolTypes.DisplaySnapshot(
            2, 6002, 1280, 720, true, 0, 0, "", false, true
        )
        assertEquals("127.0.0.1:2", tcpOnly.envValue)
        assertTrue(tcpOnly.transportSummary.contains("127.0.0.1:6002"))
    }

    @Test
    fun coordinatorBuildsDedicatedDisplayActivityIntentAndMultiLangCommands() {
        val ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val intent = com.example.data.terminal.RonX11DisplayCoordinator.createDisplayActivityIntent(ctx, 3)
        assertEquals(
            com.example.ui.TermuxX11DisplayActivity::class.java.name,
            intent.component?.className
        )
        assertEquals(
            3,
            intent.getIntExtra(com.example.ui.TermuxX11DisplayActivity.EXTRA_DISPLAY_NUMBER, -1)
        )

        val cPkg = com.example.data.terminal.TermuxRuntimeRegistry.packageForLanguage(
            com.example.data.model.CodeLanguage.C
        )!!
        val cCmd = com.example.data.terminal.TermuxRuntimeRegistry.buildRunCommand(
            cPkg,
            java.io.File("/tmp/gui_app.c")
        )!!
        assertTrue("C runner should auto-link X11", cCmd.contains("-lX11"))
        assertTrue("C runner should auto-link GTK", cCmd.contains("gtk+-3.0"))
        assertTrue("C runner should auto-link SDL2", cCmd.contains("sdl2"))

        val cppPkg = com.example.data.terminal.TermuxRuntimeRegistry.packageForLanguage(
            com.example.data.model.CodeLanguage.CPP
        )!!
        val cppCmd = com.example.data.terminal.TermuxRuntimeRegistry.buildRunCommand(
            cppPkg,
            java.io.File("/tmp/gui_app.cpp")
        )!!
        assertTrue("C++ runner should auto-link X11", cppCmd.contains("-lX11"))
        assertTrue("C++ runner should auto-link FLTK", cppCmd.contains("fltk"))
    }

    private fun sendQueryExtension(out: OutputStream, name: String) {
        val nb = name.toByteArray(StandardCharsets.US_ASCII)
        val pad = (4 - (nb.size and 3)) and 3
        val total = 8 + nb.size + pad
        val bb = ByteBuffer.allocate(total).order(ByteOrder.LITTLE_ENDIAN)
        bb.put(98.toByte()).put(0).putShort((total / 4).toShort())
        bb.putShort(nb.size.toShort()).putShort(0)
        bb.put(nb)
        bb.put(ByteArray(pad))
        out.write(bb.array())
        out.flush()
    }

    private fun readReply32(input: DataInputStream): ByteArray {
        val buf = ByteArray(32)
        input.readFully(buf)
        return buf
    }
}
