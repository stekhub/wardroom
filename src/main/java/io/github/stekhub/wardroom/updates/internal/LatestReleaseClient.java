package io.github.stekhub.wardroom.updates.internal;

import java.io.IOException;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Asks for the latest release of the project (spec 025, "What the check sends"): one request with the version of
 * Wardroom in the {@code User-Agent} header and nothing else. The answer is untrusted; only the version is taken
 * from it, after the check of its form.
 */
@Component
class LatestReleaseClient {

    /** What a request brought. */
    sealed interface Answer {

        /** The latest release. */
        record Release(ReleaseVersion version) implements Answer {
        }

        /** There is no release, or the latest one is a pre-release or a draft. */
        record NoRelease() implements Answer {
        }

        /**
         * The check failed.
         *
         * @param reason why, in words of Wardroom; it holds no text of the answer
         */
        record Failed(String reason) implements Answer {
        }
    }

    /** A release is described in a few thousand bytes; more is not read. */
    private static final int MAX_ANSWER_BYTES = 1024 * 1024;

    private final UpdateCheckProperties updateCheckProperties;
    private final RestClient restClient;
    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    LatestReleaseClient(UpdateCheckProperties updateCheckProperties) {
        this.updateCheckProperties = updateCheckProperties;
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(updateCheckProperties.timeout()).build());
        requestFactory.setReadTimeout(updateCheckProperties.timeout());
        this.restClient = RestClient.builder().requestFactory(requestFactory).build();
    }

    /** @param runningVersion the version of this Wardroom, which the request names */
    Answer fetch(ReleaseVersion runningVersion) {
        try {
            return restClient.get()
                    .uri(updateCheckProperties.latestReleaseUrl())
                    .header(HttpHeaders.USER_AGENT, "Wardroom/" + runningVersion)
                    .header(HttpHeaders.ACCEPT, "application/vnd.github+json")
                    .exchange((request, response) -> {
                        int status = response.getStatusCode().value();
                        if (status == HttpStatus.NOT_FOUND.value()) {
                            return new Answer.NoRelease();
                        }
                        if (status != HttpStatus.OK.value()) {
                            return new Answer.Failed("the answer was HTTP " + status);
                        }
                        return read(response.getBody().readNBytes(MAX_ANSWER_BYTES));
                    });
        } catch (RestClientException e) {
            return new Answer.Failed(connectionFailure(e));
        }
    }

    private Answer read(byte[] answerBytes) throws IOException {
        JsonNode release;
        try {
            release = jsonMapper.readTree(new String(answerBytes, StandardCharsets.UTF_8));
        } catch (JacksonException e) {
            return new Answer.Failed("the answer could not be read");
        }
        if (release == null || !release.isObject()) {
            return new Answer.Failed("the answer could not be read");
        }
        JsonNode tagName = release.get("tag_name");
        Optional<ReleaseVersion> version = tagName != null && tagName.isString()
                ? ReleaseVersion.ofTag(tagName.stringValue())
                : Optional.empty();
        if (version.isEmpty()) {
            return new Answer.Failed("the answer names no version of the form v1.2.3");
        }
        // GitHub does not return these as the latest release; a server that does is not believed.
        if (release.path("prerelease").asBoolean(false) || release.path("draft").asBoolean(false)) {
            return new Answer.NoRelease();
        }
        return new Answer.Release(version.get());
    }

    /** The class of the cause says enough: no connection, a timeout, a certificate that is not trusted. */
    private static String connectionFailure(RestClientException failure) {
        Throwable cause = failure.getMostSpecificCause();
        return "no answer (" + cause.getClass().getSimpleName() + ")";
    }
}
