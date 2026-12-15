package csen503.auth;

import at.favre.lib.crypto.bcrypt.BCrypt;
import csen503.repository.sqlserver.Database;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;
import java.util.regex.Pattern;

import static csen503.auth.AuthException.Reason.INVALID_CREDENTIALS;
import static csen503.auth.AuthException.Reason.INVALID_INPUT;
import static csen503.auth.AuthException.Reason.UNAUTHENTICATED;
import static csen503.auth.AuthException.Reason.USERNAME_TAKEN;

/** Accounts and temporary sessions stored in SQL Server. */
public class SqlServerAuthenticationService implements AuthenticationService {

    static final int IDLE_TIMEOUT_MINUTES = 30;
    static final int ABSOLUTE_LIFETIME_HOURS = 8;
    private static final int BCRYPT_COST = 12;
    private static final Pattern USERNAME = Pattern.compile("[a-z0-9_]{3,32}");
    private static final SecureRandom RANDOM = new SecureRandom();

    // Checked when the username does not exist, so a missing user takes as long as a wrong password.
    private static final String DUMMY_HASH =
            BCrypt.withDefaults().hashToString(BCRYPT_COST, "not-a-real-password".toCharArray());

    @Override
    public AuthenticatedUser register(String username, String displayName, String password) {
        String name = normalizeUsername(username);
        String display = displayName == null ? "" : displayName.trim();
        if (name == null) {
            throw invalid("Username must be 3-32 letters, digits or underscores");
        }
        if (display.isEmpty() || display.length() > 24) {
            throw invalid("Display name must be 1-24 characters");
        }
        checkPassword(password);

        String hash = BCrypt.withDefaults().hashToString(BCRYPT_COST, password.toCharArray());
        String sql = "INSERT INTO dbo.users (username, display_name, password_hash) "
                   + "OUTPUT inserted.user_id VALUES (?, ?, ?)";
        try (Connection conn = Database.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, name);
            ps.setString(2, display);
            ps.setString(3, hash);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return new AuthenticatedUser(rs.getLong(1), name, display);
            }
        } catch (SQLException e) {
            if (Database.isDuplicateKey(e)) {
                throw new AuthException(USERNAME_TAKEN, "Username already exists");
            }
            throw new IllegalStateException("Could not register the user", e);
        }
    }

    @Override
    public String login(String username, String password) {
        String name = normalizeUsername(username);
        if (name == null || password == null || password.isEmpty()
                || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw badCredentials();
        }
        try (Connection conn = Database.getConnection()) {
            long userId = -1;
            String storedHash = DUMMY_HASH;
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT user_id, password_hash FROM dbo.users WHERE username = ?")) {
                ps.setString(1, name);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        userId = rs.getLong(1);
                        storedHash = rs.getString(2);
                    }
                }
            }
            boolean passwordOk = BCrypt.verifyer()
                    .verify(password.toCharArray(), storedHash).verified;
            if (userId < 0 || !passwordOk) {
                throw badCredentials();     // same answer for wrong username and wrong password
            }

            String token = newToken();
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO dbo.sessions (user_id, token_hash, expires_at) "
                  + "VALUES (?, ?, DATEADD(HOUR, ?, SYSUTCDATETIME()))")) {
                ps.setLong(1, userId);
                ps.setString(2, sha256Hex(token));
                ps.setInt(3, ABSOLUTE_LIFETIME_HOURS);
                ps.executeUpdate();
            }
            return token;
        } catch (SQLException e) {
            throw new IllegalStateException("Could not log in", e);
        }
    }

    @Override
    public AuthenticatedUser requireUser(String sessionToken) {
        if (sessionToken == null || sessionToken.isBlank()) {
            throw unauthenticated();
        }
        // One statement: refresh "last seen" only if the session is still valid.
        String touch = "UPDATE dbo.sessions SET last_seen_at = SYSUTCDATETIME() "
                     + "OUTPUT inserted.user_id "
                     + "WHERE token_hash = ? AND revoked_at IS NULL "
                     + "AND expires_at > SYSUTCDATETIME() "
                     + "AND last_seen_at > DATEADD(MINUTE, ?, SYSUTCDATETIME())";
        try (Connection conn = Database.getConnection()) {
            long userId;
            try (PreparedStatement ps = conn.prepareStatement(touch)) {
                ps.setString(1, sha256Hex(sessionToken));
                ps.setInt(2, -IDLE_TIMEOUT_MINUTES);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        throw unauthenticated();
                    }
                    userId = rs.getLong(1);
                }
            }
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT username, display_name FROM dbo.users WHERE user_id = ?")) {
                ps.setLong(1, userId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        throw unauthenticated();
                    }
                    return new AuthenticatedUser(userId, rs.getString(1), rs.getString(2));
                }
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Could not check the session", e);
        }
    }

    @Override
    public void logout(String sessionToken) {
        if (sessionToken == null || sessionToken.isBlank()) {
            return;
        }
        try (Connection conn = Database.getConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "UPDATE dbo.sessions SET revoked_at = SYSUTCDATETIME() "
                   + "WHERE token_hash = ? AND revoked_at IS NULL")) {
            ps.setString(1, sha256Hex(sessionToken));
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("Could not log out", e);
        }
    }

    // ---------- helpers ----------

    private static String normalizeUsername(String username) {
        if (username == null) {
            return null;
        }
        String name = username.trim().toLowerCase(Locale.ROOT);
        return USERNAME.matcher(name).matches() ? name : null;
    }

    private static void checkPassword(String password) {
        if (password == null || password.length() < 6) {
            throw invalid("Password must be at least 6 characters");
        }
        if (password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw invalid("Password is too long");
        }
    }

    private static String newToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String sha256Hex(String token) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static AuthException invalid(String message) {
        return new AuthException(INVALID_INPUT, message);
    }

    private static AuthException badCredentials() {
        return new AuthException(INVALID_CREDENTIALS, "Invalid username or password");
    }

    private static AuthException unauthenticated() {
        return new AuthException(UNAUTHENTICATED, "Not logged in");
    }
}