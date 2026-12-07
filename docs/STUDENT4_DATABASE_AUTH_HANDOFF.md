# Student 4 Handoff — SQL Server Persistence and Temporary-Session Authentication

**Project:** CSEN 503 — Real-Time Client-Server Messaging System  
**Contract:** Team-approved implementation plan, v1 — 7 December 2026  
**Primary owner:** Student 4  
**Integration owners:** Student 1 (Java/WebSocket/overall wiring), Student 2 (HTTP/SSE), Student 3 (groups/sync)

> **Start here.** This handoff defines what Student 4 must implement against the existing Java project. It is a **specification, not a claim that SQL Server or authentication are already working**. It **supersedes** the earlier *proposed* Python/SQLite design in `docs/STUDENT4_PYTHON_API_CONTRACT.md`. The team has agreed to **Java JDBC + Microsoft SQL Server**, with **temporary browser-session cookies** (no Remember Me feature).

## 0. The seven agreed decisions

1. **Architecture:** One Javalin server (Java) connects **directly via JDBC** to Microsoft SQL Server. No separate Python/FastAPI service.
2. **Existing Java storage interfaces stay the contract:** Implement `MessageRepository`, `GroupMembershipStore` and `PrivateConversationStore`, without changing method signatures unless the whole team approves.
3. **One stored-message format:** Keep the existing seven-field `ChatMessage` record and the `SaveResult` retry semantics, shared by HTTP, WebSocket and SSE.
4. **IDs and database model:** Use SQL Server `BIGINT` for IDs, separate `groupId` from `conversationId`, and the seven core tables described below.
5. **Authentication:** Use a server-generated, short-lived **session cookie** shared by same-origin HTTP, WebSocket and SSE. **No persistent login or Remember Me**. A user logs in again after their browser session ends or their server-side session expires.
6. **Messaging guarantees:** Preserve idempotency, group membership/authorization rules, and cursor-based synchronization. **Save before live delivery**.
7. **Ownership:** Student 4 builds/tests SQL schema, JDBC adapters, user accounts and session auth; Students 1/2/3 later integrate their own protocol routes and frontend using Student 4's shared interfaces.

## 1. What exists today (do not rewrite it)

Current source files (relative to the repository root):

| Existing file | What it already defines |
| --- | --- |
| `src/csen503/repository/MessageRepository.java` | Save messages, idempotent save, fetch conversation history and cursor-based history |
| `src/csen503/repository/SaveResult.java` | `SaveResult(ChatMessage message, boolean created)` |
| `src/csen503/repository/GroupMembershipStore.java` | Group creation/lookup, adding/removing members, list groups by member |
| `src/csen503/repository/PrivateConversationStore.java` | Stable conversation mapping for unordered pairs of users |
| `src/csen503/model/ChatMessage.java` | Seven-field stored message record |
| `src/csen503/model/Group.java` | Immutable group model |
| `src/csen503/service/GroupChatServiceImpl.java` | Group validation, membership authorization, member limits |
| `src/csen503/service/GroupMessagingService.java` | Authorized group send; save once, then push |
| `src/csen503/service/PrivateMessagingService.java` | Private send; save once, then push |
| `src/csen503/service/SyncService.java` | Find messages after a message ID; group membership checks |
| `src/csen503/Main.java` | Currently wires in-memory implementations; Student 1 replaces them during integration |
| `docs/MESSAGE_CONTRACT_V1.md` | Shared message format, envelopes and retry-key definition |

**Important:** `Main.java`, `/ws/user`, `/events/user` and the private/group HTTP routes currently rely on **unverified test IDs**. Student 4 builds the authenticated identity service; the route owners replace those test IDs afterward. Do not mistake the existing demo identity for real authentication.

The project uses Java source under `src/csen503/` (not the usual Maven `src/main/java/` layout). `pom.xml` compiles with Java release 17; Java 21 can run the project. Add a Microsoft SQL Server JDBC driver dependency compatible with that compilation target.

## 2. Implement the three existing JDBC repository interfaces

Place implementations under `src/csen503/repository/` (or a clearly named `repository/sqlserver/` subpackage, with imports updated during integration):

- `SqlServerMessageRepository implements MessageRepository`
- `SqlServerGroupMembershipStore implements GroupMembershipStore`
- `SqlServerPrivateConversationStore implements PrivateConversationStore`

### 2.1 Exact `MessageRepository` methods (already exist)

```java
ChatMessage save(long conversationId, String sender, String text);
List<ChatMessage> findByConversation(long conversationId);
SaveResult saveIdempotent(long conversationId, long senderUserId,
                          String sender, String text, String clientMessageId);
List<ChatMessage> findAfter(long conversationId, long afterId);
```

