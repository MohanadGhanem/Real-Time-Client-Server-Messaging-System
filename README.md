> **15 December 2026 integration update:** SQL Server storage and Student 4's authentication are now wired into `Main.java` in this integration branch. SQL Server is the default; see [SQL Server + authentication integration guide](docs/STUDENT1_SQLSERVER_AUTH_INTEGRATION.md). The old in-memory test mode is available only with `CSEN503_STORAGE=memory`. A live SQL Server test and four-phone demonstration are still required before calling the integration complete.

# Student 1 — Step 4: Private + Group WebSocket Routing

**New:** User-ID-to-session routing, private message delivery, Student 3 group
live delivery, bounded asynchronous sends, and a three-browser test page.
Existing HTTP endpoints and the old `/ws` public demo remain available.

- Open **http://localhost:8080/ws-users-test.html** after running ` .\run.bat `.
- Automated test (Windows): ` .\test-user-routing.bat ` (31 new checks).
- Full manual test and JSON contract: [`docs/STUDENT1_STEP4_USER_ROUTING.md`](docs/STUDENT1_STEP4_USER_ROUTING.md).
- **Security:** `/ws/user?userId=...` uses client-chosen TEST identities only;
  real authentication from Student 4 is still required. Message and group
  storage is still in memory.

---

# CSEN 503 — Student 1: Multi-client WebSocket milestone

This is the **previous Student 1 Javalin foundation, edited in place** to add a connection manager and a working, multi-client **public-room WebSocket demonstration**. It does not replace the other students' services. It keeps all existing HTTP routes and the original Campus Chat frontend.

## What's new in this milestone

| File | Change |
| --- | --- |
| `src/csen503/websocket/ConnectionManager.java` | **NEW:** Concurrent connection map keyed by unique WebSocket session ID; broadcast, send to one session, remove disconnected/failed connections. |
| `src/csen503/websocket/WebSocketHandler.java` | **UPDATED:** Register each client at `/ws`, save messages via existing `ChatService`, broadcast the resulting JSON to all WebSocket clients, and unregister on close/error. |
| `src/csen503/Main.java` | **UPDATED:** Create one `ConnectionManager` and provide it and the existing `ChatService` to `WebSocketHandler`. |
| `frontend/ws-test.html` | **UPDATED:** A real two-client test page with display names and live message log. |
| `src/csen503/ConnectionManagerSelfTest.java` | **NEW:** Tests connection tracking, broadcast, targeted send, disconnect cleanup, and failed connection removal without a running server. |
| `test-connections.bat`, `test-connections.sh` | **NEW:** Run the connection manager test. |
| `docs/STUDENT1_WEBSOCKET_HANDOFF.md` | **NEW:** Explained runtime flow, JSON example, student ownership, and limitations. |
| `pom.xml` | Version label updated. Javalin dependency stays at 7.3.0. |

**Unchanged:** `HttpApi`, `ChatService`, `ChatOperations`, `ChatMessage`, `MessageRepository`, `InMemoryMessageRepository`, `GroupChatService`, `PendingGroupChatService`, original `frontend/index.html`, `frontend/app.js`, and `frontend/style.css`. Student 2, 3 and 4 handoff documents remain present.

## Requirements

- JDK 17+ (`java -version`)
- Maven (`mvn -version`)
- First run needs internet to fetch Maven dependencies

## Run on Windows

In the extracted project folder containing `pom.xml`:

```powershell
.\run.bat
```

Or:

```powershell
mvn compile exec:java -Dexec.mainClass=csen503.Main
```

The server listens on `0.0.0.0:8080` by default. If port 8080 is taken, run `.\run.bat 8090`.

### Test using two browsers

1. Open **http://localhost:8080/ws-test.html** in **Browser A**.
2. Use name `Student A`, click **Connect / Reconnect** if not already connected.
3. Open the same URL in **Browser B**, using a second browser window/tab, and connect with name `Student B`.
4. In A, type `Hello` and click **Send to all connected clients**.
5. Both A and B should display `Student A: Hello (id 1)` without refreshing.
6. In B, type `Hi A`; both should display `Student B: Hi A (id 2)`.
7. Close Browser B. A should keep working, and the server should show fewer active connections.
8. You can also open the page on two phones using `http://YOUR_LAPTOP_LAN_IP:8080/ws-test.html`, subject to Wi-Fi/Ethernet routing and Windows firewall rules.

The original **http://localhost:8080/** still uses HTTP POST and GET polling. WebSocket messages are saved to the *same in-memory repository*, so they also appear on the old page when it polls. **HTTP-posted messages do not yet trigger immediate WebSocket broadcasts.**

### Test the connection manager independently

