package csen503.model;

/**
 * Shared message model; transport adapters and services use this class.
 * The sender is still a display name in the temporary Step 1 demo.
 * Authentication and numeric sender IDs are planned for a later phase.
 */
public record ChatMessage(
    long id,
    long conversationId,
    String sender,
    String text,
    String createdAt
) {}
