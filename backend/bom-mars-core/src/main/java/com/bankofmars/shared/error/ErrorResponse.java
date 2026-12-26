package com.bankofmars.shared.error;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;
import java.util.Objects;

/**
 * Uniform API error envelope matching the OpenAPI {@code ErrorResponse} schema.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ErrorResponse(ErrorBody error) {

    public ErrorResponse {
        Objects.requireNonNull(error, "error must not be null");
    }

    public static ErrorResponse of(ErrorCode code, String message, String traceId) {
        return new ErrorResponse(new ErrorBody(code, message, traceId, null));
    }

    public static ErrorResponse of(ErrorCode code, String message, String traceId, List<ErrorDetail> details) {
        List<ErrorDetail> normalized = (details == null || details.isEmpty()) ? null : List.copyOf(details);
        return new ErrorResponse(new ErrorBody(code, message, traceId, normalized));
    }

    /**
     * Inner error payload containing canonical code, safe message, correlation trace ID, and optional details.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ErrorBody(
            ErrorCode code,
            String message,
            String traceId,
            List<ErrorDetail> details
    ) {
        public ErrorBody {
            Objects.requireNonNull(code, "code must not be null");
            Objects.requireNonNull(message, "message must not be null");
            Objects.requireNonNull(traceId, "traceId must not be null");
            details = (details == null) ? null : List.copyOf(details);
        }
    }
}
