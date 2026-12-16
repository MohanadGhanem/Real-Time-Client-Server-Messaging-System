package csen503.http;

import csen503.service.MessageBroadcaster;
import csen503.model.ChatMessage;
import csen503.service.ChatOperations;
import io.javalin.config.JavalinConfig;
import io.javalin.http.Context;

import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import csen503.monitoring.ServerMetrics;

/**
 * Regular HTTP adapter. Preserves the existing Step 1 frontend API exactly.
 * Student 2 can add SSE routes in a DIFFERENT class without rewriting this one.
 */
public final class HttpApi {
    private final ChatOperations chat;
    private final MessageBroadcaster broadcaster;
    private final ServerMetrics metrics;

    public HttpApi(ChatOperations chat) {
    this(chat, null, null);
    }

    public HttpApi(ChatOperations chat,
                MessageBroadcaster broadcaster) {
        this(chat, broadcaster, null);
    }

    public HttpApi(ChatOperations chat,
                MessageBroadcaster broadcaster,
                ServerMetrics metrics) {

        this.chat = chat;
        this.broadcaster = broadcaster;
        this.metrics = metrics;
    }

    /** Javalin 7 requires registration inside Javalin.create(config -> {...}). */
    public void register(JavalinConfig config) {
        config.routes.get("/hello", ctx -> text(ctx, 200, "Hello from Java!"));
        config.routes.get("/api/messages", this::listMessages);
        config.routes.post("/api/messages", this::sendMessage);
        config.routes.get("/", ctx -> serveFile(ctx, "login.html", "text/html; charset=UTF-8"));
        config.routes.get("/login.html", ctx -> serveFile(ctx, "login.html", "text/html; charset=UTF-8"));
        config.routes.get("/protocol.html", ctx -> serveFile(ctx, "protocol.html", "text/html; charset=UTF-8"));
        config.routes.get("/chat.html", ctx -> serveFile(ctx, "chat.html", "text/html; charset=UTF-8"));
        config.routes.get("/chat.css", ctx -> serveFile(ctx, "chat.css", "text/css; charset=UTF-8"));
        config.routes.get("/chat.js", ctx -> serveFile(ctx, "chat.js", "text/javascript; charset=UTF-8"));
        config.routes.get("/auth.js", ctx -> serveFile(ctx, "auth.js", "text/javascript; charset=UTF-8"));
        config.routes.get("/index.html", ctx -> serveFile(ctx, "index.html", "text/html; charset=UTF-8"));
        config.routes.get("/style.css", ctx -> serveFile(ctx, "style.css", "text/css; charset=UTF-8"));
        config.routes.get("/app.js", ctx -> serveFile(ctx, "app.js", "text/javascript; charset=UTF-8"));
        config.routes.get("/ws-test.html", ctx -> serveFile(ctx, "ws-test.html", "text/html; charset=UTF-8"));
        config.routes.get("/sse-test.html",ctx -> serveFile(ctx, "sse-test.html", "text/html; charset=UTF-8"));
        config.routes.get("/monitoring.html",ctx -> serveFile(ctx, "monitoring.html", "text/html; charset=UTF-8"));
        config.routes.get("/performance-test.html",ctx -> serveFile(ctx, "performance-test.html", "text/html; charset=UTF-8"));
        config.routes.get("/group-performance-test.html",ctx -> serveFile(ctx, "group-performance-test.html", "text/html; charset=UTF-8"));
        config.routes.get("/group-scalability-test.html", ctx -> serveFile(ctx, "group-scalability-test.html", "text/html; charset=UTF-8"));
        config.routes.get("/group-scalability-core.js", ctx -> serveFile(ctx, "group-scalability-core.js", "text/javascript; charset=UTF-8"));
        config.routes.get("/api/benchmark/clock", this::benchmarkClock);
        config.routes.get("/ws-users-test.html",ctx -> serveFile(ctx, "ws-users-test.html", "text/html; charset=UTF-8"));
    }

    /** Short-lived clock sample for comparing delivery times on different phones.
     * Not a security token or authoritative clock synchronization protocol. */
    private void benchmarkClock(Context ctx) {
        noCache(ctx);
        ctx.contentType("application/json; charset=UTF-8")
           .result("{\"serverEpochMs\":" + System.currentTimeMillis() + "}");
    }

