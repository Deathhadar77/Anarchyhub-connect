package org.anarchyhub.connect.core.http;

import java.util.Optional;
import java.util.function.Function;

/**
 * Outcome of one API call: either data or a classified failure, never an exception.
 *
 * <p>Calls run on a worker thread and are consumed on the Minecraft client thread, where a
 * thrown exception would take the game down with it. Making failure a value forces every
 * screen to decide what to draw when a call does not work.
 *
 * <p>Both arms carry the rate-limit snapshot, because the quota headers arrive on failures
 * too — including the 429 that reports the quota is gone.
 */
public sealed interface ApiResult<T> {

    RateLimitInfo rateLimit();

    record Success<T>(T data, RateLimitInfo rateLimit) implements ApiResult<T> {}

    record Failure<T>(ApiErrorKind kind, int status, String message,
                      RateLimitInfo rateLimit) implements ApiResult<T> {

        /** The scope named in a 403, when the server said which one was missing. */
        public Optional<String> missingScope() {
            if (kind != ApiErrorKind.FORBIDDEN || message == null) {
                return Optional.empty();
            }
            // "Token is missing the roster:read scope"
            int marker = message.indexOf("missing the ");
            if (marker < 0) {
                return Optional.empty();
            }
            String tail = message.substring(marker + "missing the ".length());
            int end = tail.indexOf(" scope");
            return end < 0 ? Optional.empty() : Optional.of(tail.substring(0, end).trim());
        }
    }

    default boolean ok() {
        return this instanceof Success<T>;
    }

    default Optional<T> value() {
        return this instanceof Success<T>(T data, RateLimitInfo ignored)
                ? Optional.ofNullable(data)
                : Optional.empty();
    }

    /** The failure arm, for callers that want to inspect it without a cast. */
    default Optional<Failure<T>> failure() {
        return this instanceof Failure<T> f ? Optional.of(f) : Optional.empty();
    }

    /** Message suitable for showing in the GUI. Empty on success. */
    default String errorMessage() {
        return this instanceof Failure<T> f && f.message() != null ? f.message() : "";
    }

    /** Transforms the payload, carrying a failure through untouched. */
    default <R> ApiResult<R> map(Function<T, R> mapper) {
        if (this instanceof Success<T>(T data, RateLimitInfo limit)) {
            return new Success<>(mapper.apply(data), limit);
        }
        Failure<T> f = (Failure<T>) this;
        return new Failure<>(f.kind(), f.status(), f.message(), f.rateLimit());
    }

    /** Re-types a failure for a different payload type. Throws if called on a success. */
    @SuppressWarnings("unchecked")
    static <A, B> ApiResult<B> carryFailure(ApiResult<A> source) {
        if (source instanceof Failure<A> f) {
            return new Failure<>(f.kind(), f.status(), f.message(), f.rateLimit());
        }
        throw new IllegalArgumentException("carryFailure called on a success");
    }

    static <T> ApiResult<T> success(T data, RateLimitInfo rateLimit) {
        return new Success<>(data, rateLimit);
    }

    static <T> ApiResult<T> failure(ApiErrorKind kind, int status, String message, RateLimitInfo rateLimit) {
        return new Failure<>(kind, status, message, rateLimit);
    }

    static <T> ApiResult<T> networkFailure(String message) {
        return new Failure<>(ApiErrorKind.NETWORK, 0, message, RateLimitInfo.UNKNOWN);
    }
}
