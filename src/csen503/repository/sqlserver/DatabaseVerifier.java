package csen503.repository.sqlserver;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;

/** Fail fast if SQL Server is unreachable or a different/incomplete schema was selected. */
public final class DatabaseVerifier {
    private DatabaseVerifier() {}

    private static final Map<String, List<String>> REQUIRED = Map.of(
        "users", List.of("user_id", "username", "password_hash", "display_name"),
        "sessions", List.of("session_id", "user_id", "token_hash", "expires_at", "revoked_at", "last_seen_at"),
        "conversations", List.of("conversation_id", "type"),
        "private_conversations", List.of("conversation_id", "user1_id", "user2_id"),
        "groups", List.of("group_id", "conversation_id", "admin_user_id", "name"),
        "group_members", List.of("group_id", "user_id"),
        "messages", List.of("id", "conversation_id", "sender_user_id", "client_message_id", "created_at", "text")
    );

    public static void verify() {
        try (Connection connection = Database.getConnection()) {
            for (var entry : REQUIRED.entrySet()) {
                for (String column : entry.getValue()) {
                    try (PreparedStatement ps = connection.prepareStatement(
                            "SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS " +
                            "WHERE TABLE_SCHEMA='dbo' AND TABLE_NAME=? AND COLUMN_NAME=?")) {
                        ps.setString(1, entry.getKey());
                        ps.setString(2, column);
                        try (ResultSet rs = ps.executeQuery()) {
                            rs.next();
                            if (rs.getInt(1) == 0) {
                                throw new IllegalStateException("Missing dbo." + entry.getKey() + "." + column
                                        + "; apply database/schema.sql to the 'network' database");
                            }
                        }
                    }
                }
            }
            for (String index : List.of("uq_messages_retry", "ix_messages_conv_id")) {
                try (PreparedStatement ps = connection.prepareStatement(
                        "SELECT COUNT(*) FROM sys.indexes WHERE object_id=OBJECT_ID('dbo.messages') AND name=?")) {
                    ps.setString(1, index);
                    try (ResultSet rs = ps.executeQuery()) {
                        rs.next();
                        if (rs.getInt(1) == 0) throw new IllegalStateException("Missing SQL index " + index);
                    }
                }
            }
            // ChatService and SyncService currently require the public demo room to be ID 1.
            try (PreparedStatement ps = connection.prepareStatement(
                    "SELECT COUNT(*) FROM dbo.conversations WHERE conversation_id=1 AND type='PUBLIC'");
                 ResultSet rs = ps.executeQuery()) {
                rs.next();
                if (rs.getInt(1) != 1) throw new IllegalStateException(
                        "The public conversation must have ID 1 (existing ChatService contract). " +
                        "Use a fresh development database or migrate its IDs before starting.");
            }
            System.out.println("[Storage] SQL Server schema verified (7 tables, 2 indexes, public ID 1)");
        } catch (SQLException error) {
            throw new IllegalStateException("SQL Server connection/schema check failed: " + error.getMessage()
                    + ". Check CSEN503_DB_URL/USER/PASSWORD and database/schema.sql", error);
        }
    }
}
