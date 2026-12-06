# Student 3 — group chat and message synchronization

## What was built (Java, no extra libraries)
| File | Job |
|---|---|
| `model/Group.java` | Immutable group: id, name, admin, `conversationId`, members |
| `repository/GroupMembershipStore` + `InMemoryGroupMembershipStore` | Where groups live (swap for a Python-backed store later) |
| `service/GroupChatServiceImpl` | Implements `GroupChatService` (`recipientsForGroup`) **and** `GroupManagement` (create / add / remove) |
| `service/GroupMessagingService` | Sending to a group: check membership -> **save** -> push live to each recipient |
| `service/MessageDelivery` | Hook where Students 1/2 plug in WebSocket / SSE push |
| `service/SyncService` | "What did I miss?" after reconnect, plus `mergeUnique` (drop repeats) |
| `http/GroupApiHandler` | All logic of the HTTP endpoints, with **no web framework** (so it is unit-testable) |
| `http/GroupHttpApi` | ~20-line Javalin glue: passes each request to `GroupApiHandler` |
| `GroupSyncSelfTest` | 67 checks (message contract v1). Run `test-groups.bat` (Windows) or `./test-groups.sh`. Needs only the JDK, not Maven |

Changed in other people's files (small):
- `MessageRepository` / `InMemoryMessageRepository`: added `saveIdempotent` and `findAfter`; **removed the 100-message cap** (it silently deleted history, which would break sync). Student 4's Python repository must implement the same two methods.
- `Main`: creates the group services, registers `GroupHttpApi`, replaces `PendingGroupChatService`.

## Rules
- Only the **admin** adds members. The admin can remove anyone except themself. Any member can leave. The admin cannot be removed.
- A group has 2-50 members; the creator is always a member.
- Recipients of a group message = all members **except the sender**, at the moment of sending.
- Only members can send to or read a group. A removed member loses access to the whole history; a newly added member sees the full history.
- Message text is stored exactly as typed (not trimmed). Max 2000 characters.

## No loss, no duplicates
1. **Save first, push second.** A message is stored before any live delivery, so an offline user or a closed socket never loses it. A failing delivery to one user is caught and never blocks the others.
2. **Idempotent send.** The client makes a unique `clientMessageId` per message and reuses it when retrying. The server keeps one copy per (conversation, sender, clientMessageId).
3. **Cursor sync.** The client keeps the highest message id per conversation. Sync returns ids strictly greater than it, so nothing is repeated.
4. **The client drops repeats by id** (`SyncService.mergeUnique` is the Java version; the JavaScript must do the same).
5. **On reconnect: register the live connection first, then call sync.** The other order can lose a message sent in between.
6. Saving and handing off to `MessageDelivery` happen under one lock, so each client is handed messages in id order. TCP keeps order, so a client holding id N also holds every earlier id sent to it, which makes the cursor safe.

## HTTP endpoints (Phase 1: `userId` is a TEMPORARY stand-in for login)
| Request | Parameters | Result |
|---|---|---|
| `POST /api/groups` | userId, name, members=2,3 | 201 group JSON |
| `GET /api/groups` | userId | my groups |
| `POST /api/groups/add` | userId, groupId, memberId | 200 group (403 if not admin) |
| `POST /api/groups/remove` | userId, groupId, memberId | 200 group |
| `POST /api/groups/messages` | userId, sender, groupId, clientMessageId, text | 201 new / 200 duplicate (403 if not a member) |
| `GET /api/groups/sync` | userId, cursors=1000:12,1001:0 | missed messages per group + `latestId` |

POST bodies are URL-encoded forms (same as `/api/messages`). Errors: 400 bad input, 403 not allowed, 404 unknown route.

## For Students 1 and 2 (live push)
`MessageDelivery.deliver(userId, message)` is the single plug for live push. It must be non-blocking and may throw or drop when the user is offline (the message is already saved; the user gets it through sync).

Student 1's `ConnectionManager` is keyed by **session id + display name**, with no user id, so group messages cannot be pushed to a specific user yet. Once login exists, Student 1 needs a `userId -> session(s)` map; its `deliver` implementation then sends the group message JSON to those sessions, and is passed to `GroupMessagingService` in `Main` instead of `MessageDelivery.NONE`. Until then, phones receive group messages by calling `/api/groups/sync`.

## Known limits
- Everything is in memory: a restart loses groups and messages (needs Student 4's database).
- `userId` comes from the request, so anyone can pretend to be anyone until login exists.
- Messages store the sender's display name, not their user id.
- No live push yet (`MessageDelivery.NONE`): clients get group messages through sync/polling.
- Groups cannot be renamed or deleted; names are not unique.
- The Javalin glue (`GroupHttpApi`) was compile-checked only against stand-ins for Javalin, so run the server once with Maven to confirm.
