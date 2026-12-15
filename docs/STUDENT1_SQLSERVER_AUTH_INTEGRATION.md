# Student 1 — SQL Server + authentication integration (15 December 2026)

This folder includes an integration of the Student 4 SQL Server repositories and temporary-cookie authentication into the Java/Javalin server. Work from a feature branch; do not overwrite another teammate's unfinished changes. **Do not claim that the SQL-backed implementation is tested until it has run against SQL Server on a real machine.**

## Integrated code / roles

- `src/csen503/repository/sqlserver/Database.java`: fixed capitalization of the public Java class filename; accepts SQL login credentials or a JDBC URL with integrated authentication.
- `DatabaseVerifier.java`: startup checks: connection, seven tables and required fields, two indexes, `PUBLIC` conversation with ID `1`. A bad SQL connection fails startup; it does not silently use temporary memory stores.
- `Main.java`: defaults to `SqlServerMessageRepository`, `SqlServerGroupMembershipStore`, `SqlServerPrivateConversationStore`, and Student 4's `SqlServerAuthenticationService`; registers `AuthHttpApi`. `CSEN503_STORAGE=memory` is an explicit, **insecure test mode only**.
- `WebSocketHandler`: `/ws/user` validates `csen503_session` on connection and before user messages; uses the validated user ID and display name, never query-supplied identity in SQL mode; checks WebSocket `Origin`.
- `PrivateHttpApi`, `GroupHttpApi`: verify cookies and use the verified user ID on private/group HTTP routes. GroupApiHandler retains its unauthenticated overload only for unit tests/memory demo mode.
- `SseHandler`: `/events/user` validates the same session cookie, ignoring `?userId` in SQL mode. The public `/events` demonstration remains unchanged.
- `LiveSessionRegistry`: logout closes the matching live WebSocket and SSE connections; checks session validity before delivering private/group messages. Sessions are also rechecked when WebSocket clients send a message.
- `frontend/ws-users-test.html`: simple registration/login/logout UI for four-phone demos; browser sends the temporary cookie automatically on HTTP, WS handshake, and SSE.
- Student 2 still owns final SSE performance metrics and public protocol demo; Student 1 has now added authenticated private conversation-list and paginated message-history APIs, documented in `docs/STUDENT3_FRONTEND_API_HANDOFF.md`. Student 3 still owns the **browser-side** history display, reconnect catch-up, and deduplication, which are not implemented here.

## Prerequisites

1. A running **Microsoft SQL Server Database Engine**. SQL Server Management Studio (SSMS) is just a GUI, not the database engine. Either install Express/Developer locally or connect to a trusted SQL Server instance run by Student 4 on the same LAN. If you don't have SQL Server, the true persistence tests cannot run.
2. JDK 17+ and Apache Maven available on `PATH`.
3. Create an empty `network` **development** database. In SSMS or `sqlcmd`, execute `CREATE DATABASE network;` (only if needed). Then apply `database/schema.sql` using a SQL client supporting `GO` batches; it includes `USE network;` and creates all seven tables. A JDBC query runner cannot execute `GO` without splitting batches first.
4. Configure a SQL Server login authorized for the development `network` database, or use a JDBC integrated-authentication URL with supported driver configuration. The local JDBC default expects `localhost:1433`; a named SQL Server Express instance may listen on a *different* TCP port.

### Windows PowerShell, from the repository root

```powershell
$env:CSEN503_DB_URL = "jdbc:sqlserver://localhost:1433;databaseName=network;encrypt=true;trustServerCertificate=true"
$env:CSEN503_DB_USER = "YOUR_SQL_LOGIN"
$env:CSEN503_DB_PASSWORD = "YOUR_SQL_PASSWORD"
$env:CSEN503_STORAGE = "sqlserver"
# Leave unset/false for the local plain-HTTP classroom demo. Use true when served through HTTPS:
# $env:CSEN503_COOKIE_SECURE = "true"

mvn clean compile
.\run.bat
```

Keep secrets in your local terminal/environment, never commit them to Git. `trustServerCertificate=true` and insecure cookies are local demo concessions; HTTPS with valid certificates is required for a real deployment. Don't expose the server to the public Internet.

