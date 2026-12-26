package com.bankofmars.recon;

import com.bankofmars.audit.MakerCheckerService;
import com.bankofmars.audit.MakerCheckerService.ApprovalDto;
import com.bankofmars.auth.security.AuthPrincipal;
import com.bankofmars.auth.security.OwnershipGuard;
import com.bankofmars.ledger.account.SystemAccountResolver;
import com.bankofmars.time.service.TimeAndLinkService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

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
        String certHash = sha256(certMaterial);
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

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    @RestController
    @RequestMapping("/api/v1/admin")
    public static class ReconAdminController {

        public record ProposeConjunctionRequest(
                @NotNull Instant conjunctionAt,
                @NotNull Instant moratoriumStart,
                @NotNull Instant moratoriumEnd,
                @NotBlank @Size(min = 10, max = 500) String reason
        ) {}

        private final ReconciliationService service;
        private final MakerCheckerService makerChecker;
        private final OwnershipGuard ownershipGuard;
        private final TimeAndLinkService timeAndLink;

        public ReconAdminController(
                ReconciliationService service,
                MakerCheckerService makerChecker,
                OwnershipGuard ownershipGuard,
                TimeAndLinkService timeAndLink) {
            this.service = service;
            this.makerChecker = makerChecker;
            this.ownershipGuard = ownershipGuard;
            this.timeAndLink = timeAndLink;
        }

        @GetMapping("/reconciliation")
        public ReconciliationReportDto getLatest() {
            ownershipGuard.requireAnyRole("OPS", "ADMIN", "AUDITOR");
            return service.latestReport();
        }

        @PostMapping("/earth-link/conjunction")
        @ResponseStatus(HttpStatus.ACCEPTED)
        public ApprovalDto proposeConjunctionEdit(@Valid @RequestBody ProposeConjunctionRequest req) {
            AuthPrincipal principal = ownershipGuard.requireAnyRole("OPS", "ADMIN");
            long msd = timeAndLink.assignValueDate(timeAndLink.nowUtc()).msdValueDate();
            return makerChecker.createPending(
                    "CONJUNCTION_EDIT", "CONJUNCTION_CALENDAR", req.conjunctionAt().toString(),
                    Map.of(
                            "conjunctionAt", req.conjunctionAt().toString(),
                            "moratoriumStart", req.moratoriumStart().toString(),
                            "moratoriumEnd", req.moratoriumEnd().toString()),
                    principal.userId(), req.reason(), msd);
        }
    }
}
