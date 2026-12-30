package com.bankofmars.time.api;

import com.bankofmars.time.math.MarsInstant;
import com.bankofmars.time.repo.ConjunctionCalendarRepository.ConjunctionWindow;
import com.bankofmars.time.service.TimeAndLinkService;
import com.bankofmars.time.service.TimeAndLinkService.LinkStateSnapshot;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Unauthenticated endpoints per OpenAPI 2.1.0:
 * GET /api/v1/time/now, GET /api/v1/earth-link/status, GET /api/v1/earth-link/conjunction.
 */
@RestController
@RequestMapping("/api/v1")
@Tag(name = "Link & Time", description = "Allison & McEwen (2000) Mars24 dual-planet clocks, ephemeris light time, and conjunction calendar")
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
    @SecurityRequirements
    @Operation(
            summary = "Get synchronized Earth UTC and Mars24 clocks",
            description = "Returns UTC, continuous Mars Sol Date (MSD), Airy-0 MTC, and colony LMST times (Gale, Hellas, Olympus).")
    public ResponseEntity<DualPlanetTimeResponse> getCurrentTime() {
        MarsInstant mi = service.currentMarsInstant();
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noCache())
                .body(new DualPlanetTimeResponse(mi.utc(), mi.msd(), mi.mtcFormatted(), mi.colonyLmsts()));
    }

    @GetMapping("/earth-link/status")
    @SecurityRequirements
    @Operation(
            summary = "Get current Earth-Mars radio link state",
            description = "Reports instantaneous distance, one-way/round-trip light time, link status, and queued settlement depth.")
    public ResponseEntity<EarthLinkStatusResponse> getEarthLinkStatus() {
        Instant now = service.nowUtc();
        LinkStateSnapshot snap = service.linkStateAt(now);
        Long queueDepth = jdbc.sql("""
                        SELECT count(*) FROM earth_settlements
                        WHERE state IN ('QUEUED_FOR_EARTH','RETRYING')
                        """)
                .query(Long.class)
                .single();
        return ResponseEntity.ok()
                .cacheControl(CacheControl.maxAge(2, TimeUnit.SECONDS).cachePublic())
                .body(new EarthLinkStatusResponse(
                        snap.status(),
                        snap.distanceKm(),
                        snap.oneWayLightTimeSeconds(),
                        snap.roundTripSeconds(),
                        queueDepth == null ? 0L : queueDepth,
                        snap.moratoriumEndsAt(),
                        snap.asOfUtc()));
    }

    @GetMapping("/earth-link/conjunction")
    @SecurityRequirements
    @Operation(
            summary = "List upcoming solar conjunction moratorium windows",
            description = "JPL-seeded calendar of ~14-sol uplink moratoriums (SEP < ~2 deg). Supports ETag / If-None-Match (304).")
    @ApiResponse(responseCode = "200", description = "Upcoming conjunction windows")
    @ApiResponse(responseCode = "304", description = "Not Modified when If-None-Match matches current ETag")
    public ResponseEntity<ConjunctionWindowListResponse> getNextConjunction(
            @RequestHeader(value = HttpHeaders.IF_NONE_MATCH, required = false) String ifNoneMatch) {
        List<ConjunctionWindowDto> windows = service.upcomingWindows().stream()
                .map(TimeAndLinkController::toDto)
                .toList();
        String etag = computeEtag(windows.toString());
        CacheControl cc = CacheControl.maxAge(60, TimeUnit.SECONDS).cachePublic();
        if (ifNoneMatch != null && !ifNoneMatch.isBlank() && (ifNoneMatch.trim().equals("*") || ifNoneMatch.contains(etag))) {
            return ResponseEntity.status(HttpStatus.NOT_MODIFIED).eTag(etag).cacheControl(cc).build();
        }
        return ResponseEntity.ok().eTag(etag).cacheControl(cc).body(new ConjunctionWindowListResponse(windows));
    }

    private static ConjunctionWindowDto toDto(ConjunctionWindow w) {
        return new ConjunctionWindowDto(
                w.conjunctionAt(), w.moratoriumStart(), w.moratoriumEnd(), w.minSepDeg(), w.source());
    }

    private static String computeEtag(String material) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(material.getBytes(StandardCharsets.UTF_8));
            return "W/\"" + HexFormat.of().formatHex(digest).substring(0, 16) + "\"";
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
