package csen503.service;

import csen503.model.ChatMessage;
import csen503.repository.MessageRepository;
import csen503.repository.PrivateConversationStore;
import csen503.repository.SaveResult;
import csen503.repository.PrivateConversation;
import java.util.List;
import java.util.NoSuchElementException;

/** Student 1. Private messages: check IDs, save exactly once, then queue live delivery. */
public final class PrivateMessagingService {
    public record PrivateSendResult(ChatMessage message, boolean duplicate) {}

    public record HistoryPage(long conversationId, List<ChatMessage> messages,
                              long nextAfterId, boolean hasMore) {}

    private final PrivateConversationStore conversations;
    private final MessageRepository repository;
    private final MessageDelivery delivery;
    private final Object sendLock = new Object();

    public PrivateMessagingService(PrivateConversationStore conversations, MessageRepository repository,
                                   MessageDelivery delivery) {
        this.conversations = conversations;
        this.repository = repository;
        this.delivery = delivery;
    }

    /** The logged-in user can only discover conversations they participate in. */
    public List<PrivateConversation> listConversations(long userId) {
        if (userId <= 0) throw new IllegalArgumentException("User ID must be positive");
        return conversations.findByUser(userId);
    }

    /** A missing or unauthorized conversation produces the same 404-style exception. */
    public HistoryPage history(long userId, long conversationId, long afterId, int limit) {
        if (userId <= 0 || conversationId <= 0) {
            throw new IllegalArgumentException("User and conversation IDs must be positive");
        }
        if (afterId < 0) throw new IllegalArgumentException("afterId must be zero or greater");
        if (limit < 1 || limit > 100) throw new IllegalArgumentException("limit must be 1-100");
        if (!conversations.isParticipant(conversationId, userId)) {
            throw new NoSuchElementException("Private conversation not found");
        }
        // Fetch one additional row to report whether the client should request another page.
        List<ChatMessage> found = repository.findAfterLimited(conversationId, afterId, limit + 1);
        boolean hasMore = found.size() > limit;
        List<ChatMessage> page = List.copyOf(found.subList(0, Math.min(limit, found.size())));
        long nextAfterId = page.isEmpty() ? afterId : page.get(page.size() - 1).id();
        return new HistoryPage(conversationId, page, nextAfterId, hasMore);
    }

    public PrivateSendResult send(long senderUserId, String senderName, long recipientUserId,
                                  String text, String clientMessageId) {
        if (senderUserId <= 0 || recipientUserId <= 0 || senderUserId == recipientUserId)
            throw new IllegalArgumentException("Send to a different positive recipient user ID");
        String cleanName = senderName == null ? "" : senderName.trim();
        if (cleanName.isEmpty() || cleanName.length() > 24)
            throw new IllegalArgumentException("Sender name must be 1-24 characters");
        if (text == null || text.isBlank() || text.length() > 2000)
            throw new IllegalArgumentException("Message must be 1-2000 characters");
        if (clientMessageId == null || clientMessageId.isBlank() || clientMessageId.length() > 64)
            throw new IllegalArgumentException("clientMessageId is required (max 64 characters)");

        long conversationId = conversations.findOrCreate(senderUserId, recipientUserId);
        synchronized (sendLock) {
            SaveResult saved = repository.saveIdempotent(conversationId, senderUserId, cleanName,
                    text, clientMessageId);
            // Never redeliver on a client retry. A disconnected recipient catches up later.
            if (saved.created()) {
                try { delivery.deliver(recipientUserId, saved.message()); }
                catch (RuntimeException e) {
                    System.err.println("Private live delivery failed; message remains stored: " + e);
                }
            }
            return new PrivateSendResult(saved.message(), !saved.created());
        }
    }
}
