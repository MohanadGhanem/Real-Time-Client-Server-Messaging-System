package csen503.repository;

import csen503.model.ChatMessage;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/** Temporary, thread-safe storage for Phase 1; NOT persistent. */
public final class InMemoryMessageRepository implements MessageRepository {
    private final List<ChatMessage> messages = new ArrayList<>();
    private long nextId = 1;

    @Override
    public synchronized ChatMessage save(long conversationId, String sender, String text) {
        ChatMessage message = new ChatMessage(
            nextId++, conversationId, sender, text, Instant.now().toString());
        messages.add(message);
        if (messages.size() > 100) messages.remove(0); // Phase 1 demo limit
        return message;
    }

    @Override
    public synchronized List<ChatMessage> findByConversation(long conversationId) {
        List<ChatMessage> result = new ArrayList<>();
        for (ChatMessage message : messages) {
            if (message.conversationId() == conversationId) result.add(message);
        }
        return List.copyOf(result);
    }
}
