package io.github.stekhub.wardroom.groups.internal;

import static io.github.stekhub.wardroom.jooq.Tables.ARTICLE_LOCATION;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.stekhub.wardroom.IntegrationTest;
import io.github.stekhub.wardroom.groups.UnreadLocations;
import java.util.List;
import org.jooq.DSLContext;
import org.jooq.Select;
import org.jooq.impl.DSL;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * The query parts for the read state (ADR 0038), against the real schema: the unread locations of a group must come
 * from their index, or the unread counts cost as much as the group is large.
 */
@IntegrationTest
class UnreadLocationsTest {

    @Autowired
    DSLContext database;

    @Test
    void theUnreadLocationsOfAGroupAreReadFromTheirIndexAlone() {
        Select<?> unreadOfGroup = DSL.selectOne()
                .from(UnreadLocations.unreadLocationsOfGroup())
                .where(ARTICLE_LOCATION.NEWSGROUP_ID.eq(1))
                .and(UnreadLocations.unread(ARTICLE_LOCATION));

        List<String> plan = database.fetch("EXPLAIN QUERY PLAN " + database.renderInlined(unreadOfGroup))
                .getValues("detail", String.class);

        // "Covering" says that SQLite does not read the table at all.
        assertThat(plan).singleElement().asString()
                .contains("USING COVERING INDEX article_location_unread (newsgroup_id=?)");
    }

    @Test
    void theConditionHasItsNumberInTheStatementAndNoBindValue() {
        // With "unread = ?" SQLite cannot know that the index of the unread locations has every row.
        assertThat(database.render(UnreadLocations.unread(ARTICLE_LOCATION)))
                .contains("unread").contains("= 1").doesNotContain("?");
    }
}
