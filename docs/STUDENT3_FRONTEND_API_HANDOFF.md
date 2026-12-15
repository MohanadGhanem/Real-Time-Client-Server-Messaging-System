# Student 3 frontend handoff — WebSocket and HTTP + SSE

**Project:** CSEN 503 Real-Time Client-Server Messaging System  
**Backend baseline:** Student 1's SQL Server + authenticated Javalin integration, with this private-history addition.  
**Status:** Backend private conversation list and message-history routes are implemented in this patch. The complete browser frontend described here is **a design for Student 3 to build**, not an already completed page.

## 1. Recommended website structure

Build **two parallel chat pages** so the TA can use and compare the protocols, but share the same backend, login session, SQL Server data, and visual components:

| URL (suggested, not yet served) | Purpose | How messages are sent | How live messages arrive |
|---|---|---|---|
| `/ws-chat.html` | Authenticated WebSocket chat | JSON frames on `/ws/user` | The same `/ws/user` WebSocket |
| `/sse-chat.html` | Authenticated HTTP + SSE chat | HTTP POST (`/api/private/messages`, `/api/groups/messages`) | `EventSource('/events/user')` |
| `/login.html` (optional) | Registration/login | `POST /api/auth/register`, `/api/auth/login` | N/A |
| `/monitoring.html` | Server metrics / performance | Existing monitoring APIs | Not a messaging page |
| Existing `/ws-test.html`, `/sse-test.html` | **Public demo only**, not the authenticated private/group UI | Legacy public protocol | Legacy public protocol |

Use a **single shared login/session**: both authenticated chat pages automatically send the browser's temporary HttpOnly cookie. Switching pages must *not* require a second login (while the existing session is still valid). The cookie is only for authentication: old messages are stored in SQL Server and must be reloaded after a new login. No Remember Me feature.

### Suggested layout for **both** chat pages

```text
+-------------------------------------------------------------------+
| CSEN503 Messenger   [WebSocket]  [HTTP + SSE]   Ahmed  [Log out]   |
+------------------------+------------------------------------------+
| Private conversations  | Chat with Sara                           |
|  Sara                  |  [Earlier persisted messages...]         |
|  Omar                  |  [Incoming live messages...]             |
|                        |                                          |
| Groups                 |                                          |
|  Study Group           |  [message input]               [Send]    |
|  Project Team          |                                          |
|                        |  [Connection: online / reconnecting]     |
| [New private recipient]|                                          |
| [Create group]         |                                          |
+------------------------+------------------------------------------+
```

**Keep the UI visually and functionally similar on both pages.** The transport should be the primary difference. The header/tab should clearly identify `WebSocket` versus `HTTP + SSE` for the demo. On narrow mobile screens, use a conversation list screen and a separate chat screen, with a Back button. Render untrusted usernames/messages using `textContent`, not raw `innerHTML`.

**Important existing limitation:** There is no authenticated user-search/directory API yet. To start a new private conversation, the UI can temporarily request the *recipient's numeric user ID*. Existing conversations display the peer username/display name using the newly added API. If you want recipient search by username, coordinate a separate backend endpoint with Student 1; do not invent an unimplemented URL.

## 2. Authentication — shared by both pages

All routes are on the **same origin** as the frontend (the Javalin server at `http://<laptop-LAN-IP>:8080`). Do **not** make `fetch` requests to a different port/domain. This avoids CORS and ensures cookies work for HTTP, SSE and WebSocket.

| Method | URL | Request | Response / use |
|---|---|---|---|
| `POST` | `/api/auth/register` | JSON `{"username":"ahmed","displayName":"Ahmed","password":"strong password"}` | `201` + `{"user":{"userId":1,"username":"ahmed","displayName":"Ahmed"}}`; **does not log in automatically** |
| `POST` | `/api/auth/login` | JSON `{"username":"ahmed","password":"strong password"}` | `200` with same `user` object and a `Set-Cookie` header; browser stores temporary `csen503_session` cookie |
| `GET` | `/api/auth/me` | No body | `200` + current `user` object; or `401` when not logged in |
| `POST` | `/api/auth/logout` | No body | `204` + expired session cookie; closes associated authenticated WS/SSE sessions |

