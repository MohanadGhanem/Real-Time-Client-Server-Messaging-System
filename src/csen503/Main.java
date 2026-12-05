package csen503;

import csen503.http.GroupApiHandler;
import csen503.http.GroupHttpApi;
import csen503.http.HttpApi;
import csen503.repository.InMemoryGroupMembershipStore;
import csen503.repository.InMemoryMessageRepository;
import csen503.repository.MessageRepository;
import csen503.service.ChatService;
import csen503.service.GroupChatServiceImpl;
import csen503.service.GroupMessagingService;
import csen503.service.MessageDelivery;
import csen503.service.SyncService;
import csen503.websocket.WebSocketHandler;
import csen503.websocket.ConnectionManager;
import io.javalin.Javalin;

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
        // Student 3: real group rules (this replaced the "not implemented" placeholder).
        GroupChatServiceImpl groupChats = new GroupChatServiceImpl(new InMemoryGroupMembershipStore());
        ChatService chats = new ChatService(repository, groupChats);
        ConnectionManager connections = new ConnectionManager();

        // Student 3: group sending + catch-up after reconnect. MessageDelivery.NONE until the
        // live push code can map user ids to connections; clients can always catch up
        // through /api/groups/sync.
        GroupMessagingService groupMessaging =
            new GroupMessagingService(groupChats, groupChats, repository, MessageDelivery.NONE);
        SyncService sync = new SyncService(repository, groupChats);

        // Javalin 7: register ALL routes during creation, before start().
        Javalin app = Javalin.create(config -> {
            config.jetty.host = "0.0.0.0"; // allow phones on the same trusted LAN
            new HttpApi(chats).register(config);           // Step 1 chat, unchanged API
            new WebSocketHandler(chats, connections).register(config); // multi-client WebSocket demo
            new GroupHttpApi(new GroupApiHandler(groupChats, groupMessaging, sync)).register(config); // Student 3 groups + sync
            // Student 2 will later register HTTP + SSE routes here.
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
