package io.github.stekhub.wardroom.platform.database;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * The upgrade tests of ADR 0004: for each released version, an empty database is migrated to the schema of that
 * version, gets representative data and is then upgraded as the startup does it. The data must still be there.
 *
 * <p>A new release adds its line to {@link #anInstallationOfAReleasedVersionKeepsItsDataInTheUpgrade}.
 */
class UpgradeTest {

    private static final String STARTING_VERSION = "1.2.0";

    /** The last schema that has every column {@link #insertAnInstallation} writes; ADR 0038 and 0041 moved some. */
    private static final int LAST_SCHEMA_WITH_THE_FIRST_COLUMNS = 20;

    @TempDir
    Path dataDir;

    private DataSource dataSource;
    private Path backups;

    @BeforeEach
    void setUp() {
        dataSource = DatabaseConfiguration.sqliteDataSource(dataDir.resolve("wardroom.db").toString());
        backups = dataDir.resolve("backups");
    }

    @ParameterizedTest(name = "from {0} with schema {1}")
    @CsvSource({
        "0.9.0,  13",
        "0.10.0, 18",
        "0.11.0, 20",
        "0.12.0, 20",
        "1.0.0,  23",
        "1.1.0,  23"})
    void anInstallationOfAReleasedVersionKeepsItsDataInTheUpgrade(String releasedVersion, String schemaVersion)
            throws SQLException, IOException {
        // The data is written with the columns of version 0.9.0. A later schema that no longer has them, as the one
        // of 1.0.0, gets the data before the migrations that changed them, as an installation that was updated has it.
        String schemaOfTheData = Integer.parseInt(schemaVersion) > LAST_SCHEMA_WITH_THE_FIRST_COLUMNS
                ? Integer.toString(LAST_SCHEMA_WITH_THE_FIRST_COLUMNS)
                : schemaVersion;
        flyway(schemaOfTheData).migrate();
        insertAnInstallation(releasedVersion);
        flyway(schemaVersion).migrate();
        boolean migrationsPending = flyway("latest").info().pending().length > 0;

        new DatabaseMigrator(backups, STARTING_VERSION).migrate(flyway("latest"));

        assertThat(flyway("latest").info().pending()).as("pending migrations").isEmpty();
        assertThat(queryStrings("PRAGMA foreign_key_check")).as("rows that point to nothing").isEmpty();
        assertThat(queryStrings("PRAGMA integrity_check")).containsExactly("ok");
        assertThat(queryStrings("SELECT value FROM app_setting WHERE key = 'app.version'"))
                .containsExactly(STARTING_VERSION);
        if (migrationsPending) {
            assertThat(backupFiles()).as("the backup of the database before the upgrade").singleElement().asString()
                    .startsWith("wardroom-" + releasedVersion + "-schema" + schemaVersion + "-");
        } else {
            assertThat(backups).as("a database of the current schema needs no backup").doesNotExist();
        }

        assertThat(queryStrings("SELECT username || '|' || password_hash FROM wardroom_user"))
                .containsExactly("owner|{argon2}not-a-real-hash");
        assertThat(queryStrings("SELECT failed_logins || '|' || totp_enabled FROM wardroom_user"))
                .as("the owner is not blocked and has no second step after the upgrade").containsExactly("0|0");
        assertThat(queryStrings("SELECT PRIMARY_ID || '|' || PRINCIPAL_NAME FROM SPRING_SESSION"))
                .as("the owner stays logged in").containsExactly("session-1|owner");
        assertThat(queryStrings("SELECT name || '|' || host || '|' || port || '|' || hex(password_encrypted)"
                + " || '|' || posting_name || '|' || posting_host FROM nntp_server"))
                .containsExactly("News|news.example.org|563|01AABBCC|Jane Doe|post.example.org");
        assertThat(queryStrings("SELECT name || '|' || posting_status || '|' || high_watermark || '|'"
                + " || articles_per_day FROM newsgroup ORDER BY id"))
                .containsExactly("example.talk|ALLOWED|5000000000|2.5", "example.moderated|MODERATED|40|0.0");
        assertThat(queryStrings("SELECT newsgroup_id FROM subscription")).containsExactly("1");
        assertThat(queryStrings("SELECT first_number || '-' || last_number FROM synced_range"))
                .containsExactly("4999999000-5000000000");
        assertThat(queryStrings("SELECT message_id || '|' || is_stub || '|' || coalesce(subject, '') || '|'"
                + " || coalesce(parent_id, '') || '|' || coalesce(thread_root_id, '') || '|'"
                + " || coalesce(posted_from_newsgroup_id, '') FROM article ORDER BY id"))
                .containsExactly(
                        "<root@example.org>|0|Sailing at night|||",
                        "<reply@example.org>|0|Re: Sailing at night|1|1|",
                        "<missing@example.org>|1||||",
                        "<own@example.org>|0|My own post||4|1");
        assertThat(queryStrings("SELECT author_key FROM article WHERE id = 1")).containsExactly("jane@example.org");
        assertThat(queryStrings("SELECT article_id || '|' || coalesce(raw_headers, '') || '|' || body_text || '|'"
                + " || body_flowed || '|' || fetched_at || '|' || article_date FROM article_content"
                + " ORDER BY article_id"))
                .as("the cached content is in its own table (ADR 0041), with the date of its article")
                .containsExactly(
                        "1|Subject: Sailing at night|We left the harbour after dark.|1|1700000000000|1699999990000",
                        "4||Posted from here.|0|1700000000000|1699999999000");
        assertThat(queryStrings("SELECT name FROM pragma_table_info('article')"
                + " WHERE name IN ('raw_headers', 'body_text', 'content_fetched_at')"))
                .as("the article has no content columns any more").isEmpty();
        assertThat(queryStrings("SELECT article_number || '|' || article_id || '|' || unread FROM article_location"
                + " ORDER BY id"))
                .as("the read state is with the locations (ADR 0038): the first article was read, the second not")
                .containsExactly("4999999999|1|0", "5000000000|2|1");
        assertThat(queryStrings("SELECT name FROM sqlite_master WHERE name = 'read_state'")).isEmpty();
        assertThat(queryStrings("SELECT newsgroup_id || '|' || thread_root_id || '|' || card_article_id || '|'"
                + " || card_number || '|' || card_date || '|' || message_count || '|' || latest_activity"
                + " FROM thread_summary"))
                .as("the threads of the groups are stored (ADR 0042): the own post has no location and no thread yet")
                .containsExactly("1|1|1|4999999999|1699999990000|2|1699999995000");
        assertThat(queryStrings("SELECT value FROM app_setting WHERE key = 'thread_summary.built_by'"))
                .containsExactly("migration");
        assertThat(queryStrings("SELECT kind || '|' || value || '|' || label || '|' || created_at"
                + " FROM ignore_rule WHERE kind IN ('AUTHOR', 'THREAD') ORDER BY id"))
                .containsExactly("AUTHOR|troll@example.org|A Troll|1700000002000",
                        "THREAD|<noise@example.org>|Noise|1700000003000");
        assertThat(queryStrings("SELECT value FROM app_setting WHERE key = 'sync.interval_minutes'"))
                .as("a setting the owner changed").containsExactly("30");

        assertThat(queryStrings("SELECT rowid FROM article_search WHERE article_search MATCH '\"harbour\"'"))
                .as("the search finds the text that was stored before the upgrade").containsExactly("1");
        assertThat(queryStrings("SELECT rowid FROM article_search WHERE article_search MATCH '\"sailing\"'"
                + " ORDER BY rowid")).containsExactly("1", "2");
        execute("INSERT INTO article_search (article_search) VALUES ('integrity-check')");
        execute("INSERT INTO ignore_rule (kind, value, label, created_at, newsgroup_id)"
                + " VALUES ('SUBJECT', 'spam', 'Spam', 1700000004000, 1)");
        assertThat(queryStrings("SELECT count(*) FROM ignore_rule WHERE kind = 'GROUP'"))
                .as("the groups that are ignored from the start").containsExactly("10");
    }

    /**
     * What an installation has after some use, written with the columns of version 0.9.0, which every later
     * version up to 0.12.0 has as well.
     */
    private void insertAnInstallation(String releasedVersion) throws SQLException {
        execute(
                "INSERT INTO wardroom_user (id, username, password_hash) VALUES (1, 'owner', '{argon2}not-a-real-hash')",
                "INSERT INTO SPRING_SESSION (PRIMARY_ID, SESSION_ID, CREATION_TIME, LAST_ACCESS_TIME,"
                        + " MAX_INACTIVE_INTERVAL, EXPIRY_TIME, PRINCIPAL_NAME)"
                        + " VALUES ('session-1', 'id-1', 1700000000000, 1700000000000, 1800, 1700001800000, 'owner')",
                "INSERT INTO SPRING_SESSION_ATTRIBUTES (SESSION_PRIMARY_ID, ATTRIBUTE_NAME, ATTRIBUTE_BYTES)"
                        + " VALUES ('session-1', 'attribute', x'00')",
                "INSERT OR REPLACE INTO app_setting (key, value) VALUES ('app.version', '" + releasedVersion + "')",
                "INSERT OR REPLACE INTO app_setting (key, value) VALUES ('sync.interval_minutes', '30')",
                "INSERT INTO nntp_server (id, name, host, port, tls_mode, auth_method, username, password_encrypted,"
                        + " max_connections, groups_refreshed_at, posting_name, posting_email, posting_signature,"
                        + " posting_host, posting_port, posting_tls_mode, posting_auth_method)"
                        + " VALUES (1, 'News', 'news.example.org', 563, 'IMPLICIT', 'USER_PASS', 'jane', x'01AABBCC',"
                        + " 4, 1700000000000, 'Jane Doe', 'jane@example.org', 'Jane', 'post.example.org', 563,"
                        + " 'IMPLICIT', 'NONE')",
                "INSERT INTO newsgroup (id, server_id, name, description, posting_status, low_watermark,"
                        + " high_watermark, last_synced_at, activity_older_at, activity_older_high_watermark,"
                        + " activity_younger_at, activity_younger_high_watermark, articles_per_day)"
                        + " VALUES (1, 1, 'example.talk', 'Talk', 'ALLOWED', 4999990000, 5000000000, 1700000000000,"
                        + " 1699000000000, 4999999000, 1700000000000, 5000000000, 2.5)",
                "INSERT INTO newsgroup (id, server_id, name, posting_status, low_watermark, high_watermark,"
                        + " removed_at, articles_per_day)"
                        + " VALUES (2, 1, 'example.moderated', 'MODERATED', 1, 40, 1700000000000, 0.0)",
                "INSERT INTO subscription (id, newsgroup_id) VALUES (1, 1)",
                "INSERT INTO synced_range (newsgroup_id, first_number, last_number)"
                        + " VALUES (1, 4999999000, 5000000000)",
                "INSERT INTO article (id, message_id, subject, \"from\", date, bytes, lines, raw_headers, body_text,"
                        + " body_flowed, body_delsp, body_truncated, content_fetched_at, author_key)"
                        + " VALUES (1, '<root@example.org>', 'Sailing at night', 'Jane Doe <jane@example.org>',"
                        + " 1699999990000, 1200, 12, 'Subject: Sailing at night', 'We left the harbour after dark.',"
                        + " 1, 0, 0, 1700000000000, 'jane@example.org')",
                "INSERT INTO article (id, message_id, subject, \"from\", date, \"references\", parent_id,"
                        + " thread_root_id, author_key)"
                        + " VALUES (2, '<reply@example.org>', 'Re: Sailing at night', 'Sam <sam@example.org>',"
                        + " 1699999995000, '<root@example.org>', 1, 1, 'sam@example.org')",
                "INSERT INTO article (id, message_id, is_stub) VALUES (3, '<missing@example.org>', 1)",
                "INSERT INTO article (id, message_id, subject, \"from\", date, thread_root_id, body_text,"
                        + " content_fetched_at, posted_from_newsgroup_id)"
                        + " VALUES (4, '<own@example.org>', 'My own post', 'Jane Doe <jane@example.org>',"
                        + " 1699999999000, 4, 'Posted from here.', 1700000000000, 1)",
                "INSERT INTO article_location (newsgroup_id, article_number, article_id) VALUES (1, 4999999999, 1)",
                "INSERT INTO article_location (newsgroup_id, article_number, article_id) VALUES (1, 5000000000, 2)",
                "INSERT INTO read_state (article_id, read_at) VALUES (1, 1700000001000)",
                "INSERT INTO ignore_rule (kind, value, label, created_at)"
                        + " VALUES ('AUTHOR', 'troll@example.org', 'A Troll', 1700000002000)",
                "INSERT INTO ignore_rule (kind, value, label, created_at)"
                        + " VALUES ('THREAD', '<noise@example.org>', 'Noise', 1700000003000)");
    }

    private Flyway flyway(String targetVersion) {
        return Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").target(targetVersion)
                .load();
    }

    private List<String> backupFiles() throws IOException {
        try (Stream<Path> files = Files.list(backups)) {
            return files.map(file -> file.getFileName().toString()).toList();
        }
    }

    /** Runs the statements on one connection, with the foreign keys checked as the application checks them. */
    private void execute(String... statements) throws SQLException {
        try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement()) {
            for (String sql : statements) {
                statement.execute(sql);
            }
        }
    }

    private List<String> queryStrings(String sql) throws SQLException {
        List<String> values = new ArrayList<>();
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(sql)) {
            while (result.next()) {
                values.add(result.getString(1));
            }
        }
        return values;
    }
}
