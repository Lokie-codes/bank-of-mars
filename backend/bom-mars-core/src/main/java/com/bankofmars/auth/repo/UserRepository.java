package com.bankofmars.auth.repo;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class UserRepository {

    public record UserRecord(
            UUID id,
            String email,
            String passwordHash,
            String residence,
            String colonyCode,
            String status,
            int failedLoginCount,
            Instant lockedUntil
    ) {}

    private final JdbcClient jdbc;

    public UserRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<UserRecord> findByEmail(String email) {
        return jdbc.sql("""
                        SELECT id, email, password_hash, residence, colony_code, status,
                               failed_login_count, locked_until
                        FROM users
                        WHERE email = :email
                        """)
                .param("email", email)
                .query((rs, rowNum) -> {
                    Timestamp locked = rs.getTimestamp("locked_until");
                    return new UserRecord(
                            rs.getObject("id", UUID.class),
                            rs.getString("email"),
                            rs.getString("password_hash"),
                            rs.getString("residence"),
                            rs.getString("colony_code"),
                            rs.getString("status"),
                            rs.getInt("failed_login_count"),
                            locked == null ? null : locked.toInstant());
                })
                .optional();
    }

    public Optional<UserRecord> findById(UUID id) {
        return jdbc.sql("""
                        SELECT id, email, password_hash, residence, colony_code, status,
                               failed_login_count, locked_until
                        FROM users
                        WHERE id = :id
                        """)
                .param("id", id)
                .query((rs, rowNum) -> {
                    Timestamp locked = rs.getTimestamp("locked_until");
                    return new UserRecord(
                            rs.getObject("id", UUID.class),
                            rs.getString("email"),
                            rs.getString("password_hash"),
                            rs.getString("residence"),
                            rs.getString("colony_code"),
                            rs.getString("status"),
                            rs.getInt("failed_login_count"),
                            locked == null ? null : locked.toInstant());
                })
                .optional();
    }

    public boolean existsByEmail(String email) {
        return Boolean.TRUE.equals(jdbc.sql("SELECT EXISTS (SELECT 1 FROM users WHERE email = :email)")
                .param("email", email)
                .query(Boolean.class)
                .single());
    }

    public boolean existsByPhone(String phoneE164) {
        if (phoneE164 == null || phoneE164.isBlank()) {
            return false;
        }
        return Boolean.TRUE.equals(jdbc.sql("SELECT EXISTS (SELECT 1 FROM users WHERE phone_e164 = :phone)")
                .param("phone", phoneE164)
                .query(Boolean.class)
                .single());
    }

    public UUID insertUser(String email, String phoneE164, String passwordHash, String residence,
                           String colonyCode, String earthTimezone, String status, Instant now) {
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                        INSERT INTO users (
                            id, email, phone_e164, password_hash, residence, colony_code, earth_timezone,
                            status, created_at, updated_at
                        ) VALUES (
                            :id, :email, :phone, :hash, :residence, :colony, :tz,
                            :status, :now, :now
                        )
                        """)
                .param("id", id)
                .param("email", email)
                .param("phone", phoneE164)
                .param("hash", passwordHash)
                .param("residence", residence)
                .param("colony", colonyCode)
                .param("tz", earthTimezone)
                .param("status", status)
                .param("now", Timestamp.from(now))
                .update();
        return id;
    }

    public void grantRole(UUID userId, String role, UUID grantedBy, Instant now) {
        jdbc.sql("""
                        INSERT INTO user_roles (user_id, role, granted_by, granted_at)
                        VALUES (:uid, :role, :grantedBy, :now)
                        ON CONFLICT (user_id, role) DO NOTHING
                        """)
                .param("uid", userId)
                .param("role", role)
                .param("grantedBy", grantedBy)
                .param("now", Timestamp.from(now))
                .update();
    }

    public Set<String> findRoles(UUID userId) {
        return new HashSet<>(jdbc.sql("SELECT role FROM user_roles WHERE user_id = :uid")
                .param("uid", userId)
                .query(String.class)
                .list());
    }

    public void recordFailedLogin(UUID userId, int newCount, Instant lockedUntil, Instant now) {
        jdbc.sql("""
                        UPDATE users
                        SET failed_login_count = :count,
                            locked_until = :lockedUntil,
                            updated_at = :now
                        WHERE id = :id
                        """)
                .param("count", newCount)
                .param("lockedUntil", lockedUntil == null ? null : Timestamp.from(lockedUntil))
                .param("now", Timestamp.from(now))
                .param("id", userId)
                .update();
    }

    public void resetFailedLogins(UUID userId, Instant now) {
        jdbc.sql("""
                        UPDATE users
                        SET failed_login_count = 0, locked_until = NULL, updated_at = :now
                        WHERE id = :id
                        """)
                .param("now", Timestamp.from(now))
                .param("id", userId)
                .update();
    }
}
