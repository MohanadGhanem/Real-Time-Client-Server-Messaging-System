package csen503.repository.sqlserver;

import csen503.repository.PrivateConversationStore;
import csen503.repository.PrivateConversation;
import java.util.ArrayList;
import java.util.List;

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

    @Override
    public List<PrivateConversation> findByUser(long userId) {
        if (userId <= 0) throw new IllegalArgumentException("userId must be positive");
        // Fetch peer names in one SQL query; do not expose other users' conversations.
        String sql = "SELECT p.conversation_id, "
                + "CASE WHEN p.user1_id=? THEN p.user2_id ELSE p.user1_id END AS other_user_id, "
                + "u.username, u.display_name FROM dbo.private_conversations p "
                + "JOIN dbo.users u ON u.user_id = "
                + "CASE WHEN p.user1_id=? THEN p.user2_id ELSE p.user1_id END "
                + "WHERE p.user1_id=? OR p.user2_id=? ORDER BY p.conversation_id DESC";
        try (Connection conn = Database.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, userId);
            ps.setLong(2, userId);
            ps.setLong(3, userId);
            ps.setLong(4, userId);
            try (ResultSet rs = ps.executeQuery()) {
                List<PrivateConversation> result = new ArrayList<>();
                while (rs.next()) {
                    result.add(new PrivateConversation(rs.getLong("conversation_id"),
                            rs.getLong("other_user_id"), rs.getString("username"),
                            rs.getString("display_name")));
                }
                return List.copyOf(result);
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Could not list private conversations", e);
        }
    }

    @Override
    public boolean isParticipant(long conversationId, long userId) {
        if (conversationId <= 0 || userId <= 0) return false;
        String sql = "SELECT 1 FROM dbo.private_conversations "
                + "WHERE conversation_id=? AND (user1_id=? OR user2_id=?)";
        try (Connection conn = Database.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, conversationId);
            ps.setLong(2, userId);
            ps.setLong(3, userId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Could not verify private conversation access", e);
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