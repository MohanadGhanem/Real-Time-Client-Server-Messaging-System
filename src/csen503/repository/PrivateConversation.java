package csen503.repository;

/** The authenticated user's view of one private conversation (never another user's conversations). */
public record PrivateConversation(
        long conversationId,
        long otherUserId,
        String otherUsername,
        String otherDisplayName
) {}
