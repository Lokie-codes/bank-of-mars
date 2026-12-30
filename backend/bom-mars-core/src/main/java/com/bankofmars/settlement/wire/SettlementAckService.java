package com.bankofmars.settlement.wire;

import com.bankofmars.audit.AuditLogService;
import com.bankofmars.ledger.account.SystemAccountResolver;
import com.bankofmars.ledger.posting.JournalPoster;
import com.bankofmars.ledger.posting.JournalPoster.JournalLeg;
import com.bankofmars.outbox.OutboxAndNotificationService;
import com.bankofmars.shared.domain.Currency;
import com.bankofmars.shared.domain.LedgerSide;
import com.bankofmars.shared.domain.ValueDate;
import com.bankofmars.time.math.CutoffAssignment;
import com.bankofmars.time.service.TimeAndLinkService;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Closes gross interplanetary clearing obligations upon verified Earth ACK (ADR-004, ADR-009):
 * - M2E: DR EARTH_CLEARING_OUT / CR RESERVE_BACKING_MRS -> SETTLED
 * - E2M: DR EARTH_CLEARING_IN  / CR Recipient CHECKING -> SETTLED
 * Idempotent: duplicate ACK for an already-SETTLED row is a clean no-op.
 */
@Service
public class SettlementAckService {

    private static final Logger LOG = LoggerFactory.getLogger(SettlementAckService.class);

    public record SettlementAckOutcome(boolean alreadySettled, String earthRef, String status) {}

    private record PendingSettlementRow(
            UUID settlementId,
            UUID transferId,
            String direction,
            String state,
            long amountMinor,
            Long settlementMinor,
            UUID toAccountId,
            long msdValueDate,
            String transferStatus,
            UUID initiatedBy
    ) {}

    private final JdbcClient jdbc;
    private final SystemAccountResolver systemAccounts;
    private final JournalPoster journalPoster;
    private final TimeAndLinkService timeAndLink;
    private final OutboxAndNotificationService outbox;
    private final AuditLogService auditLog;
    private final Clock clock;

    public SettlementAckService(
            JdbcClient jdbc,
            SystemAccountResolver systemAccounts,
            JournalPoster journalPoster,
            TimeAndLinkService timeAndLink,
            OutboxAndNotificationService outbox,
            AuditLogService auditLog,
            Clock clock) {
        this.jdbc = jdbc;
        this.systemAccounts = systemAccounts;
        this.journalPoster = journalPoster;
        this.timeAndLink = timeAndLink;
        this.outbox = outbox;
        this.auditLog = auditLog;
        this.clock = clock;
    }

