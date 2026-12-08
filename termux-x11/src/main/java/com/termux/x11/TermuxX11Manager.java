package com.termux.x11;

import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.termux.x11.X11ProtocolTypes.DisplaySnapshot;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Multi-display Termux:X11 server orchestrator.
 * Pre-initializes primary Display `:0` (`127.0.0.1:6000` and abstract `@/tmp/.X11-unix/X0`)
 * silently in the background with zero UI clutter, supports creating/switching/stopping multiple
 * concurrent displays (`:0`, `:1`, `:2`...), listens on localhost control port `6099` for CLI
 * `termux-x11` commands from bash, and notifies the host app to show the GUI display automatically
 * only when a GUI window is mapped or requested.
 */
public final class TermuxX11Manager implements X11ServerEngine.Listener {

    private static final String TAG = "TermuxX11Manager";
    public static final int CONTROL_PORT = 6099;
    private static final int DEFAULT_WIDTH = 1280;
    private static final int DEFAULT_HEIGHT = 720;

    public interface HostListener {
        void onDisplaysUpdated(@NonNull List<DisplaySnapshot> displays, int activeDisplayNumber);
        void onGuiDisplayNeeded(int displayNumber);
    }

    private static final TermuxX11Manager INSTANCE = new TermuxX11Manager();

    public static TermuxX11Manager getInstance() {
        return INSTANCE;
    }

    private final Map<Integer, X11ServerEngine> displays = new TreeMap<>();
    private final CopyOnWriteArrayList<HostListener> hostListeners = new CopyOnWriteArrayList<>();
    private final AtomicBoolean controlRunning = new AtomicBoolean(false);
    private final AtomicBoolean asyncBootInFlight = new AtomicBoolean(false);
    private ServerSocket controlSocket;
    private volatile int activeDisplayNumber = 0;
    private volatile String termuxTmpDirPath = X11ServerEngine.DEFAULT_TERMUX_TMP_DIR;

    private TermuxX11Manager() {}

    public void configureTmpDir(@Nullable String tmpDirPath) {
        if (tmpDirPath != null && !tmpDirPath.trim().isEmpty()) {
            this.termuxTmpDirPath = tmpDirPath.trim();
        }
    }

    @NonNull
    public synchronized String getPreferredDisplayEnv() {
        return getPreferredDisplayEnv(activeDisplayNumber);
    }

    @NonNull
    public synchronized String getPreferredDisplayEnv(int displayNumber) {
        X11ServerEngine eng = displays.get(displayNumber);
        if (eng != null && eng.isRunning()) {
            return eng.getPreferredDisplayEnv();
        }
        return ":" + displayNumber;
    }

    /**
     * Non-blocking starter safe to call from the Android main thread (e.g. Activity.onCreate).
     */
    public void ensurePreSetupReadyAsync() {
        X11ServerEngine current = getDisplay(activeDisplayNumber);
        if (current != null && current.isRunning() && controlRunning.get()) {
            return;
        }
        if (!asyncBootInFlight.compareAndSet(false, true)) return;
        Thread t = new Thread(() -> {
            try {
                ensurePreSetupReady();
            } finally {
                asyncBootInFlight.set(false);
            }
        }, "TermuxX11-Bootstrap");
        t.setDaemon(true);
        t.start();
    }

    /**
     * Pre-sets up Display `:0` and the `termux-x11` local control bridge silently in the background.
     * Automatically recovers stopped displays and falls back to `:1`..`:15` if port 6000 is occupied
     * by another process on the device. Must be called off the Android main thread.
     *
     * @return the display number that is actively bound and listening.
     */
    public synchronized int ensurePreSetupReady() {
        startControlBridge();
        X11ServerEngine current = displays.get(activeDisplayNumber);
        if (current != null && current.isRunning()) {
            return current.displayNumber;
        }
        // Always prefer Display :0 (standard port 6000)
        X11ServerEngine d0 = createOrGetDisplay(0, DEFAULT_WIDTH, DEFAULT_HEIGHT);
        if (d0 != null && d0.isRunning()) {
            activeDisplayNumber = 0;
            return 0;
        }
        // Fallback to first free display :1..:15 if port 6000 is held by another app
        for (int cand = 1; cand <= 15; cand++) {
            X11ServerEngine alt = createOrGetDisplay(cand, DEFAULT_WIDTH, DEFAULT_HEIGHT);
            if (alt != null && alt.isRunning()) {
                activeDisplayNumber = cand;
                emitUpdated();
                Log.w(TAG, "Port 6000 unavailable; bound fallback X11 display :" + cand + " on 127.0.0.1:" + alt.port);
                return cand;
            }
        }
        return activeDisplayNumber;
    }

