package io.github.stekhub.wardroom.platform.database;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.stream.Stream;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/**
 * The startup sequence of ADR 0004, the backup retention of ADR 0028 and the version in the backup names of ADR 0032,
 * against a real SQLite database.
 */
@ExtendWith(OutputCaptureExtension.class)
class DatabaseMigratorTest {

    private static final String V1 = "classpath:db/testmigration/v1";
    private static final String V2 = "classpath:db/testmigration/v2";
    private static final String V2_BROKEN = "classpath:db/testmigration/v2broken";
    private static final String V3 = "classpath:db/testmigration/v3";
    private static final String V3_BROKEN = "classpath:db/testmigration/v3broken";

    /** The version that used the database before the update, and the version that is starting. */
    private static final String PREVIOUS_VERSION = "0.8.0";
    private static final String STARTING_VERSION = "0.9.0";

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-03-04T05:06:07.089Z"), ZoneOffset.UTC);
    private static final String NEW_BACKUP = "wardroom-0.8.0-schema1-20260304T050607089Z.db";

    @TempDir
    Path dataDir;

    private Path backups;
    private DataSource dataSource;
    private DatabaseMigrator previousVersion;
    private DatabaseMigrator migrator;

    @BeforeEach
    void setUp() {
        backups = dataDir.resolve("backups");
        dataSource = DatabaseConfiguration.sqliteDataSource(dataDir.resolve("wardroom.db").toString());
        previousVersion = new DatabaseMigrator(backups, PREVIOUS_VERSION, CLOCK);
        migrator = new DatabaseMigrator(backups, STARTING_VERSION, CLOCK);
    }

    @Test
    void newDatabaseIsMigratedWithoutBackup() {
        migrator.migrate(flyway(V1, V2));

        assertThat(schemaVersion()).isEqualTo("2");
        assertThat(backups).doesNotExist();
    }

    @Test
    void aPooledConnectionThatWasOpenDuringAMigrationIsReplaced() throws SQLException {
        HikariConfig poolSettings = new HikariConfig();
        poolSettings.setMaximumPoolSize(2);
        poolSettings.setDataSource(dataSource);
        try (HikariDataSource pool = new HikariDataSource(poolSettings)) {
            Flyway.configure().dataSource(pool).locations("classpath:db/migration").target("20").load().migrate();
            // Both connections of the pool know the schema as it is before the update.
            try (Connection first = pool.getConnection(); Connection second = pool.getConnection()) {
                for (Connection connection : List.of(first, second)) {
                    try (Statement statement = connection.createStatement()) {
                        statement.execute("SELECT count(*) FROM article");
                    }
                }
            }

            migrator.migrate(Flyway.configure().dataSource(pool).locations("classpath:db/migration").load());

            // Deleting articles as the first statement fails once on a connection with the old schema.
            try (Connection first = pool.getConnection(); Connection second = pool.getConnection()) {
                for (Connection connection : List.of(first, second)) {
                    try (Statement statement = connection.createStatement()) {
                        statement.execute("DELETE FROM article WHERE is_stub = 2");
                    }
                }
            }
        }
    }

    @Test
    void currentDatabaseIsLeftAlone() {
        previousVersion.migrate(flyway(V1));
        migrator.migrate(flyway(V1));

        assertThat(schemaVersion()).isEqualTo("1");
        assertThat(backups).doesNotExist();
    }

    @Test
    void existingDatabaseIsBackedUpBeforePendingMigrations(CapturedOutput output) throws SQLException, IOException {
        previousVersion.migrate(flyway(V1));
        execute(dataSource, "INSERT INTO note (text) VALUES ('written before the update')");

        migrator.migrate(flyway(V1, V2));

        assertThat(schemaVersion()).isEqualTo("2");
        assertThat(backupFiles()).containsExactly(NEW_BACKUP);
        DataSource backup = DatabaseConfiguration.sqliteDataSource(backups.resolve(NEW_BACKUP).toString());
        assertThat(queryString(backup, "SELECT text FROM note")).isEqualTo("written before the update");
        assertThat(queryString(backup, "SELECT max(version) FROM flyway_schema_history")).isEqualTo("1");
        assertThat(output).contains(NEW_BACKUP + " before applying migrations; the data comes from Wardroom 0.8.0, "
                + "Wardroom 0.9.0 is starting");
    }

