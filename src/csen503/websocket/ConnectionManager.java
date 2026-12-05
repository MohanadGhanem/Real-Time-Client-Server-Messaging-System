package csen503.websocket;

import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Student 1: tracks the live WebSocket connections for the temporary shared
 * chat demo. Keys are connection/session IDs, NOT usernames. This allows
 * several browser tabs to connect with the same nickname.
 *
 * The sender is an interface so this class can be tested without Javalin.
 * Incoming messages are handled by WebSocketHandler; this class only manages
 * connections and outgoing delivery.
 */
public final class ConnectionManager {

    @FunctionalInterface
    public interface TextSender {
        void send(String text);
    }

    public record Client(String displayName, TextSender sender) {
        // Different clients can send concurrently. Serialize sends per socket.
        public synchronized void send(String text) {
            sender.send(text);
        }
    }

    private final ConcurrentMap<String, Client> clients = new ConcurrentHashMap<>();

    public void add(String connectionId, String displayName, TextSender sender) {
        Objects.requireNonNull(connectionId, "connectionId");
        Objects.requireNonNull(displayName, "displayName");
        Objects.requireNonNull(sender, "sender");
        clients.put(connectionId, new Client(displayName, sender));
    }

    public Client find(String connectionId) {
        return clients.get(connectionId);
    }

    public void remove(String connectionId) {
        clients.remove(connectionId);
    }

    public int activeCount() {
        return clients.size();
    }

    /** Sends only to one WebSocket connection, useful for status/errors. */
    public void sendTo(String connectionId, String json) {
        Client client = clients.get(connectionId);
        if (client == null) return;
        try {
            client.send(json);
        } catch (RuntimeException failedSend) {
            clients.remove(connectionId, client);
            System.err.println("[WebSocket] Removed failed connection: " + connectionId);
        }
    }

    /**
     * Sends one already-serialized message to every currently connected client.
     * This broadcasts only to the PUBLIC demo room; this is not private routing.
     * If a socket fails, remove it so later deliveries are not attempted.
     */
    public void broadcast(String json) {
        for (Map.Entry<String, Client> entry : clients.entrySet()) {
            try {
                entry.getValue().send(json);
            } catch (RuntimeException failedSend) {
                clients.remove(entry.getKey(), entry.getValue());
                System.err.println("[WebSocket] Removed failed connection: " + entry.getKey());
            }
        }
    }
}
