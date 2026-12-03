package io.github.stekhub.wardroom.windows.internal;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

/** The rule against DNS rebinding (ADR 0036). */
class HostCheckTest {

    private static final int PORT = 49231;

    @ParameterizedTest
    @ValueSource(strings = {"127.0.0.1:49231", "localhost:49231", "LOCALHOST:49231", " localhost:49231 "})
    void theLoopbackAddressAndLocalhostWithThePortOfTheAppAreAllowed(String host) {
        assertThat(HostCheck.isAllowed(host, PORT)).isTrue();
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "attacker.example:49231", "127.0.0.1:8119", "localhost:80", "127.0.0.1", "localhost",
        "127.0.0.1.attacker.example:49231", "localhost.attacker.example:49231", "[::1]:49231", "0.0.0.0:49231",
        "127.0.0.2:49231", "127.0.0.1:49231.attacker.example", "attacker.example@127.0.0.1:49231"})
    void everyOtherHostIsRefused(String host) {
        assertThat(HostCheck.isAllowed(host, PORT)).isFalse();
    }
}
