package csen503.service;

import csen503.model.ChatMessage;
import java.util.List;

/** Messages a client missed in one conversation. latestId is the cursor to send next time. */
public record SyncResult(long conversationId, List<ChatMessage> messages, long latestId) {}
