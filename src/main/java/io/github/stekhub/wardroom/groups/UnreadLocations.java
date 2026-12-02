package io.github.stekhub.wardroom.groups;

import static io.github.stekhub.wardroom.jooq.Tables.ARTICLE_LOCATION;

import io.github.stekhub.wardroom.jooq.tables.ArticleLocation;
import org.jooq.Condition;
import org.jooq.Field;
import org.jooq.Table;
import org.jooq.impl.DSL;

/**
 * The read state of articles as parts of a query (ADR 0038). An article is unread in a group while its location
 * there is marked {@code unread}; an article without a location counts as read.
 *
 * <p>All locations of an article are written together, so they agree. Code that marks an article as read or unread
 * marks every location of it.
 */
public final class UnreadLocations {

    /** The index that holds only the unread locations, by group. */
    private static final String INDEX_OF_UNREAD = "article_location_unread";

    private UnreadLocations() {
    }

    /**
     * @return whether the location is unread. The condition is written as {@code unread = 1}, with the number in the
     *         statement: only then SQLite knows that the index of the unread locations has every row that is asked
     *         for
     */
    public static Condition unread(ArticleLocation location) {
        return DSL.condition("{0} = 1", location.UNREAD);
    }

    /**
     * @param articleId the ID of an article
     * @return whether the article is unread: it has an unread location
     */
    public static Condition unreadArticle(Field<Integer> articleId) {
        ArticleLocation location = ARTICLE_LOCATION.as("unread_location");
        return DSL.exists(DSL.selectOne()
                .from(location)
                .where(location.ARTICLE_ID.eq(articleId))
                .and(unread(location)));
    }

    /**
     * The table of the locations for a query that asks for the unread locations of one group: SQLite is told to
     * read the index of the unread locations, so the query costs as much as the group has unread articles and not
     * as much as it has articles. The fields are those of {@code ARTICLE_LOCATION}.
     *
     * <p>The query must have {@link #unread} of {@code ARTICLE_LOCATION} as a condition; SQLite refuses it
     * otherwise.
     */
    public static Table<?> unreadLocationsOfGroup() {
        return DSL.table("{0} indexed by " + INDEX_OF_UNREAD, ARTICLE_LOCATION);
    }
}
