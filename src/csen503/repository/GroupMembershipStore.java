package csen503.repository;

import csen503.model.Group;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * Where groups and their members are kept. Same idea as MessageRepository:
 * the services don't care whether this is a HashMap (now) or Student 4's
 * Python/SQLite service (later). This class does NO permission checks;
 * GroupChatServiceImpl does those.
 */
public interface GroupMembershipStore {
    Group create(String name, long adminId, Collection<Long> memberIds);
    Optional<Group> findById(long groupId);
    Optional<Group> findByConversationId(long conversationId);
    /** Throws IllegalArgumentException if the group does not exist. */
    Group addMember(long groupId, long userId);
    /** Throws IllegalArgumentException if the group does not exist. */
    Group removeMember(long groupId, long userId);
    List<Group> findByMember(long userId);
}
