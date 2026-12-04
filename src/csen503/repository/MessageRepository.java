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
}
