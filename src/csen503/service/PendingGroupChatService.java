package csen503.service;

import java.util.List;

/** Explicit placeholder until Student 3 implements GroupChatService. */
public final class PendingGroupChatService implements GroupChatService {
    @Override
    public List<Long> recipientsForGroup(long groupId, long senderUserId) {
        throw new UnsupportedOperationException(
            "Group chat is not implemented yet; Student 3 will provide it.");
    }
}
