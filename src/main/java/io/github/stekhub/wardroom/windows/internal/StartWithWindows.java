package io.github.stekhub.wardroom.windows.internal;

import com.sun.jna.platform.win32.Advapi32Util;
import com.sun.jna.platform.win32.WinReg;
import java.nio.file.Path;
import java.util.Optional;

/**
 * "Start with Windows" (spec 026): an entry under {@code Run} in the registry of the current user starts Wardroom
 * without a window when the owner logs in to Windows. Off unless the owner turns it on.
 */
public final class StartWithWindows {

    /** The argument of a start without a window. */
    public static final String BACKGROUND_ARGUMENT = "--background";

    static final String RUN_KEY = "Software\\Microsoft\\Windows\\CurrentVersion\\Run";
    static final String VALUE_NAME = "Wardroom";

    private final Optional<Path> launcher;

    /** @param launcher the installed {@code Wardroom.exe}; empty when Wardroom was not started by it */
    public StartWithWindows(Optional<Path> launcher) {
        this.launcher = launcher;
    }

    /** @return whether there is a program that Windows could start */
    public boolean available() {
        return launcher.isPresent();
    }

    public boolean enabled() {
        return launcher.isPresent()
                && Advapi32Util.registryValueExists(WinReg.HKEY_CURRENT_USER, RUN_KEY, VALUE_NAME)
                && command(launcher.get()).equalsIgnoreCase(
                        Advapi32Util.registryGetStringValue(WinReg.HKEY_CURRENT_USER, RUN_KEY, VALUE_NAME));
    }

    public void set(boolean enabled) {
        if (launcher.isEmpty()) {
            return;
        }
        if (enabled) {
            Advapi32Util.registrySetStringValue(WinReg.HKEY_CURRENT_USER, RUN_KEY, VALUE_NAME,
                    command(launcher.get()));
        } else if (Advapi32Util.registryValueExists(WinReg.HKEY_CURRENT_USER, RUN_KEY, VALUE_NAME)) {
            Advapi32Util.registryDeleteValue(WinReg.HKEY_CURRENT_USER, RUN_KEY, VALUE_NAME);
        }
    }

    static String command(Path launcher) {
        return "\"" + launcher.toAbsolutePath() + "\" " + BACKGROUND_ARGUMENT;
    }
}
