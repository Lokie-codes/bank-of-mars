package com.bankofmars.transfer.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.bankofmars.shared.domain.TransferStatus;
import com.bankofmars.shared.error.DomainException;
import org.junit.jupiter.api.Test;

class TransferStateMachineTest {

    @Test
    void allowsCanonicalHappyAndRecoveryPaths() {
        assertThat(TransferStateMachine.canTransition(TransferStatus.INITIATED, TransferStatus.SETTLED)).isTrue();
        assertThat(TransferStateMachine.canTransition(TransferStatus.INITIATED, TransferStatus.QUEUED_FOR_EARTH)).isTrue();
        assertThat(TransferStateMachine.canTransition(TransferStatus.QUEUED_FOR_EARTH, TransferStatus.IN_TRANSIT)).isTrue();
        assertThat(TransferStateMachine.canTransition(TransferStatus.QUEUED_FOR_EARTH, TransferStatus.CANCELLED)).isTrue();
        assertThat(TransferStateMachine.canTransition(TransferStatus.IN_TRANSIT, TransferStatus.RETRYING)).isTrue();
        assertThat(TransferStateMachine.canTransition(TransferStatus.RETRYING, TransferStatus.IN_TRANSIT)).isTrue();
        assertThat(TransferStateMachine.canTransition(TransferStatus.RETRYING, TransferStatus.DEAD_LETTER)).isTrue();
        assertThat(TransferStateMachine.canTransition(TransferStatus.DEAD_LETTER, TransferStatus.QUEUED_FOR_EARTH)).isTrue();
        assertThat(TransferStateMachine.canTransition(TransferStatus.IN_TRANSIT, TransferStatus.EARTH_RECEIVED)).isTrue();
        assertThat(TransferStateMachine.canTransition(TransferStatus.EARTH_RECEIVED, TransferStatus.SETTLED)).isTrue();
        assertThat(TransferStateMachine.canTransition(TransferStatus.SETTLED, TransferStatus.REVERSED)).isTrue();
    }

    @Test
    void rejectsIllegalRegressionsAndPostDispatchCancel() {
        assertThatThrownBy(() -> TransferStateMachine.requireTransition(
                TransferStatus.IN_TRANSIT, TransferStatus.CANCELLED))
                .isInstanceOf(DomainException.class);
        assertThatThrownBy(() -> TransferStateMachine.requireTransition(
                TransferStatus.REVERSED, TransferStatus.SETTLED))
                .isInstanceOf(DomainException.class);
        assertThatThrownBy(() -> TransferStateMachine.requireTransition(
                TransferStatus.CANCELLED, TransferStatus.QUEUED_FOR_EARTH))
                .isInstanceOf(DomainException.class);
    }
}
