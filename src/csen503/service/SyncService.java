package csen503.service;

import csen503.model.ChatMessage;
import csen503.model.Group;
import csen503.repository.MessageRepository;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Student 3: "what did I miss?" after a reconnect, without duplicates.
 *
 * The client keeps a cursor per conversation = the highest message id it has.
 * It asks for messages with id STRICTLY GREATER than the cursor, so the server
 * never repeats what the client already has.
 *
 * Correct reconnect order (for Students 1/2's push code):
 *   1. register the new live connection  2. THEN call sync.
 * A message sent between the two steps may arrive both live and in the sync
 * result; the client drops it by id (see mergeUnique), so that is harmless.
 * The other order could lose a message, so don't do it.
 */
public final class SyncService {
    /** The demo room is open to everyone; every other conversation must be a group the user is in. */
    public static final long DEMO_CONVERSATION_ID = ChatService.DEMO_CONVERSATION_ID;

    private final MessageRepository repository;
    private final GroupManagement groups;

    public SyncService(MessageRepository repository, GroupManagement groups) {
        this.repository = repository;
        this.groups = groups;
    }

    /** Messages in one conversation after afterId (0 = from the beginning). */
    public SyncResult syncConversation(long userId, long conversationId, long afterId) {
        if (afterId < 0) throw new IllegalArgumentException("afterId must be >= 0");
        if (conversationId != DEMO_CONVERSATION_ID) {
            Group group = groups.findByConversationId(conversationId)
                .orElseThrow(() -> new IllegalArgumentException("No such conversation: " + conversationId));
            if (!group.hasMember(userId)) throw new NotAuthorizedException("Not a member of this conversation");
        }
        List<ChatMessage> missed = repository.findAfter(conversationId, afterId);
        long latest = missed.isEmpty() ? afterId : missed.get(missed.size() - 1).id();
        return new SyncResult(conversationId, missed, latest);
    }

    /**
     * The one call a phone makes after reconnecting: catch up in EVERY group the
     * user belongs to. cursors maps conversationId -> last id the client has
     * (a missing entry means "I have nothing", so the full history is returned).
     */
    public List<SyncResult> syncAll(long userId, Map<Long, Long> cursors) {
        List<SyncResult> results = new ArrayList<>();
        for (Group g : groups.groupsOf(userId)) {
            long after = cursors.getOrDefault(g.conversationId(), 0L);
            results.add(syncConversation(userId, g.conversationId(), after));
        }
        return results;
    }

    /**
     * The client-side rule, written in Java so it can be tested: combine messages
     * already shown with newly arrived ones (live push, sync, or both), drop repeats
     * by id, and sort by id. The JavaScript frontend must do the same.
     */
    public static List<ChatMessage> mergeUnique(List<ChatMessage> existing, List<ChatMessage> incoming) {
        Map<Long, ChatMessage> byId = new TreeMap<>();
        for (ChatMessage m : existing) byId.put(m.id(), m);
        for (ChatMessage m : incoming) byId.putIfAbsent(m.id(), m);
        List<ChatMessage> merged = new ArrayList<>(byId.values());
        merged.sort(Comparator.comparingLong(ChatMessage::id));
        return merged;
    }
}
