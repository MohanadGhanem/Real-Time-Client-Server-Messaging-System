# Student 1 — Multi-client WebSocket milestone

## Responsibilities of this update

- `ConnectionManager.java`: tracks all *currently connected* WebSocket clients, keyed by session ID, not by nickname.
- `WebSocketHandler.java`: registers `/ws` event handlers with Javalin and uses the manager.
- `Main.java`: creates a shared `ConnectionManager` once at server startup and passes it to `WebSocketHandler`.
- `ChatService.java` and `MessageRepository.java`: **unchanged**, but now WebSocket saves messages through `ChatService` just like HTTP POST.

## Runtime walkthrough

1. Browser A loads `/ws-test.html`, sets name `Student A`, opens `ws://HOST:8080/ws?name=Student%20A`.
2. Javalin accepts the WebSocket; `onConnect` registers `ctx.sessionId()` with `ConnectionManager.add()` and sends `system.ready`.
3. Browser B similarly registers another session with name `Student B`.
4. Browser A sends plain text `Hello`.
5. Javalin calls `onMessage` *for A*. The handler finds A's nickname using its session ID.
6. `chat.sendDemoMessage("Student A", "Hello")` validates and saves it through `MessageRepository` and returns a `ChatMessage` with an ID and timestamp.
7. The handler serializes the `ChatMessage` as a `chat.message` JSON event and calls `connections.broadcast(...)`.
8. `ConnectionManager` loops over the active sessions and writes that JSON through *both A and B's* WebSockets.
9. Both browser windows display the chat event immediately.
10. When B closes its tab, Javalin calls `onClose`; `connections.remove(B's session ID)` removes B. A remains connected.

## How this differs from the old echo test

Before: `onMessage` executed `ctx.send(...)`, which replies only to the sender.

Now: `onMessage` calls `connections.broadcast(...)`, which sends to all connected clients. It also calls `ChatService` so the message gets saved. This is still a PUBLIC demo, not private recipient routing.

## Connections and users

A WebSocket **session ID identifies one connection**, not necessarily one logged-in user. The application will later add verified user IDs from Student 4's authentication system and a mapping of user IDs to one or more sessions.

## Interface for future work

- Student 1 will next implement authenticated private routing and use the Python-backed repository once Student 4's service is ready.
- Student 2 may add SSE beside `/ws`, but should route both protocols through `ChatService` and the same message storage.
- Student 3 owns group rules and offline catch-up logic. They should not edit `ConnectionManager` unless an interface extension is discussed.
- Do not treat the current `/ws?name=...` protocol as secure authentication. Never expose this demo to the public Internet.

## Debug checklist

- `mvn -version` works.
- `.\run.bat` starts Javalin on 8080.
- `/hello` and `/` still work.
- `/ws-test.html` opens in two tabs and both receive messages.
- `test-connections.bat` passes.
- Closing one tab does not close the other.

## Not implemented yet

- private-message recipients, groups, group membership checking
- duplicate prevention, offline/reconnect sync and automatic browser reconnection
- persistent SQLite storage, authentication, full feature integration
- HTTP+SSE live notification path
