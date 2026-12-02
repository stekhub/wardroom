package io.github.stekhub.wardroom.articles.internal;

import static io.github.stekhub.wardroom.jooq.Tables.ARTICLE;
import static io.github.stekhub.wardroom.jooq.Tables.ARTICLE_LOCATION;
import static io.github.stekhub.wardroom.jooq.Tables.NEWSGROUP;
import static io.github.stekhub.wardroom.jooq.Tables.NNTP_SERVER;
import static io.github.stekhub.wardroom.jooq.Tables.THREAD_SUMMARY;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.stekhub.wardroom.IntegrationTest;
import io.github.stekhub.wardroom.TestInstallation;
import io.github.stekhub.wardroom.TestThreadSummaries;
import java.util.List;
import java.util.Map;
import org.jooq.DSLContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

/**
 * The stored threads of the groups (ADR 0042), against the real schema: that a page of the thread list is read from
 * an index, that the rows are built again after an update, and that a row goes with its thread root.
 *
 * <p>That the rows follow every change of the articles is checked after every integration test, by
 * {@link TestThreadSummaries}.
 */
@IntegrationTest
class ThreadSummaryTest {

    private static final long DAY = 86_400_000L;

    @Autowired
    MockMvcTester mvc;

    @Autowired
    DSLContext database;

    @Autowired
    ThreadListRepository threadListRepository;

    @Autowired
    ThreadSummaryRepository threadSummaryRepository;

    @Autowired
    ThreadSummaryStartup threadSummaryStartup;

    int groupId;

    @BeforeEach
    void startWithAGroup() {
        TestInstallation.loggedInOwner(mvc, database);
        int serverId = database.insertInto(NNTP_SERVER)
                .set(NNTP_SERVER.NAME, "News")
                .set(NNTP_SERVER.HOST, "news.example.org")
                .set(NNTP_SERVER.PORT, 119)
                .set(NNTP_SERVER.TLS_MODE, "NONE")
                .set(NNTP_SERVER.AUTH_METHOD, "NONE")
                .set(NNTP_SERVER.MAX_CONNECTIONS, 2)
                .returning(NNTP_SERVER.ID)
                .fetchSingle().getId();
        groupId = database.insertInto(NEWSGROUP)
                .set(NEWSGROUP.SERVER_ID, serverId)
                .set(NEWSGROUP.NAME, "example.talk")
                .set(NEWSGROUP.POSTING_STATUS, "ALLOWED")
                .set(NEWSGROUP.LOW_WATERMARK, 1L)
                .set(NEWSGROUP.HIGH_WATERMARK, 9L)
                .returning(NEWSGROUP.ID)
                .fetchSingle().getId();
    }

    @Test
    void aPageOfEveryOrderIsReadFromTheIndexOfThatOrderWithoutSorting() {
        Map<ThreadOrder, String> indexByOrder = Map.of(
                ThreadOrder.ACTIVITY, "thread_summary_activity",
                ThreadOrder.NEWEST, "thread_summary_card_date",
                ThreadOrder.OLDEST, "thread_summary_card_date",
                ThreadOrder.UNTIL_DATE, "thread_summary_card_date",
                ThreadOrder.DISCUSSED, "thread_summary_message_count",
                ThreadOrder.LEAST_DISCUSSED, "thread_summary_message_count");
        assertThat(indexByOrder).containsOnlyKeys(ThreadOrder.values());

        indexByOrder.forEach((order, index) -> {
            Long until = order == ThreadOrder.UNTIL_DATE ? 30 * DAY : null;
            assertThat(planOfPage(order, until, null))
                    .as("the first page, order %s", order)
                    .anyMatch(step -> step.contains("USING INDEX " + index + " (newsgroup_id=?"))
                    .noneMatch(step -> step.contains("TEMP B-TREE"));
            assertThat(planOfPage(order, until, new ThreadCursor(order, 5 * DAY, 4 * DAY, 3)))
                    .as("a later page, order %s", order)
                    // The cursor is a place in the index: the page begins there and does not read what is before.
                    .anyMatch(step -> step.contains("USING INDEX " + index + " (newsgroup_id=? AND "))
                    .noneMatch(step -> step.contains("TEMP B-TREE"));
        });
    }

    @Test
    void theNextUnreadThreadIsLookedForFromTheUnreadLocations() {
        List<String> plan = plan(threadListRepository.selectPage(groupId, ThreadOrder.ACTIVITY, null, null, null,
                true, null, 1));

        assertThat(plan).anyMatch(step -> step.contains("article_location_unread"));
    }

