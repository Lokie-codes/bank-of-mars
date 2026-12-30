package com.bankofmars.settlement.api;

import com.bankofmars.audit.AuditLogService;
import com.bankofmars.audit.MakerCheckerService;
import com.bankofmars.audit.MakerCheckerService.ApprovalDto;
import com.bankofmars.auth.security.AuthPrincipal;
import com.bankofmars.auth.security.OwnershipGuard;
import com.bankofmars.ledger.idempotency.IdempotencyService;
import com.bankofmars.ledger.idempotency.IdempotentTxRunner;
import com.bankofmars.ledger.idempotency.IdempotentTxRunner.HttpPayload;
import com.bankofmars.shared.error.DomainException;
import com.bankofmars.shared.error.ErrorCode;
import com.bankofmars.shared.pagination.CursorCodec;
import com.bankofmars.shared.pagination.CursorCodec.QueueCursor;
import com.bankofmars.shared.pagination.PageResponse;
import com.bankofmars.shared.web.PaginationSupport;
import com.bankofmars.time.service.TimeAndLinkService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin")
@Tag(name = "Admin — Queue & DLQ", description = "Interplanetary settlement queue inspection, four-eyes DLQ replay, and abandon actions")
public class EarthQueueAdminController {

    public record SettlementQueueItemDto(
            UUID id,
            UUID transferId,
            long messageSeq,
            String direction,
            String state,
            int priority,
            int attempts,
            int maxAttempts,
            Instant nextRetryAt,
            String lastError
    ) {}

    public record ReasonRequest(@NotBlank @Size(min = 10, max = 500) String reason) {}

    public record AbandonResultDto(UUID id, UUID transferId, String state, String reason) {}

    private record SettlementStateRow(UUID transferId, String state) {}

    private final JdbcClient jdbc;
    private final MakerCheckerService makerChecker;
    private final OwnershipGuard ownershipGuard;
    private final TimeAndLinkService timeAndLink;
    private final AuditLogService auditLog;
    private final Clock clock;
    private final IdempotencyService idempotency;
    private final IdempotentTxRunner idempotentRunner;
    private final ObjectMapper objectMapper;

    public EarthQueueAdminController(
            JdbcClient jdbc,
            MakerCheckerService makerChecker,
            OwnershipGuard ownershipGuard,
            TimeAndLinkService timeAndLink,
            AuditLogService auditLog,
            Clock clock) {
        this(jdbc, makerChecker, ownershipGuard, timeAndLink, auditLog, clock, null, null,
                new ObjectMapper().findAndRegisterModules());
    }

    @Autowired
    public EarthQueueAdminController(
            JdbcClient jdbc,
            MakerCheckerService makerChecker,
            OwnershipGuard ownershipGuard,
            TimeAndLinkService timeAndLink,
            AuditLogService auditLog,
            Clock clock,
            IdempotencyService idempotency,
            IdempotentTxRunner idempotentRunner,
            ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.makerChecker = makerChecker;
        this.ownershipGuard = ownershipGuard;
        this.timeAndLink = timeAndLink;
        this.auditLog = auditLog;
        this.clock = clock;
        this.idempotency = idempotency;
        this.idempotentRunner = idempotentRunner;
        this.objectMapper = objectMapper;

        // Wire DLQ_RETRY approval execution so approved retries actually re-queue the row!
        makerChecker.registerApprovalHandler("DLQ_RETRY", record -> {
            UUID settlementId = UUID.fromString(record.targetId());
            Instant now = clock.instant();
            jdbc.sql("""
                            UPDATE earth_settlements
                            SET state = 'RETRYING',
                                attempts = 0,
                                next_retry_at = :now,
                                locked_by = NULL,
                                locked_until = NULL,
                                last_error = NULL,
                                updated_at = :now
                            WHERE id = :id AND state IN ('DEAD_LETTER','RETRYING','FAILED')
                            """)
                    .param("now", Timestamp.from(now))
                    .param("id", settlementId)
                    .update();
            jdbc.sql("""
                            UPDATE transfers
                            SET status = 'RETRYING',
                                failure_code = NULL,
                                updated_at = :now
                            WHERE id = (SELECT transfer_id FROM earth_settlements WHERE id = :id)
                              AND status IN ('DEAD_LETTER','RETRYING','FAILED')
                            """)
                    .param("now", Timestamp.from(now))
                    .param("id", settlementId)
                    .update();
        });
    }

