package dev.rameshnaik.einvoice.api;

import dev.rameshnaik.einvoice.persistence.StoredInvoice;
import dev.rameshnaik.einvoice.service.InvoiceService;
import java.io.IOException;
import java.net.URI;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** Translates HTTP into service calls. No business logic belongs here. */
@RestController
@RequestMapping("/api/invoices")
public class InvoiceController {

    private final InvoiceService service;

    public InvoiceController(InvoiceService service) {
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<StoredInvoice> upload(@RequestParam("file") MultipartFile file) throws IOException {
        StoredInvoice saved = service.upload(file.getBytes());
        return ResponseEntity.created(URI.create("/api/invoices/" + saved.id())).body(saved);
    }

    @GetMapping
    public List<StoredInvoice> latest() {
        return service.latest();
    }

    @GetMapping("/{id}")
    public ResponseEntity<StoredInvoice> byId(@PathVariable("id") UUID id) {
        return service.find(id).map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.notFound().build());
    }
}
