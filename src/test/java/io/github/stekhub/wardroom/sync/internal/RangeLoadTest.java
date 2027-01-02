package io.github.stekhub.wardroom.sync.internal;

import static io.github.stekhub.wardroom.jooq.Tables.ARTICLE;
import static io.github.stekhub.wardroom.jooq.Tables.ARTICLE_LOCATION;
import static io.github.stekhub.wardroom.jooq.Tables.NNTP_SERVER;
import static io.github.stekhub.wardroom.jooq.Tables.SYNCED_RANGE;
import static io.github.stekhub.wardroom.sync.internal.SynchronizationTestSupport.TIMEOUT;
import static io.github.stekhub.wardroom.sync.internal.SynchronizationTestSupport.datedOverview;
import static io.github.stekhub.wardroom.sync.internal.SynchronizationTestSupport.overview;
import static io.github.stekhub.wardroom.sync.internal.SynchronizationTestSupport.overviews;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.github.stekhub.wardroom.TestReadState;
import io.github.stekhub.wardroom.IntegrationTest;
import io.github.stekhub.wardroom.TestBrowser;
import io.github.stekhub.wardroom.TestInstallation;
import io.github.stekhub.wardroom.nntp.mock.MockNntpServer;
import io.github.stekhub.wardroom.nntp.mock.MockReply;
import java.io.IOException;
import java.time.Duration;
import java.util.List;
import org.jooq.DSLContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;

/**
 * "Load older" and jump to date of spec 005, against the whole application, a real SQLite database and
 * the mock NNTP server.
 *
 * <p>The group of these tests has the article numbers 1 to 1,000. With a depth of 50, its first synchronization
 * stores the range 951 to 1,000. The article with the number n is from day n.
 */
@IntegrationTest
@Import(SynchronizationTestSupport.ShortTimeouts.class)
class RangeLoadTest {

    private static final long DAY_MILLIS = Duration.ofDays(1).toMillis();

    @Autowired
    MockMvcTester mvc;

    @Autowired
    DSLContext database;

    @Autowired
    SynchronizationSchedule synchronizationSchedule;

    TestBrowser browser;
    MockNntpServer mockServer;
    long serverId;
    SynchronizationTestSupport support;

    @BeforeEach
    void startWithServer() throws IOException {
        browser = TestInstallation.loggedInOwner(mvc, database);
        mockServer = SynchronizationTestSupport.startMockServer();
        serverId = TestInstallation.addServer(browser, mockServer, 3);
        support = new SynchronizationTestSupport(browser, database, mockServer, serverId);
        support.setInitialDepth(50);
        mockServer.on("GROUP example.talk").reply("211 1000 1 1000 example.talk");
    }

    @AfterEach
    void removeServer() throws IOException {
        await().atMost(TIMEOUT).until(() -> !synchronizationSchedule.isRunInProgress());
        support.awaitNoSynchronization();
        assertThat(browser.delete("/api/servers/" + serverId)).hasStatus(HttpStatus.NO_CONTENT);
        mockServer.close();
    }

    // Load older

    @Test
    void loadOlderExtendsTheRangeDownwardsByTheDepthAndItsArticlesArriveRead() {
        int groupId = synchronizedGroup();
        mockServer.on("OVER 901-950").reply(overviews(
                overview(910, "<old-1@example.org>"),
                overview(950, "<old-2@example.org>")));

        MvcTestResult answer = extend(groupId, newestRangeId(groupId));

        assertThat(answer).hasStatusOk();
        JsonNode range = TestInstallation.body(answer);
        assertThat(range.get("rangeId").asLong()).isEqualTo(newestRangeId(groupId));
        assertThat(range.get("firstNumber").asLong()).isEqualTo(901);
        assertThat(range.get("lastNumber").asLong()).isEqualTo(1000);
        assertThat(range.get("atOldest").asBoolean()).isFalse();
        assertThat(range.get("atNewest").asBoolean()).isTrue();
        assertThat(support.ranges(groupId)).containsExactly("901-1000");
        assertThat(support.locationNumbers(groupId)).containsExactly(910L, 950L, 960L);
        assertThat(readMessageIds()).containsExactly("<old-1@example.org>", "<old-2@example.org>");
        assertThat(support.subscription(groupId).get("unreadCount").asInt()).isEqualTo(1);
    }

