package csen503.http;

import io.javalin.config.JavalinConfig;
import io.javalin.http.sse.SseClient;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.*;

public class SseHandler {

    private final Set<SseClient> publicClients =
            ConcurrentHashMap.newKeySet();

    private final Map<Long, Set<SseClient>> userClients =
            new ConcurrentHashMap<>();

    private final Map<SseClient, BlockingQueue<String>> pendingMessages =
            new ConcurrentHashMap<>();

    private final Set<SseClient> draining =
            ConcurrentHashMap.newKeySet();

    private static final int MAX_PENDING = 512;

    private final ExecutorService deliveryWorkers =
            Executors.newFixedThreadPool(4, task -> {
                Thread thread = new Thread(task, "sse-delivery");
                thread.setDaemon(true);
                return thread;
            });

    private final ScheduledExecutorService scheduler =
            Executors.newSingleThreadScheduledExecutor(task -> {
                Thread thread = new Thread(task, "sse-heartbeat");
                thread.setDaemon(true);
                return thread;
            });

    public void register(JavalinConfig config) {

        // Original public SSE endpoint.
        config.routes.sse("/events", client -> {

            client.keepAlive();

            client.onClose(() -> removeClient(client));

            publicClients.add(client);

            System.out.println("[SSE public] Connected ("
                    + activeCount() + " active)");

            sendEvent(client, "connected", "Hello from SSE!");
        });

        // Temporary user-specific TEST endpoint.
        config.routes.sse("/events/user", client -> {

            long userId;

            try {

                userId = Long.parseLong(
                        client.ctx().queryParam("userId"));

                if (userId <= 0) {
                    throw new NumberFormatException();
                }

            } catch (NumberFormatException e) {

                client.sendEvent("system.error",
                        "Positive userId required");

                client.close();
                return;
            }

            client.keepAlive();

            client.onClose(() -> removeClient(client));

            pendingMessages.put(
                    client,
                    new ArrayBlockingQueue<>(MAX_PENDING));

            userClients.compute(userId, (id, sessions) -> {

                if (sessions == null) {
                    sessions = ConcurrentHashMap.newKeySet();
                }

                sessions.add(client);

                return sessions;
            });

            System.out.println("[SSE user] TEST user="
                    + userId + " connected ("
                    + activeCount() + " active)");

            sendEvent(client, "connected",
                    "Temporary test identity; NOT authenticated");
        });

        scheduler.scheduleAtFixedRate(
                this::sendHeartbeat,
                5,
                5,
                TimeUnit.SECONDS
        );
    }

    // Deliver public messages ONLY to public clients.
    public void broadcast(String message) {

        for (SseClient client : publicClients) {
            sendEvent(client, "chat.message", message);
        }
    }

    // Queue a private/group message for one specific user.
    public int sendToUser(long userId, String message) {

        Set<SseClient> sessions = userClients.get(userId);

        if (sessions == null) {
            return 0;
        }

        int queued = 0;

        for (SseClient client : sessions) {

            BlockingQueue<String> queue =
                    pendingMessages.get(client);

            if (queue == null) {
                continue;
            }

            if (queue.offer(message)) {

                queued++;
                scheduleDrain(client, queue);

            } else {

                System.err.println(
                        "[SSE] Outgoing queue full for user="
                        + userId + "; recover via sync");
            }
        }

        return queued;
    }

    // Send queued messages using background workers.
    private void scheduleDrain(
            SseClient client,
            BlockingQueue<String> queue) {

        if (!draining.add(client)) {
            return;
        }

        deliveryWorkers.execute(() -> {

            try {

                String message;

                while (pendingMessages.get(client) == queue
                        && (message = queue.poll()) != null) {

                    sendEvent(client, "chat.message", message);
                }

            } finally {

                draining.remove(client);

                if (!queue.isEmpty()
                        && pendingMessages.get(client) == queue) {

                    scheduleDrain(client, queue);
                }
            }
        });
    }

    private void sendEvent(
            SseClient client,
            String event,
            String data) {

        try {

            synchronized (client) {
                client.sendEvent(event, data);
            }

        } catch (Exception e) {

            removeClient(client);

            try {
                client.close();
            } catch (Exception ignored) {
            }
        }
    }

    private void sendHeartbeat() {

        for (SseClient client : publicClients) {
            sendEvent(client, "heartbeat", "alive");
        }

        for (Set<SseClient> sessions : userClients.values()) {

            for (SseClient client : sessions) {
                sendEvent(client, "heartbeat", "alive");
            }
        }
    }

    private void removeClient(SseClient client) {

        boolean removed = publicClients.remove(client);

        if (pendingMessages.remove(client) != null) {
            removed = true;
        }

        for (Long userId : userClients.keySet()) {

            userClients.computeIfPresent(
                    userId, (id, sessions) -> {

                sessions.remove(client);

                return sessions.isEmpty() ? null : sessions;
            });
        }

        if (removed) {

            System.out.println("[SSE] Client disconnected ("
                    + activeCount() + " active)");
        }
    }

    public int activeCount() {

        return publicClients.size()
                + pendingMessages.size();
    }

    public int activeForUser(long userId) {

        Set<SseClient> sessions = userClients.get(userId);

        return sessions == null ? 0 : sessions.size();
    }
}