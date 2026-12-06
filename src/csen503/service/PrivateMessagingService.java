package csen503.service;

import csen503.model.ChatMessage;
import csen503.repository.MessageRepository;
import csen503.repository.PrivateConversationStore;
import csen503.repository.SaveResult;

/** Student 1. Private messages: check IDs, save exactly once, then queue live delivery. */
public final class PrivateMessagingService {
    public record PrivateSendResult(ChatMessage message, boolean duplicate) {}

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
