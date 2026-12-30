package com.bankofmars.observability;

import com.bankofmars.auth.security.OwnershipGuard;
import com.bankofmars.shared.pagination.CursorCodec;
import com.bankofmars.shared.pagination.CursorCodec.CompositeCursor;
import com.bankofmars.shared.pagination.PageResponse;
import com.bankofmars.shared.web.PaginationSupport;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Staff-only endpoints for in-app structured log viewing ({@code GET /api/v1/logs}) and
 * immutable audit event exploration ({@code GET /api/v1/audit}) with keyset pagination.
 */
@RestController
@RequestMapping("/api/v1")
@Tag(name = "Observability", description = "Staff-only structured log ring buffer and immutable audit trail")
public class LogsAndAuditController {

    public record LogsResponse(
            List<StructuredLogEntry> items,
            int totalBuffered,
            int capacity
    ) {}

    public record AuditEventDto(
            UUID id,
            UUID actorId,
            String actorRole,
            String traceId,
            String action,
            String entityType,
            String entityId,
            String beforeStateJson,
            String afterStateJson,
            String reason,
            long msdValueDate,
            Instant createdAt
    ) {}

    public record AuditEventsResponse(
            List<AuditEventDto> items,
            int count,
            String nextCursor,
            boolean hasMore
    ) {}

    private final JdbcClient jdbc;
    private final OwnershipGuard ownershipGuard;

    public LogsAndAuditController(JdbcClient jdbc, OwnershipGuard ownershipGuard) {
        this.jdbc = jdbc;
        this.ownershipGuard = ownershipGuard;
    }

    @GetMapping("/logs")
    @Operation(summary = "Query recent structured logs", description = "Reads from the in-memory 2,000-entry structured log ring buffer with correlation filtering.")
    public LogsResponse getLogs(
            @RequestParam(required = false) String level,
            @RequestParam(required = false) String logger,
            @RequestParam(required = false) String service,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String traceId,
            @RequestParam(required = false) String transferId,
            @RequestParam(defaultValue = "100") int limit) {
        ownershipGuard.requireAnyRole("OPS", "ADMIN", "AUDITOR");
        LogRingBuffer ring = LogRingBuffer.getInstance();
        List<StructuredLogEntry> items = ring.query(level, logger, service, search, traceId, transferId, limit);
        return new LogsResponse(items, ring.size(), ring.capacity());
    }

    @GetMapping("/audit")
    @Operation(
            summary = "Query immutable audit trail (keyset paginated)",
            description = "Ordered by (created_at DESC, id DESC) with opaque Base64URL cursor pagination.")
    public AuditEventsResponse getAuditEvents(
            @RequestParam(required = false) String action,
            @RequestParam(required = false) String actorRole,
            @RequestParam(required = false) String entityType,
            @RequestParam(required = false) String entityId,
            @RequestParam(required = false) String traceId,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "100") int limit) {
        ownershipGuard.requireAnyRole("OPS", "ADMIN", "AUDITOR");
        int clamped = PaginationSupport.clampLimit(limit, 500);
        CompositeCursor decoded = PaginationSupport.decodeCompositeOrBadRequest(cursor);

        StringBuilder sql = new StringBuilder("""
                SELECT id, actor_id, actor_role, trace_id, action, entity_type, entity_id,
                       before_state::text, after_state::text, reason, msd_value_date, created_at
                FROM audit_log
                WHERE 1=1
                """);
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("limit", clamped + 1);
        if (hasText(action)) {
            sql.append(" AND action ILIKE :action");
            params.put("action", "%" + action.trim() + "%");
        }
        if (hasText(actorRole)) {
            sql.append(" AND actor_role = :actorRole");
            params.put("actorRole", actorRole.trim().toUpperCase());
        }
        if (hasText(entityType)) {
            sql.append(" AND entity_type = :entityType");
            params.put("entityType", entityType.trim().toUpperCase());
        }
        if (hasText(entityId)) {
            sql.append(" AND entity_id = :entityId");
            params.put("entityId", entityId.trim());
        }
        if (hasText(traceId)) {
            sql.append(" AND trace_id = :traceId");
            params.put("traceId", traceId.trim());
        }
        if (hasText(search)) {
            sql.append(" AND (action ILIKE :search OR reason ILIKE :search OR entity_id ILIKE :search OR COALESCE(trace_id,'') ILIKE :search)");
            params.put("search", "%" + search.trim() + "%");
        }
        if (decoded != null) {
            sql.append(" AND (created_at, id) < (:beforeTs, :beforeId)");
            params.put("beforeTs", Timestamp.from(decoded.timestamp()));
            params.put("beforeId", decoded.id());
        }
        sql.append(" ORDER BY created_at DESC, id DESC LIMIT :limit");

        var spec = jdbc.sql(sql.toString());
        for (var entry : params.entrySet()) {
            spec = spec.param(entry.getKey(), entry.getValue());
        }

        List<AuditEventDto> fetched = spec.query((rs, rowNum) -> {
            Timestamp created = rs.getTimestamp("created_at");
            return new AuditEventDto(
                    rs.getObject("id", UUID.class),
                    rs.getObject("actor_id", UUID.class),
                    rs.getString("actor_role"),
                    rs.getString("trace_id"),
                    rs.getString("action"),
                    rs.getString("entity_type"),
                    rs.getString("entity_id"),
                    rs.getString("before_state"),
                    rs.getString("after_state"),
                    rs.getString("reason"),
                    rs.getLong("msd_value_date"),
                    created == null ? null : created.toInstant());
        }).list();

        PageResponse<AuditEventDto> page = PaginationSupport.slicePage(
                fetched, clamped, e -> CursorCodec.encodeComposite(e.createdAt(), e.id()));
        return new AuditEventsResponse(page.items(), page.items().size(), page.nextCursor(), page.hasMore());
    }

    private static boolean hasText(String s) {
        return s != null && !s.isBlank();
    }
}