    @Test
    void theVersionThatIsStartingIsStoredAtEveryStart() {
        previousVersion.migrate(flyway(V1));
        assertThat(storedVersion()).isEqualTo(PREVIOUS_VERSION);

        migrator.migrate(flyway(V1));

        assertThat(storedVersion()).as("also without pending migrations").isEqualTo(STARTING_VERSION);
        assertThat(backups).doesNotExist();
    }

    @Test
    void theVersionIsStoredAfterTheMigrations() {
        previousVersion.migrate(flyway(V1));

        migrator.migrate(flyway(V1, V2));

        assertThat(storedVersion()).isEqualTo(STARTING_VERSION);
        DataSource backup = DatabaseConfiguration.sqliteDataSource(backups.resolve(NEW_BACKUP).toString());
        assertThat(queryString(backup, "SELECT value FROM app_setting WHERE key = 'app.version'"))
                .as("the backup is the data as the previous version left it").isEqualTo(PREVIOUS_VERSION);
    }

    @Test
    void aDatabaseWithoutStoredVersionGivesABackupNamedUnknown() throws SQLException, IOException {
        previousVersion.migrate(flyway(V1));
        execute(dataSource, "DELETE FROM app_setting WHERE key = 'app.version'");

        migrator.migrate(flyway(V1, V2));

        assertThat(backupFiles()).containsExactly("wardroom-unknown-schema1-20260304T050607089Z.db");
    }

    @Test
    void aStoredVersionCannotLeaveTheBackupDirectory() throws SQLException, IOException {
        previousVersion.migrate(flyway(V1));
        execute(dataSource, "UPDATE app_setting SET value = '../../etc/1.0 beta' WHERE key = 'app.version'");

        migrator.migrate(flyway(V1, V2));

        assertThat(backupFiles()).containsExactly("wardroom-.._.._etc_1.0_beta-schema1-20260304T050607089Z.db");
    }

    @Test
    void onlyTheTwoNewestBackupsAreKept() throws IOException {
        previousVersion.migrate(flyway(V1));
        Files.createDirectories(backups);
        Files.writeString(backups.resolve("wardroom-v8-20250101T000000000Z.db"), "oldest");
        Files.writeString(backups.resolve("wardroom-0.7.0-SNAPSHOT-schema10-20250601T000000000Z.db"), "older");
        Files.writeString(backups.resolve("wardroom-v9-20250301T000000000Z.db"), "old");
        Files.writeString(backups.resolve("my-own-copy.db"), "not written by Wardroom");

        migrator.migrate(flyway(V1, V2));

        assertThat(backupFiles()).as("backups named before ADR 0032 count as well").containsExactlyInAnyOrder(
                NEW_BACKUP, "wardroom-0.7.0-SNAPSHOT-schema10-20250601T000000000Z.db", "my-own-copy.db");
    }

    @Test
    void failedBackupAbortsBeforeAnyMigration() throws IOException {
        previousVersion.migrate(flyway(V1));
        Files.writeString(backups, "a file where the backup directory should be");

        assertThatThrownBy(() -> migrator.migrate(flyway(V1, V2)))
                .isInstanceOf(DatabaseStartupException.class)
                .hasMessageContaining("could not be written")
                .hasMessageContaining("No migration was applied");
        assertThat(schemaVersion()).isEqualTo("1");
    }

    @Test
    void failedMigrationAbortsAndKeepsTheBackup() throws IOException {
        previousVersion.migrate(flyway(V1));
        Files.createDirectories(backups);
        Files.writeString(backups.resolve("wardroom-v8-20250101T000000000Z.db"), "oldest");
        Files.writeString(backups.resolve("wardroom-v9-20250301T000000000Z.db"), "old");

        assertThatThrownBy(() -> migrator.migrate(flyway(V1, V2_BROKEN))).isInstanceOf(FlywayException.class);

        assertThat(schemaVersion()).isEqualTo("1");
        assertThat(storedVersion()).as("the version is stored only after a successful migration")
                .isEqualTo(PREVIOUS_VERSION + " (unfinished update from schema 1)");
        assertThat(backupFiles()).as("no backup is deleted when the migration failed").containsExactlyInAnyOrder(
                NEW_BACKUP, "wardroom-v8-20250101T000000000Z.db", "wardroom-v9-20250301T000000000Z.db");
    }

