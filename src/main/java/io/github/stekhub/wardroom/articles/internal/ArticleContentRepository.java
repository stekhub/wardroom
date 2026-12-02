package io.github.stekhub.wardroom.articles.internal;

import static io.github.stekhub.wardroom.jooq.Tables.ARTICLE;
import static io.github.stekhub.wardroom.jooq.Tables.ARTICLE_CONTENT;
import static io.github.stekhub.wardroom.jooq.Tables.ARTICLE_LOCATION;
import static io.github.stekhub.wardroom.jooq.Tables.NEWSGROUP;

import io.github.stekhub.wardroom.articles.AuthorKey;
import io.github.stekhub.wardroom.groups.UnreadLocations;
import io.github.stekhub.wardroom.ignoring.SubjectWords;
import io.github.stekhub.wardroom.articles.internal.ArticleContentExtractor.ArticleHeaders;
import io.github.stekhub.wardroom.articles.internal.ArticleContentExtractor.ExtractedContent;
import io.github.stekhub.wardroom.jooq.tables.Article;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.jooq.DSLContext;
import org.jooq.impl.DSL;
import org.springframework.stereotype.Repository;

/**
 * Database access for the content of articles and their read state (spec 007; data model). The content is a row
 * of {@code article_content}, which exists while the content is cached (ADR 0041).
 */
@Repository
@RequiredArgsConstructor
class ArticleContentRepository {

    private final DSLContext database;
    private final ThreadSummaryRepository threadSummaryRepository;

    /**
     * What is known of an article before its content is looked at.
     *
     * @param contentFetched       whether the content is cached
     * @param contentUnavailableAt when the server answered that it has no such article, or {@code null}
     */
    record ArticleState(long articleId, String messageId, boolean stub, boolean contentFetched,
                        Long contentUnavailableAt) {
    }

    /** The cached content of an article as it is stored. */
    record StoredContent(String body, boolean flowed, boolean delSp, boolean truncated, String omittedPartsJson,
                         String rawHeaders) {
    }

    Optional<ArticleState> findState(long articleId) {
        return database.select(ARTICLE.ID, ARTICLE.MESSAGE_ID, ARTICLE.IS_STUB,
                        DSL.field(DSL.exists(DSL.selectOne().from(ARTICLE_CONTENT)
                                .where(ARTICLE_CONTENT.ARTICLE_ID.eq(ARTICLE.ID)))),
                        ARTICLE.CONTENT_UNAVAILABLE_AT)
                .from(ARTICLE)
                .where(ARTICLE.ID.eq((int) articleId))
                .fetchOptional(row -> new ArticleState(row.value1(), row.value2(),
                        Boolean.TRUE.equals(row.value3()), Boolean.TRUE.equals(row.value4()), row.value5()));
    }

    /** @return the cached content, or empty when the article has none */
    Optional<StoredContent> findContent(long articleId) {
        return database.select(ARTICLE_CONTENT.BODY_TEXT, ARTICLE_CONTENT.BODY_FLOWED, ARTICLE_CONTENT.BODY_DELSP,
                        ARTICLE_CONTENT.BODY_TRUNCATED, ARTICLE_CONTENT.OMITTED_PARTS, ARTICLE_CONTENT.RAW_HEADERS)
                .from(ARTICLE_CONTENT)
                .where(ARTICLE_CONTENT.ARTICLE_ID.eq((int) articleId))
                .fetchOptional(row -> new StoredContent(row.value1() == null ? "" : row.value1(),
                        Boolean.TRUE.equals(row.value2()), Boolean.TRUE.equals(row.value3()),
                        Boolean.TRUE.equals(row.value4()), row.value5(), row.value6() == null ? "" : row.value6()));
    }

    /**
     * @return the server that has the article: the one of a group the article is located in; for an article
     *         without a location, such as a stub, the one of a group that another article of its thread is located
     *         in. Empty when neither is known
     */
    Optional<Long> findServerId(long articleId) {
        Optional<Long> serverOfOwnLocation = database.select(NEWSGROUP.SERVER_ID)
                .from(ARTICLE_LOCATION)
                .join(NEWSGROUP).on(NEWSGROUP.ID.eq(ARTICLE_LOCATION.NEWSGROUP_ID))
                .where(ARTICLE_LOCATION.ARTICLE_ID.eq((int) articleId))
                .limit(1)
                .fetchOptional(row -> row.value1().longValue());
        if (serverOfOwnLocation.isPresent()) {
            return serverOfOwnLocation;
        }
        Article threadMember = ARTICLE.as("thread_member");
        return database.select(NEWSGROUP.SERVER_ID)
                .from(ARTICLE)
                .join(threadMember).on(threadMember.THREAD_ROOT_ID.eq(ARTICLE.THREAD_ROOT_ID))
                .join(ARTICLE_LOCATION).on(ARTICLE_LOCATION.ARTICLE_ID.eq(threadMember.ID))
                .join(NEWSGROUP).on(NEWSGROUP.ID.eq(ARTICLE_LOCATION.NEWSGROUP_ID))
                .where(ARTICLE.ID.eq((int) articleId))
                .limit(1)
                .fetchOptional(row -> row.value1().longValue());
    }

