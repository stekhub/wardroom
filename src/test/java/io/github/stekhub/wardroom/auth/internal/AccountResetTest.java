package io.github.stekhub.wardroom.auth.internal;

import static io.github.stekhub.wardroom.jooq.Tables.RECOVERY_CODE;
import static io.github.stekhub.wardroom.jooq.Tables.SPRING_SESSION;
import static io.github.stekhub.wardroom.jooq.Tables.WARDROOM_USER;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.stekhub.wardroom.IntegrationTest;
import io.github.stekhub.wardroom.TestBrowser;
import io.github.stekhub.wardroom.TestInstallation;
import io.github.stekhub.wardroom.auth.AccountReset;
import org.jooq.DSLContext;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

/** "Reset account…" of the Windows app: the reset of ADR 0017 without a database tool (spec 026). */
@IntegrationTest
class AccountResetTest {

    @Autowired
    MockMvcTester mvc;

    @Autowired
    DSLContext database;

    @Autowired
    AccountReset accountReset;

    @Test
    void theResetDeletesTheAccountEndsTheSessionsAndOpensTheSetupAgain() {
        TestBrowser browser = TestInstallation.loggedInOwner(mvc, database);
        database.insertInto(RECOVERY_CODE).set(RECOVERY_CODE.CODE_HASH, "hash-of-a-code").execute();
        assertThat(browser.get("/api/about")).hasStatusOk();

        accountReset.resetAccount();

        assertThat(database.fetchCount(WARDROOM_USER)).isZero();
        assertThat(database.fetchCount(SPRING_SESSION)).isZero();
        assertThat(database.fetchCount(RECOVERY_CODE)).isZero();
        assertThat(browser.get("/api/about")).as("the old session is gone").hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(new TestBrowser(mvc).post("/api/auth/setup",
                TestBrowser.json("username", "new-owner", "password", "another long password")))
                .as("a new account can be created").hasStatus(HttpStatus.CREATED);
    }

    @Test
    void withoutAnAccountTheResetDoesNothing() {
        TestInstallation.loggedInOwner(mvc, database);
        accountReset.resetAccount();

        accountReset.resetAccount();

        assertThat(database.fetchCount(WARDROOM_USER)).isZero();
    }
}
