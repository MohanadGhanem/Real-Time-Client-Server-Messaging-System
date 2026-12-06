package csen503.repository;

import java.util.HashMap;
import java.util.Map;

/** Temporary private conversation mapping; lost on restart. */
public final class InMemoryPrivateConversationStore implements PrivateConversationStore {
    // Reserved for the current demo only. SQL Server will assign the final IDs.
    private long nextId = 1_000_000L;
    private record Pair(long smallerId, long largerId) {}
    private final Map<Pair, Long> conversations = new HashMap<>();

    @Override
    public synchronized long findOrCreate(long firstUserId, long secondUserId) {
        if (firstUserId <= 0 || secondUserId <= 0 || firstUserId == secondUserId)
            throw new IllegalArgumentException("Private messages require two different positive user IDs");
        Pair pair = new Pair(Math.min(firstUserId, secondUserId), Math.max(firstUserId, secondUserId));
        return conversations.computeIfAbsent(pair, ignored -> nextId++);
    }
}
