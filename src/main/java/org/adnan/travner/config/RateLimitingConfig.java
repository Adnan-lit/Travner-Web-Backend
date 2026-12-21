package org.adnan.travner.config;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.stereotype.Component;

import com.github.benmanes.caffeine.cache.Expiry;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.TimeUnit;

/**
 * In-memory rate limiting with TTL eviction. Keys expire automatically so the
 * limiter remains bounded in local and single-node deployments.
 */
@Component
public class RateLimitingConfig implements RateLimiter {

    private final Clock clock;
    private final Cache<String, RateLimitEntry> rateLimitStore;

    public RateLimitingConfig() {
        this(Clock.systemUTC());
    }

    /** Test seam: the clock drives both the sliding window and cache expiry. */
    RateLimitingConfig(Clock clock) {
        this.clock = clock;
        this.rateLimitStore = Caffeine.newBuilder()
                .ticker(() -> TimeUnit.MILLISECONDS.toNanos(clock.millis()))
                .expireAfter(new RateLimitExpiry(clock))
                .maximumSize(20_000)
                .build();
    }

    /**
     * Check if request is within rate limit
     * Thread-safe implementation using synchronized blocks
     */
    @Override
    public boolean isAllowed(String key, int maxRequests, int windowMinutes) {
        return allow(key, maxRequests, windowMinutes).allowed();
    }

    @Override
    public RateLimitDecision allow(String key, int maxRequests, int windowMinutes) {
        Instant now = clock.instant();
        Duration window = Duration.ofMinutes(windowMinutes);
        Instant windowStart = now.minus(window);

        RateLimitEntry entry = rateLimitStore.get(key, unused -> new RateLimitEntry(now.plus(window)));
        RateLimitDecision decision;
        synchronized (entry) {
            entry.requests.removeIf(requestTime -> requestTime.isBefore(windowStart));

            if (entry.requests.size() < maxRequests) {
                entry.requests.add(now);
                entry.nextExpiryAt = now.plus(window);
                decision = RateLimitDecision.permit();
            } else {
                Instant oldestRetainedRequest = entry.requests.get(0);
                long retryAfterSeconds = Math.max(1, Duration.between(now, oldestRetainedRequest.plus(window)).toSeconds());
                entry.nextExpiryAt = oldestRetainedRequest.plus(window);
                decision = RateLimitDecision.rejected(retryAfterSeconds);
            }
        }
        // Caffeine only recomputes expiry on a write. Without this put the entry
        // kept the expiry computed at creation, so windows longer than that
        // (e.g. 10 uploads per hour) were forgotten after about a minute.
        rateLimitStore.asMap().replace(key, entry, entry);
        return decision;
    }

    /**
     * Get API rate limiting (100 requests per minute)
     */
    @Override
    public boolean isApiAllowed(String key) {
        return allowApi(key).allowed();
    }

    @Override
    public RateLimitDecision allowApi(String key) {
        return allow("api:" + key, 100, 1);
    }

    /**
     * Get chat rate limiting (60 messages per minute)
     */
    @Override
    public boolean isChatAllowed(String key) {
        return allowChat(key).allowed();
    }

    @Override
    public RateLimitDecision allowChat(String key) {
        return allow("chat:" + key, 60, 1);
    }

    /**
     * Get login rate limiting (5 attempts per minute)
     */
    @Override
    public boolean isLoginAllowed(String key) {
        return allowLogin(key).allowed();
    }

    @Override
    public RateLimitDecision allowLogin(String key) {
        return allow("login:" + key, 5, 1);
    }

    @Override
    public RateLimitDecision allowRefresh(String key) {
        return allow("refresh:" + key, 10, 1);
    }

    /**
     * Get upload rate limiting (10 uploads per hour)
     */
    @Override
    public boolean isUploadAllowed(String key) {
        return allowUpload(key).allowed();
    }

    @Override
    public RateLimitDecision allowUpload(String key) {
        return allow("upload:" + key, 10, 60);
    }

    /**
     * AI rate limiting (10 requests per minute); each call costs OpenRouter quota
     */
    @Override
    public RateLimitDecision allowAi(String key) {
        return allow("ai:" + key, 10, 1);
    }

    /** AI requests one caller may make per day: every call spends the shared OpenRouter quota. */
    static final int AI_DAILY_LIMIT = 30;

    @Override
    public RateLimitDecision allowAiDaily(String key) {
        return allow("ai-day:" + key, AI_DAILY_LIMIT, 24 * 60);
    }

    /** Failed passwords allowed per username before the account is paused. */
    static final int LOGIN_FAILURE_LIMIT = 10;
    /** How long failures are remembered, and so the longest pause. */
    static final int LOGIN_FAILURE_WINDOW_MINUTES = 15;
    /** Upper bound on remembered failures per username (memory guard). */
    private static final int LOGIN_FAILURE_CAP = 1_000;

    @Override
    public long loginLockoutSeconds(String username) {
        RateLimitEntry entry = rateLimitStore.getIfPresent(loginFailureKey(username));
        if (entry == null) {
            return 0;
        }
        Instant now = clock.instant();
        Duration window = Duration.ofMinutes(LOGIN_FAILURE_WINDOW_MINUTES);
        synchronized (entry) {
            entry.requests.removeIf(failureTime -> failureTime.isBefore(now.minus(window)));
            if (entry.requests.size() < LOGIN_FAILURE_LIMIT) {
                return 0;
            }
            // Unlocks when enough old failures age out to drop below the limit.
            Instant unlockAt = entry.requests.get(entry.requests.size() - LOGIN_FAILURE_LIMIT).plus(window);
            return Math.max(1, Duration.between(now, unlockAt).toSeconds());
        }
    }

    @Override
    public void recordLoginFailure(String username) {
        allow(loginFailureKey(username), LOGIN_FAILURE_CAP, LOGIN_FAILURE_WINDOW_MINUTES);
    }

    @Override
    public void clearLoginFailures(String username) {
        rateLimitStore.invalidate(loginFailureKey(username));
    }

    private static String loginFailureKey(String username) {
        String normalized = username == null ? "" : username.trim().toLowerCase(java.util.Locale.ROOT);
        return "login-fail:" + normalized;
    }

    /**
     * Simple rate limit entry
     */
    private static class RateLimitEntry {
        private final java.util.List<Instant> requests = new java.util.ArrayList<>();
        private Instant nextExpiryAt;

        private RateLimitEntry(Instant nextExpiryAt) {
            this.nextExpiryAt = nextExpiryAt;
        }
    }

    private static final class RateLimitExpiry implements Expiry<String, RateLimitEntry> {
        private final Clock clock;

        private RateLimitExpiry(Clock clock) {
            this.clock = clock;
        }

        @Override
        public long expireAfterCreate(String key, RateLimitEntry value, long currentTime) {
            return nanosUntil(value);
        }

        @Override
        public long expireAfterUpdate(String key, RateLimitEntry value, long currentTime, long currentDuration) {
            return nanosUntil(value);
        }

        @Override
        public long expireAfterRead(String key, RateLimitEntry value, long currentTime, long currentDuration) {
            return currentDuration;
        }

        private long nanosUntil(RateLimitEntry value) {
            long nanos = Duration.between(clock.instant(), value.nextExpiryAt).toNanos();
            return Math.max(TimeUnit.SECONDS.toNanos(1), nanos);
        }
    }
}
