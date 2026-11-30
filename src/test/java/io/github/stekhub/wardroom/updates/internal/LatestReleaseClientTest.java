package io.github.stekhub.wardroom.updates.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.Headers;
import io.github.stekhub.wardroom.updates.internal.LatestReleaseClient.Answer;
import java.time.Duration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** The request for the latest release and its answers (spec 025), against a local test server. */
class LatestReleaseClientTest {

    private static final ReleaseVersion RUNNING = new ReleaseVersion(1, 0, 0);

    private final TestReleaseServer releaseServer = new TestReleaseServer();
    private final LatestReleaseClient client = new LatestReleaseClient(
            new UpdateCheckProperties(true, releaseServer.address(), Duration.ofMillis(500)));

    @AfterEach
    void stopServer() {
        releaseServer.close();
    }

    @Test
    void aValidReleaseGivesItsVersion() {
        releaseServer.answersWithRelease("v1.1.0");

        assertThat(client.fetch(RUNNING)).isEqualTo(new Answer.Release(new ReleaseVersion(1, 1, 0)));
    }

    @Test
    void theRequestNamesTheVersionOfWardroomAndNothingElse() {
        releaseServer.answersWithRelease("v1.1.0");

        client.fetch(RUNNING);

        assertThat(releaseServer.requestHeaders()).hasSize(1);
        Headers headers = releaseServer.requestHeaders().getFirst();
        assertThat(headers.getFirst("User-Agent")).isEqualTo("Wardroom/1.0.0");
        assertThat(headers.keySet()).as("no cookie, no token, nothing about the owner")
                .allSatisfy(name -> assertThat(name.toLowerCase()).isIn("user-agent", "accept", "accept-encoding", "host",
                        "connection", "content-length", "http2-settings", "upgrade"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "{\"tag_name\": \"v1.1.0-rc1\", \"prerelease\": true, \"draft\": false}",
        "{\"tag_name\": \"v1.1.0\", \"prerelease\": true, \"draft\": false}",
        "{\"tag_name\": \"v1.1.0\", \"prerelease\": false, \"draft\": true}"})
    void aPreReleaseOrADraftIsNotTheLatestRelease(String answer) {
        releaseServer.answers(200, answer);

        Answer result = client.fetch(RUNNING);

        // A pre-release with a tag of another form is a failed check; both keep it from being offered.
        assertThat(result).isNotInstanceOf(Answer.Release.class);
    }

    @Test
    void noReleaseAtAllIsNotAFailure() {
        releaseServer.answers(404, "{\"message\": \"Not Found\"}");

        assertThat(client.fetch(RUNNING)).isEqualTo(new Answer.NoRelease());
    }

    @ParameterizedTest
    @ValueSource(ints = {500, 403, 429, 301})
    void anotherStatusIsAFailedCheck(int status) {
        releaseServer.answers(status, "{\"tag_name\": \"v9.9.9\"}");

        assertThat(client.fetch(RUNNING)).isEqualTo(new Answer.Failed("the answer was HTTP " + status));
    }

    @Test
    void anAnswerThatTakesTooLongIsAFailedCheck() {
        releaseServer.answersWithRelease("v1.1.0");
        releaseServer.answersAfter(Duration.ofSeconds(3));

        assertThat(client.fetch(RUNNING)).isInstanceOfSatisfying(Answer.Failed.class,
                failed -> assertThat(failed.reason()).startsWith("no answer ("));
    }

    @Test
    void aServerThatIsNotThereIsAFailedCheck() {
        releaseServer.close();

        assertThat(client.fetch(RUNNING)).isInstanceOfSatisfying(Answer.Failed.class,
                failed -> assertThat(failed.reason()).startsWith("no answer ("));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "{\"tag_name\": \"1.1.0\"}",
        "{\"tag_name\": \"v1.1\"}",
        "{\"tag_name\": \"latest\"}",
        "{\"tag_name\": \"v1.1.0\\nINFO forged line\"}",
        "{\"tag_name\": 110}",
        "{\"tag_name\": null}",
        "{\"name\": \"v1.1.0\"}"})
    void aTagNameOfTheWrongFormIsAFailedCheck(String answer) {
        releaseServer.answers(200, answer);

        assertThat(client.fetch(RUNNING))
                .isEqualTo(new Answer.Failed("the answer names no version of the form v1.2.3"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"<html>Rate limit</html>", "not json", "[1, 2]", "\"v1.1.0\"", "{\"tag_name\": "})
    void anAnswerThatIsNotAJsonObjectIsAFailedCheck(String answer) {
        releaseServer.answers(200, answer);

        assertThat(client.fetch(RUNNING)).isEqualTo(new Answer.Failed("the answer could not be read"));
    }

    @Test
    void anEmptyAnswerIsAFailedCheck() {
        releaseServer.answers(200, "");

        assertThat(client.fetch(RUNNING)).isInstanceOf(Answer.Failed.class);
    }
}
