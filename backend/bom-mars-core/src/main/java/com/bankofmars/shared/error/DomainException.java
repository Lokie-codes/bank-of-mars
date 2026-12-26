package com.bankofmars.shared.error;

import java.util.List;
import java.util.Objects;

/**
 * Base runtime exception for domain and application failures mapped to OpenAPI {@link ErrorResponse} envelopes.
 *
 * <p>The {@code message} must always be safe to expose to external API callers (never SQL, stack traces,
 * credentials, or internal host details). Any sensitive diagnostic context belongs in {@code cause}.
 */
public class DomainException extends RuntimeException {

    private final ErrorCode code;
    private final Integer retryAfterSeconds;
    private final List<ErrorDetail> details;

    public DomainException(ErrorCode code, String message) {
        this(code, message, null, null, null);
    }

    public DomainException(ErrorCode code, String message, Throwable cause) {
        this(code, message, null, null, cause);
    }

    public DomainException(ErrorCode code, String message, Integer retryAfterSeconds, List<ErrorDetail> details) {
        this(code, message, retryAfterSeconds, details, null);
    }

    public DomainException(
            ErrorCode code,
            String message,
            Integer retryAfterSeconds,
            List<ErrorDetail> details,
            Throwable cause
    ) {
        super(Objects.requireNonNull(message, "message must not be null"), cause);
        this.code = Objects.requireNonNull(code, "code must not be null");
        if (retryAfterSeconds != null && retryAfterSeconds < 0) {
            throw new IllegalArgumentException("retryAfterSeconds must be non-negative");
        }
        this.retryAfterSeconds = retryAfterSeconds;
        this.details = (details == null || details.isEmpty()) ? null : List.copyOf(details);
    }

    public ErrorCode getCode() {
        return code;
    }

    public Integer getRetryAfterSeconds() {
        return retryAfterSeconds;
    }

    public List<ErrorDetail> getDetails() {
        return details;
    }

    public static DomainException of(ErrorCode code, String message) {
        return new DomainException(code, message);
    }

    public static DomainException of(ErrorCode code, String message, Integer retryAfterSeconds) {
        return new DomainException(code, message, retryAfterSeconds, null);
    }

    public static DomainException of(ErrorCode code, String message, List<ErrorDetail> details) {
        return new DomainException(code, message, null, details);
    }

    public static DomainException of(
            ErrorCode code,
            String message,
            Integer retryAfterSeconds,
            List<ErrorDetail> details
    ) {
        return new DomainException(code, message, retryAfterSeconds, details);
    }

    public static DomainException validationFailed(String message) {
        return new DomainException(ErrorCode.VALIDATION_FAILED, message);
    }

    public static DomainException validationFailed(String message, List<ErrorDetail> details) {
        return new DomainException(ErrorCode.VALIDATION_FAILED, message, null, details);
    }

    public static DomainException unauthorized(String message) {
        return new DomainException(ErrorCode.UNAUTHORIZED, message);
    }

    public static DomainException tokenReuseDetected(String message) {
        return new DomainException(ErrorCode.TOKEN_REUSE_DETECTED, message);
    }

    public static DomainException accountLocked(String message, int retryAfterSeconds) {
        return new DomainException(ErrorCode.ACCOUNT_LOCKED, message, retryAfterSeconds, null);
    }

    public static DomainException forbidden(String message) {
        return new DomainException(ErrorCode.FORBIDDEN, message);
    }

    public static DomainException notFound(String message) {
        return new DomainException(ErrorCode.NOT_FOUND, message);
    }

    public static DomainException idempotencyConflict(String message) {
        return new DomainException(ErrorCode.IDEMPOTENCY_CONFLICT, message);
    }

    public static DomainException idempotencyInProgress(String message, int retryAfterSeconds) {
        return new DomainException(ErrorCode.IDEMPOTENCY_IN_PROGRESS, message, retryAfterSeconds, null);
    }

    public static DomainException illegalStateTransition(String message) {
        return new DomainException(ErrorCode.ILLEGAL_STATE_TRANSITION, message);
    }

    public static DomainException insufficientFunds(String message) {
        return new DomainException(ErrorCode.INSUFFICIENT_FUNDS, message);
    }

    public static DomainException quoteExpired(String message) {
        return new DomainException(ErrorCode.QUOTE_EXPIRED, message);
    }

    public static DomainException kycRequired(String message) {
        return new DomainException(ErrorCode.KYC_REQUIRED, message);
    }

    public static DomainException limitExceeded(String message) {
        return new DomainException(ErrorCode.LIMIT_EXCEEDED, message);
    }

    public static DomainException rateLimited(String message, int retryAfterSeconds) {
        return new DomainException(ErrorCode.RATE_LIMITED, message, retryAfterSeconds, null);
    }

    public static DomainException dependencyUnavailable(String message, int retryAfterSeconds) {
        return new DomainException(ErrorCode.DEPENDENCY_UNAVAILABLE, message, retryAfterSeconds, null);
    }

    public static DomainException internalError(String message) {
        return new DomainException(ErrorCode.INTERNAL_ERROR, message);
    }

    public static DomainException internalError(String message, Throwable cause) {
        return new DomainException(ErrorCode.INTERNAL_ERROR, message, cause);
    }
}
