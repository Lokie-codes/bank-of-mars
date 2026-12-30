package com.bankofmars.earth.wire;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Optionally registers a trusted Mars Ed25519 public key into {@code earth_signing_keys} at startup
 * when {@code EARTH_TRUSTED_MARS_KEY_ID} and {@code EARTH_TRUSTED_MARS_PUBLIC_KEY_B64} are supplied.
 * Enables strict {@code earth.require-known-key=true} verification without cross-DB access.
 */
@Component
public class EarthTrustedKeyBootstrap implements ApplicationRunner {

    private static final Logger LOG = LoggerFactory.getLogger(EarthTrustedKeyBootstrap.class);

    private final JdbcClient jdbc;
    private final String trustedKeyId;
    private final String trustedPublicKeyB64;

    public EarthTrustedKeyBootstrap(
            JdbcClient jdbc,
            @Value("${earth.trusted-mars-key-id:}") String trustedKeyId,
            @Value("${earth.trusted-mars-public-key-b64:}") String trustedPublicKeyB64) {
        this.jdbc = jdbc;
        this.trustedKeyId = trustedKeyId;
        this.trustedPublicKeyB64 = trustedPublicKeyB64;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (trustedKeyId == null || trustedKeyId.isBlank()
                || trustedPublicKeyB64 == null || trustedPublicKeyB64.isBlank()) {
            return;
        }
        Instant now = Instant.now();
        Instant verifyUntil = now.plus(Duration.ofDays(365));
        jdbc.sql("""
                        INSERT INTO earth_signing_keys (
                            key_id, owner_planet, algorithm, public_key_b64, status,
                            valid_from, verify_until, created_at
                        ) VALUES (
                            :keyId, 'MARS', 'Ed25519', :pub, 'ACTIVE',
                            :vf, :vu, :now
                        )
                        ON CONFLICT (key_id) DO UPDATE
                        SET public_key_b64 = EXCLUDED.public_key_b64,
                            status = 'ACTIVE',
                            verify_until = GREATEST(earth_signing_keys.verify_until, EXCLUDED.verify_until)
                        """)
                .param("keyId", trustedKeyId.trim())
                .param("pub", trustedPublicKeyB64.trim())
                .param("vf", Timestamp.from(now.minus(Duration.ofMinutes(5))))
                .param("vu", Timestamp.from(verifyUntil))
                .param("now", Timestamp.from(now))
                .update();
        LOG.info("Registered trusted Mars Ed25519 public key keyId={}", trustedKeyId.trim());
    }
}
