package io.github.stekhub.wardroom.windows.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

/** Small rules of the Windows app that need no Windows (spec 026). */
class WindowsAppRulesTest {

    @Test
    void theDataFolderIsInTheOwnersApplicationData() {
        assertThat(DataFolder.resolve(new String[] {"--background"}, null, "C:\\Users\\owner\\AppData\\Local"))
                .isEqualTo(Path.of("C:\\Users\\owner\\AppData\\Local", "Wardroom"));
    }

    @Test
    void aNamedDataFolderIsUsedInstead() {
        assertThat(DataFolder.resolve(new String[] {"--wardroom.data-dir=D:\\news"}, "E:\\other", "C:\\local"))
                .as("the argument comes first").isEqualTo(Path.of("D:\\news"));
        assertThat(DataFolder.resolve(new String[0], "E:\\other", "C:\\local")).isEqualTo(Path.of("E:\\other"));
    }

    @Test
    void withoutAnyFolderTheStartStops() {
        assertThatThrownBy(() -> DataFolder.resolve(new String[0], null, " "))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("LOCALAPPDATA");
    }

    @Test
    void theEntryOfStartWithWindowsStartsWardroomWithoutAWindow() {
        Path launcher = Path.of("C:\\Users\\owner\\AppData\\Local\\Programs\\Wardroom\\Wardroom.exe").toAbsolutePath();

        assertThat(StartWithWindows.command(launcher)).isEqualTo("\"" + launcher + "\" --background");
    }

    @Test
    void theWindowIsEdgeInAppModeWithItsOwnProfile() {
        Path profile = Path.of("data", "window");

        assertThat(AppWindow.edgeCommand(Path.of("msedge.exe"), profile, URI.create("http://127.0.0.1:49231/")))
                .startsWith("msedge.exe", "--app=http://127.0.0.1:49231/",
                        "--user-data-dir=" + profile.toAbsolutePath())
                .contains("--no-first-run", "--disable-features=Translate,msEdgeTranslate");
    }

    @Test
    void onlyWindowsCountsAsWindows() {
        assertThat(WindowsAppConfiguration.isWindows("Windows 11")).isTrue();
        assertThat(WindowsAppConfiguration.isWindows("Linux")).isFalse();
        assertThat(WindowsAppConfiguration.isWindows("Mac OS X")).isFalse();
        assertThat(WindowsAppConfiguration.isWindows(null)).isFalse();
    }
}