    @Test
    void theRowsAreBuiltAgainAfterAnUpdate() {
        int rootId = article("<a>", 1, null, DAY);
        article("<b>", 2, rootId, 2 * DAY);
        // Rows as an error in an earlier version could have left them: one missing, one with a wrong value.
        database.insertInto(THREAD_SUMMARY)
                .set(THREAD_SUMMARY.NEWSGROUP_ID, groupId)
                .set(THREAD_SUMMARY.THREAD_ROOT_ID, rootId)
                .set(THREAD_SUMMARY.CARD_ARTICLE_ID, rootId)
                .set(THREAD_SUMMARY.CARD_NUMBER, 1L)
                .set(THREAD_SUMMARY.CARD_DATE, DAY)
                .set(THREAD_SUMMARY.MESSAGE_COUNT, 7L)
                .set(THREAD_SUMMARY.LATEST_ACTIVITY, DAY)
                .execute();
        threadSummaryRepository.storeBuiltBy("0.0.1");

        threadSummaryStartup.rebuild("9.9.9");

        assertThat(database.select(THREAD_SUMMARY.MESSAGE_COUNT, THREAD_SUMMARY.LATEST_ACTIVITY)
                .from(THREAD_SUMMARY).fetchOne())
                .satisfies(row -> {
                    assertThat(row.value1()).isEqualTo(2L);
                    assertThat(row.value2()).isEqualTo(2 * DAY);
                });
        assertThat(TestThreadSummaries.missingRows(database)).isEmpty();
        assertThat(threadSummaryRepository.findBuiltBy()).isEqualTo("9.9.9");
    }

    @Test
    void rightAfterTheMigrationOnlyTheVersionIsStored() {
        threadSummaryRepository.storeBuiltBy(ThreadSummaryStartup.BUILT_BY_MIGRATION);

        threadSummaryStartup.rebuildAfterAnUpdate();

        String builtBy = threadSummaryRepository.findBuiltBy();
        assertThat(builtBy).isNotEqualTo(ThreadSummaryStartup.BUILT_BY_MIGRATION);
        // With the version stored, the next start does nothing.
        threadSummaryStartup.rebuildAfterAnUpdate();
        assertThat(threadSummaryRepository.findBuiltBy()).isEqualTo(builtBy);
    }

    @Test
    void aStoredThreadGoesWithItsThreadRoot() {
        int rootId = article("<a>", 1, null, DAY);
        TestThreadSummaries.rebuild(database);
        assertThat(database.fetchCount(THREAD_SUMMARY)).isEqualTo(1);

        database.deleteFrom(ARTICLE_LOCATION).where(ARTICLE_LOCATION.ARTICLE_ID.eq(rootId)).execute();
        database.deleteFrom(ARTICLE).where(ARTICLE.ID.eq(rootId)).execute();

        assertThat(database.fetchCount(THREAD_SUMMARY)).isZero();
    }

    @Test
    void aThreadWithoutADateIsStoredWithTheLowestNumberAndReadAsUndated() {
        int articleId = article("<a>", 1, null, null);
        TestThreadSummaries.rebuild(database);

        assertThat(database.select(THREAD_SUMMARY.CARD_DATE, THREAD_SUMMARY.LATEST_ACTIVITY)
                .from(THREAD_SUMMARY).fetchOne())
                .satisfies(row -> {
                    assertThat(row.value1()).isEqualTo(Long.MIN_VALUE);
                    assertThat(row.value2()).isEqualTo(Long.MIN_VALUE);
                });
        // The same through the code that writes the rows: the number must not become a floating-point value.
        threadSummaryRepository.recompute(threadSummaryRepository.findThreadsOf(List.of(articleId)));
        assertThat(TestThreadSummaries.missingRows(database)).isEmpty();
        assertThat(threadListRepository.findCards(groupId, ThreadOrder.ACTIVITY, null, null, null, 10))
                .singleElement()
                .satisfies(card -> {
                    assertThat(card.latestActivity()).isNull();
                    assertThat(card.date()).isNull();
                    assertThat(card.messageCount()).isEqualTo(1);
                });
    }

    private List<String> planOfPage(ThreadOrder order, Long until, ThreadCursor cursor) {
        return plan(threadListRepository.selectPage(groupId, order, until, null, cursor, false, null, 25));
    }

    private List<String> plan(org.jooq.Select<?> select) {
        return database.fetch("EXPLAIN QUERY PLAN " + database.renderInlined(select))
                .getValues("detail", String.class);
    }

    /** Stores an article of the group that is threaded already, as the synchronization leaves it. */
    private int article(String messageId, long number, Integer threadRootId, Long date) {
        int articleId = database.insertInto(ARTICLE)
                .set(ARTICLE.MESSAGE_ID, messageId)
                .set(ARTICLE.IS_STUB, false)
                .set(ARTICLE.SUBJECT, "Hello")
                .set(ARTICLE.DATE, date)
                .set(ARTICLE.PARENT_ID, threadRootId)
                .returning(ARTICLE.ID)
                .fetchSingle().getId();
        database.update(ARTICLE)
                .set(ARTICLE.THREAD_ROOT_ID, threadRootId == null ? articleId : threadRootId)
                .where(ARTICLE.ID.eq(articleId))
                .execute();
        database.insertInto(ARTICLE_LOCATION)
                .set(ARTICLE_LOCATION.NEWSGROUP_ID, groupId)
                .set(ARTICLE_LOCATION.ARTICLE_NUMBER, number)
                .set(ARTICLE_LOCATION.ARTICLE_ID, articleId)
                .execute();
        return articleId;
    }
}
