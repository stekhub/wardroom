package io.github.stekhub.wardroom.windows;

import io.github.stekhub.wardroom.auth.AccountReset;
import io.github.stekhub.wardroom.windows.internal.AppWindow;
import io.github.stekhub.wardroom.windows.internal.DataFolder;
import io.github.stekhub.wardroom.windows.internal.InstanceFile;
import io.github.stekhub.wardroom.windows.internal.RunningInstance;
import io.github.stekhub.wardroom.windows.internal.StartPage;
import io.github.stekhub.wardroom.windows.internal.StartWithWindows;
import io.github.stekhub.wardroom.windows.internal.TrayMenu;
import io.github.stekhub.wardroom.windows.internal.WindowsAppProperties;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.atomic.AtomicReference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ApplicationListener;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.event.ContextClosedEvent;

/**
 * Starts Wardroom as the Windows app (ADR 0036, spec 026), around the same application as the image:
 *
 * <ol>
 * <li>A second start shows the window of the Wardroom that already runs, or opens one, and ends.</li>
 * <li>Otherwise a short start page answers on the port of the app, and the window opens at once.</li>
 * <li>The application starts on that port, on the loopback address only, with its data in the owner's own
 * application data folder and its log also in files there.</li>
 * <li>The icon in the notification area appears. Closing the window leaves Wardroom running; "Quit" ends it.</li>
 * </ol>
 */
public final class WindowsApp {

    /** The switch that only the launcher of the Windows installer sets. */
    public static final String SWITCH = "wardroom.windows-app";

    /** The profile that also writes the log to files (see {@code logback-spring.xml}). */
    static final String PROFILE = "windows-app";

    /** How long a second start waits for a first one that is still taking its port. */
    private static final int ATTEMPTS_TO_FIND_THE_FIRST_START = 10;

    private WindowsApp() {
    }

    /** @return whether the switch is set, as a system property or as an argument */
    public static boolean isRequested(String[] arguments) {
        return Boolean.parseBoolean(System.getProperty(SWITCH))
                || Arrays.asList(arguments).contains("--" + SWITCH + "=true");
    }

