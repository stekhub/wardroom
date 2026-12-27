package io.github.stekhub.wardroom.articles.internal;

import static io.github.stekhub.wardroom.jooq.Tables.APP_SETTING;
import static io.github.stekhub.wardroom.jooq.Tables.ARTICLE;
import static io.github.stekhub.wardroom.jooq.Tables.ARTICLE_LOCATION;
import static io.github.stekhub.wardroom.jooq.Tables.THREAD_SUMMARY;

import io.github.stekhub.wardroom.jooq.tables.Article;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.Record7;
import org.jooq.Select;
import org.jooq.Table;
import org.jooq.impl.DSL;
import org.springframework.stereotype.Repository;

/**
 * Database access for the stored threads of the groups (ADR 0042): one row of {@code thread_summary} per thread and
 * group, with what the thread list sorts by.
 *
 * <ul>
 * <li>A row is never changed in part. The rows of the threads that changed are computed again from the articles
 * and their locations, so a row cannot drift.</li>
 * <li>Code that changes the thread root of articles runs the change through {@link #changing}; code that adds or
 * removes locations calls {@link #recompute} for the threads it touched.</li>
 * <li>When the thread root or the card article of a row is deleted, the database deletes the row.</li>
 * <li>No ignore rule is looked at here. What the owner ignores is left out when the list is read.</li>
 * </ul>
 */
@Repository
@RequiredArgsConstructor
class ThreadSummaryRepository {

    /** Stands for "no date" in the two date columns, so a thread without a date sorts as the oldest (spec 008). */
    static final long NO_DATE = Long.MIN_VALUE;

    /** SQLite takes a limited number of values in one statement; lists of IDs are split into parts of this size. */
    private static final int MAX_VALUES_PER_STATEMENT = 400;

    /** The key in {@code app_setting} under which the builder of the rows is stored. */
    static final String BUILT_BY_KEY = "thread_summary.built_by";

    /** An article without a place yet is a thread of its own until it is threaded. */
    private static final Field<Integer> THREAD_ROOT = DSL.coalesce(ARTICLE.THREAD_ROOT_ID, ARTICLE.ID);

    private final DSLContext database;

    /** A thread in a group. */
    record ThreadKey(int groupId, int threadRootId) {
    }

    /** @return the threads the articles are in, in every group they are located in */
    Set<ThreadKey> findThreadsOf(Collection<? extends Number> articleIds) {
        Set<ThreadKey> threadKeys = new HashSet<>();
        for (List<Integer> part : parts(articleIds)) {
            database.selectDistinct(ARTICLE_LOCATION.NEWSGROUP_ID, THREAD_ROOT)
                    .from(ARTICLE)
                    // A cross join keeps the order for SQLite: the articles first, then their locations.
                    .crossJoin(ARTICLE_LOCATION)
                    .where(ARTICLE.ID.in(part))
                    .and(ARTICLE_LOCATION.ARTICLE_ID.eq(ARTICLE.ID))
                    .forEach(row -> threadKeys.add(new ThreadKey(row.value1(), row.value2())));
        }
        return threadKeys;
    }

    /**
     * @return the threads of the group that the articles are in. An article does not have to be located in the
     *         group: it may just have lost its location there
     */
    Set<ThreadKey> findThreadsOf(long groupId, Collection<? extends Number> articleIds) {
        Set<ThreadKey> threadKeys = new HashSet<>();
        for (List<Integer> part : parts(articleIds)) {
            database.selectDistinct(THREAD_ROOT)
                    .from(ARTICLE)
                    .where(ARTICLE.ID.in(part))
                    .forEach(row -> threadKeys.add(new ThreadKey((int) groupId, row.value1())));
        }
        return threadKeys;
    }

    /**
     * Runs a change of the thread root, the date or the stub mark of articles, and computes the rows of the threads
     * again that the articles were in before and are in afterwards. To be called in a transaction.
     */
    void changing(Collection<? extends Number> articleIds, Runnable change) {
        Set<ThreadKey> threadKeys = findThreadsOf(articleIds);
        change.run();
        threadKeys.addAll(findThreadsOf(articleIds));
        recompute(threadKeys);
    }

