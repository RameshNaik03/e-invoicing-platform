package dev.rameshnaik.einvoice.persistence;

import dev.rameshnaik.einvoice.ai.InvoiceData;
import dev.rameshnaik.einvoice.domain.Actor;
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

/** SQL for drafts: plain PDFs the AI read, waiting for a person of the same company to confirm or discard them. */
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

    public void create(UUID id, String sha256, byte[] file, InvoiceData extracted, String model, Actor createdBy,
                       Instant createdAt) {
        jdbc.update("""
                INSERT INTO invoice_draft (id, status, file_sha256, original_file, extracted, model, created_by, created_at,
                    company_id)
                VALUES (?, 'OPEN', ?, ?, ?, ?, ?, ?, ?)
                """, id, sha256, file, json.writeValueAsString(extracted), model, createdBy.username(),
                OffsetDateTime.ofInstant(createdAt, ZoneOffset.UTC), createdBy.companyId());
    }

    public Optional<Draft> find(UUID companyId, UUID id) {
        return jdbc.query("SELECT " + COLUMNS + " FROM invoice_draft WHERE id = ? AND company_id = ?", this::toDraft,
                        id, companyId)
                .stream().findFirst();
    }

    /** An open draft of the same file by the same person, so a second upload does not pay for a second reading. */
    public Optional<Draft> findOpen(Actor createdBy, String sha256) {
        return jdbc.query("SELECT " + COLUMNS + " FROM invoice_draft WHERE created_by = ? AND file_sha256 = ? "
                        + "AND company_id = ? AND status = 'OPEN' ORDER BY created_at DESC LIMIT 1", this::toDraft,
                        createdBy.username(), sha256, createdBy.companyId())
                .stream().findFirst();
    }

    public byte[] file(UUID companyId, UUID id) {
        return jdbc.queryForObject("SELECT original_file FROM invoice_draft WHERE id = ? AND company_id = ?",
                byte[].class, id, companyId);
    }

    /** Closes an open draft. False if it was no longer open, for example because of a second click. */
    public boolean close(UUID companyId, UUID id, String status, UUID invoiceId, Instant closedAt) {
        return jdbc.update("""
                UPDATE invoice_draft SET status = ?, invoice_id = ?, closed_at = ?
                WHERE id = ? AND company_id = ? AND status = 'OPEN'
                """, status, invoiceId, OffsetDateTime.ofInstant(closedAt, ZoneOffset.UTC), id, companyId) == 1;
    }

    private Draft toDraft(ResultSet rs, int row) throws SQLException {
        OffsetDateTime closed = rs.getObject("closed_at", OffsetDateTime.class);
        return new Draft(rs.getObject("id", UUID.class), rs.getString("status"),
                json.readValue(rs.getString("extracted"), InvoiceData.class), rs.getString("model"),
                rs.getString("created_by"), rs.getObject("created_at", OffsetDateTime.class).toInstant(),
                closed == null ? null : closed.toInstant(), rs.getObject("invoice_id", UUID.class));
    }
}
