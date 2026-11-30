package io.github.stekhub.wardroom.updates.internal;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** The version comparison of spec 025. */
class ReleaseVersionTest {

    @ParameterizedTest
    @CsvSource({
        "2.0.0,  1.9.9",
        "1.1.0,  1.0.9",
        "1.0.1,  1.0.0",
        "1.10.0, 1.9.0",
        "1.0.10, 1.0.9"})
    void aHigherMajorMinorOrPatchIsNewer(String newer, String older) {
        assertThat(version(newer).isNewerThan(version(older))).isTrue();
        assertThat(version(older).isNewerThan(version(newer))).isFalse();
    }

    @Test
    void anEqualVersionIsNotNewer() {
        assertThat(version("1.2.3").isNewerThan(version("1.2.3"))).isFalse();
        assertThat(version("1.2.3")).isEqualByComparingTo(version("1.2.3"));
    }

    @Test
    void aVersionIsWrittenAsItWasRead() {
        assertThat(version("1.20.3")).hasToString("1.20.3");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "1", "1.2", "1.2.3.4", "1.2.3-SNAPSHOT", "1.2.3-rc1", "v1.2.3", "1.2.x", " 1.2.3",
        "1.2.3\n", "-1.2.3", "1.2.99999999999"})
    void anythingElseThanThreeNumbersIsNotAReleaseVersion(String text) {
        assertThat(ReleaseVersion.parse(text)).isEmpty();
    }

    @Test
    void noTextIsNotAReleaseVersion() {
        assertThat(ReleaseVersion.parse(null)).isEmpty();
        assertThat(ReleaseVersion.ofTag(null)).isEmpty();
    }

    @Test
    void aTagIsAVersionWithTheLetterVInFront() {
        assertThat(ReleaseVersion.ofTag("v1.2.3")).contains(new ReleaseVersion(1, 2, 3));
    }

    @ParameterizedTest
    @ValueSource(strings = {"1.2.3", "V1.2.3", "v1.2", "release-1.2.3", "v1.2.3-rc1", "vv1.2.3", ""})
    void aTagOfAnotherFormIsNotAVersion(String tagName) {
        assertThat(ReleaseVersion.ofTag(tagName)).isEmpty();
    }

    private static ReleaseVersion version(String text) {
        return ReleaseVersion.parse(text).orElseThrow();
    }
}
