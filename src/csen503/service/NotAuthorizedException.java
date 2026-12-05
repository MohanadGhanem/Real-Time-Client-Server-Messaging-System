package csen503.service;

/** The caller is not allowed to do this (not a member / not the admin). HTTP maps it to 403. */
public final class NotAuthorizedException extends RuntimeException {
    private static final long serialVersionUID = 1L;
    public NotAuthorizedException(String message) { super(message); }
}
