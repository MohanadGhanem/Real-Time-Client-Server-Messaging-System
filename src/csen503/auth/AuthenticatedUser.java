package csen503.auth;

/** A verified user. Only public fields: never a password or token. */
public record AuthenticatedUser(long userId, String username, String displayName) { }