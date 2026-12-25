package dev.rameshnaik.einvoice.persistence;

import dev.rameshnaik.einvoice.ai.InvoiceData;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;

/** SQL for drafts: plain PDFs the AI read, waiting for a person to confirm or discard them. */
@Repository
public class DraftRepository {

    /** A draft without its file, which is loaded only when someone opens it. */
    public record Draft(UUID id, String status, InvoiceData extracted, String model, String createdBy,
                        Instant createdAt, Instant closedAt, UUID invoiceId) {
    }

    private static final String COLUMNS = "id, status, extracted, model, created_by, created_at, closed_at, invoice_id";

    private final JdbcTemplate jdbc;
    private final JsonMapper json;

    public DraftRepository(JdbcTemplate jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    public void create(UUID id, String sha256, byte[] file, InvoiceData extracted, String model, String createdBy,
                       Instant createdAt) {
        jdbc.update("""
                INSERT INTO invoice_draft (id, status, file_sha256, original_file, extracted, model, created_by, created_at)
                VALUES (?, 'OPEN', ?, ?, ?, ?, ?, ?)
                """, id, sha256, file, json.writeValueAsString(extracted), model, createdBy,
                OffsetDateTime.ofInstant(createdAt, ZoneOffset.UTC));
    }

    public Optional<Draft> find(UUID id) {
        return jdbc.query("SELECT " + COLUMNS + " FROM invoice_draft WHERE id = ?", this::toDraft, id)
                .stream().findFirst();
    }

    /** An open draft of the same file by the same person, so a second upload does not pay for a second reading. */
    public Optional<Draft> findOpen(String createdBy, String sha256) {
        return jdbc.query("SELECT " + COLUMNS + " FROM invoice_draft WHERE created_by = ? AND file_sha256 = ? "
                + "AND status = 'OPEN' ORDER BY created_at DESC LIMIT 1", this::toDraft, createdBy, sha256)
                .stream().findFirst();
    }

    public byte[] file(UUID id) {
        return jdbc.queryForObject("SELECT original_file FROM invoice_draft WHERE id = ?", byte[].class, id);
    }

    /** Closes an open draft. False if it was no longer open, for example because of a second click. */
    public boolean close(UUID id, String status, UUID invoiceId, Instant closedAt) {
        return jdbc.update("""
                UPDATE invoice_draft SET status = ?, invoice_id = ?, closed_at = ?
                WHERE id = ? AND status = 'OPEN'
                """, status, invoiceId, OffsetDateTime.ofInstant(closedAt, ZoneOffset.UTC), id) == 1;
    }

    private Draft toDraft(ResultSet rs, int row) throws SQLException {
        OffsetDateTime closed = rs.getObject("closed_at", OffsetDateTime.class);
        return new Draft(rs.getObject("id", UUID.class), rs.getString("status"),
                json.readValue(rs.getString("extracted"), InvoiceData.class), rs.getString("model"),
                rs.getString("created_by"), rs.getObject("created_at", OffsetDateTime.class).toInstant(),
                closed == null ? null : closed.toInstant(), rs.getObject("invoice_id", UUID.class));
    }
}
