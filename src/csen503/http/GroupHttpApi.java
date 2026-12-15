package csen503.http;

import io.javalin.config.JavalinConfig;
import csen503.auth.AuthException;
import csen503.auth.AuthenticatedUser;
import csen503.auth.AuthenticatedRequest;
import csen503.auth.AuthenticationService;
import io.javalin.http.Context;
import csen503.monitoring.ServerMetrics;

public final class GroupHttpApi {

    private final GroupApiHandler handler;
    private final ServerMetrics metrics;
    private final AuthenticationService auth;

    public GroupHttpApi(GroupApiHandler handler) {
        this(handler, null);
    }

    public GroupHttpApi(
            GroupApiHandler handler,
            ServerMetrics metrics) {

        this(handler, metrics, null);
    }

    public GroupHttpApi(GroupApiHandler handler, ServerMetrics metrics,
                        AuthenticationService auth) {
        this.handler = handler;
        this.metrics = metrics;
        this.auth = auth;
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

        if (auth != null && method.equals("POST") &&
                !AuthenticatedRequest.sameOrigin(ctx.header("Origin"), ctx.header("Host"))) {
            ctx.status(403).result("Cross-origin request rejected");
            return;
        }
        AuthenticatedUser user = null;
        try {
            if (auth != null) user = AuthenticatedRequest.require(auth, ctx.header("Cookie"));
        } catch (AuthException invalid) {
            ctx.status(401).result("Login required");
            return;
        } catch (RuntimeException unavailable) {
            ctx.status(503).result("Authentication unavailable");
            return;
        }

        String body = method.equals("POST") ? ctx.body() : "";

        GroupApiHandler.Response r = handler.handle(
                method, ctx.path(), ctx.queryString(), ctx.header("Content-Type"), body,
                user == null ? null : user.userId(),
                user == null ? null : user.displayName());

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