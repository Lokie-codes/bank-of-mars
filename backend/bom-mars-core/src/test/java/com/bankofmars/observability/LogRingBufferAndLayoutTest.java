package com.bankofmars.observability;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.LoggingEvent;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

/**
 * Unit tests for bounded LogRingBuffer filtering/wraparound/thread-safety
 * and StructuredJsonLogLayout JSON validity & escaping.
 */
class LogRingBufferAndLayoutTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void ringBufferEvictsOldestEntriesAndFiltersNewestFirst() {
        LogRingBuffer buf = new LogRingBuffer(4);
        buf.append(entry(1, "INFO", "com.bankofmars.ledger", "mars-core", "msg 1", "t1", "tx1", "GALE"));
        buf.append(entry(2, "WARN", "com.bankofmars.settlement", "mars-core", "timeout retry", "t2", "tx2", "HELLAS"));
        buf.append(entry(3, "ERROR", "com.bankofmars.wire", "earth-core", "bad signature", "t3", "tx3", "GALE"));
        buf.append(entry(4, "DEBUG", "com.bankofmars.ledger", "mars-core", "trace detail", "t4", "tx4", "OLYMPUS"));
        // Overwrites entry 1
        buf.append(entry(5, "ERROR", "com.bankofmars.auth", "mars-core", "token reuse detected", "t5", null, "GALE"));

        assertThat(buf.size()).isEqualTo(4);
        assertThat(buf.query(null, null, null, null, null, null, 10))
                .extracting(StructuredLogEntry::id)
                .containsExactly(5L, 4L, 3L, 2L);

        // Minimum severity filter (WARN returns WARN + ERROR)
        assertThat(buf.query("WARN", null, null, null, null, null, 10))
                .extracting(StructuredLogEntry::id)
                .containsExactly(5L, 3L, 2L);

        // Exact traceId + service + search
        assertThat(buf.query(null, null, "earth-core", "signature", "t3", "tx3", 10))
                .extracting(StructuredLogEntry::id)
                .containsExactly(3L);

        // Clear empties buffer
        buf.clear();
        assertThat(buf.size()).isZero();
    }

    @Test
    void ringBufferHandlesConcurrentAppendsAndQueriesSafely() throws Exception {
        LogRingBuffer buf = new LogRingBuffer(64);
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<?>> futures = new java.util.ArrayList<>();
            for (int i = 0; i < 16; i++) {
                final int worker = i;
                futures.add(pool.submit(() -> {
                    for (int j = 0; j < 25; j++) {
                        buf.append(entry(buf.nextId(), "INFO", "c.b.w" + worker, "mars-core", "m" + j, null, null, "GALE"));
                        if (j % 5 == 0) {
                            buf.query("INFO", null, null, null, null, null, 10);
                        }
                    }
                }));
            }
            for (Future<?> f : futures) {
                f.get();
            }
        }
        assertThat(buf.size()).isEqualTo(64);
    }

    @Test
    void structuredJsonLogLayoutEmitsValidEscapedSingleLineJson() throws Exception {
        StructuredJsonLogLayout layout = new StructuredJsonLogLayout();
        layout.setService("bank-of-mars-core");
        layout.start();

        Logger logger = (Logger) LoggerFactory.getLogger("com.bankofmars.test.Log");
        LoggingEvent event = new LoggingEvent(
                Logger.FQCN, logger, Level.ERROR,
                "Transfer \"failed\"\nline2\t<script>alert(1)</script>",
                new RuntimeException("boom \"inner\""),
                null);
        event.setMDCPropertyMap(Map.of(
                "traceId", "abc123",
                "spanId", "span456",
                "transferId", "tx-789",
                "colonyCode", "GALE"));

        String line = layout.doLayout(event);
        assertThat(line).endsWith("\n");
        assertThat(line.trim()).doesNotContain("\n");

        JsonNode json = mapper.readTree(line);
        assertThat(json.get("service").asText()).isEqualTo("bank-of-mars-core");
        assertThat(json.get("level").asText()).isEqualTo("ERROR");
        assertThat(json.get("traceId").asText()).isEqualTo("abc123");
        assertThat(json.get("spanId").asText()).isEqualTo("span456");
        assertThat(json.get("transferId").asText()).isEqualTo("tx-789");
        assertThat(json.get("colonyCode").asText()).isEqualTo("GALE");
        assertThat(json.get("message").asText()).contains("Transfer \"failed\"");
        assertThat(json.get("exception").asText()).contains("RuntimeException");
    }

    private static StructuredLogEntry entry(
            long id, String level, String logger, String service, String msg,
            String traceId, String transferId, String colony) {
        return new StructuredLogEntry(
                id, Instant.parse("2026-12-26T12:00:00Z").plusSeconds(id),
                level, logger, service, "main", msg, traceId, null, transferId, null, colony, null);
    }
}
