package csen503.http;

import csen503.auth.AuthException;
import csen503.auth.AuthenticatedRequest;
import csen503.auth.AuthenticatedUser;
import csen503.auth.AuthenticationService;
import csen503.repository.sqlserver.Database;
import io.javalin.config.JavalinConfig;
import io.javalin.http.Context;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Locale;
import csen503.websocket.MessageEventJson;

/** Authenticated directory for choosing chat recipients and group members.
 * Returns only public display fields, never credentials or session data. */
public final class UserDirectoryHttpApi {
    private final AuthenticationService auth;

    public UserDirectoryHttpApi(AuthenticationService auth) { this.auth = auth; }

    public void register(JavalinConfig config) {
        config.routes.get("/api/users", this::search);
    }

    private void search(Context ctx) {
        ctx.header("Cache-Control", "no-store");
        ctx.header("X-Content-Type-Options", "nosniff");
        AuthenticatedUser caller;
        try {
            caller = AuthenticatedRequest.require(auth, ctx.header("Cookie"));
        } catch (AuthException e) {
            ctx.status(401).contentType("application/json").result("{\"error\":\"Login required\"}");
            return;
        } catch (RuntimeException e) {
            ctx.status(503).contentType("application/json").result("{\"error\":\"Authentication unavailable\"}");
            return;
        }
        String query = ctx.queryParam("q");
        query = query == null ? "" : query.strip().toLowerCase(Locale.ROOT);
        if (query.length() > 64) {
            ctx.status(400).contentType("application/json").result("{\"error\":\"Search too long\"}");
            return;
        }
        String sql = "SELECT TOP (40) user_id, username, display_name FROM dbo.users "
                   + "WHERE user_id <> ? AND (LOWER(username) LIKE ? OR LOWER(display_name) LIKE ?) "
                   + "ORDER BY display_name, username, user_id";
        try (Connection connection = Database.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, caller.userId());
            // Escape LIKE wildcards so typed %/_/[ are treated as plain search text.
            String pattern = "%" + query.replace("[", "[[]").replace("%", "[%]").replace("_", "[_]") + "%";
            statement.setString(2, pattern);
            statement.setString(3, pattern);
            StringBuilder out = new StringBuilder("{\"users\":[");
            try (ResultSet rows = statement.executeQuery()) {
                boolean first = true;
                while (rows.next()) {
                    if (!first) out.append(',');
                    first = false;
                    out.append("{\"userId\":").append(rows.getLong("user_id"))
                       .append(",\"username\":").append(MessageEventJson.jsonString(rows.getString("username")))
                       .append(",\"displayName\":").append(MessageEventJson.jsonString(rows.getString("display_name")))
                       .append('}');
                }
            }
            ctx.status(200).contentType("application/json; charset=UTF-8")
               .result(out.append("]}").toString());
        } catch (SQLException e) {
            System.err.println("[User directory] Database error: " + e);
            ctx.status(500).contentType("application/json").result("{\"error\":\"Directory unavailable\"}");
        }
    }
}
