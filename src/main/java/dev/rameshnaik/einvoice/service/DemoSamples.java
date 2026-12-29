package dev.rameshnaik.einvoice.service;

import dev.rameshnaik.einvoice.domain.ActionRefusedException;
import dev.rameshnaik.einvoice.domain.ActionRefusedException.Reason;
import dev.rameshnaik.einvoice.domain.Actor;
import dev.rameshnaik.einvoice.domain.InvoiceSource;
import dev.rameshnaik.einvoice.parser.InvoiceReader;
import dev.rameshnaik.einvoice.persistence.InvoiceRepository;
import dev.rameshnaik.einvoice.persistence.StoredInvoice;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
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

    /** An invented seller with one invoice line. The amounts of the invoice are calculated from it. */
    record Seller(String name, String street, String postalZone, String city, String taxId, String contact,
                  String email, String item, int quantity, String unitPrice) {
    }

    static final List<Seller> SELLERS = List.of(
            new Seller("Muster Büro GmbH", "Musterstraße 1", "10115", "Berlin", "DE000000001", "Erika Mustermann",
                    "rechnung@muster-buero.example", "Office chair", 4, "250.00"),
            new Seller("Beispiel Druck GmbH", "Beispielallee 12", "04109", "Leipzig", "DE000000002", "Max Beispiel",
                    "rechnung@beispiel-druck.example", "Flyers, box of 500", 12, "38.50"),
            new Seller("Muster IT-Service GmbH", "Musterring 7", "80331", "München", "DE000000003", "Mia Muster",
                    "rechnung@muster-it.example", "Laptop", 3, "849.00"),
            new Seller("Fantasie Reinigung GmbH", "Fantasieweg 3", "50667", "Köln", "DE000000004", "Paul Fantasie",
                    "rechnung@fantasie-reinigung.example", "Office cleaning, one visit", 26, "31.50"),
            new Seller("Probe Kaffee OHG", "Probeplatz 9", "01067", "Dresden", "DE000000005", "Petra Probe",
                    "rechnung@probe-kaffee.example", "Coffee beans, 1 kg", 15, "18.90"));

    private static final BigDecimal VAT_RATE = new BigDecimal("0.19");
    /** Far enough from 19 % that rounding can never hide the mistake. */
    private static final BigDecimal WRONG_VAT_RATE = new BigDecimal("0.15");
    private static final int DAYS_TO_PAY = 30;
    /** The visitors are in Germany, and "today" should be their day. */
    private static final ZoneId ZONE = ZoneId.of("Europe/Berlin");

    private static final AtomicInteger NEXT_SELLER = new AtomicInteger();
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
    public StoredInvoice create(Kind kind, Actor actor) {
        if (!demoMode.enabled()) {
            throw new ActionRefusedException(Reason.NOT_FOUND, "Sample invoices exist only in demo mode.");
        }
        // Invoices of anyone else would keep the demo from starting again, see DemoDatabaseCheck.
        if (!DemoMode.UPLOADER.equals(actor.username())) {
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
        return "DEMO-" + LocalDate.now(ZONE).format(DateTimeFormatter.BASIC_ISO_DATE) + "-" + random;
    }

    /** The sellers take turns, so a visitor sees different ones. */
    static byte[] xml(Kind kind, String number) {
        Seller seller = SELLERS.get(Math.floorMod(NEXT_SELLER.getAndIncrement(), SELLERS.size()));
        return xml(kind, number, seller, LocalDate.now(ZONE));
    }

    static byte[] xml(Kind kind, String number, Seller seller, LocalDate today) {
        String dueDate = "  <cbc:DueDate>" + today.plusDays(DAYS_TO_PAY) + "</cbc:DueDate>\n";
        BigDecimal net = new BigDecimal(seller.unitPrice()).multiply(BigDecimal.valueOf(seller.quantity()));
        // The wrong VAT is in the totals too, so only the VAT itself is wrong.
        BigDecimal vat = net.multiply(kind == Kind.WRONG_VAT ? WRONG_VAT_RATE : VAT_RATE)
                .setScale(2, RoundingMode.HALF_UP);

        String xml = replace(template(), "<cbc:ID>RE-2026-001</cbc:ID>", "<cbc:ID>" + number + "</cbc:ID>");
        xml = replace(xml, "<cbc:IssueDate>2026-12-01<", "<cbc:IssueDate>" + today + "<");
        xml = replace(xml, "  <cbc:DueDate>2026-12-31</cbc:DueDate>\n", dueDate);
        xml = replace(xml, "<cbc:ActualDeliveryDate>2026-11-30<", "<cbc:ActualDeliveryDate>" + today + "<");
        xml = replace(xml, "Muster Büro GmbH", seller.name());
        xml = replace(xml, "Musterstraße 1", seller.street());
        xml = replace(xml, ">10115<", ">" + seller.postalZone() + "<");
        xml = replace(xml, ">Berlin<", ">" + seller.city() + "<");
        xml = replace(xml, "DE000000001", seller.taxId());
        xml = replace(xml, "Erika Mustermann", seller.contact());
        xml = replace(xml, "rechnung@muster-buero.example", seller.email());
        xml = replace(xml, "Office chair", seller.item());
        xml = replace(xml, "\"C62\">4<", "\"C62\">" + seller.quantity() + "<");
        xml = replace(xml, ">1190.00<", ">" + net.add(vat) + "<");
        xml = replace(xml, ">190.00<", ">" + vat + "<");
        xml = replace(xml, ">1000.00<", ">" + net + "<");
        xml = replace(xml, ">250.00<", ">" + seller.unitPrice() + "<");
        xml = switch (kind) {
            case CORRECT, WRONG_VAT -> xml;
            case MISSING_FIELDS -> replace(replace(xml, dueDate, ""),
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
