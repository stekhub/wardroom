package io.github.stekhub.wardroom.updates.internal;

import static io.github.stekhub.wardroom.jooq.Tables.APP_SETTING;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.stekhub.wardroom.IntegrationTest;
import io.github.stekhub.wardroom.TestBrowser;
import io.github.stekhub.wardroom.TestInstallation;
import java.util.Optional;
import org.jooq.DSLContext;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

/**
 * The update hint of spec 025, against the whole application. A local test server stands in for GitHub, and the
 * test sets the version that is running.
 */
@IntegrationTest
@Import(UpdateTest.ChosenRunningVersion.class)
@ExtendWith(OutputCaptureExtension.class)
class UpdateTest {

    private static final String NOTHING_AVAILABLE = "{\"availableVersion\": null, \"releaseNotesUrl\": null}";
    private static final String SETTINGS = "{\"syncIntervalMinutes\": 15, \"initialDepth\": 500,"
            + " \"groupListIntervalHours\": 24, \"cacheLimitEnabled\": true, \"maxCacheSizeGb\": 5,"
            + " \"hideBinaryGroups\": true, \"updateCheckEnabled\": %s}";

    private static final TestReleaseServer RELEASE_SERVER = new TestReleaseServer();

    @Autowired
    MockMvcTester mvc;

    @Autowired
    DSLContext database;

    @Autowired
    UpdateCheckService updateCheckService;

    @Autowired
    ChosenRunningVersion runningVersion;

    TestBrowser browser;

    @DynamicPropertySource
    static void releaseServerAddress(DynamicPropertyRegistry registry) {
        registry.add("wardroom.update-check.latest-release-url", RELEASE_SERVER::address);
        registry.add("wardroom.update-check.timeout", () -> "PT0.5S");
    }

    @AfterAll
    static void stopServer() {
        RELEASE_SERVER.close();
    }

    @BeforeEach
    void startWithOwnerAndNoKnownRelease() {
        browser = TestInstallation.loggedInOwner(mvc, database);
        runningVersion.version = Optional.of(new ReleaseVersion(1, 0, 0));
        // A check that finds no release forgets what an earlier test left in memory.
        RELEASE_SERVER.answers(404, "");
        updateCheckService.check();
        RELEASE_SERVER.requestHeaders().clear();
    }

    @Test
    void endpointsNeedASessionAndTheCsrfToken() {
        assertThat(new TestBrowser(mvc).get("/api/update")).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(new TestBrowser(mvc).post("/api/update/dismiss", TestBrowser.json("version", "1.1.0")))
                .hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(browser.withoutCsrfToken().post("/api/update/dismiss", TestBrowser.json("version", "1.1.0")))
                .hasStatus(HttpStatus.FORBIDDEN);
    }

    @Test
    void nothingIsAvailableBeforeACheckFoundSomething() {
        assertThat(browser.get("/api/update")).hasStatusOk().bodyJson().isStrictlyEqualTo(NOTHING_AVAILABLE);
    }

    @Test
    void aNewerReleaseIsAvailableWithALinkThatWardroomBuilt() {
        RELEASE_SERVER.answersWithRelease("v1.1.0");

        updateCheckService.check();

        assertThat(browser.get("/api/update")).hasStatusOk().bodyJson().isStrictlyEqualTo(
                "{\"availableVersion\": \"1.1.0\","
                        + " \"releaseNotesUrl\": \"https://github.com/stekhub/wardroom/releases/tag/v1.1.0\"}");
    }

    @ParameterizedTest
    @ValueSource(strings = {"v1.0.0", "v0.12.0"})
    void theRunningVersionOrAnOlderOneIsNotAvailable(String tagName) {
        RELEASE_SERVER.answersWithRelease(tagName);

        updateCheckService.check();

        assertThat(browser.get("/api/update")).hasStatusOk().bodyJson().isStrictlyEqualTo(NOTHING_AVAILABLE);
    }

    @Test
    void aDevelopmentBuildDoesNotCheck() {
        runningVersion.version = Optional.empty();
        RELEASE_SERVER.answersWithRelease("v1.1.0");

        updateCheckService.check();

        assertThat(RELEASE_SERVER.requestHeaders()).isEmpty();
        assertThat(browser.get("/api/update")).hasStatusOk().bodyJson().isStrictlyEqualTo(NOTHING_AVAILABLE);
    }

    @Test
    void aDismissedVersionIsHiddenUntilAStillNewerOneIsReleased() {
        RELEASE_SERVER.answersWithRelease("v1.1.0");
        updateCheckService.check();

        assertThat(browser.post("/api/update/dismiss", TestBrowser.json("version", "1.1.0")))
                .hasStatus(HttpStatus.NO_CONTENT);

        assertThat(browser.get("/api/update")).hasStatusOk().bodyJson().isStrictlyEqualTo(NOTHING_AVAILABLE);
        assertThat(database.select(APP_SETTING.VALUE).from(APP_SETTING)
                .where(APP_SETTING.KEY.eq("update.dismissed_version")).fetchOne(APP_SETTING.VALUE))
                .isEqualTo("1.1.0");

        RELEASE_SERVER.answersWithRelease("v1.1.1");
        updateCheckService.check();

        assertThat(browser.get("/api/update")).hasStatusOk().bodyJson()
                .extractingPath("$.availableVersion").isEqualTo("1.1.1");
    }

