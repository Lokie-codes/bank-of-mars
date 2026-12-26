package com.bankofmars.shared.web;

import com.bankofmars.shared.error.DomainException;
import com.bankofmars.shared.error.ErrorCode;
import com.bankofmars.shared.error.ErrorDetail;
import com.bankofmars.shared.error.ErrorResponse;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Valid;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.sql.SQLException;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class GlobalExceptionHandlerTest {

    private static final String TRACE_ID = "4bf92f3577b34da6a3ce929d0e0e4736";

    private GlobalExceptionHandler handler;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        handler = new GlobalExceptionHandler();
        mockMvc = MockMvcBuilders.standaloneSetup(new TestController())
                .setControllerAdvice(handler)
                .addFilters(new TraceIdFilter())
                .build();
    }

    @ParameterizedTest
    @EnumSource(ErrorCode.class)
    void mapsEveryDomainErrorCodeToExactStatusAndEnvelope(ErrorCode code) throws Exception {
        mockMvc.perform(get("/test/domain/{code}", code.name())
                        .header(TraceIdFilter.TRACE_ID_HEADER, TRACE_ID))
                .andExpect(status().is(code.statusCode()))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(header().string(TraceIdFilter.TRACE_ID_HEADER, TRACE_ID))
                .andExpect(jsonPath("$.error.code").value(code.name()))
                .andExpect(jsonPath("$.error.message").value("Domain message for " + code.name()))
                .andExpect(jsonPath("$.error.traceId").value(TRACE_ID))
                .andExpect(jsonPath("$.error.details").doesNotExist());
    }

    @Test
    void emitsDomainExceptionDetailsWhenProvided() throws Exception {
        mockMvc.perform(get("/test/domain-with-details")
                        .header(TraceIdFilter.TRACE_ID_HEADER, TRACE_ID))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.error.traceId").value(TRACE_ID))
                .andExpect(jsonPath("$.error.details[0].field").value("currency"))
                .andExpect(jsonPath("$.error.details[0].issue").value("Unsupported currency"));
    }

    @Test
    void emitsRetryAfterAndRateLimitHeadersOnDomainExceptions() throws Exception {
        mockMvc.perform(get("/test/retry/in-progress")
                        .header(TraceIdFilter.TRACE_ID_HEADER, TRACE_ID))
                .andExpect(status().isConflict())
                .andExpect(header().string(RateLimitHeaders.RETRY_AFTER, "2"))
                .andExpect(jsonPath("$.error.code").value("IDEMPOTENCY_IN_PROGRESS"));

        mockMvc.perform(get("/test/retry/locked")
                        .header(TraceIdFilter.TRACE_ID_HEADER, TRACE_ID))
                .andExpect(status().isLocked())
                .andExpect(header().string(RateLimitHeaders.RETRY_AFTER, "900"))
                .andExpect(jsonPath("$.error.code").value("ACCOUNT_LOCKED"));

        mockMvc.perform(get("/test/retry/rate-limited")
                        .header(TraceIdFilter.TRACE_ID_HEADER, TRACE_ID))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string(RateLimitHeaders.RETRY_AFTER, "60"))
                .andExpect(header().string(RateLimitHeaders.RATE_LIMIT_REMAINING, "0"))
                .andExpect(jsonPath("$.error.code").value("RATE_LIMITED"));

        mockMvc.perform(get("/test/retry/unavailable")
                        .header(TraceIdFilter.TRACE_ID_HEADER, TRACE_ID))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string(RateLimitHeaders.RETRY_AFTER, "5"))
                .andExpect(jsonPath("$.error.code").value("DEPENDENCY_UNAVAILABLE"));
    }

    @Test
    void mapsBodyValidationFailureWithoutLeakingRejectedValues() throws Exception {
        String responseBody = mockMvc.perform(post("/test/validate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header(TraceIdFilter.TRACE_ID_HEADER, TRACE_ID)
                        .content("{\"amountMinor\":-42,\"password\":\"super-secret-value\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.error.traceId").value(TRACE_ID))
                .andExpect(jsonPath("$.error.details[0].field").value("amountMinor"))
                .andReturn()
                .getResponse()
                .getContentAsString();

        assertThat(responseBody).doesNotContain("-42", "super-secret-value");
    }

    @Test
    void mapsHandlerMethodValidationFailure() throws Exception {
        mockMvc.perform(get("/test/param-validate")
                        .param("limit", "0")
                        .header(TraceIdFilter.TRACE_ID_HEADER, TRACE_ID))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.error.traceId").value(TRACE_ID))
                .andExpect(jsonPath("$.error.details[0].field").value("limit"));
    }

    @Test
    void mapsConstraintViolationException() {
        try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
            Validator validator = factory.getValidator();
            Set<ConstraintViolation<SampleRequest>> violations =
                    validator.validate(new SampleRequest(-1, ""));
            ConstraintViolationException ex = new ConstraintViolationException(violations);

            ResponseEntity<ErrorResponse> response = handler.handleConstraintViolation(ex);
            assertThat(response.getStatusCode().value()).isEqualTo(400);
            assertThat(response.getBody()).isNotNull();
            assertThat(response.getBody().error().code()).isEqualTo(ErrorCode.VALIDATION_FAILED);
            assertThat(response.getBody().error().traceId()).isEqualTo(TraceContext.UNKNOWN_TRACE_ID);
            assertThat(response.getBody().error().details())
                    .extracting(ErrorDetail::field)
                    .containsExactly("amountMinor", "password");
        }
    }

    @Test
    void mapsMalformedJsonWithoutLeakingParserInternals() throws Exception {
        String body = mockMvc.perform(post("/test/validate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header(TraceIdFilter.TRACE_ID_HEADER, TRACE_ID)
                        .content("{not-valid-json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.error.message").value("Malformed JSON request body"))
                .andExpect(jsonPath("$.error.traceId").value(TRACE_ID))
                .andReturn()
                .getResponse()
                .getContentAsString();

        assertThat(body).doesNotContain("jackson", "JsonParseException", "com.fasterxml");
    }

    @Test
    void mapsMissingHeaderAndParameterAndTypeMismatch() throws Exception {
        mockMvc.perform(get("/test/header")
                        .header(TraceIdFilter.TRACE_ID_HEADER, TRACE_ID))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.error.details[0].field").value("Idempotency-Key"));

        mockMvc.perform(get("/test/required-param")
                        .header(TraceIdFilter.TRACE_ID_HEADER, TRACE_ID))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.error.details[0].field").value("accountId"));

        String mismatchBody = mockMvc.perform(get("/test/typed/{id}", "bad-uuid-input")
                        .header(TraceIdFilter.TRACE_ID_HEADER, TRACE_ID))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.error.details[0].field").value("id"))
                .andReturn()
                .getResponse()
                .getContentAsString();

        assertThat(mismatchBody).doesNotContain("java.util.UUID", "bad-uuid-input");
    }

    @Test
    void mapsAccessDeniedToForbiddenWithoutLeakingRoles() throws Exception {
        String body = mockMvc.perform(get("/test/forbidden")
                        .header(TraceIdFilter.TRACE_ID_HEADER, TRACE_ID))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("FORBIDDEN"))
                .andExpect(jsonPath("$.error.message").value("Access denied"))
                .andExpect(jsonPath("$.error.traceId").value(TRACE_ID))
                .andReturn()
                .getResponse()
                .getContentAsString();

        assertThat(body).doesNotContain("ROLE_ADMIN");
    }

    @ParameterizedTest
    @ValueSource(strings = {"pessimistic-lock", "query-timeout", "cannot-get-connection", "resource-failure"})
    void mapsTransientDatabaseExceptionsTo503WithRetryAfterTwo(String kind) throws Exception {
        String body = mockMvc.perform(get("/test/db/{kind}", kind)
                        .header(TraceIdFilter.TRACE_ID_HEADER, TRACE_ID))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string(RateLimitHeaders.RETRY_AFTER, "2"))
                .andExpect(header().string(TraceIdFilter.TRACE_ID_HEADER, TRACE_ID))
                .andExpect(jsonPath("$.error.code").value("DEPENDENCY_UNAVAILABLE"))
                .andExpect(jsonPath("$.error.traceId").value(TRACE_ID))
                .andExpect(jsonPath("$.error.details").doesNotExist())
                .andReturn()
                .getResponse()
                .getContentAsString();

        assertThat(body).doesNotContain("SELECT", "ledger_entries", "jdbc:postgresql", "deadlock secret");
    }

    @Test
    void mapsUnexpectedExceptionTo500WithZeroLeak() throws Exception {
        String body = mockMvc.perform(get("/test/boom")
                        .header(TraceIdFilter.TRACE_ID_HEADER, TRACE_ID))
                .andExpect(status().isInternalServerError())
                .andExpect(header().string(TraceIdFilter.TRACE_ID_HEADER, TRACE_ID))
                .andExpect(jsonPath("$.error.code").value("INTERNAL_ERROR"))
                .andExpect(jsonPath("$.error.message").value("An unexpected internal error occurred."))
                .andExpect(jsonPath("$.error.traceId").value(TRACE_ID))
                .andExpect(jsonPath("$.error.details").doesNotExist())
                .andReturn()
                .getResponse()
                .getContentAsString();

        assertThat(body).doesNotContain(
                "SELECT",
                "ledger_entries",
                "super-secret-password",
                "SQLException",
                "RuntimeException",
                "at com.bankofmars"
        );
    }

    @Test
    void rateLimitHeadersConstantsAndClampingHelpers() {
        assertThat(RateLimitHeaders.RETRY_AFTER).isEqualTo(HttpHeaders.RETRY_AFTER);
        assertThat(RateLimitHeaders.RATE_LIMIT_REMAINING).isEqualTo("X-RateLimit-Remaining");

        HttpHeaders retry = RateLimitHeaders.retryAfter(-10);
        assertThat(retry.getFirst(RateLimitHeaders.RETRY_AFTER)).isEqualTo("0");

        HttpHeaders limited = RateLimitHeaders.rateLimited(30, -3);
        assertThat(limited.getFirst(RateLimitHeaders.RETRY_AFTER)).isEqualTo("30");
        assertThat(limited.getFirst(RateLimitHeaders.RATE_LIMIT_REMAINING)).isEqualTo("0");
    }

    record SampleRequest(
            @Min(1) long amountMinor,
            @NotBlank String password
    ) {
    }

    @RestController
    static class TestController {

        @GetMapping("/test/domain/{code}")
        String throwDomain(@PathVariable ErrorCode code) {
            throw DomainException.of(code, "Domain message for " + code.name());
        }

        @GetMapping("/test/domain-with-details")
        String throwDomainWithDetails() {
            throw DomainException.validationFailed(
                    "Invalid currency",
                    List.of(new ErrorDetail("currency", "Unsupported currency"))
            );
        }

        @GetMapping("/test/retry/in-progress")
        String inProgress() {
            throw DomainException.idempotencyInProgress("Request already in progress", 2);
        }

        @GetMapping("/test/retry/locked")
        String locked() {
            throw DomainException.accountLocked("Account temporarily locked", 900);
        }

        @GetMapping("/test/retry/rate-limited")
        String rateLimited() {
            throw DomainException.rateLimited("Rate limit exceeded", 60);
        }

        @GetMapping("/test/retry/unavailable")
        String unavailable() {
            throw DomainException.dependencyUnavailable("Earth clearing unreachable", 5);
        }

        @PostMapping("/test/validate")
        String validate(@Valid @RequestBody SampleRequest request) {
            return "ok";
        }

        @GetMapping("/test/param-validate")
        String paramValidate(@RequestParam @Min(1) int limit) {
            return "ok:" + limit;
        }

        @GetMapping("/test/header")
        String header(@RequestHeader("Idempotency-Key") String key) {
            return key;
        }

        @GetMapping("/test/required-param")
        String requiredParam(@RequestParam String accountId) {
            return accountId;
        }

        @GetMapping("/test/typed/{id}")
        String typed(@PathVariable UUID id) {
            return id.toString();
        }

        @GetMapping("/test/forbidden")
        String forbidden() {
            throw new AccessDeniedException("Requires ROLE_ADMIN");
        }

        @GetMapping("/test/db/{kind}")
        String transientDb(@PathVariable String kind) {
            switch (kind) {
                case "pessimistic-lock" ->
                        throw new PessimisticLockingFailureException("deadlock secret on SELECT ledger_entries");
                case "query-timeout" ->
                        throw new QueryTimeoutException("timeout on SELECT ledger_entries");
                case "cannot-get-connection" ->
                        throw new CannotGetJdbcConnectionException(
                                "jdbc:postgresql://internal/mars",
                                new SQLException("connection refused")
                        );
                case "resource-failure" ->
                        throw new DataAccessResourceFailureException("jdbc:postgresql://internal/mars down");
                default -> throw new IllegalArgumentException("unknown kind: " + kind);
            }
        }

        @GetMapping("/test/boom")
        String boom() {
            throw new RuntimeException(
                    "SELECT * FROM ledger_entries WHERE password='super-secret-password'",
                    new SQLException("syntax error")
            );
        }
    }
}
