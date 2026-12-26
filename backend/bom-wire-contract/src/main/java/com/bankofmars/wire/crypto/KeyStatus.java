package com.bankofmars.wire.crypto;

/**
 * Lifecycle state of an asymmetric signing key registered in a {@link KeyRing}.
 *
 * <p>Per ADR-008, during key rotation the outgoing key transitions from {@link #ACTIVE}
 * to {@link #VERIFY_ONLY} for at least 21 days so messages signed prior to a 14-sol
 * solar conjunction blackout still verify after communications resume, before finally
 * moving to {@link #RETIRED}.
 */
public enum KeyStatus {
    /** Key may both sign new payloads and verify received payloads within its validity window. */
    ACTIVE,
    /** Key may verify previously signed payloads within its validity window, but must not sign new ones. */
    VERIFY_ONLY,
    /** Key is permanently deactivated and may neither sign nor verify payloads. */
    RETIRED
}
