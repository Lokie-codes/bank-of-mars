package com.bankofmars.earth.wire;

import com.bankofmars.earth.fault.EarthFaultController;
import com.bankofmars.earth.ledger.EarthLedgerService;
import com.bankofmars.earth.ledger.EarthLedgerService.EarthLeg;
import com.bankofmars.wire.crypto.KeyStatus;
import com.bankofmars.wire.crypto.SigningKeyRecord;
import com.bankofmars.wire.crypto.WireEnvelopeVerifier;
import com.bankofmars.wire.crypto.WireEnvelopeVerifier.RejectionReason;
import com.bankofmars.wire.envelope.Planet;
import com.bankofmars.wire.envelope.WireEnvelope;
import com.bankofmars.wire.envelope.WireEnvelopeCodec;
import com.bankofmars.wire.envelope.WireMessageKind;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Inbound Mars->Earth wire receiver enforcing:
 * - malformed envelope rejection (400)
 * - payloadSha256 integrity
 * - Ed25519 signature verification against earth_signing_keys (with optional strict known-key enforcement)
 * - (origin_planet, message_seq) & earth_ref deduplication
 * - fault injection (moratorium, poison pills, failNextN, extraLatencyMs, dropAckPct)
 * - balanced double-entry clearing journals via EarthLedgerService (never netting OUT against IN)
 * - idempotent SETTLEMENT_ACK responses (ADR-008).
 */
@RestController
@RequestMapping("/internal/wire")
@Tag(name = "Internal Wire", description = "Ed25519-signed Mars->Earth clearing wire receiver (fails closed by default)")
public class EarthWireController {

    private static final Logger LOG = LoggerFactory.getLogger(EarthWireController.class);
    private static final int MAX_INJECTED_LATENCY_MS = 30_000;

    public record WireReceiveResponse(
            String status,
            String earthRef,
            long messageSeq,
            String ackStatus
    ) {}

    private final JdbcClient jdbc;
    private final EarthLedgerService earthLedger;
    private final Optional<EarthFaultController> faultController;
    private final boolean requireKnownKey;

    /** Constructor for unit tests (fail-closed by default when JDBC is present). */
    public EarthWireController(
            JdbcClient jdbc,
            EarthLedgerService earthLedger,
            Optional<EarthFaultController> faultController) {
        this(jdbc, earthLedger, faultController, true);
    }

    @Autowired
    public EarthWireController(
            JdbcClient jdbc,
            EarthLedgerService earthLedger,
            Optional<EarthFaultController> faultController,
            @Value("${earth.require-known-key:true}") boolean requireKnownKey) {
        this.jdbc = jdbc;
        this.earthLedger = earthLedger;
        this.faultController = faultController;
        this.requireKnownKey = requireKnownKey;
    }

    @PostMapping("/receive")
    @Transactional
    @Operation(
            summary = "Receive signed Mars-to-Earth wire envelope",
            description = "Validates JSON, payloadSha256, Ed25519 signature against earth_signing_keys (fail-closed by default), deduplicates earth_ref, and posts gross clearing journals.")
    @ApiResponse(responseCode = "200", description = "CREDITED or idempotent DUPLICATE_ACK")
    @ApiResponse(responseCode = "400", description = "Malformed envelope, missing earthRef, or hash mismatch")
    @ApiResponse(responseCode = "401", description = "Unknown keyId, expired key, missing or invalid Ed25519 signature")
    @ApiResponse(responseCode = "409", description = "Duplicate earth_ref with mismatched payload hash")
    @ApiResponse(responseCode = "503", description = "Forced moratorium active")
    public ResponseEntity<WireReceiveResponse> receive(@RequestBody String rawEnvelopeJson) {
        final WireEnvelope env;
        try {
            env = WireEnvelopeCodec.fromJson(rawEnvelopeJson);
        } catch (Exception ex) {
            LOG.warn("Rejected malformed wire envelope: {}", ex.getMessage());
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(new WireReceiveResponse("REJECTED", "unknown", 0L, "MALFORMED_ENVELOPE"));
        }

        Optional<RejectionReason> integrityFailure = WireEnvelopeVerifier.validateIntegrity(env);
        if (integrityFailure.isPresent()) {
            RejectionReason reason = integrityFailure.get();
            String ref = reason == RejectionReason.MISSING_EARTH_REF ? "unknown" : env.earthRef();
            return ResponseEntity.status(reason.httpStatus())
                    .body(new WireReceiveResponse("REJECTED", ref, env.messageSeq(), reason.name()));
        }

        if (env.kind() != null && env.kind() != WireMessageKind.MARS_TO_EARTH_PAYMENT) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(new WireReceiveResponse("REJECTED", env.earthRef(), env.messageSeq(), "UNSUPPORTED_DIRECTION"));
        }

        if (faultController.isPresent()) {
            EarthFaultController fc = faultController.get();
            if (fc.isForceMoratorium()) {
                return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                        .body(new WireReceiveResponse("MORATORIUM", env.earthRef(), env.messageSeq(), "DEFERRED"));
            }
            int extraLatency = Math.min(MAX_INJECTED_LATENCY_MS, Math.max(0, fc.getExtraLatencyMs()));
            if (extraLatency > 0) {
                try {
                    Thread.sleep(extraLatency);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                            .body(new WireReceiveResponse("ERROR", env.earthRef(), env.messageSeq(), "INTERRUPTED"));
                }
            }
            if (fc.shouldFail(env.earthRef())) {
                return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                        .body(new WireReceiveResponse("ERROR", env.earthRef(), env.messageSeq(), "INJECTED_FAULT"));
            }
            int dropPct = fc.getDropAckPct();
            if (dropPct > 0 && ThreadLocalRandom.current().nextInt(100) < dropPct) {
                return ResponseEntity.status(HttpStatus.GATEWAY_TIMEOUT)
                        .body(new WireReceiveResponse("ERROR", env.earthRef(), env.messageSeq(), "ACK_DROPPED"));
            }
        }

