package csen503;

import csen503.http.PrivateHistoryJson;
import csen503.model.ChatMessage;
import csen503.repository.InMemoryMessageRepository;
import csen503.repository.InMemoryPrivateConversationStore;
import csen503.service.PrivateMessagingService;
import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;

/** Standalone, dependency-free checks for authenticated private history behavior. */
public final class PrivateHistorySelfTest {
    private static int checks;
    private PrivateHistorySelfTest() {}

    public static void main(String[] args) {
        var pairs = new InMemoryPrivateConversationStore();
        var messages = new InMemoryMessageRepository();
        List<Long> recipients = new ArrayList<>();
        var service = new PrivateMessagingService(pairs, messages, (userId, message) -> recipients.add(userId));

        check(service.listConversations(1).isEmpty(), "empty conversation list");
        check(service.listConversations(3).isEmpty(), "no access to unrelated conversations");
        check(!pairs.isParticipant(999, 1), "membership query does not create a pair");

        long firstId = service.send(1, "Ahmed", 2, "hello", "a-1").message().conversationId();
        check(pairs.findOrCreate(2, 1) == firstId, "symmetric conversation id");
        check(service.listConversations(1).size() == 1, "sender lists own conversation");
        check(service.listConversations(2).get(0).otherUserId() == 1, "peer identity for recipient");
        check(service.listConversations(3).isEmpty(), "unrelated user sees no private list");
        check(service.listConversations(1).get(0).otherUserId() == 2, "peer identity for sender");

        ChatMessage second = service.send(2, "Sara", 1, "line\n\"quoted\"", "s-1").message();
        service.send(1, "Ahmed", 2, "third", "a-2");
        check(recipients.equals(List.of(2L, 1L, 2L)), "live recipients unchanged");

        var page1 = service.history(1, firstId, 0, 2);
        check(page1.messages().size() == 2 && page1.hasMore(), "bounded first page");
        check(page1.messages().get(0).text().equals("hello"), "oldest-first history");
        check(page1.nextAfterId() == second.id(), "cursor is last delivered message id");
        var page2 = service.history(2, firstId, page1.nextAfterId(), 2);
        check(page2.messages().size() == 1 && !page2.hasMore(), "last page and hasMore");
        check(service.history(1, firstId, page2.nextAfterId(), 2).messages().isEmpty(), "empty page");

        long anotherId = service.send(1, "Ahmed", 4, "secret", "a-4").message().conversationId();
        check(service.listConversations(1).size() == 2, "multiple conversations for one user");
        check(service.listConversations(2).size() == 1, "recipient does not see unrelated pair");
        check(service.listConversations(4).get(0).conversationId() == anotherId, "second recipient sees only own pair");
        check(throwsNotFound(() -> service.history(3, firstId, 0, 50)), "non-participant denied");
        check(throwsNotFound(() -> service.history(4, firstId, 0, 50)), "other private participant denied");
        check(throwsNotFound(() -> service.history(1, 9999, 0, 50)), "unknown conversation denied identically");
        check(!pairs.isParticipant(9999, 1), "history lookup creates no conversations");
        check(throwsBadInput(() -> service.history(1, firstId, -1, 5)), "negative cursor rejected");
        check(throwsBadInput(() -> service.history(1, firstId, 0, 0)), "zero page size rejected");
        check(throwsBadInput(() -> service.history(1, firstId, 0, 101)), "oversize page rejected");

        var listJson = PrivateHistoryJson.conversations(service.listConversations(1));
        check(listJson.contains("\"otherUserId\":2"), "conversation JSON contains peer ID");
        check(listJson.contains("\"otherUsername\":null"), "memory-mode missing names are JSON null");
        var historyJson = PrivateHistoryJson.history(page1);
        check(historyJson.contains("\\n\\\"quoted\\\""), "message JSON escapes newline and quotes");
        check(historyJson.contains("\"hasMore\":true"), "history JSON contains pagination flags");
        check(service.send(1, "Ahmed", 2, "hello", "a-1").duplicate(), "retry still deduplicates");
        check(service.history(1, firstId, 0, 100).messages().size() == 3, "retry not duplicated in history");

        System.out.println("PASS: " + checks + " private history and authorization checks");
    }

    private static boolean throwsNotFound(Runnable r) {
        try { r.run(); return false; } catch (NoSuchElementException expected) { return true; }
    }
    private static boolean throwsBadInput(Runnable r) {
        try { r.run(); return false; } catch (IllegalArgumentException expected) { return true; }
    }
    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError("FAIL: " + name);
        checks++;
        System.out.println("PASS: " + name);
    }
}
