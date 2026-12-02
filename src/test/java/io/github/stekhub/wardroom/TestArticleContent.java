package io.github.stekhub.wardroom;

import static io.github.stekhub.wardroom.jooq.Tables.ARTICLE_CONTENT;

import io.github.stekhub.wardroom.jooq.tables.records.ArticleContentRecord;
import org.jooq.DSLContext;

/**
 * The cached content of articles for tests that store their articles themselves (ADR 0041): it is a row of
 * {@code article_content}.
 */
public final class TestArticleContent {

    private TestArticleContent() {
    }

    /** Stores content as a fetch does, in place of content the article may have. */
    public static void store(DSLContext database, int articleId, String rawHeaders, String bodyText) {
        database.deleteFrom(ARTICLE_CONTENT).where(ARTICLE_CONTENT.ARTICLE_ID.eq(articleId)).execute();
        database.insertInto(ARTICLE_CONTENT)
                .set(ARTICLE_CONTENT.ARTICLE_ID, articleId)
                .set(ARTICLE_CONTENT.RAW_HEADERS, rawHeaders)
                .set(ARTICLE_CONTENT.BODY_TEXT, bodyText)
                .set(ARTICLE_CONTENT.OMITTED_PARTS, "[]")
                .set(ARTICLE_CONTENT.FETCHED_AT, 1L)
                .execute();
    }

    /** @return the cached content of the article, or {@code null} */
    public static ArticleContentRecord find(DSLContext database, int articleId) {
        return database.selectFrom(ARTICLE_CONTENT).where(ARTICLE_CONTENT.ARTICLE_ID.eq(articleId)).fetchOne();
    }

    /** @return whether the article has cached content */
    public static boolean exists(DSLContext database, int articleId) {
        return database.fetchExists(ARTICLE_CONTENT, ARTICLE_CONTENT.ARTICLE_ID.eq(articleId));
    }

    /** @return the date the content has of its article, or {@code null} */
    public static Long articleDate(DSLContext database, int articleId) {
        return database.select(ARTICLE_CONTENT.ARTICLE_DATE)
                .from(ARTICLE_CONTENT)
                .where(ARTICLE_CONTENT.ARTICLE_ID.eq(articleId))
                .fetchOne(ARTICLE_CONTENT.ARTICLE_DATE);
    }
}
