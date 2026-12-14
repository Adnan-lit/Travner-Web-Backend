package org.adnan.travner.config;

/**
 * Abstraction for rate limiting so callers do not depend on the in-memory
 * implementation and web slices can substitute a mock.
 */
public interface RateLimiter {

    boolean isAllowed(String key, int maxRequests, int windowMinutes);

    RateLimitDecision allow(String key, int maxRequests, int windowMinutes);

    boolean isApiAllowed(String key);

    RateLimitDecision allowApi(String key);

    boolean isChatAllowed(String key);

    RateLimitDecision allowChat(String key);

    boolean isLoginAllowed(String key);

    RateLimitDecision allowLogin(String key);

    RateLimitDecision allowRefresh(String key);

    boolean isUploadAllowed(String key);

    RateLimitDecision allowUpload(String key);

    RateLimitDecision allowAi(String key);

    /** AI requests one caller may make per day; checked after {@link #allowAi}. */
    RateLimitDecision allowAiDaily(String key);

    /**
     * Seconds until this account accepts password attempts again, or 0 when it
     * is not locked. Counts failures per username, so it holds even when the
     * client IP cannot be trusted.
     */
    long loginLockoutSeconds(String username);

    /** Count one failed password attempt for this username. */
    void recordLoginFailure(String username);

    /** Forget earlier failures after a successful login. */
    void clearLoginFailures(String username);
}
