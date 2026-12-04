# Student 3 handoff — group chat and synchronization

## What is ready?
- `csen503.model.ChatMessage` is shared with the HTTP handler and storage.
- `csen503.service.GroupChatService` is the interface you will implement.
- `csen503.service.ChatService.groupRecipients(groupId, authenticatedSenderId)`
  calls your interface. Students 1 and 2 can invoke this to get the group recipients.
- `PendingGroupChatService` currently throws "not implemented" — intentionally.
- `Main.java` constructs the services; *after* Student 3's class is merged,
  Student 1 changes **one line** from `new PendingGroupChatService()` to
  `new DatabaseGroupChatService(...)` (or another agreed class name).

## Interface contract (agree before coding)
```java
public interface GroupChatService {
    List<Long> recipientsForGroup(long groupId, long senderUserId);
}
```
- The sender ID must come from Java's **authenticated session**, NOT an untrusted form field.
- Verify membership; reject users who are not members.
- Return only legitimate recipient IDs, excluding the sender.
- If a group has users 1, 2 and 3, calling `recipientsForGroup(7, 1)`
  should return `[2,3]` (assuming group 7 contains those members).
- Group membership information comes from Student 4's Python service.
- When Student 1 or 2 adds push connections, they deliver to the returned IDs.
- Offline clients get missing messages via storage and sync logic, not via this method alone.

## Independent testing
`src/csen503/ArchitectureSelfTest.java` contains a temporary fake implementation
returning `[2, 3]`; it proves ChatService can call a Student 3 module before
WebSockets exist. Run `test-architecture.bat` on Windows.

## Planned Student 3 modules
- `GroupChatServiceImpl.java` — group membership + recipients.
- `SyncService.java` — retrieve messages after a supplied `lastSeenMessageId`,
  safely deduplicate overlapping live and history messages.
- Integration with the AI-generated group chat frontend.

**Important:** Group creation, access checks, real message fan-out, login,
and reconnect synchronization are NOT implemented in Phase 1.
