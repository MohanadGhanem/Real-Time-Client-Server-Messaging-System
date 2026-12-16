package csen503;

import csen503.http.PrivateHttpApi;
import csen503.http.AuthHttpApi;
import csen503.http.UserDirectoryHttpApi;
import csen503.auth.AuthenticationService;
import csen503.auth.LiveSessionRegistry;
import csen503.auth.SqlServerAuthenticationService;
import csen503.repository.GroupMembershipStore;
import csen503.repository.PrivateConversationStore;
import csen503.repository.sqlserver.DatabaseVerifier;
import csen503.repository.sqlserver.SqlServerMessageRepository;
import csen503.repository.sqlserver.SqlServerGroupMembershipStore;
import csen503.repository.sqlserver.SqlServerPrivateConversationStore;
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

        // Persistent SQL Server storage is the default. Memory mode is an explicit, insecure
        // option for original unit tests / offline demos, never an automatic fallback.
        String storage = System.getenv().getOrDefault("CSEN503_STORAGE", "sqlserver").trim();
        boolean inMemory = storage.equalsIgnoreCase("memory");
        if (!inMemory && !storage.equalsIgnoreCase("sqlserver")) {
            throw new IllegalArgumentException("CSEN503_STORAGE must be sqlserver or memory");
        }
        if (!inMemory) DatabaseVerifier.verify();

        MessageRepository repository = inMemory
                ? new InMemoryMessageRepository() : new SqlServerMessageRepository();
        GroupMembershipStore memberships = inMemory
                ? new InMemoryGroupMembershipStore() : new SqlServerGroupMembershipStore();
        PrivateConversationStore conversations = inMemory
                ? new InMemoryPrivateConversationStore() : new SqlServerPrivateConversationStore();
        AuthenticationService auth = inMemory ? null : new SqlServerAuthenticationService();
        LiveSessionRegistry liveSessions = inMemory ? null : new LiveSessionRegistry(auth);
        boolean secureCookie = "true".equalsIgnoreCase(System.getenv("CSEN503_COOKIE_SECURE"));

        GroupChatServiceImpl groupChats = new GroupChatServiceImpl(memberships);
        ChatService chats = new ChatService(repository, groupChats);
        ConnectionManager connections = new ConnectionManager();
        SseHandler sse = new SseHandler(auth, liveSessions);
        MessageBroadcaster broadcaster = new MessageBroadcaster(connections, sse);
        ServerMetrics metrics = new ServerMetrics();

        // Recipient-based delivery for private and group messages.
        MessageDelivery liveDelivery =
            (recipientUserId, message) -> {

                // Reject/close expired sessions before any private/group delivery.
                if (liveSessions != null) liveSessions.ensureActiveForUser(recipientUserId);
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
                    conversations,
                    repository,
                    liveDelivery);

        SyncService sync =
                new SyncService(repository, groupChats);

        // Register all routes before starting the server.
        Javalin app = Javalin.create(config -> {

            config.jetty.host = "0.0.0.0";

            new HttpApi(chats, broadcaster, metrics).register(config);

            new PrivateHttpApi(privateMessaging, metrics, auth).register(config);
            if (auth != null) {
                new AuthHttpApi(auth, secureCookie, liveSessions).register(config);
                new UserDirectoryHttpApi(auth).register(config);
            }

            new WebSocketHandler(
                    chats,
                    connections,
                    privateMessaging,
                    groupMessaging,
                    broadcaster,
                    metrics,
                    auth,
                    liveSessions
            ).register(config);

            new GroupHttpApi(
                    new GroupApiHandler(
                        groupChats,
                        groupMessaging,
                        sync),
                    metrics,
                    auth
            ).register(config);

            sse.register(config);

            new MetricsHandler(metrics, connections, sse)
                    .register(config);
        });

        app.start(port);

        System.out.println(
            "Java server started at http://localhost:" + port);

        System.out.println(
            "App login: http://localhost:" + port + "/");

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

        System.out.println("[Storage] " + (inMemory
                ? "memory (TEST ONLY, identities are unverified)" : "sqlserver (persistent, authenticated)"));
        if (!inMemory) {
            System.out.println("Login and registration: POST /api/auth/login, POST /api/auth/register");
            System.out.println("Browser user messaging: /ws-users-test.html");
        } else {
            System.out.println("WARNING: Memory mode accepts unverified userId parameters; dev use only.");
        }

        System.out.println(
            "On a phone, replace localhost with your laptop LAN IPv4 address.");

        System.out.println("Press Ctrl+C to stop.");
    }
}