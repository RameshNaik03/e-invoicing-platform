package dev.rameshnaik.einvoice.persistence;

import dev.rameshnaik.einvoice.domain.Actor;
import dev.rameshnaik.einvoice.domain.InvoiceStatus;
import java.sql.Date;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.EnumMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Repository;

/** Company-scoped aggregates for the dashboard. Counts are always computed by PostgreSQL, never from a page of invoices. */
@Repository
public class DashboardRepository {

    private final JdbcTemplate jdbc;

    public DashboardRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Map<InvoiceStatus, Long> totalsByStatus(UUID companyId, Instant start, Instant end) {
        EnumMap<InvoiceStatus, Long> totals = emptyStatusCounts();
        jdbc.query("""
                SELECT status, count(*) AS invoice_count
                FROM invoice
                WHERE company_id = ? AND uploaded_at >= ? AND uploaded_at < ?
                GROUP BY status
                """, (RowCallbackHandler) rs ->
                        totals.put(InvoiceStatus.valueOf(rs.getString("status")), rs.getLong("invoice_count")),
                companyId, utc(start), utc(end));
        return totals;
    }

    public Map<java.time.LocalDate, Map<InvoiceStatus, Long>> dailyTotals(UUID companyId, Instant start, Instant end) {
        Map<java.time.LocalDate, Map<InvoiceStatus, Long>> totals = new java.util.TreeMap<>();
        jdbc.query("""
                SELECT (uploaded_at AT TIME ZONE 'Europe/Berlin')::date AS invoice_day, status, count(*) AS invoice_count
                FROM invoice
                WHERE company_id = ? AND uploaded_at >= ? AND uploaded_at < ?
                GROUP BY invoice_day, status
                ORDER BY invoice_day
                """, (RowCallbackHandler) rs -> {
                    Date date = rs.getDate("invoice_day");
                    totals.computeIfAbsent(date.toLocalDate(), ignored -> emptyStatusCounts())
                            .put(InvoiceStatus.valueOf(rs.getString("status")), rs.getLong("invoice_count"));
                }, companyId, utc(start), utc(end));
        return totals;
    }

    public ProblemTotals problemTotals(UUID companyId, Instant start, Instant end) {
        return jdbc.queryForObject("""
                SELECT count(*) FILTER (WHERE EXISTS (
                           SELECT 1 FROM finding f WHERE f.invoice_id = i.id
                       )) AS with_problems,
                       count(*) FILTER (WHERE NOT EXISTS (
                           SELECT 1 FROM finding f WHERE f.invoice_id = i.id
                       )) AS without_problems
                FROM invoice i
                WHERE i.company_id = ? AND i.uploaded_at >= ? AND i.uploaded_at < ?
                """, (rs, row) -> new ProblemTotals(rs.getLong("with_problems"), rs.getLong("without_problems")),
                companyId, utc(start), utc(end));
    }

    public long waitingForApproval(UUID companyId) {
        Long count = jdbc.queryForObject("""
                SELECT count(*) FROM invoice
                WHERE company_id = ? AND status IN ('READY_FOR_APPROVAL', 'NEEDS_REVIEW')
                """, Long.class, companyId);
        return count == null ? 0 : count;
    }

    /** The open invoices this approver may decide: all but their own uploads. */
    public long waitingFor(Actor approver) {
        Long count = jdbc.queryForObject("""
                SELECT count(*) FROM invoice
                WHERE company_id = ? AND status IN ('READY_FOR_APPROVAL', 'NEEDS_REVIEW')
                  AND uploaded_by IS DISTINCT FROM ?
                """, Long.class, approver.companyId(), approver.username());
        return count == null ? 0 : count;
    }

    private static EnumMap<InvoiceStatus, Long> emptyStatusCounts() {
        EnumMap<InvoiceStatus, Long> counts = new EnumMap<>(InvoiceStatus.class);
        for (InvoiceStatus status : InvoiceStatus.values()) {
            counts.put(status, 0L);
        }
        return counts;
    }

    private static OffsetDateTime utc(Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    public record ProblemTotals(long withProblems, long withoutProblems) {
    }
}
