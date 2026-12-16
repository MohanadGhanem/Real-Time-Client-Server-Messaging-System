# Linkline — integrated messaging frontend

## What this adds

The web app follows: `/` or `/login.html` → `/protocol.html` → `/chat.html?mode=ws` **or** `/chat.html?mode=sse`.

- Account registration and login through the existing SQL-backed HTTP authentication API.
- A two-column, WhatsApp-inspired dark chat UI using `#0d1b2a`, `#1b263b`, `#415a77`, `#778da9`, `#e0e1dd`.
- The app begins with **no selected conversation**. Selecting a private or group chat opens it on the right on desktop, full-screen on phones.
- A new-chat dialog searches registered users (`GET /api/users?q=`); a new group dialog creates a group using selected members (`POST /api/groups`).
- The same saved private and group conversations appear in both protocol modes.
- WebSocket: `/ws/user` sends JSON `private.send` and `group.send`, receives `message.ack` (sender) / `chat.message` (recipients).
- HTTP+SSE: authenticated HTTP form POST to `/api/private/messages` or `/api/groups/messages`, with `EventSource('/events/user')` for live recipients.
- History recovery on startup/reconnection: private `GET /api/private/conversations/{id}/messages?afterId=...&limit=100`, group `GET /api/groups/sync?cursors=...`.
- Saved-message-ID deduplication prevents a live event followed by history sync from displaying twice. Recovery cursors only advance after successful sync, not on a higher-ID live message.
- Proper server-side session cookies are used; the frontend never asks the user for database administrator credentials.

## Install into your existing project

1. **Back up or commit your current work first.** The changed-files ZIP has the real project relative paths: extract it into the project root and allow the listed files to merge. Only `src/csen503/Main.java` and `src/csen503/http/HttpApi.java` are replacements. The other files are new.
2. If your branch has since modified either Java file, review the provided `.patch` before applying; do not silently overwrite teammates' changes.
3. Use SQL Server mode, with `CSEN503_STORAGE=sqlserver`, and your existing `CSEN503_DB_URL`, `CSEN503_DB_USER`, and `CSEN503_DB_PASSWORD` environment variables configured. Apply your existing `database/schema.sql` to SQL Server if needed.
4. From the project root, run `mvn clean compile`, then `run.bat` on Windows.
5. Visit `http://localhost:8080/`. Register a new messaging-app account (or log in), choose **WebSocket** or **HTTP + SSE**, then open a conversation. For phones, open `http://<laptop LAN IPv4>:8080/` on the same Wi-Fi network (not `localhost`). Windows Firewall must allow incoming TCP port 8080.
6. Log in as **different users** on different devices/browser profiles. Multiple tabs in one browser profile share the same cookie and account.

## What is deliberately not included

No voice/video calling, archive, profile page, left navigation rail, attachments, or message editing. The existing demo and performance pages remain accessible at their earlier explicit routes, including `/index.html`, `/ws-test.html`, `/sse-test.html`, `/performance-test.html`, and `/group-scalability-test.html`.

## Live test checklist

- Register Ahmed and Sara separately. Log in as both in separate browser profiles or devices.
- On Ahmed: choose WebSocket, click **+**, search Sara, select Sara, and send a message. On Sara: choose HTTP+SSE; the same message should appear automatically.
- From Sara, reply. On Ahmed, the WebSocket side should show the message immediately.
- Create a group containing both users; exchange messages, verify sender names above group bubbles.
- Disconnect Sara's phone, send messages from Ahmed, reconnect Sara and verify the missing messages load without manual refresh.
- Switch modes via the double-arrow icon; check that all saved messages and groups are still present.
- Refresh the page and verify no conversation is automatically selected, but all conversations remain in the left list.

## Caveats

- Live SQL Server tests need to run on your actual Windows laptop; static/browser-simulated tests do not verify your database credentials, local firewall, or phone connectivity.
- Private conversation creation is triggered by **the first private message**. A not-yet-messaged user appears as a local draft chat and becomes persisted once that first message is saved.
- The directory returns at most 40 matches per query; this is sufficient for a class team but is not a paginated large-scale directory.
- Group `GET /api/groups/sync` currently returns all messages after a cursor without paging. Very large histories may need a future server-side page limit.
- Offline SSE uses the browser's automatic EventSource reconnection; WebSocket reconnects with exponential backoff. Both then fetch missed messages from the database.
- Browser-side message timestamps are rendered with the viewing device's local timezone; SQL Server remains the source of the saved time.
- Use HTTPS, secure cookies, and properly validated database certificates before exposing any real chat application on the public Internet; this project is designed for the same local Wi-Fi network.
