package io.github.stekhub.wardroom.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.stekhub.wardroom.platform.SecretKeyLoader.LoadedKey;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/** The key of the Windows app, which Windows protects (ADR 0037). */
@ExtendWith(OutputCaptureExtension.class)
class ProtectedKeyTest {

    @TempDir
    Path temporaryDirectory;

    Path dataDirectory;
    Path unprotectedKeyFile;
    Path protectedKeyFile;
    KeyProtector keyProtector = new TestKeyProtector();

    @BeforeEach
    void setUpDirectories() throws IOException {
        dataDirectory = Files.createDirectory(temporaryDirectory.resolve("Wardroom"));
        unprotectedKeyFile = dataDirectory.resolve("credentials.key");
        protectedKeyFile = dataDirectory.resolve("credentials.dpapi");
    }

    @Test
    void missingKeyIsCreatedAndStoredProtected() throws IOException {
        LoadedKey loadedKey = SecretKeyLoader.loadProtected(dataDirectory, null, keyProtector);

        assertThat(loadedKey.generated()).isTrue();
        assertThat(loadedKey.key().getEncoded()).hasSize(32);
        assertThat(unprotectedKeyFile).as("no unprotected key is written").doesNotExist();
        assertThat(Files.readAllBytes(protectedKeyFile)).as("the file does not hold the key itself")
                .isNotEqualTo(loadedKey.key().getEncoded());
        assertThat(keyProtector.unprotect(Files.readAllBytes(protectedKeyFile)))
                .isEqualTo(loadedKey.key().getEncoded());
    }

    @Test
    void protectedKeyIsReadAgainAtTheNextStart() {
        LoadedKey first = SecretKeyLoader.loadProtected(dataDirectory, null, keyProtector);

        LoadedKey second = SecretKeyLoader.loadProtected(dataDirectory, null, keyProtector);

        assertThat(second.generated()).isFalse();
        assertThat(second.key().getEncoded()).isEqualTo(first.key().getEncoded());
    }

    @Test
    void unprotectedKeyIsProtectedAndDeleted(CapturedOutput output) throws IOException {
        byte[] key = SecretKeyLoader.load(dataDirectory, null).key().getEncoded();
        assertThat(unprotectedKeyFile).exists();

        LoadedKey loadedKey = SecretKeyLoader.loadProtected(dataDirectory, null, keyProtector);

        assertThat(loadedKey.generated()).as("secrets stored with this key stay readable").isFalse();
        assertThat(loadedKey.key().getEncoded()).isEqualTo(key);
        assertThat(unprotectedKeyFile).doesNotExist();
        assertThat(keyProtector.unprotect(Files.readAllBytes(protectedKeyFile))).isEqualTo(key);
        assertThat(output).contains("is now protected by Windows");
    }

    @Test
    void unprotectedKeyReplacesAProtectedOneWhichIsKept(CapturedOutput output) throws IOException {
        byte[] earlierProtectedKey = protectedFileOfAnEarlierStart();
        byte[] copiedKey = new byte[32];
        copiedKey[0] = 7;
        Files.write(unprotectedKeyFile, copiedKey);

        LoadedKey loadedKey = SecretKeyLoader.loadProtected(dataDirectory, null, keyProtector);

        assertThat(loadedKey.key().getEncoded()).isEqualTo(copiedKey);
        assertThat(Files.readAllBytes(dataDirectory.resolve("credentials.dpapi.replaced")))
                .isEqualTo(earlierProtectedKey);
        assertThat(unprotectedKeyFile).doesNotExist();
        assertThat(output).contains("WARN").contains("credentials.dpapi.replaced");
    }

    @Test
    void unprotectedKeyOfTheWrongLengthStopsTheStartAndIsNotChanged() throws IOException {
        byte[] tooShort = new byte[31];
        Files.write(unprotectedKeyFile, tooShort);

        assertThatThrownBy(() -> SecretKeyLoader.loadProtected(dataDirectory, null, keyProtector))
                .isInstanceOf(SecretKeyException.class)
                .hasMessageContaining(unprotectedKeyFile.toString());
        assertThat(Files.readAllBytes(unprotectedKeyFile)).isEqualTo(tooShort);
        assertThat(protectedKeyFile).doesNotExist();
    }

    @Test
    void keyOfAnotherUserOrComputerIsKeptAsideAndANewKeyIsCreated(CapturedOutput output) throws IOException {
        byte[] foreign = "protected by another computer".getBytes();
        Files.write(protectedKeyFile, foreign);

        LoadedKey loadedKey = SecretKeyLoader.loadProtected(dataDirectory, null, keyProtector);

        assertThat(loadedKey.generated()).as("stored secrets are marked as unreadable").isTrue();
        assertThat(Files.readAllBytes(dataDirectory.resolve("credentials.dpapi.unreadable"))).isEqualTo(foreign);
        assertThat(keyProtector.unprotect(Files.readAllBytes(protectedKeyFile)))
                .isEqualTo(loadedKey.key().getEncoded());
        assertThat(output).contains("WARN").contains("cannot be decrypted by this Windows user");
    }

    @Test
    void theExternalKeyFileStopsTheStart() throws IOException {
        Path externalKeyFile = Files.write(temporaryDirectory.resolve("wardroom_key"), new byte[32]);

        assertThatThrownBy(() -> SecretKeyLoader.loadProtected(dataDirectory, externalKeyFile, keyProtector))
                .isInstanceOf(SecretKeyException.class)
                .hasMessageContaining("WARDROOM_ENCRYPTION_KEY_FILE");
        assertThat(protectedKeyFile).as("no key is created").doesNotExist();
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void windowsProtectsAKeyAndGivesItBackToTheSameUser() {
        KeyProtector dpapi = new DpapiKeyProtector();
        byte[] key = new byte[32];
        key[5] = 42;

        byte[] protectedKey = dpapi.protect(key);

        assertThat(protectedKey).isNotEqualTo(key).hasSizeGreaterThan(key.length);
        assertThat(dpapi.unprotect(protectedKey)).isEqualTo(key);
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void windowsRefusesDataItDidNotProtect() {
        assertThatThrownBy(() -> new DpapiKeyProtector().unprotect(new byte[64]))
                .isInstanceOf(SecretKeyException.class);
    }

    private byte[] protectedFileOfAnEarlierStart() throws IOException {
        SecretKeyLoader.loadProtected(dataDirectory, null, keyProtector);
        return Files.readAllBytes(protectedKeyFile);
    }
}
