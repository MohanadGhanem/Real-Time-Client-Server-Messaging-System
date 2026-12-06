package csen503.websocket;

import csen503.service.MessageBroadcaster;
import csen503.model.ChatMessage;
import csen503.service.ChatOperations;
import io.javalin.config.JavalinConfig;
import csen503.monitoring.ServerMetrics;

/**
 * STUDENT 1 — Next milestone: multi-client WebSocket chat demo.
 *
 * Connect at ws://HOST:8080/ws?name=Student%20A
 * Send plain text ("Hello"). The server saves it via the EXISTING ChatService
 * and broadcasts one JSON chat.message event to all live WebSocket clients.
 *
 * CAUTION: usernames are not authenticated, every WebSocket client joins one
 * public demo conversation, and messages are still stored in memory.
 * Private/group routing, login and offline synchronization come later.
 */
public final class WebSocketHandler {
    private final ChatOperations chat;
    private final ConnectionManager connections;
    private final MessageBroadcaster broadcaster;
    private final ServerMetrics metrics;

    public WebSocketHandler(ChatOperations chat,
                        ConnectionManager connections) {

    this(chat, connections, null, null);
    }

    public WebSocketHandler(ChatOperations chat,
                            ConnectionManager connections,
                            MessageBroadcaster broadcaster) {

        this(chat, connections, broadcaster, null);
    }

    public WebSocketHandler(ChatOperations chat,
                            ConnectionManager connections,
                            MessageBroadcaster broadcaster,
                            ServerMetrics metrics) {

        this.chat = chat;
        this.connections = connections;
        this.broadcaster = broadcaster;
        this.metrics = metrics;
    }

    public void register(JavalinConfig config) {
        config.routes.ws("/ws", ws -> {
            ws.onConnect(ctx -> {
                String name = ctx.queryParam("name");
                name = name == null ? "" : name.trim();
                if (name.isEmpty() || name.length() > 24) {
                    ctx.closeSession(1008, "Name must be 1-24 characters");
                    return;
                }

                // Every connection gets a different ID, even with the same name.
                // Save a sender bound to this client's WebSocket session.
                connections.add(ctx.sessionId(), name, ctx::send);
                System.out.printf("[WebSocket] %s connected session=%s (%d active)%n",
                        name, ctx.sessionId(), connections.activeCount());
                connections.sendTo(ctx.sessionId(), "{\"type\":\"system.ready\",\"text\":\"Connected to shared WebSocket demo\"}");
            });

            ws.onMessage(ctx -> {
                ConnectionManager.Client client = connections.find(ctx.sessionId());
                if (client == null) {
                    ctx.send(errorEvent("Connection not registered"));
                    return;
                }
                try {
                    ChatMessage saved = chat.sendDemoMessage(client.displayName(), ctx.message());
                    
                    if (metrics != null) {
                        metrics.recordWebSocketMessage();
                    }

                    if (broadcaster != null) {
                        broadcaster.broadcast(saved);
                    } else {
                        connections.broadcast(chatEvent(saved));
                    }
                    System.out.printf("[WebSocket] %s: %s (%d active)%n",
                            saved.sender(), saved.text(), connections.activeCount());
                } catch (IllegalArgumentException invalidMessage) {
                    connections.sendTo(ctx.sessionId(), errorEvent(invalidMessage.getMessage()));
                }
            });

            ws.onClose(ctx -> {
                String sessionId = ctx.sessionId();
                ConnectionManager.Client client = connections.find(sessionId);
                String name = client == null ? "unregistered" : client.displayName();
                connections.remove(sessionId);
                System.out.printf(
                        "[WebSocket] %s disconnected session=%s code=%d reason=%s (%d active)%n",
                        name, sessionId, ctx.status(), ctx.reason(), connections.activeCount());
            });

            ws.onError(ctx -> {
                // An error callback does not necessarily mean the socket has closed.
                // Let onClose remove it, or ConnectionManager remove it if a send fails.
                // Otherwise a transient error can remove a still-connected client.
                System.err.printf("[WebSocket] Connection error session=%s (%d tracked): %s%n",
                        ctx.sessionId(), connections.activeCount(), ctx.error());
                if (ctx.error() != null) ctx.error().printStackTrace(System.err);
            });
        });
    }

    /** A small, explicit JSON wire contract shared by all WebSocket clients. */
    private static String chatEvent(ChatMessage message) {
        return "{\"type\":\"chat.message\",\"message\":{"
                + "\"id\":" + message.id()
                + ",\"conversationId\":" + message.conversationId()
                + ",\"sender\":" + jsonString(message.sender())
                + ",\"text\":" + jsonString(message.text())
                + ",\"createdAt\":" + jsonString(message.createdAt())
                + "}}";
    }

    private static String errorEvent(String message) {
        return "{\"type\":\"system.error\",\"text\":" + jsonString(message) + "}";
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
                    if (c < 32) out.append(String.format("\\u%04x", (int) c));
                    else out.append(c);
                }
            }
        }
        return out.append('"').toString();
    }
}
