package com.bankofmars.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.bankofmars.auth.api.AuthService;
import com.bankofmars.auth.repo.RefreshTokenRepository;
import com.bankofmars.auth.repo.UserRepository;
import com.bankofmars.auth.token.JwtTokenService;
import com.bankofmars.auth.token.OpaqueTokenGenerator;
import com.bankofmars.auth.token.PasswordHasher;
import com.bankofmars.config.BomProperties;
import com.bankofmars.shared.error.DomainException;
import com.bankofmars.shared.error.ErrorCode;
import com.bankofmars.support.BaseIntegrationTest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * End-to-end PostgreSQL 16 authentication, lockout, refresh rotation, and token-reuse family revocation tests.
 */
class AuthFlowIT extends BaseIntegrationTest {

    private static final Instant BASE_NOW = Instant.parse("2026-12-26T12:00:00Z");

    private AuthService buildAuth(Clock clock) {
        BomProperties props = new BomProperties(
                new BomProperties.LedgerProperties(1, 1_000_000_000L, 50L, 150L, 150L),
                new BomProperties.DbProperties("3s", "5s"),
                new BomProperties.SettlementProperties(50, 100, 10, 60, List.of(4, 3, 2, 1), "http://localhost:8081", false),
                new BomProperties.AuthProperties("https://mars.test", 900, 30, 5, 15, true, 60, 120),
                new BomProperties.IdempotencyProperties(30, 30),
                new BomProperties.PrngProperties(42L),
                new BomProperties.TracingProperties(1.0));
        return new AuthService(
                new UserRepository(appJdbc()),
                new RefreshTokenRepository(appJdbc()),
                new PasswordHasher(),
                new JwtTokenService(props, clock),
                new OpaqueTokenGenerator(),
                props,
                clock);
    }

    @Test
    void registerLoginRefreshRotateAndDetectTokenReuseRevokingEntireFamily() {
        Clock clock = Clock.fixed(BASE_NOW, ZoneOffset.UTC);
        AuthService auth = buildAuth(clock);
        String email = "pilot-" + UUID.randomUUID() + "@mars.local";
        String password = "MartianPassword!2026";

        // MARS resident without colonyCode must be rejected
        assertThatThrownBy(() -> auth.register(email, password, null, "MARS", null, null))
                .isInstanceOf(DomainException.class)
                .extracting("code").isEqualTo(ErrorCode.VALIDATION_FAILED);

        auth.register(email, password, "+447700900123", "MARS", "GALE", null);
        // Anti-enumeration: duplicate register silently succeeds without overwriting user
        auth.register(email, "OtherPassword!2026", null, "MARS", "HELLAS", null);

        var pair1 = auth.login(email, password, "rover-pad-1");
        assertThat(pair1.accessToken()).isNotBlank();
        assertThat(pair1.refreshToken()).isNotBlank();
        assertThat(pair1.tokenType()).isEqualTo("Bearer");
        assertThat(pair1.expiresInSeconds()).isEqualTo(900);

        // Rotate once -> pair2 valid
        var pair2 = auth.refresh(pair1.refreshToken());
        assertThat(pair2.refreshToken()).isNotEqualTo(pair1.refreshToken());

        // Replay old revoked refresh token -> TOKEN_REUSE_DETECTED and revokes ENTIRE family!
        assertThatThrownBy(() -> auth.refresh(pair1.refreshToken()))
                .isInstanceOf(DomainException.class)
                .extracting("code").isEqualTo(ErrorCode.TOKEN_REUSE_DETECTED);

        // Now even pair2 must be rejected because its family was revoked!
        assertThatThrownBy(() -> auth.refresh(pair2.refreshToken()))
                .isInstanceOf(DomainException.class)
                .extracting("code").isEqualTo(ErrorCode.TOKEN_REUSE_DETECTED);

        // Fresh login after reuse works, and logout revokes all tokens
        var pair3 = auth.login(email, password, "rover-pad-2");
        UUID userId = ownerJdbc().sql("SELECT id FROM users WHERE email = :e").param("e", email).query(UUID.class).single();
        auth.logout(userId);
        assertThatThrownBy(() -> auth.refresh(pair3.refreshToken()))
                .isInstanceOf(DomainException.class)
                .extracting("code").isEqualTo(ErrorCode.TOKEN_REUSE_DETECTED);
    }

    @Test
    void locksAccountAfterFiveFailedLoginsAndRejectsExpiredRefreshToken() {
        Clock clock = Clock.fixed(BASE_NOW, ZoneOffset.UTC);
        AuthService auth = buildAuth(clock);
        String email = "lockout-" + UUID.randomUUID() + "@mars.local";
        String password = "CorrectPassword!2026";
        auth.register(email, password, null, "EARTH", null, "UTC");

        for (int i = 0; i < 4; i++) {
            assertThatThrownBy(() -> auth.login(email, "Wrong!Pass" , "dev"))
                    .isInstanceOf(DomainException.class)
                    .extracting("code").isEqualTo(ErrorCode.UNAUTHORIZED);
        }

        // 5th failure locks the account
        assertThatThrownBy(() -> auth.login(email, "Wrong!Pass", "dev"))
                .isInstanceOf(DomainException.class)
                .extracting("code").isEqualTo(ErrorCode.ACCOUNT_LOCKED);

        // Even correct password is rejected while locked
        assertThatThrownBy(() -> auth.login(email, password, "dev"))
                .isInstanceOf(DomainException.class)
                .extracting("code").isEqualTo(ErrorCode.ACCOUNT_LOCKED);

        // After 16 minutes lockout expires and login succeeds
        AuthService laterAuth = buildAuth(Clock.fixed(BASE_NOW.plus(Duration.ofMinutes(16)), ZoneOffset.UTC));
        var pair = laterAuth.login(email, password, "dev");
        assertThat(pair.accessToken()).isNotBlank();

        // After 31 days refresh token is expired
        AuthService expiredAuth = buildAuth(Clock.fixed(BASE_NOW.plus(Duration.ofDays(31)), ZoneOffset.UTC));
        assertThatThrownBy(() -> expiredAuth.refresh(pair.refreshToken()))
                .isInstanceOf(DomainException.class)
                .extracting("code").isEqualTo(ErrorCode.UNAUTHORIZED);
    }
}
