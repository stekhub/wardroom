package io.github.stekhub.wardroom.updates.internal;

import io.github.stekhub.wardroom.settings.Settings;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicBoolean;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Asks for the latest release 5 minutes after the start and then every 24 hours (spec 025). The delay at the start
 * keeps a Wardroom that restarts again and again from sending a request each time.
 *
 * <ul>
 * <li>While the setting is off, nothing is asked. When it is switched on, the next check is due at once, but not
 * before the 5 minutes after the start have passed.</li>
 * <li>A failed check is not repeated before the next day.</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
class UpdateCheckSchedule {

    static final Duration DELAY_AFTER_START = Duration.ofMinutes(5);
    static final Duration INTERVAL = Duration.ofHours(24);

    private final UpdateCheckProperties updateCheckProperties;
    private final Settings settings;
    private final UpdateCheckService updateCheckService;

    private final AtomicBoolean checkInProgress = new AtomicBoolean();
    private final long startedAt = System.currentTimeMillis();
    private long nextCheckAt = startedAt + DELAY_AFTER_START.toMillis();
    private boolean enabledAtLastLook = true;

    @Scheduled(initialDelayString = "PT1M", fixedDelayString = "PT1M")
    void everyMinute() {
        if (updateCheckProperties.automatic() && isDue(System.currentTimeMillis())) {
            startCheck();
        }
    }

    /**
     * @param now the current time in milliseconds
     * @return whether a check is due now; when it is, the next one is due in 24 hours
     */
    synchronized boolean isDue(long now) {
        boolean enabled = settings.updateCheckEnabled();
        if (enabled && !enabledAtLastLook) {
            nextCheckAt = Math.max(now, startedAt + DELAY_AFTER_START.toMillis());
        }
        enabledAtLastLook = enabled;
        if (!enabled || now < nextCheckAt) {
            return false;
        }
        nextCheckAt = now + INTERVAL.toMillis();
        return true;
    }

    /** The request waits up to 20 seconds for GitHub, so it does not run on the thread of the scheduler. */
    private void startCheck() {
        if (!checkInProgress.compareAndSet(false, true)) {
            return;
        }
        Thread.ofVirtual().name("update-check").start(() -> {
            try {
                updateCheckService.check();
            } catch (RuntimeException e) {
                log.error("The update check failed unexpectedly", e);
            } finally {
                checkInProgress.set(false);
            }
        });
    }
}
