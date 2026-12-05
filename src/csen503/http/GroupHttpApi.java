package csen503.http;

import io.javalin.config.JavalinConfig;
import io.javalin.http.Context;

/**
 * Student 3: Javalin glue for the group / sync endpoints. Deliberately tiny:
 * it only copies the request into GroupApiHandler and writes back the answer,
 * using the same Javalin calls as HttpApi. Routes are registered inside
 * Javalin.create(config -> ...) like the other adapters (see Main).
 */
public final class GroupHttpApi {
    private final GroupApiHandler handler;

    public GroupHttpApi(GroupApiHandler handler) { this.handler = handler; }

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
            method, ctx.path(), ctx.queryString(), ctx.header("Content-Type"), body);
        ctx.header("Cache-Control", "no-store");
        ctx.header("X-Content-Type-Options", "nosniff");
        ctx.status(r.status()).contentType(r.contentType()).result(r.body());
    }
}
