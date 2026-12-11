package com.peoplebase.api.auth.security;

public final class AuthenticationThrottleException extends RuntimeException {
    private final boolean unavailable;
    private final long retryAfterSeconds;

    private AuthenticationThrottleException(boolean unavailable, long retryAfterSeconds) {
        super(unavailable ? "Authentication is temporarily unavailable. Try again later."
                : "Too many requests. Try again later.");
        this.unavailable = unavailable;
        this.retryAfterSeconds = retryAfterSeconds;
    }

    public static AuthenticationThrottleException unavailable() { return new AuthenticationThrottleException(true, 0); }
    public static AuthenticationThrottleException limited(long nanos) {
        return new AuthenticationThrottleException(false, Math.max(1, (nanos + 999_999_999L) / 1_000_000_000L));
    }
    public boolean isUnavailable() { return unavailable; }
    public long retryAfterSeconds() { return retryAfterSeconds; }
}
