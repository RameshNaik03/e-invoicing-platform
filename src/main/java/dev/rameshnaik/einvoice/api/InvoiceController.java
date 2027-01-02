package dev.rameshnaik.einvoice.api;

import dev.rameshnaik.einvoice.domain.Actor;
import dev.rameshnaik.einvoice.domain.ApprovalPolicy.Decision;
import dev.rameshnaik.einvoice.domain.AuditEvent;
import dev.rameshnaik.einvoice.domain.InvoiceView;
import dev.rameshnaik.einvoice.domain.Role;
import dev.rameshnaik.einvoice.persistence.StoredInvoice;
import dev.rameshnaik.einvoice.security.CurrentActor;
import dev.rameshnaik.einvoice.service.InvoiceService;
import java.io.IOException;
import java.net.URI;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** Translates HTTP into service calls. No business logic belongs here. Who may call what is in SecurityConfig. */
@RestController
@RequestMapping("/api/invoices")
public class InvoiceController {

    /** The optional comment when approving. Required for invoices with status NEEDS_REVIEW. */
    public record ApproveRequest(String comment) {
    }

    /** Rejecting always needs a reason. */
    public record RejectRequest(String reason) {
    }

    private final InvoiceService service;

    public InvoiceController(InvoiceService service) {
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<StoredInvoice> upload(@RequestParam("file") MultipartFile file, @CurrentActor Actor user)
            throws IOException {
        StoredInvoice saved = service.upload(file::getBytes, user);
        return ResponseEntity.created(URI.create("/api/invoices/" + saved.id())).body(saved);
    }

    @GetMapping
    public List<StoredInvoice> list(@RequestParam(name = "view", defaultValue = "ALL") InvoiceView view,
                                    @RequestParam(name = "after", required = false) UUID after,
                                    @CurrentActor Actor user, Authentication authentication) {
        return service.list(user, view, after, DashboardController.has(authentication, Role.APPROVER));
    }

    @GetMapping("/{id}")
    public ResponseEntity<StoredInvoice> byId(@PathVariable("id") UUID id, @CurrentActor Actor user) {
        return service.find(id, user).map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PostMapping("/{id}/approve")
    public StoredInvoice approve(@PathVariable("id") UUID id,
                                 @RequestBody(required = false) ApproveRequest request, @CurrentActor Actor user) {
        return service.decide(id, user, Decision.APPROVE, request == null ? null : request.comment());
    }

    @PostMapping("/{id}/reject")
    public StoredInvoice reject(@PathVariable("id") UUID id,
                                @RequestBody(required = false) RejectRequest request, @CurrentActor Actor user) {
        return service.decide(id, user, Decision.REJECT, request == null ? null : request.reason());
    }

    /**
     * The file as uploaded. A PDF opens in the browser's own viewer; XML is offered as a download, so the browser
     * never renders it as a page. nosniff and the fixed type make sure it is only treated as what it is.
     */
    @GetMapping("/{id}/file")
    public ResponseEntity<byte[]> originalFile(@PathVariable("id") UUID id, @CurrentActor Actor user) {
        byte[] file = service.originalFile(id, user);
        boolean pdf = InvoiceService.isPdf(file);
        ContentDisposition disposition = (pdf ? ContentDisposition.inline() : ContentDisposition.attachment())
                .filename("invoice-" + id + (pdf ? ".pdf" : ".xml")).build();
        return ResponseEntity.ok()
                .contentType(pdf ? MediaType.APPLICATION_PDF : MediaType.APPLICATION_XML)
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .header("X-Content-Type-Options", "nosniff")
                .body(file);
    }

    @GetMapping("/{id}/history")
    public List<AuditEvent> history(@PathVariable("id") UUID id, @CurrentActor Actor user) {
        return service.history(id, user);
    }
}
