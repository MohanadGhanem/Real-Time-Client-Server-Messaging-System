package csen503.http;

import io.javalin.config.JavalinConfig;
import io.javalin.http.Context;
import csen503.monitoring.ServerMetrics;

public final class GroupHttpApi {

    private final GroupApiHandler handler;
    private final ServerMetrics metrics;

    public GroupHttpApi(GroupApiHandler handler) {
        this(handler, null);
    }

    public GroupHttpApi(
            GroupApiHandler handler,
            ServerMetrics metrics) {

        this.handler = handler;
        this.metrics = metrics;
    }

    public void register(JavalinConfig config) {

        config.routes.get("/api/groups", ctx -> run(ctx, "GET"));
        config.routes.post("/api/groups", ctx -> run(ctx, "POST"));
        config.routes.post("/api/groups/add", ctx -> run(ctx, "POST"));
        config.routes.post("/api/groups/remove", ctx -> run(ctx, "POST"));
        config.routes.post("/api/groups/messages", ctx -> run(ctx, "POST"));
        config.routes.get("/api/groups/sync", ctx -> run(ctx, "GET"));
    }

    private void run(Context ctx, String method) {

        String body = method.equals("POST") ? ctx.body() : "";

        GroupApiHandler.Response r = handler.handle(
                method,
                ctx.path(),
                ctx.queryString(),
                ctx.header("Content-Type"),
                body);

        // Student 2: count newly saved group HTTP messages.
        if (metrics != null
                && method.equals("POST")
                && ctx.path().equals("/api/groups/messages")
                && r.status() == 201) {

            metrics.recordHttpMessage();
        }

        ctx.header("Cache-Control", "no-store");
        ctx.header("X-Content-Type-Options", "nosniff");
        ctx.status(r.status())
           .contentType(r.contentType())
           .result(r.body());
    }
}