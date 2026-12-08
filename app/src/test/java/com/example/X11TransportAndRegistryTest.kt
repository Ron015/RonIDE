package com.example

import com.example.data.model.CodeLanguage
import com.example.data.terminal.TermuxRuntimeRegistry
import com.termux.x11.TermuxX11Manager
import com.termux.x11.X11ProtocolTypes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class X11TransportAndRegistryTest {

    @Test
    fun displaySnapshotPrefersUnixDisplayEnvOverTcp() {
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
    fun parseDisplayNumHandlesAllFormats() {
        assertEquals(0, TermuxX11Manager.parseDisplayNum(":0"))
        assertEquals(0, TermuxX11Manager.parseDisplayNum("127.0.0.1:0"))
        assertEquals(2, TermuxX11Manager.parseDisplayNum(":2.0"))
        assertEquals(5, TermuxX11Manager.parseDisplayNum("127.0.0.1:5.1"))
    }

    @Test
    fun multiLanguageGuiRunnersProduceValidCommands() {
        val pyPkg = TermuxRuntimeRegistry.packageForLanguage(CodeLanguage.PYTHON)!!
        val pyCmd = TermuxRuntimeRegistry.buildRunCommand(pyPkg, File("/tmp/tk_app.py"))!!
        assertTrue(pyCmd.contains("python3"))
        assertTrue(pyCmd.contains("/tmp/tk_app.py"))

        val cPkg = TermuxRuntimeRegistry.packageForLanguage(CodeLanguage.C)!!
        val cCmd = TermuxRuntimeRegistry.buildRunCommand(cPkg, File("/tmp/gui.c"))!!
        assertTrue(cCmd.contains("-lX11"))
        assertTrue(cCmd.contains("gtk+-3.0"))
        assertTrue(cCmd.contains("sdl2"))

        val cppPkg = TermuxRuntimeRegistry.packageForLanguage(CodeLanguage.CPP)!!
        val cppCmd = TermuxRuntimeRegistry.buildRunCommand(cppPkg, File("/tmp/gui.cpp"))!!
        assertTrue(cppCmd.contains("-lX11"))
        assertTrue(cppCmd.contains("fltk"))

        val javaPkg = TermuxRuntimeRegistry.packageForLanguage(CodeLanguage.JAVA)!!
        val javaCmd = TermuxRuntimeRegistry.buildRunCommand(javaPkg, File("/tmp/SwingApp.java"))!!
        assertTrue(javaCmd.contains("javac"))
        assertTrue(javaCmd.contains("SwingApp"))

        val goPkg = TermuxRuntimeRegistry.packageForLanguage(CodeLanguage.GO)!!
        val goCmd = TermuxRuntimeRegistry.buildRunCommand(goPkg, File("/tmp/main.go"))!!
        assertTrue(goCmd.contains("go run"))

        val rustPkg = TermuxRuntimeRegistry.packageForLanguage(CodeLanguage.RUST)!!
        val rustCmd = TermuxRuntimeRegistry.buildRunCommand(rustPkg, File("/tmp/main.rs"))!!
        assertTrue(rustCmd.contains("rustc"))
    }
}
