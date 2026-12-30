package com.bankofmars.recon;

import com.bankofmars.audit.AuditLogService;
import com.bankofmars.ledger.account.SystemAccountResolver;
import com.bankofmars.shared.crypto.HashUtils;
import com.bankofmars.shared.error.DomainException;
import com.bankofmars.shared.error.ErrorCode;
import com.bankofmars.time.service.TimeAndLinkService;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Bilateral gross reconciliation service (ADR-004, ADR-011).
 * Compares Mars EARTH_CLEARING_OUT and EARTH_CLEARING_IN SEPARATELY — never netted!
 */
@Service
public class ReconciliationService {

    public record ReconRunDto(
            UUID id,
            long asOfMarsMsd,
            Instant asOfEarthUtc,
            long marsClearingOutMinor,
            long marsClearingInMinor,
            long inFlightM2eMinor,
            long inFlightE2mMinor,
            long unreconciledSuspenseMinor,
            String status,
            String certificateHash
    ) {}

    public record ReconBreakDto(
            UUID id,
            String taxonomy,
            long deltaMinor,
            String currency,
            String status,
            Instant slaDueAt
    ) {}

    public record ReconciliationReportDto(
            List<ReconRunDto> runs,
            List<ReconBreakDto> openBreaks
    ) {}

    private final JdbcClient jdbc;
    private final SystemAccountResolver systemAccounts;
    private final TimeAndLinkService timeAndLink;
    private final Clock clock;

    public ReconciliationService(
            JdbcClient jdbc,
            SystemAccountResolver systemAccounts,
            TimeAndLinkService timeAndLink,
            Clock clock) {
        this.jdbc = jdbc;
        this.systemAccounts = systemAccounts;
        this.timeAndLink = timeAndLink;
        this.clock = clock;
    }

    @Transactional
    public ReconRunDto runGrossReconciliation(long earthReportedOutMinor, long earthReportedInMinor) {
        Instant now = clock.instant();
        long msd = timeAndLink.assignValueDate(now).msdValueDate();
        long marsOut = systemAccounts.sumSystemBalanceByType("EARTH_CLEARING_OUT", "MRS");
        long marsIn = systemAccounts.sumSystemBalanceByType("EARTH_CLEARING_IN", "MRS");
        long suspense = systemAccounts.sumSystemBalanceByType("SUSPENSE", "MRS");

        long diffOut = marsOut - earthReportedOutMinor;
        long diffIn = marsIn - earthReportedInMinor;
        boolean hasBreak = diffOut != 0L || diffIn != 0L || suspense != 0L;
        String status = hasBreak
                ? "BREAK_DETECTED"
                : (marsOut > 0L || marsIn > 0L ? "IN_FLIGHT_ONLY" : "CLEAN");

        String certMaterial = msd + "|" + now + "|" + marsOut + "|" + marsIn + "|" + earthReportedOutMinor + "|" + earthReportedInMinor + "|" + suspense + "|" + status;
        String certHash = HashUtils.sha256Hex(certMaterial);
        UUID runId = UUID.randomUUID();

        jdbc.sql("""
                        INSERT INTO reconciliation_runs (
                            id, as_of_mars_msd, as_of_earth_utc,
                            mars_clearing_out_minor, mars_clearing_in_minor,
                            earth_reported_out_minor, earth_reported_in_minor,
                            in_flight_m2e_minor, in_flight_e2m_minor,
                            unreconciled_suspense, lag_sols, status, certificate_hash, created_at
                        ) VALUES (
                            :id, :msd, :now, :mOut, :mIn, :eOut, :eIn,
                            :mOut, :mIn, :susp, 0, :status, :hash, :now
                        )
                        """)
                .param("id", runId)
                .param("msd", msd)
                .param("now", Timestamp.from(now))
                .param("mOut", marsOut)
                .param("mIn", marsIn)
                .param("eOut", earthReportedOutMinor)
                .param("eIn", earthReportedInMinor)
                .param("susp", suspense)
                .param("status", status)
                .param("hash", certHash)
                .update();

        return new ReconRunDto(runId, msd, now, marsOut, marsIn, marsOut, marsIn, suspense, status, certHash);
    }

