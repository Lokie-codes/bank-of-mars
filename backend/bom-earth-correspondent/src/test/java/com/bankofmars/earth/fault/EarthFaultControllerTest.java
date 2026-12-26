package com.bankofmars.earth.fault;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;
import org.junit.jupiter.api.Test;

class EarthFaultControllerTest {

    @Test
    void clampsAndAppliesFaultConfiguration() {
        EarthFaultController fc = new EarthFaultController();
        var updated = fc.update(new EarthFaultController.FaultConfig(150, -20, 2, true, Set.of("bom-m2e-poison")));

        assertThat(updated.dropAckPct()).isEqualTo(100);
        assertThat(updated.extraLatencyMs()).isEqualTo(0);
        assertThat(updated.forceMoratorium()).isTrue();
        assertThat(fc.shouldFail("bom-m2e-poison")).isTrue();
        assertThat(fc.shouldFail("bom-m2e-ok-1")).isTrue(); // failNextN = 2 -> 1
        assertThat(fc.shouldFail("bom-m2e-ok-2")).isTrue(); // failNextN = 1 -> 0
        assertThat(fc.shouldFail("bom-m2e-ok-3")).isFalse();
    }
}
