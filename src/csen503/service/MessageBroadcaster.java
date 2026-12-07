package csen503.service;

import csen503.http.SseHandler;
import csen503.model.ChatMessage;
import csen503.websocket.ConnectionManager;
import csen503.websocket.MessageEventJson;

public class MessageBroadcaster {

    private final ConnectionManager connections;
    private final SseHandler sse;

    public MessageBroadcaster(
            ConnectionManager connections,
            SseHandler sse) {

        this.connections = connections;
        this.sse = sse;
    }

    public void broadcast(ChatMessage message) {

        // Only public demo messages may be broadcast.
        if (message.senderUserId() != 0L) {
            throw new IllegalArgumentException(
                    "Private and group messages require targeted delivery");
        }

        connections.broadcast(
                MessageEventJson.chatEvent(message));

        sse.broadcast(
                MessageEventJson.messageJson(message));
    }
}