package io.github.stekhub.wardroom.articles.internal;

import static io.github.stekhub.wardroom.TestInstallation.body;
import static io.github.stekhub.wardroom.jooq.Tables.ARTICLE;
import static io.github.stekhub.wardroom.jooq.Tables.ARTICLE_LOCATION;
import static io.github.stekhub.wardroom.jooq.Tables.IGNORE_RULE;
import static io.github.stekhub.wardroom.jooq.Tables.NEWSGROUP;
import static io.github.stekhub.wardroom.jooq.Tables.SUBSCRIPTION;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.stekhub.wardroom.TestThreadSummaries;
import io.github.stekhub.wardroom.TestArticleContent;
import io.github.stekhub.wardroom.IntegrationTest;
import io.github.stekhub.wardroom.TestBrowser;
import io.github.stekhub.wardroom.TestInstallation;
import io.github.stekhub.wardroom.TestReadState;
import io.github.stekhub.wardroom.ignoring.IgnoreFilters;
import io.github.stekhub.wardroom.ignoring.SubjectWords;
import io.github.stekhub.wardroom.nntp.mock.MockNntpServer;
import io.github.stekhub.wardroom.nntp.mock.MockReply;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jooq.DSLContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;

/**
 * The full-text search (spec 016), against the whole application and a real SQLite database with its full-text
 * index. The articles are stored as the synchronization does.
 */
@IntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class SearchTest {

    private static final long DAY = 86_400_000L;

    @Autowired
    MockMvcTester mvc;

    @Autowired
    DSLContext database;

    @Autowired
    ThreadService threadService;

    @Autowired
    CacheRepository cacheRepository;

    TestBrowser browser;
    MockNntpServer mockServer;
    long serverId;
    int groupId;
    int otherGroupId;
    long nextNumber = 1;

    @BeforeEach
    void startWithGroups() throws IOException {
        browser = TestInstallation.loggedInOwner(mvc, database);
        mockServer = MockNntpServer.start();
        mockServer.on("CAPABILITIES").reply(MockReply.fixture("capabilities-reader.txt"));
        serverId = TestInstallation.addServer(browser, mockServer, 2);
        groupId = subscribedGroup("example.talk");
        otherGroupId = subscribedGroup("example.other");
    }

    @AfterEach
    void removeServer() throws IOException {
        assertThat(browser.delete("/api/servers/" + serverId)).hasStatus(HttpStatus.NO_CONTENT);
        mockServer.close();
    }

    // What matches

    @Test
    void wordsAreFoundInTheSubjectTheAuthorAndTheText() {
        int bySubject = article("<a>", "Generics and erasure", "Ada <ada@example.org>", null);
        int byAuthor = article("<b>", "Something else", "Grace Hopper <grace@example.org>", null);
        int byText = article("<c>", "Third", "Ada <ada@example.org>", "The compiler does the erasure for you.");
        article("<d>", "Unrelated", "Ada <ada@example.org>", "Nothing to see.");

        assertThat(found("erasure")).containsExactlyInAnyOrder(bySubject, byText);
        assertThat(found("hopper")).containsExactly(byAuthor);
        assertThat(found("grace@example.org")).containsExactly(byAuthor);
    }

    @Test
    void aResultHasItsGroupThreadAuthorDateAndUnreadState() {
        int rootId = article("<a>", "Hello", "Ada <ada@example.org>", null);
        int replyId = article("<b>", "Re: Hello", "Grace <grace@example.org>", "Welcome aboard.", "<a>", 2 * DAY);
        threadService.recomputeGroup(groupId);
        markRead(rootId);

        JsonNode reply = search("aboard").get("results").get(0);

        assertThat(reply.get("articleId").asInt()).isEqualTo(replyId);
        assertThat(reply.get("groupId").asInt()).isEqualTo(groupId);
        assertThat(reply.get("groupName").asString()).isEqualTo("example.talk");
        assertThat(reply.get("threadArticleId").asInt()).isEqualTo(rootId);
        assertThat(reply.get("subject").asString()).isEqualTo("Re: Hello");
        assertThat(reply.get("author").asString()).isEqualTo("Grace <grace@example.org>");
        assertThat(reply.get("authorKey").asString()).isEqualTo("grace@example.org");
        assertThat(reply.get("date").asLong()).isEqualTo(2 * DAY);
        assertThat(reply.get("unread").asBoolean()).isTrue();
        assertThat(search("hello ada").get("results").get(0).get("unread").asBoolean()).isFalse();
        assertThat(readArticleIds()).as("searching marks nothing as read").containsExactly(rootId);
    }

    @Test
    void allWordsMustMatchAndWholeWordsOnly() {
        int both = article("<a>", "Java generics", "Ada <ada@example.org>", "About type erasure.");
        article("<b>", "Java streams", "Ada <ada@example.org>", "About laziness.");
        article("<c>", "JavaScript generics", "Ada <ada@example.org>", "About erasure, too.");

        assertThat(found("java erasure")).containsExactly(both);
        assertThat(found("jav")).isEmpty();
    }

    @Test
    void aPhraseInQuotesMatchesTheWordsInThisOrder() {
        int phrase = article("<a>", "One", "Ada <ada@example.org>", "It is erased at compile time.");
        int otherOrder = article("<b>", "Two", "Ada <ada@example.org>", "At compile time or run time, erased.");
        int apart = article("<c>", "Three", "Ada <ada@example.org>", "Time to compile.");

        assertThat(found("\"compile time\"")).containsExactlyInAnyOrder(phrase, otherOrder);
        assertThat(found("compile time")).containsExactlyInAnyOrder(phrase, otherOrder, apart);
        assertThat(found("\"erased at compile\" time")).containsExactly(phrase);
        assertThat(found("\"erased at compile")).as("a quote without its end").containsExactly(phrase);
    }

    @Test
    void caseAndAccentsDoNotMatter() {
        int cafe = article("<a>", "Im Café", "Zoë <zoe@example.org>", "ÜBER den Kaffee.");

        assertThat(found("cafe")).containsExactly(cafe);
        assertThat(found("CAFÉ")).containsExactly(cafe);
        assertThat(found("zoe")).containsExactly(cafe);
        assertThat(found("uber")).containsExactly(cafe);
    }

    @Test
    void aMatchInTheSubjectComesBeforeOneInTheAuthorAndThatBeforeOneInTheText() {
        int inText = article("<a>", "First", "Ada <ada@example.org>", "A word about turing here.");
        int inSubject = article("<b>", "A word about turing here", "Ada <ada@example.org>", "First.");
        int inAuthor = article("<c>", "Second", "A word about turing here <ada@example.org>", "First.");

        assertThat(found("turing")).containsExactly(inSubject, inAuthor, inText);
    }

    // What is left out

    @Test
    void stubsUnsubscribedGroupsAndArticlesWithoutLocationAreLeftOut() {
        int shown = article("<a>", "Lighthouse", "Ada <ada@example.org>", null);
        article("<b>", "Re: Lighthouse", "Ada <ada@example.org>", null, "<a> <missing>", DAY);
        int unsubscribedGroupId = group("example.unsubscribed");
        articleIn(unsubscribedGroupId, "<c>", "Lighthouse elsewhere", "Ada <ada@example.org>", null, null, DAY);
        database.insertInto(ARTICLE)
                .set(ARTICLE.MESSAGE_ID, "<nowhere>")
                .set(ARTICLE.IS_STUB, false)
                .set(ARTICLE.SUBJECT, "Lighthouse without location")
                .execute();
        threadService.recomputeGroup(groupId);

        assertThat(found("lighthouse")).hasSize(2).contains(shown);
        assertThat(database.fetchCount(ARTICLE, ARTICLE.IS_STUB.isTrue())).as("the stub exists").isEqualTo(1);
    }

    @Test
    void aCrosspostedArticleAppearsOnceWithItsFirstSubscribedGroupByName() {
        int crossposted = article("<a>", "Lighthouse", "Ada <ada@example.org>", null);
        locate(crossposted, otherGroupId);
        locate(crossposted, group("example.aaa.unsubscribed"));

        JsonNode results = search("lighthouse").get("results");

        assertThat(results).hasSize(1);
        assertThat(results.get(0).get("groupName").asString()).isEqualTo("example.other");
        assertThat(results.get(0).get("groupId").asInt()).isEqualTo(otherGroupId);
    }

    @Test
    void aSearchInAGroupFindsOnlyTheArticlesLocatedThere() {
        int here = article("<a>", "Lighthouse", "Ada <ada@example.org>", null);
        int elsewhere = articleIn(otherGroupId, "<b>", "Lighthouse two", "Ada <ada@example.org>", null, null, DAY);
        int crossposted = article("<c>", "Lighthouse three", "Ada <ada@example.org>", null);
        locate(crossposted, otherGroupId);

        JsonNode inGroup = search(Map.of("q", "lighthouse", "groupId", Integer.toString(groupId)));
        JsonNode inOtherGroup = search(Map.of("q", "lighthouse", "groupId", Integer.toString(otherGroupId)));

        assertThat(ids(inGroup)).containsExactlyInAnyOrder(here, crossposted);
        assertThat(ids(inOtherGroup)).containsExactlyInAnyOrder(elsewhere, crossposted);
        inGroup.get("results").forEach(result -> {
            assertThat(result.get("groupId").asInt()).as("opens in the searched group").isEqualTo(groupId);
            assertThat(result.get("groupName").asString()).isEqualTo("example.talk");
        });
        assertThat(found("lighthouse")).containsExactlyInAnyOrder(here, elsewhere, crossposted);
    }

    @Test
    void aSearchInAGroupUsesTheIgnoredSubjectWordsOfThatGroup() {
        int crossposted = article("<a>", "Lighthouse offer", "Ada <ada@example.org>", null);
        locate(crossposted, otherGroupId);
        ignoreRule(IgnoreFilters.SUBJECT, "offer", otherGroupId);

        assertThat(ids(search(Map.of("q", "lighthouse", "groupId", Integer.toString(groupId)))))
                .containsExactly(crossposted);
        assertThat(ids(search(Map.of("q", "lighthouse", "groupId", Integer.toString(otherGroupId))))).isEmpty();
    }

    @Test
    void aGroupThatIsNotSubscribedIsRejected() {
        int unsubscribedGroupId = group("example.unsubscribed");

        assertRejected(Map.of("q", "word", "groupId", Integer.toString(unsubscribedGroupId)), "groupId");
        assertRejected(Map.of("q", "word", "groupId", "999999"), "groupId");
        assertRejected(Map.of("q", "word", "groupId", "0"), "groupId");
        assertRejected(Map.of("q", "word", "groupId", "99999999999"), "groupId");
    }

    @Test
    void ignoredAuthorsThreadsAndSubjectWordsAreLeftOut() {
        int shown = article("<a>", "Lighthouse", "Ada <ada@example.org>", null);
        article("<b>", "Lighthouse spam", "Eve <eve@example.org>", null);
        article("<c>", "Ignored thread", "Ada <ada@example.org>", null);
        article("<d>", "Re: Ignored thread", "Ada <ada@example.org>", "The lighthouse again.", "<c>", DAY);
        article("<e>", "Lighthouse for sale", "Ada <ada@example.org>", null);
        article("<f>", "Re: Lighthouse for sale", "Ada <ada@example.org>", "Lighthouse, cheap.", "<e>", DAY);
        int inOtherGroup = articleIn(otherGroupId, "<g>", "Lighthouse rally", "Ada <ada@example.org>", null, null,
                DAY);
        threadService.recomputeGroup(groupId);
        threadService.recomputeGroup(otherGroupId);
        assertThat(found("lighthouse")).hasSize(6);

        ignoreRule(IgnoreFilters.AUTHOR, "eve@example.org", null);
        ignoreRule(IgnoreFilters.THREAD, "<c>", null);
        ignoreRule(IgnoreFilters.SUBJECT, "sale", null);
        // A word for one group hides nothing in another.
        ignoreRule(IgnoreFilters.SUBJECT, "rally", groupId);

        assertThat(found("lighthouse")).containsExactlyInAnyOrder(shown, inOtherGroup);

        ignoreRule(IgnoreFilters.SUBJECT, "rally", otherGroupId);

        assertThat(found("lighthouse")).containsExactly(shown);
    }

    @Test
    void inAThreadThatBeganInAnotherGroupTheOldestArticleOfTheGroupDecidesWhetherItIsHidden() {
        articleIn(otherGroupId, "<a>", "Harbor", "Ada <ada@example.org>", null, null, DAY);
        int oldestHere = article("<b>", "Lighthouse sale", "Ada <ada@example.org>", null, "<a>", 2 * DAY);
        int laterHere = article("<c>", "Lighthouse again", "Ada <ada@example.org>", null, "<a> <b>", 3 * DAY);
        threadService.recomputeGroup(groupId);
        threadService.recomputeGroup(otherGroupId);

        // Neither the first article of the thread nor a later one of the group is the one on the card.
        ignoreRule(IgnoreFilters.SUBJECT, "harbor", groupId);
        ignoreRule(IgnoreFilters.SUBJECT, "again", groupId);
        assertThat(found("lighthouse")).containsExactlyInAnyOrder(oldestHere, laterHere);

        ignoreRule(IgnoreFilters.SUBJECT, "sale", groupId);
        assertThat(found("lighthouse")).isEmpty();
    }

    // The index

    @Test
    void theIndexFollowsWhenContentIsFetchedEmptiedAndDeleted() {
        int articleId = article("<a>", "Hello", "Ada <ada@example.org>", null);
        assertThat(found("lighthouse")).isEmpty();

        TestArticleContent.store(database, articleId, null, "The lighthouse is lit.");
        assertThat(found("lighthouse")).as("after the content was fetched").containsExactly(articleId);

        cacheRepository.clearContent(List.of(articleId));
        assertThat(found("lighthouse")).as("after the cache cleanup").isEmpty();
        assertThat(found("hello")).as("the subject stays").containsExactly(articleId);

        // An article that is deleted with its content: the index is told the text it had (ADR 0041).
        TestArticleContent.store(database, articleId, null, "The harbour is dark.");
        database.deleteFrom(ARTICLE_LOCATION).where(ARTICLE_LOCATION.ARTICLE_ID.eq(articleId)).execute();
        database.deleteFrom(ARTICLE).where(ARTICLE.ID.eq(articleId)).execute();
        assertThat(TestArticleContent.exists(database, articleId)).as("the content goes with the article").isFalse();
        article("<b>", "Another", "Ada <ada@example.org>", null);
        assertThat(found("hello")).as("after the article was deleted").isEmpty();
        assertThat(found("harbour")).as("after the article was deleted").isEmpty();
        // Fails when the index does not agree with the articles.
        database.execute("INSERT INTO article_search (article_search) VALUES ('integrity-check')");
    }

    @Test
    void aStubThatIsFilledInIsFound() {
        article("<b>", "Re: Lighthouse", "Ada <ada@example.org>", null, "<a>", DAY);
        threadService.recomputeGroup(groupId);
        int stubId = idOf("<a>");
        assertThat(found("lighthouse")).hasSize(1);

        database.update(ARTICLE).set(ARTICLE.IS_STUB, false).set(ARTICLE.SUBJECT, "Lighthouse")
                .set(ARTICLE.FROM, "Ada <ada@example.org>").where(ARTICLE.ID.eq(stubId)).execute();
        locate(stubId, groupId);

        assertThat(found("lighthouse")).hasSize(2).contains(stubId);
    }

    // The query

    @Test
    void operatorsOfTheIndexAreSearchedAsText(CapturedOutput output) {
        int articleId = article("<a>", "NEAR and far", "Ada <ada@example.org>", "subject: a (b) c* AND d");

        assertThat(found("NEAR")).containsExactly(articleId);
        assertThat(found("AND")).containsExactly(articleId);
        assertThat(found("far AND")).containsExactly(articleId);
        assertThat(found("subject:")).containsExactly(articleId);
        assertThat(found("subject:missing")).isEmpty();
        assertThat(found("(b)")).containsExactly(articleId);
        assertThat(found("c*")).containsExactly(articleId);
        assertThat(found("fa*")).as("no prefix search").isEmpty();
        assertThat(found("NEAR(far and)")).isEmpty();
        assertThat(found("far OR missing")).isEmpty();
        assertThat(found("far NOT missing")).isEmpty();
        assertThat(found("far -and")).containsExactly(articleId);
        assertThat(found("\"\"far\"\"")).containsExactly(articleId);
        assertThat(found("far \" * : ( ) ^")).as("punctuation alone is no word").containsExactly(articleId);
        assertThat(found("* : ( )")).as("nothing to search for").isEmpty();
        assertThat(found("'; DROP TABLE article; --")).isEmpty();
        assertThat(output).as("the query is not logged").doesNotContain("DROP TABLE");
    }

    @Test
    void anEmptyOrTooLongQueryIsRejected() {
        assertRejected(Map.of(), "q");
        assertRejected(Map.of("q", ""), "q");
        assertRejected(Map.of("q", "   "), "q");
        assertRejected(Map.of("q", "\"\" \""), "q");
        assertRejected(Map.of("q", "a".repeat(201)), "q");
        assertRejected(Map.of("q", "a b c d e f g h i j k"), "q");
        assertRejected(Map.of("q", "word", "limit", "0"), "limit");
        assertRejected(Map.of("q", "word", "limit", "101"), "limit");
        assertRejected(Map.of("q", "word", "cursor", "x"), "cursor");
        assertRejected(Map.of("q", "word", "cursor", "-1"), "cursor");
        assertThat(browser.get("/api/search", Map.of("q", "a".repeat(200)))).hasStatusOk();
        assertThat(browser.get("/api/search", Map.of("q", "a b c d e f g h i \"j k\""))).hasStatusOk();
    }

    // Excerpt

    @Test
    void theExcerptIsTheTextAroundTheWordsFoundWithTheWordsMarked() {
        String filler = "word ".repeat(60);
        article("<a>", "Hello", "Ada <ada@example.org>", filler + "\nthe Lighthouse keeper\nis here. " + filler);

        JsonNode excerpt = search("lighthouse keeper").get("results").get(0).get("excerpt");

        List<String> matches = new ArrayList<>();
        StringBuilder text = new StringBuilder();
        excerpt.forEach(part -> {
            text.append(part.get("text").asString());
            if (part.get("match").asBoolean()) {
                matches.add(part.get("text").asString());
            }
        });
        assertThat(matches).containsExactly("Lighthouse", "keeper");
        assertThat(text.toString()).startsWith("...").endsWith("...").contains("the Lighthouse keeper is here.")
                .doesNotContain("\n").doesNotContain(SearchRepository.MATCH_START)
                .doesNotContain(SearchRepository.MATCH_END);
        assertThat(text.length()).isLessThan(250);
    }

    @Test
    void withoutAMatchInTheTextTheExcerptIsItsStartAndWithoutTextThereIsNone() {
        article("<a>", "Lighthouse", "Ada <ada@example.org>", "> a quoted line\nMy own   words.\n-- \nAda");
        article("<b>", "Re: Lighthouse", "Ada <ada@example.org>", null);

        JsonNode results = search("lighthouse").get("results");

        Map<String, JsonNode> excerptBySubject = new LinkedHashMap<>();
        results.forEach(result -> excerptBySubject.put(result.get("subject").asString(), result.get("excerpt")));
        JsonNode startOfText = excerptBySubject.get("Lighthouse");
        assertThat(startOfText).hasSize(1);
        assertThat(startOfText.get(0).get("text").asString()).isEqualTo("My own words.");
        assertThat(startOfText.get(0).get("match").asBoolean()).isFalse();
        assertThat(excerptBySubject.get("Re: Lighthouse").isNull()).isTrue();
    }

    // Paging

    @Test
    void theResultsArePagedWithTheCursor() {
        List<Integer> articleIds = new ArrayList<>();
        for (int number = 1; number <= 5; number++) {
            articleIds.add(article("<a" + number + ">", "Lighthouse", "Ada <ada@example.org>", null));
        }

        JsonNode firstPage = search(Map.of("q", "lighthouse", "limit", "2"));
        JsonNode secondPage = search(Map.of("q", "lighthouse", "limit", "2",
                "cursor", firstPage.get("nextCursor").asString()));
        JsonNode lastPage = search(Map.of("q", "lighthouse", "limit", "2",
                "cursor", secondPage.get("nextCursor").asString()));

        List<Integer> walked = new ArrayList<>();
        walked.addAll(ids(firstPage));
        walked.addAll(ids(secondPage));
        walked.addAll(ids(lastPage));
        assertThat(ids(firstPage)).hasSize(2);
        assertThat(ids(lastPage)).hasSize(1);
        assertThat(lastPage.get("nextCursor").isNull()).isTrue();
        assertThat(walked).containsExactlyInAnyOrderElementsOf(articleIds);
        assertThat(search(Map.of("q", "lighthouse", "limit", "5")).get("nextCursor").isNull())
                .as("a full last page has no next page").isTrue();
        assertThat(ids(search(Map.of("q", "lighthouse")))).as("50 by default").hasSize(5);
    }

    @Test
    void theSearchNeedsALogin() {
        assertThat(new TestBrowser(mvc).get("/api/search", Map.of("q", "word")))
                .hasStatus(HttpStatus.UNAUTHORIZED);
    }

    private List<Integer> found(String query) {
        return ids(search(query));
    }

    private JsonNode search(String query) {
        return search(Map.of("q", query));
    }

    private JsonNode search(Map<String, String> parameters) {
        MvcTestResult result = browser.get("/api/search", parameters);
        assertThat(result).as(parameters.toString()).hasStatusOk();
        return body(result);
    }

    private static List<Integer> ids(JsonNode page) {
        List<Integer> articleIds = new ArrayList<>();
        page.get("results").forEach(result -> articleIds.add(result.get("articleId").asInt()));
        return articleIds;
    }

    private void assertRejected(Map<String, String> parameters, String field) {
        MvcTestResult result = browser.get("/api/search", parameters);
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

    private List<Integer> readArticleIds() {
        return TestReadState.readArticleIds(database);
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

    /** An article of the first group that begins a thread. */
    private int article(String messageId, String subject, String from, String bodyText) {
        return article(messageId, subject, from, bodyText, null, DAY);
    }

    private int article(String messageId, String subject, String from, String bodyText, String references,
            Long date) {
        return articleIn(groupId, messageId, subject, from, bodyText, references, date);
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

    private int idOf(String messageId) {
        return database.select(ARTICLE.ID).from(ARTICLE).where(ARTICLE.MESSAGE_ID.eq(messageId))
                .fetchSingle(ARTICLE.ID);
    }
}
