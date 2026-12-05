package csen503.websocket;

import io.javalin.config.JavalinConfig;

/**
 * STUDENT 1 — Step 2: a working WebSocket echo endpoint at /ws.
 *
 * This is deliberately NOT real chat yet:
 * - each client receives only an echo of its own text;
 * - no ChatService storage, private routing, or fan-out is performed here;
 * - no authentication or user mapping is implemented yet.
 * Next phase: add ConnectionManager and integrate ChatService.
 */
public final class WebSocketHandler {

    public void register(JavalinConfig config) {
        config.routes.ws("/ws", ws -> {
            ws.onConnect(ctx -> {
                System.out.println("[WebSocket] Client connected");
                ctx.send("Connected to Java WebSocket server!");
            });

            ws.onMessage(ctx -> {
                String message = ctx.message();
                System.out.println("[WebSocket] Received: " + message);
                ctx.send("Server received: " + message);
            });

            ws.onClose(ctx -> {
                System.out.println("[WebSocket] Client disconnected");
            });

            ws.onError(ctx -> {
                System.err.println("[WebSocket] Connection error");
            });
        });
    }
}
