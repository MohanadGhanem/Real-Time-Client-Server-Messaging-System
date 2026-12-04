package csen503.service;

import csen503.model.ChatMessage;
import csen503.repository.MessageRepository;
import java.util.List;

/** Shared business logic used by HTTP today and WebSocket/SSE later. */
public final class ChatService implements ChatOperations {
    public static final long DEMO_CONVERSATION_ID = 1;
    private final MessageRepository repository;
    private final GroupChatService groups;

    public ChatService(MessageRepository repository, GroupChatService groups) {
        this.repository = repository;
        this.groups = groups;
    }

    // Current Step 1 frontend sends a nickname and a text message.
    // This is NOT an authenticated send method; replace in the real app.
    public ChatMessage sendDemoMessage(String sender, String text) {
        String cleanSender = sender == null ? "" : sender.trim();
        String cleanText = text == null ? "" : text.trim();
        if (cleanSender.isEmpty() || cleanSender.length() > 24 ||
            cleanText.isEmpty() || cleanText.length() > 500) {
            throw new IllegalArgumentException(
                "Name must be 1-24 characters and message must be 1-500 characters");
        }
        return repository.save(DEMO_CONVERSATION_ID, cleanSender, cleanText);
    }

    public List<ChatMessage> demoHistory() {
        return repository.findByConversation(DEMO_CONVERSATION_ID);
    }

    // INTEGRATION POINT: Student 1's future WebSocket handler and Student 2's
    // HTTP/SSE handler can call this. Student 3 implements the group rules.
    // Sender IDs will come from authentication, not an untrusted client field.
    public List<Long> groupRecipients(long groupId, long authenticatedSenderId) {
        return groups.recipientsForGroup(groupId, authenticatedSenderId);
    }
}
