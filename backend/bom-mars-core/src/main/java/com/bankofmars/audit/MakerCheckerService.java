package com.bankofmars.audit;

import com.bankofmars.shared.error.DomainException;
import com.bankofmars.shared.error.ErrorCode;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Four-eyes maker-checker approval engine enforcing {@code checker_id != maker_id}.
 */
@Service
public class MakerCheckerService {

    public record ApprovalDto(
            UUID id,
            String actionType,
            String targetId,
            String status,
            UUID makerId,
            String makerReason,
            UUID checkerId,
            Instant expiresAt
    ) {}

    public record ApprovalRecord(
            UUID id,
            String actionType,
            String targetType,
            String targetId,
            String payloadJson,
            UUID makerId,
            String makerReason,
            UUID checkerId,
            String status,
            Instant expiresAt
    ) {}

    private final JdbcClient jdbc;
    private final AuditLogService auditLog;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final MeterRegistry meterRegistry;
    private final Map<String, Consumer<ApprovalRecord>> approveHandlers = new ConcurrentHashMap<>();

    /** Backwards-compatible constructor used by existing tests. */
    public MakerCheckerService(
            JdbcClient jdbc, AuditLogService auditLog, ObjectMapper objectMapper, Clock clock) {
        this(jdbc, auditLog, objectMapper, clock, null);
    }

    @Autowired
    public MakerCheckerService(
            JdbcClient jdbc,
            AuditLogService auditLog,
            ObjectMapper objectMapper,
            Clock clock,
            MeterRegistry meterRegistry) {
        this.jdbc = jdbc;
        this.auditLog = auditLog;
        this.objectMapper = objectMapper;
        this.clock = clock;
        this.meterRegistry = meterRegistry;
    }

    public void registerApprovalHandler(String actionType, Consumer<ApprovalRecord> handler) {
        approveHandlers.put(actionType, handler);
    }

    public List<ApprovalDto> listApprovals(String status, String actionType, int limit) {
        int clamped = Math.max(1, Math.min(200, limit));
        StringBuilder sql = new StringBuilder("""
                SELECT id, action_type, target_id, status, maker_id, maker_reason, checker_id, expires_at
                FROM maker_checker_approvals
                WHERE 1=1
                """);
        boolean hasStatus = status != null && !status.isBlank();
        boolean hasAction = actionType != null && !actionType.isBlank();
        if (hasStatus) {
            sql.append(" AND status = :status");
        }
        if (hasAction) {
            sql.append(" AND action_type = :actionType");
        }
        sql.append(" ORDER BY created_at DESC LIMIT :limit");
        var spec = jdbc.sql(sql.toString()).param("limit", clamped);
        if (hasStatus) spec = spec.param("status", status.trim().toUpperCase());
        if (hasAction) spec = spec.param("actionType", actionType.trim().toUpperCase());
        return spec.query((rs, rowNum) -> new ApprovalDto(
                rs.getObject("id", UUID.class),
                rs.getString("action_type"),
                rs.getString("target_id"),
                rs.getString("status"),
                rs.getObject("maker_id", UUID.class),
                rs.getString("maker_reason"),
                rs.getObject("checker_id", UUID.class),
                rs.getTimestamp("expires_at").toInstant()))
                .list();
    }

    @Transactional
    public ApprovalDto createPending(
            String actionType,
            String targetType,
            String targetId,
            Map<String, Object> payload,
            UUID makerId,
            String makerReason,
            long msdValueDate) {
        Instant now = clock.instant();
        Instant expiresAt = now.plus(Duration.ofHours(24));
        UUID id = UUID.randomUUID();
        String json;
        try {
            json = objectMapper.writeValueAsString(payload == null ? Map.of() : payload);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Invalid approval payload", e);
        }
        jdbc.sql("""
                        INSERT INTO maker_checker_approvals (
                            id, action_type, target_type, target_id, payload,
                            maker_id, maker_reason, status, expires_at, created_at
                        ) VALUES (
                            :id, :actionType, :targetType, :targetId, CAST(:payload AS jsonb),
                            :makerId, :reason, 'PENDING', :expiresAt, :now
                        )
                        """)
                .param("id", id)
                .param("actionType", actionType)
                .param("targetType", targetType)
                .param("targetId", targetId)
                .param("payload", json)
                .param("makerId", makerId)
                .param("reason", makerReason)
                .param("expiresAt", Timestamp.from(expiresAt))
                .param("now", Timestamp.from(now))
                .update();
        auditLog.record(makerId, "OPS", "APPROVAL_CREATED_" + actionType, targetType, targetId,
                null, Map.of("approvalId", id.toString(), "status", "PENDING"),
                makerReason, msdValueDate, now);
        recordMetric(actionType, "CREATED");
        return new ApprovalDto(id, actionType, targetId, "PENDING", makerId, makerReason, null, expiresAt);
    }

