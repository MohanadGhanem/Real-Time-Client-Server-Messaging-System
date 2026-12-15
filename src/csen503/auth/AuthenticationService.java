package csen503.auth;

public interface AuthenticationService {
    AuthenticatedUser register(String username, String displayName, String password);
    String login(String username, String password);          // returns the raw session token
    AuthenticatedUser requireUser(String sessionToken);      // throws AuthException if invalid or expired
    void logout(String sessionToken);                        // revokes the session
}