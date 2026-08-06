package org.anarchyhub.connect.core.http;

import java.net.http.HttpHeaders;
import java.time.Duration;
import java.time.Instant;
import java.util.OptionalLong;

/**
 * Snapshot of the quota headers AnarchyHub attaches to every authenticated response.
 *
 * <p>The API documents {@code X-RateLimit-Limit}, {@code X-RateLimit-Remaining} and
 * {@code X-RateLimit-Window} on every response and {@code Retry-After} only once the
 * budget is spent. Headers are advisory: a transport failure produces no headers at all,
 * which is why every field is allowed to be absent rather than defaulted to zero. A
 * remaining count of zero is meaningfully different from "we never saw a header".
 */
public record RateLimitInfo(int limit, int remaining, int windowSeconds, Integer retryAfterSeconds,
                            Instant observedAt) {

    /** Used before any request has been made, and for failures that never reached the server. */
    public static final RateLimitInfo UNKNOWN = new RateLimitInfo(-1, -1, -1, null, Instant.EPOCH);

    public boolean known() {
        return limit >= 0 && remaining >= 0;
    }

    public boolean exhausted() {
        return known() && remaining <= 0;
    }

    /**
     * How long a caller should wait before retrying, or {@link Duration#ZERO} when nothing
     * says otherwise. Counts down from when the header was observed so a value parked in a
     * cache does not keep reporting its original delay.
     */
    public Duration retryAfter() {
        if (retryAfterSeconds == null) {
            return Duration.ZERO;
        }
        Duration elapsed = Duration.between(observedAt, Instant.now());
        Duration remainingWait = Duration.ofSeconds(retryAfterSeconds).minus(elapsed);
        return remainingWait.isNegative() ? Duration.ZERO : remainingWait;
    }

    /** Fraction of the window still available, for the quota bar in Settings. 1.0 when unknown. */
    public float fractionRemaining() {
        if (!known() || limit == 0) {
            return 1.0f;
        }
        return Math.clamp(remaining / (float) limit, 0.0f, 1.0f);
    }

    public static RateLimitInfo from(HttpHeaders headers) {
        int limit = intHeader(headers, "X-RateLimit-Limit", -1);
        int remaining = intHeader(headers, "X-RateLimit-Remaining", -1);
        int window = intHeader(headers, "X-RateLimit-Window", -1);
        int retryAfter = intHeader(headers, "Retry-After", -1);
        return new RateLimitInfo(limit, remaining, window,
                retryAfter >= 0 ? retryAfter : null, Instant.now());
    }

    private static int intHeader(HttpHeaders headers, String name, int fallback) {
        OptionalLong value = headers.firstValueAsLong(name);
        if (value.isEmpty()) {
            return fallback;
        }
        long raw = value.getAsLong();
        return raw > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) raw;
    }

    @Override
    public String toString() {
        return known() ? remaining + " / " + limit : "unknown";
    }
}