**Required behavior:**

- `save(...)` supports the **legacy public demo**. Its `ChatMessage` has `senderUserId=0` and `clientMessageId=null`. Do not mistake this for an authenticated account.
- `saveIdempotent(...)` stores **exactly one** message per `(conversationId, senderUserId, clientMessageId)` and returns `new SaveResult(savedMessage, true)` on its first insert.
- On a retry with that same key and identical text, return the **original** stored `ChatMessage` and `created=false` (same `id`, `createdAt` and all other fields). Do not insert or live-deliver it twice.
- Reusing the same key with different text is a **conflict**: reject it without changing the stored message. In the final HTTP integration, map this to `409 Conflict`.
- `findByConversation(conversationId)` returns that conversation's history, **ascending by message ID**.
- `findAfter(conversationId, afterId)` returns only messages where `id > afterId`, in **ascending ID order**. The cursor is **exclusive**. Do not silently truncate old messages in the database.
- Store the **display name snapshot** (`sender`) alongside the permanent `senderUserId`, so the returned record matches what was originally sent.
- Server/database allocates numeric message IDs and UTC timestamps; the client does not.

**Concurrency:** Enforce retry uniqueness with a SQL `UNIQUE` index (filtered for non-null IDs if supporting the legacy demo). A Java `SELECT`-then-`INSERT` alone is not enough: two simultaneous requests must not create two rows. Catch the unique-key collision, reload the original, and verify the text. Use parameterized SQL (`PreparedStatement`) and transactions where appropriate.

### 2.2 Exact `GroupMembershipStore` methods (already exist)

```java
Group create(String name, long adminId, Collection<Long> memberIds);
Optional<Group> findById(long groupId);
Optional<Group> findByConversationId(long conversationId);
Group addMember(long groupId, long userId);
Group removeMember(long groupId, long userId);
List<Group> findByMember(long userId);
```

- Return the existing `Group` record: `Group(long id, String name, long adminId, long conversationId, Set<Long> members)`.
- Create a group, its distinct conversation, and initial memberships **atomically** in one transaction; partial groups must not be left behind.
- `findById` and `findByConversationId` return `Optional.empty()` when absent; `addMember` / `removeMember` throw `IllegalArgumentException` if the group does not exist (per interface comments).
- Adding an existing member and removing an absent member are safe no-ops that return the current group.
- The repository stores data; **permission decisions belong to Student 3's existing `GroupChatServiceImpl`**, not inside the JDBC adapter.
- Existing business rules: only admin adds members; admin may remove others but not self; members may leave; creation requires **2–50** members including creator; group name 1–40 chars. Preserve existing behavior. The current service permits membership to shrink after creation; do not invent an extra SQL constraint preventing this.
- `findByMember` must work after a Java restart.

### 2.3 Exact `PrivateConversationStore` method (already exists)

```java
long findOrCreate(long firstUserId, long secondUserId);
```

- Require **two different positive user IDs**.
- `(1,2)` and `(2,1)` must resolve to **one** conversation ID, including after restarts and concurrent creation attempts.
- Normalize to `(smallerUserId, largerUserId)` and enforce a SQL unique key on that pair.
- Create the associated row in `conversations` in the same transaction as the pair mapping.
- The current in-memory version starts IDs at `1_000_000` for demonstration only. **Do not rely on ID ranges** in SQL; use database-generated, globally unique conversation IDs shared by public/private/group conversations.

## 3. Preserve the shared `ChatMessage` contract

```java
public record ChatMessage(
    long id,
    long conversationId,
    long senderUserId,
    String sender,
    String text,
    String clientMessageId,
    String createdAt
) {}
```

Example wire/storage representation (same fields on HTTP, WebSocket and SSE):

```json
{
  "id": 101,
  "conversationId": 1000,
  "senderUserId": 1,
  "sender": "Ahmed",
  "text": "Hello",
  "clientMessageId": "phone1-0001",
  "createdAt": "2026-12-07T13:34:53Z"
}
```

**Field types and limits:**

| Field | Java | SQL Server / rule |
| --- | --- | --- |
| `id` | `long` | `BIGINT` identity/sequence, globally unique for messages |
| `conversationId` | `long` | `BIGINT` foreign key to conversations |
| `senderUserId` | `long` | `BIGINT` user foreign key for authenticated messages |
| `sender` | `String` | `NVARCHAR(24)` display-name snapshot |
| `text` | `String` | `NVARCHAR(2000)`, no automatic trimming of stored content |
| `clientMessageId` | `String` | `NVARCHAR(64)` for authenticated sends, unique in its retry scope |
| `createdAt` | `String` | UTC instant returned in ISO 8601 form; use `DATETIMEOFFSET` or a consistently UTC `DATETIME2` column |

