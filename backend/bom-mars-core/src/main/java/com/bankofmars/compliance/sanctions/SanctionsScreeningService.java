package com.bankofmars.compliance.sanctions;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/**
 * Dual-phase sanctions screening (ADR-010):
 * - CREATION: runs at transfer initiation.
 * - T0_PRE_DRAIN_RESCREEN: runs before any queued transfer departs after a 14-sol conjunction blackout.
 */
@Service
public class SanctionsScreeningService {

    public enum Phase { CREATION, T0_PRE_DRAIN_RESCREEN }
    public enum Result { CLEAR, POTENTIAL_HIT, CONFIRMED_HIT }

    private final JdbcClient jdbc;
    private final MeterRegistry meterRegistry;
    private volatile String listVersion = "OFAC-UK-EU-2026-12-24";
    private final Set<String> blockedTargets = ConcurrentHashMap.newKeySet();

    public SanctionsScreeningService(JdbcClient jdbc) {
        this(jdbc, null);
    }

    @Autowired
    public SanctionsScreeningService(JdbcClient jdbc, MeterRegistry meterRegistry) {
        this.jdbc = jdbc;
        this.meterRegistry = meterRegistry;
    }

    public Result screenAndRecord(UUID transferId, UUID userId, String targetRef, Phase phase, Instant now) {
        boolean hit = targetRef != null && blockedTargets.contains(targetRef);
        Result result = hit ? Result.CONFIRMED_HIT : Result.CLEAR;
        jdbc.sql("""
                        INSERT INTO sanctions_checks (id, transfer_id, phase, list_version, result, checked_at)
                        VALUES (:id, :tid, :phase, :ver, :res, :now)
                        """)
                .param("id", UUID.randomUUID())
                .param("tid", transferId)
                .param("phase", phase.name())
                .param("ver", listVersion)
                .param("res", result.name())
                .param("now", Timestamp.from(now))
                .update();

        if (meterRegistry != null) {
            Counter.builder("bom.sanctions.hits.total")
                    .tag("phase", phase.name())
                    .tag("result", result.name())
                    .register(meterRegistry)
                    .increment();
        }

        if (result != Result.CLEAR) {
            jdbc.sql("""
                            INSERT INTO aml_alerts (
                                id, transfer_id, user_id, rule_code, reason_explanation, status, created_at
                            ) VALUES (
                                :id, :tid, :uid, :rule, :reason, 'OPEN', :now
                            )
                            """)
                    .param("id", UUID.randomUUID())
                    .param("tid", transferId)
                    .param("uid", userId)
                    .param("rule", phase == Phase.T0_PRE_DRAIN_RESCREEN ? "SANCTIONS_T0_HIT" : "SANCTIONS_CREATION_HIT")
                    .param("reason", "Automated sanctions match during " + phase.name() + " against list " + listVersion)
                    .param("now", Timestamp.from(now))
                    .update();
        }
        return result;
    }

    /** Updates the in-memory sanctions list (used by Day-5 conjunction hit tests). */
    public void addSanctionedTarget(String targetRef, String newVersion) {
        if (targetRef != null) {
            blockedTargets.add(targetRef);
        }
        if (newVersion != null && !newVersion.isBlank()) {
            this.listVersion = newVersion;
        }
    }

    public void clearSanctionsForTest() {
        blockedTargets.clear();
    }

    public String currentListVersion() {
        return listVersion;
    }
}
