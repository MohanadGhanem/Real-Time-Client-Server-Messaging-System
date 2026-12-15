package csen503.websocket;

import csen503.service.MessageBroadcaster;
import csen503.auth.AuthException;
import csen503.auth.AuthenticatedRequest;
import csen503.auth.AuthenticatedUser;
import csen503.auth.AuthenticationService;
import csen503.auth.LiveSessionRegistry;
import csen503.auth.SessionCookie;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Map;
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
 * /ws/user  : PRIVATE and GROUP JSON; SQL Server mode resolves user from the login cookie.
 *              In explicit memory-only demo mode, the old test query parameters remain.
 */
public final class WebSocketHandler {
    private static final ObjectMapper JSON = new ObjectMapper();
    private final ChatOperations chat;
    private final ConnectionManager connections;
    private final MessageBroadcaster broadcaster;
    private final ServerMetrics metrics;
    private final PrivateMessagingService privateMessaging;
    private final GroupMessagingService groupMessaging;
    private final AuthenticationService auth;
    private final LiveSessionRegistry liveSessions;
    private final Map<String, String> sessionTokens = new ConcurrentHashMap<>();
    private final Map<String, Runnable> sessionClosers = new ConcurrentHashMap<>();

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

        this(chat, connections, privateMessaging, groupMessaging, broadcaster, metrics, null, null);
    }

    public WebSocketHandler(
            ChatOperations chat, ConnectionManager connections,
            PrivateMessagingService privateMessaging, GroupMessagingService groupMessaging,
            MessageBroadcaster broadcaster, ServerMetrics metrics,
            AuthenticationService auth, LiveSessionRegistry liveSessions) {
        this.chat = chat;
        this.connections = connections;
        this.privateMessaging = privateMessaging;
        this.groupMessaging = groupMessaging;
        this.broadcaster = broadcaster;
        this.metrics = metrics;
        this.auth = auth;
        this.liveSessions = liveSessions;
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

        // Secure user route in SQL Server mode (test IDs only in explicit memory mode).
        config.routes.ws("/ws/user", ws -> {
            ws.onConnect(ctx -> {
                final String name;
                final long userId;
                if (auth != null) {
                    if (!AuthenticatedRequest.sameOrigin(ctx.header("Origin"), ctx.header("Host"))) {
                        ctx.closeSession(1008, "Cross-origin WebSocket rejected");
                        return;
                    }
                    String token = SessionCookie.tokenFrom(ctx.header("Cookie"));
                    try {
                        AuthenticatedUser account = auth.requireUser(token);
                        userId = account.userId();
                        name = account.displayName();
                    } catch (AuthException invalid) {
                        ctx.closeSession(1008, "Login required");
                        return;
                    } catch (RuntimeException failure) {
                        ctx.closeSession(1011, "Authentication unavailable");
                        return;
                    }
                    // Store session credentials in server memory, never in URL or client messages.
                    final String connectionId = ctx.sessionId();
                    final long ownerId = userId;
                    Runnable closeSocket = () -> {
                        // Remove user routing synchronously before the socket's asynchronous close event.
                        connections.remove(connectionId);
                        ctx.closeSession(1008, "Session ended");
                    };
                    sessionTokens.put(connectionId, token);
                    sessionClosers.put(connectionId, closeSocket);
                    liveSessions.register(ownerId, token, closeSocket);
                } else {
                    // Optional in-memory test mode, never enabled by default.
                    String requested = ctx.queryParam("name");
                    name = requested == null ? "" : requested.trim();
                    String requestedId = ctx.queryParam("userId");
                    long parsed;
                    try { parsed = Long.parseLong(requestedId == null ? "" : requestedId.trim()); }
                    catch (NumberFormatException badId) { parsed = -1; }
                    if (parsed <= 0 || name.isEmpty() || name.length() > 24) {
                        ctx.closeSession(1008, "Positive test userId and name required");
                        return;
                    }
                    userId = parsed;
                }
                connections.addForUser(ctx.sessionId(), userId, name, ctx::send);
                System.out.printf("[WebSocket user] %suser=%d %s connected session=%s (%d sessions for user)%n",
                        auth == null ? "TEST " : "authenticated ",
                        userId, name, ctx.sessionId(), connections.activeForUser(userId));
                connections.sendTo(ctx.sessionId(),
                    "{\"type\":\"system.ready\",\"text\":\"" +
                    (auth == null ? "Temporary test identity; NOT authenticated" : "Authenticated session ready") +
                    "\",\"userId\":" + userId + "}");
            });
            ws.onMessage(ctx -> {
                ConnectionManager.Client sender = connections.find(ctx.sessionId());
                if (sender == null || sender.userId() <= 0) {
                    ctx.send(MessageEventJson.errorEvent("User connection is not registered"));
                    return;
                }
                if (auth != null) {
                    try {
                        AuthenticatedUser verified = auth.requireUser(sessionTokens.get(ctx.sessionId()));
                        if (verified.userId() != sender.userId()) throw new AuthException(
                                AuthException.Reason.UNAUTHENTICATED, "Session identity changed");
                    } catch (AuthException expired) {
                        ctx.closeSession(1008, "Session expired; log in again");
                        return;
                    } catch (RuntimeException unavailable) {
                        ctx.closeSession(1011, "Authentication unavailable");
                        return;
                    }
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
        String token = sessionTokens.remove(id);
        Runnable closer = sessionClosers.remove(id);
        if (token != null && closer != null && client != null && liveSessions != null)
            liveSessions.unregister(client.userId(), token, closer);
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
