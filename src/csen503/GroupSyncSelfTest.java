package csen503;

import csen503.http.GroupApiHandler;
import csen503.model.ChatMessage;
import csen503.model.Group;
import csen503.repository.InMemoryGroupMembershipStore;
import csen503.repository.InMemoryMessageRepository;
import csen503.repository.MessageRepository;
import csen503.service.*;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;

/**
 * Student 3 tests: groups, group messaging, sync, deduplication.
 * Plain Java (no JUnit), same style as ArchitectureSelfTest. Run: test-groups.bat / test-groups.sh
 */
public final class GroupSyncSelfTest {
    private static int passed = 0;

    public static void main(String[] args) throws Exception {
        groupRules();
        sendingAndDelivery();
        offlineSync();
        retriesAndDuplicates();
        removalAndPermissions();
        manyMessagesAndThreads();
        httpEndpoints();
        System.out.println("ALL " + passed + " CHECKS PASSED");
    }

    // A fresh set of services wired together, with a fake "live connection" recorder.
    static final class Env {
        final MessageRepository repo = new InMemoryMessageRepository();
        final GroupChatServiceImpl groups = new GroupChatServiceImpl(new InMemoryGroupMembershipStore());
        final Map<Long, List<ChatMessage>> live = new ConcurrentHashMap<>();   // what each user received live
        final Set<Long> broken = ConcurrentHashMap.newKeySet();                // users whose socket "throws"
        final GroupMessagingService messaging = new GroupMessagingService(groups, groups, repo, (user, m) -> {
            if (broken.contains(user)) throw new IllegalStateException("socket closed");
            live.computeIfAbsent(user, k -> new CopyOnWriteArrayList<>()).add(m);
        });
        final SyncService sync = new SyncService(repo, groups);
        int liveCount(long user) { return live.getOrDefault(user, List.of()).size(); }
    }

    static void groupRules() {
        Env e = new Env();
        Group g = e.groups.createGroup(1, "Team", List.of(2L, 3L));
        check(g.members().equals(new LinkedHashSet<>(List.of(1L, 2L, 3L))), "creator is a member; group has 1,2,3");
        check(g.conversationId() >= 1000, "group conversation id does not collide with demo room (1)");
        check(e.groups.recipientsForGroup(g.id(), 1).equals(List.of(2L, 3L)), "recipients exclude the sender: [2,3]");
        check(e.groups.recipientsForGroup(g.id(), 2).equals(List.of(1L, 3L)), "recipients for sender 2 are [1,3]");
        expect(NotAuthorizedException.class, () -> e.groups.recipientsForGroup(g.id(), 9), "non-member rejected by recipientsForGroup");
        expect(IllegalArgumentException.class, () -> e.groups.recipientsForGroup(999, 1), "unknown group rejected");
        expect(IllegalArgumentException.class, () -> e.groups.createGroup(1, "  ", List.of(2L)), "blank group name rejected");
        expect(IllegalArgumentException.class, () -> e.groups.createGroup(1, "Solo", List.of()), "one-person group rejected");
    }

    static void sendingAndDelivery() {
        Env e = new Env();
        Group g = e.groups.createGroup(1, "Team", List.of(2L, 3L, 4L));
        GroupSendResult r = e.messaging.send(g.id(), 1, "Ann", "c1", "hello");
        check(r.recipients().equals(List.of(2L, 3L, 4L)), "send reports recipients 2,3,4");
        check(e.liveCount(2) == 1 && e.liveCount(3) == 1 && e.liveCount(4) == 1, "every connected member got it live");
        check(e.liveCount(1) == 0, "sender does not get a live copy of their own message");

        e.broken.add(3L);                                      // user 3's socket is closed
        e.messaging.send(g.id(), 1, "Ann", "c2", "second");
        check(e.liveCount(2) == 2 && e.liveCount(4) == 2, "a broken connection does not stop delivery to the others");
        check(e.repo.findByConversation(g.conversationId()).size() == 2, "message was still saved for the broken user");
    }

