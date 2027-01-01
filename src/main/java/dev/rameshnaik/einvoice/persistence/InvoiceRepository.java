package dev.rameshnaik.einvoice.persistence;

import dev.rameshnaik.einvoice.domain.Actor;
import dev.rameshnaik.einvoice.domain.Finding;
import dev.rameshnaik.einvoice.domain.FindingReport;
import dev.rameshnaik.einvoice.domain.InvoiceFormat;
import dev.rameshnaik.einvoice.domain.Invoice;
import dev.rameshnaik.einvoice.domain.InvoiceSource;
import dev.rameshnaik.einvoice.domain.InvoiceStatus;
import java.math.BigDecimal;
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

/**
 * All SQL for invoices. Values are always passed as ? parameters, which prevents SQL injection. Whatever is read or
 * changed for a user needs their company, so an invoice of another company is the same as one that does not exist.
 */
@Repository
public class InvoiceRepository {

    private static final String COLUMNS = "id, invoice_number, seller_name, buyer_name, issue_date, due_date, "
            + "currency, net_total, vat_total, gross_total, status, uploaded_at, uploaded_by, decided_by, decided_at, "
            + "decision_comment, source, invoice_format";

    /**
     * The code of an extra row in the finding table that only holds the real number of problems, as its expected amount.
     * It exists only if not all problems were kept, and never leaves this class. No rule may use this code.
     */
    private static final String TOTAL = "TOTAL";
    private static final FindingReport NO_FINDINGS = new FindingReport(List.of(), 0);

    private final JdbcTemplate jdbc;

    public InvoiceRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Sellers are compared by tax ID, or by name when the file has no tax ID. */
    public boolean existsFromSameSeller(UUID companyId, Invoice invoice) {
        Integer count = jdbc.queryForObject("""
                SELECT count(*) FROM invoice
                WHERE company_id = ? AND invoice_number = ?
                  AND COALESCE(seller_tax_id, seller_name) = ?
                """, Integer.class, companyId, invoice.number(),
                invoice.sellerTaxId() != null ? invoice.sellerTaxId() : invoice.sellerName());
        return count != null && count > 0;
    }

