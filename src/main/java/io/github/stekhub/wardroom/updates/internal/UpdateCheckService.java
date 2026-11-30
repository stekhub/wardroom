package io.github.stekhub.wardroom.updates.internal;

import io.github.stekhub.wardroom.platform.FieldValidationException;
import io.github.stekhub.wardroom.settings.Settings;
import io.github.stekhub.wardroom.updates.internal.LatestReleaseClient.Answer;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * Knows whether a newer version of Wardroom is released (spec 025). The result of the last check is kept in memory;
 * after a restart, the hint returns with the first check.
 */
@Slf4j
@Service
@RequiredArgsConstructor
class UpdateCheckService {

    private final Settings settings;
    private final RunningVersion runningVersion;
    private final LatestReleaseClient latestReleaseClient;

    private volatile ReleaseVersion latestRelease;
    private boolean failureLogged;

    /**
     * Asks for the latest release, unless the setting is off or this is a development build. A failure is logged
     * once, until a check succeeds; the last known result stays.
     */
    synchronized void check() {
        Optional<ReleaseVersion> running = runningVersion.current();
        if (running.isEmpty() || !settings.updateCheckEnabled()) {
            return;
        }
        switch (latestReleaseClient.fetch(running.get())) {
            case Answer.Release release -> {
                failureLogged = false;
                latestRelease = release.version();
                if (release.version().isNewerThan(running.get())) {
                    log.info("Update check: Wardroom {} is available", release.version());
                } else {
                    log.debug("Update check: no newer version than {}", running.get());
                }
            }
            case Answer.NoRelease noRelease -> {
                failureLogged = false;
                latestRelease = null;
                log.debug("Update check: no release found");
            }
            case Answer.Failed failed -> {
                if (failureLogged) {
                    log.debug("Update check failed again: {}", failed.reason());
                } else {
                    failureLogged = true;
                    log.warn("Update check failed: {}. It is tried again tomorrow", failed.reason());
                }
            }
        }
    }

    /**
     * @return the newer version the owner should learn of: none when the setting is off, when no newer version is
     *         known, or when the owner dismissed it or a still newer one
     */
    Optional<ReleaseVersion> availableVersion() {
        ReleaseVersion latest = latestRelease;
        Optional<ReleaseVersion> running = runningVersion.current();
        if (latest == null || running.isEmpty() || !latest.isNewerThan(running.get())
                || !settings.updateCheckEnabled()) {
            return Optional.empty();
        }
        Optional<ReleaseVersion> dismissed = settings.dismissedUpdateVersion().flatMap(ReleaseVersion::parse);
        if (dismissed.isPresent() && !latest.isNewerThan(dismissed.get())) {
            return Optional.empty();
        }
        return Optional.of(latest);
    }

    /**
     * Hides the hint until a version newer than the given one is released.
     *
     * @throws FieldValidationException when the text is not a version
     */
    void dismiss(String version) {
        ReleaseVersion dismissed = ReleaseVersion.parse(version == null ? null : version.strip())
                .orElseThrow(() -> new FieldValidationException("version",
                        "The version must have the form 1.2.3."));
        settings.dismissUpdateVersion(dismissed.toString());
        log.info("The hint for Wardroom {} was dismissed", dismissed);
    }
}
