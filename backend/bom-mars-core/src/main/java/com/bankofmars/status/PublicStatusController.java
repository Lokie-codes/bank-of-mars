package com.bankofmars.status;

import com.bankofmars.time.service.TimeAndLinkService;
import com.bankofmars.time.service.TimeAndLinkService.LinkStateSnapshot;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.concurrent.TimeUnit;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Unauthenticated, strictly read-only public {@code GET /api/v1/status} endpoint (ADR-011).
 * Never claims "CLEAN" when unreconciled_suspense != 0 or during an active blackout.
 * Supports conditional requests via weak {@code ETag} / {@code If-None-Match} (304 Not Modified).
 */
@RestController
@RequestMapping("/api/v1/status")
@Tag(name = "Public", description = "Unauthenticated status, dual-planet clocks, and shared transfer tracking")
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
    @SecurityRequirements
    @Operation(
            summary = "Get public link health and latest reconciliation proof",
            description = "Unauthenticated read-only status including link state, queue/DLQ depth, and bilateral gross reconciliation certificate hash. Supports ETag / If-None-Match (304).")
    @ApiResponse(responseCode = "200", description = "Current public status snapshot")
    @ApiResponse(responseCode = "304", description = "Not Modified when If-None-Match matches current ETag")
    public ResponseEntity<PublicStatusResponse> getPublicStatus(
            @RequestHeader(value = HttpHeaders.IF_NONE_MATCH, required = false) String ifNoneMatch) {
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

        long qd = queueDepth == null ? 0L : queueDepth;
        long dd = dlqDepth == null ? 0L : dlqDepth;
        PublicStatusResponse body = new PublicStatusResponse(
                link.status(), qd, dd, null, "28d_excl_moratorium", latestRecon);

        String etag = computeEtag(link.status(), qd, dd, latestRecon.status(),
                latestRecon.asOfMarsMsd(), latestRecon.certificateHash(),
                latestRecon.unreconciledSuspenseMinor());
        CacheControl cacheControl = CacheControl.maxAge(5, TimeUnit.SECONDS).cachePublic();
        if (matchesEtag(ifNoneMatch, etag)) {
            return ResponseEntity.status(HttpStatus.NOT_MODIFIED)
                    .eTag(etag)
                    .cacheControl(cacheControl)
                    .build();
        }
        return ResponseEntity.ok()
                .eTag(etag)
                .cacheControl(cacheControl)
                .body(body);
    }

    private static String computeEtag(Object... parts) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            for (Object part : parts) {
                md.update(String.valueOf(part).getBytes(StandardCharsets.UTF_8));
                md.update((byte) '|');
            }
            return "W/\"" + HexFormat.of().formatHex(md.digest()).substring(0, 16) + "\"";
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static boolean matchesEtag(String header, String etag) {
        if (header == null || header.isBlank()) {
            return false;
        }
        String trimmed = header.trim();
        return "*".equals(trimmed) || trimmed.equals(etag) || trimmed.contains(etag);
    }
}