**Legacy demo caveat:** `senderUserId=0` means *unauthenticated demo*. Since that is **not** a real user table row, an SQL adapter may store a nullable `sender_user_id` for the demo and map `NULL` back to `0` in the Java model. Alternatively isolate demo storage explicitly. Do **not** create an actual user account with ID `0` or weaken authenticated authorization to support the demo.

## 4. SQL Server schema: seven core tables

Create idempotent setup/migration SQL (for example `database/schema.sql`) and document how to execute it on another team member's Windows laptop. Use `BIGINT` identity columns for primary IDs, `NVARCHAR` for names and text, foreign keys and appropriate indexes.

| Table | Required columns / relationships |
| --- | --- |
| `users` | `user_id` PK; unique `username`; `password_hash`; `display_name`; `created_at` |
| `sessions` | `session_id` PK; `user_id` FK; **hashed** session token; `created_at`; `last_seen_at`; `expires_at`; optional `revoked_at` |
| `conversations` | `conversation_id` PK; type (`PUBLIC`, `PRIVATE` or `GROUP`); `created_at` |
| `private_conversations` | `conversation_id` PK/FK; `user1_id` and `user2_id` FKs; sorted pair, unique `(user1_id,user2_id)` |
| `groups` | `group_id` PK; unique `conversation_id` FK; `name`; `admin_user_id` FK; `created_at` |
| `group_members` | `group_id` FK; `user_id` FK; unique/PK `(group_id,user_id)` |
| `messages` | `id` PK; `conversation_id` FK; `sender_user_id` FK nullable **only for the legacy demo**; `sender`; `text`; `client_message_id`; `created_at` |

Required indexes and integrity rules:

- Unique user names (pick and document case-insensitive normalization).
- Unique private user pair, sorted and different user IDs.
- Unique group `conversation_id` and membership `(group_id,user_id)`.
- Message retry key **`(conversation_id, sender_user_id, client_message_id)`**, unique for authenticated, non-null client message IDs.
- Message history index `(conversation_id, id)` for fast `findAfter`.
- All foreign keys; reject orphaned messages and memberships.
- If retaining the public demo in SQL, reserve/seed conversation 1 as `PUBLIC` or otherwise document a consistent mapping; do not collide with generated group/private IDs.
- Session tokens must never be stored in plaintext. Passwords must never be stored in plaintext.

**Transaction boundaries:** Group creation, private conversation creation and each message insert are atomic. If the database is unavailable, sending must **fail without acknowledging success or sending a live event**.

## 5. Implement authentication: temporary session cookies (no Remember Me)

Student 4 owns password verification, user accounts, session creation/storage/expiration/revocation, and the reusable Java auth service. The browser does **not** send a claimed user ID as proof of identity.

### 5.1 HTTP endpoints Student 4 should provide

Implement these in the same Java Javalin server:

| HTTP endpoint | Request | Successful response |
| --- | --- | --- |
| `POST /api/auth/register` | JSON `{"username":"ahmed","displayName":"Ahmed","password":"..."}` | `201`, public user fields; no password/hash/token |
| `POST /api/auth/login` | JSON `{"username":"ahmed","password":"..."}` | `200`, public user fields + `Set-Cookie` header |
| `GET /api/auth/me` | No body; browser sends session cookie | `200` with verified `userId`, `username`, `displayName` |
| `POST /api/auth/logout` | Browser sends session cookie | Invalidate session, clear cookie; `200`/`204` |

Suggested success body for login and `/me`:

```json
{"user":{"userId":1,"username":"ahmed","displayName":"Ahmed"}}
```

Errors: invalid login or missing/expired session -> `401`; username already exists -> `409`; invalid input -> `400`. Use `Cache-Control: no-store` on auth responses. Never return password hashes or raw session tokens in JSON.

### 5.2 Agree on the reusable Java API before coding routes

Student 4 should expose an interface that **Students 1 and 2 can call**. The following is a **new proposed contract**, not an existing file:

```java
package csen503.auth;

public record AuthenticatedUser(
    long userId, String username, String displayName
) {}

// Put this interface in its own AuthenticationService.java file.
public interface AuthenticationService {
    AuthenticatedUser register(String username, String displayName, String password);
    String login(String username, String password);  // opaque, high-entropy session token
    AuthenticatedUser requireUser(String sessionToken); // throws if invalid/expired
    void logout(String sessionToken);                   // revoke session
}
```

