package com.bankofmars.settlement.api;

import com.bankofmars.audit.MakerCheckerService;
import com.bankofmars.audit.MakerCheckerService.ApprovalDto;
import com.bankofmars.auth.security.AuthPrincipal;
import com.bankofmars.auth.security.OwnershipGuard;
import com.bankofmars.shared.error.DomainException;
import com.bankofmars.shared.pagination.PageResponse;
import com.bankofmars.time.service.TimeAndLinkService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/earth-queue")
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

    private final JdbcClient jdbc;
    private final MakerCheckerService makerChecker;
    private final OwnershipGuard ownershipGuard;
    private final TimeAndLinkService timeAndLink;

    public EarthQueueAdminController(
            JdbcClient jdbc,
            MakerCheckerService makerChecker,
            OwnershipGuard ownershipGuard,
            TimeAndLinkService timeAndLink) {
        this.jdbc = jdbc;
        this.makerChecker = makerChecker;
        this.ownershipGuard = ownershipGuard;
        this.timeAndLink = timeAndLink;
    }

    @GetMapping
    public PageResponse<SettlementQueueItemDto> listQueue(
            @RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "50") int limit,
            @RequestParam(required = false) String state) {
        ownershipGuard.requireAnyRole("OPS", "ADMIN", "AUDITOR");
        int clamped = Math.max(1, Math.min(100, limit));
        String where = (state != null && !state.isBlank()) ? " WHERE state = :state " : "";
        var spec = jdbc.sql("""
                        SELECT id, transfer_id, message_seq, direction, state, priority,
                               attempts, max_attempts, next_retry_at, last_error
                        FROM earth_settlements
                        """ + where + """
                        ORDER BY priority ASC, next_retry_at ASC, message_seq ASC
                        LIMIT :limit
                        """)
                .param("limit", clamped);
        if (state != null && !state.isBlank()) {
            spec = spec.param("state", state);
        }
        List<SettlementQueueItemDto> items = spec.query((rs, rowNum) -> new SettlementQueueItemDto(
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
        return PageResponse.ofLastPage(items);
    }

    @PostMapping("/{id}/retry")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public ApprovalDto requestDlqRetry(
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @PathVariable UUID id,
            @Valid @RequestBody ReasonRequest req) {
        AuthPrincipal principal = ownershipGuard.requireAnyRole("OPS", "ADMIN");
        Boolean exists = jdbc.sql("SELECT EXISTS (SELECT 1 FROM earth_settlements WHERE id = :id)")
                .param("id", id).query(Boolean.class).single();
        if (!Boolean.TRUE.equals(exists)) {
            throw DomainException.notFound("Settlement queue item not found");
        }
        long msd = timeAndLink.assignValueDate(timeAndLink.nowUtc()).msdValueDate();
        return makerChecker.createPending(
                "DLQ_RETRY", "EARTH_SETTLEMENT", id.toString(),
                Map.of("settlementId", id.toString()),
                principal.userId(), req.reason(), msd);
    }
}