    @Test
    void theDismissalAppliesInEveryBrowser() {
        RELEASE_SERVER.answersWithRelease("v1.1.0");
        updateCheckService.check();
        assertThat(browser.post("/api/update/dismiss", TestBrowser.json("version", "1.1.0")))
                .hasStatus(HttpStatus.NO_CONTENT);

        TestBrowser secondBrowser = new TestBrowser(mvc);
        assertThat(secondBrowser.post("/api/auth/login",
                TestBrowser.json("username", "owner", "password", "correct horse battery")))
                .hasStatus(HttpStatus.NO_CONTENT);

        assertThat(secondBrowser.get("/api/update")).hasStatusOk().bodyJson().isStrictlyEqualTo(NOTHING_AVAILABLE);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "1.1", "v1.1.0", "1.1.0-rc1", "latest", "1.1.0\\nforged"})
    void dismissingSomethingThatIsNotAVersionIsRejected(String version) {
        assertThat(browser.post("/api/update/dismiss", "{\"version\": \"" + version + "\"}"))
                .hasStatus(HttpStatus.BAD_REQUEST)
                .bodyJson().extractingPath("$.errors[0].field").isEqualTo("version");
        assertThat(browser.post("/api/update/dismiss", "{}")).hasStatus(HttpStatus.BAD_REQUEST);

        assertThat(database.fetchCount(APP_SETTING, APP_SETTING.KEY.eq("update.dismissed_version"))).isZero();
    }

    @Test
    void theSettingIsStoredAndIsOnByDefault() {
        assertThat(browser.get("/api/settings")).hasStatusOk().bodyJson()
                .extractingPath("$.updateCheckEnabled").isEqualTo(true);

        assertThat(browser.put("/api/settings", SETTINGS.formatted(false))).hasStatusOk().bodyJson()
                .extractingPath("$.updateCheckEnabled").isEqualTo(false);

        assertThat(browser.get("/api/settings")).hasStatusOk().bodyJson()
                .extractingPath("$.updateCheckEnabled").isEqualTo(false);
        assertThat(database.select(APP_SETTING.VALUE).from(APP_SETTING)
                .where(APP_SETTING.KEY.eq("update.check_enabled")).fetchOne(APP_SETTING.VALUE)).isEqualTo("false");
        assertThat(browser.put("/api/settings", SETTINGS.formatted("null"))).hasStatus(HttpStatus.BAD_REQUEST)
                .bodyJson().extractingPath("$.errors[0].field").isEqualTo("updateCheckEnabled");
    }

    @Test
    void switchingTheSettingOffHidesTheHintAndStopsTheChecks() {
        RELEASE_SERVER.answersWithRelease("v1.1.0");
        updateCheckService.check();
        RELEASE_SERVER.requestHeaders().clear();

        assertThat(browser.put("/api/settings", SETTINGS.formatted(false))).hasStatusOk();

        assertThat(browser.get("/api/update")).hasStatusOk().bodyJson().isStrictlyEqualTo(NOTHING_AVAILABLE);
        updateCheckService.check();
        assertThat(RELEASE_SERVER.requestHeaders()).isEmpty();

        assertThat(browser.put("/api/settings", SETTINGS.formatted(true))).hasStatusOk();
        updateCheckService.check();
        assertThat(RELEASE_SERVER.requestHeaders()).hasSize(1);
        assertThat(browser.get("/api/update")).hasStatusOk().bodyJson()
                .extractingPath("$.availableVersion").isEqualTo("1.1.0");
    }

    @Test
    void aFailedCheckKeepsTheLastKnownResult() {
        RELEASE_SERVER.answersWithRelease("v1.1.0");
        updateCheckService.check();

        RELEASE_SERVER.answers(500, "");
        updateCheckService.check();

        assertThat(browser.get("/api/update")).hasStatusOk().bodyJson()
                .extractingPath("$.availableVersion").isEqualTo("1.1.0");
    }

    @Test
    void failuresAreLoggedOnceUntilACheckSucceeds(CapturedOutput output) {
        RELEASE_SERVER.answers(500, "");
        updateCheckService.check();
        updateCheckService.check();
        RELEASE_SERVER.answers(200, "{\"tag_name\": \"v1.1.0\\nINFO forged line\"}");
        updateCheckService.check();

        assertThat(failureLines(output)).hasSize(1).first().asString()
                .contains("WARN").contains("the answer was HTTP 500");
        assertThat(output.getOut()).doesNotContain("forged line");

        RELEASE_SERVER.answersWithRelease("v1.0.0");
        updateCheckService.check();
        RELEASE_SERVER.answers(500, "");
        updateCheckService.check();

        assertThat(failureLines(output)).hasSize(2);
    }

    @Test
    void noReleaseAtAllIsNotLoggedAsAFailure(CapturedOutput output) {
        RELEASE_SERVER.answers(404, "");

        updateCheckService.check();

        assertThat(failureLines(output)).isEmpty();
    }

    private static java.util.List<String> failureLines(CapturedOutput output) {
        return output.getOut().lines().filter(line -> line.contains("Update check failed")).toList();
    }

    /** Stands in for the version of the build, which is a development version while the tests run. */
    @TestComponent
    @Primary
    static class ChosenRunningVersion implements RunningVersion {

        volatile Optional<ReleaseVersion> version = Optional.of(new ReleaseVersion(1, 0, 0));

        @Override
        public Optional<ReleaseVersion> current() {
            return version;
        }
    }
}
