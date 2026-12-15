package csen503.http;

import io.javalin.config.JavalinConfig;
import io.javalin.http.sse.SseClient;
import csen503.auth.AuthException;
import csen503.auth.AuthenticationService;
import csen503.auth.AuthenticatedRequest;
import csen503.auth.AuthenticatedUser;
import csen503.auth.LiveSessionRegistry;
import csen503.auth.SessionCookie;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.*;

public class SseHandler {

    private final AuthenticationService auth;
    private final LiveSessionRegistry liveSessions;
    private final Map<SseClient, String> tokens = new ConcurrentHashMap<>();
    private final Map<SseClient, Runnable> revocationCallbacks = new ConcurrentHashMap<>();
    private final Map<SseClient, Long> userIds = new ConcurrentHashMap<>();

    public SseHandler() { this(null, null); }

    public SseHandler(AuthenticationService auth, LiveSessionRegistry liveSessions) {
        this.auth = auth;
        this.liveSessions = liveSessions;
    }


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
            String token = null;
            if (auth != null) {
                try {
                    token = SessionCookie.tokenFrom(client.ctx().header("Cookie"));
                    AuthenticatedUser user = AuthenticatedRequest.require(auth, client.ctx().header("Cookie"));
                    userId = user.userId();
                } catch (AuthException invalid) {
                    client.sendEvent("system.error", "Login required");
                    client.close();
                    return;
                } catch (RuntimeException failure) {
                    client.sendEvent("system.error", "Authentication unavailable");
                    client.close();
                    return;
                }
            } else {
                // Explicit memory-only demo mode; never trust this in SQL Server mode.
                try {
                    userId = Long.parseLong(client.ctx().queryParam("userId"));
                    if (userId <= 0) throw new NumberFormatException();
                } catch (NumberFormatException e) {
                    client.sendEvent("system.error", "Positive test userId required");
                    client.close();
                    return;
                }
            }

            client.keepAlive();

            client.onClose(() -> removeClient(client));
            if (auth != null) {
                final String sessionToken = token;
                final long ownerId = userId;
                Runnable closeSession = () -> {
                    // Remove the SSE recipient mapping before another delivery is queued.
                    removeClient(client);
                    client.close();
                };
                tokens.put(client, sessionToken);
                userIds.put(client, ownerId);
                revocationCallbacks.put(client, closeSession);
                liveSessions.register(ownerId, sessionToken, closeSession);
            }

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

            System.out.println("[SSE user] " + (auth == null ? "TEST " : "authenticated ") + "user="
                    + userId + " connected (" + activeCount() + " active)");
            sendEvent(client, "connected", auth == null
                    ? "Temporary test identity; NOT authenticated" : "Authenticated session ready");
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
        if (auth != null) liveSessions.ensureActiveForUser(userId);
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
        String token = tokens.remove(client);
        Long userId = userIds.remove(client);
        Runnable callback = revocationCallbacks.remove(client);
        if (token != null && userId != null && liveSessions != null)
            liveSessions.unregister(userId, token, callback);

        boolean removed = publicClients.remove(client);

        if (pendingMessages.remove(client) != null) {
            removed = true;
        }

        for (Long keyUserId : userClients.keySet()) {

            userClients.computeIfPresent(
                    keyUserId, (id, sessions) -> {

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