    /**
     * Runs the application as the Windows app. On another system the application is started as it is and stops with
     * the reason, because the switch is set.
     */
    public static void launch(SpringApplication application, String[] arguments) {
        if (!isWindows()) {
            application.run(arguments);
            return;
        }
        boolean inBackground = Arrays.asList(arguments).contains(StartWithWindows.BACKGROUND_ARGUMENT);
        Path dataFolder = DataFolder.resolve(arguments, System.getProperty("wardroom.data-dir"),
                System.getenv("LOCALAPPDATA")).toAbsolutePath().normalize();
        Path logFolder = dataFolder.resolve("logs");
        Path windowProfile = dataFolder.resolve("window");
        InstanceFile instanceFile = new InstanceFile(dataFolder);

        // AWT is needed for the icon; Spring Boot would switch it off.
        System.setProperty("java.awt.headless", "false");
        application.setHeadless(false);

        StartPage startPage;
        OptionalInt portOfTheLastStart = instanceFile.port();
        try {
            Files.createDirectories(dataFolder);
            Optional<URI> running = RunningInstance.find(instanceFile);
            if (running.isPresent()) {
                openWindowOfTheRunningWardroom(windowProfile, running.get(), inBackground);
                return;
            }
            startPage = StartPage.openOnStoredOrFreePort(portOfTheLastStart, logFolder);
            if (portOfTheLastStart.isPresent() && portOfTheLastStart.getAsInt() != startPage.port()) {
                // The port was taken. A first start that is a moment ahead has it, or another program.
                Optional<URI> firstStart = waitForTheFirstStart(instanceFile);
                if (firstStart.isPresent()) {
                    startPage.close();
                    openWindowOfTheRunningWardroom(windowProfile, firstStart.get(), inBackground);
                    return;
                }
            }
            instanceFile.storeRunning(startPage.port(), ProcessHandle.current().pid());
        } catch (IOException | RuntimeException e) {
            TrayMenu.showStartFailure(String.valueOf(e.getMessage()));
            System.exit(1);
            return;
        }

        int port = startPage.port();
        URI address = RunningInstance.address(port);
        AtomicReference<TrayMenu> tray = new AtomicReference<>();
        AppWindow window = new AppWindow(windowProfile, () -> {
            TrayMenu trayMenu = tray.get();
            if (trayMenu != null && !instanceFile.closeMessageShown()) {
                trayMenu.sayThatWardroomKeepsRunning();
                instanceFile.markCloseMessageShown();
            }
        });
        window.watch();
        if (!inBackground) {
            window.open(address);
        }

        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put(SWITCH, "true");
        properties.put("wardroom.data-dir", dataFolder.toString());
        properties.put("wardroom.log-folder", logFolder.toString());
        properties.put("server.address", "127.0.0.1");
        properties.put("server.port", port);
        // Nothing stands in front of the Windows app, so no header may change what a request seems to be.
        properties.put("server.forward-headers-strategy", "none");
        application.setAdditionalProfiles(PROFILE);
        application.addListeners(new WindowsAppProperties(properties));
        application.addListeners((ApplicationListener<ContextClosedEvent>) event -> instanceFile.clearProcess());
        // The start page frees the port right before the web server of the application takes it.
        application.addInitializers(
                context -> context.getBeanFactory().registerSingleton("windowsAppStartPage", startPage));

        ConfigurableApplicationContext context;
        try {
            context = application.run(arguments);
        } catch (RuntimeException e) {
            // Spring Boot has logged the reason. The window, if there is one, says where the log is.
            showFailure(startPage, port, logFolder);
            instanceFile.clearProcess();
            System.exit(1);
            return;
        }

        Logger log = LoggerFactory.getLogger(WindowsApp.class);
        AccountReset accountReset = context.getBean(AccountReset.class);
        Optional<Path> launcher = Optional.ofNullable(System.getProperty("jpackage.app-path")).map(Path::of);
        TrayMenu trayMenu = new TrayMenu(
                () -> window.open(address),
                new StartWithWindows(launcher),
                () -> {
                    accountReset.resetAccount();
                    // A window that is open still shows the old account; a new one starts at the setup.
                    window.openAnew(address);
                },
                () -> {
                    TrayMenu shown = tray.get();
                    if (shown != null) {
                        shown.remove();
                    }
                    window.close();
                    System.exit(SpringApplication.exit(context));
                });
        if (trayMenu.show()) {
            tray.set(trayMenu);
        }
        if (portOfTheLastStart.isPresent() && portOfTheLastStart.getAsInt() != port) {
            log.warn("The port {} of the last start was taken, so Wardroom now uses {}. What the window stored for "
                    + "the old address, such as the theme and \"Remember me\", starts anew.",
                    portOfTheLastStart.getAsInt(), port);
        }
        log.info("Wardroom runs as the Windows app at {}", address);
    }

    private static void openWindowOfTheRunningWardroom(Path windowProfile, URI address, boolean inBackground) {
        if (!inBackground) {
            AppWindow.show(windowProfile, address);
        }
    }

    private static Optional<URI> waitForTheFirstStart(InstanceFile instanceFile) {
        for (int attempt = 0; attempt < ATTEMPTS_TO_FIND_THE_FIRST_START; attempt++) {
            Optional<URI> running = RunningInstance.find(instanceFile);
            if (running.isPresent()) {
                return running;
            }
            try {
                Thread.sleep(300);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return Optional.empty();
            }
        }
        return Optional.empty();
    }

    /** Lets the start page say that the start failed, and says it in a dialog, which also keeps the page alive. */
    private static void showFailure(StartPage startPage, int port, Path logFolder) {
        StartPage failurePage = startPage;
        if (startPage.isClosed()) {
            try {
                failurePage = StartPage.open(port, logFolder);
            } catch (IOException e) {
                failurePage = null;
            }
        }
        if (failurePage != null) {
            failurePage.reportFailure();
        }
        TrayMenu.showStartFailure("The log is in " + logFolder + ".");
        if (failurePage != null) {
            failurePage.close();
        }
    }

    private static boolean isWindows() {
        return System.getProperty("os.name", "").startsWith("Windows");
    }
}