```powershell
.\test-connections.bat
```

Expected:

```text
PASS: connection registration, broadcast, direct send, disconnect and cleanup
```

Also run `.\test-architecture.bat` to check the original service/repository architecture.

## WebSocket protocol for this *temporary demo*

Connect using:

```text
ws://localhost:8080/ws?name=Student%20A
```

The browser sends **plain text** such as `Hello`. Java validates and saves it using `ChatService.sendDemoMessage`, then sends a JSON message to all WebSocket clients:

```json
{
  "type": "chat.message",
  "message": {
    "id": 1,
    "conversationId": 1,
    "sender": "Student A",
    "text": "Hello",
    "createdAt": "2026-12-05T17:00:00Z"
  }
}
```

On successful connection the server sends `{"type":"system.ready","text":"Connected to shared WebSocket demo"}`.
For invalid message text it sends `{"type":"system.error","text":"..."}`.

**Note:** Final project messaging will likely use a shared JSON send format (`type`, `conversationId`, `clientMessageId`, `content`) and authenticated user IDs rather than trusting a nickname in the URL. Do not treat the temporary demo protocol as the final API contract.

## Key design decisions

- One Javalin app and port for all HTTP/WebSocket endpoints.
- `Main` creates the shared `ChatService`, repository, and `ConnectionManager` once.
- `ConnectionManager` maps a unique connection ID to a nickname and a function capable of sending text over that socket. Multiple tabs may use the same nickname.
- `ConcurrentHashMap` safely handles register/unregister from different client threads.
- Calls to each client's sender are synchronized to avoid overlapping sends to one connection.
- A failing or closed connection gets removed from the map. One client's disconnect doesn't break others.
- `WebSocketHandler` uses the shared `ChatService` and **does not directly edit the repository**.

## Limitations — still remaining for Student 1 and teammates

- All WebSocket clients share one **public demo** conversation; messages go to every connected WebSocket client, not specific recipients.
- The browser sends only plain text and supplies an **unauthenticated nickname** in the WebSocket URL.
- No Python/SQLite database; memory is lost on server restart.
- No offline replay, sequence/catch-up protocol, idempotency keys, private/group authorization or automatic reconnection.
- HTTP+SSE will be developed by Student 2; group routing and offline sync by Student 3; Python+SQL service by Student 4.
- For now, run only on a trusted LAN, not a publicly exposed Internet server.

## Integrate into your GitHub repo

**Do not `git init` in this extracted folder or push it separately.** Your real Git repository is the existing `Real-Time-Client-Server-Messaging-System` clone.

1. In the cloned repo, ensure the latest `main` changes are integrated into `student1-server` and `git status` is clean.
2. Copy these **changed files** into the matching paths inside that repo:
   - `src/csen503/websocket/ConnectionManager.java` (new)
   - `src/csen503/websocket/WebSocketHandler.java` (replace)
   - `src/csen503/Main.java` (replace; review changes if shared)
   - `frontend/ws-test.html` (replace)
   - `src/csen503/ConnectionManagerSelfTest.java` (new)
   - `test-connections.bat`, `test-connections.sh` (new)
   - `docs/STUDENT1_WEBSOCKET_HANDOFF.md` (new)
   - `README.md` (optional documentation update)
   - `pom.xml` (optional version label update)
3. Do **not** overwrite other students' changes to `HttpApi.java`, `ChatService.java` or `frontend/app.js`; none were needed for this milestone.
4. Run the tests and confirm the browser demo works before pushing.

```powershell
git switch student1-server
git status
git add src/csen503/Main.java src/csen503/websocket/ src/csen503/ConnectionManagerSelfTest.java frontend/ws-test.html docs/STUDENT1_WEBSOCKET_HANDOFF.md test-connections.bat test-connections.sh README.md pom.xml
git commit -m "Student 1: Track WebSocket clients and broadcast demo messages"
git push origin student1-server
```

Make a GitHub Pull Request from `student1-server` into `main`, review and merge.

References: https://javalin.io/documentation


## Frontend handoff (Student 3)

The authenticated private conversation-list and history endpoints are documented alongside
the two proposed protocol-specific frontend pages in
[`docs/STUDENT3_FRONTEND_API_HANDOFF.md`](docs/STUDENT3_FRONTEND_API_HANDOFF.md).

Run `test-private-history.bat` (Windows) or `sh test-private-history.sh` (Unix)
for standalone service/authorization checks; `test-sqlserver.bat` must also be run
on a **disposable development SQL Server database** after setting
`CSEN503_SQL_TEST_CONFIRM=development`. Existing public `ws-test.html` / `sse-test.html`
are **demo pages**, not the new authenticated chat frontend.
