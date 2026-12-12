<div align="center">

<img src="docs/images/banner.jpg" alt="RonIDE — Android Code Editor, Embedded Linux Terminal & GUI Workspace" width="100%" />

<br />

# RonIDE

**A complete Android Code Editor, Embedded Linux Terminal, APT Package Manager, Live Web Previewer, GitHub Client, and Linux GUI Display — all in one native app.**

<p>
  <a href="https://github.com/Ron015/RonIDE/releases/latest">
    <img src="https://img.shields.io/github/v/release/Ron015/RonIDE?style=for-the-badge&color=38BDF8&labelColor=0E121B" alt="Latest Release" />
  </a>
  <a href="https://github.com/Ron015/RonIDE/actions/workflows/build-and-release.yml">
    <img src="https://img.shields.io/github/actions/workflow/status/Ron015/RonIDE/build-and-release.yml?style=for-the-badge&label=Build&color=10B981&labelColor=0E121B" alt="Build Status" />
  </a>
  <img src="https://img.shields.io/badge/Android-7.0%2B%20(API%2024)-10B981?style=for-the-badge&logo=android&logoColor=white&labelColor=0E121B" alt="Android API 24+" />
  <img src="https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white&labelColor=0E121B" alt="Kotlin & Jetpack Compose" />
  <a href="https://github.com/Ron015/RonIDE/stargazers">
    <img src="https://img.shields.io/github/stars/Ron015/RonIDE?style=for-the-badge&color=FBBF24&labelColor=0E121B" alt="GitHub Stars" />
  </a>
</p>

<p>
  <a href="#-visual-showcase">Showcase</a> •
  <a href="#-key-features">Features</a> •
  <a href="#-supported-languages--runtimes">Languages</a> •
  <a href="#-architecture">Architecture</a> •
  <a href="#-download--installation">Install</a> •
  <a href="#-building-from-source">Build</a> •
  <a href="#-creator--credits">Credits</a>
</p>

</div>

---

## ✨ Visual Showcase

<table>
  <tr>
    <td align="center" width="50%">
      <img src="docs/images/editor-preview.jpg" alt="RonIDE Code Editor and Live Web Preview with Eruda DevTools" width="100%" />
      <br />
      <strong>Code Editor + Live HTML Preview &amp; Eruda DevTools</strong>
      <br />
      <sub>Syntax highlighting, wavy error underlines, device viewport dropdown &amp; mobile console</sub>
    </td>
    <td align="center" width="50%">
      <img src="docs/images/terminal-gui.jpg" alt="RonIDE Embedded Linux Terminal and X11 VNC GUI Display" width="100%" />
      <br />
      <strong>Embedded Linux Terminal + Native X11/VNC GUI Display</strong>
      <br />
      <sub>Real PTY shell alongside TigerVNC (Xvnc) desktop rendering for Tkinter, GTK, SDL2 &amp; Swing</sub>
    </td>
  </tr>
  <tr>
    <td align="center" colspan="2">
      <img src="docs/images/packages-git.jpg" alt="RonIDE Linux Packages Manager and GitHub Hub" width="82%" />
      <br />
      <strong>Linux APT Package Manager + Git &amp; GitHub Studio</strong>
      <br />
      <sub>Installed / Languages / Extensions / Libs tabs across Main, X11 &amp; TUR repos + Unified Diff &amp; Actions</sub>
    </td>
  </tr>
</table>

---

## 🚀 Key Features

### 📝 Native Code Editor (40+ Languages)
- **Rich Syntax Highlighting**: Fast syntax coloring for HTML, CSS, SCSS, JavaScript, TypeScript, JSX/TSX, Vue, Svelte, Python, C, C++, Java, Kotlin, Go, Rust, PHP, Ruby, Lua, Swift, Dart, C#, Scala, Elixir, R, SQL, GraphQL, Shell, YAML, TOML, JSON, XML, Markdown, Dockerfile, Makefile, and more.
- **Code Error Highlight Underlines**: Real-time wavy red/amber squiggle underlines for syntax issues paired with line-gutter diagnostic markers.
- **Pinch-to-Zoom & Typography**: Smooth two-finger pinch-to-zoom (`8–36 sp`), configurable line-height spacing, indent guides, active-line highlighting, word wrap, and bundled monospace fonts (**JetBrains Mono**, **Roboto Mono**, System Mono).
- **Single-File & Global Search/Replace**: Instant in-editor search and replace with case-sensitive & regex toggles, plus full-project global search.
- **Smart Productivity Tools**: Multi-tab bar, Emmet abbreviation expansion, live autocomplete chips, auto-indent, auto-close brackets/quotes, touch coding-symbols extra row, undo/redo stacks, and a quick **Command Palette**.
- **8 Built-in IDE Themes**: `RonIDE Dark`, `Dracula`, `Monokai`, `One Dark`, `Ayu Dark`, `OLED Black`, `GitHub Light`, and `Xcode Light`.

