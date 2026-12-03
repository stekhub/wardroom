package io.github.stekhub.wardroom.windows.internal;

import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.platform.win32.Advapi32Util;
import com.sun.jna.platform.win32.WinDef.HWND;
import com.sun.jna.platform.win32.WinReg;
import com.sun.jna.ptr.IntByReference;
import java.awt.Image;
import java.awt.Toolkit;
import java.awt.Window;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;

/**
 * What Wardroom's own menu and dialogs take from Windows, so they look like a part of it: the light or dark setting,
 * rounded corners, a dark title bar and the logo as the icon of a window.
 */
final class WindowsLook {

    static final int[] ICON_SIZES = {16, 20, 24, 32, 48};

    private static final String PERSONALIZE_KEY = "Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize";

    /** {@code DWMWA_USE_IMMERSIVE_DARK_MODE}, {@code DWMWA_WINDOW_CORNER_PREFERENCE}, {@code DWMWCP_ROUNDSMALL}. */
    private static final int DARK_MODE = 20;
    private static final int CORNER_PREFERENCE = 33;
    private static final int ROUND_SMALL = 3;

    private WindowsLook() {
    }

    /** @return whether the taskbar and the menus of Windows are light */
    static boolean taskbarIsLight() {
        return settingIsOn("SystemUsesLightTheme");
    }

    /** @return whether the windows of programs are light */
    static boolean windowsAreLight() {
        return settingIsOn("AppsUseLightTheme");
    }

    /** Asks Windows 11 for the rounded corners of its own menus. Older versions keep square corners. */
    static void roundTheCorners(Window window) {
        setAttribute(window, CORNER_PREFERENCE, ROUND_SMALL);
    }

    static void darkTitleBar(Window window) {
        setAttribute(window, DARK_MODE, 1);
    }

    /** The logo in every size, for a dark or a light background. */
    static List<Image> logo(boolean onLight) {
        List<Image> images = new ArrayList<>();
        for (int size : ICON_SIZES) {
            images.add(logo(onLight, size));
        }
        return images;
    }

    static Image logo(boolean onLight, int size) {
        String name = (onLight ? "tray-on-light-" : "tray-on-dark-") + size + ".png";
        URL resource = WindowsLook.class.getResource(name);
        if (resource == null) {
            throw new IllegalStateException("The icon " + name + " is missing from the application");
        }
        return Toolkit.getDefaultToolkit().getImage(resource);
    }

    private static boolean settingIsOn(String name) {
        try {
            return Advapi32Util.registryValueExists(WinReg.HKEY_CURRENT_USER, PERSONALIZE_KEY, name)
                    && Advapi32Util.registryGetIntValue(WinReg.HKEY_CURRENT_USER, PERSONALIZE_KEY, name) == 1;
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static void setAttribute(Window window, int attribute, int value) {
        if (window == null || !window.isDisplayable()) {
            return;
        }
        try {
            HWND handle = new HWND(Native.getComponentPointer(window));
            Dwmapi.INSTANCE.DwmSetWindowAttribute(handle, attribute, new IntByReference(value), 4);
        } catch (RuntimeException | UnsatisfiedLinkError e) {
            // The window works without it.
        }
    }

    /** The part of the Desktop Window Manager of Windows that Wardroom needs. */
    private interface Dwmapi extends Library {

        Dwmapi INSTANCE = Native.load("dwmapi", Dwmapi.class);

        int DwmSetWindowAttribute(HWND window, int attribute, IntByReference value, int sizeOfValue);
    }
}
