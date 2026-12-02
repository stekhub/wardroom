package io.github.stekhub.wardroom.articles.internal;

import static io.github.stekhub.wardroom.jooq.Tables.ARTICLE;
import static io.github.stekhub.wardroom.jooq.Tables.ARTICLE_CONTENT;
import static io.github.stekhub.wardroom.jooq.Tables.ARTICLE_LOCATION;
import static io.github.stekhub.wardroom.jooq.Tables.NEWSGROUP;
import static io.github.stekhub.wardroom.jooq.Tables.SUBSCRIPTION;

import io.github.stekhub.wardroom.groups.UnreadLocations;
import io.github.stekhub.wardroom.ignoring.IgnoreFilters;
import io.github.stekhub.wardroom.jooq.tables.Article;
import io.github.stekhub.wardroom.jooq.tables.ArticleLocation;
import io.github.stekhub.wardroom.jooq.tables.Newsgroup;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.Table;
import org.jooq.impl.DSL;
import org.springframework.stereotype.Repository;

/**
 * The full-text search over the cached articles (spec 016). The index is the FTS5 table {@code article_search},
 * which is not part of the generated database code; the parts of the query that use it are written as SQL here
 * and nowhere else.
 */
@Repository
@RequiredArgsConstructor
class SearchRepository {

    /** Around a word that was found in the text. Control characters, which the text of an article does not have. */
    static final String MATCH_START = "\u0001";
    static final String MATCH_END = "\u0002";

    /** Where the text goes on before or after the excerpt. */
    static final String OMISSION = "...";

    /** How many words of the text an excerpt around a match has. */
    private static final int SNIPPET_WORDS = 24;

    /** How much of the text is read for an excerpt from its start; see {@code ThreadListRepository}. */
    private static final int EXCERPT_SOURCE_LENGTH = 20_000;

    private static final Table<?> ARTICLE_SEARCH = DSL.table(DSL.name("article_search"));

    /** The row of the index is the article. */
    private static final Field<Integer> SEARCH_ROW = DSL.field("article_search.rowid", Integer.class);

    /**
     * Smaller is better. The weights are those of the columns of the index: a match in the subject counts more
     * than one in the author, and that more than one in the text.
     */
    private static final Field<Double> RANK = DSL.field("bm25(article_search, 3.0, 2.0, 1.0)", Double.class);

    /** Column 2 of the index is the text. Without a match there, the index returns the text without markers. */
    private static final Field<String> SNIPPET = DSL.field("snippet(article_search, 2, {0}, {1}, {2}, {3})",
            String.class, DSL.inline(MATCH_START), DSL.inline(MATCH_END), DSL.inline(OMISSION),
            DSL.inline(SNIPPET_WORDS));

    private final DSLContext database;

    /**
     * An article that was found.
     *
     * @param threadRootId the topmost article of its thread
     * @param subject      untrusted text, or {@code null}
     * @param from         untrusted text, or {@code null}
     * @param date         in UTC milliseconds, or {@code null} when it cannot be read
     * @param snippet      a part of the cached text with {@link #MATCH_START} and {@link #MATCH_END} around the
     *                     words that were found; without markers when the text has none of them; {@code null}
     *                     without cached text
     * @param textStart    the beginning of the cached text, or {@code null}
     */
    record FoundArticle(long articleId, long groupId, String groupName, long threadRootId, String subject,
                        String from, String authorKey, Long date, boolean unread, String snippet,
                        String textStart) {
    }

