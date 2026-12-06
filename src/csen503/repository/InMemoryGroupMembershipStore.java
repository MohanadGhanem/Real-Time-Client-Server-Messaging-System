package csen503.repository;

import csen503.model.Group;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Thread-safe, NOT persistent: groups are lost when the server restarts. */
public final class InMemoryGroupMembershipStore implements GroupMembershipStore {
    /** Conversation 1 is the demo room, so group conversations start higher. */
    public static final long FIRST_GROUP_CONVERSATION_ID = 1000;

    private final Map<Long, Group> groups = new LinkedHashMap<>();
    private long nextGroupId = 1;
    private long nextConversationId = FIRST_GROUP_CONVERSATION_ID;

    @Override
    public synchronized Group create(String name, long adminId, Collection<Long> memberIds) {
        Group group = new Group(nextGroupId++, name, adminId, nextConversationId++,
                new java.util.LinkedHashSet<>(memberIds));
        groups.put(group.id(), group);
        return group;
    }

    @Override
    public synchronized Optional<Group> findById(long groupId) {
        return Optional.ofNullable(groups.get(groupId));
    }

    @Override
    public synchronized Optional<Group> findByConversationId(long conversationId) {
        for (Group g : groups.values()) if (g.conversationId() == conversationId) return Optional.of(g);
        return Optional.empty();
    }

    @Override
    public synchronized Group addMember(long groupId, long userId) {
        Group updated = existing(groupId).withMember(userId);
        groups.put(groupId, updated);
        return updated;
    }

    @Override
    public synchronized Group removeMember(long groupId, long userId) {
        Group updated = existing(groupId).withoutMember(userId);
        groups.put(groupId, updated);
        return updated;
    }

    @Override
    public synchronized List<Group> findByMember(long userId) {
        List<Group> result = new ArrayList<>();
        for (Group g : groups.values()) if (g.hasMember(userId)) result.add(g);
        return List.copyOf(result);
    }

    private Group existing(long groupId) {
        Group g = groups.get(groupId);
        if (g == null) throw new IllegalArgumentException("No such group: " + groupId);
        return g;
    }
}