    @Test
    void loadOlderStopsAtTheLowWatermark() {
        mockServer.on("GROUP example.talk").reply("211 80 921 1000 example.talk");
        int groupId = synchronizedGroup();

        JsonNode range = TestInstallation.body(extend(groupId, newestRangeId(groupId)));

        assertThat(support.commands("OVER")).containsExactly("OVER 951-1000", "OVER 921-950");
        assertThat(range.get("firstNumber").asLong()).isEqualTo(921);
        assertThat(range.get("atOldest").asBoolean()).isTrue();

        JsonNode sameRange = TestInstallation.body(extend(groupId, newestRangeId(groupId)));

        assertThat(support.commands("OVER")).hasSize(2);
        assertThat(sameRange.get("firstNumber").asLong()).isEqualTo(921);
        assertThat(sameRange.get("atOldest").asBoolean()).isTrue();
    }

    @Test
    void loadOlderStopsAtTheNeighboringRangeAndMergesWithIt() {
        int groupId = synchronizedGroup();
        insertRange(groupId, 880, 930);
        long rangeId = newestRangeId(groupId);

        JsonNode range = TestInstallation.body(extend(groupId, rangeId));

        assertThat(support.commands("OVER")).containsExactly("OVER 951-1000", "OVER 931-950");
        assertThat(support.ranges(groupId)).containsExactly("880-1000");
        assertThat(range.get("rangeId").asLong()).isEqualTo(rangeId);
        assertThat(range.get("firstNumber").asLong()).isEqualTo(880);
        assertThat(range.get("atOldest").asBoolean()).isFalse();
    }

    @Test
    void articlesThatWereStoredBeforeKeepTheirReadStateAndAFilledStubIsRead() {
        int groupId = synchronizedGroup();
        database.insertInto(ARTICLE).set(ARTICLE.MESSAGE_ID, "<stub@example.org>").set(ARTICLE.IS_STUB, true)
                .execute();
        database.insertInto(ARTICLE).set(ARTICLE.MESSAGE_ID, "<known@example.org>").set(ARTICLE.IS_STUB, false)
                .set(ARTICLE.SUBJECT, "Stored before").execute();
        int otherGroupId = support.subscribe("example.misc");
        int unreadElsewhere = database.insertInto(ARTICLE).set(ARTICLE.MESSAGE_ID, "<unread-elsewhere@example.org>")
                .set(ARTICLE.IS_STUB, false).returning(ARTICLE.ID).fetchSingle().getId();
        database.insertInto(ARTICLE_LOCATION).set(ARTICLE_LOCATION.NEWSGROUP_ID, otherGroupId)
                .set(ARTICLE_LOCATION.ARTICLE_NUMBER, 5L).set(ARTICLE_LOCATION.ARTICLE_ID, unreadElsewhere)
                .set(ARTICLE_LOCATION.UNREAD, true).execute();
        mockServer.on("OVER 901-950").reply(overviews(
                overview(920, "<stub@example.org>"),
                overview(930, "<known@example.org>"),
                overview(935, "<unread-elsewhere@example.org>"),
                overview(940, "<old@example.org>")));

        assertThat(extend(groupId, newestRangeId(groupId))).hasStatusOk();

        // A known article without a location is read, as the owner's own post is (ADR 0038). The article that is
        // unread in the other group is unread here as well.
        assertThat(readMessageIds()).containsExactly("<known@example.org>", "<old@example.org>",
                "<stub@example.org>");
        assertThat(TestReadState.isUnread(database, unreadElsewhere)).isTrue();
        assertThat(database.fetchCount(ARTICLE_LOCATION, ARTICLE_LOCATION.ARTICLE_ID.eq(unreadElsewhere)
                .and(ARTICLE_LOCATION.UNREAD.isTrue()))).as("unread in both groups").isEqualTo(2);
        assertThat(database.fetchValue(ARTICLE.IS_STUB, ARTICLE.MESSAGE_ID.eq("<stub@example.org>"))).isFalse();
        assertThat(database.fetchValue(ARTICLE.SUBJECT, ARTICLE.MESSAGE_ID.eq("<known@example.org>")))
                .isEqualTo("Stored before");
        assertThat(support.locationNumbers(groupId)).containsExactly(920L, 930L, 935L, 940L, 960L);
        // The article the group had before and the one that is unread in the other group.
        assertThat(support.subscription(groupId).get("unreadCount").asInt()).isEqualTo(2);
    }

