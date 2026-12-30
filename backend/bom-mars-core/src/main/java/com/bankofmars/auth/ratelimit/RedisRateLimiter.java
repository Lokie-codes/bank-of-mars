package com.bankofmars.auth.ratelimit;

import com.bankofmars.config.BomProperties;
import com.bankofmars.shared.error.DomainException;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * Redis-backed fixed-window rate limiter.
 * Per ADR-010 and OPERATIONS_AND_ECONOMICS.md §2: if Redis is unavailable on auth/money endpoints,
 * fails CLOSED with 503 DEPENDENCY_UNAVAILABLE (never silently disables rate limiting).
 */
@Component
public class RedisRateLimiter {

    private static final Logger LOG = LoggerFactory.getLogger(RedisRateLimiter.class);

    public record RateLimitDecision(boolean allowed, long remaining, int retryAfterSeconds) {}

    private final StringRedisTemplate redis;
    private final BomProperties.AuthProperties authProps;
    private final Clock clock;
    private final MeterRegistry meterRegistry;

    public RedisRateLimiter(StringRedisTemplate redis, BomProperties properties, Clock clock) {
        this(redis, properties, clock, null);
    }

    @Autowired
    public RedisRateLimiter(
            StringRedisTemplate redis, BomProperties properties, Clock clock, MeterRegistry meterRegistry) {
        this.redis = redis;
        this.authProps = properties.auth();
        this.clock = clock;
        this.meterRegistry = meterRegistry;
    }

    public long checkOrThrow(String bucket, String subjectKey, int limitPerMinute) {
        long minuteBucket = clock.instant().getEpochSecond() / 60L;
        String key = "bom:rl:" + bucket + ":" + subjectKey + ":" + minuteBucket;
        int retryAfter = (int) Math.max(1L, 60L - (clock.instant().getEpochSecond() % 60L));
        try {
            Long count = redis.opsForValue().increment(key);
            if (count != null && count == 1L) {
                redis.expire(key, Duration.ofSeconds(120));
            }
            long current = count == null ? 1L : count;
            long remaining = Math.max(0L, limitPerMinute - current);
            if (current > limitPerMinute) {
                if (meterRegistry != null) {
                    Counter.builder("bom.rate.limit.hits.total")
                            .tag("bucket", bucket)
                            .register(meterRegistry)
                            .increment();
                }
                throw DomainException.rateLimited("Rate limit exceeded", retryAfter);
            }
            return remaining;
        } catch (DomainException e) {
            throw e;
        } catch (Exception e) {
            LOG.warn("Redis rate limiter unavailable for bucket {}: {}", bucket, e.getMessage());
            if (authProps.failClosedRateLimit()) {
                throw DomainException.dependencyUnavailable(
                        "Rate limiting service temporarily unavailable", 2);
            }
            return 0L;
        }
    }

    public int authLimitPerMinute() {
        return authProps.authRateLimitPerMinute();
    }

    public int moneyLimitPerMinute() {
        return authProps.moneyRateLimitPerMinute();
    }
}
