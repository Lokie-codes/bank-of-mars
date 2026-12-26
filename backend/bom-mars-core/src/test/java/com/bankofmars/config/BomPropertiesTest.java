package com.bankofmars.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;

class BomPropertiesTest {

    @Test
    void acceptsValidShardCounts() {
        var one = new BomProperties.LedgerProperties(1, 100_000L, 50L, 150L, 150L);
        var sixteen = new BomProperties.LedgerProperties(16, 100_000L, 50L, 150L, 150L);
        assertThat(one.systemAccountShards()).isEqualTo(1);
        assertThat(sixteen.systemAccountShards()).isEqualTo(16);
    }

    @Test
    void rejectsInvalidShardCountAndShortIdempotencyTtl() {
        assertThatThrownBy(() -> new BomProperties.LedgerProperties(7, 100_000L, 50L, 150L, 150L))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("1 or 16");
        assertThatThrownBy(() -> new BomProperties.IdempotencyProperties(7, 30))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(">= 30");
        assertThatThrownBy(() -> new BomProperties.SettlementProperties(
                50, 100, 10, 60, List.of(4, 3), "http://localhost:8081", true))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