    @Test
    void theSynchronizationExtendsOnlyTheNewestRange() {
        int groupId = synchronizedGroup();
        insertRange(groupId, 100, 150);
        mockServer.on("GROUP example.talk").reply("211 1100 1 1100 example.talk");

        support.synchronize(groupId);

        assertThat(support.ranges(groupId)).containsExactly("100-150", "951-1100");
    }

    // Jump to date

    @Test
    void aJumpFindsTheEndFetchesUpToThereAndStoresNoProbe() {
        int groupId = synchronizedGroup();
        scriptProbes(1, 501, 251, 376, 313, 282, 297);
        mockServer.on("OVER 263-312").reply(overviews(
                datedOverview(263, "<day-263@example.org>", 263 * DAY_MILLIS),
                datedOverview(299, "<day-299@example.org>", 299 * DAY_MILLIS),
                datedOverview(312, "<day-312@example.org>", 312 * DAY_MILLIS)));

        MvcTestResult answer = jump(groupId, 300 * DAY_MILLIS);

        assertThat(answer).hasStatusOk();
        JsonNode jumpResult = TestInstallation.body(answer);
        assertThat(jumpResult.get("oldestDate").isNull()).isTrue();
        assertThat(jumpResult.get("range").get("firstNumber").asLong()).isEqualTo(263);
        assertThat(jumpResult.get("range").get("lastNumber").asLong()).isEqualTo(312);
        assertThat(jumpResult.get("range").get("atOldest").asBoolean()).isFalse();
        assertThat(jumpResult.get("range").get("atNewest").asBoolean()).isFalse();
        assertThat(support.commands("OVER")).containsExactly("OVER 951-1000", "OVER 1-20", "OVER 501-520",
                "OVER 251-270", "OVER 376-395", "OVER 313-332", "OVER 282-301", "OVER 297-316", "OVER 263-312");
        assertThat(support.ranges(groupId)).containsExactly("263-312", "951-1000");
        assertThat(support.locationNumbers(groupId)).containsExactly(263L, 299L, 312L, 960L);
        assertThat(readMessageIds()).containsExactly("<day-263@example.org>", "<day-299@example.org>",
                "<day-312@example.org>");
        assertThat(support.subscription(groupId).get("unreadCount").asInt()).isEqualTo(1);
    }

    @Test
    void aJumpBeforeTheOldestArticleFetchesNothingAndSaysFromWhenThatArticleIs() {
        int groupId = synchronizedGroup();
        scriptProbes(1);

        JsonNode jumpResult = TestInstallation.body(jump(groupId, -5 * DAY_MILLIS));

        assertThat(jumpResult.get("range").isNull()).isTrue();
        assertThat(jumpResult.get("oldestDate").asLong()).isEqualTo(DAY_MILLIS);
        assertThat(support.commands("OVER")).containsExactly("OVER 951-1000", "OVER 1-20");
        assertThat(support.ranges(groupId)).containsExactly("951-1000");
    }

    @Test
    void aJumpThatEndsAtTheTimeOfTheOldestArticleHasNothingToShow() {
        int groupId = synchronizedGroup();
        scriptProbes(1);

        JsonNode jumpResult = TestInstallation.body(jump(groupId, DAY_MILLIS));

        assertThat(jumpResult.get("range").isNull()).isTrue();
        assertThat(jumpResult.get("oldestDate").asLong()).isEqualTo(DAY_MILLIS);
    }

    @Test
    void aJumpWhoseEndLiesInARangeFetchesNothing() {
        int groupId = synchronizedGroup();
        scriptProbes(1, 501, 751, 876, 938, 969, 985);

        JsonNode jumpResult = TestInstallation.body(jump(groupId, 5_000 * DAY_MILLIS));

        assertThat(support.commands("OVER")).containsExactly("OVER 951-1000", "OVER 1-20", "OVER 501-520",
                "OVER 751-770", "OVER 876-895", "OVER 938-957", "OVER 969-988", "OVER 985-1000");
        assertThat(jumpResult.get("range").get("rangeId").asLong()).isEqualTo(newestRangeId(groupId));
        assertThat(jumpResult.get("range").get("atNewest").asBoolean()).isTrue();
        assertThat(support.ranges(groupId)).containsExactly("951-1000");
        assertThat(support.locationNumbers(groupId)).containsExactly(960L);
    }

