package dev.rameshnaik.einvoice.service;

import dev.rameshnaik.einvoice.domain.Finding;
import dev.rameshnaik.einvoice.domain.Invoice;
import dev.rameshnaik.einvoice.domain.InvoiceStatus;
import dev.rameshnaik.einvoice.parser.XRechnungUblParser;
import dev.rameshnaik.einvoice.persistence.InvoiceRepository;
import dev.rameshnaik.einvoice.persistence.StoredInvoice;
import dev.rameshnaik.einvoice.validation.InvoiceValidator;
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

/** The main story of the app: read, check, look for duplicates, save. */
@Service
public class InvoiceService {

    private final XRechnungUblParser parser;
    private final InvoiceValidator validator;
    private final InvoiceRepository repository;

    public InvoiceService(XRechnungUblParser parser, InvoiceValidator validator, InvoiceRepository repository) {
        this.parser = parser;
        this.validator = validator;
        this.repository = repository;
    }

    /** One transaction: the invoice and its findings are saved together, or not at all. */
    @Transactional
    public StoredInvoice upload(byte[] file) {
        Invoice invoice = parser.parse(file);
        List<Finding> findings = new ArrayList<>(validator.validate(invoice));
        if (repository.existsFromSameSeller(invoice)) {
            findings.add(Finding.error("DUP-01",
                    "This seller already sent an invoice with number " + invoice.number() + "."));
        }
        UUID id = UUID.randomUUID();
        try {
            repository.save(id, invoice, InvoiceStatus.from(findings), findings, sha256(file), file, Instant.now());
        } catch (DuplicateKeyException e) {
            // The database decides, so two uploads at the same moment cannot both succeed.
            throw new FileAlreadyUploadedException();
        }
        return repository.findById(id).orElseThrow();
    }

    public Optional<StoredInvoice> find(UUID id) {
        return repository.findById(id);
    }

    public List<StoredInvoice> latest() {
        return repository.findLatest();
    }

    private static String sha256(byte[] file) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(file));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
