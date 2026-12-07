package csen503.monitoring;

import java.util.concurrent.atomic.AtomicLong;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;

public class ServerMetrics {

    private final AtomicLong httpMessages = new AtomicLong(0);
    private final AtomicLong webSocketMessages = new AtomicLong(0);

    private final long startTime = System.nanoTime();

    private final Queue<Long> recentMessages =
            new ConcurrentLinkedQueue<>();

    private static final long WINDOW_NANOS =
            5_000_000_000L;

    public void recordHttpMessage() {
        httpMessages.incrementAndGet();
        recordTimestamp();
    }

    public void recordWebSocketMessage() {
        webSocketMessages.incrementAndGet();
        recordTimestamp();
    }

    private synchronized void recordTimestamp() {
        long now = System.nanoTime();

        recentMessages.add(now);
        removeOldMessages(now);
    }

    private void removeOldMessages(long now) {

        Long oldest = recentMessages.peek();

        while (oldest != null &&
                now - oldest >= WINDOW_NANOS) {

            recentMessages.poll();
            oldest = recentMessages.peek();
        }
    }

    public synchronized double getMessagesPerSecond() {

        removeOldMessages(System.nanoTime());

        return recentMessages.size() / 5.0;
    }

    public long getHttpMessages() {
        return httpMessages.get();
    }

    public long getWebSocketMessages() {
        return webSocketMessages.get();
    }

    public long getTotalMessages() {
        return httpMessages.get() + webSocketMessages.get();
    }

    public long getUptimeSeconds() {
        return (System.nanoTime() - startTime)
                / 1_000_000_000L;
    }
}