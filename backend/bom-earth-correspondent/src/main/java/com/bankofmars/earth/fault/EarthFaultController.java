package com.bankofmars.earth.fault;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Profile-gated fault injector (ACTIVE ONLY under {@code dev}, {@code demo}, {@code test}, or {@code load} profiles — never prod!).
 */
@RestController
@RequestMapping("/internal/fault")
@Profile({"dev", "demo", "test", "load"})
@Tag(name = "Fault Injection", description = "Dev/demo/test-only chaos & moratorium fault controls")
public class EarthFaultController {

    public record FaultConfig(
            int dropAckPct,
            int extraLatencyMs,
            int failNextN,
            boolean forceMoratorium,
            Set<String> poisonPillRefs
    ) {}

    private volatile int dropAckPct = 0;
    private volatile int extraLatencyMs = 0;
    private volatile boolean forceMoratorium = false;
    private final AtomicInteger failNextN = new AtomicInteger(0);
    private final Set<String> poisonPillRefs = ConcurrentHashMap.newKeySet();

    @GetMapping
    @Operation(summary = "Get current fault injection configuration")
    public FaultConfig current() {
        return new FaultConfig(dropAckPct, extraLatencyMs, failNextN.get(), forceMoratorium, Set.copyOf(poisonPillRefs));
    }

    @PostMapping
    @Operation(summary = "Update fault injection configuration")
    public FaultConfig update(@RequestBody FaultConfig cfg) {
        this.dropAckPct = Math.max(0, Math.min(100, cfg.dropAckPct()));
        this.extraLatencyMs = Math.max(0, Math.min(30_000, cfg.extraLatencyMs()));
        this.failNextN.set(Math.max(0, cfg.failNextN()));
        this.forceMoratorium = cfg.forceMoratorium();
        this.poisonPillRefs.clear();
        if (cfg.poisonPillRefs() != null) {
            this.poisonPillRefs.addAll(cfg.poisonPillRefs());
        }
        return current();
    }

    public boolean shouldFail(String earthRef) {
        if (poisonPillRefs.contains(earthRef)) {
            return true;
        }
        int remaining = failNextN.get();
        if (remaining > 0 && failNextN.decrementAndGet() >= 0) {
            return true;
        }
        return false;
    }

    public boolean isForceMoratorium() {
        return forceMoratorium;
    }

    public int getDropAckPct() {
        return dropAckPct;
    }

    public int getExtraLatencyMs() {
        return extraLatencyMs;
    }
}
