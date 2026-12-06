package csen503.websocket;

import csen503.service.MessageBroadcaster;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import csen503.model.ChatMessage;
import csen503.service.ChatOperations;
import csen503.service.GroupMessagingService;
import csen503.service.GroupSendResult;
import csen503.service.NotAuthorizedException;
import csen503.service.PrivateMessagingService;
import io.javalin.config.JavalinConfig;
import csen503.monitoring.ServerMetrics;

/**
 * Student 1 WebSocket endpoints:
 * /ws       : original PUBLIC plain-text chat demo, fully backward compatible.
 * /ws/user  : PRIVATE and GROUP JSON test protocol; userId in URL is fake/demo!
 *
 * Authentication, trusted user IDs and permanent storage must be integrated
 * before exposing /ws/user as a real messaging service.
 */
public final class WebSocketHandler {
    private static final ObjectMapper JSON = new ObjectMapper();
    private final ChatOperations chat;
    private final ConnectionManager connections;
    private final MessageBroadcaster broadcaster;
    private final ServerMetrics metrics;
    private final PrivateMessagingService privateMessaging;
    private final GroupMessagingService groupMessaging;

    public WebSocketHandler(
            ChatOperations chat,
            ConnectionManager connections,
            PrivateMessagingService privateMessaging,
            GroupMessagingService groupMessaging) {

        this(chat, connections, privateMessaging,
            groupMessaging, null, null);
    }

    public WebSocketHandler(
            ChatOperations chat,
            ConnectionManager connections,
            PrivateMessagingService privateMessaging,
            GroupMessagingService groupMessaging,
            MessageBroadcaster broadcaster,
            ServerMetrics metrics) {

        this.chat = chat;
        this.connections = connections;
        this.privateMessaging = privateMessaging;
        this.groupMessaging = groupMessaging;
        this.broadcaster = broadcaster;
        this.metrics = metrics;
    }

    public void register(JavalinConfig config) {
        // Keep the previous public demo completely unchanged for existing /ws-test.html.
        config.routes.ws("/ws", ws -> {
            ws.onConnect(ctx -> {
                String name = ctx.queryParam("name");
                name = name == null ? "" : name.trim();
                if (name.isEmpty() || name.length() > 24) {
                    ctx.closeSession(1008, "Name must be 1-24 characters");
                    return;
                }
                connections.add(ctx.sessionId(), name, ctx::send);
                System.out.printf("[WebSocket public] %s connected session=%s (%d active)%n",
                        name, ctx.sessionId(), connections.activeCount());
                connections.sendTo(ctx.sessionId(),
                    "{\"type\":\"system.ready\",\"text\":\"Connected to shared WebSocket demo\"}");
            });
            ws.onMessage(ctx -> {
                ConnectionManager.Client client = connections.find(ctx.sessionId());
                if (client == null || client.userId() != 0L) {
                    ctx.send(MessageEventJson.errorEvent("Public demo connection is not registered"));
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
                        connections.broadcast(
                            MessageEventJson.chatEvent(saved));
                    }

                    System.out.printf("[WebSocket public] %s: %s (%d active)%n",saved.sender(), saved.text(), connections.activeCount());
                } catch (IllegalArgumentException invalid) {
                    connections.sendTo(ctx.sessionId(), MessageEventJson.errorEvent(invalid.getMessage()));
                }
            });
            ws.onClose(ctx -> close(ctx.sessionId(), ctx.status(), ctx.reason()));
            ws.onError(ctx -> failure(ctx.sessionId(), ctx.error()));
        });

