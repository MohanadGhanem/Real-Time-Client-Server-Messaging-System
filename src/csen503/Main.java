package csen503;

import csen503.http.GroupApiHandler;
import csen503.http.GroupHttpApi;
import csen503.http.HttpApi;
import csen503.repository.InMemoryGroupMembershipStore;
import csen503.repository.InMemoryMessageRepository;
import csen503.repository.InMemoryPrivateConversationStore;
import csen503.repository.MessageRepository;
import csen503.service.ChatService;
import csen503.service.GroupChatServiceImpl;
import csen503.service.GroupMessagingService;
import csen503.service.MessageDelivery;
import csen503.service.PrivateMessagingService;
import csen503.service.SyncService;
import csen503.websocket.WebSocketHandler;
import csen503.websocket.MessageEventJson;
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

        // All demo message/group/private storage is still in memory.
        // Student 4 will replace it with the agreed SQL Server storage adapter.
        MessageRepository repository = new InMemoryMessageRepository();
        // Student 3: real group rules (this replaced the "not implemented" placeholder).
        GroupChatServiceImpl groupChats = new GroupChatServiceImpl(new InMemoryGroupMembershipStore());
        ChatService chats = new ChatService(repository, groupChats);
        ConnectionManager connections = new ConnectionManager();

        // Step 4: Live delivery is queued per user, so the group send lock never
        // blocks on socket IO. Offline clients still use Student 3's sync service.
        MessageDelivery liveDelivery = (recipientUserId, message) ->
            connections.sendToUser(recipientUserId, MessageEventJson.chatEvent(message));
        GroupMessagingService groupMessaging =
            new GroupMessagingService(groupChats, groupChats, repository, liveDelivery);
        PrivateMessagingService privateMessaging = new PrivateMessagingService(
            new InMemoryPrivateConversationStore(), repository, liveDelivery);
        SyncService sync = new SyncService(repository, groupChats);

        // Javalin 7: register ALL routes during creation, before start().
        Javalin app = Javalin.create(config -> {
            config.jetty.host = "0.0.0.0"; // allow phones on the same trusted LAN
            new HttpApi(chats).register(config);           // Step 1 chat, unchanged API
            new WebSocketHandler(chats, connections, privateMessaging, groupMessaging).register(config); // public + private/group WS
            new GroupHttpApi(new GroupApiHandler(groupChats, groupMessaging, sync)).register(config); // Student 3 groups + sync
            // Student 2 will later register HTTP + SSE routes here.
        });
        app.start(port);

        System.out.println("Java server started at http://localhost:" + port);
        System.out.println("Chat (HTTP polling): http://localhost:" + port + "/");
        System.out.println("WebSocket multi-client demo: http://localhost:" + port + "/ws-test.html");
        System.out.println("WebSocket endpoint: ws://localhost:" + port + "/ws");
        System.out.println("Private/group TEST: http://localhost:" + port + "/ws-users-test.html");
        System.out.println("WARNING: /ws/user uses unverified test IDs — do not expose to untrusted clients.");
        System.out.println("On a phone, replace localhost with your laptop LAN IPv4 address.");
        System.out.println("Press Ctrl+C to stop.");
    }
}
