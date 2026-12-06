package csen503.service;

import csen503.http.SseHandler;
import csen503.websocket.ConnectionManager;
import csen503.model.ChatMessage;

public class MessageBroadcaster {

    private final ConnectionManager connections;
    private final SseHandler sse;

    public MessageBroadcaster(ConnectionManager connections,
                              SseHandler sse) {
        this.connections = connections;
        this.sse = sse;
    }

    public void broadcast(ChatMessage message) {

        String json = "{"
                + "\"id\":" + message.id()
                + ",\"conversationId\":" + message.conversationId()
                + ",\"sender\":" + jsonString(message.sender())
                + ",\"text\":" + jsonString(message.text())
                + ",\"createdAt\":" + jsonString(message.createdAt())
                + "}";

        connections.broadcast(
                "{\"type\":\"chat.message\",\"message\":" + json + "}"
        );

        sse.broadcast(json);
    }

    private static String jsonString(String value) {

        StringBuilder out = new StringBuilder("\"");

        for (char c : value.toCharArray()) {
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");

                default -> {
                    if (c < 32)
                        out.append(String.format("\\u%04x", (int) c));
                    else
                        out.append(c);
                }
            }
        }

        return out.append('"').toString();
    }
}