        // Step 4 temporary ID-based route. URLs are NOT authentication!
        config.routes.ws("/ws/user", ws -> {
            ws.onConnect(ctx -> {
                String name = ctx.queryParam("name");
                name = name == null ? "" : name.trim();
                String userIdParam = ctx.queryParam("userId");
                long userId;
                try {
                    userId = Long.parseLong(userIdParam == null ? "" : userIdParam.trim());
                } catch (NumberFormatException badId) {
                    ctx.closeSession(1008, "Invalid test user ID");
                    return;
                }
                if (userId <= 0 || name.isEmpty() || name.length() > 24) {
                    ctx.closeSession(1008, "Positive userId and name (1-24 chars) required");
                    return;
                }
                connections.addForUser(ctx.sessionId(), userId, name, ctx::send);
                System.out.printf("[WebSocket user] TEST user=%d %s connected session=%s (%d sessions for user)%n",
                        userId, name, ctx.sessionId(), connections.activeForUser(userId));
                connections.sendTo(ctx.sessionId(),
                    "{\"type\":\"system.ready\",\"text\":\"Temporary test identity; NOT authenticated\",\"userId\":" + userId + "}");
            });
            ws.onMessage(ctx -> {
                ConnectionManager.Client sender = connections.find(ctx.sessionId());
                if (sender == null || sender.userId() <= 0) {
                    ctx.send(MessageEventJson.errorEvent("Test user connection is not registered"));
                    return;
                }
                try {
                    JsonNode req = JSON.readTree(ctx.message());
                    if (req == null || !req.isObject()) throw new IllegalArgumentException("Expected JSON object");
                    String type = stringField(req, "type");
                    String text = stringField(req, "text");
                    String clientMessageId = stringField(req, "clientMessageId");
                    switch (type) {
                        case "private.send" -> {
                            long recipientId = longField(req, "recipientUserId");

                            PrivateMessagingService.PrivateSendResult result =
                                privateMessaging.send(
                                    sender.userId(),
                                    sender.displayName(),
                                    recipientId,
                                    text,
                                    clientMessageId);

                            // Student 2: count new private WebSocket messages.
                            if (metrics != null && !result.duplicate()) {
                                metrics.recordWebSocketMessage();
                            }

                            connections.sendTo(ctx.sessionId(),
                                MessageEventJson.ackEvent(
                                    result.message(), result.duplicate(), "private"));
                        }
                        case "group.send" -> {
                            long groupId = longField(req, "groupId");

                            GroupSendResult result = groupMessaging.send(
                                groupId,
                                sender.userId(),
                                sender.displayName(),
                                clientMessageId,
                                text);

                            // Student 2: count new group WebSocket messages.
                            if (metrics != null && !result.duplicate()) {
                                metrics.recordWebSocketMessage();
                            }

                            connections.sendTo(ctx.sessionId(),
                                MessageEventJson.ackEvent(
                                    result.message(), result.duplicate(), "group"));
                        }
                        default -> throw new IllegalArgumentException("Unknown type; use private.send or group.send");
                    }
                } catch (JsonProcessingException | IllegalArgumentException | NotAuthorizedException invalid) {
                    connections.sendTo(ctx.sessionId(), MessageEventJson.errorEvent(invalid.getMessage()));
                } catch (RuntimeException unexpected) {
                    System.err.println("[WebSocket user] Unexpected failure: " + unexpected);
                    connections.sendTo(ctx.sessionId(), MessageEventJson.errorEvent("Server error"));
                }
            });
            ws.onClose(ctx -> close(ctx.sessionId(), ctx.status(), ctx.reason()));
            ws.onError(ctx -> failure(ctx.sessionId(), ctx.error()));
        });
    }

    private void close(String id, int status, String reason) {
        ConnectionManager.Client client = connections.find(id);
        connections.remove(id);
        System.out.printf("[WebSocket] %s disconnected session=%s code=%d reason=%s (%d active)%n",
                client == null ? "unregistered" : client.displayName(), id, status, reason, connections.activeCount());
    }

    private void failure(String id, Throwable error) {
        // onError alone does not prove the connection is closed; onClose performs removal.
        System.err.printf("[WebSocket] Connection error session=%s (%d tracked): %s%n",
                id, connections.activeCount(), error);
        if (error != null) error.printStackTrace(System.err);
    }

    private static String stringField(JsonNode node, String key) {
        JsonNode value = node.get(key);
        if (value == null || !value.isTextual()) throw new IllegalArgumentException("Missing text field: " + key);
        return value.textValue();
    }
    private static long longField(JsonNode node, String key) {
        JsonNode value = node.get(key);
        if (value == null || !value.isIntegralNumber() || !value.canConvertToLong())
            throw new IllegalArgumentException("Missing numeric field: " + key);
        return value.longValue();
    }

}
