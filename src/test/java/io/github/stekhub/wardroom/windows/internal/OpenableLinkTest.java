package io.github.stekhub.wardroom.windows.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class OpenableLinkTest {

    @ParameterizedTest
    @ValueSource(strings = {
        "https://example.org/",
        "http://example.org",
        "HTTPS://Example.org/a?b=c&d=e#f",
        "https://example.org:8443/path%20with%20space",
        "https://[2001:db8::1]/",
    })
    void anHttpOrHttpsAddressWithAHostIsOpened(String address) {
        assertThat(OpenableLink.of(address)).contains(URI.create(address));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {
        "",
        "example.org",
        "ftp://example.org/file",
        "file:///C:/Windows/System32/calc.exe",
        "C:\\Windows\\System32\\calc.exe",
        "\\\\server\\share\\program.exe",
        "javascript:alert(1)",
        "ms-settings:privacy",
        "mailto:someone@example.org",
        "https://",
        "https:///path",
        "https:example.org",
        " https://example.org/",
        "https://example.org/ --profile-directory=x",
        "https://example.org/\r\nfile:///C:/x",
        "https://example.org/\"&calc",
        "https://exa mple.org/",
    })
    void anythingElseIsNotOpened(String address) {
        assertThat(OpenableLink.of(address)).isEmpty();
    }

    @Test
    void aVeryLongAddressIsNotOpened() {
        String address = "https://example.org/" + "a".repeat(OpenableLink.LONGEST_ADDRESS);

        assertThat(OpenableLink.of(address)).isEmpty();
    }
}
