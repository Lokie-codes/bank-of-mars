package com.bankofmars.shared.web;

import org.slf4j.MDC;

/**
 * Helper for accessing the request correlation {@code traceId} stored in SLF4J MDC.
 */
public final class TraceContext {

    public static final String TRACE_ID_MDC_KEY = "traceId";
    public static final String UNKNOWN_TRACE_ID = "unknown";

    private TraceContext() {
    }

    /**
     * Returns the current MDC {@code traceId}, or {@value #UNKNOWN_TRACE_ID} when absent or blank.
     */
    public static String currentTraceId() {
        String traceId = MDC.get(TRACE_ID_MDC_KEY);
        return (traceId == null || traceId.isBlank()) ? UNKNOWN_TRACE_ID : traceId;
    }

    static void setTraceId(String traceId) {
        MDC.put(TRACE_ID_MDC_KEY, traceId);
    }

    static void clearTraceId() {
        MDC.remove(TRACE_ID_MDC_KEY);
    }
}
