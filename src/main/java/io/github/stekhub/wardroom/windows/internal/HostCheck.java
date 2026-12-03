package io.github.stekhub.wardroom.windows.internal;

import java.util.Locale;

/**
 * The rule against DNS rebinding (ADR 0036): a request to the Windows app must name the loopback address or
 * {@code localhost} with the port of the app in its {@code Host} header. A website whose own domain name points to
 * {@code 127.0.0.1} sends its domain name there and is refused.
 */
public final class HostCheck {

    private HostCheck() {
    }

    /**
     * @param host the value of the {@code Host} header, may be {@code null}
     * @param port the port the request arrived on
     */
    public static boolean isAllowed(String host, int port) {
        if (host == null) {
            return false;
        }
        String normalized = host.strip().toLowerCase(Locale.ROOT);
        return normalized.equals("127.0.0.1:" + port) || normalized.equals("localhost:" + port);
    }
}
