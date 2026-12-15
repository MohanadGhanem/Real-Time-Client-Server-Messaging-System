package csen503.repository.sqlserver;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

/** Opens connections to SQL Server. Settings come from environment variables. */
public final class Database {

    private static final String URL = env("CSEN503_DB_URL",
            "jdbc:sqlserver://localhost:1433;databaseName=network;"
            + "encrypt=true;trustServerCertificate=true");
    private static final String USER = env("CSEN503_DB_USER", "");
    private static final String PASSWORD = env("CSEN503_DB_PASSWORD", "");

    private Database() { }

    public static Connection getConnection() throws SQLException {
        return USER.isBlank() ? DriverManager.getConnection(URL)
                              : DriverManager.getConnection(URL, USER, PASSWORD);
    }

    /** SQL Server error 2601/2627: a UNIQUE or PRIMARY KEY rule was broken. */
    public static boolean isDuplicateKey(SQLException e) {
        return hasErrorCode(e, 2601, 2627);
    }

    /** SQL Server error 547: a FOREIGN KEY rule was broken. */
    public static boolean isForeignKeyViolation(SQLException e) {
        return hasErrorCode(e, 547);
    }

    private static boolean hasErrorCode(Throwable error, int... codes) {
        for (Throwable t = error; t != null; t = t.getCause()) {
            if (t instanceof SQLException sql) {
                for (int code : codes) {
                    if (sql.getErrorCode() == code) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static String env(String name, String fallback) {
        String value = System.getenv(name);
        return (value == null || value.isBlank()) ? fallback : value;
    }
}