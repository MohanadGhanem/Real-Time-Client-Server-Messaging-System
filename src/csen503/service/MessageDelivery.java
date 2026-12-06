package csen503.service;

import csen503.model.ChatMessage;

/**
 * The hook for LIVE delivery (Student 1's WebSocket / Student 2's SSE).
 * Implement deliver() to put the message in that user's outgoing queue.
 *
 * RULES for implementers:
 *  - It must be NON-BLOCKING (queue it; don't write to a socket here), because
 *    it is called while the group send lock is held.
 *  - It may throw or silently drop (user offline, socket closed). That is fine:
 *    the message is already stored, and the user gets it through SyncService.
 */
@FunctionalInterface
public interface MessageDelivery {
    void deliver(long recipientUserId, ChatMessage message);

    /** Used until push connections exist; clients then only get messages by polling/sync. */
    MessageDelivery NONE = (userId, message) -> {};
}
