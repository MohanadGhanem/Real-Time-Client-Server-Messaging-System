package csen503.service;

import csen503.model.ChatMessage;
import csen503.model.Group;
import csen503.repository.MessageRepository;
import csen503.repository.SaveResult;
import java.util.List;

/**
 * Student 3: sending a message to a group.
 *
 * Order of operations (this order is what prevents message loss):
 *   1. check the sender is a member and work out the recipients
 *   2. SAVE the message (idempotent: a retry returns the original)
 *   3. try to push it live to every recipient (best effort)
 * Because step 2 comes before step 3, a recipient that is offline, or whose
 * socket just closed, is never a problem: it fetches the message with
 * SyncService when it comes back.
 */
public final class GroupMessagingService {
    public static final int MAX_SENDER_NAME = 24;
    public static final int MAX_TEXT = 2000;
    public static final int MAX_CLIENT_ID = 64;

    private final GroupChatService recipients;
    private final GroupManagement groups;
    private final MessageRepository repository;
    private final MessageDelivery delivery;
    /** Makes "save + hand to delivery" one step, so every client is handed messages in id order. */
    private final Object sendLock = new Object();

    public GroupMessagingService(GroupChatService recipients, GroupManagement groups,
                                 MessageRepository repository, MessageDelivery delivery) {
        this.recipients = recipients;
        this.groups = groups;
        this.repository = repository;
        this.delivery = delivery;
    }

    /**
     * @param senderUserId  from the authenticated session (not trusted from the browser)
     * @param senderName    display name shown in the chat
     * @param clientMessageId unique per message, created by the client, REUSED when it retries
     * @param text          stored exactly as typed (not trimmed, so \n and quotes survive)
     */
    public GroupSendResult send(long groupId, long senderUserId, String senderName,
                                String clientMessageId, String text) {
        String name = senderName == null ? "" : senderName.trim();
        if (name.isEmpty() || name.length() > MAX_SENDER_NAME)
            throw new IllegalArgumentException("Sender name must be 1-" + MAX_SENDER_NAME + " characters");
        if (text == null || text.isBlank() || text.length() > MAX_TEXT)
            throw new IllegalArgumentException("Message must be 1-" + MAX_TEXT + " characters");
        if (clientMessageId == null || clientMessageId.isBlank() || clientMessageId.length() > MAX_CLIENT_ID)
            throw new IllegalArgumentException("clientMessageId is required (max " + MAX_CLIENT_ID + " characters)");

        List<Long> targets = recipients.recipientsForGroup(groupId, senderUserId); // throws if not a member
        Group group = groups.getGroup(senderUserId, groupId);

        synchronized (sendLock) {
            SaveResult saved = repository.saveIdempotent(
                group.conversationId(), senderUserId, name, text, clientMessageId);
            if (saved.created()) {
                for (long user : targets) {
                    try {
                        delivery.deliver(user, saved.message());
                    } catch (RuntimeException e) {
                        // One broken connection must never stop the others.
                        System.err.println("Live delivery to user " + user + " failed: " + e);
                    }
                }
            }
            return new GroupSendResult(saved.message(), targets, !saved.created());
        }
    }
}
