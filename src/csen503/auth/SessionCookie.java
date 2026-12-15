package csen503.auth;

/** The temporary session cookie. No Max-Age or Expires, so the browser drops it when it closes. */
public final class SessionCookie {
    public static final String NAME = "csen503_session";

    private SessionCookie() { }

    /** Reads the session token from a raw Cookie request header, or returns null. */
    public static String tokenFrom(String cookieHeader) {
        if (cookieHeader == null) {
            return null;
        }
        for (String part : cookieHeader.split(";")) {
            String[] pair = part.trim().split("=", 2);
            if (pair.length == 2 && pair[0].equals(NAME) && !pair[1].isEmpty()) {
                return pair[1];
            }
        }
        return null;
    }

    /** Value for the Set-Cookie header after login. */
    public static String create(String token, boolean secure) {
        return NAME + "=" + token + "; Path=/; HttpOnly; SameSite=Lax" + (secure ? "; Secure" : "");
    }

    /** Value for the Set-Cookie header after logout: tells the browser to delete the cookie. */
    public static String clear(boolean secure) {
        return NAME + "=; Path=/; Max-Age=0; HttpOnly; SameSite=Lax" + (secure ? "; Secure" : "");
    }
}