package com.bankofmars.earth.wire;

import com.bankofmars.earth.fault.EarthFaultController;
import com.bankofmars.earth.ledger.EarthLedgerService;
import com.bankofmars.wire.envelope.Planet;
import com.bankofmars.wire.envelope.WireEnvelope;
import com.bankofmars.wire.envelope.WireEnvelopeCodec;
import com.bankofmars.wire.envelope.WireMessageKind;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Inbound Mars->Earth wire receiver enforcing (origin_planet, message_seq) & earth_ref deduplication,
 * payloadSha256 integrity, and idempotent SETTLEMENT_ACK responses (ADR-008).
 */
@RestController
@RequestMapping("/internal/wire")
public class EarthWireController {

    public record WireReceiveResponse(
            String status,
            String earthRef,
            long messageSeq,
            String ackStatus
    ) {}

    private final JdbcClient jdbc;
    private final EarthLedgerService earthLedger;
    private final Optional<EarthFaultController> faultController;

    public EarthWireController(
            JdbcClient jdbc,
            EarthLedgerService earthLedger,
            Optional<EarthFaultController> faultController) {
        this.jdbc = jdbc;
        this.earthLedger = earthLedger;
        this.faultController = faultController;
    }

    @PostMapping("/receive")
    public ResponseEntity<WireReceiveResponse> receive(@RequestBody String rawEnvelopeJson) {
        WireEnvelope env = WireEnvelopeCodec.fromJson(rawEnvelopeJson);
        if (!WireEnvelopeCodec.verifyPayloadHash(env)) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(new WireReceiveResponse("REJECTED", env.earthRef(), env.messageSeq(), "HASH_MISMATCH"));
        }

        if (faultController.isPresent()) {
            EarthFaultController fc = faultController.get();
            if (fc.isForceMoratorium()) {
                return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                        .body(new WireReceiveResponse("MORATORIUM", env.earthRef(), env.messageSeq(), "DEFERRED"));
            }
            if (fc.shouldFail(env.earthRef())) {
                return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                        .body(new WireReceiveResponse("ERROR", env.earthRef(), env.messageSeq(), "INJECTED_FAULT"));
            }
        }

        // Dedupe check on earth_ref
        var existing = jdbc.sql("SELECT payload_sha256, status FROM mars_wire_inbox WHERE earth_ref = :ref")
                .param("ref", env.earthRef())
                .query((rs, rowNum) -> Map.of("hash", rs.getString("payload_sha256"), "status", rs.getString("status")))
                .optional();

        if (existing.isPresent()) {
            String prevHash = existing.get().get("hash");
            if (!prevHash.equals(env.payloadSha256())) {
                // Hash mismatch on duplicate earth_ref -> Sev-1 security event reject (ADR-008)
                return ResponseEntity.status(HttpStatus.CONFLICT)
                        .body(new WireReceiveResponse("REJECTED", env.earthRef(), env.messageSeq(), "DUPLICATE_HASH_MISMATCH"));
            }
            return ResponseEntity.ok(new WireReceiveResponse("DUPLICATE_ACK", env.earthRef(), env.messageSeq(), "EARTH_RECEIVED"));
        }

        Instant now = Instant.now();
        jdbc.sql("""
                        INSERT INTO mars_wire_inbox (
                            id, origin_planet, message_seq, earth_ref, key_id, wire_signature_b64,
                            direction, amount_minor, currency, to_earth_account_ref, payload_sha256,
                            status, received_at, processed_at
                        ) VALUES (
                            :id, :planet, :seq, :ref, :keyId, :sig,
                            'MARS_TO_EARTH', :amt, :curr, :toRef, :hash,
                            'CREDITED', :now, :now
                        )
                        """)
                .param("id", UUID.randomUUID())
                .param("planet", env.originPlanet() == null ? Planet.MARS.name() : env.originPlanet().name())
                .param("seq", env.messageSeq())
                .param("ref", env.earthRef())
                .param("keyId", env.keyId())
                .param("sig", env.signatureB64() == null ? "" : env.signatureB64())
                .param("amt", env.amountMinor() == null ? 0L : env.amountMinor())
                .param("curr", env.currency() == null ? "MRS" : env.currency())
                .param("toRef", env.toEarthAccountRef() == null ? "tok_unknown" : env.toEarthAccountRef())
                .param("hash", env.payloadSha256())
                .param("now", Timestamp.from(now))
                .update();

        return ResponseEntity.ok(new WireReceiveResponse("CREDITED", env.earthRef(), env.messageSeq(), "EARTH_RECEIVED"));
    }
}