    public synchronized boolean isActiveDisplayRunning() {
        X11ServerEngine eng = displays.get(activeDisplayNumber);
        return eng != null && eng.isRunning();
    }

    public void addHostListener(@NonNull HostListener listener) {
        if (!hostListeners.contains(listener)) {
            hostListeners.add(listener);
            listener.onDisplaysUpdated(getDisplaySnapshots(), activeDisplayNumber);
        }
    }

    public void removeHostListener(@NonNull HostListener listener) {
        hostListeners.remove(listener);
    }

    public synchronized X11ServerEngine createOrGetDisplay(int displayNumber, int width, int height) {
        int safeNum = Math.max(0, Math.min(displayNumber, 15));
        X11ServerEngine existing = displays.get(safeNum);
        if (existing != null) {
            if (existing.isRunning()) {
                return existing;
            }
            if (existing.start()) {
                emitUpdated();
                return existing;
            }
            // Existing entry failed to restart; dispose stale entry so callers don't think it's alive
            existing.removeListener(this);
            displays.remove(safeNum);
        }
        X11ServerEngine engine = new X11ServerEngine(safeNum, width, height);
        engine.setTermuxTmpDirPath(termuxTmpDirPath);
        engine.addListener(this);
        if (!engine.start()) {
            engine.removeListener(this);
            return null;
        }
        displays.put(safeNum, engine);
        emitUpdated();
        return engine;
    }

    public synchronized X11ServerEngine createNextDisplay() {
        for (int cand = 0; cand <= 15; cand++) {
            if (!displays.containsKey(cand)) {
                X11ServerEngine created = createOrGetDisplay(cand, DEFAULT_WIDTH, DEFAULT_HEIGHT);
                if (created != null && created.isRunning()) {
                    activeDisplayNumber = created.displayNumber;
                    emitUpdated();
                    return created;
                }
            }
        }
        int active = ensurePreSetupReady();
        return displays.get(active);
    }

    @Nullable
    public synchronized X11ServerEngine getDisplay(int displayNumber) {
        return displays.get(displayNumber);
    }

    public int getActiveDisplayNumber() {
        return activeDisplayNumber;
    }

    public synchronized void selectDisplay(int displayNumber) {
        if (displays.containsKey(displayNumber)) {
            activeDisplayNumber = displayNumber;
            emitUpdated();
        }
    }

    public synchronized void resizeDisplay(int displayNumber, int width, int height) {
        X11ServerEngine eng = displays.get(displayNumber);
        if (eng != null) {
            eng.setScreenSize(width, height);
        }
    }

    public synchronized void stopDisplay(int displayNumber) {
        X11ServerEngine eng = displays.remove(displayNumber);
        if (eng != null) {
            eng.removeListener(this);
            eng.stop();
        }
        if (displays.isEmpty()) {
            // Keep :0 pre-setup alive when all extra displays are closed
            int bound = ensurePreSetupReady();
            activeDisplayNumber = bound;
        } else if (activeDisplayNumber == displayNumber) {
            activeDisplayNumber = displays.keySet().iterator().next();
        }
        emitUpdated();
    }

    public synchronized List<DisplaySnapshot> getDisplaySnapshots() {
        List<DisplaySnapshot> list = new ArrayList<>(displays.size());
        for (X11ServerEngine eng : displays.values()) {
            list.add(eng.snapshot());
        }
        return Collections.unmodifiableList(list);
    }

    public synchronized boolean hasAnyActiveGuiWindows() {
        for (X11ServerEngine eng : displays.values()) {
            if (eng.snapshot().hasGuiContent()) return true;
        }
        return false;
    }

    public void requestShowDisplay(int displayNumber) {
        int resolved;
        synchronized (this) {
            X11ServerEngine eng = createOrGetDisplay(displayNumber, DEFAULT_WIDTH, DEFAULT_HEIGHT);
            resolved = (eng != null && eng.isRunning()) ? eng.displayNumber : ensurePreSetupReady();
            activeDisplayNumber = resolved;
        }
        emitUpdated();
        for (HostListener l : hostListeners) {
            l.onGuiDisplayNeeded(resolved);
        }
    }

    private void emitUpdated() {
        List<DisplaySnapshot> snaps = getDisplaySnapshots();
        int active = activeDisplayNumber;
        for (HostListener l : hostListeners) {
            l.onDisplaysUpdated(snaps, active);
        }
    }

    @Override
    public void onFrameDirty(int displayNumber) {
        // Handled directly by attached LorieView instances
    }

