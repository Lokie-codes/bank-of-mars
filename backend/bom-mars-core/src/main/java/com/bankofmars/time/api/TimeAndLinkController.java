package com.bankofmars.time.api;

import com.bankofmars.time.math.MarsInstant;
import com.bankofmars.time.repo.ConjunctionCalendarRepository.ConjunctionWindow;
import com.bankofmars.time.service.TimeAndLinkService;
import com.bankofmars.time.service.TimeAndLinkService.LinkStateSnapshot;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Unauthenticated endpoints per OpenAPI 2.0.0-design:
 * GET /api/v1/time/now, GET /api/v1/earth-link/status, GET /api/v1/earth-link/conjunction.
 */
@RestController
@RequestMapping("/api/v1")
public class TimeAndLinkController {

    public record DualPlanetTimeResponse(
            Instant utc,
            double msd,
            String mtc,
            Map<String, String> colonies
    ) {}

    public record EarthLinkStatusResponse(
            String status,
            long distanceKm,
            int oneWayLightTimeSeconds,
            int roundTripSeconds,
            long queueDepth,
            Instant moratoriumEndsAt,
            Instant asOfUtc
    ) {}

    public record ConjunctionWindowDto(
            Instant conjunctionAt,
            Instant moratoriumStart,
            Instant moratoriumEnd,
            Double minSepDeg,
            String source
    ) {}

    public record ConjunctionWindowListResponse(List<ConjunctionWindowDto> windows) {}

    private final TimeAndLinkService service;
    private final JdbcClient jdbc;

    public TimeAndLinkController(TimeAndLinkService service, JdbcClient jdbc) {
        this.service = service;
        this.jdbc = jdbc;
    }

    @GetMapping("/time/now")
    public DualPlanetTimeResponse getCurrentTime() {
        MarsInstant mi = service.currentMarsInstant();
        return new DualPlanetTimeResponse(mi.utc(), mi.msd(), mi.mtcFormatted(), mi.colonyLmsts());
    }

    @GetMapping("/earth-link/status")
    public EarthLinkStatusResponse getEarthLinkStatus() {
        Instant now = service.nowUtc();
        LinkStateSnapshot snap = service.linkStateAt(now);
        Long queueDepth = jdbc.sql("""
                        SELECT count(*) FROM earth_settlements
                        WHERE state IN ('QUEUED_FOR_EARTH','RETRYING')
                        """)
                .query(Long.class)
                .single();
        return new EarthLinkStatusResponse(
                snap.status(),
                snap.distanceKm(),
                snap.oneWayLightTimeSeconds(),
                snap.roundTripSeconds(),
                queueDepth == null ? 0L : queueDepth,
                snap.moratoriumEndsAt(),
                snap.asOfUtc());
    }

    @GetMapping("/earth-link/conjunction")
    public ConjunctionWindowListResponse getNextConjunction() {
        List<ConjunctionWindowDto> windows = service.upcomingWindows().stream()
                .map(TimeAndLinkController::toDto)
                .toList();
        return new ConjunctionWindowListResponse(windows);
    }

    private static ConjunctionWindowDto toDto(ConjunctionWindow w) {
        return new ConjunctionWindowDto(
                w.conjunctionAt(), w.moratoriumStart(), w.moratoriumEnd(), w.minSepDeg(), w.source());
    }
}