    public ReconciliationReportDto latestReport() {
        List<ReconRunDto> runs = jdbc.sql("""
                        SELECT id, as_of_mars_msd, as_of_earth_utc,
                               mars_clearing_out_minor, mars_clearing_in_minor,
                               in_flight_m2e_minor, in_flight_e2m_minor,
                               unreconciled_suspense, status, certificate_hash
                        FROM reconciliation_runs
                        ORDER BY created_at DESC
                        LIMIT 10
                        """)
                .query((rs, rowNum) -> new ReconRunDto(
                        rs.getObject("id", UUID.class),
                        rs.getLong("as_of_mars_msd"),
                        rs.getTimestamp("as_of_earth_utc").toInstant(),
                        rs.getLong("mars_clearing_out_minor"),
                        rs.getLong("mars_clearing_in_minor"),
                        rs.getLong("in_flight_m2e_minor"),
                        rs.getLong("in_flight_e2m_minor"),
                        rs.getLong("unreconciled_suspense"),
                        rs.getString("status"),
                        rs.getString("certificate_hash")))
                .list();

        List<ReconBreakDto> breaks = jdbc.sql("""
                        SELECT id, taxonomy, delta_minor, currency, status, sla_due_at
                        FROM reconciliation_breaks
                        WHERE status IN ('OPEN','ASSIGNED')
                        ORDER BY sla_due_at ASC
                        """)
                .query((rs, rowNum) -> new ReconBreakDto(
                        rs.getObject("id", UUID.class),
                        rs.getString("taxonomy"),
                        rs.getLong("delta_minor"),
                        rs.getString("currency"),
                        rs.getString("status"),
                        rs.getTimestamp("sla_due_at").toInstant()))
                .list();
        return new ReconciliationReportDto(runs, breaks);
    }

    @Transactional
    public ReconBreakDto resolveBreak(UUID breakId, String resolutionStatus, UUID actorId, String actorRole, String reason, AuditLogService auditLog) {
        var existing = jdbc.sql("""
                        SELECT id, taxonomy, delta_minor, currency, status, sla_due_at
                        FROM reconciliation_breaks
                        WHERE id = :id
                        FOR UPDATE
                        """)
                .param("id", breakId)
                .query((rs, rowNum) -> new ReconBreakDto(
                        rs.getObject("id", UUID.class),
                        rs.getString("taxonomy"),
                        rs.getLong("delta_minor"),
                        rs.getString("currency"),
                        rs.getString("status"),
                        rs.getTimestamp("sla_due_at").toInstant()))
                .optional()
                .orElseThrow(() -> DomainException.notFound("Reconciliation break not found"));

        if (!"OPEN".equals(existing.status()) && !"ASSIGNED".equals(existing.status())) {
            throw new DomainException(ErrorCode.ILLEGAL_STATE_TRANSITION, "Break already resolved: " + existing.status());
        }

        Instant now = clock.instant();
        long msd = timeAndLink.assignValueDate(now).msdValueDate();
        String newStatus = "WRITTEN_OFF".equals(resolutionStatus) ? "WRITTEN_OFF" : "RESOLVED";
        jdbc.sql("""
                        UPDATE reconciliation_breaks
                        SET status = :status, owner_id = :ownerId, resolved_at = :now
                        WHERE id = :id
                        """)
                .param("status", newStatus)
                .param("ownerId", actorId)
                .param("now", Timestamp.from(now))
                .param("id", breakId)
                .update();

        if (auditLog != null) {
            auditLog.record(actorId, actorRole, "RECON_BREAK_" + newStatus, "RECON_BREAK", breakId.toString(),
                    Map.of("status", existing.status()), Map.of("status", newStatus),
                    reason, msd, now);
        }
        return new ReconBreakDto(existing.id(), existing.taxonomy(), existing.deltaMinor(), existing.currency(), newStatus, existing.slaDueAt());
    }
}
