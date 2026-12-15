package csen503.repository.sqlserver;

import csen503.model.ChatMessage;
import csen503.repository.MessageRepository;
import csen503.repository.SaveResult;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

/** Stores messages in SQL Server. Messages survive a server restart. */
public class SqlServerMessageRepository implements MessageRepository {

    private static final String INSERT_SQL =
            "INSERT INTO dbo.messages "
          + "(conversation_id, sender_user_id, sender, [text], client_message_id) "
          + "OUTPUT inserted.id, inserted.created_at VALUES (?, ?, ?, ?, ?)";

    private static final String SELECT_SQL =
            "SELECT id, conversation_id, sender_user_id, sender, [text], "
          + "client_message_id, created_at FROM dbo.messages ";

    /** Legacy public-demo save: no user account and no retry key. */
    @Override
    public ChatMessage save(long conversationId, String sender, String text) {
        try (Connection conn = Database.getConnection()) {
            return insert(conn, conversationId, null, sender, text, null);
        } catch (SQLException e) {
            throw translate(e, "Could not save the message");
        }
    }

    @Override
    public SaveResult saveIdempotent(long conversationId, long senderUserId, String sender,
                                     String text, String clientMessageId) {
        if (senderUserId <= 0) {
            throw new IllegalArgumentException("senderUserId must be positive");
        }
        if (clientMessageId == null || clientMessageId.isBlank()) {
            throw new IllegalArgumentException("clientMessageId is required");
        }
        try (Connection conn = Database.getConnection()) {
            try {
                ChatMessage saved = insert(conn, conversationId, senderUserId,
                                           sender, text, clientMessageId);
                return new SaveResult(saved, true);
            } catch (SQLException e) {
                if (!Database.isDuplicateKey(e)) {
                    throw e;
                }
                // Same retry key already stored: fall through and return the original.
            }
            ChatMessage original = findByRetryKey(conn, conversationId,
                                                   senderUserId, clientMessageId);
            if (original == null) {
                throw new IllegalStateException("Duplicate key reported but original not found");
            }
            if (!original.text().equals(text)) {
                throw new IllegalArgumentException("clientMessageId reused with different text");
            }
            return new SaveResult(original, false);
        } catch (SQLException e) {
            throw translate(e, "Could not save the message");
        }
    }

    @Override
    public List<ChatMessage> findByConversation(long conversationId) {
        return findAfter(conversationId, 0);
    }

    @Override
    public List<ChatMessage> findAfter(long conversationId, long afterId) {
        String sql = SELECT_SQL + "WHERE conversation_id = ? AND id > ? ORDER BY id ASC";
        try (Connection conn = Database.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, conversationId);
            ps.setLong(2, afterId);
            try (ResultSet rs = ps.executeQuery()) {
                List<ChatMessage> result = new ArrayList<>();
                while (rs.next()) {
                    result.add(toMessage(rs));
                }
                return List.copyOf(result);
            }
        } catch (SQLException e) {
            throw translate(e, "Could not load messages");
        }
    }

    @Override
    public List<ChatMessage> findAfterLimited(long conversationId, long afterId, int limit) {
        if (limit < 1 || limit > 101) throw new IllegalArgumentException("limit must be 1-101");
        String sql = "SELECT TOP (?) id, conversation_id, sender_user_id, sender, [text], "
                + "client_message_id, created_at FROM dbo.messages "
                + "WHERE conversation_id = ? AND id > ? ORDER BY id ASC";
        try (Connection conn = Database.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, limit);
            ps.setLong(2, conversationId);
            ps.setLong(3, afterId);
            try (ResultSet rs = ps.executeQuery()) {
                List<ChatMessage> result = new ArrayList<>();
                while (rs.next()) result.add(toMessage(rs));
                return List.copyOf(result);
            }
        } catch (SQLException e) {
            throw translate(e, "Could not load private message history");
        }
    }

    // ---------- helpers ----------

    private ChatMessage insert(Connection conn, long conversationId, Long senderUserId,
                               String sender, String text, String clientMessageId)
            throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(INSERT_SQL)) {
            ps.setLong(1, conversationId);
            if (senderUserId == null) {
                ps.setNull(2, Types.BIGINT);
            } else {
                ps.setLong(2, senderUserId);
            }
            ps.setString(3, sender);
            ps.setString(4, text);
            ps.setString(5, clientMessageId);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                long id = rs.getLong(1);
                String createdAt = toIsoUtc(rs.getObject(2, LocalDateTime.class));
                return new ChatMessage(id, conversationId,
                        senderUserId == null ? 0L : senderUserId,
                        sender, text, clientMessageId, createdAt);
            }
        }
    }

    private ChatMessage findByRetryKey(Connection conn, long conversationId,
                                       long senderUserId, String clientMessageId)
            throws SQLException {
        String sql = SELECT_SQL
                + "WHERE conversation_id = ? AND sender_user_id = ? AND client_message_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, conversationId);
            ps.setLong(2, senderUserId);
            ps.setString(3, clientMessageId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? toMessage(rs) : null;
            }
        }
    }

    private static ChatMessage toMessage(ResultSet rs) throws SQLException {
        return new ChatMessage(
                rs.getLong("id"),
                rs.getLong("conversation_id"),
                rs.getLong("sender_user_id"),        // SQL NULL becomes 0 = legacy demo message
                rs.getString("sender"),
                rs.getString("text"),
                rs.getString("client_message_id"),   // null stays null
                toIsoUtc(rs.getObject("created_at", LocalDateTime.class)));
    }

    private static String toIsoUtc(LocalDateTime utc) {
        return utc.toInstant(ZoneOffset.UTC).toString();
    }

    private static RuntimeException translate(SQLException e, String message) {
        if (Database.isForeignKeyViolation(e)) {
            return new IllegalArgumentException("Unknown conversation or user", e);
        }
        return new IllegalStateException(message, e);
    }
}