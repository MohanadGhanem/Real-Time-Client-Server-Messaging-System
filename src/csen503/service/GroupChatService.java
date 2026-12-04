package csen503.service;

import java.util.List;

/**
 * CONTRACT FOR STUDENT 3 — not yet implemented.
 * Given a group and an authenticated sender ID:
 *  1. Verify that the sender belongs to the group (otherwise reject).
 *  2. Return authorized recipient USER IDs, excluding the sender.
 *  3. Never trust group membership supplied by the browser.
 * Student 3 can build and test this without a working WebSocket server.
 */
public interface GroupChatService {
    List<Long> recipientsForGroup(long groupId, long senderUserId);
}
