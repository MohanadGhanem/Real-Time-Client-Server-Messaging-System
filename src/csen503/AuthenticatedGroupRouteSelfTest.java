package csen503;

import csen503.http.GroupApiHandler;
import csen503.repository.InMemoryGroupMembershipStore;
import csen503.repository.InMemoryMessageRepository;
import csen503.service.GroupChatServiceImpl;
import csen503.service.GroupMessagingService;
import csen503.service.SyncService;

/** Checks that HTTP group request fields cannot impersonate a logged-in user. */
public final class AuthenticatedGroupRouteSelfTest {
    public static void main(String[] args) {
        var repo = new InMemoryMessageRepository();
        var members = new GroupChatServiceImpl(new InMemoryGroupMembershipStore());
        var messaging = new GroupMessagingService(members, members, repo, (user, message) -> {});
        var handler = new GroupApiHandler(members, messaging, new SyncService(repo, members));
        var group = members.createGroup(1, "Test", java.util.List.of(2L));
        // Attacker is logged in as user 3, but sends a form claiming to be user 1 (admin).
        var denied = handler.handle("POST", "/api/groups/add", null,
            "application/x-www-form-urlencoded", "userId=1&groupId=" + group.id() + "&memberId=3",
            3L, "Attacker");
        check(denied.status() == 403, "Cannot impersonate admin with fake userId");
        var approved = handler.handle("POST", "/api/groups/add", null,
            "application/x-www-form-urlencoded", "userId=3&groupId=" + group.id() + "&memberId=3",
            1L, "Admin");
        check(approved.status() == 200, "Actual logged-in admin can add member");
        var forged = handler.handle("POST", "/api/groups/messages", null,
            "application/x-www-form-urlencoded", "userId=1&sender=FORGED&groupId=" + group.id()
            + "&clientMessageId=a1&text=hello", 2L, "Actual User");
        check(forged.status() == 201, "Group message saves with authorized actor");
        check(repo.findByConversation(group.conversationId()).get(0).senderUserId() == 2,
                "Stored actor is verified ID 2");
        check(repo.findByConversation(group.conversationId()).get(0).sender().equals("Actual User"),
                "Stored display name is verified account name");
        System.out.println("PASS: 5 authenticated group-route checks");
    }
    private static void check(boolean passed, String message) {
        if (!passed) throw new AssertionError(message);
    }
}
