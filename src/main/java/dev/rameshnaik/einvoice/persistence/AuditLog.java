package dev.rameshnaik.einvoice.persistence;

import dev.rameshnaik.einvoice.domain.AuditAction;
import dev.rameshnaik.einvoice.domain.AuditEvent;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * The audit log. It can only add and read: there is no update or delete method, and the database
 * refuses UPDATE, DELETE and TRUNCATE on the table as well.
 */
@Repository
public class AuditLog {

    /** Names typed at a failed login are untrusted, so stored text is kept short. */
    private static final int MAX_TEXT = 1000;

    private final JdbcTemplate jdbc;

    public AuditLog(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Joins the caller's transaction, so the change and its audit event are saved together or not at all. */
    public void record(String actor, AuditAction action, UUID invoiceId, String details) {
        jdbc.update("INSERT INTO audit_event (occurred_at, actor, action, invoice_id, details) VALUES (?, ?, ?, ?, ?)",
                OffsetDateTime.ofInstant(Instant.now(), ZoneOffset.UTC), shorten(actor), action.name(), invoiceId,
                shorten(details));
    }

    public List<AuditEvent> forInvoice(UUID invoiceId) {
        return jdbc.query("SELECT * FROM audit_event WHERE invoice_id = ? ORDER BY id", AuditLog::toEvent, invoiceId);
    }

    /** The newest 100 events. */
    public List<AuditEvent> latest() {
        return jdbc.query("SELECT * FROM audit_event ORDER BY id DESC LIMIT 100", AuditLog::toEvent);
    }

    private static AuditEvent toEvent(ResultSet rs, int row) throws SQLException {
        return new AuditEvent(rs.getLong("id"), rs.getObject("occurred_at", OffsetDateTime.class).toInstant(),
                rs.getString("actor"), AuditAction.valueOf(rs.getString("action")),
                rs.getObject("invoice_id", UUID.class), rs.getString("details"));
    }

    private static String shorten(String text) {
        return text == null || text.length() <= MAX_TEXT ? text : text.substring(0, MAX_TEXT);
    }
}
