package com.example.data.terminal

import com.example.data.model.CodeLanguage
import java.io.File

/**
 * Lightweight, language-aware static detector that identifies whether a source file
 * imports or invokes a desktop/X11 GUI toolkit (Tkinter, Pygame, PyQt/PySide, GTK, SDL2,
 * Xlib/XCB, FLTK, Java Swing/AWT/JavaFX, Go Fyne/Ebiten, Rust winit/egui/iced, Ruby Tk/GTK,
 * Lua LGI, C# WinForms/GTK, R plots, or Linux GUI shell apps).
 */
object GuiCodeDetector {

    private val pythonGuiRegex = Regex(
        """(?m)(^\s*(import|from)\s+(tkinter|Tkinter|customtkinter|pygame|PyQt[456]|PySide[26]|wx|kivy|pyglet|dearpygui|turtle|gi\.repository|fltk|pysimplegui|FreeSimpleGUI|flet|toga)\b|matplotlib\.pyplot|plt\.show\s*\(|tk\.Tk\s*\(|Tk\s*\(\s*\))"""
    )

    private val cCppGuiRegex = Regex(
        """(?m)(#\s*include\s*[<"](X11/|xcb/|gtk/|gdk/|SDL2?/|FL/|Qt[A-Z]|QApplication|QWidget|SFML/|raylib\.h|cairo|GLFW/|wx/|allegro|imgui))"""
    )

    private val javaKotlinGuiRegex = Regex(
        """(?m)(\bimport\s+(javax\.swing|java\.awt|javafx\.|org\.eclipse\.swt)\b|\b(JFrame|JDialog|JPanel|JOptionPane|SwingUtilities)\b)"""
    )

    private val goGuiRegex = Regex(
        """(?m)(fyne\.io/fyne|ebiten|gioui\.org|gotk3|go-gl/glfw|veandco/go-sdl2|gen2brain/raylib-go|wails)"""
    )

    private val rustGuiRegex = Regex(
        """(?m)(\b(winit|egui|eframe|iced|minifb|fltk|sdl2|gtk4?|macroquad|bevy|druid|slint|pixels)\b)"""
    )

    private val rubyGuiRegex = Regex(
        """(?m)(require\s+['"](tk|gtk[234]|gosu|fox16|qt|libui|glimmer)['"])"""
    )

    private val jsTsGuiRegex = Regex(
        """(?m)(require\s*\(\s*['"](electron|node-gtk|@nodegui|sdl)['"]|from\s+['"](electron|node-gtk|@nodegui)['"])"""
    )

    private val luaGuiRegex = Regex(
        """(?m)(require\s*[\(\s]['"](lgi|iuplua|tekui|love)['"])"""
    )

    private val csharpGuiRegex = Regex(
        """(?m)(\busing\s+(System\.Windows\.Forms|Gtk|Avalonia|Eto\.Forms)\b)"""
    )

    private val rGuiRegex = Regex(
        """(?m)(\b(x11|X11|tcltk|tkplot|plot)\s*\()"""
    )

    private val shellGuiRegex = Regex(
        """(?m)(\b(zenity|yad|xclock|xterm|xeyes|wish|startxfce4|xfce4-session|openbox|openbox-session|fluxbox|firefox|chromium|code-server)\b)"""
    )

    fun usesGuiToolkit(file: File, language: CodeLanguage?): Boolean {
        if (!file.exists() || !file.isFile) return false
        val snippet = runCatching {
            val maxBytes = 64 * 1024
            file.inputStream().use { input ->
                val buf = ByteArray(maxBytes)
                val read = input.read(buf)
                if (read <= 0) "" else String(buf, 0, read, Charsets.UTF_8)
            }
        }.getOrDefault("")
        return usesGuiToolkit(snippet, language)
    }

    fun usesGuiToolkit(sourceCode: String, language: CodeLanguage?): Boolean {
        if (sourceCode.isBlank()) return false
        return when (language) {
            CodeLanguage.PYTHON -> pythonGuiRegex.containsMatchIn(sourceCode)
            CodeLanguage.C, CodeLanguage.CPP -> cCppGuiRegex.containsMatchIn(sourceCode)
            CodeLanguage.JAVA, CodeLanguage.KOTLIN, CodeLanguage.SCALA -> javaKotlinGuiRegex.containsMatchIn(sourceCode)
            CodeLanguage.GO -> goGuiRegex.containsMatchIn(sourceCode)
            CodeLanguage.RUST -> rustGuiRegex.containsMatchIn(sourceCode)
            CodeLanguage.RUBY -> rubyGuiRegex.containsMatchIn(sourceCode)
            CodeLanguage.JAVASCRIPT, CodeLanguage.TYPESCRIPT -> jsTsGuiRegex.containsMatchIn(sourceCode)
            CodeLanguage.LUA -> luaGuiRegex.containsMatchIn(sourceCode)
            CodeLanguage.CSHARP -> csharpGuiRegex.containsMatchIn(sourceCode)
            CodeLanguage.R -> rGuiRegex.containsMatchIn(sourceCode)
            CodeLanguage.SHELL -> shellGuiRegex.containsMatchIn(sourceCode)
            else -> pythonGuiRegex.containsMatchIn(sourceCode) ||
                cCppGuiRegex.containsMatchIn(sourceCode) ||
                javaKotlinGuiRegex.containsMatchIn(sourceCode) ||
                shellGuiRegex.containsMatchIn(sourceCode)
        }
    }
}