### 🐧 Embedded Linux Terminal (Termux Core)
- **Full Native PTY Engine**: Powered by upstream Termux modules (`:terminal-emulator`, `:terminal-view`, `:termux-shared`, `:termux-app`) with native `libtermux.so` and bundled multi-ABI Linux bootstrap.
- **Split & Full-Screen Modes**: Toggle a resizable bottom terminal drawer while coding or switch to a full-screen multi-session terminal with extra keys (`CTRL`, `ALT`, `TAB`, `ESC`, arrows).
- **Foreground Session Service**: Persistent Termux-style Android notification showing active session count with quick **Exit**, **Acquire/Release WakeLock**, and **Open GUI Display** actions so background builds keep running.
- **Fixed Clipboard & Long-Press Menu**: One-tap Paste button, `Ctrl+Shift+V` / keyboard paste support, and a full long-press **More...** menu (Paste, Copy/Share selection, Select URL, Copy transcript, Clear/Reset terminal, Font size, Kill process).
- **Smart Language Runner**: Clean shell execution commands with automatic `if command -v` fallback detection (`python3`/`python`, `clang`/`gcc`, `clang++`/`g++`, `bash`/`sh`, `lua54`/`lua`, `ts-node`/`tsc`, `Rscript`/`R`) and automatic C/C++ linker flags (`-lX11`, `gtk`, `sdl2`, `fltk`, `-lm`).

### 🖥️ Built-in Linux GUI Display (`Xvnc` + RFB 3.8)
- **Zero External Viewer Needed**: Run graphical Linux programs (Python **Tkinter / PyQt / PySide / Pygame / Kivy**, C/C++ **GTK / SDL2 / X11 / FLTK**, Java **Swing / AWT**, Ruby, Go, Rust, Lua, Shell X11 apps) and render them directly inside RonIDE.
- **Automatic Setup & Detection**: Automatically detects GUI imports in your code, installs `x11-repo` and `tigervnc` once if needed, launches `Xvnc` on `DISPLAY=:1` (with multi-display support `:1`–`:9`), and opens the embedded pure-Kotlin RFB 3.8 VNC display viewer with touch mouse pointer and keyboard input.

### 📦 Linux APT Package Manager & Mirror Speed Optimizer
- **4-Section Catalog**: Browse packages cleanly across **Installed**, **Languages**, **Extensions**, and **Libs**, with live counts and repo filters for **Main**, **X11**, and **TUR** (`tur-repo`).
- **Accurate Installed Tracking**: Reads `$PREFIX/var/lib/dpkg/status` directly to show your real installed package count on the sidebar badge and lists every installed package (including custom or offline `.deb` packages) with version, disk size, and 1-tap **Remove**.
- **Built-in APT Speed Optimizer**: Benchmarks Termux mirrors in parallel, automatically selects the lowest-latency mirror, and enables IPv4 + HTTP pipelining in Settings to eliminate slow `pkg`/`apt` downloads.
- **Missing Runtime Prompt**: Running a file whose compiler/interpreter isn't installed yet offers a 1-tap **Install & Run** dialog.

### 🌐 Live HTML Web Preview & Eruda DevTools
- **Instant Local Preview**: Run HTML, CSS, JavaScript, and Markdown projects directly inside RonIDE.
- **Forced Device Viewport Dropdown**: Switch between Mobile, Tablet, Laptop, Desktop, and Responsive presets via a clean dropdown that enforces real viewport dimensions, with smooth pinch zoom-in / zoom-out.
- **Integrated Eruda DevTools**: Inspect DOM elements, live Console logs, Network requests, LocalStorage, and Sources right on your phone.

### 🔀 Git, GitHub Hub & Local History
- **Complete Local Git Workflow**: `git init`, stage/unstage, commit, create/switch/merge/delete branches, stash save/pop/drop, pull/push, and a color-coded unified **Diff Viewer**.
- **Multi-Account GitHub Studio**: Sign in with multiple GitHub accounts, browse & clone repos, inspect remote commits & patches, manage Issues & Releases, publish Gists, and monitor/dispatch **GitHub Actions** workflows with live logs.
- **Local File History**: Automatic local snapshots so you can diff and restore earlier file versions anytime.

