package dev.rameshnaik.einvoice.service;

import dev.rameshnaik.einvoice.ai.AiAssistant;
import dev.rameshnaik.einvoice.ai.AiAssistant.Answer;
import dev.rameshnaik.einvoice.ai.AiUnavailableException;
import dev.rameshnaik.einvoice.ai.Explanation;
import dev.rameshnaik.einvoice.ai.InvoiceData;
import dev.rameshnaik.einvoice.domain.ActionRefusedException;
import dev.rameshnaik.einvoice.domain.ActionRefusedException.Reason;
import dev.rameshnaik.einvoice.domain.Actor;
import dev.rameshnaik.einvoice.domain.AuditAction;
import dev.rameshnaik.einvoice.domain.Finding;
import dev.rameshnaik.einvoice.domain.Invoice;
import dev.rameshnaik.einvoice.domain.InvoiceSource;
import dev.rameshnaik.einvoice.parser.InvoiceReader;
import dev.rameshnaik.einvoice.parser.PdfWithoutInvoiceDataException;
import dev.rameshnaik.einvoice.persistence.AuditLog;
import dev.rameshnaik.einvoice.persistence.DraftRepository;
import dev.rameshnaik.einvoice.persistence.DraftRepository.Draft;
import dev.rameshnaik.einvoice.persistence.ExplanationRepository;
import dev.rameshnaik.einvoice.persistence.ExplanationRepository.StoredExplanation;
import dev.rameshnaik.einvoice.persistence.InvoiceRepository;
import dev.rameshnaik.einvoice.persistence.StoredInvoice;
import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The AI features. The AI only suggests: an explanation is shown next to the findings, and a draft becomes an
 * invoice only when its uploader confirms the values, which then go through the normal rules. The calls to the AI
 * run outside database transactions, because they can take a minute.
 */
@Service
public class AiHelpService {

    /** A draft and whether it was made just now or an open one was reused, which costs nothing. */
    public record DraftResult(Draft draft, boolean reused) {
    }

    private final AiAssistant assistant;
    private final InvoiceReader reader;
    private final InvoiceRepository invoices;
    private final InvoiceService invoiceService;
    private final DraftRepository drafts;
    private final ExplanationRepository explanations;
    private final AuditLog auditLog;
    private final DemoMode demoMode;
    private final UploadGate uploadGate;

    public AiHelpService(ObjectProvider<AiAssistant> assistant, InvoiceReader reader, InvoiceRepository invoices,
                         InvoiceService invoiceService, DraftRepository drafts, ExplanationRepository explanations,
                         AuditLog auditLog, DemoMode demoMode, UploadGate uploadGate) {
        this.assistant = assistant.getIfAvailable();
        this.reader = reader;
        this.invoices = invoices;
        this.invoiceService = invoiceService;
        this.drafts = drafts;
        this.explanations = explanations;
        this.auditLog = auditLog;
        this.demoMode = demoMode;
        this.uploadGate = uploadGate;
    }

    public boolean enabled() {
        return assistant != null;
    }

    public Optional<StoredExplanation> explanation(UUID invoiceId, Actor actor) {
        invoices.findById(actor.companyId(), invoiceId).orElseThrow(() -> InvoiceService.invoiceNotFound(invoiceId));
        return explanations.find(actor.companyId(), invoiceId);
    }

    /** Returns the stored explanation, or asks the AI once and stores the answer. */
    public StoredExplanation explain(UUID invoiceId, Actor actor) {
        StoredInvoice invoice = invoices.findById(actor.companyId(), invoiceId)
                .orElseThrow(() -> InvoiceService.invoiceNotFound(invoiceId));
        Optional<StoredExplanation> stored = explanations.find(actor.companyId(), invoiceId);
        if (stored.isPresent()) {
            return stored.get();
        }
        if (invoice.findings().isEmpty()) {
            throw new ActionRefusedException(Reason.INVALID_INPUT, "This invoice has no problems to explain.");
        }
        Answer<Explanation> answer = ai().explain(facts(invoice));
        if (explanations.save(invoiceId, answer.value(), answer.model(), actor, Instant.now())) {
            auditLog.record(actor, AuditAction.INVOICE_EXPLAINED_BY_AI, invoiceId, "Written by " + answer.model());
        }
        return explanations.find(actor.companyId(), invoiceId).orElseThrow();
    }

    /** Only what the app already extracted and checked goes to the AI, never the file. */
    static String facts(StoredInvoice invoice) {
        StringBuilder text = new StringBuilder();
        text.append("Invoice number: ").append(value(invoice.number())).append('\n');
        text.append("Seller: ").append(value(invoice.sellerName())).append('\n');
        text.append("Buyer: ").append(value(invoice.buyerName())).append('\n');
        text.append("Issue date: ").append(value(invoice.issueDate())).append('\n');
        text.append("Due date: ").append(value(invoice.dueDate())).append('\n');
        text.append("Currency: ").append(value(invoice.currency())).append('\n');
        text.append("Total without VAT: ").append(value(invoice.netTotal())).append('\n');
        text.append("VAT: ").append(value(invoice.vatTotal())).append('\n');
        text.append("Total with VAT: ").append(value(invoice.grossTotal())).append('\n');
        text.append("\nFindings of the automatic check");
        if (invoice.problemCount() > invoice.findings().size()) {
            text.append(" (").append(invoice.findings().size()).append(" of ").append(invoice.problemCount())
                    .append(", at least one of each kind)");
        }
        text.append(":\n");
        for (Finding finding : invoice.findings()) {
            text.append("- ").append(finding.code()).append(" (").append(finding.severity()).append("): ")
                    .append(finding.message()).append('\n');
        }
        return text.toString();
    }

