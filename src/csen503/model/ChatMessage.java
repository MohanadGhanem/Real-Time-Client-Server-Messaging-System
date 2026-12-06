package csen503.model;

/**
 * Shared stored-message model for HTTP, WebSocket, SSE, and group sync.
 *
 * id and createdAt come from the server/repository. senderUserId is the
 * verified numeric account ID for real messages; sender is the display name.
 * A client-generated clientMessageId is reused on retries to avoid duplicates.
 *
 * Legacy demo messages are not authenticated: senderUserId=0 and
 * clientMessageId=null. The five-argument constructor preserves the existing
 * demonstration code while authenticated messaging is being implemented.
 */
public record ChatMessage(
    long id,
    long conversationId,
    long senderUserId,
    String sender,
    String text,
    String clientMessageId,
    String createdAt
) {
    /** Compatibility constructor for the original unauthenticated demo. */
    public ChatMessage(long id, long conversationId, String sender, String text, String createdAt) {
        this(id, conversationId, 0L, sender, text, null, createdAt);
    }
}
