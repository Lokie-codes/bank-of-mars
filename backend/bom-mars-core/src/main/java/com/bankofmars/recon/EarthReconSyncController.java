package com.bankofmars.recon;

import com.bankofmars.auth.security.OwnershipGuard;
import com.bankofmars.config.BomProperties;
import com.bankofmars.recon.ReconciliationService.ReconRunDto;
import com.bankofmars.shared.error.DomainException;
import com.bankofmars.shared.web.EarthRestClientFactory;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.Duration;
import java.time.Instant;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClient;

/**
 * Fetches gross reported clearing balances directly from the companion Earth correspondent
 * service and executes Mars bilateral reconciliation (ADR-004, ADR-011).
 */
@RestController
@RequestMapping("/api/v1/admin/reconciliation")
@Tag(name = "Admin — Reconciliation", description = "Bilateral gross Mars vs Earth clearing reconciliation (never netted)")
public class EarthReconSyncController {

    public record EarthReconSnapshotDto(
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

    private final ReconciliationService reconService;
    private final OwnershipGuard ownershipGuard;
    private final RestClient earthClient;

    public EarthReconSyncController(
            ReconciliationService reconService,
            OwnershipGuard ownershipGuard,
            BomProperties properties) {
        this.reconService = reconService;
        this.ownershipGuard = ownershipGuard;
        this.earthClient = EarthRestClientFactory.create(
                properties.settlement().earthBaseUrl(), Duration.ofSeconds(3), Duration.ofSeconds(5));
    }

    @PostMapping("/run")
    @Operation(summary = "Run live bilateral gross reconciliation against Earth correspondent")
    public ReconRunDto runLiveReconciliation() {
        ownershipGuard.requireAnyRole("OPS", "ADMIN", "AUDITOR");
        final EarthReconSnapshotDto snap;
        try {
            snap = earthClient.get()
                    .uri("/internal/recon/snapshot")
                    .retrieve()
                    .body(EarthReconSnapshotDto.class);
        } catch (Exception ex) {
            throw DomainException.dependencyUnavailable("Earth correspondent unreachable for reconciliation sync", 5);
        }
        long earthOut = snap == null ? 0L : snap.marsClearingOutMinor();
        long earthIn = snap == null ? 0L : snap.marsClearingInMinor();
        return reconService.runGrossReconciliation(earthOut, earthIn);
    }
}
