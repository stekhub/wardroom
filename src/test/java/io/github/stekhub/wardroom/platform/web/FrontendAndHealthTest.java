package io.github.stekhub.wardroom.platform.web;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.stekhub.wardroom.IntegrationTest;
import io.github.stekhub.wardroom.platform.web.FrontendConfiguration.FrontendResourceResolver;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

@IntegrationTest
class FrontendAndHealthTest {

    @Autowired
    MockMvcTester mvc;

    @Test
    void healthEndpointReportsUpWithoutDetails() {
        assertThat(mvc.get().uri("/actuator/health"))
                .hasStatusOk()
                .bodyJson()
                .isLenientlyEqualTo("{\"status\": \"UP\"}")
                .asString()
                .doesNotContain("components");
    }

    @Test
    void otherActuatorEndpointsAreNotExposed() {
        assertThat(mvc.get().uri("/actuator/env")).hasStatus(HttpStatus.NOT_FOUND);
        assertThat(mvc.get().uri("/actuator/info")).hasStatus(HttpStatus.NOT_FOUND);
    }

    /** These tests and the ones of the installable app need the built frontend, which the Maven build provides before the tests run. */
    @Test
    void rootServesTheFrontend() {
        assertThat(mvc.get().uri("/index.html"))
                .hasStatusOk()
                .hasContentTypeCompatibleWith(MediaType.TEXT_HTML)
                .bodyText()
                .contains("<div id=\"root\">");
    }

    @Test
    void frontendRouteServesTheFrontend() {
        assertThat(mvc.get().uri("/settings/server"))
                .hasStatusOk()
                .hasContentTypeCompatibleWith(MediaType.TEXT_HTML)
                .bodyText()
                .contains("<div id=\"root\">");
    }

    /** The system reads the manifest and the icons before the login, so they need no session (spec 017). */
    @Test
    void manifestOfTheInstallableAppIsServedWithoutASession() {
        assertThat(mvc.get().uri("/manifest.webmanifest"))
                .hasStatusOk()
                .hasContentTypeCompatibleWith(WebAppManifestController.MANIFEST_MEDIA_TYPE)
                .hasHeader("Cache-Control", "no-cache")
                .bodyJson()
                .extractingPath("$.icons[*].src")
                .asArray()
                .containsExactly("/icons/icon-192.png", "/icons/icon-512.png", "/icons/icon-maskable-512.png");
    }

    @ParameterizedTest
    @ValueSource(strings = {"/icons/icon-192.png", "/icons/icon-512.png", "/icons/icon-maskable-512.png",
        "/icons/apple-touch-icon.png"})
    void iconsOfTheInstallableAppAreServedWithoutASession(String icon) {
        assertThat(mvc.get().uri(icon)).hasStatusOk().hasContentTypeCompatibleWith(MediaType.IMAGE_PNG);
    }

    @Test
    void pageIsCheckedWithTheServerOnEveryLoad() {
        assertThat(mvc.get().uri("/index.html")).hasHeader("Cache-Control", "no-cache");
        assertThat(mvc.get().uri("/settings/server")).hasHeader("Cache-Control", "no-cache");
    }

    @Test
    void missingFileIsNotAnsweredWithTheFrontend() {
        assertThat(mvc.get().uri("/assets/missing.js")).hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void frontendRoutesAreToldApartFromBackendPathsAndFiles() {
        assertThat(FrontendResourceResolver.isFrontendRoute("settings/server")).isTrue();
        assertThat(FrontendResourceResolver.isFrontendRoute("groups/12/threads/345")).isTrue();
        assertThat(FrontendResourceResolver.isFrontendRoute("apiary")).isTrue();
        assertThat(FrontendResourceResolver.isFrontendRoute("api")).isFalse();
        assertThat(FrontendResourceResolver.isFrontendRoute("api/servers")).isFalse();
        assertThat(FrontendResourceResolver.isFrontendRoute("actuator/env")).isFalse();
        assertThat(FrontendResourceResolver.isFrontendRoute("v3/api-docs")).isFalse();
        assertThat(FrontendResourceResolver.isFrontendRoute("assets/missing.js")).isFalse();
    }
}
