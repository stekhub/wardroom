package io.github.stekhub.wardroom.articles.internal;

import static io.github.stekhub.wardroom.TestInstallation.body;
import static io.github.stekhub.wardroom.jooq.Tables.ARTICLE;
import static io.github.stekhub.wardroom.jooq.Tables.ARTICLE_LOCATION;
import static io.github.stekhub.wardroom.jooq.Tables.IGNORE_RULE;
import static io.github.stekhub.wardroom.jooq.Tables.NEWSGROUP;
import static io.github.stekhub.wardroom.jooq.Tables.SUBSCRIPTION;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.stekhub.wardroom.IntegrationTest;
import io.github.stekhub.wardroom.TestArticleContent;
import io.github.stekhub.wardroom.TestBrowser;
import io.github.stekhub.wardroom.TestInstallation;
import io.github.stekhub.wardroom.TestReadState;
import io.github.stekhub.wardroom.TestThreadSummaries;
import io.github.stekhub.wardroom.ignoring.IgnoreFilters;
import io.github.stekhub.wardroom.ignoring.SubjectWords;
import io.github.stekhub.wardroom.nntp.mock.MockNntpServer;
import io.github.stekhub.wardroom.nntp.mock.MockReply;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.jooq.DSLContext;
import org.jooq.Record;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;

/**
 * The newest articles of all subscribed groups (spec 021), against the whole application and a real SQLite
 * database. The articles are stored as the synchronization does.
 */
@IntegrationTest
class NewestTest {

    private static final long HOUR = 3_600_000L;
    private static final long DAY = 24 * HOUR;

    @Autowired
    MockMvcTester mvc;

    @Autowired
    DSLContext database;

    @Autowired
    ThreadService threadService;

    @Autowired
    NewestRepository newestRepository;

    TestBrowser browser;
    MockNntpServer mockServer;
    long serverId;
    int groupId;
    int otherGroupId;
    long nextNumber = 1;
    long now;

    @BeforeEach
    void startWithGroups() throws IOException {
        browser = TestInstallation.loggedInOwner(mvc, database);
        mockServer = MockNntpServer.start();
        mockServer.on("CAPABILITIES").reply(MockReply.fixture("capabilities-reader.txt"));
        serverId = TestInstallation.addServer(browser, mockServer, 2);
        groupId = subscribedGroup("example.talk");
        otherGroupId = subscribedGroup("example.other");
        now = System.currentTimeMillis();
    }

    @AfterEach
    void removeServer() throws IOException {
        assertThat(browser.delete("/api/servers/" + serverId)).hasStatus(HttpStatus.NO_CONTENT);
        mockServer.close();
    }

    // The order

    @Test
    void theArticlesOfAllSubscribedGroupsAreListedByDateTheNewestFirst() {
        int oldest = article("<a>", "First", now - 3 * DAY);
        int newest = articleIn(otherGroupId, "<b>", "Second", "Ada <ada@example.org>", null, null, now - HOUR);
        int middle = article("<c>", "Third", now - DAY);
        // Stored last, as "load older" does: it is part of the list only by its date.
        int loadedLater = article("<d>", "Fourth", now - 2 * DAY);

        assertThat(ids(newest())).containsExactly(newest, middle, loadedLater, oldest);
    }

    @Test
    void articlesOfTheSameDateAreListedByTheirIdTheNewerFirst() {
        int first = article("<a>", "First", now - DAY);
        int second = article("<b>", "Second", now - DAY);

        assertThat(ids(newest())).containsExactly(second, first);
    }

    @Test
    void articlesWithoutADateOrDatedMoreThanADayAheadAreLeftOut() {
        int shown = article("<a>", "Now", now - HOUR);
        int littleAhead = article("<b>", "Another time zone", now + 12 * HOUR);
        article("<c>", "No date", null);
        article("<d>", "From the future", now + 2 * DAY);

        assertThat(ids(newest())).containsExactly(littleAhead, shown);
    }

    @Test
    void anEntryHasItsGroupThreadAuthorDateExcerptAndUnreadState() {
        int rootId = article("<a>", "Hello", now - 2 * DAY);
        int replyId = articleIn(groupId, "<b>", "Re: Hello", "Grace <grace@example.org>",
                "> Hello\nWelcome   aboard.\n-- \nGrace", "<a>", now - DAY);
        threadService.recomputeGroup(groupId);
        markRead(rootId);

        JsonNode items = newest().get("items");
        JsonNode reply = items.get(0);

        assertThat(reply.get("articleId").asInt()).isEqualTo(replyId);
        assertThat(reply.get("groupId").asInt()).isEqualTo(groupId);
        assertThat(reply.get("groupName").asString()).isEqualTo("example.talk");
        assertThat(reply.get("threadArticleId").asInt()).isEqualTo(rootId);
        assertThat(reply.get("subject").asString()).isEqualTo("Re: Hello");
        assertThat(reply.get("author").asString()).isEqualTo("Grace <grace@example.org>");
        assertThat(reply.get("authorKey").asString()).isEqualTo("grace@example.org");
        assertThat(reply.get("date").asLong()).isEqualTo(now - DAY);
        assertThat(reply.get("unread").asBoolean()).isTrue();
        assertThat(reply.get("excerpt").asString()).isEqualTo("Welcome aboard.");
        assertThat(items.get(1).get("unread").asBoolean()).isFalse();
        assertThat(items.get(1).get("excerpt").isNull()).as("no cached text, no excerpt").isTrue();
        assertThat(TestReadState.readArticleIds(database)).as("the list marks nothing as read")
                .containsExactly(rootId);
    }

