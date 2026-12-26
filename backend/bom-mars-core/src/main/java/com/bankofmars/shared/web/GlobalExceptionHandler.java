package com.bankofmars.shared.web;

import com.bankofmars.shared.error.DomainException;
import com.bankofmars.shared.error.ErrorCode;
import com.bankofmars.shared.error.ErrorDetail;
import com.bankofmars.shared.error.ErrorResponse;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.validation.BindException;
import org.springframework.validation.FieldError;
import org.springframework.validation.ObjectError;
import org.springframework.validation.method.ParameterValidationResult;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Translates application, validation, security, database, and unexpected exceptions into the
 * uniform OpenAPI {@link ErrorResponse} envelope without leaking stack traces, SQL, or internals.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    static final int TRANSIENT_DB_RETRY_AFTER_SECONDS = 2;

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);
    private static final Comparator<ErrorDetail> DETAIL_ORDER =
            Comparator.comparing(ErrorDetail::field).thenComparing(ErrorDetail::issue);

    @ExceptionHandler(DomainException.class)
    public ResponseEntity<ErrorResponse> handleDomainException(DomainException ex) {
        ErrorCode code = ex.getCode();
        String traceId = TraceContext.currentTraceId();
        HttpHeaders headers = new HttpHeaders();
        if (ex.getRetryAfterSeconds() != null) {
            RateLimitHeaders.applyRetryAfter(headers, ex.getRetryAfterSeconds());
        }
        if (code == ErrorCode.RATE_LIMITED) {
            RateLimitHeaders.applyRateLimitRemaining(headers, 0);
        }
        if (code == ErrorCode.INTERNAL_ERROR) {
            log.error("Domain error code={} status={} traceId={}", code, code.statusCode(), traceId, ex);
        } else if (code == ErrorCode.DEPENDENCY_UNAVAILABLE
                || code == ErrorCode.TOKEN_REUSE_DETECTED
                || code == ErrorCode.ACCOUNT_LOCKED) {
            log.warn("Domain error code={} status={} traceId={}", code, code.statusCode(), traceId);
        } else {
            log.debug("Domain error code={} status={} traceId={}", code, code.statusCode(), traceId);
        }
        return buildResponse(code, ex.getMessage(), ex.getDetails(), headers, traceId);
    }

    @ExceptionHandler(BindException.class)
    public ResponseEntity<ErrorResponse> handleBindException(BindException ex) {
        List<ErrorDetail> details = new ArrayList<>();
        for (FieldError fieldError : ex.getBindingResult().getFieldErrors()) {
            details.add(new ErrorDetail(
                    normalizeField(fieldError.getField()),
                    safeValidationMessage(fieldError.getDefaultMessage())
            ));
        }
        for (ObjectError objectError : ex.getBindingResult().getGlobalErrors()) {
            details.add(new ErrorDetail(
                    normalizeField(objectError.getObjectName()),
                    safeValidationMessage(objectError.getDefaultMessage())
            ));
        }
        details.sort(DETAIL_ORDER);
        return buildResponse(
                ErrorCode.VALIDATION_FAILED,
                "Request validation failed",
                details,
                null,
                TraceContext.currentTraceId()
        );
    }

    @ExceptionHandler(HandlerMethodValidationException.class)
    public ResponseEntity<ErrorResponse> handleHandlerMethodValidation(HandlerMethodValidationException ex) {
        List<ErrorDetail> details = new ArrayList<>();
        for (ParameterValidationResult result : ex.getParameterValidationResults()) {
            String fallbackField = normalizeField(result.getMethodParameter().getParameterName());
            for (MessageSourceResolvable error : result.getResolvableErrors()) {
                String field = (error instanceof FieldError fieldError)
                        ? normalizeField(fieldError.getField())
                        : fallbackField;
                details.add(new ErrorDetail(field, safeValidationMessage(error.getDefaultMessage())));
            }
        }
        for (MessageSourceResolvable error : ex.getCrossParameterValidationResults()) {
            details.add(new ErrorDetail("request", safeValidationMessage(error.getDefaultMessage())));
        }
        details.sort(DETAIL_ORDER);
        return buildResponse(
                ErrorCode.VALIDATION_FAILED,
                "Request validation failed",
                details,
                null,
                TraceContext.currentTraceId()
        );
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ErrorResponse> handleConstraintViolation(ConstraintViolationException ex) {
        List<ErrorDetail> details = ex.getConstraintViolations().stream()
                .map(violation -> new ErrorDetail(
                        normalizeField(violation.getPropertyPath() == null ? null : violation.getPropertyPath().toString()),
                        safeValidationMessage(violation.getMessage())
                ))
                .sorted(DETAIL_ORDER)
                .toList();
        return buildResponse(
                ErrorCode.VALIDATION_FAILED,
                "Request validation failed",
                details,
                null,
                TraceContext.currentTraceId()
        );
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ErrorResponse> handleHttpMessageNotReadable(HttpMessageNotReadableException ex) {
        String traceId = TraceContext.currentTraceId();
        log.debug("Malformed request body traceId={}", traceId);
        return buildResponse(
                ErrorCode.VALIDATION_FAILED,
                "Malformed JSON request body",
                null,
                null,
                traceId
        );
    }

    @ExceptionHandler(MissingRequestHeaderException.class)
    public ResponseEntity<ErrorResponse> handleMissingRequestHeader(MissingRequestHeaderException ex) {
        List<ErrorDetail> details = List.of(
                new ErrorDetail(normalizeField(ex.getHeaderName()), "Missing required header")
        );
        return buildResponse(
                ErrorCode.VALIDATION_FAILED,
                "Missing required request header",
                details,
                null,
                TraceContext.currentTraceId()
        );
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ErrorResponse> handleMissingRequestParameter(MissingServletRequestParameterException ex) {
        List<ErrorDetail> details = List.of(
                new ErrorDetail(normalizeField(ex.getParameterName()), "Missing required query parameter")
        );
        return buildResponse(
                ErrorCode.VALIDATION_FAILED,
                "Missing required request parameter",
                details,
                null,
                TraceContext.currentTraceId()
        );
    }

    @ExceptionHandler(ServletRequestBindingException.class)
    public ResponseEntity<ErrorResponse> handleServletRequestBinding(ServletRequestBindingException ex) {
        String traceId = TraceContext.currentTraceId();
        log.debug("Request binding failure traceId={} exception={}", traceId, ex.getClass().getSimpleName());
        return buildResponse(
                ErrorCode.VALIDATION_FAILED,
                "Missing or invalid request binding",
                null,
                null,
                traceId
        );
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ErrorResponse> handleTypeMismatch(MethodArgumentTypeMismatchException ex) {
        List<ErrorDetail> details = List.of(
                new ErrorDetail(normalizeField(ex.getName()), "Invalid value format")
        );
        return buildResponse(
                ErrorCode.VALIDATION_FAILED,
                "Invalid request parameter format",
                details,
                null,
                TraceContext.currentTraceId()
        );
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ErrorResponse> handleAccessDenied(AccessDeniedException ex) {
        String traceId = TraceContext.currentTraceId();
        log.debug("Access denied traceId={}", traceId);
        return buildResponse(
                ErrorCode.FORBIDDEN,
                "Access denied",
                null,
                null,
                traceId
        );
    }

    @ExceptionHandler({
            PessimisticLockingFailureException.class,
            QueryTimeoutException.class,
            CannotGetJdbcConnectionException.class,
            DataAccessResourceFailureException.class
    })
    public ResponseEntity<ErrorResponse> handleTransientDatabaseFailure(DataAccessException ex) {
        String traceId = TraceContext.currentTraceId();
        log.warn(
                "Transient database failure traceId={} exception={}",
                traceId,
                ex.getClass().getSimpleName(),
                ex
        );
        return buildResponse(
                ErrorCode.DEPENDENCY_UNAVAILABLE,
                "Service temporarily unavailable. Please retry shortly.",
                null,
                RateLimitHeaders.retryAfter(TRANSIENT_DB_RETRY_AFTER_SECONDS),
                traceId
        );
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> handleUnexpectedException(Exception ex) {
        String traceId = TraceContext.currentTraceId();
        log.error("Unhandled exception traceId={}", traceId, ex);
        return buildResponse(
                ErrorCode.INTERNAL_ERROR,
                "An unexpected internal error occurred.",
                null,
                null,
                traceId
        );
    }

    private ResponseEntity<ErrorResponse> buildResponse(
            ErrorCode code,
            String message,
            List<ErrorDetail> details,
            HttpHeaders headers,
            String traceId
    ) {
        ResponseEntity.BodyBuilder builder = ResponseEntity.status(code.httpStatus())
                .contentType(MediaType.APPLICATION_JSON);
        if (headers != null && !headers.isEmpty()) {
            builder.headers(headers);
        }
        return builder.body(ErrorResponse.of(code, message, traceId, details));
    }

    private static String normalizeField(String field) {
        return (field == null || field.isBlank()) ? "request" : field;
    }

    private static String safeValidationMessage(String message) {
        return (message == null || message.isBlank()) ? "Invalid value" : message;
    }
}
