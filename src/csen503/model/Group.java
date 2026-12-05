package csen503.model;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * A chat group. Immutable: "changing" membership returns a NEW Group, so a
 * Group object you are holding can never change under your feet.
 *
 * conversationId is where this group's messages are stored in the
 * MessageRepository (the demo room is conversation 1; groups start at 1000).
 */
public record Group(long id, String name, long adminId, long conversationId, Set<Long> members) {
    public Group {
        members = Collections.unmodifiableSet(new LinkedHashSet<>(members));
    }

    public boolean hasMember(long userId) { return members.contains(userId); }

    public Group withMember(long userId) {
        Set<Long> copy = new LinkedHashSet<>(members);
        copy.add(userId);
        return new Group(id, name, adminId, conversationId, copy);
    }

    public Group withoutMember(long userId) {
        Set<Long> copy = new LinkedHashSet<>(members);
        copy.remove(userId);
        return new Group(id, name, adminId, conversationId, copy);
    }
}
