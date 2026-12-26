package com.bankofmars.transfer.domain;

import com.bankofmars.shared.domain.TransferStatus;
import com.bankofmars.shared.error.DomainException;
import com.bankofmars.shared.error.ErrorCode;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * Canonical 10-state transfer lifecycle enforced per ADR-009.
 * Terminal absorbing states for automated workers: SETTLED, CANCELLED, FAILED, REVERSED.
 */
public final class TransferStateMachine {

    private static final Map<TransferStatus, Set<TransferStatus>> ALLOWED = new EnumMap<>(TransferStatus.class);

    static {
        ALLOWED.put(TransferStatus.INITIATED, EnumSet.of(
                TransferStatus.SETTLED,
                TransferStatus.QUEUED_FOR_EARTH,
                TransferStatus.FAILED));
        ALLOWED.put(TransferStatus.QUEUED_FOR_EARTH, EnumSet.of(
                TransferStatus.IN_TRANSIT,
                TransferStatus.CANCELLED,
                TransferStatus.FAILED));
        ALLOWED.put(TransferStatus.IN_TRANSIT, EnumSet.of(
                TransferStatus.EARTH_RECEIVED,
                TransferStatus.SETTLED,
                TransferStatus.RETRYING,
                TransferStatus.DEAD_LETTER));
        ALLOWED.put(TransferStatus.RETRYING, EnumSet.of(
                TransferStatus.IN_TRANSIT,
                TransferStatus.DEAD_LETTER));
        ALLOWED.put(TransferStatus.EARTH_RECEIVED, EnumSet.of(
                TransferStatus.SETTLED));
        ALLOWED.put(TransferStatus.DEAD_LETTER, EnumSet.of(
                TransferStatus.QUEUED_FOR_EARTH)); // four-eyes DLQ_RETRY only
        ALLOWED.put(TransferStatus.SETTLED, EnumSet.of(
                TransferStatus.REVERSED)); // OPS/ADMIN compensating reversal only
        ALLOWED.put(TransferStatus.CANCELLED, EnumSet.noneOf(TransferStatus.class));
        ALLOWED.put(TransferStatus.FAILED, EnumSet.noneOf(TransferStatus.class));
        ALLOWED.put(TransferStatus.REVERSED, EnumSet.noneOf(TransferStatus.class));
    }

    private TransferStateMachine() {}

    public static boolean canTransition(TransferStatus from, TransferStatus to) {
        if (from == null || to == null) {
            return false;
        }
        return ALLOWED.getOrDefault(from, Set.of()).contains(to);
    }

    public static void requireTransition(TransferStatus from, TransferStatus to) {
        if (!canTransition(from, to)) {
            throw new DomainException(
                    ErrorCode.ILLEGAL_STATE_TRANSITION,
                    "Illegal transfer state transition: " + from + " -> " + to);
        }
    }

    public static boolean isTerminal(TransferStatus status) {
        return status == TransferStatus.SETTLED
                || status == TransferStatus.CANCELLED
                || status == TransferStatus.FAILED
                || status == TransferStatus.REVERSED;
    }
}
