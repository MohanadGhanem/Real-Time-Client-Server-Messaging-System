package csen503.repository;

import csen503.model.ChatMessage;
import java.util.List;

/**
 * Storage interface. ChatService should not know whether messages are stored
 * in an ArrayList or by Student 4's Python + SQLite service.
 */
public interface MessageRepository {
    ChatMessage save(long conversationId, String sender, String text);
    List<ChatMessage> findByConversation(long conversationId);

    /**
     * (Student 3) Save a message at most ONCE per (conversation, sender, clientMessageId).
     * A retry with the same clientMessageId returns the original with created=false.
     * Student 4's DB should enforce the same rule with a unique constraint.
     */
    SaveResult saveIdempotent(long conversationId, long senderUserId, String sender,
                              String text, String clientMessageId);

    /** (Student 3) Messages of a conversation with id strictly greater than afterId, oldest first. */
    List<ChatMessage> findAfter(long conversationId, long afterId);
}
