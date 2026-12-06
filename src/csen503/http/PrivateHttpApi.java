package csen503.http;

import csen503.service.PrivateMessagingService;
import csen503.monitoring.ServerMetrics;
import csen503.websocket.MessageEventJson;
import io.javalin.config.JavalinConfig;
import io.javalin.http.Context;

import java.nio.charset.StandardCharsets;
import java.util.Locale;

public class PrivateHttpApi {

    private final PrivateMessagingService privateMessaging;
    private final ServerMetrics metrics;

    public PrivateHttpApi(
            PrivateMessagingService privateMessaging,
            ServerMetrics metrics) {

        this.privateMessaging = privateMessaging;
        this.metrics = metrics;
    }

    public void register(JavalinConfig config) {

        config.routes.post(
                "/api/private/messages",
                this::sendMessage);
    }

    private void sendMessage(Context ctx) {

        ctx.header("Cache-Control", "no-store");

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
            long senderId = Long.parseLong(
                    ctx.formParam("userId"));

            long recipientId = Long.parseLong(
                    ctx.formParam("recipientUserId"));

            String senderName = ctx.formParam("sender");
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