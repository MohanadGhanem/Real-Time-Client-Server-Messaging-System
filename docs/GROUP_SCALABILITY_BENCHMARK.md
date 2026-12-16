# Group Scalability Benchmark — Student 2 / CSEN 503

This is an **instrumented testing page**, not the final chat frontend. It uses the existing authenticated SQL Server-backed group messaging services and does **not** change their behavior.

## Open and prepare

1. Start SQL Server. Set your `CSEN503_DB_URL`, `CSEN503_DB_USER`, `CSEN503_DB_PASSWORD`, and `CSEN503_STORAGE=sqlserver` in PowerShell. Start `./run.bat` (Windows) from the repository root.
2. Open **http://localhost:8080/group-scalability-test.html** on the server laptop. For phones, use `http://LAPTOP_LAN_IP:8080/group-scalability-test.html` on the same Wi-Fi. Do **not** use `localhost` on phones.
3. Register four distinct SQL-backed test users (e.g. A, B, C, D) in `/ws-users-test.html`, if they do not already exist. Sign in to the benchmark page separately on each phone/browser profile. Ordinary tabs share cookies and cannot represent separate logged-in users.
4. Use the existing group API or `/ws-users-test.html` to create three test groups:
   - **2 connected clients:** A + B (one sender, one receiver)
   - **3 connected clients:** A + B + C (one sender, two receivers)
   - **4 connected clients:** A + B + C + D (one sender, three receivers)
   Group membership must equal the number of clients taking part. Keep exactly one test tab per recipient and close unrelated test clients. Each recipient should be a distinct user.

## Run a configuration

1. The sender opens the page, selects the group's name/ID, chooses **WebSocket** or **HTTP POST + SSE**, sets **Sender**, then presses **Generate run ID**. Copy the displayed run ID to all receivers (for example `run-1a2b3c4d5e6f7a`).
2. Each receiver chooses the same protocol/group/run ID, sets **Receiver**, and presses **Arm / connect**. Confirm each reports **Receiver armed** before sending anything.
3. Sender sets **20 messages** and **200 ms** interval (both are editable for other workloads), presses **Arm / connect**, and only then presses **Start 20-message sender**.
4. The page automatically sends 20 *distinct* `group.send` messages using the real authenticated app path. The message text has the form `GSCALE|<runId>|<sequence>|<total>|<estimatedServerSendMs>|<senderClockRttMs>` and the client message ID is stable and unique for each sequence.
5. Sender observes sent attempts and acknowledgments. Each recipient observes `chat.message` with a local receive timestamp and a server-clock-normalized **estimated** end-to-end latency. Wait five seconds after the last message to detect duplicates. Leave pages visible in the foreground to avoid throttled timers.
6. **On every device**, download **timestamped CSV** and **summary JSON**. Do not log out or navigate away until files have been saved. One receiver's successful count is **not** enough to prove that all group members received the messages.
7. Repeat each configuration **3 times**, with a fresh run ID, and optionally repeat under both protocols. Use the same message count, pacing, SQL Server, and Wi-Fi environment for all comparisons.

**Expected unique live recipient deliveries for 20 group messages:**

| Connected clients (including sender) | Expected per receiver | Expected group total |
| ---: | ---: | ---: |
| 2 | 20 | 20 |
| 3 | 20 | 40 |
| 4 | 20 | 60 |

The sender is **excluded** from live recipient fan-out. If any receiver is logged out, not a group member, disconnected, or joined the run late, it will not receive every live event; this test intentionally does not count catch-up sync messages.

## How the new page uses your existing APIs