### 📁 Flexible Storage, Credits & Live Update Checker
- **Open Any Folder on Device**: Select project folders from internal storage or SD card (defaults to `/storage/BA73-022B/` when available, or RonIDE Home), plus ZIP import/export and built-in starter project templates.
- **Automatic GitHub Update Checker**: Built-in **About & Credits** screen checks `Ron015/RonIDE` releases on GitHub, compares semantic versions, and matches the right ABI APK (`arm64-v8a`, `armeabi-v7a`, `x86_64`, `x86`, or `universal`) for 1-tap download.

---

## 💻 Supported Languages & Runtimes

| Category | Languages / Toolchains | Execution Mode |
| :--- | :--- | :--- |
| **Web & Markup** | HTML5, CSS3, SCSS, JavaScript, TypeScript, JSX/TSX, Vue, Svelte, Markdown, SVG | Live WebView Preview + Eruda DevTools / Node.js |
| **Scripting** | Python 3, Node.js, TypeScript (`ts-node`/`tsc`), PHP 8, Ruby, Lua 5.4, R, Elixir, Bash / Shell | Native Termux PTY + Auto `if command -v` checks |
| **Compiled** | C (`clang`/`gcc`), C++17 (`clang++`/`g++`), Java (OpenJDK 21), Kotlin, Go, Rust, Swift, Dart, C# (Mono), Scala | Native Termux Compile & Run + Auto GUI Linker Flags |
| **GUI Toolkits** | Tkinter, PyQt/PySide, Pygame, GTK3/GTK4, SDL2, Xlib/XCB, FLTK, Java Swing/AWT, XFCE4, Openbox | Embedded `Xvnc` + Pure-Kotlin RFB 3.8 Viewer |
| **Data & Config** | SQL (SQLite 3), JSON, YAML, TOML, XML, INI, GraphQL, Dockerfile, Makefile | Syntax Highlighting + SQLite CLI Runner |

---

## 🏗️ Architecture

```mermaid
flowchart LR
    UI["Jetpack Compose UI\n(com.ronide.ui)"] --> VM["IdeViewModel &\nTerminalController"]
    VM --> ED["Code Editor & Diagnostics\n(com.ronide.editor)"]
    VM --> PREV["Live Web Preview +\nEruda DevTools"]
    VM --> GIT["GitEngine, GitHub API &\nLocalHistoryStore"]
    VM --> UPD["GitHub Release\nUpdate Checker"]
    VM --> TERM["TermuxSessionManager &\nForeground Service"]
    TERM --> CORE[":terminal-emulator\n:terminal-view\n:termux-shared / :termux-app"]
    TERM --> PKG["APT Repo Catalog &\nMirror Speed Optimizer"]
    TERM --> VNC["RonVncServerController\n(Xvnc + Pure-Kotlin RFB 3.8)"]
```

### Multi-Module Project Structure

```text
RonIDE/
├── app/                         # Main Jetpack Compose IDE app (namespace: com.ronide)
│   └── src/main/java/com/ronide/
│       ├── data/
│       │   ├── git/             # GitEngine, GitHubApiClient, LocalHistoryStore
│       │   ├── model/           # Workspace state, editor settings & overlay models
│       │   ├── repository/      # ProjectFileRepository, SettingsRepository
│       │   ├── templates/       # Project & GitHub Actions workflow templates
│       │   ├── terminal/        # TermuxSessionManager, APT catalog, Mirror optimizer, Xvnc/RFB client
│       │   └── update/          # AppUpdateChecker (GitHub Releases API)
│       ├── editor/              # SyntaxHighlighter, Emmet, AutoBlockCompleter, LanguageCatalog
│       └── ui/                  # RonIDE App, Editor, Drawer, Packages, Terminal, Preview, Git, Credits
├── terminal-emulator/           # Upstream Termux terminal emulator & native libtermux.so PTY
├── terminal-view/               # Upstream Termux TerminalView Android UI widget
├── termux-shared/               # Termux shared shell utilities & environment definitions
├── termux-app/                  # Termux bootstrap installer & multi-ABI libtermux-bootstrap.so
├── termux-x11/                  # X11 protocol helper module
├── docs/images/                 # README visual showcase banners & graphics
└── .github/workflows/           # Multi-ABI signed APK build & GitHub Release pipeline
```

---

## 📲 Download & Installation