    @Test
    void aJumpStopsAtTheRangeBelowAndMergesWithIt() {
        int groupId = synchronizedGroup();
        insertRange(groupId, 230, 270);
        scriptProbes(1, 501, 251, 376, 313, 282, 297);

        JsonNode jumpResult = TestInstallation.body(jump(groupId, 300 * DAY_MILLIS));

        assertThat(support.commands("OVER")).endsWith("OVER 271-312");
        assertThat(support.ranges(groupId)).containsExactly("230-312", "951-1000");
        assertThat(jumpResult.get("range").get("firstNumber").asLong()).isEqualTo(230);
        assertThat(jumpResult.get("range").get("lastNumber").asLong()).isEqualTo(312);
    }

    @Test
    void aJumpPassesOverEmptyWindowsAndOverviewsWithoutADate() {
        int groupId = synchronizedGroup();
        scriptProbes(1, 251, 376, 313, 282, 297);
        // The window at the first midpoint is empty, and the next one starts with an article without a date.
        mockServer.on("OVER 521-540").reply(overviews(
                "525\tSubject\tAda <ada@example.org>\tnot a date\t<undated@example.org>\t\t900\t12",
                datedOverview(530, "<probe-530@example.org>", 530 * DAY_MILLIS)));

        JsonNode jumpResult = TestInstallation.body(jump(groupId, 300 * DAY_MILLIS));

        assertThat(support.commands("OVER")).contains("OVER 501-520", "OVER 521-540");
        assertThat(jumpResult.get("range").get("lastNumber").asLong()).isEqualTo(312);
    }

    @Test
    void aJumpInAGroupWhoseDatesCannotBeReadFailsAndStoresNothing() {
        int groupId = synchronizedGroup();
        scriptProbes(1);

        MvcTestResult answer = jump(groupId, 300 * DAY_MILLIS);

        assertThat(answer).hasStatus(HttpStatus.BAD_GATEWAY)
                .bodyJson().extractingPath("$.detail")
                .isEqualTo("The dates of the articles in this group could not be read.");
        assertThat(support.commands("OVER")).endsWith("OVER 501-520", "OVER 521-540", "OVER 541-560",
                "OVER 561-580", "OVER 581-600");
        assertThat(support.ranges(groupId)).containsExactly("951-1000");
        assertThat(support.locationNumbers(groupId)).containsExactly(960L);
    }

    // Failures

    @Test
    void aStepThatFailsOnTheServerIsABadGatewayAndStoresNothing() {
        int groupId = synchronizedGroup();
        mockServer.on("OVER 901-950").reply(MockReply.cutOff("224 Overview information follows",
                overview(910, "<old@example.org>")));

        MvcTestResult answer = extend(groupId, newestRangeId(groupId));

        assertThat(answer).hasStatus(HttpStatus.BAD_GATEWAY);
        assertThat(TestInstallation.body(answer).get("detail").asString()).isNotBlank();
        assertThat(support.commands("OVER 901-950")).hasSize(1);
        assertThat(support.ranges(groupId)).containsExactly("951-1000");
        assertThat(support.locationNumbers(groupId)).containsExactly(960L);
        assertThat(support.subscription(groupId).get("sync").get("error").isNull()).isTrue();
    }

    @Test
    void aGroupTheServerDoesNotHaveIsABadGateway() {
        int groupId = synchronizedGroup();
        mockServer.on("GROUP example.talk").reply("411 No such newsgroup");

        assertThat(jump(groupId, 300 * DAY_MILLIS)).hasStatus(HttpStatus.BAD_GATEWAY)
                .bodyJson().extractingPath("$.detail").isEqualTo("The group is not available on the server.");
    }