**Example (run after loading the page):**

```js
const meResponse = await fetch('/api/auth/me', { credentials: 'same-origin' });
if (meResponse.status === 401) {
  showLoginScreen();
} else if (meResponse.ok) {
  const { user } = await meResponse.json();
  showChatFor(user);
} else {
  showConnectionError(meResponse.status);
}
```

Use `{ credentials: 'same-origin' }` on authenticated `fetch` calls. Browser-managed `WebSocket` and same-origin `EventSource` connections automatically include the login cookie during their handshakes. **Never put the session token in JavaScript, query strings, or localStorage.** Don't use a client-provided `userId` or `sender` to identify the authenticated sender. Server derives that from the cookie.

## 3. New authenticated private history APIs — implemented in this change

### 3.1 List my private conversations

```http
GET /api/private/conversations
Cookie: csen503_session=(browser sends automatically)
```

Returns `200 application/json`, ordered by **conversation ID descending** (newer *created conversations* first, not necessarily most recently messaged). Example IDs/data below are illustrative:

```json
{
  "conversations": [
    {
      "conversationId": 17,
      "otherUserId": 2,
      "otherUsername": "sara",
      "otherDisplayName": "Sara"
    },
    {
      "conversationId": 9,
      "otherUserId": 3,
      "otherUsername": "omar",
      "otherDisplayName": "Omar"
    }
  ]
}
```

The server derives the current user from the login session and returns **only that user's** private conversations. No `userId` query parameter. Creating another user's conversation is **not** a side effect of this GET request. Newly created accounts receive `{"conversations":[]}`. There is **no separate create-conversation endpoint**: the **first successful private send** to a recipient creates the conversation pair automatically. After sending the first message (or receiving an unexpected message from a new user), refresh the conversation list to discover the new pair.

### 3.2 Read messages for one authorized private conversation

```http
GET /api/private/conversations/17/messages?afterId=0&limit=50
Cookie: csen503_session=(browser sends automatically)
```

Returns `200 application/json`:

```json
{
  "conversationId": 17,
  "messages": [
    {
      "id": 120,
      "conversationId": 17,
      "senderUserId": 1,
      "sender": "Ahmed",
      "text": "Hello Sara",
      "clientMessageId": "a31ca28d-52ff-4b51-96dd-95f624a7548c",
      "createdAt": "2026-12-15T19:00:00Z"
    }
  ],
  "nextAfterId": 120,
  "hasMore": false
}
```

- `afterId` (optional; default `0`) is **exclusive**. `afterId=120` retrieves message IDs strictly **greater than 120**.
- `limit` (optional; default `50`) is 1–100.
- Messages are sorted by **ascending global message ID**, within the selected conversation. IDs can have gaps (messages from other conversations share the global sequence).
- When `hasMore=true`, repeat the GET with `afterId=nextAfterId` until `hasMore=false`.
- If the page is empty, `nextAfterId` remains the input cursor.
- These are **forward/after-ID pages** (oldest first). To show all old history on initial login, page until `hasMore=false`; do not assume the first page holds the most recent 50. A latest-first/older-history API is not included in this version.
- **401** when logged out/expired, **404** for both an unknown conversation and a conversation belonging to someone else (avoids revealing its existence), **400** for bad IDs/limit, **503** when auth is unavailable, **500** for an internal database error.
- Response headers: `Cache-Control: no-store`, `X-Content-Type-Options: nosniff`.

**Frontend example:**

```js
async function loadPrivateHistory(conversationId, afterId = 0) {
  const received = [];
  let cursor = afterId;
  while (true) {
    const r = await fetch(
      `/api/private/conversations/${encodeURIComponent(conversationId)}/messages` +
        `?afterId=${cursor}&limit=50`,
      { credentials: 'same-origin' }
    );
    if (r.status === 401) { showLoginScreen(); return received; }
    if (!r.ok) throw new Error(`History request failed: ${r.status}`);
    const page = await r.json();
    received.push(...page.messages);
    cursor = page.nextAfterId;
    if (!page.hasMore) return received;
  }
}
```

