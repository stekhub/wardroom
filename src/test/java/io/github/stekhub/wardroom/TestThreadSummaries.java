package io.github.stekhub.wardroom;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.jooq.DSLContext;
import org.junit.jupiter.api.extension.AfterTestExecutionCallback;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.springframework.test.context.junit.jupiter.SpringExtension;

/**
 * The stored threads of the groups in tests (ADR 0042).
 *
 * <ul>
 * <li>After every integration test, before the test cleans up, the rows of {@code thread_summary} are compared with what the articles and their
 * locations say. The comparison is written here a second time, in SQL, and does not use the code it checks. So a
 * write path that forgets a thread fails the test that uses it.</li>
 * <li>A test that stores articles and locations itself, past the application, calls {@link #rebuild} when it is
 * done with that, as the application would have written the rows.</li>
 * </ul>
 */
public final class TestThreadSummaries implements AfterTestExecutionCallback {

    /** The rows as the articles say them (spec 006, "A thread in a group"); as in the migration that fills them. */
    private static final String COMPUTED = """
            SELECT newsgroup_id, thread_root AS thread_root_id, article_id AS card_article_id,
                   article_number AS card_number,
                   COALESCE(date, -9223372036854775807 - 1) AS card_date, message_count,
                   COALESCE(latest_activity, -9223372036854775807 - 1) AS latest_activity
            FROM (SELECT article_location.newsgroup_id,
                         COALESCE(article.thread_root_id, article.id) AS thread_root,
                         article.id AS article_id,
                         article_location.article_number,
                         article.date,
                         count(*) OVER thread AS message_count,
                         max(article.date) OVER thread AS latest_activity,
                         row_number() OVER (PARTITION BY article_location.newsgroup_id,
                                                         COALESCE(article.thread_root_id, article.id)
                                            ORDER BY CASE WHEN article.id = COALESCE(article.thread_root_id, article.id)
                                                          THEN 0 ELSE 1 END,
                                                     CASE WHEN article.date IS NULL THEN 1 ELSE 0 END,
                                                     article.date,
                                                     article_location.article_number) AS position
                  FROM article_location
                  JOIN article ON article.id = article_location.article_id
                  WHERE NOT article.is_stub
                  WINDOW thread AS (PARTITION BY article_location.newsgroup_id,
                                                 COALESCE(article.thread_root_id, article.id)))
            WHERE position = 1
            """;

    private static final String STORED = """
            SELECT newsgroup_id, thread_root_id, card_article_id, card_number, card_date, message_count,
                   latest_activity
            FROM thread_summary
            """;

    private static final String AS_TEXT = "newsgroup_id || ' / ' || thread_root_id || ': card ' || card_article_id"
            + " || ' number ' || card_number || ' date ' || card_date || ', ' || message_count || ' articles, latest '"
            + " || latest_activity";

    /** Writes the rows as the application would have, for articles a test stored itself. */
    public static void rebuild(DSLContext database) {
        database.execute("DELETE FROM thread_summary");
        database.execute("INSERT INTO thread_summary (newsgroup_id, thread_root_id, card_article_id, card_number,"
                + " card_date, message_count, latest_activity) " + COMPUTED);
    }

    /** @return the rows the articles ask for and the table does not have, as text */
    public static List<String> missingRows(DSLContext database) {
        return database.fetch("SELECT " + AS_TEXT + " FROM (" + COMPUTED + " EXCEPT " + STORED + ") ORDER BY 1")
                .getValues(0, String.class);
    }

    /** @return the rows the table has and the articles do not ask for, as text */
    public static List<String> wrongRows(DSLContext database) {
        return database.fetch("SELECT " + AS_TEXT + " FROM (" + STORED + " EXCEPT " + COMPUTED + ") ORDER BY 1")
                .getValues(0, String.class);
    }

    @Override
    public void afterTestExecution(ExtensionContext context) {
        DSLContext database = SpringExtension.getApplicationContext(context).getBean(DSLContext.class);
        assertThat(missingRows(database))
                .as("stored threads that are missing or have another value than the articles say (ADR 0042)")
                .isEmpty();
        assertThat(wrongRows(database))
                .as("stored threads that the articles do not ask for, or not with these values (ADR 0042)")
                .isEmpty();
    }
}