    @Test
    void anUnknownGroupOrRangeIsNotFoundAndAGroupThatIsNotSubscribedIsAConflict() {
        int groupId = synchronizedGroup();
        long rangeId = newestRangeId(groupId);
        int otherGroupId = support.subscribe("example.other");
        long otherRangeId = insertRange(otherGroupId, 1, 10);

        assertThat(jump(groupId + 100, 0)).hasStatus(HttpStatus.NOT_FOUND);
        assertThat(extend(groupId + 100, rangeId)).hasStatus(HttpStatus.NOT_FOUND);
        assertThat(extend(groupId, otherRangeId)).hasStatus(HttpStatus.NOT_FOUND)
                .bodyJson().extractingPath("$.detail").isEqualTo("This group has no such range of articles.");
        assertThat(browser.delete("/api/groups/" + groupId + "/subscription")).hasStatus(HttpStatus.NO_CONTENT);
        assertThat(jump(groupId, 0)).hasStatus(HttpStatus.CONFLICT)
                .bodyJson().extractingPath("$.detail").isEqualTo("This group is not subscribed.");
        assertThat(extend(groupId, rangeId)).hasStatus(HttpStatus.CONFLICT);
        assertThat(support.commands("OVER")).containsExactly("OVER 951-1000");
    }

    @Test
    void aRequestWithoutATimeIsInvalid() {
        int groupId = synchronizedGroup();

        assertThat(browser.post("/api/groups/" + groupId + "/jump", "{}")).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(support.commands("OVER")).containsExactly("OVER 951-1000");
    }

    @Test
    void theEndpointsNeedASessionAndTheCsrfToken() {
        int groupId = synchronizedGroup();
        String jumpPath = "/api/groups/" + groupId + "/jump";

        assertThat(new TestBrowser(mvc).post(jumpPath, "{\"until\": 0}")).hasStatus(HttpStatus.UNAUTHORIZED);
        TestBrowser secondBrowser = new TestBrowser(mvc);
        assertThat(secondBrowser.post("/api/auth/login",
                TestBrowser.json("username", "owner", "password", "correct horse battery")))
                .hasStatus(HttpStatus.NO_CONTENT);
        TestBrowser browserWithoutToken = secondBrowser.withoutCsrfToken();
        assertThat(browserWithoutToken.post(jumpPath, "{\"until\": 0}")).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(browserWithoutToken.post("/api/groups/" + groupId + "/ranges/1/extend"))
                .hasStatus(HttpStatus.FORBIDDEN);
        assertThat(support.commands("OVER")).containsExactly("OVER 951-1000");
    }

    @Test
    void withInvalidCredentialsNothingIsLoaded() {
        int groupId = synchronizedGroup();
        database.update(NNTP_SERVER).set(NNTP_SERVER.CREDENTIALS_INVALID, true).execute();

        assertThat(jump(groupId, 0)).hasStatus(HttpStatus.CONFLICT)
                .bodyJson().extractingPath("$.detail").asString().startsWith("Wardroom cannot log in to the server.");
        assertThat(extend(groupId, newestRangeId(groupId))).hasStatus(HttpStatus.CONFLICT);
        assertThat(support.commands("GROUP")).hasSize(1);
    }

    @Test
    void aGroupThatWasNeverSynchronizedCannotBeJumpedIn() {
        int groupId = support.subscribe("example.talk");

        assertThat(jump(groupId, 300 * DAY_MILLIS)).hasStatus(HttpStatus.CONFLICT)
                .bodyJson().extractingPath("$.detail")
                .isEqualTo("This group has not been synchronized yet. Refresh it first.");
        assertThat(support.commands("OVER")).isEmpty();
        assertThat(support.ranges(groupId)).isEmpty();
    }

    @Test
    void inAGroupThatHasBecomeEmptyNothingIsLoadedAndWhatIsStoredIsShown() {
        int groupId = synchronizedGroup();
        mockServer.on("GROUP example.talk").reply("211 0 0 0 example.talk");

        MvcTestResult extended = extend(groupId, newestRangeId(groupId));
        MvcTestResult jumped = jump(groupId, 300 * DAY_MILLIS);

        assertThat(extended).hasStatusOk();
        assertThat(TestInstallation.body(extended).get("atOldest").asBoolean()).isTrue();
        assertThat(jumped).hasStatusOk();
        assertThat(support.commands("OVER")).containsExactly("OVER 951-1000");
        assertThat(support.ranges(groupId)).containsExactly("951-1000");
    }

