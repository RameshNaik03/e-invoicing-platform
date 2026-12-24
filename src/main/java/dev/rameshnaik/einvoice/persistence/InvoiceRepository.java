package dev.rameshnaik.einvoice.persistence;

import dev.rameshnaik.einvoice.domain.Finding;
import dev.rameshnaik.einvoice.domain.Invoice;
import dev.rameshnaik.einvoice.domain.InvoiceStatus;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** All SQL lives here. Values are always passed as ? parameters, which prevents SQL injection. */
@Repository
public class InvoiceRepository {

    private static final String COLUMNS = "id, invoice_number, seller_name, buyer_name, issue_date, due_date, "
            + "currency, net_total, vat_total, gross_total, status, uploaded_at";

    private final JdbcTemplate jdbc;

    public InvoiceRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Sellers are compared by tax ID, or by name when the file has no tax ID. */
    public boolean existsFromSameSeller(Invoice invoice) {
        Integer count = jdbc.queryForObject("""
                SELECT count(*) FROM invoice
                WHERE invoice_number = ?
                  AND COALESCE(seller_tax_id, seller_name) = ?
                """, Integer.class, invoice.number(),
                invoice.sellerTaxId() != null ? invoice.sellerTaxId() : invoice.sellerName());
        return count != null && count > 0;
    }

    public void save(UUID id, Invoice invoice, InvoiceStatus status, List<Finding> findings,
                     String sha256, byte[] originalFile, Instant uploadedAt) {
        jdbc.update("""
                INSERT INTO invoice (id, invoice_number, seller_name, seller_tax_id, buyer_name, issue_date,
                    due_date, currency, net_total, vat_total, gross_total, status, file_sha256, original_file,
                    uploaded_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, id, invoice.number(), invoice.sellerName(), invoice.sellerTaxId(), invoice.buyerName(),
                invoice.issueDate(), invoice.dueDate(), invoice.currency(), invoice.totals().net(),
                invoice.totals().vat(), invoice.totals().gross(), status.name(), sha256, originalFile,
                OffsetDateTime.ofInstant(uploadedAt, ZoneOffset.UTC));
        for (Finding finding : findings) {
            jdbc.update("INSERT INTO finding (invoice_id, code, severity, message) VALUES (?, ?, ?, ?)",
                    id, finding.code(), finding.severity().name(), finding.message());
        }
    }

    public Optional<StoredInvoice> findById(UUID id) {
        List<Finding> findings = jdbc.query(
                "SELECT code, severity, message FROM finding WHERE invoice_id = ? ORDER BY id",
                (rs, row) -> new Finding(rs.getString("code"),
                        Finding.Severity.valueOf(rs.getString("severity")), rs.getString("message")), id);
        return jdbc.query("SELECT " + COLUMNS + " FROM invoice WHERE id = ?",
                (rs, row) -> toInvoice(rs, findings), id).stream().findFirst();
    }

    /** The newest 100 invoices, without their findings. */
    public List<StoredInvoice> findLatest() {
        return jdbc.query("SELECT " + COLUMNS + " FROM invoice ORDER BY uploaded_at DESC LIMIT 100",
                (rs, row) -> toInvoice(rs, List.of()));
    }

    private static StoredInvoice toInvoice(ResultSet rs, List<Finding> findings) throws SQLException {
        return new StoredInvoice(rs.getObject("id", UUID.class), rs.getString("invoice_number"),
                rs.getString("seller_name"), rs.getString("buyer_name"),
                rs.getObject("issue_date", LocalDate.class), rs.getObject("due_date", LocalDate.class),
                rs.getString("currency"), rs.getBigDecimal("net_total"), rs.getBigDecimal("vat_total"),
                rs.getBigDecimal("gross_total"), InvoiceStatus.valueOf(rs.getString("status")),
                rs.getObject("uploaded_at", OffsetDateTime.class).toInstant(), findings);
    }
}
