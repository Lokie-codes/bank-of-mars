package com.bankofmars.shared.domain;

/**
 * Canonical 10-state transfer and settlement lifecycle (ADR-009).
 */
public enum TransferStatus {
    INITIATED,
    QUEUED_FOR_EARTH,
    IN_TRANSIT,
    RETRYING,
    EARTH_RECEIVED,
    SETTLED,
    CANCELLED,
    FAILED,
    REVERSED,
    DEAD_LETTER
}
