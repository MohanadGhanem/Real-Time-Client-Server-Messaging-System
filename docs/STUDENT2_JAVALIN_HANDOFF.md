# Student 2 handoff — HTTP POST + SSE in Javalin 7

The foundation is now **Javalin 7.3.0** (Maven) instead of Java's built-in `HttpServer`.

- `src/csen503/Main.java` starts ONE Javalin server on 8080.
- All HTTP and WebSocket routes are registered in `Javalin.create(config -> { ... })` **before** `.start(port)`.
- `src/csen503/http/HttpApi.java` currently owns compatibility endpoints `/hello`, `/api/messages` GET+POST, and static frontend resources.
- `src/csen503/websocket/WebSocketHandler.java` owns `/ws` for Student 1's echo testing.
- `ChatService` and `ChatOperations` are the common message-service interface. Do not create a second message storage list inside SSE.

## Your proposed future work

Implement a *new* class, e.g. `src/csen503/http/SseHandler.java`, with a method like `register(JavalinConfig config)`.

Javalin's documentation demonstrates this SSE pattern:

```java
config.routes.sse("/events", client -> {
    client.sendEvent("connected", "Hello, SSE");
    client.onClose(() -> System.out.println("SSE client disconnected"));
});
```

A complete implementation also needs authenticated user → SSE stream mapping and delivery from a shared chat service. Coordinate with Student 1 so HTTP and WebSocket messages share stored history.

**Don't implement SSE by creating another Java server on port 8080.** Add a route to the existing Javalin server. See https://javalin.io/documentation .
