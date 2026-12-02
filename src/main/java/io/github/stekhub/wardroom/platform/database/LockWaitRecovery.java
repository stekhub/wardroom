package io.github.stekhub.wardroom.platform.database;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import javax.sql.DataSource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.datasource.DelegatingDataSource;

/**
 * Keeps a connection usable after it waited too long for the write lock.
 *
 * <p>A transaction begins when auto-commit is switched off, and takes the write lock then. The SQLite driver notes
 * "auto-commit is off" before it begins the transaction. When the begin fails, because another connection held the
 * lock longer than the busy timeout, the note stays although no transaction is open. The connection goes back to
 * the pool, and the next transaction on it is never begun: its statements are written at once, and its commit
 * fails with "cannot commit - no transaction is active". This went on until Wardroom was restarted.
 *
 * <p>So the connections of this data source take the note back when the begin fails. A connection that cannot do
 * so is closed, and the pool replaces it.
 */
@Slf4j
final class LockWaitRecovery extends DelegatingDataSource {

    LockWaitRecovery(DataSource dataSource) {
        super(dataSource);
    }

    @Override
    public Connection getConnection() throws SQLException {
        return recovering(obtainTargetDataSource().getConnection());
    }

    @Override
    public Connection getConnection(String username, String password) throws SQLException {
        return recovering(obtainTargetDataSource().getConnection(username, password));
    }

    private static Connection recovering(Connection connection) {
        return (Connection) Proxy.newProxyInstance(LockWaitRecovery.class.getClassLoader(),
                new Class<?>[] {Connection.class}, new Recovery(connection));
    }

    private record Recovery(Connection connection) implements InvocationHandler {

        @Override
        public Object invoke(Object proxy, Method method, Object[] arguments) throws Throwable {
            try {
                return method.invoke(connection, arguments);
            } catch (InvocationTargetException e) {
                if ("setAutoCommit".equals(method.getName()) && Boolean.FALSE.equals(arguments[0])) {
                    takeBackTheNote();
                }
                throw e.getCause();
            }
        }

        private void takeBackTheNote() {
            try {
                // No transaction is open, so the commit in this call fails; the note is corrected before it.
                connection.setAutoCommit(true);
            } catch (SQLException e) {
                log.debug("Switching auto-commit back on after a failed begin: {}", e.getMessage());
            }
            try {
                if (!connection.getAutoCommit()) {
                    log.warn("A database connection could not be reset after it waited too long for the write"
                            + " lock. It is closed and replaced.");
                    connection.close();
                }
            } catch (SQLException e) {
                log.warn("A database connection could not be checked after it waited too long for the write lock:"
                        + " {}", e.getMessage());
            }
        }
    }
}
