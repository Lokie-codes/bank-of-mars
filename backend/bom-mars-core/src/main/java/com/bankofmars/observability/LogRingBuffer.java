package com.bankofmars.observability;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Thread-safe bounded ring buffer capturing recent structured log entries for the in-app
 * {@code GET /api/v1/logs} viewer without unbounded memory growth.
 */
public final class LogRingBuffer {

    public static final int DEFAULT_CAPACITY = 2000;
    private static final LogRingBuffer INSTANCE = new LogRingBuffer(DEFAULT_CAPACITY);

    private final StructuredLogEntry[] buffer;
    private final int capacity;
    private final AtomicLong seq = new AtomicLong(0);
    private int head = 0;
    private int size = 0;

    public LogRingBuffer(int capacity) {
        if (capacity <= 0) {
            throw new IllegalArgumentException("capacity must be > 0");
        }
        this.capacity = capacity;
        this.buffer = new StructuredLogEntry[capacity];
    }

    public static LogRingBuffer getInstance() {
        return INSTANCE;
    }

    public long nextId() {
        return seq.incrementAndGet();
    }

    public synchronized void append(StructuredLogEntry entry) {
        if (entry == null) {
            return;
        }
        buffer[head] = entry;
        head = (head + 1) % capacity;
        if (size < capacity) {
            size++;
        }
    }

    public synchronized int size() {
        return size;
    }

    public int capacity() {
        return capacity;
    }

    public synchronized void clear() {
        for (int i = 0; i < capacity; i++) {
            buffer[i] = null;
        }
        head = 0;
        size = 0;
    }

    /**
     * Queries buffered entries newest-first with optional filters.
     */
    public synchronized List<StructuredLogEntry> query(
            String level,
            String logger,
            String service,
            String search,
            String traceId,
            String transferId,
            int limit) {
        int clamped = Math.max(1, Math.min(500, limit));
        String levelNorm = normalize(level);
        String loggerNorm = normalize(logger);
        String serviceNorm = normalize(service);
        String searchNorm = normalize(search);
        String traceNorm = traceId == null || traceId.isBlank() ? null : traceId.trim();
        String transferNorm = transferId == null || transferId.isBlank() ? null : transferId.trim();

        int minSeverity = levelNorm == null ? 0 : severityRank(levelNorm);
        List<StructuredLogEntry> matches = new ArrayList<>(Math.min(clamped, size));
        for (int i = 0; i < size && matches.size() < clamped; i++) {
            int idx = (head - 1 - i + capacity) % capacity;
            StructuredLogEntry e = buffer[idx];
            if (e == null) {
                continue;
            }
            if (levelNorm != null && severityRank(e.level()) < minSeverity) {
                continue;
            }
            if (loggerNorm != null && !containsIgnoreCase(e.logger(), loggerNorm)) {
                continue;
            }
            if (serviceNorm != null && !containsIgnoreCase(e.service(), serviceNorm)) {
                continue;
            }
            if (traceNorm != null && !traceNorm.equals(e.traceId())) {
                continue;
            }
            if (transferNorm != null && !transferNorm.equals(e.transferId())) {
                continue;
            }
            if (searchNorm != null && !matchesSearch(e, searchNorm)) {
                continue;
            }
            matches.add(e);
        }
        return matches;
    }

    private static boolean matchesSearch(StructuredLogEntry e, String needleLower) {
        return containsIgnoreCase(e.message(), needleLower)
                || containsIgnoreCase(e.logger(), needleLower)
                || containsIgnoreCase(e.exception(), needleLower)
                || containsIgnoreCase(e.traceId(), needleLower)
                || containsIgnoreCase(e.transferId(), needleLower)
                || containsIgnoreCase(e.colonyCode(), needleLower);
    }

    private static boolean containsIgnoreCase(String haystack, String needleLower) {
        return haystack != null && haystack.toLowerCase(Locale.ROOT).contains(needleLower);
    }

    private static String normalize(String s) {
        return (s == null || s.isBlank()) ? null : s.trim().toLowerCase(Locale.ROOT);
    }

    private static int severityRank(String level) {
        if (level == null) {
            return 0;
        }
        return switch (level.toUpperCase(Locale.ROOT)) {
            case "TRACE" -> 1;
            case "DEBUG" -> 2;
            case "INFO" -> 3;
            case "WARN", "WARNING" -> 4;
            case "ERROR" -> 5;
            default -> 0;
        };
    }
}