    public void save(UUID id, Invoice invoice, InvoiceStatus status, FindingReport report,
                     String sha256, byte[] originalFile, Instant uploadedAt, Actor uploader, InvoiceSource source,
                     InvoiceFormat invoiceFormat) {
        jdbc.update("""
                INSERT INTO invoice (id, invoice_number, seller_name, seller_tax_id, buyer_name, issue_date,
                    due_date, currency, net_total, vat_total, gross_total, status, file_sha256, original_file,
                    uploaded_at, uploaded_by, company_id, source, invoice_format)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, id, invoice.number(), invoice.sellerName(), invoice.sellerTaxId(), invoice.buyerName(),
                invoice.issueDate(), invoice.dueDate(), invoice.currency(), invoice.totals().net(),
                invoice.totals().vat(), invoice.totals().gross(), status.name(), sha256, originalFile,
                OffsetDateTime.ofInstant(uploadedAt, ZoneOffset.UTC), uploader.username(), uploader.companyId(),
                source.name(), invoiceFormat.name());
        report.listed().forEach(finding -> saveFinding(id, finding));
        if (report.truncated()) {
            BigDecimal listed = BigDecimal.valueOf(report.listed().size());
            saveFinding(id, new Finding(TOTAL, Finding.Severity.WARNING, "This invoice has " + report.total() + " problems. Only " + listed
                    + " of them are listed.", BigDecimal.valueOf(report.total()), listed));
        }
    }

    private void saveFinding(UUID invoiceId, Finding finding) {
        jdbc.update("INSERT INTO finding (invoice_id, code, severity, message, expected_amount, actual_amount) "
                        + "VALUES (?, ?, ?, ?, ?, ?)", invoiceId, finding.code(), finding.severity().name(),
                finding.message(), finding.expected(), finding.actual());
    }

    /**
     * Saves a decision only if the status is still the one the decision was based on. When two approvers
     * click at the same moment, exactly one update succeeds; the other returns false.
     */
    public boolean decide(UUID id, InvoiceStatus expected, InvoiceStatus decided, Actor decidedBy,
                          Instant decidedAt, String comment) {
        int updated = jdbc.update("""
                UPDATE invoice SET status = ?, decided_by = ?, decided_at = ?, decision_comment = ?
                WHERE id = ? AND company_id = ? AND status = ?
                """, decided.name(), decidedBy.username(), OffsetDateTime.ofInstant(decidedAt, ZoneOffset.UTC), comment,
                id, decidedBy.companyId(), expected.name());
        return updated == 1;
    }

    public Optional<StoredInvoice> findById(UUID companyId, UUID id) {
        return jdbc.query("SELECT " + COLUMNS + " FROM invoice WHERE id = ? AND company_id = ?",
                (rs, row) -> toInvoice(rs), id, companyId).stream().findFirst()
                .map(invoice -> invoice.with(reportsOf(List.of(id)).getOrDefault(id, NO_FINDINGS)));
    }

    /** The newest 100 invoices of the company with their findings: always at most two queries, however many invoices there are. */
    public List<StoredInvoice> findLatest(UUID companyId) {
        List<StoredInvoice> latest = jdbc.query(
                "SELECT " + COLUMNS + " FROM invoice WHERE company_id = ? ORDER BY uploaded_at DESC LIMIT 100",
                (rs, row) -> toInvoice(rs), companyId);
        Map<UUID, FindingReport> reports = reportsOf(latest.stream().map(invoice -> invoice.id()).toList());
        return latest.stream().map(invoice -> invoice.with(reports.getOrDefault(invoice.id(), NO_FINDINGS))).toList();
    }

    /** The caller has checked the company. The findings of all these invoices in one query, in the order the rules reported them. */
    private Map<UUID, FindingReport> reportsOf(List<UUID> invoiceIds) {
        if (invoiceIds.isEmpty()) {
            return Map.of();
        }
        Map<UUID, List<Finding>> findings = new HashMap<>();
        Map<UUID, Integer> totals = new HashMap<>();
        jdbc.query("SELECT invoice_id, code, severity, message, expected_amount, actual_amount FROM finding "
                        + "WHERE invoice_id = ANY (?) ORDER BY id",
                statement -> statement.setArray(1,
                        statement.getConnection().createArrayOf("uuid", invoiceIds.toArray())),
                rs -> {
                    UUID id = rs.getObject("invoice_id", UUID.class);
                    if (TOTAL.equals(rs.getString("code"))) {
                        totals.put(id, rs.getBigDecimal("expected_amount").intValueExact());
                        return;
                    }
                    findings.computeIfAbsent(id, key -> new ArrayList<>())
                            .add(new Finding(rs.getString("code"), Finding.Severity.valueOf(rs.getString("severity")),
                                    rs.getString("message"), rs.getBigDecimal("expected_amount"),
                                    rs.getBigDecimal("actual_amount")));
                });
        Map<UUID, FindingReport> reports = new HashMap<>();
        findings.forEach((id, listed) ->
                reports.put(id, new FindingReport(listed, totals.getOrDefault(id, listed.size()))));
        return reports;
    }

    private static StoredInvoice toInvoice(ResultSet rs) throws SQLException {
        return new StoredInvoice(rs.getObject("id", UUID.class), rs.getString("invoice_number"),
                rs.getString("seller_name"), rs.getString("buyer_name"),
                rs.getObject("issue_date", LocalDate.class), rs.getObject("due_date", LocalDate.class),
                rs.getString("currency"), rs.getBigDecimal("net_total"), rs.getBigDecimal("vat_total"),
                rs.getBigDecimal("gross_total"), InvoiceStatus.valueOf(rs.getString("status")),
                rs.getObject("uploaded_at", OffsetDateTime.class).toInstant(), List.of(), 0,
                rs.getString("uploaded_by"), rs.getString("decided_by"), instant(rs, "decided_at"),
                rs.getString("decision_comment"), InvoiceSource.valueOf(rs.getString("source")),
                InvoiceFormat.valueOf(rs.getString("invoice_format")));
    }

    /** The newest invoices of one company. The limit is always a fixed application constant. */
    public List<StoredInvoice> findRecent(UUID companyId, int limit) {
        List<StoredInvoice> recent = jdbc.query(
                "SELECT " + COLUMNS + " FROM invoice WHERE company_id = ? ORDER BY uploaded_at DESC LIMIT ?",
                (rs, row) -> toInvoice(rs), companyId, limit);
        Map<UUID, FindingReport> reports = reportsOf(recent.stream().map(invoice -> invoice.id()).toList());
        return recent.stream().map(invoice -> invoice.with(reports.getOrDefault(invoice.id(), NO_FINDINGS))).toList();
    }

    /** Invoices of other users in every company, and old ones without an uploader. Only for the check before a demo. */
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

    /** True if this exact file is already stored as an invoice of this company. */
    public boolean existsWithFile(UUID companyId, String sha256) {
        Integer count = jdbc.queryForObject("SELECT count(*) FROM invoice WHERE company_id = ? AND file_sha256 = ?",
                Integer.class, companyId, sha256);
        return count != null && count > 0;
    }

    /** The uploaded file exactly as received (XML or PDF), or empty if there is no such invoice. */
    public Optional<byte[]> originalFile(UUID companyId, UUID id) {
        return jdbc.query("SELECT original_file FROM invoice WHERE id = ? AND company_id = ?",
                        (rs, row) -> rs.getBytes(1), id, companyId)
                .stream().findFirst();
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }
}
