package com.bankofmars.auth.repo;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class RefreshTokenRepository {

    public record RefreshTokenRecord(
            UUID id,
            UUID userId,
            UUID familyId,
            String tokenHash,
            String deviceId,
            Instant expiresAt,
            Instant revokedAt,
            UUID replacedBy
    ) {}

    private final JdbcClient jdbc;

    public RefreshTokenRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public UUID insert(UUID userId, UUID familyId, String tokenHash, String deviceId,
                       Instant expiresAt, Instant now) {
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                        INSERT INTO refresh_tokens (
                            id, user_id, family_id, token_hash, device_id, expires_at, created_at
                        ) VALUES (
                            :id, :uid, :fid, :hash, :dev, :exp, :now
                        )
                        """)
                .param("id", id)
                .param("uid", userId)
                .param("fid", familyId)
                .param("hash", tokenHash)
                .param("dev", deviceId)
                .param("exp", Timestamp.from(expiresAt))
                .param("now", Timestamp.from(now))
                .update();
        return id;
    }

    public Optional<RefreshTokenRecord> findByHashForUpdate(String tokenHash) {
        return jdbc.sql("""
                        SELECT id, user_id, family_id, token_hash, device_id, expires_at, revoked_at, replaced_by
                        FROM refresh_tokens
                        WHERE token_hash = :hash
                        FOR UPDATE
                        """)
                .param("hash", tokenHash)
                .query((rs, rowNum) -> {
                    Timestamp revoked = rs.getTimestamp("revoked_at");
                    return new RefreshTokenRecord(
                            rs.getObject("id", UUID.class),
                            rs.getObject("user_id", UUID.class),
                            rs.getObject("family_id", UUID.class),
                            rs.getString("token_hash"),
                            rs.getString("device_id"),
                            rs.getTimestamp("expires_at").toInstant(),
                            revoked == null ? null : revoked.toInstant(),
                            rs.getObject("replaced_by", UUID.class));
                })
                .optional();
    }

    public void markRotated(UUID oldId, UUID newId, Instant now) {
        jdbc.sql("""
                        UPDATE refresh_tokens
                        SET revoked_at = :now, replaced_by = :newId
                        WHERE id = :oldId
                        """)
                .param("now", Timestamp.from(now))
                .param("newId", newId)
                .param("oldId", oldId)
                .update();
    }

    public int revokeFamily(UUID familyId, Instant now) {
        return jdbc.sql("""
                        UPDATE refresh_tokens
                        SET revoked_at = :now
                        WHERE family_id = :fid AND revoked_at IS NULL
                        """)
                .param("now", Timestamp.from(now))
                .param("fid", familyId)
                .update();
    }

    public int revokeAllForUser(UUID userId, Instant now) {
        return jdbc.sql("""
                        UPDATE refresh_tokens
                        SET revoked_at = :now
                        WHERE user_id = :uid AND revoked_at IS NULL
                        """)
                .param("now", Timestamp.from(now))
                .param("uid", userId)
                .update();
    }
}
