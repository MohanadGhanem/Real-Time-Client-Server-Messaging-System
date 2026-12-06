package csen503.service;

import csen503.model.Group;
import csen503.repository.GroupMembershipStore;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Student 3: group membership rules.
 * Implements the existing GroupChatService contract (who receives a group
 * message) AND GroupManagement (create / add / remove).
 */
public final class GroupChatServiceImpl implements GroupChatService, GroupManagement {
    public static final int MAX_MEMBERS = 50;
    public static final int MAX_NAME_LENGTH = 40;

    private final GroupMembershipStore store;

    public GroupChatServiceImpl(GroupMembershipStore store) { this.store = store; }

    // ---- the contract Students 1 and 2 call -------------------------------

    /** Everyone in the group EXCEPT the sender. Rejects non-members. */
    @Override
    public List<Long> recipientsForGroup(long groupId, long senderUserId) {
        Group group = require(groupId);
        if (!group.hasMember(senderUserId)) {
            throw new NotAuthorizedException("User " + senderUserId + " is not a member of group " + groupId);
        }
        List<Long> recipients = new ArrayList<>(group.members());
        recipients.remove(Long.valueOf(senderUserId));
        return List.copyOf(recipients);
    }

    // ---- group management ---------------------------------------------------

    @Override
    public Group createGroup(long creatorId, String name, Collection<Long> memberIds) {
        requireUserId(creatorId);
        String cleanName = name == null ? "" : name.trim();
        if (cleanName.isEmpty() || cleanName.length() > MAX_NAME_LENGTH) {
            throw new IllegalArgumentException("Group name must be 1-" + MAX_NAME_LENGTH + " characters");
        }
        Set<Long> all = new LinkedHashSet<>();
        all.add(creatorId);                       // creator is always in, and listed first
        for (long id : memberIds) { requireUserId(id); all.add(id); }
        if (all.size() < 2) throw new IllegalArgumentException("A group needs at least 2 members");
        if (all.size() > MAX_MEMBERS) throw new IllegalArgumentException("A group can have at most " + MAX_MEMBERS + " members");
        return store.create(cleanName, creatorId, all);
    }

    @Override
    public Group addMember(long actorId, long groupId, long userId) {
        Group group = require(groupId);
        if (group.adminId() != actorId) throw new NotAuthorizedException("Only the group admin can add members");
        requireUserId(userId);
        if (group.hasMember(userId)) return group;
        if (group.members().size() >= MAX_MEMBERS) throw new IllegalArgumentException("Group is full");
        return store.addMember(groupId, userId);
    }

    @Override
    public Group removeMember(long actorId, long groupId, long userId) {
        Group group = require(groupId);
        boolean actorIsAdmin = group.adminId() == actorId;
        boolean leavingThemself = actorId == userId;
        if (!actorIsAdmin && !leavingThemself) {
            throw new NotAuthorizedException("Only the group admin can remove other members");
        }
        if (userId == group.adminId()) {
            throw new IllegalArgumentException("The admin cannot be removed from their own group");
        }
        if (!group.hasMember(userId)) return group;
        return store.removeMember(groupId, userId);
    }

    @Override
    public Group getGroup(long userId, long groupId) {
        Group group = require(groupId);
        if (!group.hasMember(userId)) throw new NotAuthorizedException("Not a member of group " + groupId);
        return group;
    }

    @Override
    public List<Group> groupsOf(long userId) { return store.findByMember(userId); }

    @Override
    public Optional<Group> findByConversationId(long conversationId) {
        return store.findByConversationId(conversationId);
    }

    // ---- helpers ----------------------------------------------------------------

    private Group require(long groupId) {
        return store.findById(groupId)
            .orElseThrow(() -> new IllegalArgumentException("No such group: " + groupId));
    }

    private static void requireUserId(long id) {
        if (id <= 0) throw new IllegalArgumentException("Invalid user id: " + id);
    }
}
