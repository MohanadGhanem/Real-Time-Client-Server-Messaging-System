package csen503.http;

import io.javalin.config.JavalinConfig;
import io.javalin.http.sse.SseClient;

import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

public class SseHandler {

    private final Queue<SseClient> clients =
            new ConcurrentLinkedQueue<>();

    private final ScheduledExecutorService scheduler =
            Executors.newSingleThreadScheduledExecutor(r -> {
                Thread thread = new Thread(r);
                thread.setDaemon(true);
                return thread;
            });

    public void register(JavalinConfig config) {

        config.routes.sse("/events", client -> {

            client.keepAlive();

            client.onClose(() -> {
                removeClient(client);
            });

            clients.add(client);

            System.out.println("[SSE] Client connected ("
                    + clients.size() + " active)");

            client.sendEvent("connected", "Hello from SSE!");
        });

        scheduler.scheduleAtFixedRate(
                this::sendHeartbeat,
                5,
                5,
                TimeUnit.SECONDS
        );
    }

    private void sendHeartbeat() {

        for (SseClient client : clients) {

            try {
                client.sendEvent("heartbeat", "alive");

            } catch (Exception e) {
                removeClient(client);
                client.close();
            }
        }
    }

    private void removeClient(SseClient client) {

        if (clients.remove(client)) {
            System.out.println("[SSE] Client disconnected ("
                    + clients.size() + " active)");
        }
    }

    public int activeCount() {
        return clients.size();
    }

    public void broadcast(String message) {

        for (SseClient client : clients) {

            try {
                client.sendEvent("chat.message", message);

            } catch (Exception e) {
                removeClient(client);
                client.close();
            }
        }
    }
}