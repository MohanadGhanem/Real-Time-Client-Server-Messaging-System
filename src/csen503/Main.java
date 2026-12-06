package csen503;

import csen503.service.MessageBroadcaster;
import csen503.http.HttpApi;
import csen503.http.SseHandler;
import csen503.repository.InMemoryMessageRepository;
import csen503.repository.MessageRepository;
import csen503.service.ChatService;
import csen503.service.GroupChatService;
import csen503.service.PendingGroupChatService;
import csen503.websocket.WebSocketHandler;
import csen503.websocket.ConnectionManager;
import io.javalin.Javalin;
import csen503.monitoring.ServerMetrics;
import csen503.monitoring.MetricsHandler;

/**
 * Student 1 owns server startup and shared-service wiring.
 *
 * Javalin 7 supports both regular HTTP routes and WebSocket routes in the SAME
 * Java server on the SAME TCP port. Student 2 will later add SSE here too.
 */
public final class Main {
    private Main() {}

    public static void main(String[] args) {
        int port = args.length > 0 ? Integer.parseInt(args[0]) : 8080;
        if (port < 1 || port > 65535) {
            throw new IllegalArgumentException("Port must be in range 1..65535");
        }

        // The working HTTP chat still uses temporary in-memory storage.
        // Student 4's Python/SQLite service will replace this later.
        MessageRepository repository = new InMemoryMessageRepository();
        GroupChatService groupChats = new PendingGroupChatService();
        ChatService chats = new ChatService(repository, groupChats);
        ConnectionManager connections = new ConnectionManager();
        SseHandler sse = new SseHandler();
        MessageBroadcaster broadcaster = new MessageBroadcaster(connections, sse);
        ServerMetrics metrics = new ServerMetrics();

        // Javalin 7: register ALL routes during creation, before start().
        Javalin app = Javalin.create(config -> {
            config.jetty.host = "0.0.0.0";
            new HttpApi(chats, broadcaster, metrics).register(config);
            new WebSocketHandler(chats, connections, broadcaster, metrics).register(config);
            sse.register(config);
            new MetricsHandler(metrics, connections, sse).register(config);
        });
        app.start(port);

        System.out.println("Java server started at http://localhost:" + port);
        System.out.println("Chat (HTTP polling): http://localhost:" + port + "/");
        System.out.println("WebSocket multi-client demo: http://localhost:" + port + "/ws-test.html");
        System.out.println("WebSocket endpoint: ws://localhost:" + port + "/ws");
        System.out.println("On a phone, replace localhost with your laptop LAN IPv4 address.");
        System.out.println("Press Ctrl+C to stop.");
    }
}
