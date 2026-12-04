package csen503.http;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import csen503.model.ChatMessage;
import csen503.service.ChatOperations;

import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/**
 * PHASE 1 HTTP adapter, preserving the exact old frontend API.
 * When WebSocket is added, both adapters will call the same ChatService.
 */
public final class HttpApi {
    private final ChatOperations chat;

    public HttpApi(ChatOperations chat) { this.chat = chat; }

    public void register(HttpServer server) {
        server.createContext("/hello", this::hello);
        server.createContext("/api/messages", this::messages);
        server.createContext("/", this::frontend);
    }

    private void hello(HttpExchange x) throws IOException {
        if (!x.getRequestMethod().equals("GET")) {
            reply(x, 405, "Method not allowed", "text/plain; charset=UTF-8"); return;
        }
        reply(x, 200, "Hello from Java!", "text/plain; charset=UTF-8");
    }

    private void frontend(HttpExchange x) throws IOException {
        if (!x.getRequestMethod().equals("GET")) {
            reply(x, 405, "Method not allowed", "text/plain; charset=UTF-8"); return;
        }
        String path = x.getRequestURI().getPath();
        String fileName;
        String type;
        switch (path) {
            case "/", "/index.html" -> {fileName = "index.html"; type = "text/html; charset=UTF-8";}
            case "/style.css" -> {fileName = "style.css"; type = "text/css; charset=UTF-8";}
            case "/app.js" -> {fileName = "app.js"; type = "text/javascript; charset=UTF-8";}
            default -> {reply(x, 404, "Not found", "text/plain; charset=UTF-8"); return;}
        }
        Path file = Path.of("frontend", fileName);
        if (!Files.exists(file)) {
            reply(x, 500, "Run the server from the project root (frontend/ missing)",
                  "text/plain; charset=UTF-8"); return;
        }
        byte[] bytes = Files.readAllBytes(file);
        x.getResponseHeaders().set("Content-Type", type);
        x.getResponseHeaders().set("Cache-Control", "no-store");
        x.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        x.sendResponseHeaders(200, bytes.length);
        try (var output = x.getResponseBody()) {output.write(bytes);}
    }

    private void messages(HttpExchange x) throws IOException {
        if (!x.getRequestURI().getPath().equals("/api/messages")) {
            reply(x, 404, "Not found", "text/plain; charset=UTF-8"); return;
        }
        switch (x.getRequestMethod()) {
            case "GET" -> {
                StringBuilder json = new StringBuilder("{\"messages\":[");
                var stored = chat.demoHistory();
                for (int i = 0; i < stored.size(); i++) {
                    if (i > 0) json.append(',');
                    ChatMessage m = stored.get(i);
                    json.append("{\"id\":").append(m.id())
                        .append(",\"sender\":\"").append(jsonEscape(m.sender()))
                        .append("\",\"text\":\"").append(jsonEscape(m.text()))
                        .append("\",\"createdAt\":\"").append(jsonEscape(m.createdAt()))
                        .append("\"}");
                }
                json.append("]}");
                reply(x, 200, json.toString(), "application/json; charset=UTF-8");
            }
            case "POST" -> {
                String contentType = x.getRequestHeaders().getFirst("Content-Type");
                if (contentType == null || !contentType.toLowerCase().startsWith(
                        "application/x-www-form-urlencoded")) {
                    reply(x, 415, "Expected URL-encoded form data", "text/plain; charset=UTF-8");
                    return;
                }
                byte[] body = x.getRequestBody().readNBytes(4097);
                if (body.length > 4096) {
                    reply(x, 413, "Request too large", "text/plain; charset=UTF-8"); return;
                }
                Map<String,String> fields = parseForm(new String(body, StandardCharsets.UTF_8));
                try {
                    ChatMessage saved = chat.sendDemoMessage(
                        fields.getOrDefault("sender", ""), fields.getOrDefault("text", ""));
                    System.out.printf("Received from %s: %s%n", saved.sender(), saved.text());
                    reply(x, 201, "{\"saved\":true,\"id\":" + saved.id() + "}",
                          "application/json; charset=UTF-8");
                } catch (IllegalArgumentException e) {
                    reply(x, 400, e.getMessage(), "text/plain; charset=UTF-8");
                }
            }
            default -> {
                x.getResponseHeaders().set("Allow", "GET, POST");
                reply(x, 405, "Method not allowed", "text/plain; charset=UTF-8");
            }
        }
    }

    private static Map<String, String> parseForm(String raw) {
        Map<String, String> params = new HashMap<>();
        try {
            for (String item : raw.split("&")) {
                String[] bits = item.split("=", 2);
                if (bits.length == 2) params.put(
                    URLDecoder.decode(bits[0], StandardCharsets.UTF_8),
                    URLDecoder.decode(bits[1], StandardCharsets.UTF_8));
            }
        } catch (IllegalArgumentException e) {return Map.of();}
        return params;
    }

    private static String jsonEscape(String s) {
        StringBuilder b = new StringBuilder();
        for (char c : s.toCharArray()) {
            switch (c) {
                case '"' -> b.append("\\\"");
                case '\\' -> b.append("\\\\");
                case '\n' -> b.append("\\n");
                case '\r' -> b.append("\\r");
                case '\t' -> b.append("\\t");
                default -> {
                    if (c < 32) b.append(String.format("\\u%04x", (int) c));
                    else b.append(c);
                }
            }
        }
        return b.toString();
    }

    private static void reply(HttpExchange x, int code, String body, String contentType) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        x.getResponseHeaders().set("Content-Type", contentType);
        x.getResponseHeaders().set("Cache-Control", "no-store");
        x.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        x.sendResponseHeaders(code, bytes.length);
        try (var output = x.getResponseBody()) {output.write(bytes);}
    }
}
