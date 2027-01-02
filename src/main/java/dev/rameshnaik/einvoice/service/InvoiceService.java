package dev.rameshnaik.einvoice.service;

import dev.rameshnaik.einvoice.domain.ActionRefusedException;
import dev.rameshnaik.einvoice.domain.ActionRefusedException.Reason;
import dev.rameshnaik.einvoice.domain.Actor;
import dev.rameshnaik.einvoice.domain.ApprovalPolicy;
import dev.rameshnaik.einvoice.domain.ApprovalPolicy.Decision;
import dev.rameshnaik.einvoice.domain.AuditAction;
import dev.rameshnaik.einvoice.domain.AuditEvent;
import dev.rameshnaik.einvoice.domain.Finding;
import dev.rameshnaik.einvoice.domain.FindingReport;
import dev.rameshnaik.einvoice.domain.Invoice;
import dev.rameshnaik.einvoice.domain.InvoiceFormat;
import dev.rameshnaik.einvoice.domain.InvoiceSource;
import dev.rameshnaik.einvoice.domain.InvoiceStatus;
import dev.rameshnaik.einvoice.domain.InvoiceView;
import dev.rameshnaik.einvoice.parser.InvoiceReader;
import dev.rameshnaik.einvoice.persistence.AuditLog;
import dev.rameshnaik.einvoice.persistence.InvoiceRepository;
import dev.rameshnaik.einvoice.persistence.StoredInvoice;
import dev.rameshnaik.einvoice.validation.InvoiceValidator;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The main story of the app: read, check, look for duplicates, save; later approve or reject. Every method needs the
 * user, because everything happens inside their company.
 */
@Service
public class InvoiceService {

    private final InvoiceReader reader;
    private final InvoiceValidator validator;
    private final InvoiceRepository repository;
    private final AuditLog auditLog;
    private final DemoMode demoMode;
    private final UploadGate uploadGate;
    private final TransactionTemplate transaction;

    private record ReadFile(byte[] bytes, Invoice invoice) {
    }

    public InvoiceService(InvoiceReader reader, InvoiceValidator validator, InvoiceRepository repository,
                          AuditLog auditLog, DemoMode demoMode, UploadGate uploadGate,
                          TransactionTemplate transaction) {
        this.reader = reader;
        this.validator = validator;
        this.repository = repository;
        this.auditLog = auditLog;
        this.demoMode = demoMode;
        this.uploadGate = uploadGate;
        this.transaction = transaction;
    }

    /**
     * Reads the file when it is its turn, before the transaction starts. Then one transaction: the invoice, its findings
     * and the audit event are saved together, or not at all.
     */
    public StoredInvoice upload(UploadGate.Step<byte[]> content, Actor uploader) throws IOException {
        demoMode.refuseFiles();
        ReadFile file = uploadGate.inTurn(uploader.username(), () -> {
            byte[] bytes = content.run();
            return new ReadFile(bytes, reader.read(bytes));
        });
        InvoiceSource source = startsWithPdfMarker(file.bytes()) ? InvoiceSource.PDF_ATTACHMENT : InvoiceSource.XML;
        return transaction.execute(status -> checkAndSave(file.invoice(), file.bytes(), uploader, source, ""));
    }

    /**
     * The same checks and the same saving for every source, so values a person confirmed from an AI draft go
     * through exactly the rules an XML file does. Must run inside the caller's transaction.
     */
    StoredInvoice checkAndSave(Invoice invoice, byte[] file, Actor uploader, InvoiceSource source,
                               String auditNote) {
        List<Finding> findings = new ArrayList<>(validator.validate(invoice, source));
        if (repository.existsFromSameSeller(uploader.companyId(), invoice)) {
            findings.add(Finding.error("DUP-01",
                    "This seller already sent an invoice with number " + invoice.number() + "."));
        }
        UUID id = UUID.randomUUID();
        // All findings decide the status, also those whose details are not kept.
        InvoiceStatus status = InvoiceStatus.from(findings);
        try {
            repository.save(id, invoice, status, FindingReport.of(findings), sha256(file), file, Instant.now(), uploader,
                    source, InvoiceFormat.of(invoice.specificationId(), source));
        } catch (DuplicateKeyException e) {
            // The database decides, so two uploads at the same moment cannot both succeed.
            throw new FileAlreadyUploadedException();
        }
        auditLog.record(uploader, AuditAction.INVOICE_UPLOADED, id,
                "Invoice " + numberOrPlaceholder(invoice) + ", status " + status + ", " + findings.size() + " finding(s)"
                        + auditNote);
        return repository.findById(uploader.companyId(), id).orElseThrow();
    }

    private static String numberOrPlaceholder(Invoice invoice) {
        return invoice.number() == null || invoice.number().isBlank() ? "(no number)" : invoice.number();
    }

    public static boolean isPdf(byte[] file) {
        return startsWithPdfMarker(file);
    }

    static boolean startsWithPdfMarker(byte[] file) {
        byte[] marker = {'%', 'P', 'D', 'F', '-'};
        return file.length >= marker.length && java.util.Arrays.equals(file, 0, marker.length, marker, 0, marker.length);
    }

    /**
     * Approves or rejects an invoice. The rules are in ApprovalPolicy. The update only succeeds if the
     * status is still the one the rules were checked against, so a decision made by someone else in the
     * meantime is never overwritten.
     */
    @Transactional
    public StoredInvoice decide(UUID id, Actor actor, Decision decision, String comment) {
        StoredInvoice invoice = repository.findById(actor.companyId(), id).orElseThrow(() -> invoiceNotFound(id));
        InvoiceStatus decided = ApprovalPolicy.decide(invoice.status(), invoice.uploadedBy(), actor.username(), decision,
                comment);
        String text = comment == null || comment.isBlank() ? null : comment.strip();
        demoMode.checkComment(decision, text);
        if (!repository.decide(id, invoice.status(), decided, actor, Instant.now(), text)) {
            throw new ActionRefusedException(Reason.CONFLICT,
                    "Someone else decided on this invoice a moment ago. Reload it to see the decision.");
        }
        AuditAction action = decision == Decision.APPROVE ? AuditAction.INVOICE_APPROVED : AuditAction.INVOICE_REJECTED;
        auditLog.record(actor, action, id, text);
        return repository.findById(actor.companyId(), id).orElseThrow();
    }

    public Optional<StoredInvoice> find(UUID id, Actor actor) {
        return repository.findById(actor.companyId(), id);
    }

    /** The original file, so an approver can compare the values with the document. */
    public byte[] originalFile(UUID id, Actor actor) {
        return repository.originalFile(actor.companyId(), id).orElseThrow(() -> invoiceNotFound(id));
    }

    public List<AuditEvent> history(UUID id, Actor actor) {
        repository.findById(actor.companyId(), id).orElseThrow(() -> invoiceNotFound(id));
        return auditLog.forInvoice(actor.companyId(), id);
    }

    static ActionRefusedException invoiceNotFound(UUID id) {
        return new ActionRefusedException(Reason.NOT_FOUND, "There is no invoice with id " + id + ".");
    }

    /** At most 100 invoices, the newest first. Nothing waits for someone who is not an approver. */
    public List<StoredInvoice> list(Actor actor, InvoiceView view, UUID after, boolean approver) {
        if (view == InvoiceView.WAITING && !approver) {
            return List.of();
        }
        return repository.findPage(actor, view, after);
    }

    static String sha256(byte[] file) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(file));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
