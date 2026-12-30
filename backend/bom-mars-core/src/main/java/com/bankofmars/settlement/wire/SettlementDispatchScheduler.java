package com.bankofmars.settlement.wire;

import com.bankofmars.config.BomProperties;
import com.bankofmars.settlement.worker.SettlementWorkerService;
import com.bankofmars.settlement.worker.SettlementWorkerService.ClaimedSettlement;
import com.bankofmars.shared.web.EarthRestClientFactory;
import com.bankofmars.wire.envelope.WireEnvelope;
import com.bankofmars.wire.envelope.WireEnvelopeCodec;
import java.time.Duration;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * Scheduled interplanetary dispatch loop (ADR-003, ADR-008, ADR-009):
 * 1. Reaps expired IN_TRANSIT leases.
 * 2. Claims ready earth_settlements via SKIP LOCKED weighted round-robin.
 * 3. Runs T0_PRE_DRAIN_RESCREEN sanctions check.
 * 4. Signs canonical WireEnvelope v1 with Ed25519 and POSTs to Earth correspondent (with explicit HTTP timeouts).
 * 5. Closes clearing via SettlementAckService on verified EARTH_RECEIVED / DUPLICATE_ACK.
 */
@Component
public class SettlementDispatchScheduler {

    private static final Logger LOG = LoggerFactory.getLogger(SettlementDispatchScheduler.class);

    public record EarthWireAckResponse(
            String status,
            String earthRef,
            long messageSeq,
            String ackStatus
    ) {}

    private final SettlementWorkerService worker;
    private final SettlementAckService ackService;
    private final BomProperties.SettlementProperties props;
    private final RestClient earthClient;

    public SettlementDispatchScheduler(
            SettlementWorkerService worker,
            SettlementAckService ackService,
            BomProperties properties) {
        this.worker = worker;
        this.ackService = ackService;
        this.props = properties.settlement();
        this.earthClient = EarthRestClientFactory.create(
                props.earthBaseUrl(), Duration.ofSeconds(3), Duration.ofSeconds(5));
    }

    @Scheduled(fixedDelayString = "${bom.settlement.poll-interval-ms:2000}")
    public void runDispatchCycle() {
        if (!props.workerEnabled()) {
            return;
        }
        worker.reapExpiredLeases();
        List<ClaimedSettlement> batch = worker.claimBatch(Math.min(props.batchSize(), props.drainRatePerSecond()));
        for (ClaimedSettlement row : batch) {
            dispatchOne(row);
        }
    }

    public boolean dispatchOne(ClaimedSettlement row) {
        long startNanos = System.nanoTime();
        String prevTid = MDC.get("transferId");
        MDC.put("transferId", row.transferId().toString());
        try {
            if (!worker.passesPreDrainSanctions(row)) {
                worker.recordFailureOrDeadLetter(
                        row.id(), row.transferId(), row.attempts(), row.maxAttempts(), "SANCTIONS_T0_HOLD");
                return false;
            }
            WireEnvelope signed = worker.buildSignedEnvelope(row);
            String json = WireEnvelopeCodec.toJson(signed);
            EarthWireAckResponse response = earthClient.post()
                    .uri("/internal/wire/receive")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(json)
                    .retrieve()
                    .body(EarthWireAckResponse.class);

            long latencyMs = Math.max(0L, (System.nanoTime() - startNanos) / 1_000_000L);
            if (response != null && ("CREDITED".equals(response.status()) || "DUPLICATE_ACK".equals(response.status()))) {
                worker.recordLegEvent(row.transferId(), row.attempts(), "MARS_TO_EARTH_LEG", latencyMs, "UP");
                ackService.settleOnVerifiedAck(row.earthRef(), response.ackStatus());
                return true;
            }
            String err = response == null ? "EMPTY_EARTH_ACK" : "EARTH_" + response.status();
            worker.recordFailureOrDeadLetter(row.id(), row.transferId(), row.attempts(), row.maxAttempts(), err);
            return false;
        } catch (Exception ex) {
            LOG.warn("Settlement dispatch failed for earthRef={}: {}", row.earthRef(), ex.getMessage());
            worker.recordFailureOrDeadLetter(
                    row.id(), row.transferId(), row.attempts(), row.maxAttempts(), "WIRE_TRANSPORT_ERROR");
            return false;
        } finally {
            if (prevTid == null) {
                MDC.remove("transferId");
            } else {
                MDC.put("transferId", prevTid);
            }
        }
    }
}
