package dev.rameshnaik.einvoice.api;

import dev.rameshnaik.einvoice.persistence.StoredInvoice;
import dev.rameshnaik.einvoice.service.DemoSamples;
import java.net.URI;
import java.security.Principal;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** Creates sample invoices on a public demo server. Answers 404 everywhere else. */
@RestController
public class DemoController {

    public record SampleRequest(DemoSamples.Kind kind) {
    }

    private final DemoSamples samples;

    public DemoController(DemoSamples samples) {
        this.samples = samples;
    }

    @PostMapping("/api/demo/invoices")
    public ResponseEntity<StoredInvoice> create(@RequestBody SampleRequest request, Principal user) {
        StoredInvoice saved = samples.create(request.kind(), user.getName());
        return ResponseEntity.created(URI.create("/api/invoices/" + saved.id())).body(saved);
    }
}
