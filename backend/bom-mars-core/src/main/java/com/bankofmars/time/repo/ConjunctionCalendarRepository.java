package com.bankofmars.time.repo;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class ConjunctionCalendarRepository {

    public record ConjunctionWindow(
            UUID id,
            Instant conjunctionAt,
            Instant moratoriumStart,
            Instant moratoriumEnd,
            Double minSepDeg,
            String source
    ) {}

    private final JdbcClient jdbc;

    public ConjunctionCalendarRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public List<ConjunctionWindow> findAllOrdered() {
        return jdbc.sql("""
                        SELECT id, conjunction_at, moratorium_start, moratorium_end, min_sep_deg, source
                        FROM conjunction_calendar
                        ORDER BY conjunction_at ASC
                        """)
                .query((rs, rowNum) -> new ConjunctionWindow(
                        rs.getObject("id", UUID.class),
                        rs.getTimestamp("conjunction_at").toInstant(),
                        rs.getTimestamp("moratorium_start").toInstant(),
                        rs.getTimestamp("moratorium_end").toInstant(),
                        rs.getObject("min_sep_deg") == null ? null : rs.getDouble("min_sep_deg"),
                        rs.getString("source")))
                .list();
    }

    public Optional<ConjunctionWindow> findActiveAt(Instant instant) {
        return jdbc.sql("""
                        SELECT id, conjunction_at, moratorium_start, moratorium_end, min_sep_deg, source
                        FROM conjunction_calendar
                        WHERE moratorium_start <= :at AND moratorium_end > :at
                        ORDER BY moratorium_start ASC
                        LIMIT 1
                        """)
                .param("at", java.sql.Timestamp.from(instant))
                .query((rs, rowNum) -> new ConjunctionWindow(
                        rs.getObject("id", UUID.class),
                        rs.getTimestamp("conjunction_at").toInstant(),
                        rs.getTimestamp("moratorium_start").toInstant(),
                        rs.getTimestamp("moratorium_end").toInstant(),
                        rs.getObject("min_sep_deg") == null ? null : rs.getDouble("min_sep_deg"),
                        rs.getString("source")))
                .optional();
    }

    public boolean isInKeyRotationFreeze(Instant instant) {
        return jdbc.sql("""
                        SELECT EXISTS (
                            SELECT 1 FROM conjunction_calendar
                            WHERE :at >= (moratorium_start - INTERVAL '7 days')
                              AND :at <= (moratorium_end + INTERVAL '7 days')
                        )
                        """)
                .param("at", java.sql.Timestamp.from(instant))
                .query(Boolean.class)
                .single();
    }

    public void insertWindow(UUID id, Instant conjunctionAt, Instant moratoriumStart, Instant moratoriumEnd,
                             Double minSepDeg, String source, String overrideReason, UUID updatedBy) {
        jdbc.sql("""
                        INSERT INTO conjunction_calendar (
                            id, conjunction_at, moratorium_start, moratorium_end, min_sep_deg, source, override_reason, updated_by
                        ) VALUES (
                            :id, :conj, :start, :end, :sep, :source, :reason, :updatedBy
                        )
                        """)
                .param("id", id)
                .param("conj", java.sql.Timestamp.from(conjunctionAt))
                .param("start", java.sql.Timestamp.from(moratoriumStart))
                .param("end", java.sql.Timestamp.from(moratoriumEnd))
                .param("sep", minSepDeg)
                .param("source", source)
                .param("reason", overrideReason)
                .param("updatedBy", updatedBy)
                .update();
    }
}