    @Override
    public void onDisplayStateChanged(DisplaySnapshot snapshot, boolean newlyMappedWindow) {
        if (newlyMappedWindow) {
            activeDisplayNumber = snapshot.displayNumber;
        }
        emitUpdated();
        if (newlyMappedWindow) {
            for (HostListener l : hostListeners) {
                l.onGuiDisplayNeeded(snapshot.displayNumber);
            }
        }
    }

    private void startControlBridge() {
        if (!controlRunning.compareAndSet(false, true)) return;
        Thread t = new Thread(() -> {
            try {
                InetAddress loopback = InetAddress.getByAddress("127.0.0.1", new byte[]{127, 0, 0, 1});
                ServerSocket sock = new ServerSocket();
                sock.setReuseAddress(true);
                sock.bind(new InetSocketAddress(loopback, CONTROL_PORT), 16);
                controlSocket = sock;
                while (controlRunning.get()) {
                    try (Socket client = sock.accept();
                         BufferedReader reader = new BufferedReader(new InputStreamReader(client.getInputStream(), StandardCharsets.UTF_8));
                         PrintWriter writer = new PrintWriter(new OutputStreamWriter(client.getOutputStream(), StandardCharsets.UTF_8), true)) {
                        String line = reader.readLine();
                        String resp = handleControlCommand(line != null ? line.trim() : "");
                        writer.println(resp);
                    } catch (IOException ignored) {}
                }
            } catch (IOException e) {
                controlRunning.set(false);
                Log.w(TAG, "Termux:X11 control bridge unavailable on port " + CONTROL_PORT + ": " + e.getMessage());
            }
        }, "TermuxX11-Control");
        t.setDaemon(true);
        t.start();
    }

    private String handleControlCommand(String cmd) {
        if (cmd.isEmpty() || "LIST".equalsIgnoreCase(cmd)) {
            StringBuilder sb = new StringBuilder();
            for (DisplaySnapshot d : getDisplaySnapshots()) {
                if (sb.length() > 0) sb.append(" | ");
                sb.append(d.getDisplayName())
                        .append(" (DISPLAY=").append(d.getEnvValue())
                        .append(", ").append(d.getTransportSummary())
                        .append(", ").append(d.width).append("x").append(d.height)
                        .append(", windows=").append(d.mappedWindows).append(")");
            }
            return sb.length() > 0 ? sb.toString() : "No active X11 displays";
        }
        String[] parts = cmd.split("\\s+");
        String verb = parts[0].toUpperCase();
        int disp = parts.length > 1 ? parseDisplayNum(parts[1]) : 0;
        switch (verb) {
            case "START": {
                X11ServerEngine eng = createOrGetDisplay(disp, DEFAULT_WIDTH, DEFAULT_HEIGHT);
                if (eng == null) {
                    int fallback = ensurePreSetupReady();
                    eng = getDisplay(fallback);
                }
                if (eng == null) return "ERR UNABLE TO BIND X11 DISPLAY :" + disp;
                return "OK DISPLAY=" + eng.getPreferredDisplayEnv() + " (" + eng.snapshot().getTransportSummary() + ")";
            }
            case "SHOW": {
                requestShowDisplay(disp);
                return "OK SHOW :" + disp;
            }
            case "STOP": {
                stopDisplay(disp);
                return "OK STOPPED :" + disp;
            }
            case "RESIZE": {
                if (parts.length >= 4) {
                    int w = safeInt(parts[2], DEFAULT_WIDTH);
                    int h = safeInt(parts[3], DEFAULT_HEIGHT);
                    resizeDisplay(disp, w, h);
                    return "OK RESIZED :" + disp + " " + w + "x" + h;
                }
                return "ERR USAGE: RESIZE <display> <w> <h>";
            }
            default:
                return "ERR UNKNOWN COMMAND: " + cmd;
        }
    }

    public static int parseDisplayNum(String raw) {
        if (raw == null || raw.isEmpty()) return 0;
        String cleaned = raw.trim();
        if (cleaned.startsWith("127.0.0.1:")) cleaned = cleaned.substring("127.0.0.1:".length());
        if (cleaned.startsWith(":")) cleaned = cleaned.substring(1);
        int dot = cleaned.indexOf('.');
        if (dot >= 0) cleaned = cleaned.substring(0, dot);
        return Math.max(0, Math.min(15, safeInt(cleaned, 0)));
    }

    private static int safeInt(String s, int fallback) {
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    public synchronized void shutdownAll() {
        controlRunning.set(false);
        try {
            if (controlSocket != null) controlSocket.close();
        } catch (IOException ignored) {}
        for (X11ServerEngine eng : displays.values()) {
            eng.removeListener(this);
            eng.stop();
        }
        displays.clear();
    }
}
