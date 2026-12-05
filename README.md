# CSEN 503 — Student 1: Javalin Migration + `/ws` (Steps 1 and 2)

This folder is the **edited version of the existing Student 1 Phase 1 foundation**, not a new unrelated app. It preserves the shared model, services, repository and other students' handoff documents, while replacing the Java built-in `HttpServer` with **Javalin 7.3.0** and adding a WebSocket echo endpoint.

## What was changed

- **`pom.xml` (NEW):** Maven configuration; downloads Javalin 7.3.0 and its dependencies automatically.
- **`src/csen503/Main.java` (UPDATED):** Creates a Javalin server, registers HTTP and WebSocket handlers, and listens on `0.0.0.0:8080` (or an optional port).
- **`src/csen503/http/HttpApi.java` (UPDATED):** Same old frontend routes, now written using Javalin's `Context` rather than `HttpExchange`.
- **`src/csen503/websocket/WebSocketHandler.java` (NEW):** Adds `/ws`; logs on connect/message/disconnect; sends an echo response to the same client.
- **`frontend/ws-test.html` (NEW):** Standalone browser test page for `/ws`.
- **`run.bat`, `run.sh`, `test-architecture.bat` (UPDATED):** Use Maven, not `javac` alone.
- **`docs/STUDENT2_JAVALIN_HANDOFF.md` (NEW):** Where Student 2 adds HTTP+SSE.
- **`.gitignore` (UPDATED):** Excludes Maven's `target/` directory.

**Unchanged:** `ChatMessage`, `ChatService`, `ChatOperations`, `GroupChatService`, `PendingGroupChatService`, `MessageRepository`, `InMemoryMessageRepository`, `ArchitectureSelfTest`, main chat frontend (`index.html`, `app.js`, `style.css`), Student 3 handoff, and Student 4 Python API contract.

## Requirements (NEW)

1. **JDK 17 or newer**: test with `java -version` and `javac -version`.
2. **Apache Maven** installed and on PATH: test with `mvn -version`.
3. Internet access for the FIRST Maven run to download Javalin/Jetty libraries. Later runs can use Maven's local cache.

Download Maven from https://maven.apache.org/download.cgi or install with Windows `winget install Apache.Maven` if available. If installing Maven manually, add its `bin` folder to Windows PATH and reopen VS Code.

## Running on Windows (PowerShell)

From the project ROOT (where `pom.xml` is located):

```powershell
.\run.bat
```

Equivalent manual Maven command:

```powershell
mvn compile exec:java -Dexec.mainClass=csen503.Main
```

Use a different port (if 8080 is occupied):

```powershell
.\run.bat 8090
```

Keep the Java process running. Press Ctrl+C to stop.

## Tests you should perform

### A. Existing HTTP functionality (must still work)

Open `http://localhost:8080/hello`: it should display **Hello from Java!**.

Open `http://localhost:8080/`: the original Campus Chat webpage should appear. Send a message and use another browser tab to verify HTTP polling still works.

Under the hood:
- `POST /api/messages` accepts form data `sender=Student+A&text=Hello`, returns HTTP 201 with `{"saved":true,"id":1}`.
- `GET /api/messages` returns `{ "messages": [...] }`.

### B. NEW WebSocket endpoint

Open **http://localhost:8080/ws-test.html**.

1. The page should say **Connected** and log `Connected to /ws`.
2. It should also display `Java → Connected to Java WebSocket server!`.
3. Type `Hello` and press **Send over WebSocket**.
4. Expect `You → Hello`, then **`Java → Server received: Hello`**.
5. Open this page in a second browser tab. Both tabs should establish their own connection and receive their own echo responses.

Or test in the browser DevTools Console on the same host:

```javascript
const ws = new WebSocket(`ws://${location.host}/ws`);
ws.onmessage = e => console.log('Java says:', e.data);
ws.onopen = () => ws.send('Hello');
```

### C. Existing architecture test

Run `./test-architecture.bat` from PowerShell. Expect:

```
PASS: saving, reading, and group service interface
```

## Important limitations

**This update implements ONLY Student 1's next steps 1 and 2:** migrate to a WebSocket-capable framework, and create `/ws` with connection handlers and an echo reply.

- `/ws` does **not** yet send messages to other users, save messages in `ChatService`, or keep a multi-user connection map.
- The original chat webpage **still uses HTTP POST + 1.2-second GET polling**. It does not use WebSocket yet.
- SQLite/Python, real users/login, private/group routing, SSE, offline sync and persistent history remain future tasks.
- The project is an educational LAN demo, **not secure for public deployment**. Only use on a trusted network; add authenticated identity and origin checks before production use.

## Team ownership

| Folder/file | Owner |
| --- | --- |
| `Main.java` | Student 1 coordinates startup and routing |
| `websocket/WebSocketHandler.java` | Student 1 |
| `http/HttpApi.java` | Shared HTTP adapter; Student 2 extends via separate HTTP+SSE class |
| `service/ChatService.java`, `ChatOperations.java` | Student 1; shared contract for Students 2+3 |
| `service/GroupChatService.java` | Student 3's future implementation |
| `repository/MessageRepository.java` | Shared contract for Python integration |
| `model/ChatMessage.java` | Shared, agree before changing |
| `python-service/` (future) | Student 4 |
| `frontend/` | AI-generated UI + Student 3 integration |

## Putting this update into your existing GitHub branch

**Do not run `git init` again.** Extract the ZIP and copy the *contents* of this folder into your existing cloned repository (keeping its `.git` folder).

From your cloned repository:

```powershell
git switch student1-server
git status
```

Make sure you have no uncommitted changes, then copy/overwrite `src/`, `frontend/`, `docs/`, `run.bat`, `run.sh`, `test-architecture.bat`, `.gitignore`, `README.md` and the new `pom.xml` from this ZIP into the repository root. **Never copy or replace `.git`.** If your teammates added changes to these paths, review the diff before overwriting.

Then:

```powershell
git status
git diff
git add .
git commit -m "Student 1: Migrate HTTP server to Javalin and add WebSocket echo"
git push -u origin student1-server
```

Create a pull request with `base: main` and `compare: student1-server`. Review and merge. Students 2, 3, and 4 can then update from `main`.

## Developer reference

- Javalin official documentation: https://javalin.io/documentation
- Javalin Maven dependency: https://javalin.io/download
- Javalin 7 migration guide: https://javalin.io/migration-guide-javalin-6-to-7