    static void offlineSync() {
        Env e = new Env();
        Group g = e.groups.createGroup(1, "Team", List.of(2L, 3L));
        long conv = g.conversationId();
        ChatMessage first = e.messaging.send(g.id(), 1, "Ann", "a", "one").message();
        e.broken.add(3L);                                      // user 3 goes offline
        e.messaging.send(g.id(), 1, "Ann", "b", "two");
        e.messaging.send(g.id(), 2, "Bob", "c", "three");
        e.messaging.send(g.id(), 1, "Ann", "d", "four");

        SyncResult r = e.sync.syncConversation(3, conv, first.id());   // 3 had only seen the first one
        check(r.messages().size() == 3, "reconnecting user gets exactly the 3 missed messages");
        check(r.messages().get(0).text().equals("two") && r.messages().get(2).text().equals("four"), "missed messages are in order");
        check(e.sync.syncConversation(3, conv, r.latestId()).messages().isEmpty(), "syncing again with the new cursor returns nothing (no repeats)");

        List<ChatMessage> screen = new ArrayList<>(List.of(first));
        screen = SyncService.mergeUnique(screen, r.messages());
        screen = SyncService.mergeUnique(screen, r.messages());        // same batch arrives twice
        screen = SyncService.mergeUnique(screen, List.of(first));      // overlap of live + history
        check(screen.size() == 4, "merging overlapping live and history messages leaves no duplicates");

        Map<Long, Long> cursors = Map.of(conv, first.id());
        List<SyncResult> all = e.sync.syncAll(3, cursors);
        check(all.size() == 1 && all.get(0).messages().size() == 3, "syncAll catches up every group of the user");
        check(e.sync.syncAll(3, Map.of()).get(0).messages().size() == 4, "syncAll with no cursor returns full history");

        e.messaging.send(g.id(), 1, "Ann", "e", "five");
        ChatMessage demo = e.repo.save(ChatService.DEMO_CONVERSATION_ID, "Zed", "demo room message");
        check(e.sync.syncConversation(3, conv, 0).messages().stream().noneMatch(m -> m.id() == demo.id()),
              "other conversations never leak into a group's history");
    }

    static void retriesAndDuplicates() {
        Env e = new Env();
        Group g = e.groups.createGroup(1, "Team", List.of(2L));
        GroupSendResult a = e.messaging.send(g.id(), 1, "Ann", "same-id", "hello");
        GroupSendResult b = e.messaging.send(g.id(), 1, "Ann", "same-id", "hello");
        check(!a.duplicate() && b.duplicate(), "retry is flagged as a duplicate");
        check(a.message().id() == b.message().id(), "retry returns the original message id");
        check(a.message().senderUserId() == 1L && "same-id".equals(a.message().clientMessageId()),
              "idempotent save retains numeric sender and client retry id");
        check(b.message().senderUserId() == 1L && "same-id".equals(b.message().clientMessageId()),
              "retry returns the original metadata as well as the original id");
        check(e.repo.findByConversation(g.conversationId()).size() == 1, "only one copy stored");
        check(e.liveCount(2) == 1, "retry is not delivered a second time");
        ChatMessage fromBob = e.messaging.send(g.id(), 2, "Bob", "same-id", "hi").message(); // different sender
        check(e.repo.findByConversation(g.conversationId()).size() == 2, "same clientMessageId from another sender is a different message");
        check(fromBob.senderUserId() == 2L && "same-id".equals(fromBob.clientMessageId()),
              "second sender's user id and retry id are preserved independently");
        String tricky = "  line1\nline2\t\"quoted\" {x}|\\n  ";
        ChatMessage t = e.messaging.send(g.id(), 1, "Ann", "t1", tricky).message();
        check(t.text().equals(tricky), "message text is stored exactly as typed (newlines, tabs, quotes, spaces)");
        check("t1".equals(t.clientMessageId()), "retry id survives a message with escaped content");
        ChatMessage legacy = e.repo.save(ChatService.DEMO_CONVERSATION_ID, "Guest", "old demo");
        check(legacy.senderUserId() == 0L && legacy.clientMessageId() == null,
              "five-field demo messages retain legacy identity defaults");
    }