If Java fails with `SQL Server connection/schema check failed`, verify SQL Server service, port/TCP settings, login permission, and `database/schema.sql`. If it complains about `PUBLIC` conversation ID 1, run against a **new empty** dev database; do not arbitrarily renumber existing conversation IDs.

### Tests that do not need SQL Server

```powershell
.\test-architecture.bat
.\test-connections.bat
.\test-groups.bat
.\test-user-routing.bat
.\test-private-history.bat
# JDK-only optional tests:
mkdir out -ErrorAction SilentlyContinue
javac -sourcepath src -d out src\csen503\auth\AuthContractSelfTest.java src\csen503\AuthenticatedGroupRouteSelfTest.java
java -cp out csen503.auth.AuthContractSelfTest
java -cp out csen503.AuthenticatedGroupRouteSelfTest
```

### Tests requiring a disposable development SQL database

Before testing, review `src/csen503/SqlServerIntegrationSelfTest.java` (it temporarily registers three users and cleans its own data). **Do not point this test at production or shared valuable data.**

```powershell
$env:CSEN503_SQL_TEST_CONFIRM = "development"
.\test-sqlserver.bat
```

The test checks registration, login, logout, stable private conversation IDs, idempotent messages and conflicts, authenticated private conversation discovery, authorized paginated private history, group creation/membership, non-member rejection, group sync, and data visibility from newly constructed SQL repository instances. It does **not** prove a full server process restart; perform that manually.

### Four-phone test on the same LAN

1. Start the Java server (bound to `0.0.0.0`) and allow only your trusted LAN through the firewall; use `http://<laptop-ip>:8080/ws-users-test.html` on each phone. Avoid opening the public router ports.
2. On each phone, **register and log in as a separate user**. Login does not persist as a Remember Me account; the HttpOnly session cookie is temporary, with server-enforced idle/absolute timeouts.
3. User A sends a private message to B over `/ws/user`: B receives; C/D do not. Retry the same `clientMessageId`: recipient receives no duplicate; sender gets duplicate acknowledgement.
4. User A creates a group with B/C, sends a group message: A gets acknowledgement, B/C receive it, D doesn't. Verify D cannot send to the group or read its sync history.
5. Send via HTTP `POST /api/private/messages` and check the recipient's WebSocket/SSE session. Verify requests without a login cookie get HTTP 401 and forgery using `userId=...` cannot change the sender.
6. Log out on one phone: verify that phone's WS/SSE user streams close and the expired session cannot send messages. Other users remain logged in.
7. Stop and restart Java **without resetting SQL Server**; the users, groups, memberships, and messages should still exist. Re-login and verify group sync after reconnect. Repeated message sends must not store duplicates.
8. Test a temporary SQL outage and restart, and confirm the server does not silently fall back to memory or acknowledge an unsaved message.

## Work still remaining (team)

- **Student 1:** run full Maven build and SQL integration test on Windows; fix issues found on the real SQL instance; perform the final 4-phone test and oral defense.
- **Student 2:** confirm SSE session-auth changes and run protocol comparison / monitoring tests using the new login flow.
- **Student 3:** finish browser-side automatic sync/reconnect and private-history rendering; verify group management and duplicate merging against SQL. Backend private-history authorization is now implemented.
- **Student 4:** verify and maintain the SQL schema and JDBC service on a live SQL Server; document credentials/setup (never put passwords into Git); support failed DB integration tests.

## Known limitations

The existing public chat demonstration remains **anonymous** and uses public conversation ID 1; it is not a private authenticated service. Local HTTP connections send session cookies without TLS: this is only suitable for an isolated classroom Wi-Fi development demo. Automatic client-side missed-message recovery and the final private-history browser UI are not in this change; authenticated private-history **backend endpoints are now included**, see `docs/STUDENT3_FRONTEND_API_HANDOFF.md`. A full dependency-resolved Maven build, live SQL Server test, LAN/phone test, and source control push must all be performed on a configured machine; none are established solely by this ZIP.