    /**
     * Computes the rows of the threads again from the articles and their locations. A thread that has no article
     * left in its group loses its row. To be called in a transaction.
     */
    void recompute(Collection<ThreadKey> threadKeys) {
        Map<Integer, List<Integer>> threadRootsByGroup = new HashMap<>();
        for (ThreadKey threadKey : threadKeys) {
            threadRootsByGroup.computeIfAbsent(threadKey.groupId(), groupId -> new ArrayList<>())
                    .add(threadKey.threadRootId());
        }
        threadRootsByGroup.forEach((groupId, threadRootIds) -> {
            for (List<Integer> part : parts(threadRootIds)) {
                database.deleteFrom(THREAD_SUMMARY)
                        .where(THREAD_SUMMARY.NEWSGROUP_ID.eq(groupId))
                        .and(THREAD_SUMMARY.THREAD_ROOT_ID.in(part))
                        .execute();
                // Written so that SQLite finds the articles by their indexes and not by reading the group.
                Condition ofThreads = ARTICLE.THREAD_ROOT_ID.in(part)
                        .or(ARTICLE.THREAD_ROOT_ID.isNull().and(ARTICLE.ID.in(part)));
                insert(computed(ARTICLE_LOCATION.NEWSGROUP_ID.eq(groupId).and(ofThreads), true));
            }
        });
    }

    /** Deletes the rows of the group, before its articles are removed. */
    void deleteGroup(long groupId) {
        database.deleteFrom(THREAD_SUMMARY).where(THREAD_SUMMARY.NEWSGROUP_ID.eq((int) groupId)).execute();
    }

    /** Deletes every row, before all threads are computed again. */
    void deleteAll() {
        database.deleteFrom(THREAD_SUMMARY).execute();
    }

    /** Computes every row of the group again. It reads all articles of the group. To be called in a transaction. */
    void rebuildGroup(long groupId) {
        deleteGroup(groupId);
        insert(computed(ARTICLE_LOCATION.NEWSGROUP_ID.eq((int) groupId), false));
    }

    /** @return the groups that have an article located in them or a row here, lowest first */
    List<Long> findGroupsToRebuild() {
        return database.select(ARTICLE_LOCATION.NEWSGROUP_ID)
                .from(ARTICLE_LOCATION)
                .union(DSL.select(THREAD_SUMMARY.NEWSGROUP_ID).from(THREAD_SUMMARY))
                .fetch(row -> row.value1().longValue())
                .stream().sorted().toList();
    }

    /** @return the version of Wardroom that built the rows last, "migration" after the migration, or {@code null} */
    String findBuiltBy() {
        return database.select(APP_SETTING.VALUE)
                .from(APP_SETTING)
                .where(APP_SETTING.KEY.eq(BUILT_BY_KEY))
                .fetchOne(APP_SETTING.VALUE);
    }

    void storeBuiltBy(String version) {
        database.insertInto(APP_SETTING, APP_SETTING.KEY, APP_SETTING.VALUE)
                .values(BUILT_BY_KEY, version)
                .onConflict(APP_SETTING.KEY)
                .doUpdate()
                .set(APP_SETTING.VALUE, version)
                .execute();
    }

    private void insert(Select<Record7<Integer, Integer, Integer, Long, Long, Long, Long>> computed) {
        database.insertInto(THREAD_SUMMARY, THREAD_SUMMARY.NEWSGROUP_ID, THREAD_SUMMARY.THREAD_ROOT_ID,
                        THREAD_SUMMARY.CARD_ARTICLE_ID, THREAD_SUMMARY.CARD_NUMBER, THREAD_SUMMARY.CARD_DATE,
                        THREAD_SUMMARY.MESSAGE_COUNT, THREAD_SUMMARY.LATEST_ACTIVITY)
                .select(computed)
                .execute();
    }

