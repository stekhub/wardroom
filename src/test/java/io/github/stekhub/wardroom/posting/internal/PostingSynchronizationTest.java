package io.github.stekhub.wardroom.posting.internal;

import static io.github.stekhub.wardroom.jooq.Tables.NEWSGROUP;
import static io.github.stekhub.wardroom.jooq.Tables.SUBSCRIPTION;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.github.stekhub.wardroom.IntegrationTest;
import io.github.stekhub.wardroom.TestBrowser;
import io.github.stekhub.wardroom.TestInstallation;
import io.github.stekhub.wardroom.nntp.mock.MockNntpServer;
import io.github.stekhub.wardroom.nntp.mock.MockReply;
import java.io.IOException;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jooq.DSLContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import tools.jackson.databind.json.JsonMapper;

/**
 * After a post, the groups it went to are synchronized without a request of the owner (spec 024, "After sending"),
 * as in a running installation. The other integration tests switch this off.
 */
@IntegrationTest
@TestPropertySource(properties = "wardroom.synchronization.automatic=true")
class PostingSynchronizationTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Duration TIMEOUT = Duration.ofSeconds(10);

    @Autowired
    MockMvcTester mvc;

    @Autowired
    DSLContext database;

    TestBrowser browser;
    MockNntpServer mockServer;
    long serverId;

    @BeforeEach
    void startWithServerAndIdentity() throws IOException {
        browser = TestInstallation.loggedInOwner(mvc, database);
        mockServer = MockNntpServer.start();
        mockServer.on("CAPABILITIES").reply(MockReply.fixture("capabilities-reader.txt"));
        mockServer.on("LIST OVERVIEW.FMT").reply("215 Order of fields in overview database.", "Subject:", "From:",
                "Date:", "Message-ID:", "References:", ":bytes", ":lines", "Xref:full", ".");
        mockServer.on("POST").reply(MockReply.article("340 Send the article", "240 Article received OK"));
        serverId = TestInstallation.addServer(browser, mockServer, 2);
        Map<String, Object> identity = new LinkedHashMap<>();
        identity.put("name", "Jane Doe");
        identity.put("email", "jane@news.example.org");
        identity.put("signature", null);
        assertThat(browser.put("/api/servers/" + serverId + "/identity", JSON.writeValueAsString(identity)))
                .hasStatusOk();
    }

    @AfterEach
    void removeServer() throws IOException {
        assertThat(browser.delete("/api/servers/" + serverId)).hasStatus(HttpStatus.NO_CONTENT);
        mockServer.close();
    }

    @Test
    void everySubscribedGroupOfThePostIsSynchronizedAndNoOther() {
        int talkGroupId = subscribedGroup("example.talk");
        int otherGroupId = subscribedGroup("example.other");
        int idleGroupId = subscribedGroup("example.idle");
        group("example.unread");
        // Empty groups: a synchronization has nothing to fetch and ends at once.
        mockServer.on("GROUP example.talk").reply("211 0 0 0 example.talk");
        mockServer.on("GROUP example.other").reply("211 0 0 0 example.other");
        Map<String, Object> draft = new LinkedHashMap<>();
        draft.put("parentId", null);
        draft.put("newsgroups", List.of("example.talk", "example.unread", "example.other"));
        draft.put("followupTo", null);
        draft.put("subject", "Hello");
        draft.put("body", "Text");
        draft.put("includeSignature", false);
        draft.put("messageId", null);

        assertThat(browser.post("/api/groups/" + talkGroupId + "/articles", JSON.writeValueAsString(draft)))
                .hasStatus(HttpStatus.CREATED);

        await().atMost(TIMEOUT).until(() -> lastSyncedAt(talkGroupId) != null && lastSyncedAt(otherGroupId) != null);
        assertThat(mockServer.commands()).contains("GROUP example.talk", "GROUP example.other")
                .doesNotContain("GROUP example.unread", "GROUP example.idle");
        assertThat(lastSyncedAt(idleGroupId)).isNull();
    }

    private Long lastSyncedAt(int groupId) {
        return database.select(NEWSGROUP.LAST_SYNCED_AT).from(NEWSGROUP).where(NEWSGROUP.ID.eq(groupId))
                .fetchSingle().value1();
    }

    private int subscribedGroup(String name) {
        int groupId = group(name);
        database.insertInto(SUBSCRIPTION).set(SUBSCRIPTION.NEWSGROUP_ID, groupId).execute();
        return groupId;
    }

    private int group(String name) {
        return database.insertInto(NEWSGROUP)
                .set(NEWSGROUP.SERVER_ID, (int) serverId)
                .set(NEWSGROUP.NAME, name)
                .set(NEWSGROUP.POSTING_STATUS, "ALLOWED")
                .set(NEWSGROUP.LOW_WATERMARK, 0L)
                .set(NEWSGROUP.HIGH_WATERMARK, 0L)
                .returning(NEWSGROUP.ID)
                .fetchSingle().getId();
    }
}
