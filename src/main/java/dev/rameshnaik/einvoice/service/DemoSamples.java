package dev.rameshnaik.einvoice.service;

import dev.rameshnaik.einvoice.domain.ActionRefusedException;
import dev.rameshnaik.einvoice.domain.ActionRefusedException.Reason;
import dev.rameshnaik.einvoice.domain.InvoiceSource;
import dev.rameshnaik.einvoice.parser.InvoiceReader;
import dev.rameshnaik.einvoice.persistence.InvoiceRepository;
import dev.rameshnaik.einvoice.persistence.StoredInvoice;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * In demo mode, visitors create sample invoices instead of uploading files. Each sample is an XML file with a new
 * invoice number that takes the same way as an upload: reader, rules, database and audit log.
 */
@Service
public class DemoSamples {

    public enum Kind {
        CORRECT, WRONG_VAT, MISSING_FIELDS
    }

    private static final Duration WINDOW = Duration.ofHours(1);

    private final DemoMode demoMode;
    private final InvoiceReader reader;
    private final InvoiceService invoiceService;
    private final InvoiceRepository invoices;
    private final int perHour;

    public DemoSamples(DemoMode demoMode, InvoiceReader reader, InvoiceService invoiceService,
                       InvoiceRepository invoices, @Value("${app.demo.samples-per-hour:60}") int perHour) {
        if (demoMode.enabled() && perHour < 1) {
            throw new IllegalStateException("DEMO_SAMPLES_PER_HOUR must be at least 1.");
        }
        this.demoMode = demoMode;
        this.reader = reader;
        this.invoiceService = invoiceService;
        this.invoices = invoices;
        this.perHour = perHour;
    }

    @Transactional
    public StoredInvoice create(Kind kind, String actor) {
        if (!demoMode.enabled()) {
            throw new ActionRefusedException(Reason.NOT_FOUND, "Sample invoices exist only in demo mode.");
        }
        // Invoices of anyone else would keep the demo from starting again, see DemoDatabaseCheck.
        if (!DemoMode.UPLOADER.equals(actor)) {
            throw new ActionRefusedException(Reason.FORBIDDEN,
                    "Only " + DemoMode.UPLOADER + " can create sample invoices.");
        }
        if (kind == null) {
            throw new ActionRefusedException(Reason.INVALID_INPUT, "Choose which sample invoice to create.");
        }
        checkLimit();
        byte[] file = xml(kind, newNumber());
        return invoiceService.checkAndSave(reader.read(file), file, actor, InvoiceSource.XML,
                ". Demo sample: " + kind.name().toLowerCase(Locale.ROOT).replace('_', ' '));
    }

    /** Counted in the database, so a restart does not reset it. The lock keeps two clicks from both being the last. */
    private void checkLimit() {
        invoices.lockDemoSamples();
        Optional<Instant> oldestThatCounts = invoices.nthNewestUploadBy(DemoMode.UPLOADER, perHour);
        Duration wait = oldestThatCounts.map(time -> Duration.between(Instant.now(), time.plus(WINDOW)))
                .orElse(Duration.ZERO);
        if (wait.isPositive()) {
            throw new DemoLimitException(perHour, wait);
        }
    }

    private static String newNumber() {
        String random = UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase(Locale.ROOT);
        return "DEMO-" + LocalDate.now(ZoneOffset.UTC).format(DateTimeFormatter.BASIC_ISO_DATE) + "-" + random;
    }

    static byte[] xml(Kind kind, String number) {
        String xml = replace(template(), "<cbc:ID>RE-2026-001</cbc:ID>", "<cbc:ID>" + number + "</cbc:ID>");
        xml = switch (kind) {
            case CORRECT -> xml;
            // 19 % of 1000.00 is 190.00. Changes the totals too (1190.00 becomes 1150.00), so only the VAT is wrong.
            case WRONG_VAT -> replace(xml, "190.00", "150.00");
            case MISSING_FIELDS -> replace(replace(xml, "  <cbc:DueDate>2026-12-31</cbc:DueDate>\n", ""),
                    "  <cbc:BuyerReference>PO-4711</cbc:BuyerReference>\n", "");
        };
        return xml.getBytes(StandardCharsets.UTF_8);
    }

    private static String replace(String xml, String oldText, String newText) {
        if (!xml.contains(oldText)) {
            throw new IllegalStateException("Not in the demo template: " + oldText);
        }
        return xml.replace(oldText, newText);
    }

    private static String template() {
        try (InputStream in = DemoSamples.class.getResourceAsStream("/demo/sample-invoice.xml")) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