**Safety:** Do not display another user's conversation based solely on a URL ID; the server authorization still runs on every history request. Do not place password/cookie values in the UI, and do not log them.

## 4. WebSocket page — `/ws-chat.html` (to be implemented by Student 3)

**Connect after successful login:**

```js
const protocol = location.protocol === 'https:' ? 'wss:' : 'ws:';
const ws = new WebSocket(`${protocol}//${location.host}/ws/user`);
```

In SQL Server mode, **no `userId` or `name` query params**. The server gets the authenticated user ID from the cookie. `WebSocket` messages use JSON, not form data.

**Send privately:**

```json
{"type":"private.send","recipientUserId":2,"text":"Hi Sara","clientMessageId":"unique-uuid-per-message"}
```

**Send to a group:**

```json
{"type":"group.send","groupId":5,"text":"Hello group","clientMessageId":"another-unique-uuid"}
```

Send with `ws.send(JSON.stringify(payload))`. Use `crypto.randomUUID()` where supported, with a uniqueness fallback for local LAN HTTP demos (phone browsers may not expose `crypto.randomUUID()` on `http://<LAN-IP>`). Keep `clientMessageId` at most 64 characters. **For a retry, reuse the SAME ID; for a new message, use a NEW ID.**

**Incoming WebSocket JSON:**

```json
{"type":"system.ready","text":"Authenticated session ready","userId":1}
```

```json
{"type":"message.ack","kind":"private","duplicate":false,"message":{"id":120,"conversationId":17,"senderUserId":1,"sender":"Ahmed","text":"Hi Sara","clientMessageId":"unique-uuid-per-message","createdAt":"2026-12-15T19:00:00Z"}}
```

```json
{"type":"chat.message","message":{"id":120,"conversationId":17,"senderUserId":1,"sender":"Ahmed","text":"Hi Sara","clientMessageId":"unique-uuid-per-message","createdAt":"2026-12-15T19:00:00Z"}}
```

`message.ack` arrives at the **sender**. `chat.message` arrives at **recipients**. The sender should render/confirm the message from the ACK rather than waiting for a duplicate live recipient event. `system.error` events indicate invalid commands/permissions. Invalid or expired sessions cause the socket to close; show the login screen as appropriate.

For **all private/group messages**, use `message.conversationId` to place events into the correct chat. Group `groupId` and its `conversationId` are different numbers. Track the largest seen message ID per conversation to recover missed messages on reconnect.

## 5. HTTP + SSE page — `/sse-chat.html` (to be implemented by Student 3)

**First, listen for messages:**

```js
const events = new EventSource('/events/user'); // same-origin cookie included automatically

events.addEventListener('chat.message', (event) => {
  const message = JSON.parse(event.data); // raw ChatMessage, NOT {type, message}
  renderOnce(message.conversationId, message.id, message);
});
events.addEventListener('connected', () => setOnline(true));
events.addEventListener('heartbeat', () => setOnline(true));
events.addEventListener('system.error', () => promptLoginOrShowError());
events.onerror = () => setReconnecting(true);
```

The browser sets `Accept: text/event-stream` automatically for `EventSource`; it also automatically reconnects after temporary network interruptions (the frontend still must run a missed-message history/sync fetch). Do not try to set custom Authorization headers. An SSE connection is **receive-only**: messages are **sent through HTTP POST**.

**Send a private message:**

For local LAN demos, use a small shared ID helper rather than assuming `crypto.randomUUID()` is available on an insecure HTTP origin:

```js
let nextLocalMessageNumber = 0;
function newMessageId() {
  if (globalThis.crypto?.randomUUID) return crypto.randomUUID();
  // Retry IDs are not authentication secrets; the server handles duplicate checking.
  return `${Date.now()}-${++nextLocalMessageNumber}-${Math.random().toString(36).slice(2)}`;
}
```

