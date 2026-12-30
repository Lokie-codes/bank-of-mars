package com.bankofmars.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.bankofmars.auth.ratelimit.RedisRateLimiter;
import com.bankofmars.config.BomProperties;
import com.bankofmars.shared.error.DomainException;
import com.bankofmars.shared.error.ErrorCode;
import com.bankofmars.support.RedisTestContainer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * Real Redis 7 Testcontainer integration tests for {@link RedisRateLimiter}:
 * - Under-limit allowance and remaining countdown
 * - Deterministic 429 RATE_LIMITED enforcement with Retry-After and metric increment
 * - Strict bucket and subject isolation
 * - Fixed-window rollover restoring access cleanly
 * - Fail-closed 503 DEPENDENCY_UNAVAILABLE when Redis is unreachable
 */
class RedisRateLimiterIT {

    private LettuceConnectionFactory connectionFactory;
    private StringRedisTemplate redisTemplate;

    @BeforeEach
    void setUp() {
        connectionFactory = new LettuceConnectionFactory(RedisTestContainer.host(), RedisTestContainer.port());
        connectionFactory.afterPropertiesSet();
        redisTemplate = new StringRedisTemplate(connectionFactory);
        redisTemplate.afterPropertiesSet();
    }

    @AfterEach
    void tearDown() {
        if (connectionFactory != null) {
            connectionFactory.destroy();
        }
    }

    private static BomProperties props(boolean failClosed) {
        return new BomProperties(
                new BomProperties.LedgerProperties(1, 1_000_000_000L, 50L, 150L, 150L),
                new BomProperties.DbProperties("3s", "5s"),
                new BomProperties.SettlementProperties(50, 100, 10, 60, List.of(4, 3, 2, 1), "http://localhost:8081", false),
                new BomProperties.AuthProperties("https://test", 900, 30, 5, 15, failClosed, 60, 120),
                new BomProperties.IdempotencyProperties(30, 30),
                new BomProperties.PrngProperties(1L),
                new BomProperties.TracingProperties(1.0));
    }

    @Test
    void enforcesFixedWindowLimitTracksRemainingAndIncrementsMetric() {
        Instant fixed = Instant.parse("2026-12-29T10:00:15Z");
        Clock clock = Clock.fixed(fixed, ZoneOffset.UTC);
        SimpleMeterRegistry metrics = new SimpleMeterRegistry();
        RedisRateLimiter limiter = new RedisRateLimiter(redisTemplate, props(true), clock, metrics);

        String subject = "user-" + UUID.randomUUID();
        assertThat(limiter.checkOrThrow("money", subject, 3)).isEqualTo(2L);
        assertThat(limiter.checkOrThrow("money", subject, 3)).isEqualTo(1L);
        assertThat(limiter.checkOrThrow("money", subject, 3)).isEqualTo(0L);

        assertThatThrownBy(() -> limiter.checkOrThrow("money", subject, 3))
                .isInstanceOf(DomainException.class)
                .satisfies(ex -> {
                    DomainException de = (DomainException) ex;
                    assertThat(de.getCode()).isEqualTo(ErrorCode.RATE_LIMITED);
                    assertThat(de.getRetryAfterSeconds()).isNotNull().isBetween(1, 60);
                });

        assertThat(metrics.counter("bom.rate.limit.hits.total", "bucket", "money").count()).isEqualTo(1.0);
    }

    @Test
    void isolatesBucketsAndSubjectsAndResetsOnNextMinuteWindow() {
        String userA = "a-" + UUID.randomUUID();
        String userB = "b-" + UUID.randomUUID();
        Instant minuteOne = Instant.parse("2026-12-29T10:05:50Z");
        Instant minuteTwo = Instant.parse("2026-12-29T10:06:05Z");

        RedisRateLimiter lim1 = new RedisRateLimiter(redisTemplate, props(true), Clock.fixed(minuteOne, ZoneOffset.UTC));
        assertThat(lim1.checkOrThrow("auth-login", userA, 1)).isEqualTo(0L);
        assertThatThrownBy(() -> lim1.checkOrThrow("auth-login", userA, 1))
                .isInstanceOf(DomainException.class)
                .extracting(e -> ((DomainException) e).getCode())
                .isEqualTo(ErrorCode.RATE_LIMITED);

        // Different subject and different bucket remain unaffected
        assertThat(lim1.checkOrThrow("auth-login", userB, 1)).isEqualTo(0L);
        assertThat(lim1.checkOrThrow("money", userA, 1)).isEqualTo(0L);

        // Next minute window resets cleanly
        RedisRateLimiter lim2 = new RedisRateLimiter(redisTemplate, props(true), Clock.fixed(minuteTwo, ZoneOffset.UTC));
        assertThat(lim2.checkOrThrow("auth-login", userA, 1)).isEqualTo(0L);
    }

    @Test
    void handlesConcurrentBurstAccurately() throws Exception {
        Clock clock = Clock.fixed(Instant.parse("2026-12-29T10:10:00Z"), ZoneOffset.UTC);
        RedisRateLimiter limiter = new RedisRateLimiter(redisTemplate, props(true), clock);
        String subject = "burst-" + UUID.randomUUID();
        int limit = 10;
        int totalThreads = 30;
        AtomicInteger allowed = new AtomicInteger();
        AtomicInteger rejected = new AtomicInteger();

        Thread[] threads = new Thread[totalThreads];
        for (int i = 0; i < totalThreads; i++) {
            threads[i] = Thread.ofVirtual().start(() -> {
                try {
                    limiter.checkOrThrow("burst", subject, limit);
                    allowed.incrementAndGet();
                } catch (DomainException e) {
                    if (e.getCode() == ErrorCode.RATE_LIMITED) {
                        rejected.incrementAndGet();
                    }
                }
            });
        }
        for (Thread t : threads) {
            t.join();
        }
        assertThat(allowed.get()).isEqualTo(limit);
        assertThat(rejected.get()).isEqualTo(totalThreads - limit);
    }

    @Test
    void failsClosedWhenRedisIsUnavailableAndAllowsBypassOnlyWhenConfigured() {
        LettuceConnectionFactory deadFactory = new LettuceConnectionFactory("127.0.0.1", 1);
        deadFactory.setTimeout(250);
        deadFactory.afterPropertiesSet();
        StringRedisTemplate deadRedis = new StringRedisTemplate(deadFactory);
        deadRedis.afterPropertiesSet();
        try {
            Clock clock = Clock.fixed(Instant.parse("2026-12-29T10:15:00Z"), ZoneOffset.UTC);
            RedisRateLimiter failClosed = new RedisRateLimiter(deadRedis, props(true), clock);
            assertThatThrownBy(() -> failClosed.checkOrThrow("auth-login", "x", 10))
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).getCode())
                    .isEqualTo(ErrorCode.DEPENDENCY_UNAVAILABLE);

            // Standalone demo override (failClosedRateLimit=false) returns 0 without crashing
            RedisRateLimiter failOpen = new RedisRateLimiter(deadRedis, props(false), clock);
            assertThat(failOpen.checkOrThrow("auth-login", "x", 10)).isEqualTo(0L);
        } finally {
            deadFactory.destroy();
        }
    }
}
