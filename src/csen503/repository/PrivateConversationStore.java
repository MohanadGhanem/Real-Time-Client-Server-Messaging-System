package csen503.repository;

import java.util.List;

/** Persistent pair IDs and read-only participant-scoped private conversation discovery. */
public interface PrivateConversationStore {
    long findOrCreate(long firstUserId, long secondUserId);

    /** Only conversations involving userId; returned newest conversation ID first. */
    List<PrivateConversation> findByUser(long userId);

    /** Must check membership without creating a conversation. */
    boolean isParticipant(long conversationId, long userId);
}
