# Linkline: Midnight Violet theme + ordered HTTP/SSE messaging

## Changes made

- Replaced the visual theme of the Linkline screens and metrics dashboard with the six requested purple-to-black shades:
  `#35005D`, `#2A0049`, `#1F0037`, `#150025`, `#0A0012`, `#000000`.
  White is used for readable text, and semi-transparent borders are used where needed.
- Added a **Metrics** link at the **top-right corner of the login/register page**. It opens the existing `/monitoring.html` dashboard.
- Fixed rapidly submitted **HTTP POST + SSE** messages being persisted in a different order from the sender's clicks:
  messages now use a FIFO HTTP request queue for each recipient/group in the current browser tab.
- Messages to different conversations can still proceed independently.
- If a POST fails, later messages to that same destination stay queued, instead of passing it. Use **Retry** on the failed bubble to resend with its existing `clientMessageId`; the queued messages then continue in order. Duplicate retry writes are prevented by the backend's idempotency mechanism.
- When a newly started private conversation gets its first saved message, any other queued draft messages remain displayed in the conversation.
- Preserved WebSocket, SSE receiving, SQL Server storage, group chats, reconnection, history and the existing benchmarks. No backend files or database schemas were changed.

## Installation (existing project recommended)

1. **Back up or commit your local edits first.**
2. Extract `Linkline_Purple_Ordering_Changed_Files.zip` to the folder containing `pom.xml` and `run.bat`.
3. Choose **Replace** when prompted for the existing files. The ZIP has `frontend/` and `tests/` paths and does not replace your Java server.
4. Restart your Java server with `./run.bat` (in PowerShell: `.\run.bat`).
5. Hard-refresh the site in the browser (`Ctrl+Shift+R` on Windows). On mobile, reload the tab; if necessary, close/reopen the tab to clear an old stylesheet.
6. Open `http://localhost:8080/`. The new login page has the Metrics link in the upper-right corner.
7. For your phone, use your laptop's current LAN IP: `http://<laptop-IP>:8080/`.

## Verification on two clients

1. Log in as separate users on your laptop and phone.
2. Choose **HTTP + SSE** for both clients, start a private chat, and quickly send numbered messages `1`, `2`, `3`, `4`, `5` from one client.
3. Both clients should display these messages in the same numeric order. Repeat in the opposite direction, and repeat with one WebSocket recipient and an SSE sender.
4. Try the same test in a group with multiple recipients.
5. Test a temporary network outage while sending. A failed message should show **Retry** and hold later messages for the same conversation until it is retried.

**Scope:** The ordering guarantee is for **rapid consecutive sends from one browser tab to the same destination**. Messages sent concurrently by *different devices* are globally ordered by the server's assigned message IDs, which reflect server processing order (not an agreed client wall-clock timeline). This is normal for a centralized chat server. The original high-load benchmark was not changed.

## Automated checks

From the project root with Node.js installed:

```powershell
node --test tests/linkline-message-order.test.js tests/linkline-frontend-contract.test.js
```

The test checks quick sends, group sending, retry blocking/resuming, independent conversations, the metrics link and the palette. Browser frontend contract and group-scalability regressions were also run here. Live multi-device SQL Server operation must be verified on your Windows machine.
