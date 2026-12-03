package io.github.stekhub.wardroom.windows.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;

import io.github.stekhub.wardroom.IntegrationTest;
import io.github.stekhub.wardroom.platform.KeyProtector;
import io.github.stekhub.wardroom.platform.TestKeyProtector;
import io.github.stekhub.wardroom.platform.WardroomProperties;
import java.net.URI;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

/**
 * The desktop mode inside the application (ADR 0036, ADR 0037). The test also runs on other systems: it names Windows
 * as the system and puts its own protection in the place of the one of Windows.
 */
@IntegrationTest
@TestPropertySource(properties = {"wardroom.windows-app=true", "os.name=Windows 11"})
@Import(WindowsAppModeTest.ProtectionOfTheTest.class)
class WindowsAppModeTest {

    /** The port of a request in these tests. */
    private static final String OWN_HOST = "127.0.0.1:80";

    private static final List<URI> OPENED_LINKS = new CopyOnWriteArrayList<>();

    @Autowired
    MockMvcTester mvc;

    @Autowired
    WardroomProperties properties;

    @TestConfiguration(proxyBeanMethods = false)
    static class ProtectionOfTheTest {

        @Bean
        @Primary
        KeyProtector testKeyProtector() {
            return new TestKeyProtector();
        }

        /** Remembers the addresses instead of opening a browser. */
        @Bean
        @Primary
        LinkOpener testLinkOpener() {
            return OPENED_LINKS::add;
        }
    }

    @Test
    void aRequestForAnotherHostIsRefusedBeforeItReachesTheApplication() {
        assertThat(mvc.get().uri("/api/auth/setup").header("Host", "attacker.example:80")).hasStatus(421);
        assertThat(mvc.post().uri("/api/auth/login").header("Host", "attacker.example")).hasStatus(421);
        assertThat(mvc.get().uri("/").header("Host", "127.0.0.1:8119")).as("another port").hasStatus(421);
        assertThat(mvc.get().uri("/")).as("no host at all").hasStatus(421);
    }

    @Test
    void aRequestForTheOwnAddressIsAnswered() {
        assertThat(mvc.get().uri("/api/auth/setup").header("Host", OWN_HOST)).hasStatusOk();
        assertThat(mvc.get().uri("/api/auth/setup").header("Host", "localhost:80")).hasStatusOk();
    }

    @Test
    void theLoginStays() {
        assertThat(mvc.get().uri("/api/about").header("Host", OWN_HOST)).hasStatus(401);
    }

    @Test
    void aboutReportsTheWindowsApp() {
        assertThat(mvc.get().uri("/api/about").header("Host", OWN_HOST).with(user("owner"))).hasStatusOk()
                .bodyJson().extractingPath("$.windowsApp").isEqualTo(true);
    }

    @Test
    void theApplicationSaysThatItIsWardroomAndHasStarted() {
        assertThat(mvc.get().uri(StartPage.STATUS_PATH).header("Host", OWN_HOST)).hasStatusOk()
                .bodyText().contains(RunningInstance.MARK).contains("RUNNING");
    }

    @Test
    void aLinkIsOpenedInTheDefaultBrowser() {
        OPENED_LINKS.clear();

        assertThat(openLink("{\"url\": \"https://example.org/a?b=c\"}").with(user("owner")).with(csrf()))
                .hasStatus(204);

        assertThat(OPENED_LINKS).containsExactly(URI.create("https://example.org/a?b=c"));
    }

    @Test
    void onlyAnHttpOrHttpsAddressIsOpened() {
        OPENED_LINKS.clear();

        for (String address : List.of("file:///C:/Windows/System32/calc.exe", "C:/Windows/System32/calc.exe",
                "ms-settings:privacy", "https://")) {
            assertThat(openLink("{\"url\": \"" + address + "\"}").with(user("owner")).with(csrf()))
                    .as(address).hasStatus(400);
        }
        assertThat(openLink("{}").with(user("owner")).with(csrf())).hasStatus(400);

        assertThat(OPENED_LINKS).isEmpty();
    }

    @Test
    void openingALinkNeedsTheLoginAndTheCsrfToken() {
        OPENED_LINKS.clear();

        assertThat(openLink("{\"url\": \"https://example.org/\"}").with(csrf())).hasStatus(401);
        assertThat(openLink("{\"url\": \"https://example.org/\"}").with(user("owner"))).hasStatus(403);

        assertThat(OPENED_LINKS).isEmpty();
    }

    private MockMvcTester.MockMvcRequestBuilder openLink(String body) {
        return mvc.post().uri("/api/windows-app/open-link").header("Host", OWN_HOST)
                .contentType(MediaType.APPLICATION_JSON).content(body);
    }

    @Test
    void theKeyIsStoredProtectedAndNotAsAKeyFile() {
        assertThat(properties.dataDir().resolve("credentials.dpapi")).exists();
        assertThat(properties.dataDir().resolve("credentials.key")).doesNotExist();
    }
}
