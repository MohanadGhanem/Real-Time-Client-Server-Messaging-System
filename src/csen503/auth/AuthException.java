package csen503.auth;

/** Login problems, each with the HTTP status the endpoint should answer with. */
public class AuthException extends RuntimeException {

    public enum Reason {
        INVALID_INPUT(400), INVALID_CREDENTIALS(401), UNAUTHENTICATED(401), USERNAME_TAKEN(409);

        private final int httpStatus;
        Reason(int httpStatus) { this.httpStatus = httpStatus; }
        public int httpStatus() { return httpStatus; }
    }

    private final Reason reason;

    public AuthException(Reason reason, String message) {
        super(message);
        this.reason = reason;
    }

    public Reason reason() { return reason; }
}