    /**
     * The rows as the articles and their locations say them (spec 006, "A thread in a group").
     *
     * @param which         the locations and articles that are looked at; it has to take whole threads of a group
     * @param articlesFirst whether SQLite goes from the articles to their locations, for a few threads, or from
     *                      the locations to their articles, for whole groups
     */
    private Select<Record7<Integer, Integer, Integer, Long, Long, Long, Long>> computed(Condition which,
            boolean articlesFirst) {
        // The card article: the thread root when it is among these articles, otherwise the oldest of them.
        Field<Integer> position = DSL.rowNumber().over()
                .partitionBy(ARTICLE_LOCATION.NEWSGROUP_ID, THREAD_ROOT)
                .orderBy(DSL.when(ARTICLE.ID.eq(THREAD_ROOT), 0).otherwise(1),
                        DSL.when(ARTICLE.DATE.isNull(), 1).otherwise(0),
                        ARTICLE.DATE,
                        ARTICLE_LOCATION.ARTICLE_NUMBER);
        Table<?> source = articlesFirst
                ? ARTICLE.crossJoin(ARTICLE_LOCATION)
                : ARTICLE_LOCATION.crossJoin(ARTICLE);
        Table<?> located = database.select(
                        ARTICLE_LOCATION.NEWSGROUP_ID.as("newsgroup_id"),
                        THREAD_ROOT.as("thread_root"),
                        ARTICLE.ID.as("article_id"),
                        ARTICLE_LOCATION.ARTICLE_NUMBER.as("article_number"),
                        // A bind value: SQLite reads the lowest number as a floating-point value when it stands in the statement.
                        DSL.coalesce(ARTICLE.DATE, DSL.val(NO_DATE)).as("card_date"),
                        DSL.count().over().partitionBy(ARTICLE_LOCATION.NEWSGROUP_ID, THREAD_ROOT)
                                .cast(Long.class).as("message_count"),
                        DSL.coalesce(DSL.max(ARTICLE.DATE).over()
                                .partitionBy(ARTICLE_LOCATION.NEWSGROUP_ID, THREAD_ROOT), DSL.val(NO_DATE))
                                .as("latest_activity"),
                        position.as("position"))
                .from(source)
                .where(ARTICLE_LOCATION.ARTICLE_ID.eq(ARTICLE.ID))
                .and(ARTICLE.IS_STUB.isFalse())
                .and(which)
                .asTable("located");
        return database.select(located.field("newsgroup_id", Integer.class),
                        located.field("thread_root", Integer.class),
                        located.field("article_id", Integer.class),
                        located.field("article_number", Long.class),
                        located.field("card_date", Long.class),
                        located.field("message_count", Long.class),
                        located.field("latest_activity", Long.class))
                .from(located)
                .where(located.field("position", Integer.class).eq(1));
    }

    /**
     * The subject words of the card article of a thread in a group, for a query over articles of several threads.
     * To look for the card article among the articles would read the whole thread for every row of that query.
     */
    static Field<String> cardSubjectWords(Field<Integer> threadRootId, Field<Integer> groupId) {
        Article cardArticle = ARTICLE.as("card_article");
        return DSL.field(DSL.select(cardArticle.SUBJECT_WORDS)
                .from(THREAD_SUMMARY)
                .crossJoin(cardArticle)
                .where(THREAD_SUMMARY.NEWSGROUP_ID.eq(groupId))
                .and(THREAD_SUMMARY.THREAD_ROOT_ID.eq(threadRootId))
                .and(cardArticle.ID.eq(THREAD_SUMMARY.CARD_ARTICLE_ID)));
    }

    private static List<List<Integer>> parts(Collection<? extends Number> values) {
        List<Integer> all = values.stream().map(Number::intValue).distinct().toList();
        List<List<Integer>> parts = new ArrayList<>();
        for (int start = 0; start < all.size(); start += MAX_VALUES_PER_STATEMENT) {
            parts.add(all.subList(start, Math.min(start + MAX_VALUES_PER_STATEMENT, all.size())));
        }
        return parts;
    }
}
