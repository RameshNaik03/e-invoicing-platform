package dev.rameshnaik.einvoice.persistence;

import dev.rameshnaik.einvoice.ai.Explanation;
import dev.rameshnaik.einvoice.domain.Actor;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** SQL for the one stored AI explanation per invoice. */
@Repository
public class ExplanationRepository {

    /** The explanation with who asked for it and which model wrote it. */
    public record StoredExplanation(UUID invoiceId, String whatIsWrong, String likelyCause, String whatToDo,
                                    String model, String createdBy, Instant createdAt) {
    }

    private final JdbcTemplate jdbc;

    public ExplanationRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<StoredExplanation> find(UUID companyId, UUID invoiceId) {
        return jdbc.query("""
                SELECT invoice_id, what_is_wrong, likely_cause, what_to_do, model, created_by, created_at
                FROM invoice_explanation WHERE invoice_id = ? AND company_id = ?
                """, (rs, row) -> new StoredExplanation(rs.getObject("invoice_id", UUID.class),
                rs.getString("what_is_wrong"), rs.getString("likely_cause"), rs.getString("what_to_do"),
                rs.getString("model"), rs.getString("created_by"),
                rs.getObject("created_at", OffsetDateTime.class).toInstant()), invoiceId, companyId).stream().findFirst();
    }

    /** False if another request saved an explanation first; the first one is kept. */
    public boolean save(UUID invoiceId, Explanation explanation, String model, Actor createdBy, Instant createdAt) {
        try {
            jdbc.update("""
                    INSERT INTO invoice_explanation (invoice_id, what_is_wrong, likely_cause, what_to_do, model,
                        created_by, created_at, company_id)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                    """, invoiceId, explanation.whatIsWrong(), explanation.likelyCause(), explanation.whatToDo(),
                    model, createdBy.username(), OffsetDateTime.ofInstant(createdAt, ZoneOffset.UTC),
                    createdBy.companyId());
            return true;
        } catch (DuplicateKeyException e) {
            return false;
        }
    }
}
