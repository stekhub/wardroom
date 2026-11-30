package io.github.stekhub.wardroom.updates.internal;

import jakarta.validation.constraints.NotNull;
import java.net.URI;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * @param automatic        whether the latest release is asked for on the schedule (spec 025). The tests switch this
 *                         off, so that no test sends a request to GitHub.
 * @param latestReleaseUrl the address that answers with the latest release of the project. The tests point it to a
 *                         local test server.
 * @param timeout          how long the request waits for the connection, and then for the answer. The tests shorten
 *                         it.
 */
@Validated
@ConfigurationProperties("wardroom.update-check")
record UpdateCheckProperties(
        @DefaultValue("true") boolean automatic,
        @DefaultValue("https://api.github.com/repos/stekhub/wardroom/releases/latest") @NotNull URI latestReleaseUrl,
        @DefaultValue("PT10S") @NotNull Duration timeout) {
}
