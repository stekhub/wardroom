package io.github.stekhub.wardroom.platform.database;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * What a pooled connection does after it waited too long for the write lock, without Spring Boot. The pool has one
 * connection, so the transaction after the failure gets the connection that failed.
 */
class DatabaseConnectionTest {

    private static final int SHORT_BUSY_TIMEOUT_MILLIS = 100;

    @TempDir
    Path directory;

    DataSource dataSource;
    HikariDataSource pool;
    TransactionTemplate transactions;

    @BeforeEach
    void createDatabase() throws SQLException {
        dataSource = DatabaseConfiguration.sqliteDataSource(directory.resolve("wardroom.db").toString(),
                SHORT_BUSY_TIMEOUT_MILLIS);
        HikariConfig poolSettings = new HikariConfig();
        poolSettings.setMaximumPoolSize(1);
        poolSettings.setDataSource(new LockWaitRecovery(dataSource));
        pool = new HikariDataSource(poolSettings);
        transactions = new TransactionTemplate(new DataSourceTransactionManager(pool));
        execute(pool, "CREATE TABLE note (text TEXT NOT NULL)");
    }

    @AfterEach
    void closePool() {
        pool.close();
    }

    @Test
    void aConnectionThatWaitedTooLongForTheWriteLockWorksAgainAfterwards() throws SQLException {
        try (Connection writer = dataSource.getConnection(); Statement lock = writer.createStatement()) {
            lock.execute("BEGIN IMMEDIATE");

            assertThatThrownBy(() -> transactions.executeWithoutResult(status -> insertNote("never written")))
                    .isInstanceOf(TransactionException.class)
                    .hasStackTraceContaining("SQLITE_BUSY");

            lock.execute("COMMIT");
        }

        transactions.executeWithoutResult(status -> insertNote("written"));
        // A transaction that is rolled back leaves nothing: the statements did not run outside a transaction.
        transactions.executeWithoutResult(status -> {
            insertNote("rolled back");
            status.setRollbackOnly();
        });

        assertThat(notes()).isEqualTo(1);
    }

    private void insertNote(String text) {
        new JdbcTemplate(pool).update("INSERT INTO note (text) VALUES (?)", text);
    }

    private int notes() throws SQLException {
        try (Connection connection = pool.getConnection(); Statement statement = connection.createStatement();
                ResultSet result = statement.executeQuery("SELECT count(*) FROM note")) {
            result.next();
            return result.getInt(1);
        }
    }

    private static void execute(DataSource dataSource, String sql) throws SQLException {
        try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }
}
