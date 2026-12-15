package csen503.auth;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Closes active WS/SSE connections on logout, and checks sessions before live delivery. */
public final class LiveSessionRegistry {
    private final AuthenticationService authentication;
    private final Map<String, Set<Runnable>> closersByToken = new ConcurrentHashMap<>();
    private final Map<Long, Set<String>> tokensByUser = new ConcurrentHashMap<>();

    public LiveSessionRegistry(AuthenticationService authentication) {
        this.authentication = authentication;
    }

    public void register(long userId, String token, Runnable close) {
        closersByToken.computeIfAbsent(token, ignored -> ConcurrentHashMap.newKeySet()).add(close);
        tokensByUser.computeIfAbsent(userId, ignored -> ConcurrentHashMap.newKeySet()).add(token);
    }

    public void unregister(long userId, String token, Runnable close) {
        if (token == null || close == null) return;
        Set<Runnable> closers = closersByToken.get(token);
        if (closers != null) {
            closers.remove(close);
            if (closers.isEmpty()) {
                closersByToken.remove(token, closers);
                Set<String> tokens = tokensByUser.get(userId);
                if (tokens != null) {
                    tokens.remove(token);
                    if (tokens.isEmpty()) tokensByUser.remove(userId, tokens);
                }
            }
        }
    }

    public void revoke(String token) {
        if (token == null) return;
        Set<Runnable> closers = closersByToken.remove(token);
        if (closers == null) return;
        for (Set<String> tokens : tokensByUser.values()) tokens.remove(token);
        for (Runnable close : closers) {
            try { close.run(); }
            catch (RuntimeException error) { System.err.println("[Session] Could not close client: " + error); }
        }
    }

    /** Used before sending messages: expired sessions must not receive private data. */
    public void ensureActiveForUser(long userId) {
        Set<String> tokens = tokensByUser.get(userId);
        if (tokens == null) return;
        for (String token : Set.copyOf(tokens)) {
            try { authentication.requireUser(token); }
            catch (AuthException invalid) { revoke(token); }
            catch (RuntimeException databaseFailure) {
                // Fail closed on an outage: never deliver private data with unverified identity.
                revoke(token);
                System.err.println("[Session] Authentication validation unavailable: " + databaseFailure);
            }
        }
    }
}