    // What is left out

    @Test
    void stubsUnsubscribedGroupsAndOwnArticlesThatWaitForTheirLocationAreLeftOut() {
        int shown = article("<a>", "Lighthouse", now - 2 * DAY);
        int reply = articleIn(groupId, "<b>", "Re: Lighthouse", "Ada <ada@example.org>", null, "<a> <missing>",
                now - DAY);
        int unsubscribedGroupId = group("example.unsubscribed");
        articleIn(unsubscribedGroupId, "<c>", "Elsewhere", "Ada <ada@example.org>", null, null, now - HOUR);
        database.insertInto(ARTICLE)
                .set(ARTICLE.MESSAGE_ID, "<posted>")
                .set(ARTICLE.IS_STUB, false)
                .set(ARTICLE.SUBJECT, "Posted and not yet found")
                .set(ARTICLE.DATE, now - HOUR)
                .set(ARTICLE.POSTED_FROM_NEWSGROUP_ID, groupId)
                .execute();
        threadService.recomputeGroup(groupId);

        assertThat(ids(newest())).containsExactly(reply, shown);
        assertThat(database.fetchCount(ARTICLE, ARTICLE.IS_STUB.isTrue())).as("the stub exists").isEqualTo(1);
    }

    @Test
    void aCrosspostedArticleAppearsOnceWithItsFirstSubscribedGroupByName() {
        int crossposted = article("<a>", "Lighthouse", now - DAY);
        locate(crossposted, otherGroupId);
        locate(crossposted, group("example.aaa.unsubscribed"));

        JsonNode items = newest().get("items");

        assertThat(items).hasSize(1);
        assertThat(items.get(0).get("groupName").asString()).isEqualTo("example.other");
        assertThat(items.get(0).get("groupId").asInt()).isEqualTo(otherGroupId);
    }

    @Test
    void ignoredAuthorsThreadsAndSubjectWordsAreLeftOut() {
        int shown = article("<a>", "Lighthouse", now - 9 * HOUR);
        articleIn(groupId, "<b>", "Spam", "Eve <eve@example.org>", null, null, now - 8 * HOUR);
        article("<c>", "Ignored thread", now - 7 * HOUR);
        articleIn(groupId, "<d>", "Re: Ignored thread", "Ada <ada@example.org>", null, "<c>", now - 6 * HOUR);
        article("<e>", "Lighthouse for sale", now - 5 * HOUR);
        articleIn(groupId, "<f>", "Re: Lighthouse", "Ada <ada@example.org>", null, "<e>", now - 4 * HOUR);
        int inOtherGroup = articleIn(otherGroupId, "<g>", "Lighthouse rally", "Ada <ada@example.org>", null, null,
                now - 3 * HOUR);
        threadService.recomputeGroup(groupId);
        threadService.recomputeGroup(otherGroupId);
        assertThat(ids(newest())).hasSize(7);

        ignoreRule(IgnoreFilters.AUTHOR, "eve@example.org", null);
        ignoreRule(IgnoreFilters.THREAD, "<c>", null);
        ignoreRule(IgnoreFilters.SUBJECT, "sale", null);
        // A word for one group hides nothing in another.
        ignoreRule(IgnoreFilters.SUBJECT, "rally", groupId);

        assertThat(ids(newest())).containsExactly(inOtherGroup, shown);

        ignoreRule(IgnoreFilters.SUBJECT, "rally", otherGroupId);

        assertThat(ids(newest())).containsExactly(shown);
    }

    @Test
    void withoutArticlesThePageIsEmpty() {
        JsonNode page = newest();

        assertThat(page.get("items")).isEmpty();
        assertThat(page.get("nextCursor").isNull()).isTrue();
    }

    // Paging

    @Test
    void theListIsPagedWithTheCursor() {
        List<Integer> newestFirst = new ArrayList<>();
        for (int number = 1; number <= 5; number++) {
            // Two articles share a date, and the cursor falls between them.
            newestFirst.addFirst(article("<a" + number + ">", "Article " + number, now - DAY + (number / 2) * HOUR));
        }

        JsonNode firstPage = newest(Map.of("limit", "2"));
        JsonNode secondPage = newest(Map.of("limit", "2", "cursor", firstPage.get("nextCursor").asString()));
        JsonNode lastPage = newest(Map.of("limit", "2", "cursor", secondPage.get("nextCursor").asString()));

        List<Integer> walked = new ArrayList<>();
        walked.addAll(ids(firstPage));
        walked.addAll(ids(secondPage));
        walked.addAll(ids(lastPage));
        assertThat(ids(firstPage)).hasSize(2);
        assertThat(ids(lastPage)).hasSize(1);
        assertThat(lastPage.get("nextCursor").isNull()).isTrue();
        assertThat(walked).containsExactlyElementsOf(newestFirst);
        assertThat(newest(Map.of("limit", "5")).get("nextCursor").isNull())
                .as("a full last page has no next page").isTrue();
        assertThat(ids(newest())).as("50 by default").hasSize(5);
    }

