package com.bankofmars.wire.envelope;

/**
 * Canonical wire message kinds for Mars &lt;-&gt; Earth clearing envelopes (ADR-008).
 */
public enum WireMessageKind {
    MARS_TO_EARTH_PAYMENT,
    EARTH_TO_MARS_PAYMENT,
    SETTLEMENT_ACK,
    RECON_SNAPSHOT;

    /**
     * Returns {@code true} when this message instructs a cross-planet payment leg.
     */
    public boolean isPayment() {
        return this == MARS_TO_EARTH_PAYMENT || this == EARTH_TO_MARS_PAYMENT;
    }
}
