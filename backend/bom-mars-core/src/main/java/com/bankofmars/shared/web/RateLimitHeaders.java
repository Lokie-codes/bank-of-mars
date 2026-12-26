package com.bankofmars.shared.web;

import org.springframework.http.HttpHeaders;

/**
 * HTTP rate-limit and retry header constants and helpers matching the OpenAPI contract.
 */
public final class RateLimitHeaders {

    public static final String RETRY_AFTER = HttpHeaders.RETRY_AFTER;
    public static final String RATE_LIMIT_REMAINING = "X-RateLimit-Remaining";

    private RateLimitHeaders() {
    }

    /**
     * Sets {@code Retry-After} to a non-negative integer number of seconds.
     */
    public static void applyRetryAfter(HttpHeaders headers, int retryAfterSeconds) {
        headers.set(RETRY_AFTER, Integer.toString(Math.max(0, retryAfterSeconds)));
    }

    /**
     * Sets {@code X-RateLimit-Remaining} to a non-negative integer count.
     */
    public static void applyRateLimitRemaining(HttpHeaders headers, int remaining) {
        headers.set(RATE_LIMIT_REMAINING, Integer.toString(Math.max(0, remaining)));
    }

    /**
     * Builds {@link HttpHeaders} containing {@code Retry-After}.
     */
    public static HttpHeaders retryAfter(int retryAfterSeconds) {
        HttpHeaders headers = new HttpHeaders();
        applyRetryAfter(headers, retryAfterSeconds);
        return headers;
    }

    /**
     * Builds {@link HttpHeaders} containing {@code Retry-After} and {@code X-RateLimit-Remaining}.
     */
    public static HttpHeaders rateLimited(int retryAfterSeconds, int remaining) {
        HttpHeaders headers = retryAfter(retryAfterSeconds);
        applyRateLimitRemaining(headers, remaining);
        return headers;
    }
}