    @Test
    void anInvalidLimitOrCursorIsRejected() {
        assertRejected(Map.of("limit", "0"), "limit");
        assertRejected(Map.of("limit", "101"), "limit");
        assertRejected(Map.of("cursor", "not a cursor"), "cursor");
        assertRejected(Map.of("cursor", ""), "cursor");
    }

    @Test
    void theListNeedsALogin() {
        assertThat(new TestBrowser(mvc).get("/api/newest", Map.of())).hasStatus(HttpStatus.UNAUTHORIZED);
    }

    // How the database runs the query

    @Test
    void theQueryWalksTheIndexOfTheDatesAndDoesNotSortTheArticles() {
        List<Record> plan = new ArrayList<>(database.fetch("EXPLAIN QUERY PLAN "
                + database.renderInlined(newestRepository.query(now, new NewestCursor(now - DAY, 7), 51))));

        // The steps of the query itself, without those of its subqueries.
        List<String> ownSteps = plan.stream()
                .filter(step -> step.get("parent", Integer.class) == 0)
                .map(step -> step.get("detail", String.class))
                .toList();
        assertThat(ownSteps).anySatisfy(step -> assertThat(step)
                .contains("SEARCH article USING INDEX article_date (date<?)"));
        assertThat(ownSteps).noneSatisfy(step -> assertThat(step).contains("TEMP B-TREE"));
    }

    private JsonNode newest() {
        return newest(Map.of());
    }

    private JsonNode newest(Map<String, String> parameters) {
        MvcTestResult result = browser.get("/api/newest", parameters);
        assertThat(result).as(parameters.toString()).hasStatusOk();
        return body(result);
    }

    private static List<Integer> ids(JsonNode page) {
        List<Integer> articleIds = new ArrayList<>();
        page.get("items").forEach(item -> articleIds.add(item.get("articleId").asInt()));
        return articleIds;
    }

    private void assertRejected(Map<String, String> parameters, String field) {
        MvcTestResult result = browser.get("/api/newest", parameters);
        assertThat(result).as(parameters.toString()).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(body(result).get("errors").get(0).get("field").asString()).isEqualTo(field);
    }

    private void ignoreRule(String kind, String value, Integer forGroupId) {
        database.insertInto(IGNORE_RULE)
                .set(IGNORE_RULE.KIND, kind)
                .set(IGNORE_RULE.VALUE, value)
                .set(IGNORE_RULE.LABEL, value)
                .set(IGNORE_RULE.NEWSGROUP_ID, forGroupId)
                .set(IGNORE_RULE.CREATED_AT, 1L)
                .execute();
    }

    private void markRead(int articleId) {
        TestReadState.markRead(database, articleId);
    }

    private int subscribedGroup(String name) {
        int newGroupId = group(name);
        database.insertInto(SUBSCRIPTION).set(SUBSCRIPTION.NEWSGROUP_ID, newGroupId).execute();
        return newGroupId;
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

    /** An article by Ada in the first group that begins a thread and has no cached text. */
    private int article(String messageId, String subject, Long date) {
        return articleIn(groupId, messageId, subject, "Ada <ada@example.org>", null, null, date);
    }

    /** Stores an article as the synchronization does, and its text as opening it does. */
    private int articleIn(int inGroupId, String messageId, String subject, String from, String bodyText,
            String references, Long date) {
        int articleId = database.insertInto(ARTICLE)
                .set(ARTICLE.MESSAGE_ID, messageId)
                .set(ARTICLE.IS_STUB, false)
                .set(ARTICLE.SUBJECT, subject)
                .set(ARTICLE.SUBJECT_WORDS, SubjectWords.of(subject))
                .set(ARTICLE.FROM, from)
                .set(ARTICLE.AUTHOR_KEY, from.substring(from.indexOf('<') + 1, from.indexOf('>')))
                .set(ARTICLE.REFERENCES, references)
                .set(ARTICLE.DATE, date)
                .returning(ARTICLE.ID)
                .fetchSingle().getId();
        if (bodyText != null) {
            TestArticleContent.store(database, articleId, null, bodyText);
        }
        locate(articleId, inGroupId);
        return articleId;
    }

    private void locate(int articleId, int inGroupId) {
        database.insertInto(ARTICLE_LOCATION)
                .set(ARTICLE_LOCATION.NEWSGROUP_ID, inGroupId)
                .set(ARTICLE_LOCATION.ARTICLE_NUMBER, nextNumber++)
                .set(ARTICLE_LOCATION.ARTICLE_ID, articleId)
                .set(ARTICLE_LOCATION.UNREAD, TestReadState.ofNewLocation(database, articleId))
                .execute();
        TestThreadSummaries.rebuild(database);
    }
}
