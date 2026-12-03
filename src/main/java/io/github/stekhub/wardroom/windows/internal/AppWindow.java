package io.github.stekhub.wardroom.windows.internal;

import com.sun.jna.Pointer;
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
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.Stream;
import lombok.extern.slf4j.Slf4j;

/**
 * The window of the Windows app (ADR 0036): Edge in app mode, without an address bar or tabs, with a profile of its
 * own in the data folder. Without Edge, the default browser opens the address.
 *
 * <p>The window is found by its profile, not by the process that Wardroom started: a second start of Wardroom opens
 * the window from its own process, and Edge may hand a window to another of its processes.
 */
@Slf4j
public final class AppWindow {

    private static final Duration TIME_TO_CLOSE = Duration.ofSeconds(3);

    private static final int WM_CLOSE = 0x0010;
    private static final int SW_SHOWMINIMIZED = 2;
    private static final int SW_RESTORE = 9;

    /** The parent of the windows that only receive messages ({@code HWND_MESSAGE}). */
    private static final HWND MESSAGE_WINDOWS = new HWND(Pointer.createConstant(-3L));

    /** Edge has one such window for each profile that is in use; its title is the folder of the profile. */
    private static final String WINDOW_CLASS_OF_A_PROFILE = "Chrome_MessageWindow";

    /** The browser sets its own icon again when a page was loaded, most often in the first seconds. */
    private static final Duration TIME_OF_FREQUENT_ICON_CHECKS = Duration.ofSeconds(20);
    private static final Duration FREQUENT_ICON_CHECK = Duration.ofMillis(250);
    private static final Duration ICON_CHECK = Duration.ofSeconds(2);

    private final Path profileFolder;
    private final Runnable whenClosed;
    private ProcessHandle closedByWardroom;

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
        show(profileFolder, address);
    }

    /** Closes the open window and opens a new one, so the page is loaded again from the start. */
    public void openAnew(URI address) {
        ProcessHandle open = close();
        if (open != null) {
            try {
                open.onExit().get(TIME_TO_CLOSE.toMillis(), TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (ExecutionException | TimeoutException e) {
                log.warn("The window did not close in time ({})", e.toString());
            }
        }
        open(address);
    }

    /**
     * Follows the window for as long as Wardroom runs, whoever opened it: gives it Wardroom's icon, and notices when
     * the owner closed it.
     */
    public void watch() {
        Thread.ofPlatform().daemon().name("window-watch").start(() -> {
            WindowIcon icon = null;
            boolean iconWasTried = false;
            ProcessHandle followed = null;
            Instant followedSince = Instant.now();
            try {
                while (true) {
                    Optional<ProcessHandle> browser = browserOf(profileFolder);
                    if (browser.isPresent() && !browser.get().equals(followed)) {
                        ProcessHandle process = browser.get();
                        followed = process;
                        followedSince = Instant.now();
                        process.onExit().thenRun(() -> {
                            if (!wasClosedByWardroom(process)) {
                                whenClosed.run();
                            }
                        });
                    }
                    if (browser.isPresent()) {
                        if (!iconWasTried) {
                            iconWasTried = true;
                            icon = WindowIcon.create();
                        }
                        if (icon != null) {
                            windowsOf(browser.get().pid()).forEach(icon::applyTo);
                        }
                    }
                    // Without a window the checks stay frequent, so a new window has its icon at once.
                    boolean frequent = browser.isEmpty() || Duration.between(followedSince, Instant.now())
                            .compareTo(TIME_OF_FREQUENT_ICON_CHECKS) < 0;
                    Thread.sleep(frequent ? FREQUENT_ICON_CHECK : ICON_CHECK);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (RuntimeException | UnsatisfiedLinkError e) {
                log.warn("The window is no longer followed ({}); it keeps the icon of its browser", e.toString());
            }
        });
    }

    private synchronized boolean wasClosedByWardroom(ProcessHandle process) {
        return process.equals(closedByWardroom);
    }

    /**
     * Asks the window to close, as its close button does.
     *
     * @return the process of the window that was asked, or {@code null} when none was open
     */
    public synchronized ProcessHandle close() {
        Optional<ProcessHandle> browser = browserOf(profileFolder);
        if (browser.isEmpty()) {
            return null;
        }
        closedByWardroom = browser.get();
        for (HWND window : windowsOf(browser.get().pid())) {
            User32.INSTANCE.PostMessage(window, WM_CLOSE, new WPARAM(0), new LPARAM(0));
        }
        return browser.get();
    }

    /**
     * Brings the open window of the profile to the front, or opens one at the address. A second start of Wardroom
     * uses it for the window of the Wardroom that already runs.
     */
    public static void show(Path profileFolder, URI address) {
        Optional<ProcessHandle> browser = browserOf(profileFolder);
        if (browser.isPresent() && bringToFront(browser.get().pid())) {
            return;
        }
        launch(profileFolder, address);
    }

    /** @return the process of Edge that has the windows of the profile, when one runs */
    private static Optional<ProcessHandle> browserOf(Path profileFolder) {
        try {
            HWND profileWindow = User32.INSTANCE.FindWindowEx(MESSAGE_WINDOWS, null, WINDOW_CLASS_OF_A_PROFILE,
                    profileFolder.toAbsolutePath().toString());
            if (profileWindow == null) {
                return Optional.empty();
            }
            IntByReference processId = new IntByReference();
            User32.INSTANCE.GetWindowThreadProcessId(profileWindow, processId);
            return ProcessHandle.of(Integer.toUnsignedLong(processId.getValue())).filter(ProcessHandle::isAlive);
        } catch (RuntimeException | UnsatisfiedLinkError e) {
            return Optional.empty();
        }
    }

    /**
     * Opens a window at the address.
     *
     * @return the process of Edge, or empty when the default browser was used or nothing could be opened
     */
    private static Optional<Process> launch(Path profileFolder, URI address) {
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
                "--disable-sync",
                // Edge would offer to translate Wardroom itself on a Windows that is not in English. Its own
                // name of the feature is the one that counts; the general one alone changes nothing.
                "--disable-features=Translate,msEdgeTranslate");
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
