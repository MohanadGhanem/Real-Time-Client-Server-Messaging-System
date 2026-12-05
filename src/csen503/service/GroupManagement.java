package csen503.service;

import csen503.model.Group;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * Group creation and membership changes (Student 3, task 2).
 * GroupChatService (Student 1/2's contract) only answers "who gets this message?";
 * this interface is how groups are created and edited.
 * Every method takes the ACTING user's id, which must come from the
 * authenticated session, never from something the browser can fake.
 */
public interface GroupManagement {
    /** Creator becomes admin and is always a member. Needs 2-50 members in total. */
    Group createGroup(long creatorId, String name, Collection<Long> memberIds);

    /** Admin only. Adding someone already in the group is a harmless no-op. */
    Group addMember(long actorId, long groupId, long userId);

    /** Admin may remove anyone except themself; any member may remove themself (leave). */
    Group removeMember(long actorId, long groupId, long userId);

    /** Members only. */
    Group getGroup(long userId, long groupId);

    List<Group> groupsOf(long userId);

    /** Internal lookup (no permission check): which group owns this conversation, if any. */
    Optional<Group> findByConversationId(long conversationId);
}
