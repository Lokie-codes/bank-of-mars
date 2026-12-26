package com.bankofmars.audit;

import com.bankofmars.shared.web.TraceContext;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/**
 * Append-only non-PII audit log writer enforcing Principle P5 & ADR-010.
 * Rejects common plaintext PII keys before inserting into immutable {@code audit_log}.
 */
@Service
public class AuditLogService {

    private static final Set<String> FORBIDDEN_PII_KEYS = Set.of(
            "email", "phone", "phonee164", "password", "passwordhash", "note",
            "fullname", "full_name", "dob", "address", "iban", "docnumber", "doc_number", "ssn");

    private final JdbcClient jdbc;
    private final ObjectMapper objectMapper;

    public AuditLogService(JdbcClient jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    public UUID record(
            UUID actorId,
            String actorRole,
            String action,
            String entityType,
            String entityId,
            Map<String, Object> beforeState,
            Map<String, Object> afterState,
            String reason,
            long msdValueDate,
            Instant now) {
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("Audit reason is mandatory per Principle P5");
        }
        if (!"SYSTEM".equals(actorRole) && actorId == null) {
            throw new IllegalArgumentException("Non-SYSTEM audit entry requires actorId");
        }
        rejectPiiKeys(beforeState);
        rejectPiiKeys(afterState);

        UUID id = UUID.randomUUID();
        jdbc.sql("""
                        INSERT INTO audit_log (
                            id, actor_id, actor_role, trace_id, action, entity_type, entity_id,
                            before_state, after_state, reason, msd_value_date, created_at
                        ) VALUES (
                            :id, :actorId, :actorRole, :traceId, :action, :entityType, :entityId,
                            CAST(:beforeState AS jsonb), CAST(:afterState AS jsonb), :reason, :msd, :now
                        )
                        """)
                .param("id", id)
                .param("actorId", actorId)
                .param("actorRole", actorRole)
                .param("traceId", TraceContext.currentTraceId())
                .param("action", action)
                .param("entityType", entityType)
                .param("entityId", entityId)
                .param("beforeState", toJsonOrNull(beforeState))
                .param("afterState", toJsonOrNull(afterState))
                .param("reason", reason)
                .param("msd", msdValueDate)
                .param("now", Timestamp.from(now))
                .update();
        return id;
    }

    private void rejectPiiKeys(Map<String, Object> state) {
        if (state == null) {
            return;
        }
        for (String key : state.keySet()) {
            if (key != null && FORBIDDEN_PII_KEYS.contains(key.toLowerCase())) {
                throw new IllegalArgumentException("Plaintext PII key forbidden in immutable audit_log: " + key);
            }
        }
    }

    private String toJsonOrNull(Map<String, Object> state) {
        if (state == null || state.isEmpty()) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(state);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Failed to serialize audit snapshot", e);
        }
    }
}
