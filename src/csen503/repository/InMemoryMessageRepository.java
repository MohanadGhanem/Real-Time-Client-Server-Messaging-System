package csen503.repository;

import csen503.model.ChatMessage;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Temporary, thread-safe storage for Phase 1; NOT persistent.
 * (Student 3 change: the old 100-message cap was removed, because silently
 * deleting old messages makes reconnect sync lose messages.)
 */
public final class InMemoryMessageRepository implements MessageRepository {
    private final List<ChatMessage> messages = new ArrayList<>();   // always in ascending id order
    private final Map<String, ChatMessage> byClientId = new HashMap<>();
    private long nextId = 1;

    @Override
    public synchronized ChatMessage save(long conversationId, String sender, String text) {
        ChatMessage message = new ChatMessage(
            nextId++, conversationId, sender, text, Instant.now().toString());
        messages.add(message);
        return message;
    }

    @Override
    public synchronized SaveResult saveIdempotent(long conversationId, long senderUserId,
                                                  String sender, String text, String clientMessageId) {
        String key = conversationId + "|" + senderUserId + "|" + clientMessageId;
        ChatMessage existing = byClientId.get(key);
        if (existing != null) {
            if (!existing.text().equals(text))
                throw new IllegalArgumentException("clientMessageId reused with different text");
            return new SaveResult(existing, false);
        }
        // Do NOT call the legacy save(): that constructor has no user or retry ID.
        ChatMessage saved = new ChatMessage(
            nextId++, conversationId, senderUserId, sender, text,
            clientMessageId, Instant.now().toString());
        messages.add(saved);
        byClientId.put(key, saved);
        return new SaveResult(saved, true);
    }

    @Override
    public synchronized List<ChatMessage> findByConversation(long conversationId) {
        return findAfter(conversationId, 0);
    }

    @Override
    public synchronized List<ChatMessage> findAfter(long conversationId, long afterId) {
        List<ChatMessage> result = new ArrayList<>();
        for (ChatMessage message : messages) {
            if (message.conversationId() == conversationId && message.id() > afterId) result.add(message);
        }
        return List.copyOf(result);
    }
}
