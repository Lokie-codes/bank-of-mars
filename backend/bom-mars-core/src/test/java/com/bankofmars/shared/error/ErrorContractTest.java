package com.bankofmars.shared.error;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ErrorContractTest {

    private static final Map<ErrorCode, Integer> EXPECTED_STATUSES = Map.ofEntries(
            Map.entry(ErrorCode.VALIDATION_FAILED, 400),
            Map.entry(ErrorCode.UNAUTHORIZED, 401),
            Map.entry(ErrorCode.TOKEN_REUSE_DETECTED, 401),
            Map.entry(ErrorCode.ACCOUNT_LOCKED, 423),
            Map.entry(ErrorCode.FORBIDDEN, 403),
            Map.entry(ErrorCode.NOT_FOUND, 404),
            Map.entry(ErrorCode.IDEMPOTENCY_CONFLICT, 409),
            Map.entry(ErrorCode.IDEMPOTENCY_IN_PROGRESS, 409),
            Map.entry(ErrorCode.ILLEGAL_STATE_TRANSITION, 409),
            Map.entry(ErrorCode.INSUFFICIENT_FUNDS, 422),
            Map.entry(ErrorCode.QUOTE_EXPIRED, 422),
            Map.entry(ErrorCode.KYC_REQUIRED, 422),
            Map.entry(ErrorCode.LIMIT_EXCEEDED, 422),
            Map.entry(ErrorCode.RATE_LIMITED, 429),
            Map.entry(ErrorCode.DEPENDENCY_UNAVAILABLE, 503),
            Map.entry(ErrorCode.INTERNAL_ERROR, 500)
    );

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void definesExactSixteenOpenApiErrorCodesAndStatuses() {
        assertThat(ErrorCode.values()).hasSize(16);
        assertThat(EXPECTED_STATUSES).hasSize(16);
        for (ErrorCode code : ErrorCode.values()) {
            assertThat(EXPECTED_STATUSES).containsKey(code);
            assertThat(code.statusCode())
                    .as("HTTP status for %s", code)
                    .isEqualTo(EXPECTED_STATUSES.get(code));
            assertThat(code.httpStatus().value()).isEqualTo(EXPECTED_STATUSES.get(code));
        }
    }

    @ParameterizedTest
    @EnumSource(ErrorCode.class)
    void serializesUniformErrorEnvelopeForEveryErrorCode(ErrorCode code) throws Exception {
        String traceId = "4bf92f3577b34da6a3ce929d0e0e4736";
        String message = "Error for " + code.name();
        ErrorResponse response = ErrorResponse.of(code, message, traceId);

        String json = objectMapper.writeValueAsString(response);
        JsonNode root = objectMapper.readTree(json);

        assertThat(root.size()).isEqualTo(1);
        assertThat(root.has("error")).isTrue();
        JsonNode error = root.get("error");
        assertThat(error.size()).isEqualTo(3);
        assertThat(error.get("code").asText()).isEqualTo(code.name());
        assertThat(error.get("message").asText()).isEqualTo(message);
        assertThat(error.get("traceId").asText()).isEqualTo(traceId);
        assertThat(error.has("details")).isFalse();

        ErrorResponse deserialized = objectMapper.readValue(json, ErrorResponse.class);
        assertThat(deserialized).isEqualTo(response);
    }

    @Test
    void includesDetailsWhenPresentAndOmitsWhenEmpty() throws Exception {
        ErrorResponse withDetails = ErrorResponse.of(
                ErrorCode.VALIDATION_FAILED,
                "Request validation failed",
                "trace-123",
                List.of(new ErrorDetail("amountMinor", "must be greater than 0"))
        );

        JsonNode root = objectMapper.readTree(objectMapper.writeValueAsString(withDetails));
        JsonNode details = root.get("error").get("details");
        assertThat(details.isArray()).isTrue();
        assertThat(details).hasSize(1);
        assertThat(details.get(0).get("field").asText()).isEqualTo("amountMinor");
        assertThat(details.get(0).get("issue").asText()).isEqualTo("must be greater than 0");

        ErrorResponse withEmptyDetails = ErrorResponse.of(
                ErrorCode.VALIDATION_FAILED,
                "Request validation failed",
                "trace-123",
                List.of()
        );
        JsonNode emptyRoot = objectMapper.readTree(objectMapper.writeValueAsString(withEmptyDetails));
        assertThat(emptyRoot.get("error").has("details")).isFalse();
    }

    @Test
    void domainExceptionFactoryHelpersAndInvariants() {
        List<ErrorDetail> mutableDetails = new ArrayList<>();
        mutableDetails.add(new ErrorDetail("field", "issue"));
        DomainException validation = DomainException.validationFailed("Invalid input", mutableDetails);
        mutableDetails.clear();

        assertThat(validation.getCode()).isEqualTo(ErrorCode.VALIDATION_FAILED);
        assertThat(validation.getDetails()).containsExactly(new ErrorDetail("field", "issue"));
        assertThat(validation.getRetryAfterSeconds()).isNull();

        assertThat(DomainException.unauthorized("Missing token").getCode()).isEqualTo(ErrorCode.UNAUTHORIZED);
        assertThat(DomainException.tokenReuseDetected("Reuse detected").getCode()).isEqualTo(ErrorCode.TOKEN_REUSE_DETECTED);
        assertThat(DomainException.forbidden("Denied").getCode()).isEqualTo(ErrorCode.FORBIDDEN);
        assertThat(DomainException.notFound("Missing").getCode()).isEqualTo(ErrorCode.NOT_FOUND);
        assertThat(DomainException.idempotencyConflict("Mismatch").getCode()).isEqualTo(ErrorCode.IDEMPOTENCY_CONFLICT);
        assertThat(DomainException.illegalStateTransition("Bad transition").getCode()).isEqualTo(ErrorCode.ILLEGAL_STATE_TRANSITION);
        assertThat(DomainException.insufficientFunds("Low balance").getCode()).isEqualTo(ErrorCode.INSUFFICIENT_FUNDS);
        assertThat(DomainException.quoteExpired("Expired").getCode()).isEqualTo(ErrorCode.QUOTE_EXPIRED);
        assertThat(DomainException.kycRequired("KYC pending").getCode()).isEqualTo(ErrorCode.KYC_REQUIRED);
        assertThat(DomainException.limitExceeded("Over limit").getCode()).isEqualTo(ErrorCode.LIMIT_EXCEEDED);

        DomainException locked = DomainException.accountLocked("Locked", 300);
        assertThat(locked.getCode()).isEqualTo(ErrorCode.ACCOUNT_LOCKED);
        assertThat(locked.getRetryAfterSeconds()).isEqualTo(300);

        DomainException inProgress = DomainException.idempotencyInProgress("In progress", 2);
        assertThat(inProgress.getCode()).isEqualTo(ErrorCode.IDEMPOTENCY_IN_PROGRESS);
        assertThat(inProgress.getRetryAfterSeconds()).isEqualTo(2);

        DomainException rateLimited = DomainException.rateLimited("Slow down", 60);
        assertThat(rateLimited.getCode()).isEqualTo(ErrorCode.RATE_LIMITED);
        assertThat(rateLimited.getRetryAfterSeconds()).isEqualTo(60);

        DomainException unavailable = DomainException.dependencyUnavailable("Down", 5);
        assertThat(unavailable.getCode()).isEqualTo(ErrorCode.DEPENDENCY_UNAVAILABLE);
        assertThat(unavailable.getRetryAfterSeconds()).isEqualTo(5);

        RuntimeException cause = new RuntimeException("db boom");
        DomainException internal = DomainException.internalError("Internal error", cause);
        assertThat(internal.getCode()).isEqualTo(ErrorCode.INTERNAL_ERROR);
        assertThat(internal.getCause()).isSameAs(cause);

        assertThatThrownBy(() -> DomainException.rateLimited("Bad", -1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new DomainException(null, "msg"))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new DomainException(ErrorCode.INTERNAL_ERROR, null))
                .isInstanceOf(NullPointerException.class);
    }
}
