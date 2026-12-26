package com.bankofmars.time.math;

import java.time.Instant;
import java.util.Map;

public record MarsInstant(
        Instant utc,
        double msd,
        long msdFloor,
        long mtcMs,
        String mtcFormatted,
        String mtcExact,
        Map<String, String> colonyLmsts
) {
    public MarsInstant {
        colonyLmsts = Map.copyOf(colonyLmsts);
    }
}
