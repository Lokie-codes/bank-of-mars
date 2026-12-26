package com.bankofmars.shared.domain;

/**
 * Anti-Sybil settlement queue priority tiers (ADR-009). Lower numeric code drains first.
 */
public enum PriorityTier {
    MEDICAL_LIFE_SUPPORT(10),
    PAYROLL(20),
    FAMILY_PERSONAL(30),
    COMMERCIAL(50);

    private final int code;

    PriorityTier(int code) {
        this.code = code;
    }

    public int code() {
        return code;
    }

    public static PriorityTier fromCode(int code) {
        for (PriorityTier tier : values()) {
            if (tier.code == code) {
                return tier;
            }
        }
        throw new IllegalArgumentException("Unknown priority tier code: " + code);
    }
}
