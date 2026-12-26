package com.bankofmars.time.math;

import java.time.Instant;
import java.time.LocalDate;

public record CutoffAssignment(
        LocalDate earthValueDate,
        long msdValueDate,
        boolean afterCutoff,
        String cutoffRuleVersion,
        Instant nextCutoffUtc,
        MarsInstant marsInstant
) {}
