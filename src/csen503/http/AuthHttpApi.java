package csen503.http;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import csen503.auth.AuthException;
import csen503.auth.LiveSessionRegistry;
import csen503.auth.AuthenticatedUser;
import csen503.auth.AuthenticationService;
import csen503.auth.SessionCookie;
import io.javalin.config.JavalinConfig;
import io.javalin.http.Context;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** Register, login, me and logout, using a temporary session cookie. */
public final class AuthHttpApi {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final AuthenticationService auth;
    private final boolean secureCookie;
    private final LiveSessionRegistry liveSessions;

    /** Local HTTP demo: the cookie is not marked Secure. */
    public AuthHttpApi(AuthenticationService auth) {
        this(auth, false, null);
    }

    /** Pass true when the server is reached over HTTPS. */
    public AuthHttpApi(AuthenticationService auth, boolean secureCookie) {
        this(auth, secureCookie, null);
    }

    public AuthHttpApi(AuthenticationService auth, boolean secureCookie, LiveSessionRegistry liveSessions) {
        this.auth = auth;
        this.secureCookie = secureCookie;
        this.liveSessions = liveSessions;
    }

    public void register(JavalinConfig config) {
        config.routes.post("/api/auth/register", this::handleRegister);
        config.routes.post("/api/auth/login", this::handleLogin);
        config.routes.get("/api/auth/me", this::handleMe);
        config.routes.post("/api/auth/logout", this::handleLogout);
    }

    private void handleRegister(Context ctx) {
        if (!sameOrigin(ctx)) {
            error(ctx, 403, "Cross-origin request rejected");
            return;
        }
        JsonNode body = readJsonBody(ctx);
        if (body == null) {
            return;
        }
        try {
            AuthenticatedUser user = auth.register(
                    text(body, "username"), text(body, "displayName"), text(body, "password"));
            json(ctx, 201, userBody(user));
        } catch (AuthException e) {
            error(ctx, e.reason().httpStatus(), e.getMessage());
        } catch (RuntimeException e) {
            serverError(ctx, e);
        }
    }

    private void handleLogin(Context ctx) {
        if (!sameOrigin(ctx)) {
            error(ctx, 403, "Cross-origin request rejected");
            return;
        }
        JsonNode body = readJsonBody(ctx);
        if (body == null) {
            return;
        }
        try {
            String token = auth.login(text(body, "username"), text(body, "password"));
            AuthenticatedUser user = auth.requireUser(token);
            ctx.header("Set-Cookie", SessionCookie.create(token, secureCookie));
            json(ctx, 200, userBody(user));
        } catch (AuthException e) {
            error(ctx, e.reason().httpStatus(), e.getMessage());
        } catch (RuntimeException e) {
            serverError(ctx, e);
        }
    }

    private void handleMe(Context ctx) {
        try {
            AuthenticatedUser user = auth.requireUser(SessionCookie.tokenFrom(ctx.header("Cookie")));
            json(ctx, 200, userBody(user));
        } catch (AuthException e) {
            error(ctx, e.reason().httpStatus(), e.getMessage());
        } catch (RuntimeException e) {
            serverError(ctx, e);
        }
    }

    private void handleLogout(Context ctx) {
        if (!sameOrigin(ctx)) {
            error(ctx, 403, "Cross-origin request rejected");
            return;
        }
        try {
            String token = SessionCookie.tokenFrom(ctx.header("Cookie"));
            auth.logout(token);
            if (liveSessions != null) liveSessions.revoke(token);
        } catch (RuntimeException e) {
            serverError(ctx, e);
            return;
        }
        ctx.header("Cache-Control", "no-store");
        ctx.header("Set-Cookie", SessionCookie.clear(secureCookie));
        ctx.status(204);
    }

    // ---------- helpers ----------

    /** Returns the parsed JSON body, or null after answering the request with an error. */
    private static JsonNode readJsonBody(Context ctx) {
        String type = ctx.header("Content-Type");
        if (type == null || !type.toLowerCase(Locale.ROOT).startsWith("application/json")) {
            error(ctx, 415, "Expected application/json");
            return null;
        }
        String raw = ctx.body();
        if (raw.getBytes(StandardCharsets.UTF_8).length > 4096) {
            error(ctx, 413, "Request too large");
            return null;
        }
        try {
            JsonNode node = MAPPER.readTree(raw);
            if (node == null || !node.isObject()) {
                error(ctx, 400, "Expected a JSON object");
                return null;
            }
            return node;
        } catch (JsonProcessingException e) {
            error(ctx, 400, "Invalid JSON");
            return null;
        }
    }

    private static String text(JsonNode body, String field) {
        JsonNode node = body.get(field);
        return (node != null && node.isTextual()) ? node.asText() : null;
    }

    /** Rejects browser requests that come from another site. */
    private static boolean sameOrigin(Context ctx) {
        String origin = ctx.header("Origin");
        if (origin == null || origin.isBlank()) {
            return true;
        }
        String host = ctx.header("Host");
        try {
            return host != null && host.equalsIgnoreCase(URI.create(origin).getAuthority());
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static Map<String, Object> userBody(AuthenticatedUser user) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("userId", user.userId());
        fields.put("username", user.username());
        fields.put("displayName", user.displayName());
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("user", fields);
        return body;
    }

    private static void error(Context ctx, int status, String message) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("error", message);
        json(ctx, status, body);
    }

    private static void serverError(Context ctx, RuntimeException e) {
        System.err.println("[Auth HTTP] Error: " + e);   // never log passwords or tokens
        error(ctx, 500, "Server error");
    }

    private static void json(Context ctx, int status, Object body) {
        ctx.header("Cache-Control", "no-store");
        ctx.status(status).contentType("application/json; charset=UTF-8");
        try {
            ctx.result(MAPPER.writeValueAsString(body));
        } catch (JsonProcessingException e) {
            ctx.status(500).result("Server error");
        }
    }
}