    @Transactional
    public SettlementAckOutcome settleOnVerifiedAck(String earthRef, String ackStatus) {
        var rowOpt = jdbc.sql("""
                        SELECT es.id, es.transfer_id, es.direction, es.state,
                               t.amount_minor, t.settlement_amount_minor, t.to_account_id,
                               t.msd_value_date, t.status AS transfer_status, t.initiated_by
                        FROM earth_settlements es
                        JOIN transfers t ON t.id = es.transfer_id
                        WHERE es.earth_ref = :ref
                        FOR UPDATE OF es, t
                        """)
                .param("ref", earthRef)
                .query((rs, rowNum) -> new PendingSettlementRow(
                        rs.getObject("id", UUID.class),
                        rs.getObject("transfer_id", UUID.class),
                        rs.getString("direction"),
                        rs.getString("state"),
                        rs.getLong("amount_minor"),
                        rs.getObject("settlement_amount_minor", Long.class),
                        rs.getObject("to_account_id", UUID.class),
                        rs.getLong("msd_value_date"),
                        rs.getString("transfer_status"),
                        rs.getObject("initiated_by", UUID.class)))
                .optional();

        if (rowOpt.isEmpty()) {
            LOG.warn("Ignoring ACK for unknown earthRef={}", earthRef);
            return new SettlementAckOutcome(false, earthRef, "UNKNOWN_REF");
        }

        PendingSettlementRow r = rowOpt.get();
        UUID settlementId = r.settlementId();
        UUID transferId = r.transferId();
        String direction = r.direction();
        String state = r.state();
        long amountMinor = r.amountMinor();
        Long settlementMinor = r.settlementMinor();
        UUID toAccountId = r.toAccountId();
        long msdValueDate = r.msdValueDate();
        String transferStatus = r.transferStatus();
        UUID initiatedBy = r.initiatedBy();

        if ("SETTLED".equals(state) || "SETTLED".equals(transferStatus)) {
            return new SettlementAckOutcome(true, earthRef, "SETTLED");
        }
        if ("CANCELLED".equals(state) || "REVERSED".equals(transferStatus)) {
            LOG.warn("ACK arrived for terminal transfer={} state={}; requires manual recon", transferId, state);
            return new SettlementAckOutcome(false, earthRef, "CONFLICT_" + state);
        }

        Instant now = clock.instant();
        CutoffAssignment cutoff = timeAndLink.assignValueDate(now);
        ValueDate vd = new ValueDate(cutoff.earthValueDate(), msdValueDate, cutoff.cutoffRuleVersion());

        if ("MARS_TO_EARTH".equals(direction)) {
            // Close gross EARTH_CLEARING_OUT against RESERVE_BACKING_MRS (ADR-004)
            UUID clrOut = systemAccounts.resolveShardedAccountId(
                    "MRS-SYS-EARTH-CLR-OUT", "EARTH_CLEARING_OUT", "MRS", transferId);
            UUID reserveMrs = systemAccounts.resolveSystemAccountId("RESERVE_BACKING_MRS", "MRS");
            journalPoster.postJournal(UUID.randomUUID(), transferId, "TRANSFER", settlementId, vd, now, List.of(
                    new JournalLeg(clrOut, LedgerSide.DEBIT, amountMinor, Currency.MRS),
                    new JournalLeg(reserveMrs, LedgerSide.CREDIT, amountMinor, Currency.MRS)));
        } else if ("EARTH_TO_MARS".equals(direction) && toAccountId != null) {
            long creditMinor = settlementMinor != null ? settlementMinor : amountMinor;
            UUID clrIn = systemAccounts.resolveShardedAccountId(
                    "MRS-SYS-EARTH-CLR-IN", "EARTH_CLEARING_IN", "MRS", transferId);
            journalPoster.postJournal(UUID.randomUUID(), transferId, "TRANSFER", settlementId, vd, now, List.of(
                    new JournalLeg(clrIn, LedgerSide.DEBIT, creditMinor, Currency.MRS),
                    new JournalLeg(toAccountId, LedgerSide.CREDIT, creditMinor, Currency.MRS)));
        }

        jdbc.sql("""
                        UPDATE earth_settlements
                        SET state = 'SETTLED',
                            locked_by = NULL,
                            locked_until = NULL,
                            earth_received_at = COALESCE(earth_received_at, :now),
                            settled_at = :now,
                            last_error = NULL,
                            updated_at = :now
                        WHERE id = :id
                        """)
                .param("now", Timestamp.from(now))
                .param("id", settlementId)
                .update();

        jdbc.sql("""
                        UPDATE transfers
                        SET status = 'SETTLED',
                            settled_at = :now,
                            updated_at = :now
                        WHERE id = :tid
                        """)
                .param("now", Timestamp.from(now))
                .param("tid", transferId)
                .update();

        outbox.enqueueEvent("TRANSFER", transferId, "transfer.settled",
                Map.of("transferId", transferId.toString(), "direction", direction, "status", "SETTLED"), now);
        outbox.createNotificationIdempotent(initiatedBy, transferId, "TRANSFER_SETTLED",
                "settled:" + transferId, Map.of("earthRef", earthRef, "ackStatus", ackStatus == null ? "EARTH_RECEIVED" : ackStatus), now);
        auditLog.record(null, "SYSTEM", "TRANSFER_SETTLED_BY_ACK", "TRANSFER", transferId.toString(),
                Map.of("status", transferStatus), Map.of("status", "SETTLED", "earthRef", earthRef),
                "Verified Earth settlement acknowledgement", msdValueDate, now);

        return new SettlementAckOutcome(false, earthRef, "SETTLED");
    }
}
