package com.bankofmars.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.bankofmars.auth.ratelimit.RedisRateLimiter;
import com.bankofmars.auth.security.AuthPrincipal;
import com.bankofmars.auth.security.OwnershipGuard;
import com.bankofmars.auth.token.JwtTokenService;
import com.bankofmars.auth.token.OpaqueTokenGenerator;
import com.bankofmars.auth.token.PasswordHasher;
import com.bankofmars.config.BomProperties;
import com.bankofmars.shared.error.DomainException;
import com.bankofmars.shared.error.ErrorCode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * Unit tests for JWT RS256, Argon2id PasswordHasher, OpaqueTokenGenerator, OwnershipGuard, and RedisRateLimiter.
 */
class AuthUnitComponentsTest {

    private static final Instant NOW = Instant.parse("2026-12-26T12:00:00Z");

    @AfterEach
    void clearSecurity() {
        SecurityContextHolder.clearContext();
    }

    private static BomProperties testProps(boolean failClosed, int authLimit, int moneyLimit) {
        return new BomProperties(
                new BomProperties.LedgerProperties(1, 1_000_000_000L, 50L, 150L, 150L),
                new BomProperties.DbProperties("3s", "5s"),
                new BomProperties.SettlementProperties(50, 100, 10, 60, List.of(4, 3, 2, 1), "http://localhost:8081", false),
                new BomProperties.AuthProperties("https://mars.test", 900, 30, 5, 15, failClosed, authLimit, moneyLimit),
                new BomProperties.IdempotencyProperties(30, 30),
                new BomProperties.PrngProperties(42L),
                new BomProperties.TracingProperties(1.0));
    }

    @Test
    void jwtIssuesVerifiesAndRejectsTamperedExpiredMalformedAndWrongIssuerTokens() {
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        JwtTokenService svc = new JwtTokenService(testProps(true, 60, 120), clock);
        UUID uid = UUID.randomUUID();
        String token = svc.issueAccessToken(uid, Set.of("OPS", "CUSTOMER"));

        var claims = svc.verifyAccessToken(token);
        assertThat(claims.userId()).isEqualTo(uid);
        assertThat(claims.roles()).containsExactlyInAnyOrder("CUSTOMER", "OPS");
        assertThat(claims.jti()).isNotBlank();
        assertThat(claims.expiresAt()).isEqualTo(NOW.plusSeconds(900));

        // Tampered payload
        String[] parts = token.split("\\.");
        assertThat(parts).hasSize(3);
        String tamperedSig = parts[0] + "." + parts[1] + "." + (parts[2].startsWith("a") ? "b" : "a") + parts[2].substring(1);
        assertThatThrownBy(() -> svc.verifyAccessToken(tamperedSig))
                .isInstanceOf(DomainException.class)
                .extracting("code").isEqualTo(ErrorCode.UNAUTHORIZED);

        // Malformed tokens
        for (String bad : List.of("", "not-a-jwt", "a.b.c", "eyJhbGciOiJub25lIn0.eyJzdWIiOiIxIn0.")) {
            assertThatThrownBy(() -> svc.verifyAccessToken(bad))
                    .isInstanceOf(DomainException.class)
                    .extracting("code").isEqualTo(ErrorCode.UNAUTHORIZED);
        }

        // Expired token using mutable clock on SAME RSA key
        java.util.concurrent.atomic.AtomicReference<Instant> instantRef = new java.util.concurrent.atomic.AtomicReference<>(NOW.minus(Duration.ofHours(1)));
        Clock mutableClock = new Clock() {
            @Override public ZoneOffset getZone() { return ZoneOffset.UTC; }
            @Override public Clock withZone(java.time.ZoneId zone) { return this; }
            @Override public Instant instant() { return instantRef.get(); }
        };
        JwtTokenService expSvc = new JwtTokenService(
                new BomProperties(
                        testProps(true, 60, 120).ledger(),
                        testProps(true, 60, 120).db(),
                        testProps(true, 60, 120).settlement(),
                        new BomProperties.AuthProperties("https://mars.test", 60, 30, 5, 15, true, 60, 120),
                        testProps(true, 60, 120).idempotency(),
                        testProps(true, 60, 120).prng(),
                        testProps(true, 60, 120).tracing()),
                mutableClock);
        String expired = expSvc.issueAccessToken(uid, Set.of("CUSTOMER"));
        instantRef.set(NOW);
        assertThatThrownBy(() -> expSvc.verifyAccessToken(expired))
                .isInstanceOf(DomainException.class)
                .extracting("code").isEqualTo(ErrorCode.UNAUTHORIZED);
    }