    @Transactional
    public ApprovalDto decide(UUID approvalId, UUID checkerId, String decision, String checkerReason, long msdValueDate) {
        Instant now = clock.instant();
        ApprovalRecord row = jdbc.sql("""
                        SELECT id, action_type, target_type, target_id, payload::text,
                               maker_id, maker_reason, checker_id, status, expires_at
                        FROM maker_checker_approvals
                        WHERE id = :id
                        FOR UPDATE
                        """)
                .param("id", approvalId)
                .query((rs, rowNum) -> new ApprovalRecord(
                        rs.getObject("id", UUID.class),
                        rs.getString("action_type"),
                        rs.getString("target_type"),
                        rs.getString("target_id"),
                        rs.getString("payload"),
                        rs.getObject("maker_id", UUID.class),
                        rs.getString("maker_reason"),
                        rs.getObject("checker_id", UUID.class),
                        rs.getString("status"),
                        rs.getTimestamp("expires_at").toInstant()))
                .optional()
                .orElseThrow(() -> DomainException.notFound("Approval request not found"));

        if (!"PENDING".equals(row.status())) {
            throw new DomainException(ErrorCode.ILLEGAL_STATE_TRANSITION, "Approval already decided: " + row.status());
        }
        if (row.makerId().equals(checkerId)) {
            throw new DomainException(ErrorCode.FORBIDDEN, "Four-eyes violation: checker must differ from maker");
        }
        if (!row.expiresAt().isAfter(now)) {
            jdbc.sql("UPDATE maker_checker_approvals SET status = 'EXPIRED', decided_at = :now WHERE id = :id")
                    .param("now", Timestamp.from(now))
                    .param("id", approvalId)
                    .update();
            throw new DomainException(ErrorCode.ILLEGAL_STATE_TRANSITION, "Approval request has expired");
        }

        String newStatus = "APPROVE".equals(decision) ? "APPROVED" : "REJECTED";
        jdbc.sql("""
                        UPDATE maker_checker_approvals
                        SET status = :status, checker_id = :checkerId, checker_reason = :reason, decided_at = :now
                        WHERE id = :id
                        """)
                .param("status", newStatus)
                .param("checkerId", checkerId)
                .param("reason", checkerReason)
                .param("now", Timestamp.from(now))
                .param("id", approvalId)
                .update();

        auditLog.record(checkerId, "OPS", "APPROVAL_" + newStatus + "_" + row.actionType(),
                row.targetType(), row.targetId(),
                Map.of("status", "PENDING"), Map.of("status", newStatus),
                checkerReason, msdValueDate, now);
        recordMetric(row.actionType(), newStatus);

        if ("APPROVED".equals(newStatus)) {
            Consumer<ApprovalRecord> handler = approveHandlers.get(row.actionType());
            if (handler != null) {
                handler.accept(row);
            }
        }
        return new ApprovalDto(
                row.id(), row.actionType(), row.targetId(), newStatus,
                row.makerId(), row.makerReason(), checkerId, row.expiresAt());
    }

    private void recordMetric(String actionType, String decision) {
        if (meterRegistry != null) {
            Counter.builder("bom.maker.checker.events.total")
                    .tag("action_type", actionType)
                    .tag("decision", decision)
                    .register(meterRegistry)
                    .increment();
        }
    }
}
