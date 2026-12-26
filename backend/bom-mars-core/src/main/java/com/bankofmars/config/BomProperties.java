package com.bankofmars.config;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties(prefix = "bom")
public record BomProperties(
        @DefaultValue LedgerProperties ledger,
        @DefaultValue DbProperties db,
        @DefaultValue SettlementProperties settlement,
        @DefaultValue AuthProperties auth,
        @DefaultValue IdempotencyProperties idempotency,
        @DefaultValue PrngProperties prng,
        @DefaultValue TracingProperties tracing
) {

    public record LedgerProperties(
            @DefaultValue("1") int systemAccountShards,
            @DefaultValue("1000000000") long maxTransferAmountMinor,
            @DefaultValue("50") long flatM2mFeeMinor,
            @DefaultValue("150") long flatM2eFeeMinor,
            @DefaultValue("150") long flatE2mFeeMinor
    ) {
        public LedgerProperties {
            if (systemAccountShards != 1 && systemAccountShards != 16) {
                throw new IllegalArgumentException(
                        "bom.ledger.system-account-shards must be 1 or 16 per ADR-005, got: " + systemAccountShards);
            }
            if (maxTransferAmountMinor <= 0) {
                throw new IllegalArgumentException("maxTransferAmountMinor must be > 0");
            }
            if (flatM2mFeeMinor < 0 || flatM2eFeeMinor < 0 || flatE2mFeeMinor < 0) {
                throw new IllegalArgumentException("Fees must be >= 0");
            }
        }
    }

    public record DbProperties(
            @DefaultValue("3s") String lockTimeout,
            @DefaultValue("5s") String statementTimeout
    ) {
        public DbProperties {
            if (lockTimeout == null || lockTimeout.isBlank()) {
                throw new IllegalArgumentException("lockTimeout must not be blank");
            }
            if (statementTimeout == null || statementTimeout.isBlank()) {
                throw new IllegalArgumentException("statementTimeout must not be blank");
            }
        }
    }

    public record SettlementProperties(
            @DefaultValue("50") int batchSize,
            @DefaultValue("100") int drainRatePerSecond,
            @DefaultValue("10") int maxAttempts,
            @DefaultValue("60") long leaseSeconds,
            @DefaultValue({"4", "3", "2", "1"}) List<Integer> tierWeights,
            @DefaultValue("http://localhost:8081") String earthBaseUrl,
            @DefaultValue("true") boolean workerEnabled
    ) {
        public SettlementProperties {
            if (batchSize <= 0 || drainRatePerSecond <= 0 || maxAttempts <= 0 || leaseSeconds <= 0) {
                throw new IllegalArgumentException("Settlement numeric limits must be > 0");
            }
            tierWeights = tierWeights == null || tierWeights.isEmpty()
                    ? List.of(4, 3, 2, 1)
                    : List.copyOf(tierWeights);
            if (tierWeights.size() != 4 || tierWeights.stream().anyMatch(w -> w == null || w <= 0)) {
                throw new IllegalArgumentException("tierWeights must have exactly 4 positive weights (10,20,30,50)");
            }
        }
    }

    public record AuthProperties(
            @DefaultValue("https://bankofmars.local") String jwtIssuer,
            @DefaultValue("900") long accessTokenTtlSeconds,
            @DefaultValue("30") long refreshTokenTtlDays,
            @DefaultValue("5") int maxFailedLogins,
            @DefaultValue("15") long lockoutMinutes,
            @DefaultValue("true") boolean failClosedRateLimit,
            @DefaultValue("60") int authRateLimitPerMinute,
            @DefaultValue("120") int moneyRateLimitPerMinute
    ) {
        public AuthProperties {
            if (accessTokenTtlSeconds < 60 || refreshTokenTtlDays < 1 || maxFailedLogins < 1 || lockoutMinutes < 1) {
                throw new IllegalArgumentException("Invalid auth TTL or lockout configuration");
            }
        }
    }

    public record IdempotencyProperties(
            @DefaultValue("30") int ttlDays,
            @DefaultValue("30") int inProgressLeaseSeconds
    ) {
        public IdempotencyProperties {
            if (ttlDays < 30) {
                throw new IllegalArgumentException(
                        "bom.idempotency.ttl-days must be >= 30 to span 14-sol conjunction per ADR-006, got: " + ttlDays);
            }
            if (inProgressLeaseSeconds <= 0) {
                throw new IllegalArgumentException("inProgressLeaseSeconds must be > 0");
            }
        }
    }

    public record PrngProperties(Long seed) {}

    public record TracingProperties(
            @DefaultValue("0.05") double samplingProbability
    ) {
        public TracingProperties {
            if (samplingProbability < 0.0 || samplingProbability > 1.0) {
                throw new IllegalArgumentException("samplingProbability must be in [0.0, 1.0]");
            }
        }
    }
}