    @GetMapping("/earth-queue")
    @Operation(
            summary = "List interplanetary settlement queue (keyset paginated)",
            description = "Ordered by (priority ASC, next_retry_at ASC, message_seq ASC) with opaque Base64URL cursor pagination.")
    public PageResponse<SettlementQueueItemDto> listQueue(
            @RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "50") int limit,
            @RequestParam(required = false) String state) {
        ownershipGuard.requireAnyRole("OPS", "ADMIN", "AUDITOR");
        return queryQueuePage(state, cursor, limit);
    }

    @GetMapping("/dlq")
    @Operation(
            summary = "List dead-lettered settlements (keyset paginated)",
            description = "Alias of /earth-queue?state=DEAD_LETTER.")
    public PageResponse<SettlementQueueItemDto> listDlq(
            @RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "50") int limit) {
        ownershipGuard.requireAnyRole("OPS", "ADMIN", "AUDITOR");
        return queryQueuePage("DEAD_LETTER", cursor, limit);
    }

    @PostMapping(value = {"/earth-queue/{id}/retry", "/dlq/{id}/replay"}, produces = MediaType.APPLICATION_JSON_VALUE)
    @Operation(
            summary = "Propose DLQ replay (four-eyes maker-checker)",
            description = "Creates a PENDING DLQ_RETRY approval. Replays idempotently when Idempotency-Key header is supplied.")
    @ApiResponse(responseCode = "202", description = "Pending approval created (or idempotently replayed)")
    @ApiResponse(responseCode = "404", description = "Settlement queue item not found")
    public ResponseEntity<String> requestDlqRetry(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @PathVariable UUID id,
            @Valid @RequestBody ReasonRequest req) {
        AuthPrincipal principal = ownershipGuard.requireAnyRole("OPS", "ADMIN");
        boolean useIdem = idempotency != null && idempotentRunner != null
                && idempotencyKey != null && !idempotencyKey.isBlank();
        String path = "/api/v1/admin/earth-queue/" + id + "/retry";
        if (useIdem) {
            String hash = idempotency.computeRequestHash("POST", path, id + "|" + req.reason());
            var outcome = idempotentRunner.execute(
                    principal.userId(), idempotencyKey, "POST", path, hash,
                    () -> new HttpPayload<>(HttpStatus.ACCEPTED.value(),
                            createDlqRetryApproval(principal, id, req.reason())));
            return ResponseEntity.status(outcome.httpStatus())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(outcome.bodyJson());
        }
        ApprovalDto dto = createDlqRetryApproval(principal, id, req.reason());
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .contentType(MediaType.APPLICATION_JSON)
                .body(toJson(dto));
    }

    private ApprovalDto createDlqRetryApproval(AuthPrincipal principal, UUID id, String reason) {
        Boolean exists = jdbc.sql("SELECT EXISTS (SELECT 1 FROM earth_settlements WHERE id = :id)")
                .param("id", id).query(Boolean.class).single();
        if (!Boolean.TRUE.equals(exists)) {
            throw DomainException.notFound("Settlement queue item not found");
        }
        long msd = timeAndLink.assignValueDate(timeAndLink.nowUtc()).msdValueDate();
        return makerChecker.createPending(
                "DLQ_RETRY", "EARTH_SETTLEMENT", id.toString(),
                Map.of("settlementId", id.toString()),
                principal.userId(), reason, msd);
    }

    @PostMapping({"/earth-queue/{id}/abandon", "/dlq/{id}/abandon"})
    @Transactional
    @Operation(summary = "Abandon a DEAD_LETTER or RETRYING settlement item")
    public AbandonResultDto abandonItem(
            @PathVariable UUID id,
            @Valid @RequestBody ReasonRequest req) {
        AuthPrincipal principal = ownershipGuard.requireAnyRole("OPS", "ADMIN");
        SettlementStateRow row = jdbc.sql("SELECT transfer_id, state FROM earth_settlements WHERE id = :id FOR UPDATE")
                .param("id", id)
                .query((rs, rowNum) -> new SettlementStateRow(
                        rs.getObject("transfer_id", UUID.class), rs.getString("state")))
                .optional()
                .orElseThrow(() -> DomainException.notFound("Settlement queue item not found"));
        UUID transferId = row.transferId();
        String prevState = row.state();
        if (!"DEAD_LETTER".equals(prevState) && !"RETRYING".equals(prevState)) {
            throw new DomainException(ErrorCode.ILLEGAL_STATE_TRANSITION,
                    "Only DEAD_LETTER or RETRYING items can be abandoned (current: " + prevState + ")");
        }
        Instant now = clock.instant();
        long msd = timeAndLink.assignValueDate(now).msdValueDate();
        jdbc.sql("""
                        UPDATE earth_settlements
                        SET state = 'FAILED', locked_by = NULL, locked_until = NULL,
                            last_error = 'ABANDONED_BY_OPS', updated_at = :now
                        WHERE id = :id
                        """)
                .param("now", Timestamp.from(now))
                .param("id", id)
                .update();
        jdbc.sql("""
                        UPDATE transfers
                        SET status = 'FAILED', failure_code = 'ABANDONED_BY_OPS', updated_at = :now
                        WHERE id = :tid
                        """)
                .param("now", Timestamp.from(now))
                .param("tid", transferId)
                .update();
        auditLog.record(principal.userId(), principal.hasRole("ADMIN") ? "ADMIN" : "OPS",
                "DLQ_ITEM_ABANDONED", "EARTH_SETTLEMENT", id.toString(),
                Map.of("state", prevState), Map.of("state", "FAILED", "transferId", transferId.toString()),
                req.reason(), msd, now);
        return new AbandonResultDto(id, transferId, "FAILED", req.reason());
    }

    private PageResponse<SettlementQueueItemDto> queryQueuePage(String state, String cursor, int limit) {
        int clamped = PaginationSupport.clampLimit(limit, 100);
        QueueCursor decoded = PaginationSupport.decodeQueueOrBadRequest(cursor);
        StringBuilder sql = new StringBuilder("""
                SELECT id, transfer_id, message_seq, direction, state, priority,
                       attempts, max_attempts, next_retry_at, last_error
                FROM earth_settlements
                WHERE 1=1
                """);
        boolean hasState = state != null && !state.isBlank();
        if (hasState) {
            sql.append(" AND state = :state");
        }
        if (decoded != null) {
            sql.append(" AND (priority, next_retry_at, message_seq) > (:cp, :ct, :cs)");
        }
        sql.append(" ORDER BY priority ASC, next_retry_at ASC, message_seq ASC LIMIT :limit");

        var spec = jdbc.sql(sql.toString()).param("limit", clamped + 1);
        if (hasState) {
            spec = spec.param("state", state.trim().toUpperCase());
        }
        if (decoded != null) {
            spec = spec.param("cp", decoded.priority())
                    .param("ct", Timestamp.from(decoded.nextRetryAt()))
                    .param("cs", decoded.messageSeq());
        }
        List<SettlementQueueItemDto> fetched = spec.query((rs, rowNum) -> new SettlementQueueItemDto(
                rs.getObject("id", UUID.class),
                rs.getObject("transfer_id", UUID.class),
                rs.getLong("message_seq"),
                rs.getString("direction"),
                rs.getString("state"),
                rs.getInt("priority"),
                rs.getInt("attempts"),
                rs.getInt("max_attempts"),
                rs.getTimestamp("next_retry_at").toInstant(),
                rs.getString("last_error")))
                .list();

        return PaginationSupport.slicePage(
                fetched,
                clamped,
                item -> CursorCodec.encodeQueueCursor(item.priority(), item.nextRetryAt(), item.messageSeq()));
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize queue response", e);
        }
    }
}
