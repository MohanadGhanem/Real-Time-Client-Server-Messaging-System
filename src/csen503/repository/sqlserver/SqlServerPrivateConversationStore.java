package csen503.repository.sqlserver;

import csen503.repository.PrivateConversationStore;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

/** Gives every unordered pair of users exactly one private conversation. */
public class SqlServerPrivateConversationStore implements PrivateConversationStore {

    @Override
    public long findOrCreate(long firstUserId, long secondUserId) {
        if (firstUserId <= 0 || secondUserId <= 0 || firstUserId == secondUserId) {
            throw new IllegalArgumentException("Two different positive user IDs are required");
        }
        long low = Math.min(firstUserId, secondUserId);
        long high = Math.max(firstUserId, secondUserId);

        try (Connection conn = Database.getConnection()) {
            Long existing = find(conn, low, high);
            if (existing != null) {
                return existing;
            }
            try {
                return create(conn, low, high);
            } catch (SQLException e) {
                // Another request may have created the same pair a moment ago.
                Long winner = find(conn, low, high);
                if (winner != null) {
                    return winner;
                }
                throw e;
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Could not find or create the private conversation", e);
        }
    }

    private Long find(Connection conn, long low, long high) throws SQLException {
        String sql = "SELECT conversation_id FROM dbo.private_conversations "
                   + "WHERE user1_id = ? AND user2_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, low);
            ps.setLong(2, high);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : null;
            }
        }
    }

    private long create(Connection conn, long low, long high) throws SQLException {
        boolean oldAutoCommit = conn.getAutoCommit();
        conn.setAutoCommit(false);
        try {
            long conversationId;
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO dbo.conversations (type) VALUES ('PRIVATE')",
                    Statement.RETURN_GENERATED_KEYS)) {
                ps.executeUpdate();
                try (ResultSet keys = ps.getGeneratedKeys()) {
                    keys.next();
                    conversationId = keys.getLong(1);
                }
            }
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO dbo.private_conversations "
                  + "(conversation_id, user1_id, user2_id) VALUES (?, ?, ?)")) {
                ps.setLong(1, conversationId);
                ps.setLong(2, low);
                ps.setLong(3, high);
                ps.executeUpdate();
            }
            conn.commit();
            return conversationId;
        } catch (SQLException e) {
            conn.rollback();
            throw e;
        } finally {
            conn.setAutoCommit(oldAutoCommit);
        }
    }
}