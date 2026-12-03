package io.github.stekhub.wardroom.windows.internal;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.Optional;

/**
 * The check of an address before Windows is asked to open it (spec 026): a valid {@code http} or {@code https}
 * address with a host, and nothing else. The address comes from an article, so it is untrusted, and what Windows
 * opens can also be a file or a program.
 */
final class OpenableLink {

    /** Longer than any address a browser is given by hand. */
    static final int LONGEST_ADDRESS = 4000;

    private OpenableLink() {
    }

    /** @return the address when it may be opened, otherwise empty */
    static Optional<URI> of(String address) {
        if (address == null || address.length() > LONGEST_ADDRESS
                || address.chars().anyMatch(character -> character <= ' ' || character == 0x7F)) {
            return Optional.empty();
        }
        String lowerCase = address.toLowerCase(Locale.ROOT);
        if (!lowerCase.startsWith("http://") && !lowerCase.startsWith("https://")) {
            return Optional.empty();
        }
        try {
            URI link = new URI(address);
            String scheme = link.getScheme() == null ? "" : link.getScheme().toLowerCase(Locale.ROOT);
            boolean isWeb = scheme.equals("http") || scheme.equals("https");
            boolean hasHost = link.getHost() != null && !link.getHost().isEmpty();
            return isWeb && hasHost ? Optional.of(link) : Optional.empty();
        } catch (URISyntaxException e) {
            return Optional.empty();
        }
    }
}