```js
const body = new URLSearchParams({
  recipientUserId: '2',
  text: 'Hi Sara',
  clientMessageId: newMessageId()
});
const r = await fetch('/api/private/messages', {
  method: 'POST',
  headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
  credentials: 'same-origin',
  body
});
if (!r.ok) throw new Error(`Send failed: HTTP ${r.status}`);
const { message, duplicate } = await r.json();
renderOnce(message.conversationId, message.id, message); // sender gets POST response
```

The request body uses **URL-encoded form data**, not JSON. The server supplies the sender's `userId` and display name from the login session. On new save, status `201`; on same-key retry, `200` with `duplicate:true`.

**Send a group message:**

```js
const body = new URLSearchParams({
  groupId: '5',
  text: 'Hello group',
  clientMessageId: newMessageId()
});
const r = await fetch('/api/groups/messages', {
  method: 'POST',
  headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
  credentials: 'same-origin',
  body
});
const response = await r.json(); // only after verifying r.ok
```

Receive that group message on `/events/user` if the current user is a recipient. Again, the **sender uses the HTTP response**, not a duplicate SSE delivery.

**SSE and WS do not need separate databases.** Both call the same Java messaging services and SQL Server repository. If Ahmed sends through HTTP+SSE and Sara is on WebSocket, Sara receives the WebSocket `chat.message` event (and vice versa).

## 6. Group management and recovery API — already present

All POST bodies here are `application/x-www-form-urlencoded`. In SQL Server mode, login identity overrides/removes the need for the old testing-only `userId` and `sender` fields.