    /**
     * Stores the content, in place of content the article may have, and clears the mark that the server does not
     * have the article.
     */
    void storeContent(long articleId, ExtractedContent content, String omittedPartsJson, long fetchedAt) {
        database.insertInto(ARTICLE_CONTENT)
                .set(ARTICLE_CONTENT.ARTICLE_ID, (int) articleId)
                .set(ARTICLE_CONTENT.RAW_HEADERS, content.rawHeaders())
                .set(ARTICLE_CONTENT.BODY_TEXT, content.body())
                .set(ARTICLE_CONTENT.BODY_FLOWED, content.flowed())
                .set(ARTICLE_CONTENT.BODY_DELSP, content.delSp())
                .set(ARTICLE_CONTENT.BODY_TRUNCATED, content.truncated())
                .set(ARTICLE_CONTENT.OMITTED_PARTS, omittedPartsJson)
                .set(ARTICLE_CONTENT.FETCHED_AT, fetchedAt)
                .onConflict(ARTICLE_CONTENT.ARTICLE_ID)
                .doUpdate()
                .set(ARTICLE_CONTENT.RAW_HEADERS, content.rawHeaders())
                .set(ARTICLE_CONTENT.BODY_TEXT, content.body())
                .set(ARTICLE_CONTENT.BODY_FLOWED, content.flowed())
                .set(ARTICLE_CONTENT.BODY_DELSP, content.delSp())
                .set(ARTICLE_CONTENT.BODY_TRUNCATED, content.truncated())
                .set(ARTICLE_CONTENT.OMITTED_PARTS, omittedPartsJson)
                .set(ARTICLE_CONTENT.FETCHED_AT, fetchedAt)
                .execute();
        database.update(ARTICLE)
                .setNull(ARTICLE.CONTENT_UNAVAILABLE_AT)
                .where(ARTICLE.ID.eq((int) articleId))
                .and(ARTICLE.CONTENT_UNAVAILABLE_AT.isNotNull())
                .execute();
    }

    /**
     * Makes a stub a normal article with what its headers say. It has no place in a thread afterwards: its own
     * headers decide it now (spec 006).
     *
     * @param bytes the size of the article as it was fetched
     * @return {@code false} when the article is no stub any more, and nothing was changed
     */
    boolean fillStub(long articleId, ArticleHeaders headers, long bytes) {
        boolean[] filled = new boolean[1];
        // A stub has no location, so it is in no stored thread; this is for the case that it ever has one.
        threadSummaryRepository.changing(List.of(articleId), () -> filled[0] = fill(articleId, headers, bytes));
        return filled[0];
    }

    private boolean fill(long articleId, ArticleHeaders headers, long bytes) {
        return database.update(ARTICLE)
                .set(ARTICLE.IS_STUB, false)
                .setNull(ARTICLE.THREAD_ROOT_ID)
                .set(ARTICLE.SUBJECT, headers.subject())
                .set(ARTICLE.SUBJECT_WORDS, SubjectWords.of(headers.subject()))
                .set(ARTICLE.FROM, headers.from())
                .set(ARTICLE.AUTHOR_KEY, AuthorKey.of(headers.from()))
                .set(ARTICLE.DATE, headers.date())
                .set(ARTICLE.REFERENCES, headers.references())
                .set(ARTICLE.BYTES, bytes)
                .set(ARTICLE.LINES, headers.lines())
                .where(ARTICLE.ID.eq((int) articleId))
                .and(ARTICLE.IS_STUB.isTrue())
                .execute() > 0;
    }

    /** @return the {@code References} of the article as stored, or {@code null} */
    String findReferences(long articleId) {
        return database.select(ARTICLE.REFERENCES)
                .from(ARTICLE)
                .where(ARTICLE.ID.eq((int) articleId))
                .fetchOne(ARTICLE.REFERENCES);
    }

    void markUnavailable(long articleId, long attemptedAt) {
        database.update(ARTICLE)
                .set(ARTICLE.CONTENT_UNAVAILABLE_AT, attemptedAt)
                .where(ARTICLE.ID.eq((int) articleId))
                .execute();
    }

    /**
     * Marks the article as read in every group it is located in (ADR 0038). An article that is read already stays
     * as it is; an article without a location, as a stub, has nothing to mark.
     */
    void markRead(long articleId) {
        database.update(ARTICLE_LOCATION)
                .set(ARTICLE_LOCATION.UNREAD, false)
                .where(ARTICLE_LOCATION.ARTICLE_ID.eq((int) articleId))
                .and(UnreadLocations.unread(ARTICLE_LOCATION))
                .execute();
    }

    /**
     * Marks the article as unread in every group it is located in (spec 014). An article without a location stays
     * read (ADR 0038).
     */
    void markUnread(long articleId) {
        database.update(ARTICLE_LOCATION)
                .set(ARTICLE_LOCATION.UNREAD, true)
                .where(ARTICLE_LOCATION.ARTICLE_ID.eq((int) articleId))
                .execute();
    }
}
