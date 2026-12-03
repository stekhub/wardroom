package io.github.stekhub.wardroom.windows.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.stekhub.wardroom.WardroomApplication;
import io.github.stekhub.wardroom.platform.KeyProtector;
import io.github.stekhub.wardroom.platform.SecretKeyException;
import io.github.stekhub.wardroom.platform.TestKeyProtector;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/** What stops the start of the Windows app (spec 026, "Error handling"). */
class WindowsAppStartupTest {

    @TempDir
    Path temporaryDirectory;

    @TestConfiguration(proxyBeanMethods = false)
    static class ProtectionOfTheTest {

        @Bean
        @Primary
        KeyProtector testKeyProtector() {
            return new TestKeyProtector();
        }
    }

    @Test
    void theSwitchOnAnotherSystemThanWindowsStopsTheStart() {
        assertThatThrownBy(() -> start("--os.name=Linux"))
                .rootCause()
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("wardroom.windows-app=true")
                .hasMessageContaining("Linux")
                .hasMessageContaining("runs on Windows only");
        assertThat(temporaryDirectory.resolve("Wardroom")).as("nothing was created").doesNotExist();
    }

    @Test
    void theExternalKeyFileStopsTheStart() throws IOException {
        Path externalKeyFile = Files.write(temporaryDirectory.resolve("wardroom_key"), new byte[32]);

        assertThatThrownBy(() -> start("--os.name=Windows 11", "--WARDROOM_ENCRYPTION_KEY_FILE=" + externalKeyFile))
                .rootCause()
                .isInstanceOf(SecretKeyException.class)
                .hasMessageContaining("WARDROOM_ENCRYPTION_KEY_FILE");
        assertThat(temporaryDirectory.resolve("Wardroom").resolve("credentials.dpapi")).doesNotExist();
    }

    @Test
    void onWindowsTheApplicationStartsWithTheSwitch() {
        try (ConfigurableApplicationContext application = start("--os.name=Windows 11")) {
            assertThat(application.isRunning()).isTrue();
            assertThat(temporaryDirectory.resolve("Wardroom").resolve("credentials.dpapi")).exists();
        }
    }

    private ConfigurableApplicationContext start(String... furtherArguments) {
        String[] arguments = new String[3 + furtherArguments.length];
        arguments[0] = "--wardroom.data-dir=" + temporaryDirectory.resolve("Wardroom");
        arguments[1] = "--server.port=0";
        arguments[2] = "--wardroom.windows-app=true";
        System.arraycopy(furtherArguments, 0, arguments, 3, furtherArguments.length);
        return new SpringApplicationBuilder(WardroomApplication.class, ProtectionOfTheTest.class)
                .profiles("test").run(arguments);
    }
}
