package com.bankofmars.settlement.api;

import com.bankofmars.auth.security.OwnershipGuard;
import com.bankofmars.config.BomProperties;
import com.bankofmars.shared.error.DomainException;
import com.bankofmars.shared.web.EarthRestClientFactory;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.Duration;
import java.util.Set;
import org.springframework.context.annotation.Profile;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClient;

/**
 * Dev/demo-only proxy to the Earth correspondent fault injector ({@code /internal/fault}).
 * Never active in production profiles.
 */
@RestController
@RequestMapping("/api/v1/admin/earth-faults")
@Profile({"dev", "demo", "test", "load"})
@Tag(name = "Admin — Fault Injection", description = "Dev/demo/test-only proxy to Earth correspondent fault injector")
public class EarthFaultProxyController {

    public record EarthFaultConfigDto(
            int dropAckPct,
            int extraLatencyMs,
            int failNextN,
            boolean forceMoratorium,
            Set<String> poisonPillRefs
    ) {}

    private final OwnershipGuard ownershipGuard;
    private final RestClient earthClient;

    public EarthFaultProxyController(OwnershipGuard ownershipGuard, BomProperties properties) {
        this.ownershipGuard = ownershipGuard;
        this.earthClient = EarthRestClientFactory.create(
                properties.settlement().earthBaseUrl(), Duration.ofSeconds(2), Duration.ofSeconds(4));
    }

    @GetMapping
    @Operation(summary = "Get active Earth fault injection config")
    public EarthFaultConfigDto getFaults() {
        ownershipGuard.requireAnyRole("OPS", "ADMIN", "AUDITOR");
        try {
            return earthClient.get()
                    .uri("/internal/fault")
                    .retrieve()
                    .body(EarthFaultConfigDto.class);
        } catch (Exception ex) {
            throw DomainException.dependencyUnavailable("Earth fault controller unreachable", 3);
        }
    }

    @PostMapping
    @Operation(summary = "Update Earth fault injection config (latency, ACK drop, moratorium, poison pills)")
    public EarthFaultConfigDto updateFaults(@RequestBody EarthFaultConfigDto cfg) {
        ownershipGuard.requireAnyRole("OPS", "ADMIN");
        try {
            return earthClient.post()
                    .uri("/internal/fault")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(cfg)
                    .retrieve()
                    .body(EarthFaultConfigDto.class);
        } catch (Exception ex) {
            throw DomainException.dependencyUnavailable("Earth fault controller unreachable", 3);
        }
    }
}
