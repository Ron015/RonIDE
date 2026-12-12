package com.ronide

import com.ronide.data.model.CodeLanguage
import com.ronide.data.terminal.TermuxRuntimeRegistry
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
        assertEquals(
            "if command -v python3 >/dev/null 2>&1; then python3 '/tmp/tk_app.py'; else python '/tmp/tk_app.py'; fi",
            pyCmd
        )
        assertTrue(!pyCmd.contains("DISPLAY"))

        val shPkg = TermuxRuntimeRegistry.packageForLanguage(CodeLanguage.SHELL)!!
        val shCmd = TermuxRuntimeRegistry.buildRunCommand(shPkg, File("/tmp/m.sh"))!!
        assertEquals(
            "if command -v bash >/dev/null 2>&1; then bash '/tmp/m.sh'; else sh '/tmp/m.sh'; fi",
            shCmd
        )
        assertTrue(!shCmd.contains("DISPLAY"))

        val luaPkg = TermuxRuntimeRegistry.packageForLanguage(CodeLanguage.LUA)!!
        val luaCmd = TermuxRuntimeRegistry.buildRunCommand(luaPkg, File("/tmp/app.lua"))!!
        assertEquals(
            "if command -v lua54 >/dev/null 2>&1; then lua54 '/tmp/app.lua'; else lua '/tmp/app.lua'; fi",
            luaCmd
        )

        val tsPkg = TermuxRuntimeRegistry.packageForLanguage(CodeLanguage.TYPESCRIPT)!!
        val tsCmd = TermuxRuntimeRegistry.buildRunCommand(tsPkg, File("/tmp/app.ts"))!!
        assertTrue(tsCmd.startsWith("if command -v ts-node >/dev/null 2>&1; then ts-node '/tmp/app.ts'; else "))

        val tmpGuiC = File.createTempFile("gui_test_", ".c").apply {
            writeText("#include <X11/Xlib.h>\n#include <gtk/gtk.h>\n#include <SDL2/SDL.h>\nint main(){return 0;}")
            deleteOnExit()
        }
        val cPkg = TermuxRuntimeRegistry.packageForLanguage(CodeLanguage.C)!!
        val cCmd = TermuxRuntimeRegistry.buildRunCommand(cPkg, tmpGuiC)!!
        assertTrue(cCmd.startsWith("if command -v clang >/dev/null 2>&1; then clang "))
        assertTrue(cCmd.contains("; else gcc "))
        assertTrue(cCmd.contains("-lX11"))
        assertTrue(cCmd.contains("gtk+-3.0"))
        assertTrue(cCmd.contains("sdl2"))

        val tmpPlainC = File.createTempFile("plain_test_", ".c").apply {
            writeText("#include <stdio.h>\nint main(){puts(\"hi\");return 0;}")
            deleteOnExit()
        }
        val plainCCmd = TermuxRuntimeRegistry.buildRunCommand(cPkg, tmpPlainC)!!
        assertTrue(plainCCmd.startsWith("if command -v clang >/dev/null 2>&1; then clang "))
        assertTrue(!plainCCmd.contains("-lX11"))
        assertTrue(!plainCCmd.contains("grep"))
        assertTrue(!plainCCmd.contains("DISPLAY"))

        val tmpGuiCpp = File.createTempFile("gui_test_", ".cpp").apply {
            writeText("#include <X11/Xlib.h>\n#include <FL/Fl.H>\nint main(){return 0;}")
            deleteOnExit()
        }
        val cppPkg = TermuxRuntimeRegistry.packageForLanguage(CodeLanguage.CPP)!!
        val cppCmd = TermuxRuntimeRegistry.buildRunCommand(cppPkg, tmpGuiCpp)!!
        assertTrue(cppCmd.startsWith("if command -v clang++ >/dev/null 2>&1; then clang++ "))
        assertTrue(cppCmd.contains("; else g++ "))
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

    @Test
    fun dpkgInstalledDetectionAndMergeAreAccurate() {
        val statusFile = File.createTempFile("dpkg_status_", ".txt").apply {
            writeText(
                """
                Package: python
                Status: install ok installed
                Installed-Size: 42000
                Version: 3.12.7
                Section: interpreters
                Description: Python 3 programming language

                Package: nodejs
                Status: install ok installed
                Installed-Size: 31000
                Version: 22.9.0
                Description: JavaScript runtime

                Package: custom-local-tool
                Status: install ok installed
                Installed-Size: 512
                Version: 1.4.2
                Description: Custom user installed CLI tool

                Package: removed-pkg
                Status: deinstall ok config-files
                Version: 0.9.0
                Description: Should not be counted
                """.trimIndent()
            )
            deleteOnExit()
        }

        val entries = com.ronide.data.terminal.TermuxRepoCatalogService.readInstalledDpkgEntries(statusFile)
        assertEquals(3, entries.size)
        assertTrue(entries.any { it.name == "custom-local-tool" && it.version == "1.4.2" && it.installedSizeKb == 512L })
        assertTrue(entries.none { it.name == "removed-pkg" })

        val merged = com.ronide.data.terminal.TermuxRepoCatalogService.mergeInstalledDpkgEntries(
            TermuxRuntimeRegistry.catalog,
            entries
        )
        assertTrue(merged.any { it.id == "dpkg_custom-local-tool" && it.pkgName == "custom-local-tool" })

        val fakeAppFiles = File.createTempFile("app_files_", "_dir").apply {
            delete()
            mkdirs()
            deleteOnExit()
        }
        val installedNames = entries.mapTo(HashSet()) { it.name }
        val detected = TermuxRuntimeRegistry.detectInstalledIds(
            appFilesDir = fakeAppFiles,
            packages = merged,
            installedDpkgNames = installedNames
        )
        assertTrue("python" in detected)
        assertTrue("nodejs" in detected)
        assertTrue("dpkg_custom-local-tool" in detected)
        // Installing nodejs must not falsely mark TypeScript as installed
        assertTrue("typescript" !in detected)
    }

    @Test
    fun appUpdateCheckerVersionComparisonAndUrlSafety() {
        val checker = com.ronide.data.update.AppUpdateChecker
        assertTrue(checker.compareVersions("v1.0.20", "1.0.19") > 0)
        assertTrue(checker.compareVersions("1.1.0", "1.0.99") > 0)
        assertTrue(checker.compareVersions("v2.0", "1.9.9") > 0)
        assertEquals(0, checker.compareVersions("v1.0.19", "1.0.19"))
        assertTrue(checker.compareVersions("1.0.18", "1.0.19") < 0)

        assertTrue(checker.isSafeGitHubUrl("https://github.com/Ron015/RonIDE/releases/download/v1.0.20/app-arm64-v8a.apk"))
        assertTrue(!checker.isSafeGitHubUrl("http://evil.example.org/malware.apk"))
        assertTrue(!checker.isSafeGitHubUrl("javascript:alert(1)"))

        assertEquals("https://github.com/Ron015/RonIDE", checker.REPO_URL)
        assertEquals("https://github.com/Ron015", checker.GITHUB_PROFILE_URL)
        assertEquals("https://instagram.com/Ron015_", checker.INSTAGRAM_URL)
    }

    @Test
    fun gitArchiveExtractionClonesMoreThan65FilesAndBlocksZipSlip() {
        val tempZip = File.createTempFile("gh_clone_test_", ".zip")
        val targetDir = File.createTempFile("gh_clone_out_", "_dir").apply {
            delete()
            mkdirs()
        }
        val escapedFile = File(targetDir.parentFile, "zip_slip_evil.txt")
        try {
            val binaryBytes = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00, 0x7F)
            java.util.zip.ZipOutputStream(tempZip.outputStream().buffered()).use { zos ->
                // 125 source files (> 65 old cap) inside standard GitHub zipball root folder
                for (i in 1..125) {
                    val entry = java.util.zip.ZipEntry("Ron015-RonIDE-a1b2c3d/src/module_${i / 25}/file_$i.kt")
                    zos.putNextEntry(entry)
                    zos.write("package demo\nval id = $i\n".toByteArray())
                    zos.closeEntry()
                }
                // Binary asset file (must be preserved completely)
                zos.putNextEntry(java.util.zip.ZipEntry("Ron015-RonIDE-a1b2c3d/assets/logo.png"))
                zos.write(binaryBytes)
                zos.closeEntry()

                // Malicious Zip Slip traversal entry (must be rejected)
                zos.putNextEntry(java.util.zip.ZipEntry("Ron015-RonIDE-a1b2c3d/../../zip_slip_evil.txt"))
                zos.write("evil".toByteArray())
                zos.closeEntry()
            }

            var lastExtracted = 0
            var reportedTotal = 0
            val count = com.ronide.data.git.GitEngine.extractGitHubZipArchive(
                zipFile = tempZip,
                targetDir = targetDir,
                onFileProgress = { extracted, total, _ ->
                    lastExtracted = extracted
                    reportedTotal = total
                }
            )

            assertEquals(126, count)
            assertEquals(126, lastExtracted)
            assertEquals(126, reportedTotal)
            assertTrue(File(targetDir, "src/module_0/file_1.kt").isFile)
            assertTrue(File(targetDir, "src/module_5/file_125.kt").isFile)
            val extractedBin = File(targetDir, "assets/logo.png")
            assertTrue(extractedBin.isFile)
            assertTrue(binaryBytes.contentEquals(extractedBin.readBytes()))
            assertTrue(!escapedFile.exists())
        } finally {
            tempZip.delete()
            targetDir.deleteRecursively()
            escapedFile.delete()
        }
    }
}
