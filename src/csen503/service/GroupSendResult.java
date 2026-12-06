package csen503.service;

import csen503.model.ChatMessage;
import java.util.List;

/**
 * duplicate=true means the client retried a message we already had; the
 * original is returned and nothing was delivered a second time.
 */
public record GroupSendResult(ChatMessage message, List<Long> recipients, boolean duplicate) {}
