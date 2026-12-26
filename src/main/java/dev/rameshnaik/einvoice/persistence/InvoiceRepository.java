package dev.rameshnaik.einvoice.persistence;

import dev.rameshnaik.einvoice.domain.Finding;
import dev.rameshnaik.einvoice.domain.Invoice;
import dev.rameshnaik.einvoice.domain.InvoiceSource;
import dev.rameshnaik.einvoice.domain.InvoiceStatus;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** All SQL lives here. Values are always passed as ? parameters, which prevents SQL injection. */
@Repository
public class InvoiceRepository {

    private static final String COLUMNS = "id, invoice_number, seller_name, buyer_name, issue_date, due_date, "
            + "currency, net_total, vat_total, gross_total, status, uploaded_at, uploaded_by, decided_by, decided_at, "
            + "decision_comment, source";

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
                     String sha256, byte[] originalFile, Instant uploadedAt, String uploadedBy, InvoiceSource source) {
        jdbc.update("""
                INSERT INTO invoice (id, invoice_number, seller_name, seller_tax_id, buyer_name, issue_date,
                    due_date, currency, net_total, vat_total, gross_total, status, file_sha256, original_file,
                    uploaded_at, uploaded_by, source)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, id, invoice.number(), invoice.sellerName(), invoice.sellerTaxId(), invoice.buyerName(),
                invoice.issueDate(), invoice.dueDate(), invoice.currency(), invoice.totals().net(),
                invoice.totals().vat(), invoice.totals().gross(), status.name(), sha256, originalFile,
                OffsetDateTime.ofInstant(uploadedAt, ZoneOffset.UTC), uploadedBy, source.name());
        for (Finding finding : findings) {
            jdbc.update("INSERT INTO finding (invoice_id, code, severity, message, expected_amount, actual_amount) "
                            + "VALUES (?, ?, ?, ?, ?, ?)", id, finding.code(), finding.severity().name(),
                    finding.message(), finding.expected(), finding.actual());
        }
    }

    /**
     * Saves a decision only if the status is still the one the decision was based on. When two approvers
     * click at the same moment, exactly one update succeeds; the other returns false.
     */
    public boolean decide(UUID id, InvoiceStatus expected, InvoiceStatus decided, String decidedBy,
                          Instant decidedAt, String comment) {
        int updated = jdbc.update("""
                UPDATE invoice SET status = ?, decided_by = ?, decided_at = ?, decision_comment = ?
                WHERE id = ? AND status = ?
                """, decided.name(), decidedBy, OffsetDateTime.ofInstant(decidedAt, ZoneOffset.UTC), comment,
                id, expected.name());
        return updated == 1;
    }

    public Optional<StoredInvoice> findById(UUID id) {
        List<Finding> findings = findingsOf(List.of(id)).getOrDefault(id, List.of());
        return jdbc.query("SELECT " + COLUMNS + " FROM invoice WHERE id = ?",
                (rs, row) -> toInvoice(rs, findings), id).stream().findFirst();
    }

    /** The newest 100 invoices with their findings: always at most two queries, however many invoices there are. */
    public List<StoredInvoice> findLatest() {
        List<UUID> ids = new ArrayList<>();
        Map<UUID, List<Finding>> findings = new HashMap<>();
        List<StoredInvoice> latest = jdbc.query(
                "SELECT " + COLUMNS + " FROM invoice ORDER BY uploaded_at DESC LIMIT 100", (rs, row) -> {
                    UUID id = rs.getObject("id", UUID.class);
                    ids.add(id);
                    // The list is filled by the second query, below.
                    return toInvoice(rs, findings.computeIfAbsent(id, key -> new ArrayList<>()));
                });
        findingsOf(ids).forEach((id, found) -> findings.get(id).addAll(found));
        return latest;
    }

    /** The findings of all these invoices in one query, in the order the rules reported them. */
    private Map<UUID, List<Finding>> findingsOf(List<UUID> invoiceIds) {
        Map<UUID, List<Finding>> findings = new HashMap<>();
        if (invoiceIds.isEmpty()) {
            return findings;
        }
        jdbc.query("SELECT invoice_id, code, severity, message, expected_amount, actual_amount FROM finding "
                        + "WHERE invoice_id = ANY (?) ORDER BY id",
                statement -> statement.setArray(1,
                        statement.getConnection().createArrayOf("uuid", invoiceIds.toArray())),
                rs -> {
                    findings.computeIfAbsent(rs.getObject("invoice_id", UUID.class), key -> new ArrayList<>())
                            .add(new Finding(rs.getString("code"), Finding.Severity.valueOf(rs.getString("severity")),
                                    rs.getString("message"), rs.getBigDecimal("expected_amount"),
                                    rs.getBigDecimal("actual_amount")));
                });
        return findings;
    }

    private static StoredInvoice toInvoice(ResultSet rs, List<Finding> findings) throws SQLException {
        return new StoredInvoice(rs.getObject("id", UUID.class), rs.getString("invoice_number"),
                rs.getString("seller_name"), rs.getString("buyer_name"),
                rs.getObject("issue_date", LocalDate.class), rs.getObject("due_date", LocalDate.class),
                rs.getString("currency"), rs.getBigDecimal("net_total"), rs.getBigDecimal("vat_total"),
                rs.getBigDecimal("gross_total"), InvoiceStatus.valueOf(rs.getString("status")),
                rs.getObject("uploaded_at", OffsetDateTime.class).toInstant(), findings,
                rs.getString("uploaded_by"), rs.getString("decided_by"), instant(rs, "decided_at"),
                rs.getString("decision_comment"), InvoiceSource.valueOf(rs.getString("source")));
    }

    /** Invoices of other users, and old ones without an uploader. */
    public int countNotUploadedBy(String username) {
        Integer count = jdbc.queryForObject("SELECT count(*) FROM invoice WHERE uploaded_by IS DISTINCT FROM ?",
                Integer.class, username);
        return count == null ? 0 : count;
    }

    /** When the n-th newest invoice of this user was uploaded, or empty if there are fewer than n. */
    public Optional<Instant> nthNewestUploadBy(String username, int n) {
        return jdbc.query("SELECT uploaded_at FROM invoice WHERE uploaded_by = ? ORDER BY uploaded_at DESC "
                        + "LIMIT 1 OFFSET ?", (rs, row) -> instant(rs, "uploaded_at"), username, n - 1)
                .stream().findFirst();
    }

    /** Until the transaction ends, no other transaction gets past this line. */
    public void lockDemoSamples() {
        jdbc.query("SELECT pg_advisory_xact_lock(hashtext('demo-samples'))", rs -> { });
    }

    /** True if this exact file is already stored as an invoice. */
    public boolean existsWithFile(String sha256) {
        Integer count = jdbc.queryForObject("SELECT count(*) FROM invoice WHERE file_sha256 = ?", Integer.class, sha256);
        return count != null && count > 0;
    }

    /** The uploaded file exactly as received (XML or PDF), or empty if there is no such invoice. */
    public Optional<byte[]> originalFile(UUID id) {
        return jdbc.query("SELECT original_file FROM invoice WHERE id = ?", (rs, row) -> rs.getBytes(1), id)
                .stream().findFirst();
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }
}