    static void removalAndPermissions() {
        Env e = new Env();
        Group g = e.groups.createGroup(1, "Team", List.of(2L, 3L));
        expect(NotAuthorizedException.class, () -> e.groups.addMember(2, g.id(), 4), "non-admin cannot add members");
        expect(NotAuthorizedException.class, () -> e.groups.removeMember(2, g.id(), 3), "non-admin cannot remove others");
        check(e.groups.addMember(1, g.id(), 4).hasMember(4), "admin can add a member");
        check(e.groups.addMember(1, g.id(), 4).members().size() == 4, "adding an existing member changes nothing");
        check(!e.groups.removeMember(1, g.id(), 3).hasMember(3), "admin can remove a member");
        check(!e.groups.removeMember(4, g.id(), 4).hasMember(4), "a member can leave");
        expect(IllegalArgumentException.class, () -> e.groups.removeMember(1, g.id(), 1), "admin cannot be removed");

        e.messaging.send(g.id(), 1, "Ann", "m1", "after removal");
        check(e.liveCount(3) == 0, "removed member gets no live message");
        expect(NotAuthorizedException.class, () -> e.messaging.send(g.id(), 3, "Cy", "x", "hi"), "removed member cannot send");
        expect(NotAuthorizedException.class, () -> e.sync.syncConversation(3, g.conversationId(), 0), "removed member cannot read history");
        expect(NotAuthorizedException.class, () -> e.sync.syncConversation(9, g.conversationId(), 0), "outsider cannot read history");
        check(e.groups.groupsOf(3).isEmpty() && e.groups.groupsOf(1).size() == 1, "groupsOf lists only groups the user is in");
    }

    static void manyMessagesAndThreads() throws Exception {
        Env e = new Env();
        Group g = e.groups.createGroup(1, "Load", List.of(2L, 3L, 4L, 5L));
        ExecutorService pool = Executors.newFixedThreadPool(8);
        List<Future<?>> jobs = new ArrayList<>();
        for (int t = 0; t < 8; t++) {
            final long sender = 1 + (t % 5);
            final int worker = t;
            jobs.add(pool.submit(() -> { for (int i = 0; i < 50; i++) e.messaging.send(g.id(), sender, "U" + sender, "w" + worker + "-" + i, "msg " + i); }));
        }
        for (Future<?> f : jobs) f.get();
        pool.shutdown();
        List<ChatMessage> all = e.sync.syncConversation(2, g.conversationId(), 0).messages();
        check(all.size() == 400, "400 concurrent messages: none lost (more than the old 100 limit)");
        check(all.stream().map(ChatMessage::id).distinct().count() == 400, "400 concurrent messages: no duplicate ids");
        boolean ascending = true;
        for (int i = 1; i < all.size(); i++) if (all.get(i).id() <= all.get(i - 1).id()) ascending = false;
        check(ascending, "history is in ascending id order");
        List<ChatMessage> liveFor2 = e.live.get(2L);
        int fromOthers = (int) all.stream().filter(m -> !m.sender().equals("U2")).count();
        check(liveFor2.size() == fromOthers, "user 2 received live every message not sent by themself");
        boolean liveOrdered = true;
        for (int i = 1; i < liveFor2.size(); i++) if (liveFor2.get(i).id() < liveFor2.get(i - 1).id()) liveOrdered = false;
        check(liveOrdered, "live messages reach a client in id order (so its cursor is safe)");
    }

    // ---- the HTTP layer's logic, called directly (no web framework needed) ------------

    static final String FORM = "application/x-www-form-urlencoded; charset=UTF-8";

    static GroupApiHandler.Response post(GroupApiHandler h, String path, String form) { return h.handle("POST", path, null, FORM, form); }
    static GroupApiHandler.Response get(GroupApiHandler h, String path, String query) { return h.handle("GET", path, query, null, ""); }

