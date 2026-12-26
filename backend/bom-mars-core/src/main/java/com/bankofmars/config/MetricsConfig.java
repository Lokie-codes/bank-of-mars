package com.bankofmars.config;

import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.Tag;
import io.micrometer.core.instrument.config.MeterFilter;
import io.micrometer.core.instrument.distribution.DistributionStatisticConfig;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * ADR-011 observability guardrails:
 * 1. Strips forbidden high-cardinality tags before export to Prometheus.
 * 2. Configures custom interplanetary leg histogram buckets (180s..3600s).
 */
@Configuration
public class MetricsConfig {

    public static final Set<String> FORBIDDEN_HIGH_CARDINALITY_TAGS = Set.of(
            "transfer_id", "transferId",
            "account_id", "accountId",
            "user_id", "userId",
            "idempotency_key", "idempotencyKey",
            "share_token", "shareToken",
            "email",
            "earth_ref", "earthRef"
    );

    public static final double[] SETTLEMENT_HISTOGRAM_BUCKETS_NANOS = new double[]{
            nanos(180),
            nanos(300),
            nanos(480),
            nanos(600),
            nanos(900),
            nanos(1200),
            nanos(1500),
            nanos(2700),
            nanos(3600)
    };

    private static double nanos(long seconds) {
        return Duration.ofSeconds(seconds).toNanos();
    }

    @Bean
    public MeterFilter highCardinalityTagStripper() {
        return new MeterFilter() {
            @Override
            public Meter.Id map(Meter.Id id) {
                List<Tag> allowed = new ArrayList<>();
                boolean stripped = false;
                for (Tag tag : id.getTags()) {
                    if (FORBIDDEN_HIGH_CARDINALITY_TAGS.contains(tag.getKey())) {
                        stripped = true;
                    } else {
                        allowed.add(tag);
                    }
                }
                return stripped ? id.replaceTags(allowed) : id;
            }
        };
    }

    @Bean
    public MeterFilter settlementLegHistogramFilter() {
        return new MeterFilter() {
            @Override
            public DistributionStatisticConfig configure(Meter.Id id, DistributionStatisticConfig config) {
                String name = id.getName();
                if (name.startsWith("bom.settlement.leg") || name.equals("bom_settlement_leg_seconds")) {
                    return DistributionStatisticConfig.builder()
                            .percentilesHistogram(true)
                            .serviceLevelObjectives(Arrays.copyOf(
                                    SETTLEMENT_HISTOGRAM_BUCKETS_NANOS,
                                    SETTLEMENT_HISTOGRAM_BUCKETS_NANOS.length))
                            .build()
                            .merge(config);
                }
                return config;
            }
        };
    }
}
