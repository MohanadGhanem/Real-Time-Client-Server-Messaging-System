package csen503.auth;

import java.util.concurrent.atomic.AtomicInteger;

/** Local JDK-only checks; does not require SQL Server or Maven. */
public final class AuthContractSelfTest {
    public static void main(String[] args) {
        check("a".equals(SessionCookie.tokenFrom("x=1; csen503_session=a; z=2")));
        check(SessionCookie.tokenFrom(null) == null);
        check(SessionCookie.create("a", false).contains("HttpOnly; SameSite=Lax"));
        check(!SessionCookie.create("a", false).contains("Max-Age"));
        check(AuthenticatedRequest.sameOrigin("http://localhost:8080", "localhost:8080"));
        check(!AuthenticatedRequest.sameOrigin("https://evil.example", "localhost:8080"));
        check(!AuthenticatedRequest.sameOrigin("javascript://localhost:8080", "localhost:8080"));
        check(!AuthenticatedRequest.sameOrigin("https://localhost:8080/path", "localhost:8080"));
        AtomicInteger closed = new AtomicInteger();
        AuthenticationService fake = new AuthenticationService() {
            public AuthenticatedUser register(String a, String b, String c) { throw new UnsupportedOperationException(); }
            public String login(String a, String b) { throw new UnsupportedOperationException(); }
            public AuthenticatedUser requireUser(String token) {
                if (!"live".equals(token)) throw new AuthException(AuthException.Reason.UNAUTHENTICATED, "expired");
                return new AuthenticatedUser(2L, "sara", "Sara");
            }
            public void logout(String token) { }
        };
        LiveSessionRegistry sessions = new LiveSessionRegistry(fake);
        Runnable close = closed::incrementAndGet;
        sessions.register(2, "expired", close);
        sessions.ensureActiveForUser(2);
        check(closed.get() == 1);
        sessions.register(2, "live", close);
        sessions.ensureActiveForUser(2);
        check(closed.get() == 1);
        sessions.revoke("live");
        check(closed.get() == 2);
        System.out.println("Auth contract checks passed (cookies, origins, session revocation)");
    }
    private static void check(boolean condition) { if (!condition) throw new AssertionError(); }
}
