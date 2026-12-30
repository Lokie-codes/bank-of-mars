package com.bankofmars.settlement.api;

import com.bankofmars.audit.AuditLogService;
import com.bankofmars.auth.security.AuthPrincipal;
import com.bankofmars.auth.security.OwnershipGuard;
import com.bankofmars.time.service.TimeAndLinkService;
import com.bankofmars.wire.crypto.Ed25519KeyCodec;
import com.bankofmars.wire.crypto.KeyRing;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.security.KeyPair;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Ed25519 PKI key ring status and rotation endpoints (ADR-008).
 * Guarantees >= 21-day VERIFY_ONLY overlap on outgoing keys to survive 14-sol solar conjunctions.
 */
@RestController
@RequestMapping("/api/v1/admin/keyring")
@Tag(name = "Admin — KeyRing PKI", description = "Ed25519 key ring inspection and >=21-day overlap rotation (ADR-008)")
public class KeyRingAdminController {

    public record SigningKeyDto(
            String keyId,
            String ownerPlanet,
            String algorithm,
            String publicKeyB64,
            String status,
            Instant validFrom,
            Instant verifyUntil,
            Instant createdAt
    ) {}

    public record KeyRingStatusResponse(
            List<SigningKeyDto> keys,
            int activeCount,
            int verifyOnlyCount,
            long minimumOverlapDays
    ) {}

    public record RotateKeyRequest(
            @NotBlank @Size(min = 10, max = 500) String reason
    ) {}

    public record RotateKeyResponse(
            SigningKeyDto newKey,
            int demotedPreviousKeys,
            long overlapDays
    ) {}

    private final JdbcClient jdbc;
    private final OwnershipGuard ownershipGuard;
    private final AuditLogService auditLog;
    private final TimeAndLinkService timeAndLink;
    private final Clock clock;

    public KeyRingAdminController(
            JdbcClient jdbc,
            OwnershipGuard ownershipGuard,
            AuditLogService auditLog,
            TimeAndLinkService timeAndLink,
            Clock clock) {
        this.jdbc = jdbc;
        this.ownershipGuard = ownershipGuard;
        this.auditLog = auditLog;
        this.timeAndLink = timeAndLink;
        this.clock = clock;
    }

    @GetMapping
    @Operation(summary = "List Mars and Earth Ed25519 public keys and overlap policy")
    public KeyRingStatusResponse listKeys() {
        ownershipGuard.requireAnyRole("OPS", "ADMIN", "AUDITOR");
        List<SigningKeyDto> keys = jdbc.sql("""
                        SELECT key_id, owner_planet, algorithm, public_key_b64, status,
                               valid_from, verify_until, created_at
                        FROM signing_keys
                        ORDER BY created_at DESC
                        """)
                .query((rs, rowNum) -> new SigningKeyDto(
                        rs.getString("key_id"),
                        rs.getString("owner_planet"),
                        rs.getString("algorithm"),
                        rs.getString("public_key_b64"),
                        rs.getString("status"),
                        rs.getTimestamp("valid_from").toInstant(),
                        rs.getTimestamp("verify_until").toInstant(),
                        rs.getTimestamp("created_at").toInstant()))
                .list();
        int active = (int) keys.stream().filter(k -> "ACTIVE".equals(k.status())).count();
        int verifyOnly = (int) keys.stream().filter(k -> "VERIFY_ONLY".equals(k.status())).count();
        return new KeyRingStatusResponse(keys, active, verifyOnly, KeyRing.MINIMUM_ROTATION_OVERLAP.toDays());
    }

    @PostMapping("/rotate")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    @Operation(summary = "Rotate active Mars Ed25519 signing key (ADMIN only)", description = "Demotes outgoing key to VERIFY_ONLY with >= 21-day overlap to survive 14-sol conjunctions.")
    public RotateKeyResponse rotateMarsKey(@Valid @RequestBody RotateKeyRequest req) {
        AuthPrincipal principal = ownershipGuard.requireAnyRole("ADMIN");
        Instant now = clock.instant();
        long msd = timeAndLink.assignValueDate(now).msdValueDate();
        Instant overlapUntil = now.plus(KeyRing.MINIMUM_ROTATION_OVERLAP).plus(Duration.ofDays(7));
        Instant newVerifyUntil = now.plus(Duration.ofDays(120));

        // Demote existing ACTIVE Mars keys to VERIFY_ONLY with >= 21-day overlap (ADR-008)
        int demoted = jdbc.sql("""
                        UPDATE signing_keys
                        SET status = 'VERIFY_ONLY',
                            verify_until = GREATEST(verify_until, :overlapUntil)
                        WHERE owner_planet = 'MARS' AND status = 'ACTIVE'
                        """)
                .param("overlapUntil", Timestamp.from(overlapUntil))
                .update();

        KeyPair kp = Ed25519KeyCodec.generateKeyPair();
        String pubB64 = Ed25519KeyCodec.encodePublicKey(kp.getPublic());
        String newKeyId = "mars-ed25519-" + now.getEpochSecond();

        jdbc.sql("""
                        INSERT INTO signing_keys (
                            key_id, owner_planet, algorithm, public_key_b64, status,
                            valid_from, verify_until, created_at
                        ) VALUES (
                            :keyId, 'MARS', 'Ed25519', :pub, 'ACTIVE',
                            :validFrom, :verifyUntil, :now
                        )
                        """)
                .param("keyId", newKeyId)
                .param("pub", pubB64)
                .param("validFrom", Timestamp.from(now))
                .param("verifyUntil", Timestamp.from(newVerifyUntil))
                .param("now", Timestamp.from(now))
                .update();

        auditLog.record(principal.userId(), "ADMIN", "KEYRING_ROTATED", "SIGNING_KEY", newKeyId,
                Map.of("demotedCount", demoted),
                Map.of("newKeyId", newKeyId, "status", "ACTIVE", "ownerPlanet", "MARS"),
                req.reason(), msd, now);

        SigningKeyDto created = new SigningKeyDto(
                newKeyId, "MARS", "Ed25519", pubB64, "ACTIVE", now, newVerifyUntil, now);
        return new RotateKeyResponse(created, demoted, Duration.between(now, overlapUntil).toDays());
    }
}