    private static void serveFile(Context ctx, String filename, String type) throws IOException {
        Path file = Path.of("frontend", filename);
        if (!Files.isRegularFile(file)) {
            text(ctx, 500, "Run the server from the project root (frontend/ missing)");
            return;
        }
        noCache(ctx);
        ctx.contentType(type);
        ctx.result(Files.readString(file, StandardCharsets.UTF_8));
    }

    private void listMessages(Context ctx) {
        StringBuilder json = new StringBuilder("{\"messages\":[");
        var stored = chat.demoHistory();
        for (int i = 0; i < stored.size(); i++) {
            if (i > 0) json.append(',');
            ChatMessage m = stored.get(i);
            json.append("{\"id\":").append(m.id())
                .append(",\"conversationId\":").append(m.conversationId())
                .append(",\"senderUserId\":").append(m.senderUserId())
                .append(",\"sender\":\"").append(escapeJson(m.sender()))
                .append("\",\"text\":\"").append(escapeJson(m.text()))
                .append("\",\"clientMessageId\":");
            if (m.clientMessageId() == null) json.append("null");
            else json.append('\"').append(escapeJson(m.clientMessageId())).append('\"');
            json.append(",\"createdAt\":\"").append(escapeJson(m.createdAt()))
                .append("\"}");
        }
        json.append("]}");
        json(ctx, 200, json.toString());
    }

    private void sendMessage(Context ctx) {
        // The old frontend sends an HTML form, NOT JSON. Preserve this contract.
        String contentType = ctx.header("Content-Type");
        if (contentType == null || !contentType.toLowerCase(java.util.Locale.ROOT)
                .startsWith("application/x-www-form-urlencoded")) {
            text(ctx, 415, "Expected URL-encoded form data");
            return;
        }
        String body = ctx.body();
        if (body.getBytes(StandardCharsets.UTF_8).length > 4096) {
            text(ctx, 413, "Request too large");
            return;
        }
        Map<String, String> fields = parseForm(body);
        try {
            ChatMessage saved = chat.sendDemoMessage(
                    fields.getOrDefault("sender", ""),
                    fields.getOrDefault("text", ""));

            if (metrics != null) {
                metrics.recordHttpMessage();
            }

            if (broadcaster != null) {
                broadcaster.broadcast(saved);
            }
            System.out.printf("Received from %s: %s%n", saved.sender(), saved.text());
            json(ctx, 201, "{\"saved\":true,\"id\":" + saved.id() + "}");
        } catch (IllegalArgumentException e) {
            text(ctx, 400, e.getMessage());
        }
    }

    private static Map<String, String> parseForm(String raw) {
        Map<String, String> fields = new HashMap<>();
        try {
            for (String item : raw.split("&")) {
                String[] parts = item.split("=", 2);
                if (parts.length == 2) {
                    fields.put(URLDecoder.decode(parts[0], StandardCharsets.UTF_8),
                               URLDecoder.decode(parts[1], StandardCharsets.UTF_8));
                }
            }
        } catch (IllegalArgumentException invalidPercentEncoding) {
            return Map.of();
        }
        return fields;
    }

    private static void noCache(Context ctx) {
        ctx.header("Cache-Control", "no-store");
        ctx.header("X-Content-Type-Options", "nosniff");
    }

    private static void text(Context ctx, int status, String value) {
        noCache(ctx);
        ctx.status(status).contentType("text/plain; charset=UTF-8").result(value);
    }

    private static void json(Context ctx, int status, String value) {
        noCache(ctx);
        ctx.status(status).contentType("application/json; charset=UTF-8").result(value);
    }

    private static String escapeJson(String text) {
        StringBuilder result = new StringBuilder();
        for (char c : text.toCharArray()) {
            switch (c) {
                case '"' -> result.append("\\\"");
                case '\\' -> result.append("\\\\");
                case '\n' -> result.append("\\n");
                case '\r' -> result.append("\\r");
                case '\t' -> result.append("\\t");
                default -> {
                    if (c < 32) result.append(String.format("\\u%04x", (int)c));
                    else result.append(c);
                }
            }
        }
        return result.toString();
    }
}