    private static String value(Object value) {
        return value == null ? "(not on the invoice)" : value.toString();
    }

    /**
     * Sends a plain PDF to the AI and keeps the result as a draft. Refuses files that need no AI: other file
     * types, PDFs with invoice XML (upload those normally) and files already stored as invoices.
     */
    public DraftResult createDraft(UploadGate.Step<byte[]> content, Actor actor) throws IOException {
        demoMode.refuseFiles();
        byte[] file = uploadGate.inTurn(actor.username(), () -> plainPdf(content.run()));
        String sha256 = InvoiceService.sha256(file);
        if (invoices.existsWithFile(actor.companyId(), sha256)) {
            throw new FileAlreadyUploadedException();
        }
        Optional<Draft> open = drafts.findOpen(actor, sha256);
        if (open.isPresent()) {
            return new DraftResult(open.get(), true);
        }
        Answer<InvoiceData> answer = ai().readPdf(file);
        UUID id = UUID.randomUUID();
        drafts.create(id, sha256, file, answer.value(), answer.model(), actor, Instant.now());
        int lines = answer.value().lines() == null ? 0 : answer.value().lines().size();
        auditLog.record(actor, AuditAction.PDF_READ_BY_AI, null,
                "Draft " + id + ": " + lines + " line(s) read by " + answer.model());
        return new DraftResult(drafts.find(actor.companyId(), id).orElseThrow(), false);
    }

    private byte[] plainPdf(byte[] file) {
        if (!InvoiceService.startsWithPdfMarker(file)) {
            throw new ActionRefusedException(Reason.INVALID_INPUT, "Only PDF files can be read with AI.");
        }
        try {
            reader.read(file);
        } catch (PdfWithoutInvoiceDataException e) {
            // Exactly the case the AI is for. Damaged and encrypted PDFs keep their own error.
            return file;
        }
        throw new ActionRefusedException(Reason.INVALID_INPUT,
                "This PDF contains machine-readable invoice data. Upload it normally; no AI is needed.");
    }

    /** Every request about an existing draft comes through here, so the demo refuses all of them. */
    public Draft draft(UUID id, Actor actor) {
        demoMode.refuseFiles();
        return drafts.find(actor.companyId(), id).orElseThrow(() -> draftNotFound(id));
    }

    public byte[] draftFile(UUID id, Actor actor) {
        draft(id, actor);
        return drafts.file(actor.companyId(), id);
    }

    /**
     * The uploader's check: the confirmed values become an invoice through the normal rules, and the audit log
     * records which values the person changed. Everything happens in one transaction.
     */
    @Transactional
    public StoredInvoice confirm(UUID id, Actor actor, InvoiceData confirmed) {
        Draft draft = openDraftOf(id, actor);
        Invoice invoice = InvoiceDataConverter.toInvoice(confirmed);
        List<String> changed = InvoiceDataConverter.changedFields(draft.extracted(), confirmed);
        String note = ". Read by AI (" + draft.model() + "), checked and confirmed by " + actor.username() + "; "
                + (changed.isEmpty() ? "no values changed" : "changed: " + String.join(", ", changed));
        StoredInvoice saved = invoiceService.checkAndSave(invoice, drafts.file(actor.companyId(), id), actor,
                InvoiceSource.AI_CONFIRMED, note);
        if (!drafts.close(actor.companyId(), id, "CONFIRMED", saved.id(), Instant.now())) {
            throw alreadyClosed();
        }
        return saved;
    }

    @Transactional
    public Draft discard(UUID id, Actor actor) {
        openDraftOf(id, actor);
        if (!drafts.close(actor.companyId(), id, "DISCARDED", null, Instant.now())) {
            throw alreadyClosed();
        }
        auditLog.record(actor, AuditAction.DRAFT_DISCARDED, null, "Draft " + id);
        return draft(id, actor);
    }

    private Draft openDraftOf(UUID id, Actor actor) {
        Draft draft = draft(id, actor);
        if (!"OPEN".equals(draft.status())) {
            throw alreadyClosed();
        }
        if (!draft.createdBy().equals(actor.username())) {
            throw new ActionRefusedException(Reason.FORBIDDEN,
                    "Only the person who had this PDF read can confirm or discard it.");
        }
        return draft;
    }

    private AiAssistant ai() {
        if (assistant == null) {
            throw new AiUnavailableException("AI help is switched off on this server.");
        }
        return assistant;
    }

    private static ActionRefusedException draftNotFound(UUID id) {
        return new ActionRefusedException(Reason.NOT_FOUND, "There is no draft with id " + id + ".");
    }

    private static ActionRefusedException alreadyClosed() {
        return new ActionRefusedException(Reason.CONFLICT, "This draft was already confirmed or discarded.");
    }
}
