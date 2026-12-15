package csen503.http;

import csen503.service.PrivateMessagingService;
import csen503.auth.AuthException;
import csen503.auth.AuthenticationService;
import csen503.auth.AuthenticatedUser;
import csen503.auth.AuthenticatedRequest;
import csen503.monitoring.ServerMetrics;
import csen503.websocket.MessageEventJson;
import io.javalin.config.JavalinConfig;
import io.javalin.http.Context;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.NoSuchElementException;

public class PrivateHttpApi {

    private final PrivateMessagingService privateMessaging;
    private final ServerMetrics metrics;
    private final AuthenticationService auth;

    public PrivateHttpApi(
            PrivateMessagingService privateMessaging,
            ServerMetrics metrics) {

        this(privateMessaging, metrics, null);
    }

    public PrivateHttpApi(PrivateMessagingService privateMessaging, ServerMetrics metrics,
                          AuthenticationService auth) {
        this.privateMessaging = privateMessaging;
        this.metrics = metrics;
        this.auth = auth;
    }

    public void register(JavalinConfig config) {

        config.routes.post(
                "/api/private/messages",
                this::sendMessage);
        config.routes.get("/api/private/conversations", this::listConversations);
        config.routes.get("/api/private/conversations/{conversationId}/messages", this::history);
    }

    /** Read endpoints are available only with verified SQL-backed login sessions. */
    private AuthenticatedUser requireHistoryUser(Context ctx) {
        ctx.header("Cache-Control", "no-store");
        ctx.header("X-Content-Type-Options", "nosniff");
        if (auth == null) {
            ctx.status(503).result("Private history requires authenticated SQL Server mode");
            return null;
        }
        try {
            return AuthenticatedRequest.require(auth, ctx.header("Cookie"));
        } catch (AuthException e) {
            ctx.status(401).result("Login required");
        } catch (RuntimeException e) {
            ctx.status(503).result("Authentication unavailable");
        }
        return null;
    }

    private void listConversations(Context ctx) {
        AuthenticatedUser user = requireHistoryUser(ctx);
        if (user == null) return;
        try {
            ctx.status(200).contentType("application/json; charset=UTF-8")
               .result(PrivateHistoryJson.conversations(privateMessaging.listConversations(user.userId())));
        } catch (RuntimeException e) {
            System.err.println("[Private history] Could not list conversations: " + e);
            ctx.status(500).result("Server error");
        }
    }

    private void history(Context ctx) {
        AuthenticatedUser user = requireHistoryUser(ctx);
        if (user == null) return;
        try {
            long conversationId = Long.parseLong(ctx.pathParam("conversationId"));
            String afterRaw = ctx.queryParam("afterId");
            String limitRaw = ctx.queryParam("limit");
            long afterId = afterRaw == null ? 0 : Long.parseLong(afterRaw);
            int limit = limitRaw == null ? 50 : Integer.parseInt(limitRaw);
            ctx.status(200).contentType("application/json; charset=UTF-8")
               .result(PrivateHistoryJson.history(
                       privateMessaging.history(user.userId(), conversationId, afterId, limit)));
        } catch (NoSuchElementException e) {
            // Same response for non-existent and other people's conversations.
            ctx.status(404).result("Private conversation not found");
        } catch (IllegalArgumentException e) {
            ctx.status(400).result("Invalid conversationId, afterId or limit");
        } catch (RuntimeException e) {
            System.err.println("[Private history] Could not load conversation: " + e);
            ctx.status(500).result("Server error");
        }
    }

    private void sendMessage(Context ctx) {

        ctx.header("Cache-Control", "no-store");
        if (auth != null && !AuthenticatedRequest.sameOrigin(ctx.header("Origin"), ctx.header("Host"))) {
            ctx.status(403).result("Cross-origin request rejected");
            return;
        }
        AuthenticatedUser account = null;
        try {
            if (auth != null) account = AuthenticatedRequest.require(auth, ctx.header("Cookie"));
        } catch (AuthException unauthenticated) {
            ctx.status(401).result("Login required");
            return;
        } catch (RuntimeException unavailable) {
            ctx.status(503).result("Authentication unavailable");
            return;
        }

        String contentType = ctx.header("Content-Type");

        if (contentType == null ||
                !contentType.toLowerCase(Locale.ROOT)
                    .startsWith(
                        "application/x-www-form-urlencoded")) {

            ctx.status(415).result(
                    "Expected URL-encoded form data");

            return;
        }

        if (ctx.body().getBytes(StandardCharsets.UTF_8)
                .length > 32768) {

            ctx.status(413).result("Request too large");
            return;
        }

        try {

            // Temporary test identity, NOT authentication.
            long senderId = account == null
                    ? Long.parseLong(ctx.formParam("userId")) : account.userId();

            long recipientId = Long.parseLong(
                    ctx.formParam("recipientUserId"));

            String senderName = account == null ? ctx.formParam("sender") : account.displayName();
            String text = ctx.formParam("text");

            String clientMessageId =
                    ctx.formParam("clientMessageId");

            PrivateMessagingService.PrivateSendResult result =
                    privateMessaging.send(
                            senderId,
                            senderName,
                            recipientId,
                            text,
                            clientMessageId);

            // Count only newly stored messages.
            if (!result.duplicate() && metrics != null) {
                metrics.recordHttpMessage();
            }

            String json = "{"
                    + "\"saved\":true"
                    + ",\"duplicate\":" + result.duplicate()
                    + ",\"message\":"
                    + MessageEventJson.messageJson(
                            result.message())
                    + "}";

            ctx.status(result.duplicate() ? 200 : 201);
            ctx.contentType("application/json; charset=UTF-8");
            ctx.result(json);

        } catch (IllegalArgumentException e) {

            ctx.status(400)
               .contentType("text/plain; charset=UTF-8")
               .result(e.getMessage() == null
                       ? "Invalid request"
                       : e.getMessage());

        } catch (RuntimeException e) {

            System.err.println(
                    "[Private HTTP] Error: " + e);

            ctx.status(500).result("Server error");
        }
    }
}