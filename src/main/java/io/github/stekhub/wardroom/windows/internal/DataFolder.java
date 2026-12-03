package io.github.stekhub.wardroom.windows.internal;

import java.nio.file.Path;

/** Where the Windows app keeps its data (spec 026): {@code %LOCALAPPDATA%\Wardroom}, unless a folder is named. */
public final class DataFolder {

    static final String ARGUMENT = "--wardroom.data-dir=";

    private DataFolder() {
    }

    /**
     * @param arguments        the arguments of the start; {@code --wardroom.data-dir=} names a folder
     * @param systemProperty   the system property {@code wardroom.data-dir}, may be {@code null}
     * @param localApplicationData the value of {@code LOCALAPPDATA}, may be {@code null}
     * @throws IllegalStateException when no folder is named and Windows gives none
     */
    public static Path resolve(String[] arguments, String systemProperty, String localApplicationData) {
        for (String argument : arguments) {
            if (argument.startsWith(ARGUMENT) && argument.length() > ARGUMENT.length()) {
                return Path.of(argument.substring(ARGUMENT.length()));
            }
        }
        if (systemProperty != null && !systemProperty.isBlank()) {
            return Path.of(systemProperty.strip());
        }
        if (localApplicationData == null || localApplicationData.isBlank()) {
            throw new IllegalStateException("Windows did not name the folder for application data (LOCALAPPDATA), "
                    + "so Wardroom has no place for its data.");
        }
        return Path.of(localApplicationData.strip()).resolve("Wardroom");
    }
}
