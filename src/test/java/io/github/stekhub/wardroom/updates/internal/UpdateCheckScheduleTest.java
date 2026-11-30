package io.github.stekhub.wardroom.updates.internal;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.stekhub.wardroom.settings.CacheSettings;
import io.github.stekhub.wardroom.settings.Settings;
import io.github.stekhub.wardroom.settings.SynchronizationSettings;
import java.net.URI;
import java.time.Duration;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** When a check is due (spec 025): 5 minutes after the start, then every 24 hours, and not while it is off. */
class UpdateCheckScheduleTest {

    private static final long MINUTE = Duration.ofMinutes(1).toMillis();
    private static final long DAY = Duration.ofHours(24).toMillis();

    private final SwitchableSettings settings = new SwitchableSettings();
    private final long start = System.currentTimeMillis();
    private final UpdateCheckSchedule schedule = new UpdateCheckSchedule(
            new UpdateCheckProperties(true, URI.create("http://localhost:1/"), Duration.ofSeconds(1)), settings, null);

    @Test
    void theFirstCheckIsDueFiveMinutesAfterTheStart() {
        assertThat(schedule.isDue(start + MINUTE)).isFalse();
        assertThat(schedule.isDue(start + 4 * MINUTE)).isFalse();
        assertThat(schedule.isDue(start + 6 * MINUTE)).isTrue();
    }

    @Test
    void theNextCheckIsDueADayLater() {
        long firstCheck = start + 6 * MINUTE;
        assertThat(schedule.isDue(firstCheck)).isTrue();

        assertThat(schedule.isDue(firstCheck + MINUTE)).isFalse();
        assertThat(schedule.isDue(firstCheck + DAY - MINUTE)).isFalse();
        assertThat(schedule.isDue(firstCheck + DAY)).isTrue();
        assertThat(schedule.isDue(firstCheck + DAY + MINUTE)).isFalse();
    }

    @Test
    void nothingIsDueWhileTheSettingIsOff() {
        settings.updateCheckEnabled = false;

        assertThat(schedule.isDue(start + 6 * MINUTE)).isFalse();
        assertThat(schedule.isDue(start + 3 * DAY)).isFalse();
    }

    @Test
    void switchingTheSettingOnMakesACheckDueAtOnce() {
        long firstCheck = start + 6 * MINUTE;
        assertThat(schedule.isDue(firstCheck)).isTrue();
        settings.updateCheckEnabled = false;
        assertThat(schedule.isDue(firstCheck + MINUTE)).isFalse();

        settings.updateCheckEnabled = true;

        assertThat(schedule.isDue(firstCheck + 2 * MINUTE)).isTrue();
        assertThat(schedule.isDue(firstCheck + 3 * MINUTE)).isFalse();
    }

    @Test
    void switchingTheSettingOnRightAfterTheStartStillWaitsTheFiveMinutes() {
        settings.updateCheckEnabled = false;
        assertThat(schedule.isDue(start + MINUTE)).isFalse();

        settings.updateCheckEnabled = true;

        assertThat(schedule.isDue(start + 2 * MINUTE)).isFalse();
        assertThat(schedule.isDue(start + 6 * MINUTE)).isTrue();
    }

    /** Settings of which only the update check matters here. */
    private static final class SwitchableSettings implements Settings {

        boolean updateCheckEnabled = true;

        @Override
        public SynchronizationSettings synchronization() {
            return SynchronizationSettings.DEFAULTS;
        }

        @Override
        public CacheSettings cache() {
            return CacheSettings.DEFAULTS;
        }

        @Override
        public boolean hideBinaryGroups() {
            return true;
        }

        @Override
        public boolean updateCheckEnabled() {
            return updateCheckEnabled;
        }

        @Override
        public Optional<String> dismissedUpdateVersion() {
            return Optional.empty();
        }

        @Override
        public void dismissUpdateVersion(String version) {
            throw new UnsupportedOperationException();
        }
    }
}
