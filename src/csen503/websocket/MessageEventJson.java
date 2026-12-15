package csen503.websocket;

import csen503.model.ChatMessage;

/** Shared JSON output for incoming private/group messages and sender ACKs. */
public final class MessageEventJson {
    private MessageEventJson() {}

    /** One identical stored-message JSON envelope for private and group live delivery. */
    public static String chatEvent(ChatMessage message) {
        return "{\"type\":\"chat.message\",\"message\":" + messageJson(message) + "}";
    }

    public static String ackEvent(ChatMessage message, boolean duplicate, String kind) {
        return "{\"type\":\"message.ack\",\"kind\":" + jsonString(kind)
            + ",\"duplicate\":" + duplicate + ",\"message\":" + messageJson(message) + "}";
    }

    public static String messageJson(ChatMessage message) {
        return "{\"id\":" + message.id()
                + ",\"conversationId\":" + message.conversationId()
                + ",\"senderUserId\":" + message.senderUserId()
                + ",\"sender\":" + jsonString(message.sender())
                + ",\"text\":" + jsonString(message.text())
                + ",\"clientMessageId\":" + nullableJsonString(message.clientMessageId())
                + ",\"createdAt\":" + jsonString(message.createdAt())
                + "}";
    }

    public static String errorEvent(String text) {
        return "{\"type\":\"system.error\",\"text\":" + jsonString(text == null ? "Invalid request" : text) + "}";
    }
    private static String nullableJsonString(String s) { return s == null ? "null" : jsonString(s); }
    /** Shared JSON string escaping for HTTP history and WebSocket message formats. */
    public static String jsonString(String value) {
        StringBuilder out = new StringBuilder("\"");
        for (char c : value.toCharArray()) {
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> { if (c < 32) out.append(String.format("\\u%04x", (int) c)); else out.append(c); }
            }
        }
        return out.append('"').toString();
    }
}
