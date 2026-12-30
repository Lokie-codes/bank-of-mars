package com.bankofmars.settlement.wire;

import com.bankofmars.settlement.wire.SettlementAckService.SettlementAckOutcome;
import com.bankofmars.wire.crypto.KeyStatus;
import com.bankofmars.wire.crypto.SigningKeyRecord;
import com.bankofmars.wire.crypto.WireEnvelopeVerifier;
import com.bankofmars.wire.crypto.WireEnvelopeVerifier.RejectionReason;
import com.bankofmars.wire.envelope.WireEnvelope;
import com.bankofmars.wire.envelope.WireEnvelopeCodec;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Inbound Mars ACK endpoint accepting verified canonical WireEnvelope v1 payloads
 * from the Earth correspondent service (ADR-008).
 *
 * <p>Verifies malformed envelopes (400), {@code payloadSha256} integrity (400), and
 * Ed25519 signatures against {@code signing_keys} (401; fails closed by default when
 * {@code mars.wire.require-known-key=true}).
 */
@RestController
@RequestMapping("/internal/wire")
@Tag(name = "Internal Wire", description = "Interplanetary Ed25519-signed wire endpoints (service-to-service)")
public class MarsWireAckController {

    private static final Logger LOG = LoggerFactory.getLogger(MarsWireAckController.class);

    private final SettlementAckService ackService;
    private final JdbcClient jdbc;
    private final Clock clock;
    private final boolean requireKnownKey;

    /** Backwards-compatible constructor for direct unit tests (fail-closed when jdbc is provided). */
    public MarsWireAckController(SettlementAckService ackService) {
        this(ackService, null, null, true);
    }

    @Autowired
    public MarsWireAckController(
            SettlementAckService ackService,
            JdbcClient jdbc,
            Clock clock,
            @Value("${mars.wire.require-known-key:true}") boolean requireKnownKey) {
        this.ackService = ackService;
        this.jdbc = jdbc;
        this.clock = clock;
        this.requireKnownKey = requireKnownKey;
    }

    @PostMapping("/ack")
    @Operation(
            summary = "Receive signed Earth settlement acknowledgement",
            description = "Verifies SHA-256 payload integrity and Ed25519 signature against Earth's active/VERIFY_ONLY key in signing_keys before closing clearing obligations.")
    @ApiResponse(responseCode = "200", description = "ACK processed or idempotently ignored")
    @ApiResponse(responseCode = "400", description = "Malformed envelope, missing earthRef, or SHA-256 mismatch")
    @ApiResponse(responseCode = "401", description = "Unknown keyId, expired key, missing or invalid Ed25519 signature")
    public ResponseEntity<SettlementAckOutcome> receiveAck(@RequestBody String rawEnvelopeJson) {
        final WireEnvelope env;
        try {
            env = WireEnvelopeCodec.fromJson(rawEnvelopeJson);
        } catch (Exception ex) {
            LOG.warn("Rejected malformed wire ACK envelope: {}", ex.getMessage());
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(new SettlementAckOutcome(false, "unknown", "MALFORMED_ENVELOPE"));
        }

        Optional<RejectionReason> integrityFailure = WireEnvelopeVerifier.validateIntegrity(env);
        if (integrityFailure.isPresent()) {
            RejectionReason reason = integrityFailure.get();
            String ref = reason == RejectionReason.MISSING_EARTH_REF ? "unknown" : env.earthRef();
            return ResponseEntity.status(reason.httpStatus())
                    .body(new SettlementAckOutcome(false, ref, reason.name()));
        }

        ResponseEntity<SettlementAckOutcome> sigFailure = verifySignature(env, clock == null ? null : clock.instant());
        if (sigFailure != null) {
            return sigFailure;
        }

        SettlementAckOutcome outcome = ackService.settleOnVerifiedAck(env.earthRef(), env.ackStatus());
        return ResponseEntity.ok(outcome);
    }

    private ResponseEntity<SettlementAckOutcome> verifySignature(WireEnvelope env, Instant now) {
        if (jdbc == null) {
            return null;
        }
        String keyId = env.keyId();
        Optional<SigningKeyRecord> keyOpt = (keyId == null || keyId.isBlank())
                ? Optional.empty()
                : jdbc.sql("""
                                SELECT key_id, owner_planet, algorithm, public_key_b64, status, valid_from, verify_until
                                FROM signing_keys
                                WHERE key_id = :keyId AND owner_planet = 'EARTH'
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
            LOG.warn("Rejected wire ACK earthRef={} reason={} Earth keyId={}", env.earthRef(), reason, keyId);
            return ResponseEntity.status(reason.httpStatus())
                    .body(new SettlementAckOutcome(false, env.earthRef(), reason.name()));
        }
        return null;
    }
}
