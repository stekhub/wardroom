package io.github.stekhub.wardroom.windows.internal;

import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef.HWND;
import com.sun.jna.platform.win32.WinDef.LPARAM;
import com.sun.jna.platform.win32.WinDef.WPARAM;
import com.sun.jna.platform.win32.WinUser;
import com.sun.jna.platform.win32.WinUser.WINDOWPLACEMENT;
import com.sun.jna.ptr.IntByReference;
import java.awt.Desktop;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import lombok.extern.slf4j.Slf4j;

/**
 * The window of the Windows app (ADR 0036): Edge in app mode, without an address bar or tabs, with a profile of its
 * own in the data folder. Without Edge, the default browser opens the address.
 */
@Slf4j
public final class AppWindow {

    /** An Edge that ends sooner has handed the address to a window that was already open. */
    private static final Duration SHORTEST_LIFE_OF_A_WINDOW = Duration.ofSeconds(3);

    private static final Duration TIME_TO_CLOSE = Duration.ofSeconds(3);

    private static final int WM_CLOSE = 0x0010;
    private static final int SW_SHOWMINIMIZED = 2;
    private static final int SW_RESTORE = 9;

    /** The browser sets its own icon again when a page was loaded, most often in the first seconds. */
    private static final Duration TIME_OF_FREQUENT_ICON_CHECKS = Duration.ofSeconds(20);
    private static final Duration FREQUENT_ICON_CHECK = Duration.ofMillis(250);
    private static final Duration ICON_CHECK = Duration.ofSeconds(2);

    private final Path profileFolder;
    private final Runnable whenClosed;
    private Process edge;
    private Process closedByWardroom;
    private WindowIcon icon;
    private boolean iconWasTried;

    /**
     * @param profileFolder the folder for what the window's browser stores
     * @param whenClosed    called when the owner closed the window
     */
    public AppWindow(Path profileFolder, Runnable whenClosed) {
        this.profileFolder = profileFolder;
        this.whenClosed = whenClosed;
    }

    /** Brings the open window to the front, or opens one at the address. */
    public synchronized void open(URI address) {
        if (edge != null && edge.isAlive() && bringToFront(edge.pid())) {
            return;
        }
        Optional<Process> started = launch(profileFolder, address);
        if (started.isEmpty()) {
            return;
        }
        Process process = started.get();
        Instant startedAt = Instant.now();
        edge = process;
        keepTheIcon(process);
        process.onExit().thenRun(() -> {
            if (Duration.between(startedAt, Instant.now()).compareTo(SHORTEST_LIFE_OF_A_WINDOW) > 0
                    && !wasClosedByWardroom(process)) {
                whenClosed.run();
            }
        });
    }

    /** Closes the open window and opens a new one, so the page is loaded again from the start. */
    public void openAnew(URI address) {
        Process open = close();
        if (open != null) {
            try {
                open.waitFor(TIME_TO_CLOSE.toMillis(), TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        open(address);
    }

    /** Gives the windows of the process Wardroom's icon, for as long as the process lives. */
    private void keepTheIcon(Process process) {
        if (!iconWasTried) {
            iconWasTried = true;
            icon = WindowIcon.create();
        }
        WindowIcon windowIcon = icon;
        if (windowIcon == null) {
            return;
        }
        Thread.ofPlatform().daemon().name("window-icon").start(() -> {
            Instant startedAt = Instant.now();
            try {
                while (process.isAlive()) {
                    windowsOf(process.pid()).forEach(windowIcon::applyTo);
                    boolean frequent = Duration.between(startedAt, Instant.now())
                            .compareTo(TIME_OF_FREQUENT_ICON_CHECKS) < 0;
                    Thread.sleep(frequent ? FREQUENT_ICON_CHECK : ICON_CHECK);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (RuntimeException e) {
                log.warn("The icon of the window is no longer kept ({})", e.toString());
            }
        });
    }

    private synchronized boolean wasClosedByWardroom(Process process) {
        return process == closedByWardroom;
    }

    /**
     * Asks the window to close, as its close button does.
     *
     * @return the process of the window that was asked, or {@code null} when none was open
     */
    public synchronized Process close() {
        if (edge == null || !edge.isAlive()) {
            return null;
        }
        closedByWardroom = edge;
        for (HWND window : windowsOf(edge.pid())) {
            User32.INSTANCE.PostMessage(window, WM_CLOSE, new WPARAM(0), new LPARAM(0));
        }
        Process asked = edge;
        edge = null;
        return asked;
    }

    /**
     * Opens a window at the address, without keeping track of it.
     *
     * @return the process of Edge, or empty when the default browser was used or nothing could be opened
     */
    public static Optional<Process> launch(Path profileFolder, URI address) {
        Optional<Path> edgeProgram = findEdge();
        if (edgeProgram.isPresent()) {
            try {
                return Optional.of(new ProcessBuilder(edgeCommand(edgeProgram.get(), profileFolder, address))
                        .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                        .redirectError(ProcessBuilder.Redirect.DISCARD)
                        .start());
            } catch (IOException e) {
                log.warn("Edge could not be started ({}); opening the default browser instead", e.toString());
            }
        }
        try {
            Desktop.getDesktop().browse(address);
        } catch (IOException | UnsupportedOperationException e) {
            log.error("No window could be opened: {}. Open {} in a browser.", e.toString(), address);
        }
        return Optional.empty();
    }

    static List<String> edgeCommand(Path edgeProgram, Path profileFolder, URI address) {
        return List.of(edgeProgram.toString(),
                "--app=" + address,
                "--user-data-dir=" + profileFolder.toAbsolutePath(),
                "--no-first-run",
                "--no-default-browser-check",
                "--disable-background-mode",
                "--disable-sync");
    }

    private static Optional<Path> findEdge() {
        return Stream.of("ProgramFiles(x86)", "ProgramFiles", "LOCALAPPDATA")
                .map(System::getenv)
                .filter(folder -> folder != null && !folder.isBlank())
                .map(folder -> Path.of(folder, "Microsoft", "Edge", "Application", "msedge.exe"))
                .filter(Files::isRegularFile)
                .findFirst();
    }

    private static boolean bringToFront(long processId) {
        List<HWND> windows = windowsOf(processId);
        if (windows.isEmpty()) {
            return false;
        }
        HWND window = windows.getFirst();
        WINDOWPLACEMENT placement = new WINDOWPLACEMENT();
        if (User32.INSTANCE.GetWindowPlacement(window, placement).booleanValue()
                && placement.showCmd == SW_SHOWMINIMIZED) {
            User32.INSTANCE.ShowWindow(window, SW_RESTORE);
        }
        User32.INSTANCE.SetForegroundWindow(window);
        return true;
    }

    /** The visible windows with a title that belong to the process. */
    private static List<HWND> windowsOf(long processId) {
        List<HWND> windows = new ArrayList<>();
        WinUser.WNDENUMPROC collect = (window, data) -> {
            IntByReference ownerProcessId = new IntByReference();
            User32.INSTANCE.GetWindowThreadProcessId(window, ownerProcessId);
            if (ownerProcessId.getValue() == processId && User32.INSTANCE.IsWindowVisible(window)
                    && User32.INSTANCE.GetWindowTextLength(window) > 0) {
                windows.add(window);
            }
            return true;
        };
        User32.INSTANCE.EnumWindows(collect, null);
        return windows;
    }
}
