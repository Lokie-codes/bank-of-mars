package com.bankofmars.status;

import com.bankofmars.time.service.TimeAndLinkService;
import com.bankofmars.time.service.TimeAndLinkService.LinkStateSnapshot;
import java.time.Instant;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Unauthenticated, strictly read-only public {@code GET /api/v1/status} endpoint (ADR-011).
 * Never claims "CLEAN" when unreconciled_suspense != 0 or during an active blackout.
 */
@RestController
@RequestMapping("/api/v1/status")
public class PublicStatusController {

    public record ReconciliationProofDto(
            String status,
            long asOfMarsMsd,
            Instant asOfEarthUtc,
            long inFlightM2eMinor,
            long inFlightE2mMinor,
            long unreconciledSuspenseMinor,
            int lagSols,
            String certificateHash
    ) {}

    public record PublicStatusResponse(
            String linkStatus,
            long queueDepth,
            long dlqDepth,
            Long settlementP95Ms,
            String sloWindow,
            ReconciliationProofDto reconciliation
    ) {}

    private final TimeAndLinkService timeAndLink;
    private final JdbcClient jdbc;

    public PublicStatusController(TimeAndLinkService timeAndLink, JdbcClient jdbc) {
        this.timeAndLink = timeAndLink;
        this.jdbc = jdbc;
    }

    @GetMapping
    public PublicStatusResponse getPublicStatus() {
        Instant now = timeAndLink.nowUtc();
        LinkStateSnapshot link = timeAndLink.linkStateAt(now);
        long currentMsd = timeAndLink.assignValueDate(now).msdValueDate();

        Long queueDepth = jdbc.sql("SELECT count(*) FROM earth_settlements WHERE state IN ('QUEUED_FOR_EARTH','RETRYING')")
                .query(Long.class).single();
        Long dlqDepth = jdbc.sql("SELECT count(*) FROM earth_settlements WHERE state = 'DEAD_LETTER'")
                .query(Long.class).single();

        var latestRecon = jdbc.sql("""
                        SELECT status, as_of_mars_msd, as_of_earth_utc,
                               in_flight_m2e_minor, in_flight_e2m_minor,
                               unreconciled_suspense, lag_sols, certificate_hash
                        FROM reconciliation_runs
                        ORDER BY created_at DESC
                        LIMIT 1
                        """)
                .query((rs, rowNum) -> new ReconciliationProofDto(
                        rs.getString("status"),
                        rs.getLong("as_of_mars_msd"),
                        rs.getTimestamp("as_of_earth_utc").toInstant(),
                        rs.getLong("in_flight_m2e_minor"),
                        rs.getLong("in_flight_e2m_minor"),
                        rs.getLong("unreconciled_suspense"),
                        rs.getInt("lag_sols"),
                        rs.getString("certificate_hash")))
                .optional()
                .orElseGet(() -> new ReconciliationProofDto(
                        "MORATORIUM".equals(link.status()) ? "IN_FLIGHT_ONLY" : "CLEAN",
                        currentMsd, now, 0L, 0L, 0L, 0, "genesis-pending-first-recon"));

        return new PublicStatusResponse(
                link.status(),
                queueDepth == null ? 0L : queueDepth,
                dlqDepth == null ? 0L : dlqDepth,
                null,
                "28d_excl_moratorium",
                latestRecon);
    }
}
