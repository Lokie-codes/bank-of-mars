package com.bankofmars.shared.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.HexFormat;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Servlet filter that establishes a correlation {@code traceId} per request.
 *
 * <p>Resolution order:
 * <ol>
 *   <li>Valid W3C {@code traceparent} header (32-hex trace-id component).</li>
 *   <li>Sanitized {@code X-Trace-Id} header ({@code [A-Za-z0-9._-]{1,64}}).</li>
 *   <li>Freshly generated 32-character lowercase hexadecimal ID.</li>
 * </ol>
 *
 * <p>The resolved ID is placed in SLF4J MDC under {@value TraceContext#TRACE_ID_MDC_KEY}, echoed
 * in the {@value #TRACE_ID_HEADER} response header, and cleaned up in a {@code finally} block.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class TraceIdFilter extends OncePerRequestFilter {

    public static final String TRACEPARENT_HEADER = "traceparent";
    public static final String TRACE_ID_HEADER = "X-Trace-Id";

    private static final Pattern TRACEPARENT_PATTERN =
            Pattern.compile("^([0-9a-f]{2})-([0-9a-f]{32})-([0-9a-f]{16})-([0-9a-f]{2})(?:-.*)?$");
    private static final Pattern SAFE_TRACE_ID_PATTERN =
            Pattern.compile("^[A-Za-z0-9._-]{1,64}$");
    private static final String INVALID_VERSION = "ff";
    private static final String VERSION_00 = "00";
    private static final int VERSION_00_LENGTH = 55;
    private static final String ALL_ZERO_TRACE_ID = "00000000000000000000000000000000";
    private static final String ALL_ZERO_PARENT_ID = "0000000000000000";
    private static final HexFormat LOWER_HEX = HexFormat.of();

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        String traceId = resolveTraceId(
                request.getHeader(TRACEPARENT_HEADER),
                request.getHeader(TRACE_ID_HEADER)
        );
        String previousTraceId = MDC.get(TraceContext.TRACE_ID_MDC_KEY);
        String previousSpanId = MDC.get("spanId");
        String spanId = extractSpanIdFromTraceparent(request.getHeader(TRACEPARENT_HEADER));
        if (spanId == null) {
            spanId = generateSpanId();
        }
        TraceContext.setTraceId(traceId);
        MDC.put("spanId", spanId);
        response.setHeader(TRACE_ID_HEADER, traceId);
        try {
            filterChain.doFilter(request, response);
        } finally {
            if (previousTraceId == null) {
                TraceContext.clearTraceId();
            } else {
                TraceContext.setTraceId(previousTraceId);
            }
            if (previousSpanId == null) {
                MDC.remove("spanId");
            } else {
                MDC.put("spanId", previousSpanId);
            }
        }
    }

    static String resolveTraceId(String traceparent, String xTraceId) {
        String fromTraceparent = extractTraceIdFromTraceparent(traceparent);
        if (fromTraceparent != null) {
            return fromTraceparent;
        }
        String sanitized = sanitizeTraceId(xTraceId);
        if (sanitized != null) {
            return sanitized;
        }
        return generateTraceId();
    }

    private static String extractTraceIdFromTraceparent(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        Matcher matcher = TRACEPARENT_PATTERN.matcher(trimmed);
        if (!matcher.matches()) {
            return null;
        }
        String version = matcher.group(1);
        String traceId = matcher.group(2);
        String parentId = matcher.group(3);
        if (INVALID_VERSION.equals(version)) {
            return null;
        }
        if (VERSION_00.equals(version) && trimmed.length() != VERSION_00_LENGTH) {
            return null;
        }
        if (ALL_ZERO_TRACE_ID.equals(traceId) || ALL_ZERO_PARENT_ID.equals(parentId)) {
            return null;
        }
        return traceId;
    }

    private static String sanitizeTraceId(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        return SAFE_TRACE_ID_PATTERN.matcher(trimmed).matches() ? trimmed : null;
    }

    private static String generateTraceId() {
        byte[] bytes = new byte[16];
        ThreadLocalRandom.current().nextBytes(bytes);
        return LOWER_HEX.formatHex(bytes);
    }

    private static String generateSpanId() {
        byte[] bytes = new byte[8];
        ThreadLocalRandom.current().nextBytes(bytes);
        return LOWER_HEX.formatHex(bytes);
    }

    private static String extractSpanIdFromTraceparent(String raw) {
        if (raw == null) {
            return null;
        }
        Matcher matcher = TRACEPARENT_PATTERN.matcher(raw.trim());
        if (!matcher.matches()) {
            return null;
        }
        String parentId = matcher.group(3);
        return ALL_ZERO_PARENT_ID.equals(parentId) ? null : parentId;
    }
}