| Method | URL | Parameters / result |
|---|---|---|
| `GET` | `/api/groups` | `{"groups":[{"id":5,"name":"Study Group","adminId":1,"conversationId":31,"members":[1,2]}]}` for *current user* |
| `POST` | `/api/groups` | `name=Study Group&members=2,3` (other users' IDs; creator is included automatically) |
| `POST` | `/api/groups/add` | `groupId=5&memberId=4` (admin only) |
| `POST` | `/api/groups/remove` | `groupId=5&memberId=4` (admin removal / member leaving per group rules) |
| `POST` | `/api/groups/messages` | `groupId=5&text=Hello&clientMessageId=...` (HTTP+SSE page) |
| `GET` | `/api/groups/sync` | Optional `cursors=31:120,32:0` (URL-encoded). Messages **after** each stored cursor; empty cursors request the available group history. |

**Group sync response example:**

```json
{
  "conversations": [
    {
      "conversationId": 31,
      "latestId": 155,
      "messages": [
        {"id":155,"conversationId":31,"senderUserId":2,"sender":"Sara","text":"Hi group","clientMessageId":"g55","createdAt":"2026-12-15T19:00:00Z"}
      ]
    }
  ]
}
```

Call `/api/groups/sync` after connecting/reconnecting and after logging in to load missed group messages. The backend checks group membership. **Do not request or display a group on behalf of an arbitrary `userId`.**

## 7. Reliable rendering, login renewal and reconnect (frontend responsibility)

1. After `POST /api/auth/login`, load `/api/auth/me`, `/api/private/conversations`, and `/api/groups`. Open the selected transport connection.
2. **When opening an existing private conversation:** fetch `/api/private/conversations/{id}/messages?afterId=0&limit=50`; follow `nextAfterId` while `hasMore`; render chronologically.
3. **After reconnect:** fetch private messages using the *last confirmed* message ID for the selected and/or relevant conversations; fetch group messages via `/api/groups/sync?cursors=...`. The frontend should open the transport and *then* catch up to close the connection/recovery race.
4. Keep `Map<conversationId, Set<messageId>>` (or an equivalent data structure) and **deduplicate by SQL message ID** when combining HTTP history, WS ACKs, SSE events, and group sync results. Never use `clientMessageId` as the sole cross-user dedup key.
5. An outgoing message is pending until acknowledged (WS `message.ack` or successful HTTP response). If a send is retried, use the **same** `clientMessageId` to prevent a duplicate SQL row and a duplicate delivery.
6. On **401**, redirect/show login; on **404** from private history, remove/mark the inaccessible conversation; on **403**, show lack of permission. Do not silently switch to anonymous/public mode when authentication fails.
7. On logout, close the local WebSocket or `EventSource`, clear in-memory UI data and cursors, then call `/api/auth/logout`. On fresh login, reload from SQL as if the browser has no remembered history. The DB is not cleared by logout.
8. The UI should show connection state: *connected*, *reconnecting*, *offline*, *login expired*. The server itself cannot push messages while the browser is offline; catch up through the history/sync endpoints.
9. To keep this CSEN 503 demo manageable, start with **one active transport per chat page** (WS or HTTP+SSE). Show cross-protocol functionality with different phones or separate browser profiles, not by opening duplicate streams per tab.

### Shared message renderer sketch

```js
const seen = new Map(); // conversationId -> Set<global message id>
function renderOnce(conversationId, id, message) {
  if (!seen.has(conversationId)) seen.set(conversationId, new Set());
  const ids = seen.get(conversationId);
  if (ids.has(id)) return;
  ids.add(id);
  // Insert by numeric id, not arrival order. Use textContent (no HTML injection).
  addMessageToTimeline(conversationId, message);
}
```

## 8. What Student 1 implemented in this patch; what remains for Student 3

**Included in this patch (backend):**
- `GET /api/private/conversations` with authenticated user scoping and SQL peer names.
- `GET /api/private/conversations/{conversationId}/messages?afterId=...&limit=...` with membership checks, pagination and JSON message objects.
- In-memory adapters for the existing standalone tests, efficient bounded SQL query, backend tests and expanded SQL self-test.

**Student 3 to build (frontend):**
- The two actual responsive pages `/ws-chat.html` and `/sse-chat.html` (or agree on alternate route names with Student 1 to register static serving).
- Shared login/account header, conversation list, group list, group create/membership controls, message timeline and composer.
- Shared history loading and reconnect sync with deduplication.
- The different transport adapters: WebSocket JSON send/receive versus HTTP POST + SSE receive.
- Clear demonstration of both protocols across multiple devices, and no dependence on old session cookies for message history.

**Student 1 follow-up:** Register static-serving routes for the final frontend pages once Student 3 commits them (or configure Javalin static files); support an optional authenticated recipient-directory API if the team wants username search rather than numeric recipient IDs. Student 4 should verify that the SQL history queries execute on the real SQL Server. Student 2 should run final HTTP+SSE protocol performance measurements.

## 9. Acceptance checklist

- [ ] SQL Server test runner passes, including the new private-history checks (`CSEN503_SQL_TEST_CONFIRM=development`).
- [ ] `GET /api/private/conversations` returns only the current user's conversations after login; after logout it returns 401.
- [ ] `GET /api/private/conversations/{id}/messages` returns 404 to any nonparticipant, and 200 with correct pages to participants.
- [ ] Same accounts can log out, close the browser, log in with a **new session**, and see saved private/group messages.
- [ ] WS page can send/receive private/group messages and show correct ACK status.
- [ ] HTTP+SSE page can send via POST, receive via EventSource, and match the same SQL history.
- [ ] A WebSocket sender can reach an SSE recipient, and an HTTP sender can reach a WebSocket recipient.
- [ ] Offline users can reconnect, catch up without duplicates, and cannot see messages from groups/conversations they are not members of.
- [ ] Four phones on the same LAN complete the end-to-end demonstration.

## 10. Developer/test commands (Windows PowerShell)

From the existing Git clone with your SQL environment variables already set:

```powershell
mvn clean compile
.\test-private-history.bat
# Only against a disposable DEVELOPMENT database:
$env:CSEN503_SQL_TEST_CONFIRM = "development"
.\test-sqlserver.bat
.\run.bat
```

The test script automatically cleans its temporary SQL test accounts/conversations. It **does not** prove a Java process restart; perform that separately. HTTP/WebSocket/SSE full-browser testing requires running Java with the correct SQL configuration. No passwords should be committed to the repository.
