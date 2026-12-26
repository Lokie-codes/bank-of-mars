package com.bankofmars.config;

import static org.assertj.core.api.Assertions.assertThat;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class MetricsConfigTest {

    @Test
    void stripsForbiddenHighCardinalityTags() {
        MetricsConfig config = new MetricsConfig();
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        registry.config().meterFilter(config.highCardinalityTagStripper());

        Counter counter = Counter.builder("bom.transfers.total")
                .tag("direction", "MARS_TO_EARTH")
                .tag("transfer_id", "should-be-stripped")
                .tag("account_id", "should-be-stripped")
                .tag("user_id", "should-be-stripped")
                .tag("email", "secret@example.com")
                .register(registry);

        assertThat(counter.getId().getTag("direction")).isEqualTo("MARS_TO_EARTH");
        assertThat(counter.getId().getTag("transfer_id")).isNull();
        assertThat(counter.getId().getTag("account_id")).isNull();
        assertThat(counter.getId().getTag("user_id")).isNull();
        assertThat(counter.getId().getTag("email")).isNull();
    }

    @Test
    void configuresInterplanetarySettlementLegHistogramBuckets() {
        MetricsConfig config = new MetricsConfig();
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        registry.config().meterFilter(config.settlementLegHistogramFilter());

        Timer timer = Timer.builder("bom.settlement.leg.duration")
                .tag("direction", "EARTH_TO_MARS")
                .register(registry);

        timer.record(Duration.ofSeconds(489));
        var snapshot = timer.takeSnapshot();
        var counts = snapshot.histogramCounts();
        assertThat(counts).hasSizeGreaterThanOrEqualTo(9);
        assertThat(counts[0].bucket()).isEqualTo(Duration.ofSeconds(180).toNanos());
        assertThat(counts[8].bucket()).isEqualTo(Duration.ofSeconds(3600).toNanos());
    }
}
