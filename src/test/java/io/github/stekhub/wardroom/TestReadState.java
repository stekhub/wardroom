package io.github.stekhub.wardroom;

import static io.github.stekhub.wardroom.jooq.Tables.ARTICLE;
import static io.github.stekhub.wardroom.jooq.Tables.ARTICLE_LOCATION;

import java.util.List;
import org.jooq.DSLContext;

/**
 * The read state of articles for tests that store their articles themselves (ADR 0038): it is the {@code unread} of
 * the locations of an article.
 */
public final class TestReadState {

    private TestReadState() {
    }

    /**
     * What a test stores as {@code unread} of a new location, so its articles are unread as those of a later
     * synchronization are: a stub is never unread, and an article that has locations keeps their read state.
     */
    public static boolean ofNewLocation(DSLContext database, int articleId) {
        boolean stub = database.fetchExists(ARTICLE, ARTICLE.ID.eq(articleId).and(ARTICLE.IS_STUB.isTrue()));
        boolean located = database.fetchExists(ARTICLE_LOCATION, ARTICLE_LOCATION.ARTICLE_ID.eq(articleId));
        return !stub && (!located || isUnread(database, articleId));
    }

    /** Marks the article as read in every group, as reading it does. */
    public static void markRead(DSLContext database, int articleId) {
        database.update(ARTICLE_LOCATION)
                .set(ARTICLE_LOCATION.UNREAD, false)
                .where(ARTICLE_LOCATION.ARTICLE_ID.eq(articleId))
                .execute();
    }

    /**
     * Marks every article that has a location as unread, as if it had arrived with a later synchronization: the
     * articles of a first synchronization arrive read (ADR 0039).
     */
    public static void markAllUnread(DSLContext database) {
        database.update(ARTICLE_LOCATION)
                .set(ARTICLE_LOCATION.UNREAD, true)
                .where(ARTICLE_LOCATION.ARTICLE_ID.notIn(
                        database.select(ARTICLE.ID).from(ARTICLE).where(ARTICLE.IS_STUB.isTrue())))
                .execute();
    }

    /** @return whether the article has an unread location */
    public static boolean isUnread(DSLContext database, int articleId) {
        return database.fetchExists(ARTICLE_LOCATION,
                ARTICLE_LOCATION.ARTICLE_ID.eq(articleId).and(ARTICLE_LOCATION.UNREAD.isTrue()));
    }

    /** @return the articles that have a location and are read in all their groups, by ID */
    public static List<Integer> readArticleIds(DSLContext database) {
        return database.selectDistinct(ARTICLE_LOCATION.ARTICLE_ID)
                .from(ARTICLE_LOCATION)
                .where(ARTICLE_LOCATION.ARTICLE_ID.notIn(unreadArticleIds(database)))
                .orderBy(ARTICLE_LOCATION.ARTICLE_ID)
                .fetch(ARTICLE_LOCATION.ARTICLE_ID);
    }

    /** @return the articles that have an unread location, by ID */
    public static List<Integer> unreadArticleIds(DSLContext database) {
        return database.selectDistinct(ARTICLE_LOCATION.ARTICLE_ID)
                .from(ARTICLE_LOCATION)
                .where(ARTICLE_LOCATION.UNREAD.isTrue())
                .orderBy(ARTICLE_LOCATION.ARTICLE_ID)
                .fetch(ARTICLE_LOCATION.ARTICLE_ID);
    }

    /** @return how many locations are unread, in all groups */
    public static int unreadLocations(DSLContext database) {
        return database.fetchCount(ARTICLE_LOCATION, ARTICLE_LOCATION.UNREAD.isTrue());
    }
}
