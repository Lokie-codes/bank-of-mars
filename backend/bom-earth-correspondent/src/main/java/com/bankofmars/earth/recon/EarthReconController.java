package com.bankofmars.earth.recon;

import com.bankofmars.earth.ledger.EarthLedgerService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Exposes Earth correspondent's gross reported balances for Mars bilateral reconciliation.
 * Never nets clearing out and clearing in.
 */
@RestController
@RequestMapping("/internal/recon")
@Tag(name = "Reconciliation", description = "Gross Earth correspondent clearing balances for bilateral reconciliation")
public class EarthReconController {

    public record EarthReconSnapshotResponse(
            Instant asOfUtc,
            long marsClearingOutMinor,
            long marsClearingInMinor,
            long bomVostroUsdMinor,
            long custodianReserveUsdMinor,
            long custodianReserveGbpMinor,
            long suspenseUsdMinor,
            long inboxCreditedCount,
            String snapshotSha256
    ) {}

    private final EarthLedgerService earthLedger;
    private final JdbcClient jdbc;

    public EarthReconController(EarthLedgerService earthLedger, JdbcClient jdbc) {
        this.earthLedger = earthLedger;
        this.jdbc = jdbc;
    }

    @GetMapping("/snapshot")
    @Operation(summary = "Get gross Earth clearing balance snapshot (never netted)")
    public EarthReconSnapshotResponse snapshot() {
        Instant now = Instant.now();
        long clrOut = earthLedger.balanceOf("EARTH-MARS-CLR-OUT");
        long clrIn = earthLedger.balanceOf("EARTH-MARS-CLR-IN");
        long vostro = earthLedger.balanceOf("EARTH-BOM-VOSTRO-USD");
        long custUsd = earthLedger.balanceOf("EARTH-CUST-RESERVE-USD");
        long custGbp = earthLedger.balanceOf("EARTH-CUST-RESERVE-GBP");
        long suspense = earthLedger.balanceOf("EARTH-SUSPENSE-USD");
        Long inboxCount = jdbc.sql("SELECT count(*) FROM mars_wire_inbox WHERE status IN ('CREDITED','ACK_SENT')")
                .query(Long.class)
                .single();
        long count = inboxCount == null ? 0L : inboxCount;
        String payload = clrOut + "|" + clrIn + "|" + vostro + "|" + custUsd + "|" + custGbp + "|" + suspense + "|" + count;
        return new EarthReconSnapshotResponse(
                now, clrOut, clrIn, vostro, custUsd, custGbp, suspense, count, sha256(payload));
    }

    private static String sha256(String s) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
