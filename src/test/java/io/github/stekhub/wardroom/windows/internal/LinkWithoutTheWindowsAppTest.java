package io.github.stekhub.wardroom.windows.internal;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.stekhub.wardroom.IntegrationTest;
import io.github.stekhub.wardroom.TestBrowser;
import io.github.stekhub.wardroom.TestInstallation;
import org.jooq.DSLContext;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

/** Outside the desktop mode, as in the container, Wardroom opens nothing on the machine it runs on. */
@IntegrationTest
class LinkWithoutTheWindowsAppTest {

    @Autowired
    MockMvcTester mvc;

    @Autowired
    DSLContext database;

    @Test
    void openingALinkIsNotOffered() {
        TestBrowser browser = TestInstallation.loggedInOwner(mvc, database);

        assertThat(browser.post("/api/windows-app/open-link", "{\"url\": \"https://example.org/\"}"))
                .hasStatus(HttpStatus.NOT_FOUND);
    }
}
