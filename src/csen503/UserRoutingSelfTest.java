package csen503;

import csen503.http.GroupApiHandler;
import csen503.model.ChatMessage;
import csen503.model.Group;
import csen503.repository.InMemoryGroupMembershipStore;
import csen503.repository.InMemoryMessageRepository;
import csen503.repository.InMemoryPrivateConversationStore;
import csen503.service.GroupChatServiceImpl;
import csen503.service.GroupMessagingService;
import csen503.service.MessageDelivery;
import csen503.service.PrivateMessagingService;
import csen503.service.SyncService;
import csen503.websocket.ConnectionManager;
import csen503.websocket.MessageEventJson;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/** Step 4A/B/C tests without Javalin, a database, or network access. */
public final class UserRoutingSelfTest {
    private static int checks = 0;
    public static void main(String[] args) throws Exception {
        ConnectionManager connections = new ConnectionManager();
        List<String> publicRoom = new CopyOnWriteArrayList<>();
        List<String> one = new CopyOnWriteArrayList<>();
        List<String> twoA = new CopyOnWriteArrayList<>();
        List<String> twoB = new CopyOnWriteArrayList<>();
        List<String> three = new CopyOnWriteArrayList<>();

        connections.add("public", "Public demo", publicRoom::add);
        connections.addForUser("one", 1, "Ahmed", one::add);
        connections.addForUser("twoA", 2, "Sara", twoA::add);
        connections.addForUser("twoB", 2, "Sara phone", twoB::add);
        connections.addForUser("three", 3, "Omar", three::add);
        check(connections.activeCount() == 5, "five sessions registered");
        check(connections.activeForUser(2) == 2, "one user can have two sessions");
        check(connections.find("twoA").userId() == 2, "session retains user ID");
        check(connections.activeForUser(99) == 0, "offline user has zero sessions");

        InMemoryMessageRepository repo = new InMemoryMessageRepository();
        MessageDelivery live = (userId, message) -> connections.sendToUser(userId, MessageEventJson.chatEvent(message));
        PrivateMessagingService privateChat = new PrivateMessagingService(
            new InMemoryPrivateConversationStore(), repo, live);
        PrivateMessagingService.PrivateSendResult first = privateChat.send(1, "Ahmed", 2, "Hi Sara!", "p1");
        waitUntil(() -> twoA.size() == 1 && twoB.size() == 1);
        check(first.message().senderUserId() == 1, "private message retains sender ID");
        check("p1".equals(first.message().clientMessageId()), "private message retains retry ID");
        check(one.isEmpty() && three.isEmpty() && publicRoom.isEmpty(), "private message does not leak to others");
        check(twoA.get(0).contains("\"text\":\"Hi Sara!\"") && twoA.get(0).contains("\"type\":\"chat.message\""), "private live event uses shared JSON");
        check(!first.duplicate(), "first private send created message");
        check(privateChat.send(1, "Ahmed", 2, "Hi Sara!", "p1").duplicate(), "retry flagged duplicate");
        Thread.sleep(80);
        check(twoA.size() == 1 && twoB.size() == 1, "retry did not redeliver");
        check(repo.findByConversation(first.message().conversationId()).size() == 1, "retry did not save duplicate");
        check(privateChat.send(2, "Sara", 1, "Hi Ahmed!", "p2").message().conversationId()
            == first.message().conversationId(), "reverse direction shares private conversation");
        waitUntil(() -> one.size() == 1);
        check(three.isEmpty(), "third user cannot see private conversation");
        expect(IllegalArgumentException.class, () -> privateChat.send(1, "Ahmed", 2, "changed", "p1"), "conflicting retry rejected");

        GroupChatServiceImpl groups = new GroupChatServiceImpl(new InMemoryGroupMembershipStore());
        Group group = groups.createGroup(1, "Engineering", List.of(2L, 3L));
        GroupMessagingService groupMessaging = new GroupMessagingService(groups, groups, repo, live);
        ChatMessage groupMessage = groupMessaging.send(group.id(), 1, "Ahmed", "g1", "Hello team").message();
        waitUntil(() -> twoA.size() == 2 && twoB.size() == 2 && three.size() == 1);
        check(groupMessage.conversationId() == group.conversationId(), "correct group conversation ID");
        check(one.size() == 1 && publicRoom.isEmpty(), "group sender and public demo do not receive group live copy");
        check(three.get(0).contains("Hello team"), "group message delivered to member 3");
        check(groupMessaging.send(group.id(), 1, "Ahmed", "g1", "Hello team").duplicate(), "group retry detected");
        Thread.sleep(80);
        check(three.size() == 1 && twoA.size() == 2, "group retry does not redeliver");
        expect(RuntimeException.class, () -> groupMessaging.send(group.id(), 9, "Intruder", "x", "stolen"), "outsider cannot send to group");

        // Live delivery from Student 3's existing HTTP endpoint also works.
        GroupApiHandler handler = new GroupApiHandler(groups, groupMessaging, new SyncService(repo, groups));
        String form = "userId=1&sender=Ahmed&groupId=" + group.id() + "&clientMessageId=http01&text=fromHTTP";
        check(handler.handle("POST", "/api/groups/messages", null, "application/x-www-form-urlencoded", form).status() == 201,
              "Student 3 HTTP group send works with live hook");
        waitUntil(() -> three.size() == 2 && twoB.size() == 3);
        check(three.get(1).contains("fromHTTP"), "HTTP group messages pushed live via WebSocket delivery");

        // Disconnecting one device must NOT remove other sessions of same user.
        connections.remove("twoA");
        check(connections.activeForUser(2) == 1, "closing one of user's tabs leaves their second tab");
        int oldCount = twoA.size();
        privateChat.send(1, "Ahmed", 2, "after close", "p3");
        waitUntil(() -> twoB.size() == 4);
        check(twoA.size() == oldCount, "disconnected tab doesn't receive messages");
        check(twoB.get(3).contains("after close"), "remaining tab still receives targeted message");

        connections.addForUser("failed", 7, "Failed socket", text -> { throw new IllegalStateException("socket gone"); });
        connections.sendToUser(7, "test");
        waitUntil(() -> connections.activeForUser(7) == 0);
        check(connections.activeCount() == 4, "failed user session removed without affecting others");
        connections.broadcast("public only");
        check(publicRoom.size() == 1 && one.size() == 1 && three.size() == 2,
              "old public demo broadcast is isolated from private/group sessions");
        check(new SyncService(repo, groups).syncAll(2, Map.of()).get(0).messages().size() == 2,
              "Student 3 sync recovers stored group messages");
        check(MessageEventJson.ackEvent(first.message(), true, "private").contains("\"duplicate\":true"),
              "ACK reports duplicate using shared message shape");
        check(MessageEventJson.chatEvent(first.message()).contains("\"senderUserId\":1"),
              "live JSON includes canonical sender identity");

        System.out.println("PASS: " + checks + " user routing / private / group / cleanup checks");
    }

    private static void waitUntil(Condition condition) throws Exception {
        long end = System.nanoTime() + 2_000_000_000L;
        while (!condition.ok() && System.nanoTime() < end) Thread.sleep(5);
        if (!condition.ok()) throw new AssertionError("Timed out waiting for asynchronous live delivery");
    }
    private interface Condition { boolean ok(); }
    private static void check(boolean condition, String detail) {
        if (!condition) throw new AssertionError("FAIL: " + detail);
        checks++;
    }
    private static void expect(Class<? extends Throwable> type, Runnable action, String detail) {
        try { action.run(); } catch (Throwable t) { check(type.isInstance(t), detail); return; }
        throw new AssertionError("Expected failure: " + detail);
    }
}
