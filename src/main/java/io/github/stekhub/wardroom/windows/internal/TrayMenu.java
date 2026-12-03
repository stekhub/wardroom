package io.github.stekhub.wardroom.windows.internal;

import java.awt.AWTException;
import java.awt.EventQueue;
import java.awt.Image;
import java.awt.SystemTray;
import java.awt.TrayIcon;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import lombok.extern.slf4j.Slf4j;

/**
 * The icon in the notification area and its menu (spec 026): "Open", "Start with Windows", "Reset account…" and
 * "Quit". A double-click opens the window. The menu is drawn by {@link TrayPopup}.
 */
@Slf4j
public final class TrayMenu {

    static final String STILL_RUNNING = "Wardroom keeps running in the notification area. Quit it there.";
    static final String RESET_HEADING = "Delete the Wardroom account?";
    static final String RESET_EXPLANATION = "You then create a new one. Your groups, articles and read state are "
            + "kept; the NNTP login and two-factor authentication are removed.";

    private static final String NAME = "Wardroom";

    private final Runnable open;
    private final StartWithWindows startWithWindows;
    private final Runnable resetAccount;
    private final Runnable quit;
    private TrayIcon icon;

    /**
     * @param open         opens the window or brings it to the front
     * @param resetAccount deletes the account and shows the setup; called after the owner confirmed
     * @param quit         ends Wardroom
     */
    public TrayMenu(Runnable open, StartWithWindows startWithWindows, Runnable resetAccount, Runnable quit) {
        this.open = open;
        this.startWithWindows = startWithWindows;
        this.resetAccount = resetAccount;
        this.quit = quit;
    }

    /** @return whether Windows shows the icon; without it the owner cannot quit Wardroom from a menu */
    public synchronized boolean show() {
        if (!SystemTray.isSupported()) {
            log.warn("Windows offers no notification area; Wardroom runs without its icon");
            return false;
        }
        TrayPopup popup = new TrayPopup(WindowsLook.taskbarIsLight(), actions());
        TrayIcon trayIcon = new TrayIcon(image(), NAME);
        trayIcon.setImageAutoSize(true);
        trayIcon.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseReleased(MouseEvent event) {
                if (event.isPopupTrigger() || event.getButton() == MouseEvent.BUTTON3) {
                    popup.showAtPointer();
                }
            }
        });
        // Windows reports a double-click on the icon as its action.
        trayIcon.addActionListener(event -> inBackground(open));
        try {
            SystemTray.getSystemTray().add(trayIcon);
        } catch (AWTException e) {
            log.warn("The icon could not be added to the notification area: {}", e.toString());
            return false;
        }
        icon = trayIcon;
        return true;
    }

    public synchronized void remove() {
        if (icon != null) {
            SystemTray.getSystemTray().remove(icon);
            icon = null;
        }
    }

    /** The message after the window was closed for the first time. */
    public synchronized void sayThatWardroomKeepsRunning() {
        if (icon != null) {
            icon.displayMessage(NAME, STILL_RUNNING, TrayIcon.MessageType.INFO);
        }
    }

    /** Tells the owner that Wardroom could not start, when there may be no window to say it. */
    public static void showStartFailure(String message) {
        try {
            EventQueue.invokeAndWait(
                    () -> MessageDialog.show(NAME, "Wardroom could not start", message, "Close"));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (java.lang.reflect.InvocationTargetException e) {
            log.error("The message about the failed start could not be shown", e);
        }
    }

    private TrayPopup.Actions actions() {
        return new TrayPopup.Actions(
                () -> inBackground(open),
                startWithWindows.available(),
                this::readStartWithWindows,
                enabled -> {
                    try {
                        startWithWindows.set(enabled);
                    } catch (RuntimeException e) {
                        log.warn("\"Start with Windows\" could not be changed: {}", e.toString());
                    }
                },
                () -> EventQueue.invokeLater(this::askAndResetAccount),
                () -> inBackground(quit));
    }

    private boolean readStartWithWindows() {
        try {
            return startWithWindows.enabled();
        } catch (RuntimeException e) {
            log.warn("\"Start with Windows\" could not be read: {}", e.toString());
            return false;
        }
    }

    private void askAndResetAccount() {
        if (MessageDialog.confirm(NAME, RESET_HEADING, RESET_EXPLANATION, "Delete account", "Cancel")) {
            inBackground(resetAccount);
        }
    }

    private static void inBackground(Runnable action) {
        Thread.ofPlatform().name("wardroom-tray").start(() -> {
            try {
                action.run();
            } catch (RuntimeException e) {
                log.error("An action of the icon in the notification area failed", e);
            }
        });
    }

    /** The logo for a dark or a light taskbar, in the size closest above what Windows asks for. */
    private static Image image() {
        int wanted = SystemTray.getSystemTray().getTrayIconSize().height;
        int size = WindowsLook.ICON_SIZES[WindowsLook.ICON_SIZES.length - 1];
        for (int candidate : WindowsLook.ICON_SIZES) {
            if (candidate >= wanted) {
                size = candidate;
                break;
            }
        }
        return WindowsLook.logo(WindowsLook.taskbarIsLight(), size);
    }
}