    @Test
    void aRenumberedGroupIsLeftToTheSynchronization() {
        int groupId = synchronizedGroup();
        mockServer.on("GROUP example.talk").reply("211 40 1 40 example.talk");

        assertThat(extend(groupId, newestRangeId(groupId))).hasStatus(HttpStatus.CONFLICT)
                .bodyJson().extractingPath("$.detail")
                .isEqualTo("The server has renumbered this group. Refresh it first.");
        assertThat(support.ranges(groupId)).containsExactly("951-1000");
        assertThat(support.locationNumbers(groupId)).containsExactly(960L);
    }

    @Test
    void aStepDoesNotRunTogetherWithASynchronizationOfItsGroup() {
        int groupId = synchronizedGroup();
        mockServer.on("GROUP example.talk").reply("211 1100 1 1100 example.talk");
        mockServer.on("OVER 1001-1100").reply(overviews(overview(1050, "<new@example.org>"))
                .after(Duration.ofMillis(300)));
        assertThat(synchronizationSchedule.startRun()).isTrue();
        await().atMost(TIMEOUT).pollInterval(Duration.ofMillis(5))
                .until(() -> !support.commands("OVER 1001-1100").isEmpty());

        MvcTestResult answer = extend(groupId, newestRangeId(groupId));

        assertThat(answer).hasStatus(HttpStatus.CONFLICT)
                .bodyJson().extractingPath("$.detail").asString().startsWith("This group is being synchronized.");
        assertThat(support.commands("OVER 901-950")).isEmpty();
        await().atMost(TIMEOUT).until(() -> !synchronizationSchedule.isRunInProgress());
        assertThat(support.ranges(groupId)).containsExactly("951-1100");

        assertThat(extend(groupId, newestRangeId(groupId))).hasStatusOk();
        assertThat(support.ranges(groupId)).containsExactly("901-1100");
    }

    /** Subscribes to the group and synchronizes it: the range 951 to 1,000 with one unread article. */
    private int synchronizedGroup() {
        int groupId = support.subscribe("example.talk");
        mockServer.on("OVER 951-1000").reply(overviews(overview(960, "<first-sync@example.org>")));
        JsonNode subscription = support.synchronize(groupId);
        assertThat(subscription.get("sync").get("error").isNull()).isTrue();
        assertThat(support.ranges(groupId)).containsExactly("951-1000");
        // Its article is unread, as one that arrived later, so the tests see what a load step leaves unread.
        TestReadState.markAllUnread(database);
        return groupId;
    }

    /** Lets the window that starts at each number answer with one article, dated by its number. */
    private void scriptProbes(int... windowStarts) {
        for (int windowStart : windowStarts) {
            mockServer.on("OVER " + windowStart + "-" + (windowStart + 19)).reply(overviews(
                    datedOverview(windowStart, "<probe-" + windowStart + "@example.org>", windowStart * DAY_MILLIS)));
        }
    }

    private MvcTestResult jump(int groupId, long until) {
        return browser.post("/api/groups/" + groupId + "/jump", "{\"until\": " + until + "}");
    }

    private MvcTestResult extend(int groupId, long rangeId) {
        return browser.post("/api/groups/" + groupId + "/ranges/" + rangeId + "/extend");
    }

    private long newestRangeId(int groupId) {
        return database.select(SYNCED_RANGE.ID).from(SYNCED_RANGE)
                .where(SYNCED_RANGE.NEWSGROUP_ID.eq(groupId))
                .orderBy(SYNCED_RANGE.LAST_NUMBER.desc())
                .limit(1)
                .fetchSingle(SYNCED_RANGE.ID);
    }

    private long insertRange(int groupId, long firstNumber, long lastNumber) {
        return database.insertInto(SYNCED_RANGE)
                .set(SYNCED_RANGE.NEWSGROUP_ID, groupId)
                .set(SYNCED_RANGE.FIRST_NUMBER, firstNumber)
                .set(SYNCED_RANGE.LAST_NUMBER, lastNumber)
                .returning(SYNCED_RANGE.ID)
                .fetchSingle().getId();
    }

    /** @return the Message-IDs of the articles that are read, in order */
    private List<String> readMessageIds() {
        return database.select(ARTICLE.MESSAGE_ID).from(ARTICLE)
                .where(ARTICLE.ID.in(TestReadState.readArticleIds(database)))
                .orderBy(ARTICLE.MESSAGE_ID)
                .fetch(ARTICLE.MESSAGE_ID);
    }
}
