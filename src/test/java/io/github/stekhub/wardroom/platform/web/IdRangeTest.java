package io.github.stekhub.wardroom.platform.web;

import static io.github.stekhub.wardroom.jooq.Tables.IGNORE_RULE;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.stekhub.wardroom.IntegrationTest;
import io.github.stekhub.wardroom.TestBrowser;
import io.github.stekhub.wardroom.TestInstallation;
import java.util.Map;
import org.jooq.DSLContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

/**
 * An ID that no row can have names nothing. Without the check, it would be narrowed to 32 bits where the database
 * is asked, and {@code 4294967297} would be read as {@code 1}.
 */
@IntegrationTest
class IdRangeTest {

    /** 2 to the power of 32, plus 1: narrowed to 32 bits, it is 1. */
    private static final long READ_AS_ONE = 4_294_967_297L;

    @Autowired
    MockMvcTester mvc;

    @Autowired
    DSLContext database;

    TestBrowser browser;

    @BeforeEach
    void startWithOwner() {
        browser = TestInstallation.loggedInOwner(mvc, database);
    }

    @ParameterizedTest
    @ValueSource(strings = {"4294967297", "2147483648", "-4294967295", "99999999999999999999999999"})
    void anIdInAnAddressThatNoRowCanHaveIsNotFound(String id) {
        assertThat(browser.get("/api/groups/" + id + "/threads"))
                .hasStatus(HttpStatus.NOT_FOUND)
                .hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
                .bodyJson().extractingPath("$.detail").isEqualTo("Nothing has this ID.");
    }

    @Test
    void anIdInAQueryParameterIsLeftToItsHandler() {
        assertThat(browser.get("/api/search", Map.of("q", "word", "groupId", String.valueOf(READ_AS_ONE))))
                .hasStatus(HttpStatus.BAD_REQUEST)
                .bodyJson().extractingPath("$.errors[0].field").isEqualTo("groupId");
    }

    @Test
    void anIdInTheRangeIsLeftToItsHandler() {
        assertThat(browser.get("/api/search", Map.of("q", "word"))).hasStatusOk();
        assertThat(browser.get("/api/groups/2147483647/threads")).hasStatus(HttpStatus.NOT_FOUND)
                .bodyJson().extractingPath("$.detail").isNotEqualTo("Nothing has this ID.");
    }

    @Test
    void anIgnoreRuleIsNotRemovedThroughAnIdThatIsReadAsItsOwn() {
        database.insertInto(IGNORE_RULE, IGNORE_RULE.ID, IGNORE_RULE.KIND, IGNORE_RULE.VALUE, IGNORE_RULE.LABEL,
                        IGNORE_RULE.CREATED_AT)
                .values(1, "GROUP", "example.noise", "example.noise", 1L)
                .execute();

        assertThat(browser.delete("/api/ignore-rules/" + READ_AS_ONE)).hasStatus(HttpStatus.NOT_FOUND);

        assertThat(database.fetchCount(IGNORE_RULE)).isEqualTo(1);
    }

    @Test
    void anIdInARequestBodyThatNoRowCanHaveIsRejected() {
        assertThat(browser.post("/api/ignore-rules", "{\"kind\": \"GROUP\", \"groupId\": " + READ_AS_ONE + "}"))
                .hasStatus(HttpStatus.BAD_REQUEST)
                .bodyJson().extractingPath("$.errors[0].field").isEqualTo("groupId");
    }
}