    /**
     * The articles that match, the best match first: articles that are no stubs and are located in a subscribed
     * group. Left out are the articles of ignored authors, of ignored threads, and of threads that an ignored word
     * hides in the list of the group the result names (spec 010, 023).
     *
     * @param matchExpression the query as an expression of the index, from {@link SearchQuery#toMatchExpression}
     * @param searchedGroupId the subscribed group whose articles are searched, or {@code null} for all of them
     * @param offset          how many results come before the page
     * @param limit           how many results are returned at most
     */
    List<FoundArticle> find(String matchExpression, Integer searchedGroupId, int offset, int limit) {
        // An article without a place yet is a thread of its own until it is threaded.
        Field<Integer> threadRoot = DSL.coalesce(ARTICLE.THREAD_ROOT_ID, ARTICLE.ID);
        Field<Integer> groupId = firstSubscribedGroup(searchedGroupId);
        Field<Boolean> unread = DSL.field(UnreadLocations.unreadArticle(ARTICLE.ID));

        Table<?> matches = database.select(
                        ARTICLE.ID.as("article_id"),
                        groupId.as("group_id"),
                        threadRoot.as("thread_root"),
                        ARTICLE.SUBJECT.as("subject"),
                        ARTICLE.FROM.as("from"),
                        ARTICLE.AUTHOR_KEY.as("author_key"),
                        ARTICLE.DATE.as("date"),
                        unread.as("unread"),
                        SNIPPET.as("snippet"),
                        DSL.substring(ARTICLE_CONTENT.BODY_TEXT, 1, EXCERPT_SOURCE_LENGTH).as("text_start"),
                        RANK.as("rank"))
                .from(ARTICLE_SEARCH)
                .join(ARTICLE).on(ARTICLE.ID.eq(SEARCH_ROW))
                .leftJoin(ARTICLE_CONTENT).on(ARTICLE_CONTENT.ARTICLE_ID.eq(ARTICLE.ID))
                .where(DSL.condition("article_search MATCH {0}", DSL.val(matchExpression)))
                .and(ARTICLE.IS_STUB.isFalse())
                .andNot(IgnoreFilters.authorIgnored(ARTICLE.AUTHOR_KEY))
                .andNot(IgnoreFilters.threadIgnored(threadRoot))
                .asTable("matches");
        Field<Integer> matchGroupId = matches.field("group_id", Integer.class);
        Field<Integer> matchThreadRoot = matches.field("thread_root", Integer.class);
        Field<Integer> matchArticleId = matches.field("article_id", Integer.class);
        Field<Double> matchRank = matches.field("rank", Double.class);

        return database.select(matchArticleId, matchGroupId, NEWSGROUP.NAME, matchThreadRoot,
                        matches.field("subject", String.class), matches.field("from", String.class),
                        matches.field("author_key", String.class), matches.field("date", Long.class),
                        matches.field("unread", Boolean.class), matches.field("snippet", String.class),
                        matches.field("text_start", String.class))
                .from(matches)
                // Without a subscribed group there is no group ID, and the article is left out.
                .join(NEWSGROUP).on(NEWSGROUP.ID.eq(matchGroupId))
                .where(DSL.not(IgnoreFilters.subjectIgnored(cardSubjectWords(matchThreadRoot, matchGroupId),
                        matchGroupId)))
                .orderBy(matchRank, matchArticleId.desc())
                .limit(limit)
                .offset(offset)
                .fetch(row -> new FoundArticle(row.value1(), row.value2(), row.value3(), row.value4(),
                        row.value5(), row.value6(), row.value7(), row.value8(), Boolean.TRUE.equals(row.value9()),
                        row.value10(), row.value11()));
    }

    boolean isSubscribed(int groupId) {
        return database.fetchExists(SUBSCRIPTION, SUBSCRIPTION.NEWSGROUP_ID.eq(groupId));
    }

    /**
     * The first subscribed group by name where the article is located, so a crossposted article has one group.
     * With a searched group it is that group, and empty for an article that is not located there.
     */
    private static Field<Integer> firstSubscribedGroup(Integer searchedGroupId) {
        ArticleLocation location = ARTICLE_LOCATION.as("result_location");
        Newsgroup group = NEWSGROUP.as("result_group");
        return DSL.field(DSL.select(group.ID)
                .from(location)
                .join(group).on(group.ID.eq(location.NEWSGROUP_ID))
                .join(SUBSCRIPTION).on(SUBSCRIPTION.NEWSGROUP_ID.eq(group.ID))
                .where(location.ARTICLE_ID.eq(ARTICLE.ID))
                .and(searchedGroupId == null ? DSL.noCondition() : group.ID.eq(searchedGroupId))
                .orderBy(group.NAME, group.ID)
                .limit(1));
    }

    /**
     * The subject words of the card article of a thread in a group: the thread root when it is located in the group,
     * otherwise the oldest article there, as in the thread list.
     */
    private static Field<String> cardSubjectWords(Field<Integer> threadRootId, Field<Integer> groupId) {
        Article cardArticle = ARTICLE.as("card_article");
        ArticleLocation cardLocation = ARTICLE_LOCATION.as("card_location");
        Condition ofThread = cardArticle.THREAD_ROOT_ID.eq(threadRootId).or(cardArticle.ID.eq(threadRootId));
        return DSL.field(DSL.select(cardArticle.SUBJECT_WORDS)
                .from(cardLocation)
                .join(cardArticle).on(cardArticle.ID.eq(cardLocation.ARTICLE_ID))
                .where(cardLocation.NEWSGROUP_ID.eq(groupId))
                .and(ofThread)
                .and(cardArticle.IS_STUB.isFalse())
                .orderBy(DSL.when(cardArticle.ID.eq(threadRootId), 0).otherwise(1),
                        DSL.when(cardArticle.DATE.isNull(), 1).otherwise(0),
                        cardArticle.DATE,
                        cardLocation.ARTICLE_NUMBER)
                .limit(1));
    }
}
