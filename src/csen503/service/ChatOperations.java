package csen503.service;

import csen503.model.ChatMessage;
import java.util.List;

/**
 * Common interface for protocol adapters (HTTP, WebSocket, SSE).
 * Student 1 owns the implementation; Student 2 can depend on this interface.
 */
public interface ChatOperations {
    ChatMessage sendDemoMessage(String sender, String text);
    List<ChatMessage> demoHistory();
    List<Long> groupRecipients(long groupId, long authenticatedSenderId);
}
