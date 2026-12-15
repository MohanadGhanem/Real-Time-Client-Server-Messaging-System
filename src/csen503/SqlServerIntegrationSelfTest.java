package csen503;

import csen503.auth.AuthException;
import csen503.auth.AuthenticatedUser;
import csen503.auth.SqlServerAuthenticationService;
import csen503.model.ChatMessage;
import csen503.model.Group;
import csen503.repository.sqlserver.Database;
import csen503.repository.sqlserver.DatabaseVerifier;
import csen503.repository.sqlserver.SqlServerMessageRepository;
import csen503.repository.sqlserver.SqlServerGroupMembershipStore;
import csen503.repository.sqlserver.SqlServerPrivateConversationStore;
import csen503.service.GroupChatServiceImpl;
import csen503.service.GroupMessagingService;
import csen503.service.NotAuthorizedException;
import csen503.service.PrivateMessagingService;
import csen503.service.SyncService;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Real SQL Server self-test: creates 3 temporary registered accounts, sends messages and
 * removes its own rows afterward. NEVER run against production data.
 * Run only with CSEN503_SQL_TEST_CONFIRM=development and the development DB settings.
 */
public final class SqlServerIntegrationSelfTest {
    private static int checks = 0;
    private SqlServerIntegrationSelfTest() {}

    public static void main(String[] args) throws Exception {
        if (!"development".equals(System.getenv("CSEN503_SQL_TEST_CONFIRM"))) {
            throw new IllegalStateException("Refusing to write to SQL Server. Set "
                    + "CSEN503_SQL_TEST_CONFIRM=development only for a disposable development database.");
        }
        DatabaseVerifier.verify();
        SqlServerAuthenticationService auth = new SqlServerAuthenticationService();
        String suffix = Long.toString(System.currentTimeMillis(), 36);
        long[] ids = new long[3];
        List<Long> conversations = new ArrayList<>();
        List<Long> groups = new ArrayList<>();
        try {
            for (int i = 0; i < 3; i++) {
                AuthenticatedUser user = auth.register("sqltest" + i + suffix, "SQL Test " + i, "DemoPass12345!");
                ids[i] = user.userId();
            }
            check(ids[0] > 0 && ids[1] > 0 && ids[2] > 0, "registration");
            String token = auth.login("sqltest0" + suffix, "DemoPass12345!");
            check(auth.requireUser(token).userId() == ids[0], "login/session");
            SqlServerPrivateConversationStore privateStore = new SqlServerPrivateConversationStore();
            SqlServerMessageRepository repo = new SqlServerMessageRepository();
            long privateId = privateStore.findOrCreate(ids[0], ids[1]);
            conversations.add(privateId);
            check(privateId == privateStore.findOrCreate(ids[1], ids[0]), "stable private pair in both orders");
            List<ChatMessage> privateLive = new ArrayList<>();
            List<Long> deliveredPrivateRecipients = new ArrayList<>();
            PrivateMessagingService privateMessaging = new PrivateMessagingService(privateStore, repo,
                    (id, message) -> {
                        deliveredPrivateRecipients.add(id);
                        privateLive.add(message);
                    });
            var sent = privateMessaging.send(ids[0], "SQL Test 0", ids[1], "private hello", "p1");
            var retry = privateMessaging.send(ids[0], "SQL Test 0", ids[1], "private hello", "p1");
            check(!sent.duplicate() && retry.duplicate() && sent.message().id() == retry.message().id(),
                    "private idempotent save");
            check(privateLive.size() == 1, "private retry not redelivered");
            check(deliveredPrivateRecipients.equals(List.of(ids[1])), "private recipient isolation");
            check(repo.findAfter(privateId, 0).size() == 1, "private persisted query");
            // New private conversation listing/history APIs, backed by real SQL Server.
            var senderConversations = privateMessaging.listConversations(ids[0]);
            check(senderConversations.size() == 1
                    && senderConversations.get(0).conversationId() == privateId
                    && senderConversations.get(0).otherUserId() == ids[1]
                    && senderConversations.get(0).otherUsername().equals("sqltest1" + suffix),
                    "private conversation list includes correct peer");
            check(privateMessaging.listConversations(ids[2]).isEmpty(),
                    "private conversation list excludes unrelated users");
            check(privateStore.isParticipant(privateId, ids[1])
                    && !privateStore.isParticipant(privateId, ids[2]),
                    "SQL private conversation membership checks");
            boolean otherUserDenied = false;
            try { privateMessaging.history(ids[2], privateId, 0, 20); }
            catch (java.util.NoSuchElementException expected) { otherUserDenied = true; }
            check(otherUserDenied, "SQL private history denies nonparticipants");
            check(privateMessaging.history(ids[0], privateId, 0, 50).messages().size() == 1,
                    "SQL private history reads saved messages");
            var historySecond = privateMessaging.send(ids[1], "SQL Test 1", ids[0], "reply", "p2");
            var historyThird = privateMessaging.send(ids[0], "SQL Test 0", ids[1], "third", "p3");
            var pageOne = privateMessaging.history(ids[0], privateId, 0, 2);
            var pageTwo = privateMessaging.history(ids[1], privateId, pageOne.nextAfterId(), 2);
            check(pageOne.hasMore() && pageOne.messages().size() == 2
                    && pageOne.messages().get(1).id() == historySecond.message().id(),
                    "SQL private history first page, ascending IDs");
            check(!pageTwo.hasMore() && pageTwo.messages().size() == 1
                    && pageTwo.messages().get(0).id() == historyThird.message().id(),
                    "SQL private history cursor pagination");
            check(new SqlServerPrivateConversationStore().findByUser(ids[1]).size() == 1
                    && new SqlServerMessageRepository().findAfterLimited(privateId, 0, 2).size() == 2,
                    "SQL private history survives fresh repository instances");
            boolean conflictingRetry = false;
            try { privateMessaging.send(ids[0], "SQL Test 0", ids[1], "different text", "p1"); }
            catch (IllegalArgumentException expected) { conflictingRetry = true; }
            check(conflictingRetry, "retry key conflict rejected");
            // New store/repo objects simulate starting a fresh server process.
            check(new SqlServerPrivateConversationStore().findOrCreate(ids[1], ids[0]) == privateId,
                    "private ID survives fresh repository instance");
            check(new SqlServerMessageRepository().findAfter(privateId, 0).get(0).id() == sent.message().id(),
                    "private message survives fresh repository instance");
            GroupChatServiceImpl membership = new GroupChatServiceImpl(new SqlServerGroupMembershipStore());
            Group group = membership.createGroup(ids[0], "SQL Test Team", List.of(ids[1]));
            groups.add(group.id());
            conversations.add(group.conversationId());
            check(membership.groupsOf(ids[1]).stream().anyMatch(g -> g.id() == group.id()),
                    "membership persisted");
            List<Long> recipients = new ArrayList<>();
            GroupMessagingService groupMessages = new GroupMessagingService(membership, membership, repo,
                    (recipient, message) -> recipients.add(recipient));
            var gr = groupMessages.send(group.id(), ids[0], "SQL Test 0", "g1", "group hello");
            check(gr.message().conversationId() == group.conversationId(), "group save in proper conversation");
            check(recipients.equals(List.of(ids[1])), "only group member receives message");
            boolean nonMemberBlocked = false;
            try { groupMessages.send(group.id(), ids[2], "SQL Test 2", "g2", "should fail"); }
            catch (NotAuthorizedException expected) { nonMemberBlocked = true; }
            check(nonMemberBlocked, "nonmember group send rejected");
            check(new SyncService(repo, membership).syncConversation(ids[1], group.conversationId(), 0)
                    .messages().size() == 1, "offline group sync works");
            check(new SqlServerGroupMembershipStore().findById(group.id()).isPresent(),
                    "group survives fresh repository instance");
            auth.logout(token);
            boolean logoutWorked = false;
            try { auth.requireUser(token); } catch (AuthException expected) { logoutWorked = true; }
            check(logoutWorked, "logout revokes session");
            System.out.println("PASS: " + checks + " SQL Server integration checks");
            System.out.println("Note: restart Java and verify again manually for full process-restart acceptance.");
        } finally {
            cleanUp(ids, groups, conversations);
        }
    }

