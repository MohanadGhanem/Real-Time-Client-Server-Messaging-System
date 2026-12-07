package csen503;

import csen503.http.PrivateHttpApi;
import csen503.http.GroupApiHandler;
import csen503.http.GroupHttpApi;
import csen503.http.HttpApi;
import csen503.http.SseHandler;
import csen503.repository.InMemoryGroupMembershipStore;
import csen503.repository.InMemoryMessageRepository;
import csen503.repository.InMemoryPrivateConversationStore;
import csen503.repository.MessageRepository;
import csen503.service.ChatService;
import csen503.service.GroupChatServiceImpl;
import csen503.service.GroupMessagingService;
import csen503.service.MessageDelivery;
import csen503.service.MessageBroadcaster;
import csen503.service.PrivateMessagingService;
import csen503.service.SyncService;
import csen503.websocket.WebSocketHandler;
import csen503.websocket.MessageEventJson;
import csen503.websocket.ConnectionManager;
import csen503.monitoring.ServerMetrics;
import csen503.monitoring.MetricsHandler;
import io.javalin.Javalin;

public final class Main {

    private Main() {}

    public static void main(String[] args) {

        int port = args.length > 0
                ? Integer.parseInt(args[0]) : 8080;

        if (port < 1 || port > 65535) {
            throw new IllegalArgumentException(
                    "Port must be in range 1..65535");
        }

        // Shared temporary in-memory storage.
        MessageRepository repository =
                new InMemoryMessageRepository();

        // Student 3: Group management.
        GroupChatServiceImpl groupChats =
                new GroupChatServiceImpl(
                        new InMemoryGroupMembershipStore());

        ChatService chats =
                new ChatService(repository, groupChats);

        // Student 1: WebSocket connections.
        ConnectionManager connections =
                new ConnectionManager();

        // Student 2: SSE and server monitoring.
        SseHandler sse = new SseHandler();

        MessageBroadcaster broadcaster =
                new MessageBroadcaster(connections, sse);

        ServerMetrics metrics = new ServerMetrics();

        // Recipient-based delivery for private and group messages.
        MessageDelivery liveDelivery =
            (recipientUserId, message) -> {

                // Deliver to the recipient's WebSocket sessions.
                connections.sendToUser(
                        recipientUserId,
                        MessageEventJson.chatEvent(message));

                // Deliver to the recipient's SSE sessions.
                sse.sendToUser(
                        recipientUserId,
                        MessageEventJson.messageJson(message));
            };

        GroupMessagingService groupMessaging =
                new GroupMessagingService(
                    groupChats,
                    groupChats,
                    repository,
                    liveDelivery);

        PrivateMessagingService privateMessaging =
                new PrivateMessagingService(
                    new InMemoryPrivateConversationStore(),
                    repository,
                    liveDelivery);

        SyncService sync =
                new SyncService(repository, groupChats);

        // Register all routes before starting the server.
        Javalin app = Javalin.create(config -> {

            config.jetty.host = "0.0.0.0";

            new HttpApi(chats, broadcaster, metrics).register(config);

            new PrivateHttpApi(privateMessaging, metrics).register(config);

            new WebSocketHandler(
                    chats,
                    connections,
                    privateMessaging,
                    groupMessaging,
                    broadcaster,
                    metrics
            ).register(config);

            new GroupHttpApi(
                    new GroupApiHandler(
                        groupChats,
                        groupMessaging,
                        sync),
                    metrics
            ).register(config);

            sse.register(config);

            new MetricsHandler(metrics, connections, sse)
                    .register(config);
        });

        app.start(port);

        System.out.println(
            "Java server started at http://localhost:" + port);

        System.out.println(
            "Chat: http://localhost:" + port + "/");

        System.out.println(
            "WebSocket demo: http://localhost:" +
            port + "/ws-test.html");

        System.out.println(
            "Private/group TEST: http://localhost:" +
            port + "/ws-users-test.html");

        System.out.println(
            "SSE demo: http://localhost:" +
            port + "/sse-test.html");

        System.out.println(
            "Monitoring: http://localhost:" +
            port + "/monitoring.html");

        System.out.println(
            "Performance testing: http://localhost:" +
            port + "/performance-test.html");

        System.out.println(
            "WARNING: /ws/user uses unverified test IDs.");

        System.out.println(
            "On a phone, replace localhost with your laptop LAN IPv4 address.");

        System.out.println("Press Ctrl+C to stop.");
    }
}