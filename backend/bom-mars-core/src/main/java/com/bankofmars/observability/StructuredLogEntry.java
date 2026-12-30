package com.bankofmars.observability;

import java.time.Instant;

/**
 * Immutable structured log record stored in the bounded ring buffer and returned by
 * {@code GET /api/v1/logs}.
 */
public record StructuredLogEntry(
        long id,
        Instant timestamp,
        String level,
        String logger,
        String service,
        String thread,
        String message,
        String traceId,
        String spanId,
        String transferId,
        String userId,
        String colonyCode,
        String exception
) {}
