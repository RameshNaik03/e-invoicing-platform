package dev.rameshnaik.einvoice.api;

import dev.rameshnaik.einvoice.ai.InvoiceData;
import dev.rameshnaik.einvoice.persistence.DraftRepository.Draft;
import dev.rameshnaik.einvoice.persistence.ExplanationRepository.StoredExplanation;
import dev.rameshnaik.einvoice.persistence.StoredInvoice;
import dev.rameshnaik.einvoice.service.AiHelpService;
import dev.rameshnaik.einvoice.service.AiHelpService.DraftResult;
import java.io.IOException;
import java.net.URI;
import java.security.Principal;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** AI explanations and drafts from plain PDFs. Who may call what is in SecurityConfig. */
@RestController
public class AiController {

    private final AiHelpService service;

    public AiController(AiHelpService service) {
        this.service = service;
    }

    /** Lets the screens hide the AI buttons when AI help is switched off. */
    @GetMapping("/api/settings")
    public Map<String, Object> settings() {
        return Map.of("aiEnabled", service.enabled());
    }

    @GetMapping("/api/invoices/{id}/explanation")
    public ResponseEntity<StoredExplanation> explanation(@PathVariable("id") UUID id) {
        return service.explanation(id).map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PostMapping("/api/invoices/{id}/explanation")
    public StoredExplanation explain(@PathVariable("id") UUID id, Principal user) {
        return service.explain(id, user.getName());
    }

    /** 201 for a new draft; 200 when an open draft of the same file was reused at no cost. */
    @PostMapping("/api/drafts")
    public ResponseEntity<Draft> createDraft(@RequestParam("file") MultipartFile file, Principal user)
            throws IOException {
        DraftResult result = service.createDraft(file.getBytes(), user.getName());
        if (result.reused()) {
            return ResponseEntity.ok(result.draft());
        }
        return ResponseEntity.created(URI.create("/api/drafts/" + result.draft().id())).body(result.draft());
    }

    @GetMapping("/api/drafts/{id}")
    public Draft draft(@PathVariable("id") UUID id) {
        return service.draft(id);
    }

    /**
     * The PDF itself, shown next to the form. inline lets the browser's own PDF viewer show it; nosniff and the
     * fixed type make sure it is only ever treated as a PDF.
     */
    @GetMapping("/api/drafts/{id}/file")
    public ResponseEntity<byte[]> draftFile(@PathVariable("id") UUID id) {
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.inline().filename("draft-" + id + ".pdf").build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .body(service.draftFile(id));
    }

    @PostMapping("/api/drafts/{id}/confirm")
    public ResponseEntity<StoredInvoice> confirm(@PathVariable("id") UUID id, @RequestBody InvoiceData confirmed,
                                                 Principal user) {
        StoredInvoice saved = service.confirm(id, user.getName(), confirmed);
        return ResponseEntity.created(URI.create("/api/invoices/" + saved.id())).body(saved);
    }

    @PostMapping("/api/drafts/{id}/discard")
    public Draft discard(@PathVariable("id") UUID id, Principal user) {
        return service.discard(id, user.getName());
    }
}