1. Open the [**Latest Release**](https://github.com/Ron015/RonIDE/releases/latest) page on GitHub.
2. Download the APK matching your device architecture (recommended: `arm64-v8a` for modern Android phones, or `universal` if unsure).
3. Tap the downloaded APK to install. If **Google Play Protect** shows *"This app was built for an older version of Android"*, tap **More details → Install anyway**.
4. Launch **RonIDE** — first-time setup automatically unpacks the embedded Linux bootstrap environment.
5. *(Optional)* Open **About & Credits** anytime inside the app to check for future updates automatically.

> [!NOTE]
> **Why does Google Play Protect say "built for an older version of Android"?**
> Just like official [Termux](https://github.com/termux/termux-app) on GitHub and F-Droid, RonIDE intentionally targets **Android 9 (`targetSdk = 28`)** with `applicationId = "com.termux"`. Starting on Android 10 (API 29+), Android enforces a W^X SELinux restriction that blocks apps targeting newer SDK versions from executing native Linux binaries (`bash`, `apt`, `dpkg`, `python3`, `clang`, `Xvnc`, etc.) stored in app data. Keeping `targetSdk = 28` is required for the full embedded Linux environment to work; the Play Protect popup is a standard older-API notice, not a malware detection.

---

## 🛠️ Building From Source

### Requirements
- **Android SDK**: `compileSdk 36.1`, `minSdk 24`, `targetSdk 28`
- **JDK**: Java 17+ (Temurin 17 recommended for CI parity)
- **Gradle**: Included wrapper (`./gradlew`)

### Local Debug Build
```bash
git clone https://github.com/Ron015/RonIDE.git
cd RonIDE

# Decode debug keystore if not already present
base64 --decode debug.keystore.base64 > debug.keystore

# Assemble debug APK
./gradlew :app:assembleDebug
```
Outputs are generated under `app/build/outputs/apk/debug/` (per-ABI + universal APK).

### Local Signed Release Build
```bash
export RELEASE_STORE_FILE=/path/to/release.jks
export RELEASE_STORE_PASSWORD=your_store_password
export RELEASE_KEY_ALIAS=your_key_alias
export RELEASE_KEY_PASSWORD=your_key_password

./gradlew :app:assembleRelease
```
Outputs are generated under `app/build/outputs/apk/release/` for `arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64`, and `universal`.

### Running Unit Tests
```bash
./gradlew :app:testDebugUnitTest --tests com.ronide.RfbVncClientTest --tests com.ronide.X11TransportAndRegistryTest
```

### Automated GitHub Actions Release
The workflow at `.github/workflows/build-and-release.yml` (**Fast Android Multi-Architecture Release**) runs on pushes to `main` and manual `workflow_dispatch`. It reads `versionName` from `app/build.gradle.kts`, compiles all ABI-split + universal signed release APKs, and publishes a GitHub Release tagged `v<versionName>`.

Configure these repository secrets under **Settings → Secrets and variables → Actions**:

| Secret | Description |
| :--- | :--- |
| `RELEASE_KEYSTORE_BASE64` | Base64-encoded release `.jks` keystore (`base64 -w 0 release.jks`) |
| `RELEASE_KEYSTORE_PASSWORD` | Keystore password |
| `RELEASE_KEY_ALIAS` | Signing key alias |
| `RELEASE_KEY_PASSWORD` | Signing key password |

---

## 👨‍💻 Creator & Credits

<div align="center">

**Made with ❤️ by Ron**

<p>
  <a href="https://github.com/Ron015">
    <img src="https://img.shields.io/badge/GitHub-Ron015-181717?style=for-the-badge&logo=github&logoColor=white" alt="GitHub Ron015" />
  </a>
  <a href="https://instagram.com/Ron015_">
    <img src="https://img.shields.io/badge/Instagram-%40Ron015__-E4405F?style=for-the-badge&logo=instagram&logoColor=white" alt="Instagram @Ron015_" />
  </a>
  <a href="https://github.com/Ron015/RonIDE">
    <img src="https://img.shields.io/badge/Repository-Ron015%2FRonIDE-38BDF8?style=for-the-badge&logo=git&logoColor=white" alt="RonIDE Repository" />
  </a>
</p>

</div>

### Open-Source Acknowledgments
- [**Termux (`termux/termux-app`)**](https://github.com/termux/termux-app) — Embedded Linux terminal emulator, PTY engine, and APT bootstrap ecosystem.
- [**TigerVNC**](https://tigervnc.org/) — Native `Xvnc` display server powering Linux GUI rendering inside RonIDE.
- [**Jetpack Compose & Material 3**](https://developer.android.com/jetpack/compose) — Modern declarative Android UI toolkit.
- [**Eruda**](https://github.com/liriliri/eruda) — Mobile browser DevTools integrated into RonIDE's Live Web Preview.
