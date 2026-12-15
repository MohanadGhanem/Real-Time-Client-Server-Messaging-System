package csen503.websocket;

import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Student 1. Two kinds of connections live on the same Javalin server:
 *   userId=0: the old unauthenticated PUBLIC /ws demo;
 *   userId>0: private/group /ws/user sessions; identity comes from validated login in SQL mode.
 * Each session has its own ID and queue; one user can have several sessions.
 * Group delivery calls sendToUser(), which only QUEUES messages, never writes
 * to a socket while GroupMessagingService's send lock is held.
 */
public final class ConnectionManager {
    @FunctionalInterface
    public interface TextSender { void send(String text); }

    private static final int MAX_PENDING_PER_CLIENT = 512;
    private final ExecutorService deliveryWorkers = Executors.newFixedThreadPool(4, task -> {
        Thread t = new Thread(task, "ws-delivery");
        t.setDaemon(true);
        return t;
    });

    public static final class Client {
        private final long userId;
        private final String displayName;
        private final TextSender sender;
        private final ConcurrentLinkedQueue<String> pending = new ConcurrentLinkedQueue<>();
        private final AtomicInteger pendingCount = new AtomicInteger();
        private final AtomicBoolean draining = new AtomicBoolean();

        private Client(long userId, String displayName, TextSender sender) {
            this.userId = userId;
            this.displayName = displayName;
            this.sender = sender;
        }
        public long userId() { return userId; }
        public String displayName() { return displayName; }
        public synchronized void send(String text) { sender.send(text); }
    }

    private final ConcurrentMap<String, Client> clients = new ConcurrentHashMap<>();
    private final ConcurrentMap<Long, Set<String>> sessionsByUser = new ConcurrentHashMap<>();

    /** Backward-compatible, PUBLIC demo connection (no user identity). */
    public void add(String connectionId, String displayName, TextSender sender) {
        register(connectionId, 0L, displayName, sender);
    }

    /** The caller must validate identity first (WebSocketHandler does so in SQL mode). */
    public void addForUser(String connectionId, long userId, String displayName, TextSender sender) {
        if (userId <= 0) throw new IllegalArgumentException("userId must be positive");
        register(connectionId, userId, displayName, sender);
    }

    private synchronized void register(String connectionId, long userId, String displayName, TextSender sender) {
        Objects.requireNonNull(connectionId, "connectionId");
        Objects.requireNonNull(displayName, "displayName");
        Objects.requireNonNull(sender, "sender");
        if (displayName.isBlank()) throw new IllegalArgumentException("displayName is required");
        remove(connectionId);
        clients.put(connectionId, new Client(userId, displayName, sender));
        if (userId > 0) sessionsByUser.computeIfAbsent(userId, ignored -> ConcurrentHashMap.newKeySet()).add(connectionId);
    }

    public Client find(String connectionId) { return clients.get(connectionId); }

    public synchronized void remove(String connectionId) {
        Client old = clients.remove(connectionId);
        if (old != null && old.userId() > 0) discardUserSession(old.userId(), connectionId);
    }

    private void discardUserSession(long userId, String connectionId) {
        Set<String> sessions = sessionsByUser.get(userId);
        if (sessions != null) {
            sessions.remove(connectionId);
            if (sessions.isEmpty()) sessionsByUser.remove(userId, sessions);
        }
    }

    private synchronized void removeIfSame(String connectionId, Client failed) {
        if (clients.remove(connectionId, failed) && failed.userId() > 0)
            discardUserSession(failed.userId(), connectionId);
    }

    public int activeCount() { return clients.size(); }
    public int activeForUser(long userId) {
        Set<String> sessions = sessionsByUser.get(userId);
        return sessions == null ? 0 : sessions.size();
    }

    /** Synchronous reply to one session, used for ACKs and status. */
    public void sendTo(String connectionId, String json) {
        Client client = clients.get(connectionId);
        if (client == null) return;
        try { client.send(json); }
        catch (RuntimeException failure) { failed(connectionId, client, failure); }
    }

    /** Existing PUBLIC demo broadcast; not for private/group conversations. */
    public void broadcast(String json) {
        for (Map.Entry<String, Client> entry : clients.entrySet()) {
            // Do not leak public demo traffic into user-based private/group sessions.
            if (entry.getValue().userId() != 0L) continue;
            try { entry.getValue().send(json); }
            catch (RuntimeException failure) { failed(entry.getKey(), entry.getValue(), failure); }
        }
    }

    /**
     * Queue delivery to ALL sockets of one user. Returns number queued.
     * This method does NOT invoke the socket sender on the calling thread.
     * If a queue is full or a client is offline, that live copy is dropped;
     * Student 3's sync service can recover already-persisted messages later.
     */
    public int sendToUser(long userId, String json) {
        if (userId <= 0) return 0;
        Set<String> sessionIds = sessionsByUser.get(userId);
        if (sessionIds == null) return 0;
        int queued = 0;
        for (String sessionId : Set.copyOf(sessionIds)) {
            Client client = clients.get(sessionId);
            if (client == null || client.userId() != userId) continue;
            int count = client.pendingCount.incrementAndGet();
            if (count > MAX_PENDING_PER_CLIENT) {
                client.pendingCount.decrementAndGet();
                System.err.println("[WebSocket] Outgoing queue full for session=" + sessionId + "; recover via sync");
                continue;
            }
            client.pending.add(json);
            queued++;
            scheduleDrain(sessionId, client);
        }
        return queued;
    }

    private void scheduleDrain(String sessionId, Client client) {
        if (!client.draining.compareAndSet(false, true)) return;
        deliveryWorkers.execute(() -> {
            try {
                String next;
                while ((next = client.pending.poll()) != null) {
                    client.pendingCount.decrementAndGet();
                    // If it was disconnected/replaced, stop writing to its old session.
                    if (clients.get(sessionId) != client) break;
                    try { client.send(next); }
                    catch (RuntimeException failedSend) {
                        failed(sessionId, client, failedSend);
                        break;
                    }
                }
            } finally {
                client.draining.set(false);
                if (!client.pending.isEmpty() && clients.get(sessionId) == client) scheduleDrain(sessionId, client);
            }
        });
    }

    private void failed(String connectionId, Client client, RuntimeException cause) {
        removeIfSame(connectionId, client);
        System.err.println("[WebSocket] Removed failed connection session=" + connectionId + " reason=" + cause);
    }
}
