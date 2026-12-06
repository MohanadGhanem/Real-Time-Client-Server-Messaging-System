package csen503.repository;

import csen503.model.ChatMessage;

/** Result of an idempotent save. created=false means "this was a retry; here is the original". */
public record SaveResult(ChatMessage message, boolean created) {}