Students 1 and 2 should never duplicate session verification, password hashing or user lookups. They will call `requireUser(...)` through the shared authentication service. If Student 4 proposes different method names, agree to the change **before** the PR; do not silently modify existing messaging interfaces.

### 5.3 Cookie and expiration requirements

Use this **session-cookie** policy:

- Cookie name: `csen503_session`; attributes: `HttpOnly`, `SameSite=Lax`, `Path=/`.
- **Do not set `Max-Age` or `Expires` on the cookie**: this is a browser-session cookie, not a persistent login.
- Do **not** add a Remember Me option or save the token in `localStorage`.
- Store only a cryptographic hash of the opaque session token in SQL Server. The browser receives the raw unpredictable token as a cookie.
- Server-side session: recommended **30 minutes idle timeout**, **8 hours absolute maximum**, revocable on logout. Document exact values in code/config.
- For HTTPS, always mark the cookie `Secure`. For a local **HTTP-only Wi-Fi demo**, `Secure` cannot be relied on; limit use to a trusted local network and clearly document that HTTP is **not transport-secure**. Use HTTPS for anything beyond the classroom demo.
- Expired or logged-out sessions must be rejected even if a client still sends the cookie.
- Closing a browser **usually** removes a session cookie, but some browsers restore sessions after restarting. This design intentionally avoids persistent login; it **cannot guarantee** a login prompt on every tab opening or every browser restart. Server-side expiration and explicit logout remain authoritative.

**Why cookies?** A same-origin browser automatically includes session cookies on ordinary HTTP requests, native `EventSource` (SSE), and the WebSocket opening handshake. No repeated password prompt is needed during an active session.

### 5.4 Integration boundary — important

- **Student 1:** Verify the cookie on `/ws/user` connection/handshake, derive the verified `userId`, register that identity in `ConnectionManager`, and remove trust in `?userId=` or client-supplied sender IDs. Verify protected private HTTP routes as assigned.
- **Student 2:** Verify the same cookie on `/events/user` and private HTTP routes they own. SSE recipients must be keyed by the verified identity, not by `?userId=`. Reconnect using normal browser cookies.
- **Student 3:** Continue group membership/authorization in `GroupChatServiceImpl`/group handlers; use the verified user from the calling route, not an arbitrary form field.
- **Student 4:** Provide `AuthenticationService`, session lookup and auth endpoints; *do not* independently rewrite Students 1–3's messaging handlers during the database/auth PR.

For production-style protection, use **same-origin** frontend and backend, reject unexpected `Origin` headers for WebSocket handshakes, and protect state-changing cookie-authenticated HTTP requests against CSRF (e.g. same-origin validation plus a CSRF defense). Do not enable permissive credentialed CORS. Long-lived SSE/WebSocket connections must not remain authorized indefinitely after session expiration/revocation: revalidate or close and require reconnection.

## 6. Preserve messaging, group access and recovery rules

1. **Save, then deliver**: commit a message to SQL before acknowledging it or queuing WebSocket/SSE delivery. Failed best-effort delivery does not roll back a successfully stored message.
2. **Exactly one stored copy per retry key**: `(conversationId, senderUserId, clientMessageId)`. Same key/same text -> original with `created=false`; same key/different text -> conflict.
3. **Group permissions**: Only members read/send; admin manages members; removal immediately revokes reading old and new group history; new members may see full history, as currently implemented.
4. **Sync cursor**: `findAfter(conversationId, afterId)` returns `id > afterId`, oldest first. The browser registers its live connection **before** syncing; the frontend deduplicates by message ID.
5. **No missed offline messages**: A user who disconnects, while another user sends, must recover stored messages on reconnect. Student 3 owns automatic frontend catch-up, working with the persistent repository.
6. **Private authorization**: Only the two participants can read private history. A separate authenticated private-history/sync path is a **later integration task**, not a reason to expose unrestricted `findAfter` through HTTP.
7. **No spoofing**: User IDs and sender display names for authenticated messages come from the verified account, **never** from `?userId=`, form `userId`, or client JSON `sender` fields.

## 7. Configuration, code quality and setup

- Add Microsoft's **`mssql-jdbc`** Maven dependency compatible with Java 17.
- Provide an easy-to-repeat local setup: SQL Server instance/database, schema script, how to create a dedicated least-privileged database login, and how to run migrations.
- Read DB settings from environment variables or ignored local config, e.g. `CSEN503_DB_URL`, `CSEN503_DB_USER`, `CSEN503_DB_PASSWORD`. **Never commit passwords, session tokens or connection secrets.**
- Use `PreparedStatement` for inputs, sensible timeouts, transaction boundaries and try-with-resources for JDBC handles.
- If Student 4 needs a DB-specific exception or a transaction manager, add new classes without changing the existing repository contracts.
- Do not replace the existing in-memory classes; they remain useful for Student 1/2/3 standalone tests. Student 1 will later switch the wiring in `Main.java` to the SQL implementations.
- Do not create SQL-specific code inside `WebSocketHandler`, `SseHandler`, `GroupMessagingService`, or `PrivateMessagingService`.

