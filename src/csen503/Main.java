package csen503;

import com.sun.net.httpserver.HttpServer;
import csen503.http.HttpApi;
import csen503.repository.InMemoryMessageRepository;
import csen503.repository.MessageRepository;
import csen503.service.ChatService;
import csen503.service.GroupChatService;
import csen503.service.PendingGroupChatService;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.concurrent.Executors;

/** Student 1 owns this application entry point and server setup. */
public final class Main {
    private Main() {}

    public static void main(String[] args) throws IOException {
        int port = args.length > 0 ? Integer.parseInt(args[0]) : 8080;
        if (port < 1 || port > 65535) throw new IllegalArgumentException("Invalid port");

        // PHASE 1: in-memory storage; Student 4's Python service comes later.
        MessageRepository repository = new InMemoryMessageRepository();

        // Student 3 later replaces this placeholder with GroupChatServiceImpl.
        GroupChatService groupChats = new PendingGroupChatService();

        // These application services are independent of HTTP or WebSocket.
        ChatService chats = new ChatService(repository, groupChats);

        // PHASE 1: HTTP + polling ONLY. WebSocket and SSE will be added later.
        HttpServer server = HttpServer.create(new InetSocketAddress("0.0.0.0", port), 0);
        new HttpApi(chats).register(server);
        server.setExecutor(Executors.newCachedThreadPool());
        server.start();

        System.out.println("Student 1 Phase 1 server started: http://localhost:" + port);
        System.out.println("Phone: http://YOUR-LAPTOP-LAN-IP:" + port);
        System.out.println("Press Ctrl+C to stop.");
    }
}
