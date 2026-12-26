package com.bankofmars.time.service;

import com.bankofmars.time.math.CutoffAssignment;
import com.bankofmars.time.math.EphemerisSnapshot;
import com.bankofmars.time.math.Mars24Calculator;
import com.bankofmars.time.math.MarsEphemeris;
import com.bankofmars.time.math.MarsInstant;
import com.bankofmars.time.repo.ConjunctionCalendarRepository;
import com.bankofmars.time.repo.ConjunctionCalendarRepository.ConjunctionWindow;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;

@Service
public class TimeAndLinkService {

    public record LinkStateSnapshot(
            String status, // UP | DEGRADED | MORATORIUM
            long distanceKm,
            int oneWayLightTimeSeconds,
            int roundTripSeconds,
            Instant moratoriumEndsAt,
            Instant asOfUtc
    ) {}

    private final Clock clock;
    private final ConjunctionCalendarRepository calendarRepo;

    public TimeAndLinkService(Clock clock, ConjunctionCalendarRepository calendarRepo) {
        this.clock = clock;
        this.calendarRepo = calendarRepo;
    }

    public Instant nowUtc() {
        return clock.instant();
    }

    public MarsInstant currentMarsInstant() {
        return Mars24Calculator.toMarsInstant(clock.instant());
    }

    public CutoffAssignment assignValueDate(Instant utc) {
        return Mars24Calculator.assignValueDate(utc);
    }

    public EphemerisSnapshot ephemerisAt(Instant utc) {
        return MarsEphemeris.at(utc);
    }

    public boolean isMoratoriumActive(Instant utc) {
        return calendarRepo.findActiveAt(utc).isPresent();
    }

    public boolean isInKeyRotationFreeze(Instant utc) {
        return calendarRepo.isInKeyRotationFreeze(utc);
    }

    public List<ConjunctionWindow> upcomingWindows() {
        return calendarRepo.findAllOrdered();
    }

    public LinkStateSnapshot linkStateAt(Instant utc) {
        EphemerisSnapshot eph = MarsEphemeris.at(utc);
        Optional<ConjunctionWindow> active = calendarRepo.findActiveAt(utc);
        String status = active.isPresent() ? "MORATORIUM" : "UP";
        Instant endsAt = active.map(ConjunctionWindow::moratoriumEnd).orElse(null);
        return new LinkStateSnapshot(
                status,
                eph.distanceKm(),
                eph.oneWayLightTimeSeconds(),
                eph.roundTripSeconds(),
                endsAt,
                utc);
    }
}