## 8. Deliverables Student 4 must include in the PR

- [ ] SQL Server `schema.sql` / migrations with all seven tables, FKs, indexes and unique constraints.
- [ ] Database README: installation, environment variable names, credentials handling, and setup commands.
- [ ] Microsoft JDBC dependency in `pom.xml`.
- [ ] `SqlServerMessageRepository` implementing the **existing** methods.
- [ ] `SqlServerGroupMembershipStore` implementing the **existing** methods.
- [ ] `SqlServerPrivateConversationStore` implementing the **existing** method.
- [ ] `AuthenticatedUser`, shared `AuthenticationService`, password hashing, secure session storage and expiration.
- [ ] Javalin `register`, `login`, `me` and `logout` HTTP endpoints with a **session-only cookie** and no Remember Me.
- [ ] DB-backed integration/self-tests for persistence, duplicates, group creation, private pairing, user sessions, and authorization prerequisites.
- [ ] `mvn clean compile` passes; existing Student 1/3 tests continue to pass.
- [ ] Clean PR to `main` with no tracked build output, database passwords or unrelated handler rewrites.

## 9. Minimum acceptance tests (Student 4 demonstrates these)

| Test | Expected result |
| --- | --- |
| Register `ahmed`, then try same username again | First succeeds; second rejected as duplicate |
| Login with wrong vs correct password | Wrong -> `401`; correct -> cookie and authenticated `/api/auth/me` |
| Use `/api/auth/me` without cookie | `401` |
| Logout, then reuse old cookie | Rejected (`401`) |
| Wait past configured server-side expiration | Old session rejected; login required again |
| Send same authenticated message twice using same client ID | One SQL row; second `SaveResult.created()==false`; same original ID |
| Retry same key with different text | Rejected; original remains unchanged |
| Two concurrent sends using the same retry key | One stored row, not two |
| Save group, members and messages; restart Java | Everything still exists and can be retrieved |
| `findAfter(conv, 0)` then `findAfter(conv, lastId)` | Oldest-first complete history; exclusive cursor; no repeats |
| `findOrCreate(1,2)` and `(2,1)` concurrently and after restart | Same stable conversation ID |
| Try to create a group containing a nonexistent account | FK failure; no half-created group |
| SQL Server unavailable during message save | No success ACK and no live event for an unsaved message |

**Final integrated acceptance (after Student 1/2/3 hook in auth):** User 2 sees only their private messages over WebSocket/SSE; User 3 cannot impersonate User 2 via a query string; unauthorized group history is rejected; an offline recipient catches up after restart; four phones can log in and communicate on the LAN.

## 10. Suggested delivery order and responsibility split

1. **Student 4:** Branch from the latest `main`; commit schema, SQL adapter classes and tests first. Demonstrate SQL persistence independently using the existing service-layer tests or equivalent new DB tests.
2. **Student 4:** Implement user registration, login and temporary session-cookie auth. Demonstrate `/api/auth/me` and logout using a browser/curl test.
3. **Student 4:** Submit a PR with startup instructions and test output. It is acceptable that existing test-only route IDs remain until route integration; mark that explicitly in the PR.
4. **Student 1:** Review Student 4's implementation; wire SQL repositories and `AuthenticationService` in `Main.java`, authenticate WebSocket/private routes, and run integration tests.
5. **Student 2:** Adopt shared authentication in SSE and their HTTP routes; validate reconnection and monitoring.
6. **Student 3:** Adopt verified IDs in group routes, finish browser-side sync and deduplication with SQL-backed history.
7. **All students:** End-to-end phone demo, server restart/recovery tests and final report.

## Explicit non-goals for Student 4's first PR

- No new Python/FastAPI microservice.
- No new WebSocket or SSE transport implementation.
- No rewriting Student 3's group business logic.
- No permanent login, Remember Me, `localStorage` credentials or hardcoded demo user authentication.
- No final UI/phone demo implementation; those are integration tasks for the existing owners.

**Definition of done:** Student 4's SQL adapters and login/session service compile, pass the documented tests, preserve the current Java contracts, and can be dropped into `Main.java` by Student 1 without redesigning the existing messaging protocols.