    private static void check(boolean ok, String description) {
        if (!ok) throw new AssertionError("FAIL: " + description);
        checks++;
        System.out.println("PASS: " + description);
    }

    private static void cleanUp(long[] ids, List<Long> groups, List<Long> conversations) {
        try (Connection conn = Database.getConnection()) {
            conn.setAutoCommit(false);
            try {
                for (long conversationId : conversations) {
                    run(conn, "DELETE FROM dbo.messages WHERE conversation_id=?", conversationId);
                }
                for (long groupId : groups) run(conn, "DELETE FROM dbo.group_members WHERE group_id=?", groupId);
                for (long groupId : groups) run(conn, "DELETE FROM dbo.[groups] WHERE group_id=?", groupId);
                for (long conversationId : conversations) {
                    run(conn, "DELETE FROM dbo.private_conversations WHERE conversation_id=?", conversationId);
                    run(conn, "DELETE FROM dbo.conversations WHERE conversation_id=?", conversationId);
                }
                for (long userId : ids) if (userId > 0) {
                    run(conn, "DELETE FROM dbo.sessions WHERE user_id=?", userId);
                    run(conn, "DELETE FROM dbo.users WHERE user_id=?", userId);
                }
                conn.commit();
            } catch (SQLException e) {
                conn.rollback();
                throw e;
            }
        } catch (SQLException e) {
            System.err.println("SQL test cleanup failed. Remove only sqltest* accounts after reviewing: " + e);
        }
    }

    private static void run(Connection conn, String sql, long value) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, value);
            ps.executeUpdate();
        }
    }
}
