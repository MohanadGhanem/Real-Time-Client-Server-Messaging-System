package csen503.repository;

import java.util.HashMap;
import java.util.Map;
import java.util.List;
import java.util.ArrayList;
import java.util.Comparator;

/** Temporary private conversation mapping; lost on restart. */
public final class InMemoryPrivateConversationStore implements PrivateConversationStore {
    // Reserved for the current demo only. SQL Server will assign the final IDs.
    private long nextId = 1_000_000L;
    private record Pair(long smallerId, long largerId) {}
    private final Map<Pair, Long> conversations = new HashMap<>();

    @Override
    public synchronized List<PrivateConversation> findByUser(long userId) {
        if (userId <= 0) throw new IllegalArgumentException("userId must be positive");
        List<PrivateConversation> result = new ArrayList<>();
        for (var entry : conversations.entrySet()) {
            Pair pair = entry.getKey();
            if (pair.smallerId() == userId || pair.largerId() == userId) {
                long otherId = pair.smallerId() == userId ? pair.largerId() : pair.smallerId();
                // No user directory exists in memory-mode test storage.
                result.add(new PrivateConversation(entry.getValue(), otherId, null, null));
            }
        }
        result.sort(Comparator.comparingLong(PrivateConversation::conversationId).reversed());
        return List.copyOf(result);
    }

    @Override
    public synchronized boolean isParticipant(long conversationId, long userId) {
        if (conversationId <= 0 || userId <= 0) return false;
        for (var entry : conversations.entrySet()) {
            if (entry.getValue() == conversationId) {
                Pair pair = entry.getKey();
                return pair.smallerId() == userId || pair.largerId() == userId;
            }
        }
        return false;
    }

    @Override
    public synchronized long findOrCreate(long firstUserId, long secondUserId) {
        if (firstUserId <= 0 || secondUserId <= 0 || firstUserId == secondUserId)
            throw new IllegalArgumentException("Private messages require two different positive user IDs");
        Pair pair = new Pair(Math.min(firstUserId, secondUserId), Math.max(firstUserId, secondUserId));
        return conversations.computeIfAbsent(pair, ignored -> nextId++);
    }
}
