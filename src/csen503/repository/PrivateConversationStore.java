package csen503.repository;

/** Conversation IDs for a pair of users. Student 4 will implement persistence later. */
public interface PrivateConversationStore {
    long findOrCreate(long firstUserId, long secondUserId);
}