    static void httpEndpoints() {
        Env e = new Env();
        GroupApiHandler h = new GroupApiHandler(e.groups, e.messaging, e.sync);

        GroupApiHandler.Response created = post(h, "/api/groups", "userId=1&name=Team&members=2,3");
        check(created.status() == 201 && created.body().contains("\"members\":[1,2,3]"), "HTTP: create group -> 201");
        String text = "Arabic: \u0645\u0631\u062d\u0628\u0627 \"q\" \\ {x}|\nline2\t\\n";
        String sendForm = "userId=1&sender=Ann&groupId=1&clientMessageId=k1&text=" + enc(text);
        GroupApiHandler.Response sent = post(h, "/api/groups/messages", sendForm);
        check(sent.status() == 201 && sent.body().contains("\"recipients\":[2,3]"), "HTTP: group send -> 201 with recipients");
        check(sent.body().contains("\"senderUserId\":1") && sent.body().contains("\"clientMessageId\":\"k1\""),
              "HTTP: group send returns canonical message identity fields");
        GroupApiHandler.Response retry = post(h, "/api/groups/messages", sendForm);
        check(retry.status() == 200 && retry.body().contains("\"duplicate\":true"), "HTTP: retry -> 200 duplicate, not stored twice");
        GroupApiHandler.Response sync = get(h, "/api/groups/sync", "userId=3&cursors=1000:0");
        check(sync.status() == 200 && sync.body().contains("\\n") && sync.body().contains("\\\\n"), "HTTP: newline and a typed backslash-n are escaped differently");
        check(sync.body().contains("\u0645\u0631\u062d\u0628\u0627"), "HTTP: Arabic text survives");
        check(count(sync.body(), "\"text\"") == 1, "HTTP: sync returns exactly one copy");
        check(sync.body().contains("\"senderUserId\":1") && sync.body().contains("\"clientMessageId\":\"k1\""),
              "HTTP: sync includes sender ID and retry ID from stored message");
        check(get(h, "/api/groups/sync", "userId=3&cursors=1000:1").body().contains("\"messages\":[]"), "HTTP: sync after the latest id returns nothing");
        check(post(h, "/api/groups/add", "userId=2&groupId=1&memberId=4").status() == 403, "HTTP: non-admin add -> 403");
        check(post(h, "/api/groups/add", "userId=1&groupId=1&memberId=4").status() == 200, "HTTP: admin add -> 200");
        check(post(h, "/api/groups/messages", "userId=9&sender=X&groupId=1&clientMessageId=z&text=hi").status() == 403, "HTTP: outsider send -> 403");
        check(post(h, "/api/groups/messages", "userId=1&sender=Ann&groupId=1&text=hi").status() == 400, "HTTP: missing clientMessageId -> 400");
        check(h.handle("POST", "/api/groups/messages", null, "application/json", "{}").status() == 400, "HTTP: wrong content type -> 400");
        check(get(h, "/api/groups", "userId=4").body().contains("\"name\":\"Team\""), "HTTP: list my groups");
        check(post(h, "/api/groups/remove", "userId=4&groupId=1&memberId=4").status() == 200, "HTTP: member leaves -> 200");
        check(get(h, "/api/groups/sync", "userId=4").body().contains("\"conversations\":[]"), "HTTP: user who left has no group conversations");
        check(get(h, "/api/nothing", "userId=1").status() == 404, "HTTP: unknown route -> 404");
        check(get(h, "/api/groups/sync", "").status() == 400, "HTTP: missing userId -> 400");
    }

    // ---- tiny helpers ----------------------------------------------------------------

    static String enc(String s) { return URLEncoder.encode(s, StandardCharsets.UTF_8); }

    static int count(String s, String what) { int n = 0, i = 0; while ((i = s.indexOf(what, i)) >= 0) { n++; i += what.length(); } return n; }

    static void expect(Class<? extends Throwable> type, Runnable action, String name) {
        try { action.run(); }
        catch (Throwable t) { check(type.isInstance(t), name); return; }
        check(false, name + " (nothing was thrown)");
    }

    static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError("FAILED: " + name);
        passed++;
        System.out.println("PASS  " + name);
    }
}