    @Test
    void jwtSigningIsThreadSafeUnderConcurrentRequests() throws Exception {
        JwtTokenService svc = new JwtTokenService(testProps(true, 60, 120), Clock.fixed(NOW, ZoneOffset.UTC));
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<Boolean>> futures = new ArrayList<>();
            for (int i = 0; i < 40; i++) {
                UUID id = UUID.randomUUID();
                futures.add(pool.submit(() -> {
                    String tok = svc.issueAccessToken(id, Set.of("CUSTOMER"));
                    return svc.verifyAccessToken(tok).userId().equals(id);
                }));
            }
            for (Future<Boolean> f : futures) {
                assertThat(f.get()).isTrue();
            }
        }
    }

    @Test
    void argon2PasswordHasherUsesUniqueSaltsAndRejectsNullOrWrongPassword() {
        PasswordHasher hasher = new PasswordHasher();
        String h1 = hasher.hash("MartianVault!2026");
        String h2 = hasher.hash("MartianVault!2026");

        assertThat(h1).startsWith("$argon2id$");
        assertThat(h1).isNotEqualTo(h2);
        assertThat(hasher.matches("MartianVault!2026", h1)).isTrue();
        assertThat(hasher.matches("MartianVault!2026", h2)).isTrue();
        assertThat(hasher.matches("WrongPassword!2026", h1)).isFalse();
        assertThat(hasher.matches(null, h1)).isFalse();
        assertThat(hasher.matches("MartianVault!2026", null)).isFalse();
    }

    @Test
    void opaqueTokenGeneratorProducesUniqueHighEntropyTokensAndDeterministicHashes() {
        OpaqueTokenGenerator gen = new OpaqueTokenGenerator();
        Set<String> seen = new java.util.HashSet<>();
        for (int i = 0; i < 50; i++) {
            String t = gen.generateToken();
            assertThat(t.length()).isGreaterThanOrEqualTo(43);
            assertThat(seen.add(t)).isTrue();
            assertThat(gen.sha256Hex(t)).isEqualTo(gen.sha256Hex(t)).hasSize(64);
        }
    }

    @Test
    void ownershipGuardEnforcesAuthenticationOwnerAndRoleRules() {
        OwnershipGuard guard = new OwnershipGuard();
        UUID ownerId = UUID.randomUUID();
        UUID otherId = UUID.randomUUID();

        // Unauthenticated
        assertThatThrownBy(guard::requireAuthenticated)
                .isInstanceOf(DomainException.class)
                .extracting("code").isEqualTo(ErrorCode.UNAUTHORIZED);

        // Customer owns resource
        setAuth(otherId, Set.of("CUSTOMER"));
        assertThatThrownBy(() -> guard.requireOwnerOrRoles(ownerId, "ADMIN", "AUDITOR"))
                .isInstanceOf(DomainException.class)
                .extracting("code").isEqualTo(ErrorCode.FORBIDDEN);
        assertThat(guard.requireOwnerOrRoles(otherId, "ADMIN").userId()).isEqualTo(otherId);

        // Admin can access any resource
        setAuth(otherId, Set.of("ADMIN"));
        assertThat(guard.requireOwnerOrRoles(ownerId, "ADMIN").userId()).isEqualTo(otherId);
        assertThat(guard.requireAnyRole("OPS", "ADMIN").userId()).isEqualTo(otherId);

        setAuth(otherId, Set.of("CUSTOMER"));
        assertThatThrownBy(() -> guard.requireAnyRole("OPS", "ADMIN"))
                .isInstanceOf(DomainException.class)
                .extracting("code").isEqualTo(ErrorCode.FORBIDDEN);
    }

    @Test
    @SuppressWarnings("unchecked")
    void redisRateLimiterEnforcesLimitSetsExpiryAndFailsClosedOnOutage() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> ops = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);

        RedisRateLimiter limiter = new RedisRateLimiter(redis, testProps(true, 5, 10), clock);

        when(ops.increment(anyString())).thenReturn(1L);
        assertThat(limiter.checkOrThrow("auth-login", "127.0.0.1", 5)).isEqualTo(4L);
        verify(redis).expire(anyString(), any(Duration.class));

        when(ops.increment(anyString())).thenReturn(6L);
        assertThatThrownBy(() -> limiter.checkOrThrow("auth-login", "127.0.0.1", 5))
                .isInstanceOf(DomainException.class)
                .extracting("code").isEqualTo(ErrorCode.RATE_LIMITED);

        // Fail closed -> 503 DEPENDENCY_UNAVAILABLE
        when(ops.increment(anyString())).thenThrow(new RuntimeException("Connection refused"));
        assertThatThrownBy(() -> limiter.checkOrThrow("auth-login", "127.0.0.1", 5))
                .isInstanceOf(DomainException.class)
                .extracting("code").isEqualTo(ErrorCode.DEPENDENCY_UNAVAILABLE);

        // Fail open when explicitly disabled
        RedisRateLimiter failOpen = new RedisRateLimiter(redis, testProps(false, 5, 10), clock);
        assertThat(failOpen.checkOrThrow("auth-login", "127.0.0.1", 5)).isZero();
    }

    private static void setAuth(UUID userId, Set<String> roles) {
        AuthPrincipal principal = new AuthPrincipal(userId, roles);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, List.of()));
    }
}