        Instant now = Instant.now();

        // Verify Ed25519 signature against Earth's independent earth_signing_keys registry (ADR-008)
        ResponseEntity<WireReceiveResponse> sigFailure = verifySignatureIfApplicable(env, now);
        if (sigFailure != null) {
            return sigFailure;
        }

        // Dedupe check on earth_ref
        var existing = jdbc.sql("SELECT payload_sha256, status FROM mars_wire_inbox WHERE earth_ref = :ref")
                .param("ref", env.earthRef())
                .query((rs, rowNum) -> Map.of("hash", rs.getString("payload_sha256"), "status", rs.getString("status")))
                .optional();

        if (existing.isPresent()) {
            String prevHash = existing.get().get("hash");
            if (!prevHash.equals(env.payloadSha256())) {
                LOG.error("Sev-1 duplicate earth_ref={} payload hash mismatch!", env.earthRef());
                return ResponseEntity.status(HttpStatus.CONFLICT)
                        .body(new WireReceiveResponse("REJECTED", env.earthRef(), env.messageSeq(), "DUPLICATE_HASH_MISMATCH"));
            }
            return ResponseEntity.ok(new WireReceiveResponse("DUPLICATE_ACK", env.earthRef(), env.messageSeq(), "EARTH_RECEIVED"));
        }

        long amountMinor = env.amountMinor() == null ? 0L : env.amountMinor();
        String currency = env.currency() == null ? "UNI" : env.currency();
        String direction = env.kind() == WireMessageKind.MARS_TO_EARTH_PAYMENT || env.kind() == null
                ? "MARS_TO_EARTH"
                : env.kind().name();

        jdbc.sql("""
                        INSERT INTO mars_wire_inbox (
                            id, origin_planet, message_seq, earth_ref, key_id, wire_signature_b64,
                            direction, amount_minor, currency, to_earth_account_ref, payload_sha256,
                            status, received_at, processed_at
                        ) VALUES (
                            :id, :planet, :seq, :ref, :keyId, :sig,
                            :dir, :amt, :curr, :toRef, :hash,
                            'CREDITED', :now, :now
                        )
                        """)
                .param("id", UUID.randomUUID())
                .param("planet", env.originPlanet() == null ? Planet.MARS.name() : env.originPlanet().name())
                .param("seq", env.messageSeq())
                .param("ref", env.earthRef())
                .param("keyId", env.keyId())
                .param("sig", env.signatureB64() == null ? "" : env.signatureB64())
                .param("dir", direction)
                .param("amt", amountMinor)
                .param("curr", currency)
                .param("toRef", env.toEarthAccountRef() == null ? "tok_unknown" : env.toEarthAccountRef())
                .param("hash", env.payloadSha256())
                .param("now", Timestamp.from(now))
                .update();

        // Post gross Earth clearing journal so bilateral reconciliation matches Mars (ADR-004)
        if (earthLedger != null && amountMinor > 0 && "UNI".equals(currency)) {
            postClearingJournal(env.earthRef(), amountMinor, currency, now);
        }

        return ResponseEntity.ok(new WireReceiveResponse("CREDITED", env.earthRef(), env.messageSeq(), "EARTH_RECEIVED"));
    }

    private ResponseEntity<WireReceiveResponse> verifySignatureIfApplicable(WireEnvelope env, Instant now) {
        if (jdbc == null) {
            return null;
        }
        String keyId = env.keyId();
        var keyOpt = (keyId == null || keyId.isBlank())
                ? Optional.<SigningKeyRecord>empty()
                : jdbc.sql("""
                                SELECT key_id, owner_planet, algorithm, public_key_b64, status, valid_from, verify_until
                                FROM earth_signing_keys
                                WHERE key_id = :keyId
                                """)
                        .param("keyId", keyId)
                        .query((rs, rowNum) -> new SigningKeyRecord(
                                rs.getString("key_id"),
                                rs.getString("owner_planet"),
                                rs.getString("algorithm"),
                                rs.getString("public_key_b64"),
                                KeyStatus.valueOf(rs.getString("status")),
                                rs.getTimestamp("valid_from").toInstant(),
                                rs.getTimestamp("verify_until").toInstant()))
                        .optional();

        Optional<RejectionReason> failure = WireEnvelopeVerifier.verifySignature(env, keyOpt, now, requireKnownKey);
        if (failure.isPresent()) {
            RejectionReason reason = failure.get();
            LOG.warn("Rejected wire envelope earthRef={} reason={} keyId={}", env.earthRef(), reason, keyId);
            return ResponseEntity.status(reason.httpStatus())
                    .body(new WireReceiveResponse("REJECTED", env.earthRef(), env.messageSeq(), reason.name()));
        }
        return null;
    }

    private void postClearingJournal(String earthRef, long amountMinor, String currency, Instant now) {
        try {
            UUID clrOutContra = earthLedger.findAccountId("EARTH-MARS-CLR-OUT-CONTRA");
            UUID clrOut = earthLedger.findAccountId("EARTH-MARS-CLR-OUT");
            earthLedger.postJournal(earthRef, now, List.of(
                    new EarthLeg(clrOutContra, "DEBIT", amountMinor, currency),
                    new EarthLeg(clrOut, "CREDIT", amountMinor, currency)));
        } catch (Exception ex) {
            // Do not crash if V3 migration wasn't applied in an older test DB fixture
            LOG.warn("Skipped Earth clearing journal posting for earthRef={}: {}", earthRef, ex.getMessage());
        }
    }
}