| Purpose | Endpoint or event | Behavior |
| --- | --- | --- |
| Current session | `GET /api/auth/me` | Gets authenticated user ID from cookie. |
| Optional login | `POST /api/auth/login` | Same temporary HttpOnly session cookie as the application. |
| Group discovery | `GET /api/groups` | Returns the user's groups, IDs, conversation IDs, member IDs. |
| WebSocket connection | `/ws/user` | Authenticated cookie-based WebSocket. |
| WebSocket send | `{ "type":"group.send", "groupId":..., "clientMessageId":"...", "text":"..." }` | The normal Java group delivery and persistence service. |
| WebSocket receive | `{ "type":"chat.message", "message": {...} }` | Normal private/group envelope; test filters by group and run ID. |
| WebSocket sender ACK | `{ "type":"message.ack", "kind":"group", "message": {...} }` | Confirms SQL save and dispatch attempt; does not prove a recipient received it. |
| HTTP group send | `POST /api/groups/messages` with URL-encoded `groupId`, `clientMessageId`, `text` | Same group service as WebSocket, with real authentication. |
| SSE receive | `GET /events/user` + `chat.message` SSE event | The SSE data is the raw saved `ChatMessage` JSON (no outer `{type,message}`). |
| Estimated clock offset | `GET /api/benchmark/clock` | New read-only endpoint returning `{"serverEpochMs": ...}`. Picks the lowest-RTT sample of seven HTTP probes per device. |

The page serves `frontend/group-scalability-test.html` and `frontend/group-scalability-core.js` from `HttpApi.java`. No new database tables, logins, or background jobs are required.

## Exported fields and how to use them

For **each receiver**, preserve its CSV (`receive` / `duplicate` events) and JSON summary (`uniqueReceivedCount`, `duplicates`, `missingSequences`, `estimatedLatency`, `receiverBatchSpanMs`, `clockCalibration`). Sender exports `send` and `ack` or `http-ack` rows and summary (`sentCount`, `ackCount`, `sendFailures`). Use all receivers' unique counts to calculate delivery success:

`live delivery success % = SUM(unique received per receiver) / (messageCount * intended receiver count) * 100`

For the report, prepare a table with client count, run #, protocol, sent count, total expected deliveries, total unique received deliveries, duplicate events, errors, average estimated receiver latency, P95 estimated receiver latency, and per-receiver batch span. Use **only unique arrivals** when calculating latency; duplicate events count separately. Record device, browser, approximate Wi-Fi distance, server commit and storage mode. Retain raw files/screenshots in the repository `docs/performance-results/` **after reviewing them for account details and any private text**.

### Timing limitations (must be disclosed)

* Sender timestamps are taken immediately before handing each message to WebSocket or `fetch`. Receivers record browser receipt time. Different phones have different clocks, so both sides estimate offset by querying the server clock (7 samples, minimum RTT); **one-way latency is an approximation**, not a synchronized precision measurement. Mobile scheduling and RTT/2 asymmetry create uncertainty. Negative estimated latencies indicate poor calibration and should not be averaged; the raw value is still exported.
* The receiver's **first-to-last live delivery span** uses one device's local clock, so it can be compared without cross-device clock synchronization, but is **not** an end-to-end batch duration from the sender's first send.
* A sender's WebSocket `message.ack` or HTTP 201 response confirms server processing, **not** delivery to all group members. Count receiver receipts separately.
* This tool schedules the HTTP POST calls without awaiting prior responses (the same nominal pacing as WebSocket), unlike the older `performance-test.html`. This tests the **group workload** with controlled offered load, not the precise behavior of the older public protocol benchmark. It does not optimize or alter the application messaging implementation.
* Run the benchmark from the foreground on real separate devices. Sending rapidly may overload the database and cause late deliveries; wait and collect full receipts before declaring missing messages. A disconnected client must use `/api/groups/sync` for offline recovery, tested separately.

## Quick checks

```powershell
mvn clean compile
.\test-group-scalability.bat
```

The optional Node.js regression runner checks the browser helper functions (15 checks) and simulated multi-device sender/receiver workflows for both protocols (2 scenarios). Node.js must be installed to run these tests; the benchmark webpage itself needs no Node installation. Existing Java regression tests remain available via `test-groups.bat`, `test-user-routing.bat`, and `test-private-history.bat`. The new benchmark is intended to be validated in a live SQL Server Javalin session on the user's Windows machine.
