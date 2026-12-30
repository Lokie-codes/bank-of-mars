package com.bankofmars.analytics;

import com.bankofmars.analytics.AnalyticsService.ColonyBreakdown;
import com.bankofmars.analytics.AnalyticsService.LatencyResponse;
import com.bankofmars.analytics.AnalyticsService.OverviewKpis;
import com.bankofmars.analytics.AnalyticsService.StatusesResponse;
import com.bankofmars.analytics.AnalyticsService.VolumePoint;
import com.bankofmars.auth.security.OwnershipGuard;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Staff-only operational & executive analytics APIs under {@code /api/v1/analytics/**}.
 */
@RestController
@RequestMapping("/api/v1/analytics")
@Tag(name = "Analytics", description = "Staff-only operational KPIs, transfer volume, latency percentiles, colony breakdown, and statuses")
public class AnalyticsController {

    private final AnalyticsService analytics;
    private final OwnershipGuard ownershipGuard;

    public AnalyticsController(AnalyticsService analytics, OwnershipGuard ownershipGuard) {
        this.analytics = analytics;
        this.ownershipGuard = ownershipGuard;
    }

    @GetMapping("/overview")
    @Operation(summary = "Get executive overview KPIs")
    public OverviewKpis overview(@RequestParam(defaultValue = "30") int days) {
        ownershipGuard.requireAnyRole("OPS", "ADMIN", "AUDITOR");
        return analytics.overview(days);
    }

    @GetMapping("/volume")
    @Operation(summary = "Get daily transfer volume timeseries")
    public List<VolumePoint> volume(@RequestParam(defaultValue = "30") int days) {
        ownershipGuard.requireAnyRole("OPS", "ADMIN", "AUDITOR");
        return analytics.volumeTimeseries(days);
    }

    @GetMapping("/latency")
    @Operation(summary = "Get interplanetary settlement latency breakdown")
    public LatencyResponse latency(@RequestParam(defaultValue = "30") int days) {
        ownershipGuard.requireAnyRole("OPS", "ADMIN", "AUDITOR");
        return analytics.latency(days);
    }

    @GetMapping("/colonies")
    @Operation(summary = "Get account and balance breakdown by Mars colony")
    public List<ColonyBreakdown> colonies() {
        ownershipGuard.requireAnyRole("OPS", "ADMIN", "AUDITOR");
        return analytics.colonies();
    }

    @GetMapping("/statuses")
    @Operation(summary = "Get transfer counts grouped by status")
    public StatusesResponse statuses() {
        ownershipGuard.requireAnyRole("OPS", "ADMIN", "AUDITOR");
        return analytics.statuses();
    }
}
