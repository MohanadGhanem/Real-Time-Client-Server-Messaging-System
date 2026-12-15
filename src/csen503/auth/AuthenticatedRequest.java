package csen503.auth;

import java.net.URI;

/** Shared authorization helpers for HTTP, SSE and WebSocket handshakes. */
public final class AuthenticatedRequest {
    private AuthenticatedRequest() {}

    public static AuthenticatedUser require(AuthenticationService service, String rawCookieHeader) {
        if (service == null) throw new IllegalStateException("Authentication is not enabled");
        return service.requireUser(SessionCookie.tokenFrom(rawCookieHeader));
    }

    /** Cross-site browser requests must not use the session cookie for writes or WebSockets. */
    public static boolean sameOrigin(String origin, String host) {
        if (origin == null || origin.isBlank()) return true; // curl / non-browser clients
        if (host == null || host.isBlank()) return false;
        try {
            URI uri = URI.create(origin);
            return ("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                    && uri.getRawUserInfo() == null
                    && (uri.getRawPath() == null || uri.getRawPath().isEmpty())
                    && uri.getRawQuery() == null
                    && uri.getRawFragment() == null
                    && host.equalsIgnoreCase(uri.getRawAuthority());
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
