package csen503.repository.sqlserver;

import csen503.model.Group;
import csen503.repository.GroupMembershipStore;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** Stores groups and members in SQL Server. Stores data only: no permission checks. */
public class SqlServerGroupMembershipStore implements GroupMembershipStore {

    private record GroupRow(long id, long conversationId, String name, long adminId) { }

    private static final String SELECT_GROUPS =
            "SELECT group_id, conversation_id, name, admin_user_id FROM dbo.[groups] ";

    @Override
    public Group create(String name, long adminId, Collection<Long> memberIds) {
        Set<Long> members = new LinkedHashSet<>(memberIds);
        try (Connection conn = Database.getConnection()) {
            conn.setAutoCommit(false);          // start one transaction
            try {
                long conversationId = insertConversation(conn);
                long groupId = insertGroup(conn, conversationId, name, adminId);
                insertMembers(conn, groupId, members);
                conn.commit();                  // all three inserts become permanent together
                return new Group(groupId, name, adminId, conversationId, members);
            } catch (SQLException e) {
                conn.rollback();                // undo everything: no half-made group
                throw e;
            }
        } catch (SQLException e) {
            throw translate(e, "Could not create the group");
        }
    }

    @Override
    public Optional<Group> findById(long groupId) {
        try (Connection conn = Database.getConnection()) {
            return findOne(conn, "WHERE group_id = ?", groupId);
        } catch (SQLException e) {
            throw translate(e, "Could not load the group");
        }
    }

    @Override
    public Optional<Group> findByConversationId(long conversationId) {
        try (Connection conn = Database.getConnection()) {
            return findOne(conn, "WHERE conversation_id = ?", conversationId);
        } catch (SQLException e) {
            throw translate(e, "Could not load the group");
        }
    }

    @Override
    public Group addMember(long groupId, long userId) {
        try (Connection conn = Database.getConnection()) {
            requireGroup(conn, groupId);
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO dbo.group_members (group_id, user_id) VALUES (?, ?)")) {
                ps.setLong(1, groupId);
                ps.setLong(2, userId);
                ps.executeUpdate();
            } catch (SQLException e) {
                if (Database.isForeignKeyViolation(e)) {
                    throw new IllegalArgumentException("No such user: " + userId, e);
                }
                if (!Database.isDuplicateKey(e)) {
                    throw e;
                }
                // Already a member: safe no-op.
            }
            return requireGroup(conn, groupId);
        } catch (SQLException e) {
            throw translate(e, "Could not add the member");
        }
    }

    @Override
    public Group removeMember(long groupId, long userId) {
        try (Connection conn = Database.getConnection()) {
            requireGroup(conn, groupId);
            try (PreparedStatement ps = conn.prepareStatement(
                    "DELETE FROM dbo.group_members WHERE group_id = ? AND user_id = ?")) {
                ps.setLong(1, groupId);
                ps.setLong(2, userId);
                ps.executeUpdate();             // 0 rows deleted = was not a member: no-op
            }
            return requireGroup(conn, groupId);
        } catch (SQLException e) {
            throw translate(e, "Could not remove the member");
        }
    }

    @Override
    public List<Group> findByMember(long userId) {
        try (Connection conn = Database.getConnection()) {
            List<Group> result = new ArrayList<>();
            List<GroupRow> rows = queryRows(conn,
                    "WHERE group_id IN "
                  + "(SELECT group_id FROM dbo.group_members WHERE user_id = ?) "
                  + "ORDER BY group_id", userId);
            for (GroupRow row : rows) {
                result.add(toGroup(conn, row));
            }
            return List.copyOf(result);
        } catch (SQLException e) {
            throw translate(e, "Could not list the groups");
        }
    }

    // ---------- helpers ----------

    private long insertConversation(Connection conn) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO dbo.conversations (type) "
              + "OUTPUT inserted.conversation_id VALUES ('GROUP')");
             ResultSet rs = ps.executeQuery()) {
            rs.next();
            return rs.getLong(1);
        }
    }

    private long insertGroup(Connection conn, long conversationId, String name, long adminId)
            throws SQLException {
        String sql = "INSERT INTO dbo.[groups] (conversation_id, name, admin_user_id) "
                   + "OUTPUT inserted.group_id VALUES (?, ?, ?)";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, conversationId);
            ps.setString(2, name);
            ps.setLong(3, adminId);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }

    private void insertMembers(Connection conn, long groupId, Set<Long> members)
            throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO dbo.group_members (group_id, user_id) VALUES (?, ?)")) {
            for (long userId : members) {
                ps.setLong(1, groupId);
                ps.setLong(2, userId);
                ps.executeUpdate();
            }
        }
    }

    /** The WHERE text is always one of our own constants, never user input. */
    private List<GroupRow> queryRows(Connection conn, String where, long param)
            throws SQLException {
        List<GroupRow> rows = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(SELECT_GROUPS + where)) {
            ps.setLong(1, param);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    rows.add(new GroupRow(rs.getLong("group_id"),
                                          rs.getLong("conversation_id"),
                                          rs.getString("name"),
                                          rs.getLong("admin_user_id")));
                }
            }
        }
        return rows;
    }

    private Group toGroup(Connection conn, GroupRow row) throws SQLException {
        Set<Long> members = new LinkedHashSet<>();
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT user_id FROM dbo.group_members WHERE group_id = ? ORDER BY user_id")) {
            ps.setLong(1, row.id());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    members.add(rs.getLong(1));
                }
            }
        }
        return new Group(row.id(), row.name(), row.adminId(), row.conversationId(), members);
    }

    private Optional<Group> findOne(Connection conn, String where, long param)
            throws SQLException {
        List<GroupRow> rows = queryRows(conn, where, param);
        return rows.isEmpty() ? Optional.empty() : Optional.of(toGroup(conn, rows.get(0)));
    }

    private Group requireGroup(Connection conn, long groupId) throws SQLException {
        return findOne(conn, "WHERE group_id = ?", groupId)
                .orElseThrow(() -> new IllegalArgumentException("No such group: " + groupId));
    }

    private static RuntimeException translate(SQLException e, String message) {
        if (Database.isForeignKeyViolation(e)) {
            return new IllegalArgumentException("Unknown user in the group request", e);
        }
        return new IllegalStateException(message, e);
    }
}