    @Test
    void anUpdateThatFailsAtEveryStartWritesOneBackupAndKeepsItWhenItSucceeds() throws IOException {
        previousVersion.migrate(flyway(V1));
        // The first migration is applied before the second one fails, so the later starts find another schema.
        for (int start = 1; start <= 3; start++) {
            DatabaseMigrator restarted = new DatabaseMigrator(backups, STARTING_VERSION,
                    Clock.offset(CLOCK, Duration.ofMinutes(start - 1)));
            assertThatThrownBy(() -> restarted.migrate(flyway(V1, V2, V3_BROKEN)))
                    .isInstanceOf(FlywayException.class);
            assertThat(backupFiles()).containsExactly(NEW_BACKUP);
        }
        assertThat(schemaVersion()).isEqualTo("2");

        migrator.migrate(flyway(V1, V2, V3));

        assertThat(schemaVersion()).isEqualTo("3");
        assertThat(backupFiles()).as("the data as the previous version left it").containsExactly(NEW_BACKUP);
        assertThat(storedVersion()).isEqualTo(STARTING_VERSION);
    }

    @Test
    void anUpdateAfterThePreviousVersionWasUsedAgainWritesANewBackup() throws IOException {
        previousVersion.migrate(flyway(V1));
        assertThatThrownBy(() -> migrator.migrate(flyway(V1, V2_BROKEN))).isInstanceOf(FlywayException.class);
        // The owner goes back to the previous version for a while.
        previousVersion.migrate(flyway(V1));

        new DatabaseMigrator(backups, STARTING_VERSION, Clock.offset(CLOCK, Duration.ofDays(7)))
                .migrate(flyway(V1, V2));

        assertThat(backupFiles()).containsExactlyInAnyOrder(NEW_BACKUP,
                "wardroom-0.8.0-schema1-20260311T050607089Z.db");
    }

    @Test
    void anUpdateWhoseBackupIsGoneWritesANewOne() throws IOException {
        previousVersion.migrate(flyway(V1));
        assertThatThrownBy(() -> migrator.migrate(flyway(V1, V2_BROKEN))).isInstanceOf(FlywayException.class);
        Files.delete(backups.resolve(NEW_BACKUP));

        migrator.migrate(flyway(V1, V2));

        assertThat(backupFiles()).containsExactly(NEW_BACKUP);
    }

    @Test
    void whatAnInterruptedBackupLeftBehindIsNoBackupAndIsDeleted() throws IOException {
        previousVersion.migrate(flyway(V1));
        Files.createDirectories(backups);
        Files.writeString(backups.resolve("wardroom-0.8.0-schema1-20260301T000000000Z.db.part"), "half of a backup");
        Files.writeString(backups.resolve("my-own-copy.db.part"), "not written by Wardroom");

        migrator.migrate(flyway(V1, V2));

        assertThat(backupFiles()).containsExactlyInAnyOrder(NEW_BACKUP, "my-own-copy.db.part");
    }

    @Test
    void databaseOfANewerVersionIsRefused() {
        migrator.migrate(flyway(V1, V2));

        assertThatThrownBy(() -> migrator.migrate(flyway(V1)))
                .isInstanceOf(DatabaseStartupException.class)
                .hasMessageContaining("newer version of Wardroom")
                .hasMessageContaining("schema version 2");
        assertThat(schemaVersion()).isEqualTo("2");
        assertThat(backups).doesNotExist();
    }

    private Flyway flyway(String... locations) {
        return Flyway.configure().dataSource(dataSource).locations(locations).load();
    }

    private String schemaVersion() {
        return queryString(dataSource, "SELECT max(version) FROM flyway_schema_history WHERE success = 1");
    }

    private String storedVersion() {
        return queryString(dataSource, "SELECT value FROM app_setting WHERE key = 'app.version'");
    }

    private List<String> backupFiles() throws IOException {
        try (Stream<Path> files = Files.list(backups)) {
            return files.map(file -> file.getFileName().toString()).toList();
        }
    }

    private static void execute(DataSource dataSource, String sql) throws SQLException {
        try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private static String queryString(DataSource dataSource, String sql) {
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(sql)) {
            return result.next() ? result.getString(1) : null;
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }
}
