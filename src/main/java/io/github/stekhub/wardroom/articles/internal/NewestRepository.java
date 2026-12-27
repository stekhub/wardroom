package io.github.stekhub.wardroom.articles.internal;

import static io.github.stekhub.wardroom.jooq.Tables.ARTICLE;
import static io.github.stekhub.wardroom.jooq.Tables.ARTICLE_CONTENT;
import static io.github.stekhub.wardroom.jooq.Tables.ARTICLE_LOCATION;
import static io.github.stekhub.wardroom.jooq.Tables.NEWSGROUP;
import static io.github.stekhub.wardroom.jooq.Tables.SUBSCRIPTION;

import io.github.stekhub.wardroom.groups.UnreadLocations;
import io.github.stekhub.wardroom.ignoring.IgnoreFilters;
import io.github.stekhub.wardroom.jooq.tables.ArticleLocation;
import io.github.stekhub.wardroom.jooq.tables.Newsgroup;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.Select;
import org.jooq.impl.DSL;
import org.springframework.stereotype.Repository;

/**
 * The newest articles of all subscribed groups (spec 021). The query walks the articles from the newest date on,
 * along the index of the dates, and stops when it has its page; it never sorts the articles.
 */
@Repository
@RequiredArgsConstructor
class NewestRepository {

    /** How much of the text is read for an excerpt; see {@code ThreadListRepository}. */
    private static final int EXCERPT_SOURCE_LENGTH = 20_000;

    private final DSLContext database;

    /**
     * An article of the list.
     *
     * @param groupId      the first subscribed group by name where the article is located
     * @param threadRootId the topmost article of its thread
     * @param subject      untrusted text, or {@code null}
     * @param from         untrusted text, or {@code null}
     * @param date         in UTC milliseconds
     * @param textStart    the beginning of the cached text, or {@code null}
     */
    record NewestArticle(int articleId, int groupId, int threadRootId, String subject, String from,
                         String authorKey, long date, boolean unread, String textStart) {
    }

    /**
     * The articles with a date, the newest first: articles that are no stubs and are located in a subscribed group.
     * Left out are the articles of ignored authors, of ignored threads, and of threads that an ignored word hides in
     * the list of the group the entry names (spec 010, 023).
     *
     * @param latestDate the newest date an article may have; a later one is taken for wrong
     * @param after      the last article of the page before, or {@code null} for the first page
     * @param limit      how many articles are returned at most
     */
    List<NewestArticle> find(long latestDate, NewestCursor after, int limit) {
        return database.fetch(query(latestDate, after, limit))
                .map(row -> new NewestArticle(row.get("article_id", Integer.class),
                        row.get("group_id", Integer.class), row.get("thread_root", Integer.class),
                        row.get(ARTICLE.SUBJECT), row.get(ARTICLE.FROM), row.get(ARTICLE.AUTHOR_KEY),
                        row.get(ARTICLE.DATE), Boolean.TRUE.equals(row.get("unread", Boolean.class)),
                        row.get("text_start", String.class)));
    }

    /** The query of {@link #find}; a test reads how SQLite runs it. */
    Select<?> query(long latestDate, NewestCursor after, int limit) {
        // An article without a place yet is a thread of its own until it is threaded.
        Field<Integer> threadRoot = DSL.coalesce(ARTICLE.THREAD_ROOT_ID, ARTICLE.ID);
        Field<Integer> groupId = firstSubscribedGroup();
        // The date is bounded in every case, so SQLite walks only the part of the index that is asked for, and an
        // article without a date is never read.
        Condition inRange = after == null
                ? ARTICLE.DATE.le(latestDate)
                : ARTICLE.DATE.le(Math.min(latestDate, after.date()))
                        .and(ARTICLE.DATE.lt(after.date()).or(ARTICLE.ID.lt(after.articleId())));

        return database.select(
                        ARTICLE.ID.as("article_id"),
                        groupId.as("group_id"),
                        threadRoot.as("thread_root"),
                        ARTICLE.SUBJECT,
                        ARTICLE.FROM,
                        ARTICLE.AUTHOR_KEY,
                        ARTICLE.DATE,
                        DSL.field(UnreadLocations.unreadArticle(ARTICLE.ID)).as("unread"),
                        DSL.substring(ARTICLE_CONTENT.BODY_TEXT, 1, EXCERPT_SOURCE_LENGTH).as("text_start"))
                .from(ARTICLE)
                .leftJoin(ARTICLE_CONTENT).on(ARTICLE_CONTENT.ARTICLE_ID.eq(ARTICLE.ID))
                .where(inRange)
                .and(ARTICLE.IS_STUB.isFalse())
                // Without a subscribed group the article is left out: one of a group that is being removed, or one
                // the owner posted that waits for its location.
                .and(groupId.isNotNull())
                .andNot(IgnoreFilters.authorIgnored(ARTICLE.AUTHOR_KEY))
                .andNot(IgnoreFilters.threadIgnored(threadRoot))
                .andNot(IgnoreFilters.subjectIgnored(
                        ThreadSummaryRepository.cardSubjectWords(threadRoot, groupId), groupId))
                .orderBy(ARTICLE.DATE.desc(), ARTICLE.ID.desc())
                .limit(limit);
    }

    /** @return the names of the groups, by their IDs */
    Map<Integer, String> groupNames(Collection<Integer> groupIds) {
        return database.select(NEWSGROUP.ID, NEWSGROUP.NAME)
                .from(NEWSGROUP)
                .where(NEWSGROUP.ID.in(groupIds))
                .fetchMap(NEWSGROUP.ID, NEWSGROUP.NAME);
    }

    /** The first subscribed group by name where the article is located, so a crossposted article has one group. */
    private static Field<Integer> firstSubscribedGroup() {
        ArticleLocation location = ARTICLE_LOCATION.as("entry_location");
        Newsgroup group = NEWSGROUP.as("entry_group");
        return DSL.field(DSL.select(group.ID)
                .from(location)
                .join(group).on(group.ID.eq(location.NEWSGROUP_ID))
                .join(SUBSCRIPTION).on(SUBSCRIPTION.NEWSGROUP_ID.eq(group.ID))
                .where(location.ARTICLE_ID.eq(ARTICLE.ID))
                .orderBy(group.NAME, group.ID)
                .limit(1));
    }
}
