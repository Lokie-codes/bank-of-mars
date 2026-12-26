package com.bankofmars.time.math;

/**
 * Allison & McEwen (2000) / NASA GISS Mars24 constants.
 * Mirrors {@code web/src/domain/mars24.ts} verbatim so backend and frontend agree to the second.
 */
public final class Mars24Constants {

    public static final double MEAN_SOL_SECONDS = 88_775.244;
    public static final long MEAN_SOL_MS = 88_775_244L;
    public static final double EARTH_TO_MARS_SECOND_RATIO = 1.0274912517;
    public static final double MARS_MINUTE_SI_SECONDS = 61.649475;
    public static final double DAILY_UTC_DRIFT_MINUTES = 39.5874;
    public static final double TT_MINUS_UTC_SECONDS = 69.184;
    public static final double JD_UNIX_EPOCH = 2_440_587.5;
    public static final double MSD_EPOCH_JD_TT = 2_451_549.5;
    public static final double MSD_OFFSET = 44_796.0;
    public static final double MSD_CORRECTION = 0.0009626;
    public static final String CUTOFF_RULE_VERSION = "MTC_1800_V1";
    public static final int CUTOFF_MTC_HOURS = 18;
    public static final double CUTOFF_SOL_FRACTION = 0.75;
    public static final long CUTOFF_MTC_MS = CUTOFF_MTC_HOURS * 3_600_000L;
    public static final double SPEED_OF_LIGHT_M_PER_S = 299_792_458.0;
    public static final double AU_KM = 149_597_870.7;
    public static final long MS_PER_DAY = 86_400_000L;

    private Mars24Constants() {}
}
