package com.bankofmars.ledger.idempotency;

import com.bankofmars.config.BomProperties;
import com.bankofmars.shared.error.DomainException;
import com.bankofmars.shared.error.ErrorCode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * User-scoped idempotency lifecycle (ADR-006):
 * - Primary key (user_id, key) — zero cross-user collisions.
 * - Two-phase IN_PROGRESS -> COMPLETED inside the money-moving commit.
 * - >= 30-day TTL spanning a 14-sol conjunction blackout + drain buffer.
 * - Correctness lives strictly in PostgreSQL (zero correctness dependency on Redis).
 */
@Service
public class IdempotencyService {

    private static final HexFormat HEX = HexFormat.of();

    public record ClaimOutcome(boolean claimed, Integer replayStatus, String replayBodyJson) {}

    public record ExistingRow(
            String requestHash,
            String status,
            Integer responseStatus,
            String responseBody,
            Instant lockedUntil
    ) {}

    private final JdbcClient jdbc;
    private final BomProperties.IdempotencyProperties props;
    private final Clock clock;

    public IdempotencyService(JdbcClient jdbc, BomProperties properties, Clock clock) {
        this.jdbc = jdbc;
        this.props = properties.idempotency();
        this.clock = clock;
    }

    public String computeRequestHash(String method, String path, String canonicalBodyJson) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            String material = method + "\n" + path + "\n" + (canonicalBodyJson == null ? "" : canonicalBodyJson);
            return HEX.formatHex(md.digest(material.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    /**
     * Attempts to claim {@code (userId, key)} in its own short transaction (REQUIRES_NEW)
     * so concurrent duplicate POSTs immediately observe IN_PROGRESS instead of racing.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public ClaimOutcome claim(UUID userId, String key, String httpMethod, String requestPath, String requestHash) {
        Instant now = clock.instant();
        Instant lockedUntil = now.plus(Duration.ofSeconds(props.inProgressLeaseSeconds()));
        Instant expiresAt = now.plus(Duration.ofDays(props.ttlDays()));

        int inserted = jdbc.sql("""
                        INSERT INTO idempotency_keys (
                            user_id, key, http_method, request_path, request_hash,
                            status, locked_until, expires_at, created_at
                        ) VALUES (
                            :uid, :key, :method, :path, :hash,
                            'IN_PROGRESS', :lockedUntil, :expiresAt, :now
                        )
                        ON CONFLICT (user_id, key) DO NOTHING
                        """)
                .param("uid", userId)
                .param("key", key)
                .param("method", httpMethod)
                .param("path", requestPath)
                .param("hash", requestHash)
                .param("lockedUntil", Timestamp.from(lockedUntil))
                .param("expiresAt", Timestamp.from(expiresAt))
                .param("now", Timestamp.from(now))
                .update();

        if (inserted == 1) {
            return new ClaimOutcome(true, null, null);
        }

        ExistingRow existing = jdbc.sql("""
                        SELECT request_hash, status, response_status, response_body::text, locked_until
                        FROM idempotency_keys
                        WHERE user_id = :uid AND key = :key
                        FOR UPDATE
                        """)
                .param("uid", userId)
                .param("key", key)
                .query((rs, rowNum) -> {
                    Timestamp lu = rs.getTimestamp("locked_until");
                    return new ExistingRow(
                            rs.getString("request_hash"),
                            rs.getString("status"),
                            (Integer) rs.getObject("response_status"),
                            rs.getString("response_body"),
                            lu == null ? null : lu.toInstant());
                })
                .single();

        if (!existing.requestHash().equals(requestHash)) {
            throw new DomainException(
                    ErrorCode.IDEMPOTENCY_CONFLICT,
                    "Idempotency-Key already used with a different request payload");
        }
        if ("COMPLETED".equals(existing.status())) {
            return new ClaimOutcome(false, existing.responseStatus(), existing.responseBody());
        }
        // Stale crashed attempt whose lease expired: re-claim atomically
        if (existing.lockedUntil() != null && !existing.lockedUntil().isAfter(now)) {
            jdbc.sql("""
                            UPDATE idempotency_keys
                            SET locked_until = :lockedUntil
                            WHERE user_id = :uid AND key = :key AND status = 'IN_PROGRESS'
                            """)
                    .param("lockedUntil", Timestamp.from(lockedUntil))
                    .param("uid", userId)
                    .param("key", key)
                    .update();
            return new ClaimOutcome(true, null, null);
        }
        throw DomainException.idempotencyInProgress("A request with this Idempotency-Key is currently in progress", 2);
    }

    /** Marks row COMPLETED inside the SAME commit as the money-moving transaction. */
    public void completeInCurrentTx(UUID userId, String key, int responseStatus, String responseBodyJson) {
        int updated = jdbc.sql("""
                        UPDATE idempotency_keys
                        SET status = 'COMPLETED',
                            response_status = :status,
                            response_body = CAST(:body AS jsonb),
                            locked_until = NULL
                        WHERE user_id = :uid AND key = :key
                        """)
                .param("status", responseStatus)
                .param("body", responseBodyJson)
                .param("uid", userId)
                .param("key", key)
                .update();
        if (updated != 1) {
            throw new IllegalStateException("Expected idempotency row to exist when completing key=" + key);
        }
    }

    /** Releases IN_PROGRESS lock on failure/rollback so client can safely retry. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void releaseOnFailure(UUID userId, String key) {
        jdbc.sql("""
                        DELETE FROM idempotency_keys
                        WHERE user_id = :uid AND key = :key AND status = 'IN_PROGRESS'
                        """)
                .param("uid", userId)
                .param("key", key)
                .update();
    }

    public int purgeExpiredBatch(int batchSize) {
        Instant now = clock.instant();
        return jdbc.sql("""
                        DELETE FROM idempotency_keys
                        WHERE (user_id, key) IN (
                            SELECT user_id, key FROM idempotency_keys
                            WHERE expires_at < :now
                            LIMIT :batch
                        )
                        """)
                .param("now", Timestamp.from(now))
                .param("batch", batchSize)
                .update();
    }

    public Optional<ExistingRow> find(UUID userId, String key) {
        return jdbc.sql("""
                        SELECT request_hash, status, response_status, response_body::text, locked_until
                        FROM idempotency_keys
                        WHERE user_id = :uid AND key = :key
                        """)
                .param("uid", userId)
                .param("key", key)
                .query((rs, rowNum) -> {
                    Timestamp lu = rs.getTimestamp("locked_until");
                    return new ExistingRow(
                            rs.getString("request_hash"),
                            rs.getString("status"),
                            (Integer) rs.getObject("response_status"),
                            rs.getString("response_body"),
                            lu == null ? null : lu.toInstant());
                })
                .optional();
    }
}
